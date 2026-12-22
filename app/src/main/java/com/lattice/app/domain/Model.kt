package com.lattice.app.domain

/** A document the investigator brought in (article, report, transcript...). */
data class Source(
    val id: String,
    val title: String,
    val author: String = "",
    val date: String = "",
    val text: String,
    /** Where it came from, when fetched from the web by the agent. */
    val url: String = "",
    /** 0..1, how much the investigator trusts this source. */
    val reliability: Double = 0.5,
)

/** One atomic, checkable statement extracted from a source, with its exact quote. */
data class Claim(
    val id: String,
    val sourceId: String,
    val text: String,
    val quote: String,
    /** 0..1, how confidently the source asserts it. */
    val confidence: Double = 0.7,
)

enum class RelationType { SUPPORTS, CONTRADICTS }

/** A typed link between two claims, with the reason the AI (or user) gave. */
data class Relation(
    val fromClaimId: String,
    val toClaimId: String,
    val type: RelationType,
    val explanation: String,
    /** For contradictions: why the sources might disagree (method, date, interest...). */
    val disagreementReason: String = "",
)

/** A candidate conclusion the investigation is testing. */
data class Hypothesis(
    val id: String,
    val statement: String,
    val supportingClaimIds: List<String> = emptyList(),
    val opposingClaimIds: List<String> = emptyList(),
)

/** A gap the agent found: something the investigation needs but does not have. */
data class EvidenceGap(
    val description: String,
    val relatedClaimIds: List<String> = emptyList(),
    val suggestedSearch: String = "",
)

/** One step in the audit trail. [actor] is "agent" or "user". */
data class ActivityEntry(val timeMillis: Long, val actor: String, val action: String, val detail: String = "")

/** 3D position in meters, relative to the evidence universe's center. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun length() = kotlin.math.sqrt(x * x + y * y + z * z)

    companion object { val ZERO = Vec3(0f, 0f, 0f) }
}

/** Everything about one investigation. Persisted as a whole. */
data class Workspace(
    val id: String,
    val title: String,
    val question: String,
    val sources: List<Source> = emptyList(),
    val claims: List<Claim> = emptyList(),
    val relations: List<Relation> = emptyList(),
    val hypotheses: List<Hypothesis> = emptyList(),
    val gaps: List<EvidenceGap> = emptyList(),
    /** Claim id -> pinned position, kept between sessions so the space stays familiar. */
    val positions: Map<String, Vec3> = emptyMap(),
    /** What the agent and the user did, newest last: the investigation's audit trail. */
    val activity: List<ActivityEntry> = emptyList(),
    val version: Int = 1,
) {
    fun claim(id: String) = claims.firstOrNull { it.id == id }
    fun source(id: String) = sources.firstOrNull { it.id == id }
    fun log(actor: String, action: String, detail: String = "", now: Long = System.currentTimeMillis()) =
        copy(activity = (activity + ActivityEntry(now, actor, action, detail)).takeLast(200))

    fun relationsOf(claimId: String) =
        relations.filter { it.fromClaimId == claimId || it.toClaimId == claimId }
}
