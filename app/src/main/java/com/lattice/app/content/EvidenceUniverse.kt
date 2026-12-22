package com.lattice.app.content

import com.lattice.app.domain.Emphasis
import com.lattice.app.domain.RelationType
import com.lattice.app.domain.Vec3
import com.lattice.app.domain.Workspace
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * Owns every entity of the 3D evidence graph. Rebuilt when the workspace changes;
 * selection only rescales/recolors, it never rebuilds. All calls on the main thread.
 */
class EvidenceUniverse {
    val root = Entity().apply { components.set(TransformComponent()) }
    private val claimEntities = mutableMapOf<String, Entity>()
    private val entityToClaim = mutableMapOf<Long, String>()
    private val content = mutableListOf<Entity>()

    // Source palette: distinct, readable on both passthrough and dark backgrounds.
    private val palette = listOf(
        floatArrayOf(0.35f, 0.75f, 1.00f), floatArrayOf(1.00f, 0.78f, 0.30f),
        floatArrayOf(0.70f, 0.55f, 1.00f), floatArrayOf(0.40f, 0.95f, 0.75f),
        floatArrayOf(1.00f, 0.55f, 0.75f), floatArrayOf(0.85f, 0.90f, 0.40f),
    )
    private val supportColor = floatArrayOf(0.35f, 0.95f, 0.55f)
    private val contraColor = floatArrayOf(1.00f, 0.30f, 0.28f)
    private val nodeMesh by lazy { MeshResource.createSphere(NODE_R) }
    private val beadMesh by lazy { MeshResource.createSphere(0.006f) }

    fun build(ws: Workspace, positions: Map<String, Vec3>) {
        clear()
        val sourceColor = ws.sources.mapIndexed { i, s -> s.id to palette[i % palette.size] }.toMap()
        for (c in ws.claims) {
            val p = positions[c.id] ?: continue
            val e = Entity().apply {
                components.set(ModelComponent(nodeMesh, unlit(sourceColor[c.sourceId] ?: palette[0])))
                components.set(TransformComponent().apply { setPosition(Vector3(p.x, p.y, p.z)) })
                components.set(CollisionComponent(listOf(ShapeResource.createSphere(NODE_R * 1.5f)), PhysicsMaterialResource()))
                components.set(InteractableComponent())
                components.set(HoverEffectComponent())
            }
            add(e); claimEntities[c.id] = e; entityToClaim[e.id] = c.id
        }
        for (r in ws.relations) {
            val a = positions[r.fromClaimId] ?: continue
            val b = positions[r.toClaimId] ?: continue
            val color = if (r.type == RelationType.CONTRADICTS) contraColor else supportColor
            beadLine(a, b, color, if (r.type == RelationType.CONTRADICTS) 14 else 9)
        }
    }

    /**
     * Emphasis: the selected claim is largest, its neighbours grow; with a focused hypothesis,
     * its evidence grows and everything else shrinks back so the argument stands out in space.
     */
    fun select(ws: Workspace, claimId: String?, focusedHypothesisId: String? = null) {
        for ((id, e) in claimEntities) {
            val s = Emphasis.nodeScale(ws, id, claimId, focusedHypothesisId)
            e.components[TransformComponent::class.java]?.setScaleVector(Vector3(s, s, s))
        }
    }

    fun claimFor(hit: Entity?): String? {
        var e = hit
        while (e != null) { entityToClaim[e.id]?.let { return it }; e = e.getParent() }
        return null
    }

    fun clear() {
        content.forEach { it.destroy(true) }
        content.clear(); claimEntities.clear(); entityToClaim.clear()
    }

    fun close() { clear(); root.destroy(true) }

    /** A dotted line of small beads: needs no rotation math, reads well at any angle. */
    private fun beadLine(a: Vec3, b: Vec3, color: FloatArray, n: Int) {
        val mat = unlit(color)
        for (i in 1 until n) {
            val t = i / n.toFloat()
            val p = a + (b - a) * t
            add(Entity().apply {
                components.set(ModelComponent(beadMesh, mat))
                components.set(TransformComponent().apply { setPosition(Vector3(p.x, p.y, p.z)) })
            })
        }
    }

    private fun add(e: Entity) { root.addChild(e); content += e }
    private fun unlit(c: FloatArray) = UnlitMaterial.create().apply { setBaseColor(Color4(c[0], c[1], c[2], 1f)) }

    companion object { const val NODE_R = 0.028f }
}
