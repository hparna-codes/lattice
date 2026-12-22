package com.lattice.app.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaWebFetchTool20260318
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.lattice.app.domain.Claim
import com.lattice.app.domain.EvidenceGap
import com.lattice.app.domain.Hypothesis
import com.lattice.app.domain.Relation
import com.lattice.app.domain.RelationType
import com.lattice.app.domain.Source
import com.lattice.app.domain.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thrown when Claude declines or returns something we can't use; message is user-facing. */
class AnalystException(message: String) : Exception(message)

/**
 * The investigation agent's reasoning layer. Each call is one structured-output request:
 * Claude proposes, the deterministic [com.lattice.app.domain.Analysis] layer scores.
 * Every claim must carry an exact quote from its source, which we verify locally.
 */
class ClaudeAnalyst(apiKey: String) {
    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build()
    private val json = jacksonObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

    // ---- Wire shapes (match the JSON schemas below) ----
    private data class ClaimOut(val text: String, val quote: String, val confidence: Double)
    private data class ClaimsOut(val claims: List<ClaimOut>)
    private data class LinkOut(val from: String, val to: String, val type: String, val explanation: String, val disagreement_reason: String)
    private data class LinksOut(val links: List<LinkOut>)
    private data class HypOut(val statement: String, val supporting: List<String>, val opposing: List<String>)
    private data class GapOut(val description: String, val related: List<String>, val suggested_search: String)
    private data class ReviewOut(val hypotheses: List<HypOut>, val gaps: List<GapOut>)

    /** Extract atomic claims from one source. Claims whose quote isn't in the text are dropped. */
    suspend fun extractClaims(source: Source, question: String): List<Claim> {
        val out: ClaimsOut = ask(
            system = "You are an investigative research analyst. Extract the atomic, checkable factual claims " +
                "from the source that bear on the investigation question. Each claim must include a verbatim quote " +
                "copied exactly from the source. Confidence reflects how firmly the source asserts it (hedged = low).",
            user = "Investigation question: $question\n\nSource \"${source.title}\" (${source.author}, ${source.date}):\n<source>\n${source.text}\n</source>",
            schema = obj("claims" to arr(obj("text" to str(), "quote" to str(), "confidence" to num()))),
        )
        return out.claims
            .filter { it.quote.isNotBlank() && source.text.contains(it.quote.trim()) }
            .mapIndexed { i, c -> Claim("${source.id}-c$i", source.id, c.text, c.quote.trim(), c.confidence.coerceIn(0.0, 1.0)) }
    }

    /** Find SUPPORTS / CONTRADICTS links across claims, explaining why sources disagree. */
    suspend fun relateClaims(ws: Workspace): List<Relation> {
        val listing = ws.claims.joinToString("\n") { c ->
            "[${c.id}] (${ws.source(c.sourceId)?.title}) ${c.text}"
        }
        val out: LinksOut = ask(
            system = "You map evidence. Link claims from DIFFERENT sources that support or contradict each other. " +
                "Only link when the relationship is direct. For contradictions, say why the sources might disagree " +
                "(different time, method, definition, sample, incentive, or one is simply wrong). Use only the given ids.",
            user = "Question: ${ws.question}\n\nClaims:\n$listing",
            schema = obj("links" to arr(obj(
                "from" to str(), "to" to str(), "type" to enumOf("SUPPORTS", "CONTRADICTS"),
                "explanation" to str(), "disagreement_reason" to str(),
            ))),
        )
        val ids = ws.claims.map { it.id }.toSet()
        return out.links.filter { it.from in ids && it.to in ids && it.from != it.to }.map {
            Relation(it.from, it.to, RelationType.valueOf(it.type), it.explanation, it.disagreement_reason)
        }
    }

    /** The agent's review: propose hypotheses and name the evidence still missing. */
    suspend fun review(ws: Workspace): Pair<List<Hypothesis>, List<EvidenceGap>> {
        val listing = ws.claims.joinToString("\n") { "[${it.id}] ${it.text}" }
        val disputes = ws.relations.filter { it.type == RelationType.CONTRADICTS }
            .joinToString("\n") { "${it.fromClaimId} vs ${it.toClaimId}: ${it.disagreementReason}" }
        val out: ReviewOut = ask(
            system = "You lead an investigation. Propose 2-4 competing hypotheses that answer the question, each tied " +
                "to the claim ids that support or oppose it. Then list the most important evidence gaps: what is " +
                "missing that would decide between hypotheses, and a concrete search to find it.",
            user = "Question: ${ws.question}\n\nClaims:\n$listing\n\nDisputes:\n$disputes",
            schema = obj(
                "hypotheses" to arr(obj("statement" to str(), "supporting" to arr(str()), "opposing" to arr(str()))),
                "gaps" to arr(obj("description" to str(), "related" to arr(str()), "suggested_search" to str())),
            ),
        )
        val ids = ws.claims.map { it.id }.toSet()
        val hyps = out.hypotheses.mapIndexed { i, h ->
            Hypothesis("h$i", h.statement, h.supporting.filter { it in ids }, h.opposing.filter { it in ids })
        }
        val gaps = out.gaps.map { EvidenceGap(it.description, it.related.filter { r -> r in ids }, it.suggested_search) }
        return hyps to gaps
    }

