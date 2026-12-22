package com.lattice.app.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lattice.app.BuildConfig
import com.lattice.app.ai.ClaudeAnalyst
import com.lattice.app.data.WorkspaceStore
import com.lattice.app.domain.Analysis
import com.lattice.app.domain.RelationType
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import java.io.File

// Stage space: floor origin, +Y up, meters. Universe floats at eye level in front of the user.
private val UNIVERSE_CENTER = Vector3(0f, 1.45f, -1.9f)

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember {
        val key = BuildConfig.ANTHROPIC_API_KEY
        InvestigationController(
            store = WorkspaceStore(File(context.filesDir, "workspaces")),
            analyst = if (key.isNotBlank()) ClaudeAnalyst(key) else null,
            scope = scope,
        )
    }
    val universe = remember { EvidenceUniverse() }
    val state by controller.state.collectAsState()

    DisposableEffect(universe) { onDispose { universe.close() } }
    LaunchedEffect(controller) { controller.start() }
    LaunchedEffect(state.workspace, state.positions) { universe.build(state.workspace, state.positions) }
    LaunchedEffect(state.workspace, state.selectedClaimId, state.focusedHypothesisId, state.positions) {
        universe.select(state.workspace, state.selectedClaimId, state.focusedHypothesisId)
    }

    val leftSize = panelSize(560.dp, 760.dp)
    val rightSize = panelSize(520.dp, 640.dp)
    SpatialView(
        modifier = Modifier.pointerInput(context) {
            detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any()) { ev ->
                controller.select(universe.claimFor(ev.targetEntity))
            }
        },
        attachments = {
            AttachmentPanel(id = "investigation", size = leftSize) { InvestigationPanel(state, controller) }
            AttachmentPanel(id = "inspector", size = rightSize) { InspectorPanel(state, controller) }
        },
        initial = { content, attachments ->
            universe.root.components[TransformComponent::class.java]?.setPosition(UNIVERSE_CENTER)
            content.addEntity(universe.root)
            attachments.entity("investigation")?.let { place(it, Vector3(-1.25f, 1.55f, -1.6f)); content.addEntity(it) }
            attachments.entity("inspector")?.let { place(it, Vector3(1.25f, 1.55f, -1.6f)); content.addEntity(it) }
        },
    )
}

private fun place(panel: com.pico.spatial.core.ecs.Entity, at: Vector3) {
    panel.components[TransformComponent::class.java]?.apply {
        setPosition(at); setScaleVector(Vector3(1.6f, 1.6f, 1.6f))
    }
}

@Composable
private fun PanelSurface(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp))
            .backgroundMaterial(enable = true, style = Material.Regular).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
private fun InvestigationPanel(state: InvestigationUiState, c: InvestigationController) {
    val ws = state.workspace
    PanelSurface {
        Text("LATTICE", style = PicoTheme.typography.titleLarge, color = PicoTheme.colorScheme.labelPrimary)
        Text(ws.question, style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelPrimary)
        Text(Analysis.summary(ws), color = PicoTheme.colorScheme.labelSecondary)
        Column(Modifier.height(400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Hypotheses", style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelPrimary)
            for (h in ws.hypotheses) {
                val score = Analysis.hypothesisScore(ws, h)
                val focused = state.focusedHypothesisId == h.id
                Text(h.statement, color = PicoTheme.colorScheme.labelPrimary)
                ScoreBar(score)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Evidence balance: %+.2f".format(score), color = PicoTheme.colorScheme.labelSecondary)
                    Button(onClick = { c.focusHypothesis(h.id) }) { Text(if (focused) "Unfocus" else "Focus") }
                }
            }
            Text("Missing evidence", style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelPrimary)
            for ((i, g) in ws.gaps.withIndex()) {
                Text("• ${g.description}", color = PicoTheme.colorScheme.labelPrimary)
                if (g.suggestedSearch.isNotBlank()) Text("  Search: ${g.suggestedSearch}", color = PicoTheme.colorScheme.labelSecondary)
                Button(onClick = { c.researchGap(i) }, enabled = !state.agentBusy && state.aiAvailable) { Text("Research this") }
            }
            Text("Activity", style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelPrimary)
            if (ws.activity.isEmpty()) Text("No actions yet.", color = PicoTheme.colorScheme.labelSecondary)
            for (e in ws.activity.takeLast(8).asReversed()) {
                val who = if (e.actor == "agent") "Agent" else "You"
                val detail = if (e.detail.isNotBlank()) " · ${e.detail.take(80)}" else ""
                Text("$who: ${e.action}$detail", color = PicoTheme.colorScheme.labelSecondary)
            }
        }
        if (state.agentBusy) Text("Agent: ${state.agentStep}", color = PicoTheme.colorScheme.labelPrimary)
        if (state.message.isNotBlank()) Text(state.message, color = PicoTheme.colorScheme.labelSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { c.runAgent() }, enabled = !state.agentBusy) { Text("Run agent") }
            Button(onClick = { c.findGaps() }, enabled = !state.agentBusy) { Text("Find gaps") }
            Button(onClick = { c.save() }) { Text("Save") }
            Button(onClick = { c.resetDemo() }, enabled = !state.agentBusy) { Text("Reset") }
        }
    }
}

