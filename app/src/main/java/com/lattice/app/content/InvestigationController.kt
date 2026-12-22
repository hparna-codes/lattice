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
    val agentBusy: Boolean = false,
    val agentStep: String = "",
    val message: String = "",
    val aiAvailable: Boolean = false,
)

/**
 * Owns the investigation: the agent's actions (analyze, review), layout, selection and saving.
 * The agent acts on the workspace, it doesn't just chat: each step changes the evidence space.
 */
class InvestigationController(
    private val store: WorkspaceStore,
    private val analyst: ClaudeAnalyst?,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(InvestigationUiState(DemoWorkspace.create(), aiAvailable = analyst != null))
    val state: StateFlow<InvestigationUiState> = _state.asStateFlow()

    fun start() = scope.launch {
        val ws = withContext(Dispatchers.IO) { runCatching { store.load("demo-riverton") }.getOrNull() } ?: DemoWorkspace.create()
        setWorkspace(ws, "Loaded “${ws.title}”.")
    }

    fun select(claimId: String?) = _state.update { it.copy(selectedClaimId = claimId) }

    fun resetDemo() = scope.launch { setWorkspace(DemoWorkspace.create(), "Demo investigation restored.") }

    fun save() = scope.launch {
        val s = _state.value
        val ws = s.workspace.copy(positions = s.positions)
        val ok = withContext(Dispatchers.IO) { runCatching { store.save(ws) }.isSuccess }
        _state.update { it.copy(message = if (ok) "Saved." else "Save failed.") }
    }

    /** Full agent run: extract claims from every source, link them, then review hypotheses and gaps. */
    fun runAgent() {
        val a = analyst ?: return _state.update { it.copy(message = "Add anthropic.api.key to local.properties to enable the agent.") }
        if (_state.value.agentBusy) return
        scope.launch {
            try {
                var ws = _state.value.workspace.copy(claims = emptyList(), relations = emptyList(), positions = emptyMap())
                for ((i, src) in ws.sources.withIndex()) {
                    busy("Reading source ${i + 1}/${ws.sources.size}: ${src.title}")
                    ws = ws.copy(claims = ws.claims + a.extractClaims(src, ws.question))
                    setWorkspace(ws, "")
                }
                busy("Mapping support and contradictions…")
                ws = ws.copy(relations = a.relateClaims(ws)); setWorkspace(ws, "")
                busy("Weighing hypotheses and finding gaps…")
                val (hyps, gaps) = a.review(ws)
                setWorkspace(ws.copy(hypotheses = hyps, gaps = gaps), "Agent finished: ${gaps.size} evidence gaps found.")
            } catch (e: AnalystException) {
                _state.update { it.copy(message = e.message ?: "Agent error.") }
            } finally {
                _state.update { it.copy(agentBusy = false, agentStep = "") }
            }
        }
    }

    /** Agent re-review only: new hypotheses and gaps for the current evidence. */
    fun findGaps() {
        val a = analyst ?: return _state.update { it.copy(message = "Add anthropic.api.key to local.properties to enable the agent.") }
        if (_state.value.agentBusy) return
        scope.launch {
            try {
                busy("Looking for missing evidence…")
                val (hyps, gaps) = a.review(_state.value.workspace)
                setWorkspace(_state.value.workspace.copy(hypotheses = hyps, gaps = gaps), "${gaps.size} gaps found.")
            } catch (e: AnalystException) {
                _state.update { it.copy(message = e.message ?: "Agent error.") }
            } finally {
                _state.update { it.copy(agentBusy = false, agentStep = "") }
            }
        }
    }

    private fun busy(step: String) = _state.update { it.copy(agentBusy = true, agentStep = step) }

    private suspend fun setWorkspace(ws: Workspace, message: String) {
        val positions = withContext(Dispatchers.Default) { GraphLayout.layout(ws) }
        _state.update {
            it.copy(workspace = ws, positions = positions,
                selectedClaimId = it.selectedClaimId?.takeIf { id -> ws.claim(id) != null },
                message = message.ifEmpty { it.message })
        }
    }
}
