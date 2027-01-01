package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-Java JUnit 5 tests for the 12-rank school-semester progression curve (0 -> 450 ★)
 * and endless Golden Bee prestige tiers (+100 ★ each) in {@link ProgressStats}.
 */
class LevelingBalanceTest {

    @Test
    void rankNamesAndGoals_twelveRanks_exactOrderAndMonotonicity() {
        List<String> expectedNames = List.of(
            "Kleine Biene",
            "Nektarsucher",
            "Honigsammler",
            "Wort-Entdecker",
            "Blütenflieger",
            "Satz-Baumeister",
            "Super-Biene",
            "Honig-Profi",
            "Waben-Meister",
            "Silberbiene",
            "Schreib-Champion",
            "Goldene Biene"
        );
        int[] expectedGoals = { 0, 6, 16, 30, 50, 75, 110, 155, 210, 280, 360, 450 };

        assertEquals(12, ProgressStats.RANK_NAMES.length);
        assertEquals(12, ProgressStats.RANK_GOALS.length);
        assertEquals(expectedNames, Arrays.asList(ProgressStats.RANK_NAMES));
        assertArrayEquals(expectedGoals, ProgressStats.RANK_GOALS);
        assertEquals(100, ProgressStats.GOLDEN_PRESTIGE_STEP);

        // Verify Wort-Entdecker and ordering (Super-Biene before Honig-Profi) and zero "Bienchen"
        int superIdx = expectedNames.indexOf("Super-Biene");
        int profiIdx = expectedNames.indexOf("Honig-Profi");
        assertTrue(superIdx > 0 && superIdx < profiIdx, "Super-Biene must precede Honig-Profi");
        for (String name : ProgressStats.RANK_NAMES) {
            assertFalse(name.contains("Bienchen"), "Rank name must not use legacy 'Bienchen': " + name);
        }

        // Strict monotonicity of thresholds AND non-decreasing step sizes (smooth acceleration curve)
        int prevStep = 0;
        for (int i = 1; i < ProgressStats.RANK_GOALS.length; i++) {
            int step = ProgressStats.RANK_GOALS[i] - ProgressStats.RANK_GOALS[i - 1];
            assertTrue(step > 0, "Thresholds must be strictly increasing at index " + i);
            assertTrue(step >= prevStep, "Rank step width must grow smoothly at index " + i);
            prevStep = step;
        }
    }

    @Test
    void rankStatusFor_allTwelveBaseRanks_boundaryValues() {
        // Negative stars clamp safely to rank 0
        ProgressStats.RankStatus neg = ProgressStats.rankStatusFor(-10);
        assertEquals(0, neg.baseIndex());
        assertEquals("Kleine Biene", neg.displayName());
        assertEquals("Nektarsucher", neg.nextDisplayName());
        assertEquals(0, neg.currentFloor());
        assertEquals(6, neg.nextGoal());
        assertEquals(0, neg.goldenTier());

        // Check every base rank 0..10 at lower bound and upper bound (nextGoal - 1)
        for (int idx = 0; idx < 11; idx++) {
            int floor = ProgressStats.RANK_GOALS[idx];
            int next = ProgressStats.RANK_GOALS[idx + 1];
            String expectedName = ProgressStats.RANK_NAMES[idx];
            String expectedNext = ProgressStats.RANK_NAMES[idx + 1];

            for (int probe : new int[]{ floor, next - 1 }) {
                ProgressStats.RankStatus st = ProgressStats.rankStatusFor(probe);
                assertEquals(idx, st.baseIndex(), "stars=" + probe);
                assertEquals(expectedName, st.displayName(), "stars=" + probe);
                assertEquals(expectedNext, st.nextDisplayName(), "stars=" + probe);
                assertEquals(floor, st.currentFloor(), "stars=" + probe);
                assertEquals(next, st.nextGoal(), "stars=" + probe);
                assertEquals(0, st.goldenTier(), "stars=" + probe);
            }
        }
    }

