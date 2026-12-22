package com.lattice.app

import com.lattice.app.data.DemoWorkspace
import com.lattice.app.data.WorkspaceStore
import com.lattice.app.domain.Analysis
import com.lattice.app.domain.Claim
import com.lattice.app.domain.Emphasis
import com.lattice.app.domain.GraphLayout
import com.lattice.app.domain.Hypothesis
import com.lattice.app.domain.Relation
import com.lattice.app.domain.RelationType
import com.lattice.app.domain.Source
import com.lattice.app.domain.Vec3
import com.lattice.app.domain.Workspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class LatticeLogicTest {
    private val demo = DemoWorkspace.create()

    @Test fun demoQuotesAppearVerbatimInSources() {
        for (c in demo.claims) assertTrue(c.id, demo.source(c.sourceId)!!.text.contains(c.quote))
    }

    @Test fun contradictionClustersFindTwoDisputes() {
        val clusters = Analysis.contradictionClusters(demo)
        assertEquals(2, clusters.size)
        assertTrue(clusters.any { it == setOf("s1-c0", "s2-c0") })
    }

    @Test fun hypothesisScoreFavoursIndependentEvidence() {
        val h0 = demo.hypotheses.first { it.id == "h0" }
        val h1 = demo.hypotheses.first { it.id == "h1" }
        assertTrue(Analysis.hypothesisScore(demo, h0) > 0)
        assertTrue(Analysis.hypothesisScore(demo, h1) < 0)
    }

    @Test fun manyClaimsFromOneSourceCountOnce() {
        val src = Source("a", "Blog", text = "x", reliability = 0.5)
        val other = Source("b", "Report", text = "y", reliability = 0.9)
        val claims = (0 until 10).map { Claim("a$it", "a", "pro", "x", 1.0) } + Claim("b0", "b", "con", "y", 1.0)
        val ws = Workspace("t", "t", "q", listOf(src, other), claims)
        val h = Hypothesis("h", "s", claims.filter { it.sourceId == "a" }.map { it.id }, listOf("b0"))
        // One blog (0.5) vs one report (0.9): opposition wins despite 10 supporting claims.
        assertTrue(Analysis.hypothesisScore(ws, h) < 0)
    }

    @Test fun emptyHypothesisScoresZero() {
        assertEquals(0.0, Analysis.hypothesisScore(demo, Hypothesis("e", "empty")), 1e-9)
    }

    @Test fun uncorroboratedIgnoresSameSourceSupport() {
        val ws = Workspace("t", "t", "q", listOf(Source("a", "A", text = "")),
            listOf(Claim("1", "a", "x", ""), Claim("2", "a", "y", "")),
            listOf(Relation("1", "2", RelationType.SUPPORTS, "")))
        assertEquals(2, Analysis.uncorroborated(ws).size)
    }

    @Test fun layoutIsBoundedAndDeterministic() {
        val a = GraphLayout.layout(demo)
        val b = GraphLayout.layout(demo)
        assertEquals(a, b)
        assertEquals(demo.claims.size, a.size)
        for (p in a.values) {
            assertTrue(kotlin.math.abs(p.x) <= GraphLayout.RADIUS)
            assertTrue(kotlin.math.abs(p.y) <= GraphLayout.RADIUS)
            assertTrue(kotlin.math.abs(p.z) <= GraphLayout.RADIUS)
        }
    }

    @Test fun contradictionsSitFurtherApartThanSupports() {
        val p = GraphLayout.layout(demo)
        fun dist(r: Relation) = (p.getValue(r.fromClaimId) - p.getValue(r.toClaimId)).length()
        val contra = demo.relations.filter { it.type == RelationType.CONTRADICTS }.map(::dist).average()
        val support = demo.relations.filter { it.type == RelationType.SUPPORTS }.map(::dist).average()
        assertTrue("contra=$contra support=$support", contra > support)
    }

    @Test fun pinnedPositionsStayPut() {
        val pinned = Vec3(0.1f, 0.2f, 0.3f)
        val p = GraphLayout.layout(demo.copy(positions = mapOf("s1-c0" to pinned)))
        assertEquals(pinned, p["s1-c0"])
    }

    @Test fun storeRoundTripsWorkspace() {
        val dir = Files.createTempDirectory("lattice").toFile()
        val store = WorkspaceStore(dir)
        val ws = demo.copy(positions = GraphLayout.layout(demo))
        store.save(ws)
        assertEquals(listOf("demo-riverton"), store.list())
        assertEquals(ws, store.load("demo-riverton"))
        dir.deleteRecursively()
    }

    @Test fun focusEmphasisesHypothesisEvidence() {
        val h = demo.hypotheses.first { it.id == "h0" }
        assertEquals(Emphasis.IN_FOCUS, Emphasis.nodeScale(demo, "s2-c0", null, "h0"), 0f)
        assertEquals(Emphasis.OUT_OF_FOCUS, Emphasis.nodeScale(demo, "s4-c0", null, "h0"), 0f)
        assertEquals(1f, Emphasis.nodeScale(demo, "s4-c0", null, null), 0f)
        assertTrue(h.supportingClaimIds.isNotEmpty())
    }

    @Test fun selectionBeatsFocus() {
        assertEquals(Emphasis.SELECTED, Emphasis.nodeScale(demo, "s4-c0", "s4-c0", "h0"), 0f)
        // s1-c1 contradicts s4-c0, so it is a neighbour even though h0 doesn't cite it.
        assertEquals(Emphasis.NEIGHBOUR, Emphasis.nodeScale(demo, "s1-c1", "s4-c0", "h0"), 0f)
    }

    @Test fun activityLogKeepsNewestTwoHundred() {
        var ws = demo
        repeat(250) { ws = ws.log("agent", "step $it", now = it.toLong()) }
        assertEquals(200, ws.activity.size)
        assertEquals("step 249", ws.activity.last().action)
    }

    @Test fun ratingASourceDownShiftsTheBalance() {
        val h0 = demo.hypotheses.first { it.id == "h0" }
        val before = Analysis.hypothesisScore(demo, h0)
        val distrustStudy = demo.copy(sources = demo.sources.map { if (it.id == "s2") it.copy(reliability = 0.1) else it })
        assertTrue(Analysis.hypothesisScore(distrustStudy, h0) < before)
    }

    @Test fun oldSavedWorkspacesWithoutNewFieldsStillLoad() {
        val dir = Files.createTempDirectory("lattice").toFile()
        java.io.File(dir, "old.json").writeText(
            """{"id":"old","title":"t","question":"q","sources":[{"id":"a","title":"A","text":"x"}]}""")
        val ws = WorkspaceStore(dir).load("old")!!
        assertEquals("", ws.sources.single().url)
        assertTrue(ws.activity.isEmpty())
        dir.deleteRecursively()
    }

    @Test(expected = IllegalArgumentException::class)
    fun storeRejectsPathTraversal() {
        WorkspaceStore(Files.createTempDirectory("lattice").toFile()).load("../etc/passwd")
    }
}