/** Balance from -1 (opposed) to +1 (supported), drawn from the center. */
@Composable
private fun ScoreBar(score: Double) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(PicoTheme.colorScheme.fillTertiary)) {
        val frac = ((score + 1) / 2).toFloat().coerceIn(0.02f, 1f)
        Box(Modifier.fillMaxWidth(frac).height(10.dp).clip(RoundedCornerShape(5.dp)).background(PicoTheme.colorScheme.labelPrimary))
    }
}

@Composable
private fun InspectorPanel(state: InvestigationUiState, c: InvestigationController) {
    val ws = state.workspace
    val claim = state.selectedClaimId?.let { ws.claim(it) }
    PanelSurface {
        Text("Evidence", style = PicoTheme.typography.titleLarge, color = PicoTheme.colorScheme.labelPrimary)
        if (claim == null) {
            Text("Select a node in the evidence universe.", color = PicoTheme.colorScheme.labelSecondary)
            Text("Green links support each other; red links contradict.", color = PicoTheme.colorScheme.labelSecondary)
            return@PanelSurface
        }
        val src = ws.source(claim.sourceId)
        Column(Modifier.height(470.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(claim.text, style = PicoTheme.typography.titleMedium, color = PicoTheme.colorScheme.labelPrimary)
            Text("“${claim.quote}”", color = PicoTheme.colorScheme.labelSecondary)
            Text("${src?.title ?: "Unknown"} · ${src?.author ?: ""} · ${src?.date ?: ""}", color = PicoTheme.colorScheme.labelSecondary)
            if (!src?.url.isNullOrBlank()) Text(src!!.url, color = PicoTheme.colorScheme.labelSecondary)
            Text("Weight: %.2f (source reliability × confidence)".format(Analysis.weight(ws, claim.id)), color = PicoTheme.colorScheme.labelSecondary)
            if (src != null) {
                Text("How reliable is this source? (now %.1f)".format(src.reliability), color = PicoTheme.colorScheme.labelPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { c.rateSource(src.id, 0.2) }) { Text("Low") }
                    Button(onClick = { c.rateSource(src.id, 0.5) }) { Text("Medium") }
                    Button(onClick = { c.rateSource(src.id, 0.85) }) { Text("High") }
                }
            }
            for (r in ws.relationsOf(claim.id)) {
                val otherId = if (r.fromClaimId == claim.id) r.toClaimId else r.fromClaimId
                val other = ws.claim(otherId) ?: continue
                val label = if (r.type == RelationType.CONTRADICTS) "Contradicts" else "Supports"
                Text("$label: ${other.text}", color = PicoTheme.colorScheme.labelPrimary)
                Text(r.explanation, color = PicoTheme.colorScheme.labelSecondary)
                if (r.disagreementReason.isNotBlank()) Text("Why they disagree: ${r.disagreementReason}", color = PicoTheme.colorScheme.labelSecondary)
            }
        }
        Button(onClick = { c.select(null) }) { Text("Clear selection") }
    }
}
