package com.lattice.app.domain

/** How large each evidence node is drawn, given selection and hypothesis focus. Pure, testable. */
object Emphasis {
    const val SELECTED = 1.9f
    const val NEIGHBOUR = 1.35f
    const val IN_FOCUS = 1.5f
    const val OUT_OF_FOCUS = 0.55f

    fun nodeScale(ws: Workspace, id: String, selectedId: String?, focusedHypothesisId: String?): Float {
        if (id == selectedId) return SELECTED
        val related = selectedId?.let { s -> ws.relationsOf(s).flatMap { listOf(it.fromClaimId, it.toClaimId) } }.orEmpty()
        if (id in related) return NEIGHBOUR
        val h = focusedHypothesisId?.let { f -> ws.hypotheses.firstOrNull { it.id == f } } ?: return 1f
        return if (id in h.supportingClaimIds || id in h.opposingClaimIds) IN_FOCUS else OUT_OF_FOCUS
    }
}
