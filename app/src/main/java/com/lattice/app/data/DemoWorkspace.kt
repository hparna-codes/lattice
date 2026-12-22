package com.lattice.app.data

import com.lattice.app.domain.Claim
import com.lattice.app.domain.EvidenceGap
import com.lattice.app.domain.Hypothesis
import com.lattice.app.domain.Relation
import com.lattice.app.domain.RelationType.CONTRADICTS
import com.lattice.app.domain.RelationType.SUPPORTS
import com.lattice.app.domain.Source
import com.lattice.app.domain.Workspace

/**
 * A fully worked, offline investigation for demos and first launch.
 * The sources are invented for illustration (a fictional town), not real reporting.
 */
object DemoWorkspace {
    fun create(): Workspace {
        val sources = listOf(
            Source("s1", "Riverton Water Authority statement", "Water Authority", "2026-03-02",
                "Routine testing found lead levels within federal limits at all 40 sampled homes. " +
                    "The new pipe coating was installed in January and is performing as designed.", reliability = 0.55),
            Source("s2", "University field study", "Dr. A. Mensah, Riverton State", "2026-03-20",
                "Our team sampled 112 homes using first-draw protocol. 18 percent exceeded the federal action level. " +
                    "Homes built before 1960 were four times more likely to exceed it.", reliability = 0.8),
            Source("s3", "Local news report", "Riverton Ledger", "2026-03-22",
                "Residents on the east side reported discolored water since February. " +
                    "The Water Authority sampled homes after flushing taps for five minutes.", reliability = 0.6),
            Source("s4", "Contractor maintenance log", "PipeSure Inc.", "2026-02-10",
                "Coating application on the east main was delayed due to cold weather. " +
                    "East side segments were completed in late February, not January.", reliability = 0.7),
        )
        val claims = listOf(
            Claim("s1-c0", "s1", "Lead levels are within federal limits at all sampled homes.",
                "Routine testing found lead levels within federal limits at all 40 sampled homes.", 0.9),
            Claim("s1-c1", "s1", "The pipe coating was installed in January.",
                "The new pipe coating was installed in January", 0.85),
            Claim("s2-c0", "s2", "18% of sampled homes exceeded the lead action level.",
                "18 percent exceeded the federal action level.", 0.9),
            Claim("s2-c1", "s2", "Pre-1960 homes were four times more likely to exceed the limit.",
                "Homes built before 1960 were four times more likely to exceed it.", 0.8),
            Claim("s3-c0", "s3", "East-side residents reported discolored water since February.",
                "Residents on the east side reported discolored water since February.", 0.7),
            Claim("s3-c1", "s3", "The Authority flushed taps before sampling.",
                "The Water Authority sampled homes after flushing taps for five minutes.", 0.75),
            Claim("s4-c0", "s4", "East-side coating finished in late February, not January.",
                "East side segments were completed in late February, not January.", 0.85),
        )
        val relations = listOf(
            Relation("s1-c0", "s2-c0", CONTRADICTS, "Opposite findings on lead exceedances.",
                "Different method: the Authority flushed taps first (lowers lead); the study used first-draw samples."),
            Relation("s1-c1", "s4-c0", CONTRADICTS, "Disagree on when the coating was installed.",
                "The Authority may be citing the citywide start date; the contractor log covers the east side."),
            Relation("s3-c1", "s2-c0", SUPPORTS, "Flushing explains why the official tests read lower.", ""),
            Relation("s3-c0", "s4-c0", SUPPORTS, "Discoloration timing matches the delayed east-side work.", ""),
        )
        val hypotheses = listOf(
            Hypothesis("h0", "Riverton's water has a real lead problem that official tests understate.",
                supportingClaimIds = listOf("s2-c0", "s2-c1", "s3-c1"), opposingClaimIds = listOf("s1-c0")),
            Hypothesis("h1", "Lead levels are safe; the university study over-sampled old homes.",
                supportingClaimIds = listOf("s1-c0"), opposingClaimIds = listOf("s2-c0", "s3-c1")),
        )
        val gaps = listOf(
            EvidenceGap("No first-draw samples from the Authority to compare methods directly.",
                listOf("s1-c0", "s2-c0"), "Riverton Water Authority sampling protocol public records request"),
            EvidenceGap("Unknown share of pre-1960 homes in each sample.",
                listOf("s2-c1"), "Riverton housing age by neighborhood census data"),
        )
        return Workspace("demo-riverton", "Riverton Water", "Is Riverton's tap water safe from lead?",
            sources, claims, relations, hypotheses, gaps)
    }
}