    /**
     * Research one evidence gap on the web. Claude searches and fetches pages; only text the
     * web_fetch tool actually returned becomes a [Source], so new claims stay grounded in real pages
     * (claims are then quote-verified against that text by [extractClaims]).
     */
    suspend fun researchGap(gap: EvidenceGap, question: String, existingUrls: Set<String>, idPrefix: String): List<Source> =
        withContext(Dispatchers.IO) {
            val base = MessageCreateParams.builder()
                .model("claude-opus-5-5")
                .maxTokens(16000L)
                .system("You are a research assistant for an investigation. Find credible, primary or well-sourced " +
                    "pages that address the evidence gap. Prefer official records, studies and reputable reporting. " +
                    "Use web search, then fetch the 1-2 best pages in full. Do not fetch pages already in the investigation.")
                .addTool(BetaWebSearchTool20260318.builder().maxUses(3L).build())
                .addTool(BetaWebFetchTool20260318.builder().maxUses(2L).build())
                .fallbacksDefault()
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            val userTurn = "Investigation question: $question\nEvidence gap: ${gap.description}\n" +
                "Suggested search: ${gap.suggestedSearch}\nAlready have: ${existingUrls.joinToString().ifEmpty { "none" }}"
            val history = mutableListOf<BetaMessage>()
            val fetched = mutableListOf<Source>()
            // Server tools can pause a long turn; resume by sending the paused reply back unchanged.
            for (round in 0 until 4) {
                val params = base.build().toBuilder().apply {
                    addUserMessage(userTurn)
                    history.forEach { addMessage(it) }
                }.build()
                val msg = try { client.beta().messages().create(params) } catch (e: Exception) {
                    throw AnalystException("Web research failed: ${e.message}")
                }
                if (msg.stopReason().orElse(null) == BetaStopReason.REFUSAL) throw AnalystException("Claude declined this research.")
                for (block in msg.content()) {
                    val page = block.webFetchToolResult().orElse(null)?.content()?.betaWebFetchBlock()?.orElse(null) ?: continue
                    val text = page.content().source().text().orElse(null)?.data()?.trim().orEmpty()
                    if (text.length < 200 || page.url() in existingUrls || fetched.any { it.url == page.url() }) continue
                    fetched += Source(
                        id = "$idPrefix${fetched.size}",
                        title = page.content().title().orElse(page.url()),
                        author = java.net.URI(page.url()).host ?: "",
                        text = text.take(MAX_SOURCE_CHARS),
                        url = page.url(),
                        reliability = 0.5, // unknown until the investigator rates it
                    )
                }
                if (msg.stopReason().orElse(null) != BetaStopReason.PAUSE_TURN) break
                history += msg
            }
            fetched
        }

    private suspend inline fun <reified T> ask(system: String, user: String, schema: Map<String, Any>): T =
        withContext(Dispatchers.IO) {
            val params = MessageCreateParams.builder()
                .model("claude-opus-5-5")
                .maxTokens(16000L)
                .system(system)
                .addUserMessage(user)
                .outputConfig(
                    BetaOutputConfig.builder()
                        .format(BetaJsonOutputFormat.builder().schema(BetaJsonOutputFormat.Schema.builder()
                            .apply { schema.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }
                            .build()).build())
                        .build()
                )
                // If a safety classifier declines, the server retries on a fallback model.
                .fallbacksDefault()
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .build()
            val msg = try {
                client.beta().messages().create(params)
            } catch (e: Exception) {
                throw AnalystException("Claude request failed: ${e.message}")
            }
            if (msg.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
                throw AnalystException("Claude declined this request.")
            }
            val text = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            try { json.readValue<T>(text) } catch (e: Exception) {
                throw AnalystException("Could not read Claude's answer: ${e.message}")
            }
        }

    companion object { const val MAX_SOURCE_CHARS = 20_000 }

    // ---- Tiny JSON-schema builders (strict: every field required, no extras) ----
    private fun str() = mapOf("type" to "string")
    private fun num() = mapOf("type" to "number")
    private fun enumOf(vararg v: String) = mapOf("type" to "string", "enum" to v.toList())
    private fun arr(items: Map<String, Any>) = mapOf("type" to "array", "items" to items)
    private fun obj(vararg props: Pair<String, Map<String, Any>>): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to props.toMap(),
        "required" to props.map { it.first },
        "additionalProperties" to false,
    )
}