    @Test
    void rankStatusFor_goldenBeePrestige_romanAndNumericTiers() {
        // 450..549 -> Goldene Biene (tier 1) -> next Goldene Biene II (550)
        for (int stars : new int[]{ 450, 499, 549 }) {
            ProgressStats.RankStatus st = ProgressStats.rankStatusFor(stars);
            assertEquals(11, st.baseIndex());
            assertEquals("Goldene Biene", st.displayName());
            assertEquals("Goldene Biene II", st.nextDisplayName());
            assertEquals(450, st.currentFloor());
            assertEquals(550, st.nextGoal());
            assertEquals(1, st.goldenTier());
        }

        // 550 -> Goldene Biene II (tier 2)
        ProgressStats.RankStatus t2 = ProgressStats.rankStatusFor(550);
        assertEquals("Goldene Biene II", t2.displayName());
        assertEquals("Goldene Biene III", t2.nextDisplayName());
        assertEquals(550, t2.currentFloor());
        assertEquals(650, t2.nextGoal());
        assertEquals(2, t2.goldenTier());

        // 650 -> Goldene Biene III (tier 3)
        ProgressStats.RankStatus t3 = ProgressStats.rankStatusFor(650);
        assertEquals("Goldene Biene III", t3.displayName());
        assertEquals("Goldene Biene IV", t3.nextDisplayName());
        assertEquals(650, t3.currentFloor());
        assertEquals(750, t3.nextGoal());
        assertEquals(3, t3.goldenTier());

        // All Roman tiers IV..X
        String[] romans = { "IV", "V", "VI", "VII", "VIII", "IX", "X" };
        for (int i = 0; i < romans.length; i++) {
            int tier = 4 + i;
            int floor = 450 + (tier - 1) * 100;
            ProgressStats.RankStatus st = ProgressStats.rankStatusFor(floor);
            assertEquals(11, st.baseIndex());
            assertEquals(tier, st.goldenTier());
            assertEquals("Goldene Biene " + romans[i], st.displayName());
            assertEquals(floor, st.currentFloor());
            assertEquals(floor + 100, st.nextGoal());
        }

        // Tier 10 (1350) -> next is numeric "Goldene Biene 11"
        ProgressStats.RankStatus t10 = ProgressStats.rankStatusFor(1350);
        assertEquals("Goldene Biene X", t10.displayName());
        assertEquals("Goldene Biene 11", t10.nextDisplayName());
        assertEquals(10, t10.goldenTier());

        // Tier 11 (1450) -> numeric "Goldene Biene 11" -> "Goldene Biene 12"
        ProgressStats.RankStatus t11 = ProgressStats.rankStatusFor(1450);
        assertEquals(11, t11.baseIndex());
        assertEquals("Goldene Biene 11", t11.displayName());
        assertEquals("Goldene Biene 12", t11.nextDisplayName());
        assertEquals(1450, t11.currentFloor());
        assertEquals(1550, t11.nextGoal());
        assertEquals(11, t11.goldenTier());
    }

    @Test
    void pureKeyboardSlip_detectsMechanicalSlipsAndPreservesSpellingErrors() {
        // 1. Transpositions (non ei/ie, non eu/ue) -> true
        assertTrue(GermanPhonetics.isPureKeyboardSlip("ihc", "ich"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("huas", "Haus"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("keien", "keine"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("danek", "danke"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("nud", "und"));

        // 2. Non-phonetic QWERTZ adjacent-key substitutions -> true
        assertTrue(GermanPhonetics.isPureKeyboardSlip("kommeb", "kommen"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("frnster", "Fenster"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("diamabten", "Diamanten"));

        // 3. Fat-finger extra adjacent QWERTZ key -> true
        assertTrue(GermanPhonetics.isPureKeyboardSlip("hausd", "Haus"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("kommren", "kommen"));
        assertTrue(GermanPhonetics.isPureKeyboardSlip("hallop", "hallo"));

        // Genuine spelling/phonetic errors -> MUST be false (always enter Bienen-Heft immediately!)
        assertFalse(GermanPhonetics.isPureKeyboardSlip("speilen", "spielen"), "ei<->ie is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("veil", "viel"), "ei<->ie is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("feur", "Feuer"), "missing e is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("fogel", "Vogel"), "f/v is a phonetic error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("gipt", "gibt"), "b/p is a phonetic error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("hunt", "Hund"), "d/t is a phonetic error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("heuser", "Häuser"), "eu/äu is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("uber", "über"), "missing umlaut is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("spilen", "spielen"), "ie->i is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("spillen", "spielen"), "doubled consonant is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("dancke", "danke"), "ck hypercorrection is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("hertzen", "Herzen"), "tz hypercorrection is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("gehhen", "gehen"), "doubled h is a spelling error");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("bauem", "bauen"), "m/n is phonetic, not pure slip");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("fer gessen", "vergessen"), "compound join is not a single slip");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("haus", "Haus"), "identical lowercase is not a slip");

        // Space-boundary 1-char shifts are pure mechanical fast-typing slips (and never belong in Bienen-Heft!)
        assertTrue(GermanPhonetics.isSpaceBoundaryShift("da sist", "das ist"));
        assertTrue(GermanPhonetics.isSpaceBoundaryShift("dasi st", "das ist"));
        assertTrue(GermanPhonetics.isSpaceBoundaryShift("wollenw ir", "wollen wir"));
        assertFalse(GermanPhonetics.isSpaceBoundaryShift("da sist", "das war"));
        assertFalse(GermanPhonetics.isSpaceBoundaryShift("fer gessen", "vergessen"));
        assertFalse(GermanPhonetics.isSpaceBoundaryShift("keien", "keine"));

        assertTrue(GermanPhonetics.isPureKeyboardSlip("da sist", "das ist"), "early space shift is a pure keyboard slip");
        assertTrue(GermanPhonetics.isPureKeyboardSlip("dasi st", "das ist"), "late space shift is a pure keyboard slip");
        assertTrue(GermanPhonetics.isPureKeyboardSlip("ic hbin", "ich bin"), "early space shift 'ic hbin' is a pure slip");
        assertTrue(GermanPhonetics.isPureKeyboardSlip("Ichb in", "Ich bin"), "capitalized late space shift is a pure slip");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("da sist", "das war"), "different words are not a space shift");
        assertFalse(GermanPhonetics.isPureKeyboardSlip("ein baum haus", "ein Baumhaus"), "compound merge is not a space shift");
    }
}
