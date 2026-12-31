package de.tose.buchstabierbiene.core;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive JUnit 5 verification suite for {@link LearnerProfile} and its adaptive scaffolding
 * integration with {@link SpellEngine}. Covers all 8 core invariants:
 * 1. Cold-start safety & short-ping filtering
 * 2. Bias-corrected EWMA convergence & 1-click anti-bias
 * 3. Tired-evening multi-day demote protection & 21-day vacation invariance
 * 4. Zero-oscillation fuzzing around promotion/demotion boundaries
 * 5. Gradual multi-week progression (never skipping L1 -> L3; firstTimeReached semantics)
 * 6. JSON privacy whitelist & corrupt/NaN/out-of-bounds snapshot resilience
 * 7. Strictness & adaptiveScaffolding matrix
 * 8. Full end-to-end SpellEngine integration across all 17 rules & valid compound joining
 */
class LearnerProfileTest {
    private static final Gson GSON = new Gson();
    private static SpellEngine engine;

    private static final String[][] TIER_2_RULE_CASES = {
        {"wo sind meine sahen", "sahen", "Sachen", "sahen_sachen"},
        {"du macht das gut", "macht", "machst", "du_verb"},
        {"ihr seit cool", "seit", "seid", "seid_seit"},
        {"ich bin tod", "tod", "tot", "tot_tod"},
        {"ich bin wider da", "wider", "wieder", "wieder_wider"},
        {"zu fiel holz", "fiel", "viel", "viel_fiel"},
        {"ich wahr da", "wahr", "war", "war_wahr"},
        {"ich schwimme im mehr", "mehr", "Meer", "mehr_meer"}
    };

    private static final String[][] TIER_3_RULE_CASES = {
        {"wir ist da", "ist", "sind", "wir_verb"},
        {"ihr hilft mir", "hilft", "helft", "ihr_verb"},
        {"kann mann hier bauen", "mann", "man", "man_mann"},
        {"in denn chat", "denn", "den", "den_denn"},
        {"wenn meinst du", "wenn", "wen", "wen_wenn"},
        {"ich spiele mit im", "im", "ihm", "im_ihm"},
        {"das ist für in", "in", "ihn", "in_ihn"},
        {"dass ist cool", "dass", "das", "das_dass"},
        {"was isst los", "isst", "ist", "ist_isst"}
    };

    @BeforeAll
    static void loadEngine() throws Exception {
        engine = new SpellEngine();
        engine.load(rel -> LearnerProfileTest.class.getResourceAsStream("/assets/buchstabierbiene/" + rel));
        assertTrue(engine.isReady(), "SpellEngine must load cleanly from bundled resources");
    }

    private static LearnerProfile.Observation obs(int words, int basicErrors, LocalDate date, long ts) {
        Map<LearnerProfile.ErrorCategory, Integer> hits = basicErrors > 0
            ? Map.of(LearnerProfile.ErrorCategory.BASIC_PHONETIC, basicErrors)
            : Map.of();
        return new LearnerProfile.Observation(words, basicErrors, 0, hits, ts, date);
    }

    // =========================================================================
    // 1. Cold-Start Safety & Short-Ping Filtering
    // =========================================================================

    @Test
    void invariant1_coldStartSafetyAndPingFiltering() {
        LearnerProfile profile = new LearnerProfile();
        LocalDate day1 = LocalDate.of(2026, 4, 1);

        assertEquals(LearnerProfile.Level.DISCOVERER, profile.level());
        assertEquals(1, profile.levelNumber());
        assertEquals(1, profile.highestLevelReached());
        assertEquals(0.10, profile.ewmaBasicErrorRate(), 1e-9);
        assertEquals(0, profile.qualifiedMessages());
        assertEquals(0, profile.totalWordsObserved());

        // Null and 0/1-word pings ("hi", "ok", "gg") must be completely ignored
        assertNull(profile.observe(null));
        for (int i = 0; i < 30; i++) {
            assertNull(profile.observe(obs(0, 0, day1, 1000L + i)));
            assertNull(profile.observe(obs(1, 0, day1, 2000L + i)));
        }
        assertEquals(0, profile.qualifiedMessages(), "1-word pings must not count as qualified messages");
        assertEquals(0, profile.totalWordsObserved(), "1-word pings must not count toward total words");
        assertEquals(LearnerProfile.Level.DISCOVERER, profile.level());

        // Fewer than 12 messages (11 clean 5-word messages = 55 words) must NOT promote yet
        for (int i = 0; i < 11; i++) {
            assertNull(profile.observe(obs(5, 0, day1, 10_000L + i * 1000L)),
                "Must not promote before MIN_MSGS=12 (message " + (i + 1) + ")");
        }
        assertEquals(LearnerProfile.Level.DISCOVERER, profile.level());
        assertEquals(11, profile.qualifiedMessages());
        assertEquals(55, profile.totalWordsObserved());

        // 12th clean message crosses both MIN_MSGS=12 and MIN_WORDS=40 -> promotes to Level 2
        LearnerProfile.TransitionEvent promo = profile.observe(obs(4, 0, day1, 22_000L));
        assertNotNull(promo, "12th clean message (>= 40 words) must promote to Level 2");
        assertEquals(LearnerProfile.Level.DISCOVERER, promo.previous());
        assertEquals(LearnerProfile.Level.PRACTICED, promo.current());
        assertTrue(promo.promoted());
        assertTrue(promo.firstTimeReached());

        // Separate profile: >= 12 messages (18 x 2 words = 36 words) but < 40 words must NOT promote yet
        LearnerProfile shortMsgs = new LearnerProfile();
        for (int i = 0; i < 18; i++) {
            assertNull(shortMsgs.observe(obs(2, 0, day1, 30_000L + i * 1000L)),
                "Must not promote before MIN_WORDS=40 even with " + (i + 1) + " messages");
        }
        assertEquals(18, shortMsgs.qualifiedMessages());
        assertEquals(36, shortMsgs.totalWordsObserved());
        assertEquals(LearnerProfile.Level.DISCOVERER, shortMsgs.level());

        // Crossing 40 words with 2-word messages promotes cleanly (proving NO avgW sentence-length gate!)
        assertNull(shortMsgs.observe(obs(2, 0, day1, 50_000L))); // 38 words
        LearnerProfile.TransitionEvent shortPromo = shortMsgs.observe(obs(2, 0, day1, 51_000L)); // 40 words
        assertNotNull(shortPromo, "2-word messages must promote once >= 40 words (no sentence-length gate)");
        assertEquals(LearnerProfile.Level.PRACTICED, shortPromo.current());
    }

