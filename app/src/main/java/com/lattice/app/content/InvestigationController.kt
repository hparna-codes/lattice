package com.lattice.app.content

import com.lattice.app.ai.AnalystException
import com.lattice.app.ai.ClaudeAnalyst
import com.lattice.app.data.DemoWorkspace
import com.lattice.app.data.WorkspaceStore
import com.lattice.app.domain.GraphLayout
import com.lattice.app.domain.Vec3
import com.lattice.app.domain.Workspace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Immutable UI state for one investigation session. */
data class InvestigationUiState(
    val workspace: Workspace,
    val positions: Map<String, Vec3> = emptyMap(),
    val selectedClaimId: String? = null,
    /** When set, the universe emphasises this hypothesis's evidence and fades the rest. */
    val focusedHypothesisId: String? = null,
    val agentBusy: Boolean = false,
    val agentStep: String = "",
    val message: String = "",
    val aiAvailable: Boolean = false,
)

/**
 * Owns the investigation: the agent's actions, layout, selection and saving.
 * The agent acts on the workspace, it doesn't just chat: each step changes the evidence space,
 * and every step is written to the workspace's activity log.
 */
class InvestigationController(
    private val store: WorkspaceStore,
    private val analyst: ClaudeAnalyst?,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(InvestigationUiState(DemoWorkspace.create(), aiAvailable = analyst != null))
    val state: StateFlow<InvestigationUiState> = _state.asStateFlow()
    private val ws get() = _state.value.workspace

    fun start() = scope.launch {
        val loaded = withContext(Dispatchers.IO) { runCatching { store.load("demo-riverton") }.getOrNull() }
        setWorkspace(loaded ?: DemoWorkspace.create(), "Loaded investigation.")
    }

    fun select(claimId: String?) = _state.update { it.copy(selectedClaimId = claimId) }

    fun focusHypothesis(id: String?) = _state.update {
        it.copy(focusedHypothesisId = if (it.focusedHypothesisId == id) null else id)
    }

    fun resetDemo() = scope.launch {
        setWorkspace(DemoWorkspace.create().log("user", "Reset to demo investigation"), "Demo investigation restored.")
    }

    fun save() = scope.launch {
        val toSave = ws.copy(positions = _state.value.positions).log("user", "Saved workspace")
        val ok = withContext(Dispatchers.IO) { runCatching { store.save(toSave) }.isSuccess }
        if (ok) _state.update { it.copy(workspace = toSave, message = "Saved.") }
        else _state.update { it.copy(message = "Save failed.") }
    }

    /** Full agent run: extract claims from every source, link them, then review hypotheses and gaps. */
    fun runAgent() = agentTask { a ->
        var w = ws.copy(claims = emptyList(), relations = emptyList(), positions = emptyMap()).log("agent", "Started full analysis")
        for ((i, src) in w.sources.withIndex()) {
            busy("Reading source ${i + 1}/${w.sources.size}: ${src.title}")
            val claims = a.extractClaims(src, w.question)
            w = w.copy(claims = w.claims + claims).log("agent", "Extracted ${claims.size} claims", src.title)
            setWorkspace(w, "")
        }
        w = relateAndReview(a, w)
        setWorkspace(w, "Agent finished: ${w.gaps.size} evidence gaps found.")
    }

    /** Agent re-review only: new hypotheses and gaps for the current evidence. */
    fun findGaps() = agentTask { a ->
        busy("Looking for missing evidence…")
        val (hyps, gaps) = a.review(ws)
        setWorkspace(ws.copy(hypotheses = hyps, gaps = gaps).log("agent", "Reviewed hypotheses", "${gaps.size} gaps"), "${gaps.size} gaps found.")
    }

    /**
     * The agent closes a gap itself: searches the web, fetches real pages, adds them as sources,
     * extracts quote-verified claims, re-links the evidence and re-reviews the hypotheses.
     */
    fun researchGap(index: Int) = agentTask { a ->
        val gap = ws.gaps.getOrNull(index) ?: return@agentTask
        busy("Searching the web: ${gap.suggestedSearch.ifBlank { gap.description }}")
        val prefix = "w${System.currentTimeMillis() % 100000}-"
        val found = a.researchGap(gap, ws.question, ws.sources.map { it.url }.filter { it.isNotBlank() }.toSet(), prefix)
        if (found.isEmpty()) {
            setWorkspace(ws.log("agent", "Researched gap, nothing usable found", gap.description), "No usable pages found for that gap.")
            return@agentTask
        }
        var w = ws.copy(sources = ws.sources + found).log("agent", "Added ${found.size} web sources", found.joinToString { it.url })
        for (src in found) {
            busy("Reading ${src.title}")
            val claims = a.extractClaims(src, w.question)
            w = w.copy(claims = w.claims + claims).log("agent", "Extracted ${claims.size} claims", src.title)
            setWorkspace(w, "")
        }
        w = relateAndReview(a, w)
        setWorkspace(w, "Added ${found.size} sources. Rate their reliability in the inspector.")
    }

    /** Investigator's judgement of a source: changes every claim weight and hypothesis score from it. */
    fun rateSource(sourceId: String, reliability: Double) = scope.launch {
        val r = reliability.coerceIn(0.0, 1.0)
        val src = ws.source(sourceId) ?: return@launch
        val w = ws.copy(sources = ws.sources.map { if (it.id == sourceId) it.copy(reliability = r) else it })
            .log("user", "Rated source %.1f".format(r), src.title)
        _state.update { it.copy(workspace = w) }
    }

    private suspend fun relateAndReview(a: ClaudeAnalyst, start: Workspace): Workspace {
        busy("Mapping support and contradictions…")
        var w = start.copy(relations = a.relateClaims(start))
        w = w.log("agent", "Linked evidence", "${w.relations.size} links")
        setWorkspace(w, "")
        busy("Weighing hypotheses and finding gaps…")
        val (hyps, gaps) = a.review(w)
        return w.copy(hypotheses = hyps, gaps = gaps).log("agent", "Reviewed hypotheses", "${hyps.size} hypotheses, ${gaps.size} gaps")
    }

    private fun agentTask(block: suspend (ClaudeAnalyst) -> Unit) {
        val a = analyst ?: return _state.update { it.copy(message = "Add anthropic.api.key to local.properties to enable the agent.") }
        if (_state.value.agentBusy) return
        _state.update { it.copy(agentBusy = true) }
        scope.launch {
            try {
                block(a)
            } catch (e: AnalystException) {
                _state.update { it.copy(workspace = it.workspace.log("agent", "Error", e.message ?: ""), message = e.message ?: "Agent error.") }
            } finally {
                _state.update { it.copy(agentBusy = false, agentStep = "") }
            }
        }
    }

    private fun busy(step: String) = _state.update { it.copy(agentBusy = true, agentStep = step) }

    private suspend fun setWorkspace(w: Workspace, message: String) {
        val positions = withContext(Dispatchers.Default) { GraphLayout.layout(w) }
        _state.update {
            it.copy(workspace = w, positions = positions,
                selectedClaimId = it.selectedClaimId?.takeIf { id -> w.claim(id) != null },
                focusedHypothesisId = it.focusedHypothesisId?.takeIf { id -> w.hypotheses.any { h -> h.id == id } },
                message = message.ifEmpty { it.message })
        }
    }
}
