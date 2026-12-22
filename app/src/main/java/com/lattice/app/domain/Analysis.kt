package com.lattice.app.domain

/**
 * Deterministic analysis over a workspace. The AI proposes claims and links;
 * this layer turns them into scores and findings the user can trust and inspect.
 */
object Analysis {

    /** Groups of claims connected by contradictions: each group is one "dispute". */
    fun contradictionClusters(ws: Workspace): List<Set<String>> {
        val adj = mutableMapOf<String, MutableSet<String>>()
        ws.relations.filter { it.type == RelationType.CONTRADICTS }.forEach {
            adj.getOrPut(it.fromClaimId) { mutableSetOf() }.add(it.toClaimId)
            adj.getOrPut(it.toClaimId) { mutableSetOf() }.add(it.fromClaimId)
        }
        val seen = mutableSetOf<String>()
        val clusters = mutableListOf<Set<String>>()
        for (start in adj.keys.sorted()) {
            if (start in seen) continue
            val group = mutableSetOf<String>()
            val stack = ArrayDeque(listOf(start))
            while (stack.isNotEmpty()) {
                val c = stack.removeLast()
                if (seen.add(c)) { group += c; adj[c]?.forEach { if (it !in seen) stack.addLast(it) } }
            }
            clusters += group
        }
        return clusters
    }

    /** Weight of one claim as evidence: source reliability x claim confidence. */
    fun weight(ws: Workspace, claimId: String): Double {
        val c = ws.claim(claimId) ?: return 0.0
        val s = ws.source(c.sourceId)
        return (s?.reliability ?: 0.5) * c.confidence
    }

    /**
     * Hypothesis score in [-1, 1]: weighted support minus weighted opposition,
     * normalized. Only one claim per source counts on each side, so ten claims
     * from one blog do not outweigh one independent report.
     */
    fun hypothesisScore(ws: Workspace, h: Hypothesis): Double {
        fun side(ids: List<String>) = ids.mapNotNull { ws.claim(it) }
            .groupBy { it.sourceId }
            .values.sumOf { group -> group.maxOf { weight(ws, it.id) } }
        val pro = side(h.supportingClaimIds)
        val con = side(h.opposingClaimIds)
        val total = pro + con
        return if (total == 0.0) 0.0 else (pro - con) / total
    }

    /** Claims backed by only one source and not corroborated by any SUPPORTS link. */
    fun uncorroborated(ws: Workspace): List<Claim> = ws.claims.filter { c ->
        ws.relations.none { r ->
            r.type == RelationType.SUPPORTS && (r.fromClaimId == c.id || r.toClaimId == c.id) &&
                ws.claim(if (r.fromClaimId == c.id) r.toClaimId else r.fromClaimId)?.sourceId != c.sourceId
        }
    }

    /** Short, human-readable status line for the investigation. */
    fun summary(ws: Workspace): String {
        val disputes = contradictionClusters(ws).size
        val weak = uncorroborated(ws).size
        return "${ws.sources.size} sources · ${ws.claims.size} claims · $disputes disputes · $weak uncorroborated"
    }
}