    // =========================================================================
    // 2. Bias-Corrected EWMA Convergence & 1-Click Anti-Bias
    // =========================================================================

    @Test
    void invariant2_biasCorrectedEwmaConvergenceAndOneClickAntiBias() {
        LocalDate day1 = LocalDate.of(2026, 4, 2);

        // Bias correction: first message immediately yields exact sample rate (not pulled toward 0.10 prior)
        LearnerProfile pClean = new LearnerProfile();
        pClean.observe(obs(4, 0, day1, 1000L));
        assertEquals(0.0, pClean.ewmaBasicErrorRate(), 1e-12, "Bias-corrected EWMA after first 0-error message must be 0.0");

        LearnerProfile pQuarter = new LearnerProfile();
        pQuarter.observe(obs(4, 1, day1, 1000L));
        assertEquals(0.25, pQuarter.ewmaBasicErrorRate(), 1e-12, "Bias-corrected EWMA after first 1/4-error message must be 0.25");

        // Second message: 0/4 -> word-weighted decay = 0.990^4, rawSum = decay*1.0, weightSum = decay*4.0 + 4.0
        pQuarter.observe(obs(4, 0, day1, 2000L));
        double decay4 = Math.pow(LearnerProfile.WORD_DECAY, 4);
        assertEquals(decay4 / (decay4 * 4.0 + 4.0), pQuarter.ewmaBasicErrorRate(), 1e-12);

        // Word-weighting protection: 10x 2-word clean smalltalk ("ja ok") must NOT push a ~9% learner to Level 3
        // (and 20-word cap prevents a mega copy-paste from outweighing normal messages)
        LearnerProfile ninePctPlayer = new LearnerProfile();
        ninePctPlayer.initializeLevel(LearnerProfile.Level.PRACTICED);
        for (int i = 0; i < 36; i++) {
            // 1 error every 3rd 4-word message -> 1/12 = 8.33%..9.1% basic error rate
            int errs = (i % 3 == 0) ? 1 : 0;
            ninePctPlayer.observe(obs(4, errs, day1.plusDays(i / 6), 5_000L + i * 1_000L));
        }
        assertEquals(LearnerProfile.Level.PRACTICED, ninePctPlayer.level());
        double ewmaBeforeSmalltalk = ninePctPlayer.ewmaBasicErrorRate();
        assertTrue(ewmaBeforeSmalltalk > 0.075 && ewmaBeforeSmalltalk < 0.095,
            "Baseline player should sit around ~8-9% basic error rate, got " + ewmaBeforeSmalltalk);

        LocalDate smalltalkDay = day1.plusDays(7);
        for (int i = 0; i < 10; i++) {
            LearnerProfile.TransitionEvent ev = ninePctPlayer.observe(obs(2, 0, smalltalkDay, 100_000L + i * 1_000L));
            assertNull(ev, "10x 2-word smalltalk ('ja ok') must never prematurely promote a ~9% player to L3");
        }
        assertEquals(LearnerProfile.Level.PRACTICED, ninePctPlayer.level());
        assertTrue(ninePctPlayer.ewmaBasicErrorRate() > 0.05,
            "20 words of smalltalk must barely budge a 69-word half-life EWMA, got " + ninePctPlayer.ewmaBasicErrorRate());

        // Mega copy-paste cap: 200-word message must have identical EWMA impact to a 20-word message
        LearnerProfile capA = new LearnerProfile();
        LearnerProfile capB = new LearnerProfile();
        capA.observe(obs(10, 2, day1, 1000L));
        capB.observe(obs(10, 2, day1, 1000L));
        capA.observe(obs(20, 0, day1, 2000L));
        capB.observe(obs(200, 0, day1, 2000L));
        assertEquals(capA.ewmaBasicErrorRate(), capB.ewmaBasicErrorRate(), 1e-12,
            "Words above MAX_EWMA_WORDS_PER_MSG=20 must be capped in EWMA weighting");

        // 1-Click Anti-Bias: a child who consistently has 25% basic typos in drafts (1 typo / 4 words)
        // and fixes all of them by 1-click still reports basicErrors=1 from pre-assist draft observation,
        // so the child MUST stay safely on Level 1 indefinitely!
        LearnerProfile strugglingChild = new LearnerProfile();
        for (int i = 0; i < 60; i++) {
            LearnerProfile.TransitionEvent ev = strugglingChild.observe(
                obs(4, 1, day1.plusDays(i / 10), 10_000L + i * 5_000L)
            );
            assertNull(ev, "Child with steady 25% pre-assist draft error rate must never be promoted");
        }
        assertEquals(LearnerProfile.Level.DISCOVERER, strugglingChild.level());
        assertEquals(0.25, strugglingChild.ewmaBasicErrorRate(), 1e-9);
        assertEquals(60, strugglingChild.categoryCountsSnapshot().get(LearnerProfile.ErrorCategory.BASIC_PHONETIC));

        // Verify classifyIssue covers all 5 ErrorCategory values accurately
        SpellEngine.Suggestion simpleSug = new SpellEngine.Suggestion("Häuser", List.of());
        SpellEngine.Suggestion splitSug = new SpellEngine.Suggestion("gar nicht", List.of());
        assertEquals(LearnerProfile.ErrorCategory.COMPOUND_JOIN,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 10, "fer schlafen", true, List.of(simpleSug))));
        assertEquals(LearnerProfile.ErrorCategory.VERB_CONJUGATION,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 5, "macht", false, List.of(simpleSug), "du_verb", "du -> -st")));
        assertEquals(LearnerProfile.ErrorCategory.VERB_CONJUGATION,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 3, "ist", false, List.of(simpleSug), "wir_verb", "wir -> -en")));
        assertEquals(LearnerProfile.ErrorCategory.VERB_CONJUGATION,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 5, "hilft", false, List.of(simpleSug), "ihr_verb", "ihr -> Plural")));
        assertEquals(LearnerProfile.ErrorCategory.CONFUSION_PAIR,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 4, "seit", false, List.of(simpleSug), "seid_seit", "von sein")));
        assertEquals(LearnerProfile.ErrorCategory.CASE_SPLIT,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 8, "garnicht", false, List.of(splitSug))));
        assertEquals(LearnerProfile.ErrorCategory.BASIC_PHONETIC,
            LearnerProfile.classifyIssue(new SpellEngine.Issue(0, 6, "heuser", false, List.of(simpleSug))));
    }

    // =========================================================================
    // 3. Tired-Evening Protection & 21-Day Vacation Invariance
    // =========================================================================

    @Test
    void invariant3_tiredEveningProtectionAndVacationInvariance() {
        LocalDate evening = LocalDate.of(2026, 4, 10);

        // A) Level 2 tired evening: 25 typo-heavy messages on ONE single date must NEVER demote!
        LearnerProfile level2 = new LearnerProfile();
        level2.initializeLevel(LearnerProfile.Level.PRACTICED);
        for (int i = 0; i < 25; i++) {
            assertNull(level2.observe(obs(4, 2, evening, 1_000L + i * 1_000L)),
                "Single tired evening must never demote Level 2 (message " + (i + 1) + ")");
        }
        assertEquals(LearnerProfile.Level.PRACTICED, level2.level());
        assertTrue(level2.ewmaBasicErrorRate() >= LearnerProfile.DEMOTE_L2_TO_L1_RATE);

        // Only on a SECOND distinct calendar day does persistent struggle trigger demotion to Level 1
        LearnerProfile.TransitionEvent demoteL2 = level2.observe(obs(4, 2, evening.plusDays(1), 90_000_000L));
        assertNotNull(demoteL2, "Second distinct day of high errors after >= 18 streak must demote Level 2 -> 1");
        assertEquals(LearnerProfile.Level.PRACTICED, demoteL2.previous());
        assertEquals(LearnerProfile.Level.DISCOVERER, demoteL2.current());
        assertFalse(demoteL2.promoted());
        assertFalse(demoteL2.firstTimeReached());

        // B) Level 3 tired evening: 25 typo-heavy messages on ONE single date must NEVER demote!
        LearnerProfile level3 = new LearnerProfile();
        level3.initializeLevel(LearnerProfile.Level.LANGUAGE_PRO);
        for (int i = 0; i < 25; i++) {
            assertNull(level3.observe(obs(4, 1, evening, 1_000L + i * 1_000L)),
                "Single tired evening must never demote Level 3 (message " + (i + 1) + ")");
        }
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, level3.level());

        // On a second distinct day, Level 3 steps down by 1 level to Level 2 (never 3 -> 1)
        LearnerProfile.TransitionEvent demoteL3 = level3.observe(obs(4, 1, evening.plusDays(1), 90_000_000L));
        assertNotNull(demoteL3, "Second distinct day of high errors must demote Level 3 -> 2");
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, demoteL3.previous());
        assertEquals(LearnerProfile.Level.PRACTICED, demoteL3.current());
        assertFalse(demoteL3.promoted());

        // C) 21-day vacation invariance: zero time-based degradation or drift
        LearnerProfile vacation = new LearnerProfile();
        LocalDate beforeHoliday = LocalDate.of(2026, 7, 1);
        for (int i = 0; i < 12; i++) {
            vacation.observe(obs(4, 0, beforeHoliday, 1_000L + i * 1_000L));
        }
        assertEquals(LearnerProfile.Level.PRACTICED, vacation.level());
        LearnerProfile.Snapshot beforeSnap = vacation.exportSnapshot();

        // 21 days later: first clean message produces identical EWMA as if it had arrived 1 second later
        LocalDate afterHoliday = beforeHoliday.plusDays(21);
        long twentyOneDaysMs = 21L * 86_400_000L;
        LearnerProfile noGap = new LearnerProfile();
        noGap.importSnapshot(beforeSnap);

        assertNull(vacation.observe(obs(4, 0, afterHoliday, 20_000L + twentyOneDaysMs)));
        assertNull(noGap.observe(obs(4, 0, beforeHoliday, 20_000L)));
        assertEquals(noGap.level(), vacation.level(), "21-day pause must not alter level");
        assertEquals(noGap.ewmaBasicErrorRate(), vacation.ewmaBasicErrorRate(), 1e-12,
            "21-day pause must produce zero time-based EWMA drift");

        // D) Post-Demotion Same-Day-Lock: after a demotion on day D, NO re-promotion on the same calendar day
        //    (prevents same-day flip-flops), but re-promotion succeeds cleanly on day D+1.
        LocalDate lockDay1 = LocalDate.of(2026, 9, 1);
        LocalDate lockDay2 = lockDay1.plusDays(1);
        LocalDate lockDay3 = lockDay1.plusDays(2);

        // D1) L2 -> L1 demotion on lockDay2
        LearnerProfile sameDayL2 = new LearnerProfile();
        sameDayL2.initializeLevel(LearnerProfile.Level.PRACTICED);
        for (int i = 0; i < 12; i++) {
            assertNull(sameDayL2.observe(obs(4, 2, lockDay1, 1_000L + i * 1_000L)));
        }
        LearnerProfile.TransitionEvent demoteOnDay2 = null;
        for (int i = 0; i < 10 && demoteOnDay2 == null; i++) {
            demoteOnDay2 = sameDayL2.observe(obs(4, 2, lockDay2, 100_000L + i * 1_000L));
        }
        assertNotNull(demoteOnDay2, "Must demote L2 -> L1 on lockDay2");
        assertFalse(demoteOnDay2.promoted());
        assertEquals(LearnerProfile.Level.DISCOVERER, sameDayL2.level());
        assertTrue(sameDayL2.exportSnapshot().lastTransitionWasDemotion,
            "Snapshot must record lastTransitionWasDemotion=true after demotion");

        // Verify snapshot round-trip preserves the same-day lock
        LearnerProfile restoredLocked = new LearnerProfile();
        restoredLocked.importSnapshot(sameDayL2.exportSnapshot());
        assertTrue(restoredLocked.exportSnapshot().lastTransitionWasDemotion);

        // Feed 40 spotless 15-word messages on the SAME calendar day (lockDay2):
        // EWMA drops far below 0.055, cooldown >= 12, streak >= 6, words >= 40 -> STILL locked!
        for (int i = 0; i < 40; i++) {
            assertNull(restoredLocked.observe(obs(15, 0, lockDay2, 200_000L + i * 1_000L)),
                "Post-demotion same-day lock must block re-promotion on lockDay2 (msg " + (i + 1) + ")");
        }
        assertEquals(LearnerProfile.Level.DISCOVERER, restoredLocked.level());
        assertTrue(restoredLocked.ewmaBasicErrorRate() <= LearnerProfile.PROMOTE_L1_TO_L2_RATE,
            "EWMA must be well below promotion rate while same-day lock holds");

        // Next calendar day (lockDay3): first clean message unlocks re-promotion immediately
        LearnerProfile.TransitionEvent nextDayRePromo = restoredLocked.observe(obs(5, 0, lockDay3, 500_000L));
        assertNotNull(nextDayRePromo, "Next calendar day must allow normal re-promotion to L2");
        assertTrue(nextDayRePromo.promoted());
        assertEquals(LearnerProfile.Level.PRACTICED, nextDayRePromo.current());
        assertFalse(restoredLocked.exportSnapshot().lastTransitionWasDemotion,
            "Promotion must clear lastTransitionWasDemotion");

        // D2) L3 -> L2 demotion on lockDay2 blocks same-day re-promotion back to L3
        LearnerProfile sameDayL3 = new LearnerProfile();
        sameDayL3.initializeLevel(LearnerProfile.Level.LANGUAGE_PRO);
        for (int i = 0; i < 12; i++) {
            assertNull(sameDayL3.observe(obs(4, 1, lockDay1, 1_000L + i * 1_000L)));
        }
        LearnerProfile.TransitionEvent demoteL3Day2 = null;
        for (int i = 0; i < 10 && demoteL3Day2 == null; i++) {
            demoteL3Day2 = sameDayL3.observe(obs(4, 1, lockDay2, 100_000L + i * 1_000L));
        }
        assertNotNull(demoteL3Day2, "Must demote L3 -> L2 on lockDay2");
        assertEquals(LearnerProfile.Level.PRACTICED, sameDayL3.level());
        for (int i = 0; i < 45; i++) {
            assertNull(sameDayL3.observe(obs(20, 0, lockDay2, 200_000L + i * 1_000L)),
                "Post-demotion same-day lock must block L2 -> L3 re-promotion on lockDay2 (msg " + (i + 1) + ")");
        }
        assertEquals(LearnerProfile.Level.PRACTICED, sameDayL3.level());
        assertTrue(sameDayL3.ewmaBasicErrorRate() <= LearnerProfile.PROMOTE_L2_TO_L3_RATE);

        LearnerProfile.TransitionEvent nextDayL3RePromo = sameDayL3.observe(obs(5, 0, lockDay3, 500_000L));
        assertNotNull(nextDayL3RePromo, "Next calendar day must allow normal re-promotion L2 -> L3");
        assertTrue(nextDayL3RePromo.promoted());
        assertFalse(nextDayL3RePromo.firstTimeReached());
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, nextDayL3RePromo.current());
    }

    // =========================================================================
    // 4. Zero-Oscillation Fuzzing Around Thresholds
    // =========================================================================

    @Test
    void invariant4_zeroOscillationFuzzingAroundThresholds() {
        LocalDate start = LocalDate.of(2026, 5, 1);

        // Fuzz around L1/L2 boundary (~6.25% error rate: 1 error every 4th 4-word message) across 150 messages & 15 days
        LearnerProfile p12 = new LearnerProfile();
        int promotions12 = 0;
        int demotions12 = 0;
        for (int i = 0; i < 150; i++) {
            int errors = (i % 4 == 0) ? 1 : 0; // 25% on 1 of 4 msgs -> average 6.25%, oscillates right across 5.5%
            LearnerProfile.TransitionEvent ev = p12.observe(obs(4, errors, start.plusDays(i / 10), i * 1000L));
            if (ev != null) {
                if (ev.promoted()) promotions12++;
                else demotions12++;
            }
        }
        assertEquals(0, Math.min(promotions12, demotions12),
            "Must have 0 flip-flops around L1/L2 boundary (promotions=" + promotions12 + ", demotions=" + demotions12 + ")");

        // Fuzz around L2/L3 boundary (~2.5% error rate: 1 error every 10th 4-word message) starting on Level 2
        LearnerProfile p23 = new LearnerProfile();
        p23.initializeLevel(LearnerProfile.Level.PRACTICED);
        int promotions23 = 0;
        int demotions23 = 0;
        for (int i = 0; i < 150; i++) {
            int errors = (i % 10 == 0) ? 1 : 0; // average 2.5%, crosses 2.0% threshold periodically
            LearnerProfile.TransitionEvent ev = p23.observe(obs(4, errors, start.plusDays(i / 10), i * 1000L));
            if (ev != null) {
                if (ev.promoted()) promotions23++;
                else demotions23++;
            }
        }
        assertEquals(0, Math.min(promotions23, demotions23),
            "Must have 0 flip-flops around L2/L3 boundary (promotions=" + promotions23 + ", demotions=" + demotions23 + ")");

        // Explicit middle hysteresis-band streak reset check on Level 2:
        // Build 10 demoteStreak messages (>= 0.085), then drop into middle band (0.020 < ewma < 0.085),
        // then resume high errors -> must require full 18 streak again, not 8!
        LearnerProfile bandCheck = new LearnerProfile();
        bandCheck.initializeLevel(LearnerProfile.Level.PRACTICED);
        for (int i = 0; i < 10; i++) {
            assertNull(bandCheck.observe(obs(4, 1, start.plusDays(i), i * 1000L)));
        }
        assertTrue(bandCheck.ewmaBasicErrorRate() >= LearnerProfile.DEMOTE_L2_TO_L1_RATE);
        // Feed clean messages until EWMA lands inside (0.020, 0.085)
        int step = 10;
        while (bandCheck.ewmaBasicErrorRate() >= LearnerProfile.DEMOTE_L2_TO_L1_RATE) {
            assertNull(bandCheck.observe(obs(4, 0, start.plusDays(step), step * 1000L)));
            step++;
        }
        assertTrue(bandCheck.ewmaBasicErrorRate() > LearnerProfile.PROMOTE_L2_TO_L3_RATE
                && bandCheck.ewmaBasicErrorRate() < LearnerProfile.DEMOTE_L2_TO_L1_RATE,
            "EWMA should be inside middle hysteresis band: " + bandCheck.ewmaBasicErrorRate());
        LearnerProfile.Snapshot midSnap = bandCheck.exportSnapshot();
        assertEquals(0, midSnap.promoteStreak, "Middle hysteresis band must reset promoteStreak");
        assertEquals(0, midSnap.demoteStreak, "Middle hysteresis band must reset demoteStreak");
        assertEquals(0, midSnap.demoteEvidenceDays, "Middle hysteresis band must reset demoteEvidenceDays");
    }

    // =========================================================================
    // 5. Gradual Multi-Week Progression (Never Skip L1 -> L3; firstTimeReached)
    // =========================================================================

    @Test
    void invariant5_gradualMultiWeekProgressionAndFirstTimeReached() {
        LearnerProfile profile = new LearnerProfile();
        LocalDate day = LocalDate.of(2026, 6, 1);

        // Even with 100% spotless writing (0 errors, 5 words/msg), promotion MUST step L1 -> L2 first, then L2 -> L3
        LearnerProfile.TransitionEvent firstPromo = null;
        LearnerProfile.TransitionEvent secondPromo = null;
        for (int i = 0; i < 40; i++) {
            LocalDate msgDay = day.plusDays(i / 3); // spread across ~2 weeks
            LearnerProfile.TransitionEvent ev = profile.observe(obs(5, 0, msgDay, (i + 1) * 60_000L));
            if (ev != null) {
                if (firstPromo == null) {
                    firstPromo = ev;
                } else if (secondPromo == null) {
                    secondPromo = ev;
                } else {
                    fail("Unexpected third transition during spotless progression: " + ev);
                }
            }
        }

        assertNotNull(firstPromo, "Must reach Level 2");
        assertEquals(LearnerProfile.Level.DISCOVERER, firstPromo.previous());
        assertEquals(LearnerProfile.Level.PRACTICED, firstPromo.current(), "Must never jump directly from L1 to L3");
        assertTrue(firstPromo.promoted());
        assertTrue(firstPromo.firstTimeReached(), "First time reaching Level 2 must set firstTimeReached=true");

        assertNotNull(secondPromo, "Must reach Level 3 after >= 25 messages & >= 100 words & cooldown");
        assertEquals(LearnerProfile.Level.PRACTICED, secondPromo.previous());
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, secondPromo.current());
        assertTrue(secondPromo.promoted());
        assertTrue(secondPromo.firstTimeReached(), "First time reaching Level 3 must set firstTimeReached=true");
        assertEquals(3, profile.highestLevelReached());

        // Now simulate a genuine multi-day slump -> demote L3 -> L2, then recover -> re-promote L2 -> L3
        LocalDate slumpStart = day.plusDays(20);
        LearnerProfile.TransitionEvent demotion = null;
        for (int i = 0; i < 35 && demotion == null; i++) {
            demotion = profile.observe(obs(4, 2, slumpStart.plusDays(i / 6), 10_000_000L + i * 1000L));
        }
        assertNotNull(demotion, "Multi-day slump must eventually demote L3 -> L2");
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, demotion.previous());
        assertEquals(LearnerProfile.Level.PRACTICED, demotion.current());
        assertFalse(demotion.promoted());
        assertFalse(demotion.firstTimeReached());
        assertEquals(3, profile.highestLevelReached(), "highestLevelReached must never decrease on demotion");

        // Recover back to Level 3: firstTimeReached MUST now be false!
        LocalDate recoverStart = slumpStart.plusDays(10);
        LearnerProfile.TransitionEvent rePromo = null;
        for (int i = 0; i < 90 && rePromo == null; i++) {
            rePromo = profile.observe(obs(5, 0, recoverStart.plusDays(i / 5), 20_000_000L + i * 1000L));
        }
        assertNotNull(rePromo, "Sustained spotless writing must re-promote L2 -> L3");
        assertEquals(LearnerProfile.Level.PRACTICED, rePromo.previous());
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, rePromo.current());
        assertTrue(rePromo.promoted());
        assertFalse(rePromo.firstTimeReached(), "Re-reaching Level 3 must set firstTimeReached=false");
    }

    // =========================================================================
    // 6. JSON Privacy Whitelist & Corrupt/NaN/Out-of-Bounds Snapshot Resilience
    // =========================================================================

    @Test
    void invariant6_jsonPrivacyWhitelistAndCorruptSnapshotResilience() {
        LearnerProfile profile = new LearnerProfile();
        LocalDate day = LocalDate.of(2026, 8, 15);
        Map<LearnerProfile.ErrorCategory, Integer> cats = new EnumMap<>(LearnerProfile.ErrorCategory.class);
        cats.put(LearnerProfile.ErrorCategory.BASIC_PHONETIC, 2);
        cats.put(LearnerProfile.ErrorCategory.CONFUSION_PAIR, 1);
        profile.observe(new LearnerProfile.Observation(5, 2, 1, cats, 12345L, day));

        LearnerProfile.Snapshot exported = profile.exportSnapshot();
        String json = GSON.toJson(exported);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();

        Set<String> allowedKeys = Set.of(
            "schemaVersion", "level", "highestLevelReached",
            "ewmaBasicErrorRate", "ewmaRawSum", "ewmaWeightSum",
            "qualifiedMessages", "totalWordsObserved",
            "promoteStreak", "demoteStreak", "messagesSinceLastTransition",
            "lastTransitionDate", "lastTransitionWasDemotion",
            "lastDemoteEvidenceDate", "demoteEvidenceDays",
            "categoryCounts"
        );
        assertEquals(allowedKeys, root.keySet(), "Snapshot JSON must contain exclusively whitelisted privacy-safe keys");

        // Verify field value types: dates are empty or ISO YYYY-MM-DD, categoryCounts keys are valid enums
        for (String dateKey : List.of("lastTransitionDate", "lastDemoteEvidenceDate")) {
            String v = root.get(dateKey).getAsString();
            assertTrue(v.isEmpty() || v.matches("\\d{4}-\\d{2}-\\d{2}"),
                "Date field '" + dateKey + "' must be empty or strict ISO date, got: " + v);
        }
        JsonObject catObj = root.getAsJsonObject("categoryCounts");
        for (Map.Entry<String, JsonElement> e : catObj.entrySet()) {
            assertDoesNotThrow(() -> LearnerProfile.ErrorCategory.valueOf(e.getKey()),
                "Category key must be a valid ErrorCategory enum name: " + e.getKey());
            assertTrue(e.getValue().getAsInt() > 0);
        }

        // Clean round-trip preserves exact state
        LearnerProfile restored = new LearnerProfile();
        restored.importSnapshot(GSON.fromJson(json, LearnerProfile.Snapshot.class));
        assertEquals(profile.level(), restored.level());
        assertEquals(profile.ewmaBasicErrorRate(), restored.ewmaBasicErrorRate(), 1e-12);
        assertEquals(profile.qualifiedMessages(), restored.qualifiedMessages());
        assertEquals(profile.totalWordsObserved(), restored.totalWordsObserved());
        assertEquals(profile.categoryCountsSnapshot(), restored.categoryCountsSnapshot());

        // Corrupt / NaN / Infinite / negative / out-of-bounds / injected-text snapshot must sanitize cleanly
        LearnerProfile.Snapshot corrupt = new LearnerProfile.Snapshot();
        corrupt.level = 999;
        corrupt.highestLevelReached = -5;
        corrupt.ewmaBasicErrorRate = Double.NaN;
        corrupt.ewmaRawSum = Double.POSITIVE_INFINITY;
        corrupt.ewmaWeightSum = -10.0;
        corrupt.qualifiedMessages = -42;
        corrupt.totalWordsObserved = -100;
        corrupt.promoteStreak = -3;
        corrupt.demoteStreak = -7;
        corrupt.messagesSinceLastTransition = -9;
        corrupt.lastTransitionDate = "SpielerMax: hallo geheimer chat";
        corrupt.lastTransitionWasDemotion = true;
        corrupt.lastDemoteEvidenceDate = "mc.example.de:25565";
        corrupt.demoteEvidenceDays = -2;
        corrupt.categoryCounts = new LinkedHashMap<>();
        corrupt.categoryCounts.put("BASIC_PHONETIC", 4);
        corrupt.categoryCounts.put("SECRET_WORD_LEAK", 99);
        corrupt.categoryCounts.put("CONFUSION_PAIR", -5);

        LearnerProfile sanitized = new LearnerProfile();
        sanitized.importSnapshot(corrupt);
        assertEquals(LearnerProfile.Level.LANGUAGE_PRO, sanitized.level(), "level=999 clamps to 3");
        assertEquals(3, sanitized.highestLevelReached(), "highestLevelReached must be >= current level");
        assertTrue(Double.isFinite(sanitized.ewmaBasicErrorRate())
                && sanitized.ewmaBasicErrorRate() >= 0.0
                && sanitized.ewmaBasicErrorRate() <= 1.0,
            "Corrupt EWMA must be clamped to finite [0,1]");
        assertEquals(0, sanitized.qualifiedMessages());
        assertEquals(0, sanitized.totalWordsObserved());
        assertEquals(Map.of(LearnerProfile.ErrorCategory.BASIC_PHONETIC, 4), sanitized.categoryCountsSnapshot(),
            "Non-enum keys and negative counts must be stripped on import");

        LearnerProfile.Snapshot afterSanitize = sanitized.exportSnapshot();
        assertEquals("", afterSanitize.lastTransitionDate, "Non-ISO strings in lastTransitionDate must be wiped");
        assertFalse(afterSanitize.lastTransitionWasDemotion,
            "lastTransitionWasDemotion must reset when lastTransitionDate is invalid");
        assertEquals("", afterSanitize.lastDemoteEvidenceDate, "Non-ISO strings in lastDemoteEvidenceDate must be wiped");
        assertEquals(0, afterSanitize.demoteEvidenceDays);

        // Null snapshot resets cleanly to Level 1
        sanitized.importSnapshot(null);
        assertEquals(LearnerProfile.Level.DISCOVERER, sanitized.level());
        assertEquals(1, sanitized.highestLevelReached());
    }

    // =========================================================================
    // 7. Strictness & adaptiveScaffolding Matrix
    // =========================================================================

    @Test
    void invariant7_strictnessAndAdaptiveScaffoldingMatrix() {
        // STRICT -> ALWAYS 3 regardless of profileLevel or adaptive flag
        for (int lvl : new int[]{-1, 1, 2, 3, 99}) {
            assertEquals(3, LearnerProfile.effectiveLevel(lvl, SpellEngine.Strictness.STRICT, true));
            assertEquals(3, LearnerProfile.effectiveLevel(lvl, SpellEngine.Strictness.STRICT, false));
        }

        // adaptive=false -> RELAXED gives 2, NORMAL gives 3
        for (int lvl : new int[]{1, 2, 3}) {
            assertEquals(2, LearnerProfile.effectiveLevel(lvl, SpellEngine.Strictness.RELAXED, false));
            assertEquals(3, LearnerProfile.effectiveLevel(lvl, SpellEngine.Strictness.NORMAL, false));
        }

        // adaptive=true + NORMAL -> clamped profileLevel (1..3)
        assertEquals(1, LearnerProfile.effectiveLevel(0, SpellEngine.Strictness.NORMAL, true));
        assertEquals(1, LearnerProfile.effectiveLevel(1, SpellEngine.Strictness.NORMAL, true));
        assertEquals(2, LearnerProfile.effectiveLevel(2, SpellEngine.Strictness.NORMAL, true));
        assertEquals(3, LearnerProfile.effectiveLevel(3, SpellEngine.Strictness.NORMAL, true));
        assertEquals(3, LearnerProfile.effectiveLevel(5, SpellEngine.Strictness.NORMAL, true));

        // adaptive=true + RELAXED -> Math.min(2, clamped)
        assertEquals(1, LearnerProfile.effectiveLevel(1, SpellEngine.Strictness.RELAXED, true));
        assertEquals(2, LearnerProfile.effectiveLevel(2, SpellEngine.Strictness.RELAXED, true));
        assertEquals(2, LearnerProfile.effectiveLevel(3, SpellEngine.Strictness.RELAXED, true));

        // Rule-tier helper checks (including null/empty -> 1, unknown -> 3)
        assertEquals(1, LearnerProfile.requiredLevelForRule(null));
        assertEquals(1, LearnerProfile.requiredLevelForRule(""));
        assertEquals(3, LearnerProfile.requiredLevelForRule("future_unknown_rule"));
        assertFalse(LearnerProfile.isValidCompoundJoinEnabled(1));
        assertFalse(LearnerProfile.isValidCompoundJoinEnabled(2));
        assertTrue(LearnerProfile.isValidCompoundJoinEnabled(3));

        // SpellEngine effectiveScaffoldingLevel() wiring
        try {
            engine.setAdaptiveScaffolding(true);
            engine.setStrictness(SpellEngine.Strictness.NORMAL);
            engine.setScaffoldingLevel(1);
            assertEquals(1, engine.effectiveScaffoldingLevel());
            engine.setStrictness(SpellEngine.Strictness.STRICT);
            assertEquals(3, engine.effectiveScaffoldingLevel());
            engine.setStrictness(SpellEngine.Strictness.RELAXED);
            engine.setScaffoldingLevel(3);
            assertEquals(2, engine.effectiveScaffoldingLevel());
            engine.setAdaptiveScaffolding(false);
            engine.setStrictness(SpellEngine.Strictness.NORMAL);
            engine.setScaffoldingLevel(1);
            assertEquals(3, engine.effectiveScaffoldingLevel());
        } finally {
            engine.setAdaptiveScaffolding(true);
            engine.setStrictness(SpellEngine.Strictness.NORMAL);
            engine.setScaffoldingLevel(3);
        }
    }

    // =========================================================================
    // 8. End-to-End SpellEngine Integration Across All 3 Levels & All 17 Rules
    // =========================================================================

    @Test
    void invariant8_endToEndSpellEngineScaffoldingAcrossAll17Rules() {
        try {
            engine.setAdaptiveScaffolding(true);
            engine.setStrictness(SpellEngine.Strictness.NORMAL);

            // --- LEVEL 1 (DISCOVERER): Basic typos & misspelled split compounds only ---
            engine.setScaffoldingLevel(1);
            assertEquals(1, engine.effectiveScaffoldingLevel());

            // Basic spelling typos MUST still be caught on Level 1
            List<SpellEngine.Issue> basicHeuser = engine.checkMessage("ich baue heuser im dorf", List.of());
            assertTrue(basicHeuser.stream().anyMatch(i -> i.typed().equals("heuser")
                    && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("Häuser")),
                () -> "Level 1 must still flag basic typo 'heuser', got " + basicHeuser);

            List<SpellEngine.Issue> basicSchuhle = engine.checkMessage("ich gehe in die schuhle", List.of());
            assertTrue(basicSchuhle.stream().anyMatch(i -> i.typed().equals("schuhle")
                    && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("Schule")),
                () -> "Level 1 must still flag basic typo 'schuhle', got " + basicSchuhle);

            // Misspelled 2-word split compound ("fer schlafen" -> "verschlafen") uses tryJoinCompound and MUST still fire on Level 1
            List<SpellEngine.Issue> splitMisspelled = engine.checkMessage("ich habe fer schlafen", List.of());
            assertTrue(splitMisspelled.stream().anyMatch(i -> i.joinedCompound()
                    && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("verschlafen")),
                () -> "Level 1 must still join misspelled compound 'fer schlafen', got " + splitMisspelled);

            // NONE of the 17 contextual rules may fire on Level 1
            for (String[] tc : TIER_2_RULE_CASES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], List.of());
                assertTrue(issues.stream().noneMatch(i -> tc[3].equals(i.ruleId())),
                    () -> "Level 1 must NOT fire Tier-2 rule " + tc[3] + " on '" + tc[0] + "', got " + issues);
            }
            for (String[] tc : TIER_3_RULE_CASES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], List.of());
                assertTrue(issues.stream().noneMatch(i -> tc[3].equals(i.ruleId())),
                    () -> "Level 1 must NOT fire Tier-3 rule " + tc[3] + " on '" + tc[0] + "', got " + issues);
            }

            // Valid 2-word compound joining must NOT fire on Level 1
            assertTrue(engine.checkMessage("mein diamant schwert", List.of()).stream().noneMatch(SpellEngine.Issue::joinedCompound),
                "Level 1 must NOT trigger tryJoinValidCompound for 'mein diamant schwert'");
            assertTrue(engine.checkMessage("das nether portal", List.of()).stream().noneMatch(SpellEngine.Issue::joinedCompound),
                "Level 1 must NOT trigger tryJoinValidCompound for 'das nether portal'");

            // --- LEVEL 2 (PRACTICED): All 8 Tier-2 rules fire, 0 of 9 Tier-3 rules, NO valid compound join ---
            engine.setScaffoldingLevel(2);
            assertEquals(2, engine.effectiveScaffoldingLevel());

            for (String[] tc : TIER_2_RULE_CASES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], List.of());
                assertTrue(issues.stream().anyMatch(i -> tc[1].equals(i.typed())
                        && tc[3].equals(i.ruleId())
                        && !i.suggestions().isEmpty()
                        && tc[2].equals(i.suggestions().get(0).word())),
                    () -> "Level 2 MUST fire Tier-2 rule " + tc[3] + " (" + tc[1] + " -> " + tc[2] + ") on '" + tc[0] + "', got " + issues);
            }
            for (String[] tc : TIER_3_RULE_CASES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], List.of());
                assertTrue(issues.stream().noneMatch(i -> tc[3].equals(i.ruleId())),
                    () -> "Level 2 must NOT fire Tier-3 rule " + tc[3] + " on '" + tc[0] + "', got " + issues);
            }
            assertTrue(engine.checkMessage("mein diamant schwert", List.of()).stream().noneMatch(SpellEngine.Issue::joinedCompound),
                "Level 2 must NOT trigger tryJoinValidCompound for 'mein diamant schwert'");
            assertTrue(engine.checkMessage("das nether portal", List.of()).stream().noneMatch(SpellEngine.Issue::joinedCompound),
                "Level 2 must NOT trigger tryJoinValidCompound for 'das nether portal'");

            // --- LEVEL 3 (LANGUAGE_PRO): All 17 contextual rules + tryJoinValidCompound fire ---
            engine.setScaffoldingLevel(3);
            assertEquals(3, engine.effectiveScaffoldingLevel());

            for (String[] tc : TIER_2_RULE_CASES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], List.of());
                assertTrue(issues.stream().anyMatch(i -> tc[1].equals(i.typed())
                        && tc[3].equals(i.ruleId())
                        && !i.suggestions().isEmpty()
                        && tc[2].equals(i.suggestions().get(0).word())),
                    () -> "Level 3 MUST fire Tier-2 rule " + tc[3] + " on '" + tc[0] + "', got " + issues);
            }
            for (String[] tc : TIER_3_RULE_CASES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], List.of());
                assertTrue(issues.stream().anyMatch(i -> tc[1].equals(i.typed())
                        && tc[3].equals(i.ruleId())
                        && !i.suggestions().isEmpty()
                        && tc[2].equals(i.suggestions().get(0).word())),
                    () -> "Level 3 MUST fire Tier-3 rule " + tc[3] + " (" + tc[1] + " -> " + tc[2] + ") on '" + tc[0] + "', got " + issues);
            }
            List<SpellEngine.Issue> diaJoin = engine.checkMessage("mein diamant schwert", List.of());
            assertTrue(diaJoin.stream().anyMatch(i -> i.joinedCompound()
                    && !i.suggestions().isEmpty() && "Diamantschwert".equals(i.suggestions().get(0).word())),
                () -> "Level 3 MUST trigger tryJoinValidCompound for 'mein diamant schwert', got " + diaJoin);
            List<SpellEngine.Issue> netherJoin = engine.checkMessage("das nether portal", List.of());
            assertTrue(netherJoin.stream().anyMatch(i -> i.joinedCompound()
                    && !i.suggestions().isEmpty() && "Netherportal".equals(i.suggestions().get(0).word())),
                () -> "Level 3 MUST trigger tryJoinValidCompound for 'das nether portal', got " + netherJoin);
        } finally {
            engine.setAdaptiveScaffolding(true);
            engine.setStrictness(SpellEngine.Strictness.NORMAL);
            engine.setScaffoldingLevel(3);
        }
    }
}
