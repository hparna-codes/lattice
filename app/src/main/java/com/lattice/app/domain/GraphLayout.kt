package com.lattice.app.domain

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Force-directed 3D layout for the evidence universe.
 * - Claims from the same source attract (they form a "constellation").
 * - SUPPORTS links pull together; CONTRADICTS links hold claims at a tension distance,
 *   so disputes read as visible gaps across the space.
 * - Everything repels a little, and is clamped to a bounded volume so nothing drifts away.
 * Deterministic for a given workspace (seeded start), so the space stays familiar.
 */
object GraphLayout {
    const val RADIUS = 0.9f          // meters: half-size of the universe
    private const val REPEL = 0.004f
    private const val SPRING = 0.08f
    private const val SUPPORT_LEN = 0.22f
    private const val CONTRA_LEN = 0.55f
    private const val SAME_SOURCE_LEN = 0.18f

    fun layout(ws: Workspace, iterations: Int = 200): Map<String, Vec3> {
        val ids = ws.claims.map { it.id }
        if (ids.isEmpty()) return emptyMap()
        val pos = HashMap<String, Vec3>()
        val sourceIndex = ws.sources.mapIndexed { i, s -> s.id to i }.toMap()
        ws.claims.forEachIndexed { i, c ->
            pos[c.id] = ws.positions[c.id] ?: seed(sourceIndex[c.sourceId] ?: 0, ws.sources.size.coerceAtLeast(1), i)
        }
        val pinned = ws.positions.keys
        val springs = buildList {
            ws.relations.forEach { r ->
                add(Triple(r.fromClaimId, r.toClaimId, if (r.type == RelationType.SUPPORTS) SUPPORT_LEN else CONTRA_LEN))
            }
            ws.claims.groupBy { it.sourceId }.values.forEach { group ->
                group.zipWithNext().forEach { (a, b) -> add(Triple(a.id, b.id, SAME_SOURCE_LEN)) }
            }
        }
        repeat(iterations) { step ->
            val cooling = 1f - step / iterations.toFloat()
            val force = ids.associateWith { Vec3.ZERO }.toMutableMap()
            for (i in ids.indices) for (j in i + 1 until ids.size) {
                val d = pos.getValue(ids[i]) - pos.getValue(ids[j])
                val dist = max(d.length(), 0.03f)
                val f = d * (REPEL / (dist * dist * dist))
                force[ids[i]] = force.getValue(ids[i]) + f
                force[ids[j]] = force.getValue(ids[j]) - f
            }
            for ((a, b, rest) in springs) {
                val pa = pos[a] ?: continue
                val pb = pos[b] ?: continue
                val d = pb - pa
                val dist = max(d.length(), 0.001f)
                val f = d * (SPRING * (dist - rest) / dist)
                force[a] = force.getValue(a) + f
                force[b] = force.getValue(b) - f
            }
            for (id in ids) {
                if (id in pinned) continue
                val p = pos.getValue(id) + force.getValue(id) * cooling
                pos[id] = Vec3(clamp(p.x), clamp(p.y), clamp(p.z))
            }
        }
        return pos
    }

    private fun clamp(v: Float) = min(RADIUS, max(-RADIUS, v))

    /** Sources are spread around a ring; claims start near their source's slot. */
    private fun seed(sourceIdx: Int, sourceCount: Int, claimIdx: Int): Vec3 {
        val a = 2.0 * Math.PI * sourceIdx / sourceCount
        val jitter = ((claimIdx * 37) % 11 - 5) * 0.02f
        return Vec3((0.5 * cos(a)).toFloat() + jitter, ((claimIdx * 13) % 7 - 3) * 0.06f, (0.5 * sin(a)).toFloat() - jitter)
    }
}
