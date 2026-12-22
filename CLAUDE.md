<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
@./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

## LATTICE project notes (added 2026-12-22)

**What it is:** a spatial investigation tool. Sources -> AI-extracted claims (with verbatim quotes) -> SUPPORTS/CONTRADICTS links with "why they disagree" -> scored hypotheses and evidence gaps, shown as a 3D evidence universe with two SpatialUI panels.

**Key files** (app/src/main/java/com/lattice/app/):
- domain/Model.kt - Source, Claim, Relation, Hypothesis, EvidenceGap, Workspace (immutable data).
- domain/Analysis.kt - deterministic scoring: contradiction clusters, hypothesis balance (one claim per source per side), uncorroborated claims.
- domain/GraphLayout.kt - deterministic force-directed 3D layout; contradictions held further apart than supports; pinned positions respected.
- ai/ClaudeAnalyst.kt - Claude (claude-opus-5-5) via anthropic-java beta Messages API, JSON-schema structured outputs, server-side refusal fallbacks. Quotes verified against source text; unknown ids dropped.
- data/WorkspaceStore.kt - atomic JSON save/load in app files dir. data/DemoWorkspace.kt - offline fictional demo investigation.
- content/InvestigationController.kt - agent actions (Run agent, Find gaps, Research a gap via web_search + web_fetch), source rating, hypothesis focus, activity log. content/EvidenceUniverse.kt - ECS entities. content/HomeStage.kt - Stage layout + panels.

**Rules:** all 2D UI is SpatialUI inside PicoTheme; no Material/Material3. Stage coordinates are floor-origin meters (+Y up): keep content around y~1.4-1.6.
**API key:** put `anthropic.api.key=...` in local.properties (gitignored). Without it the app runs the offline demo and the agent buttons explain how to enable AI. Never publish an APK built with a real key.
**Build/test:** `gradlew.bat assembleDebug` and `gradlew.bat testDebugUnitTest` with JAVA_HOME set to the PICO JDK 21. ABIs: arm64-v8a + x86_64 (emulator).
**Status:** compiles and unit tests pass; not yet verified on an emulator or headset (dev laptop has 7.6 GB RAM, emulator can't start apps there).
