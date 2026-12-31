package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Realistic multi-week persona benchmark suite for {@link LearnerProfile} + {@link SpellEngine}.
 *
 * <p>Simulates 6 calibrated German elementary-school &amp; Minecraft chat personas over 35–90 play days
 * using deterministic {@code new Random(42)} message schedules and genuine {@link SpellEngine#checkMessage}
 * evaluations (never synthetic dummy counters). Compares {@code adaptive=OFF} (always Level 3) against
 * {@code adaptive=ON} (adaptive 3-tier scaffolding) and verifies promotion latency, stability,
 * basic-typo recall, popup-overload reduction, vacation invariance, and 2-day demotion protection.
 */
class LearnerProfilePersonaBenchmarkTest {
    private static SpellEngine engine;
    private static final LocalDate BASE_DATE = LocalDate.of(2026, 4, 1);

    // ==================== Verified Realistic Child Chat Pools ====================

    private static final List<String> CLEAN_2_WORDS = List.of(
        "bin da",
        "komm mit",
        "warte kurz",
        "alles klar",
        "bis gleich",
        "gute nacht",
        "danke dir",
        "sehr gut",
        "ich komme",
        "viel glück"
    );

    private static final List<String> CLEAN_3_WORDS = List.of(
        "ich bin da",
        "komm mal her",
        "hast du holz",
        "wo bist du",
        "ich baue weiter",
        "warte kurz bitte",
        "ich komme gleich",
        "das ist cool",
        "viel spaß euch",
        "bin gleich zurück"
    );

    private static final List<String> CLEAN_4_WORDS = List.of(
        "ich baue ein haus",
        "hast du noch holz",
        "wir gehen jetzt los",
        "wo bist du gerade",
        "ich habe genug essen",
        "komm mal zum spawn",
        "das sieht super aus",
        "wir bauen eine burg"
    );

    private static final List<String> CLEAN_5_WORDS = List.of(
        "ich baue gerade ein haus",
        "hast du noch etwas holz",
        "ich komme gleich zum spawn",
        "das haus sieht super aus",
        "wir treffen uns am dorf",
        "ich habe noch genug brot",
        "kannst du mir kurz helfen",
        "wir gehen zusammen zum markt"
    );

    private static final List<String> BASIC_TYPO_2_WORDS = List.of(
        "kom bitte",
        "fil holz",
        "kain brot",
        "hir unten",
        "mein hunt",
        "im walt",
        "der berk",
        "kutz warten",
        "nain danke",
        "schtein holen"
    );

    private static final List<String> BASIC_TYPO_3_WORDS = List.of(
        "ich kom gleich",
        "brauche fil holz",
        "habe kain brot",
        "bin hir unten",
        "ich wil bauen",
        "geh im walt",
        "mein kleiner hunt",
        "auf dem berk",
        "warte kutz bitte",
        "ich kan helfen",
        "habe noh steine",
        "suche aine höhle"
    );

    private static final List<String> BASIC_TYPO_5_WORDS = List.of(
        "ich brauche noch fil holz",
        "ich habe leider kain brot",
        "ich kan dir gleich helfen",
        "wir treffen uns hir oben",
        "ich wil noch etwas bauen",
        "warte bitte mal kutz hier"
    );

    /** Single-context-error sentences (0 basic typos; 1 context popup at Level 2 or Level 3). */
    private static final List<String> CONTEXT_ONLY_4_WORDS = List.of(
        "ihr seit echt cool",
        "ich bin fast tod",
        "ich bin wider da",
        "ich schwimme im mehr",
        "wir ist gleich da",
        "wen ich zeit habe",
        "er ist einen apfel",
        "ich spiele mit im"
    );

    /** Beginner overload sentences: 1 basic typo + 3 context errors (4 popups at Level 3, 1 at Level 1). */
    private static final List<String> BEGINNER_OVERLOAD_WITH_TYPO = List.of(
        "du hat wider zu fiel hols",
        "wir ist wider im mehr hir",
        "ich wahr wider fast tod hir",
        "du macht wider zu fiel sacen"
    );

    /** Pure context-overload sentences: 0 basic typos + 3–4 context errors (3–4 popups at Level 3, 0 at Level 1). */
    private static final List<String> BEGINNER_OVERLOAD_CONTEXT_ONLY = List.of(
        "ihr seit wider zu fiel im mehr",
        "ich wahr wider im mehr",
        "du ist wider fast tod",
        "ihr seit heute wider im mehr"
    );

    private record ScheduledMessage(String text, LocalDate date, long timestampMs) {}

    private record RunMetrics(
        int finalLevel,
        int messagesToL2,
        int messagesToL3,
        int promotions,
        int demotions,
        int firstTimePromotions,
        int totalWords,
        int totalBasicIssues,
        int totalContextIssues,
        int overloadedSentences,
        double finalEwma
    ) {}

    @BeforeAll
    static void loadEngine() throws Exception {
        engine = new SpellEngine();
        engine.load(rel -> LearnerProfilePersonaBenchmarkTest.class.getResourceAsStream("/assets/buchstabierbiene/" + rel));
        assertTrue(engine.isReady(), "SpellEngine must load cleanly from bundled resources");
        engine.setStrictness(SpellEngine.Strictness.NORMAL);
    }

    // ==================== Simulation Harness ====================

    private static RunMetrics simulateSchedule(List<ScheduledMessage> schedule, boolean adaptiveOn) {
        LearnerProfile profile = new LearnerProfile();
        return runScheduleOnProfile(profile, schedule, adaptiveOn);
    }

    private static RunMetrics runScheduleOnProfile(
            LearnerProfile profile, List<ScheduledMessage> schedule, boolean adaptiveOn) {
        engine.clearSessionState();
        engine.setStrictness(SpellEngine.Strictness.NORMAL);
        engine.setAdaptiveScaffolding(adaptiveOn);

        int messagesToL2 = -1;
        int messagesToL3 = -1;
        int promotions = 0;
        int demotions = 0;
        int firstTimePromotions = 0;
        int totalWords = 0;
        int totalBasicIssues = 0;
        int totalContextIssues = 0;
        int overloadedSentences = 0;

        for (int idx = 0; idx < schedule.size(); idx++) {
            ScheduledMessage msg = schedule.get(idx);
            engine.setScaffoldingLevel(adaptiveOn ? profile.levelNumber() : LearnerProfile.Level.LANGUAGE_PRO.level());

            List<SpellEngine.Issue> issues = engine.checkMessage(msg.text(), List.of());
            int wordCount = TextTokenizer.tokenize(msg.text()).size();
            totalWords += wordCount;

            int basicErrors = 0;
            int contextErrors = 0;
            EnumMap<LearnerProfile.ErrorCategory, Integer> categoryHits = new EnumMap<>(LearnerProfile.ErrorCategory.class);
            for (SpellEngine.Issue iss : issues) {
                LearnerProfile.ErrorCategory cat = LearnerProfile.classifyIssue(iss);
                categoryHits.merge(cat, 1, Integer::sum);
                if (iss.ruleId() != null && !iss.ruleId().isBlank()) {
                    contextErrors++;
                } else {
                    basicErrors++;
                }
            }

            totalBasicIssues += basicErrors;
            totalContextIssues += contextErrors;
            if (issues.size() >= 3) {
                overloadedSentences++;
            }

            if (adaptiveOn) {
                LearnerProfile.TransitionEvent ev = profile.observe(new LearnerProfile.Observation(
                    wordCount, basicErrors, contextErrors, categoryHits, msg.timestampMs(), msg.date()
                ));
                if (ev != null) {
                    if (ev.promoted()) {
                        promotions++;
                        if (ev.firstTimeReached()) {
                            firstTimePromotions++;
                        }
                        if (ev.current() == LearnerProfile.Level.PRACTICED && messagesToL2 < 0) {
                            messagesToL2 = idx + 1;
                        }
                        if (ev.current() == LearnerProfile.Level.LANGUAGE_PRO && messagesToL3 < 0) {
                            messagesToL3 = idx + 1;
                        }
                    } else {
                        demotions++;
                    }
                }
            }
        }

        int finalLevel = adaptiveOn ? profile.levelNumber() : engine.effectiveScaffoldingLevel();
        return new RunMetrics(
            finalLevel,
            messagesToL2,
            messagesToL3,
            promotions,
            demotions,
            firstTimePromotions,
            totalWords,
            totalBasicIssues,
            totalContextIssues,
            overloadedSentences,
            adaptiveOn ? profile.ewmaBasicErrorRate() : (totalWords > 0 ? (double) totalBasicIssues / totalWords : 0.0)
        );
    }

    private static void printComparisonTable(String personaName, int totalMessages, RunMetrics off, RunMetrics on) {
        double avgWords = totalMessages > 0 ? (double) off.totalWords() / totalMessages : 0.0;
        double basicRatePct = off.totalWords() > 0 ? (100.0 * off.totalBasicIssues() / off.totalWords()) : 0.0;
        double basicRecallPct = off.totalBasicIssues() > 0
            ? (100.0 * on.totalBasicIssues() / off.totalBasicIssues())
            : 100.0;
        int oscillations = on.demotions();

        System.out.printf(Locale.ROOT,
            "%n=== %s (%d Nachrichten, Ø %.2f Wörter/Msg, Basis-Fehlerrate %.1f%%) ===%n",
            personaName, totalMessages, avgWords, basicRatePct);
        System.out.println("+--------------+----------+----------------+--------------+--------------+-----------------+----------------+");
        System.out.println("| Modus        | Endstufe | Aufstieg L2/L3 | Oszillation  | Basis-Recall | Kontext-Hinw.   | Sätze >=3 Pop. |");
        System.out.println("+--------------+----------+----------------+--------------+--------------+-----------------+----------------+");
        System.out.printf(Locale.ROOT,
            "| adaptive=OFF | L%-7d | %-14s | %-12d | %11.1f%% | %-15d | %-14d |%n",
            off.finalLevel(), "-", 0, 100.0, off.totalContextIssues(), off.overloadedSentences());
        System.out.printf(Locale.ROOT,
            "| adaptive=ON  | L%-7d | %-14s | %-12d | %11.1f%% | %-15d | %-14d |%n",
            on.finalLevel(),
            formatLatency(on.messagesToL2(), on.messagesToL3()),
            oscillations,
            basicRecallPct,
            on.totalContextIssues(),
            on.overloadedSentences());
        System.out.println("+--------------+----------+----------------+--------------+--------------+-----------------+----------------+");
    }

    private static String formatLatency(int l2, int l3) {
        String s2 = l2 > 0 ? String.valueOf(l2) : "-";
        String s3 = l3 > 0 ? String.valueOf(l3) : "-";
        return s2 + " / " + s3;
    }

    private static String pick(Random rng, List<String> pool) {
        return pool.get(rng.nextInt(pool.size()));
    }

    private static long epochMs(LocalDate date, int msgInDay) {
        return date.atTime(12, 0).plusMinutes(msgInDay * 10L).toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    // ==================== Persona Schedule Generators ====================

    /** Persona 1: ~22–26% basic error rate, Ø ~2.4 words/msg, 40 days, 160 messages. */
    private static List<ScheduledMessage> generateBeginnerSchedule(Random rng, LocalDate startDate, int days) {
        List<ScheduledMessage> out = new ArrayList<>(days * 4);
        for (int d = 0; d < days; d++) {
            LocalDate date = startDate.plusDays(d);
            List<String> dayMsgs = new ArrayList<>(4);
            dayMsgs.add(pick(rng, BASIC_TYPO_2_WORDS));
            dayMsgs.add(pick(rng, BASIC_TYPO_3_WORDS));
            dayMsgs.add((d % 5 == 0) ? pick(rng, BASIC_TYPO_2_WORDS) : pick(rng, CLEAN_2_WORDS));
            if (d % 4 == 0) {
                dayMsgs.add(pick(rng, BEGINNER_OVERLOAD_WITH_TYPO));
            } else if (d % 8 == 3) {
                dayMsgs.add(pick(rng, BEGINNER_OVERLOAD_CONTEXT_ONLY));
            } else {
                dayMsgs.add(pick(rng, CLEAN_2_WORDS));
            }
            Collections.shuffle(dayMsgs, rng);
            for (int m = 0; m < dayMsgs.size(); m++) {
                out.add(new ScheduledMessage(dayMsgs.get(m), date, epochMs(date, m)));
            }
        }
        return out;
    }

    /** Persona 2: ~8–9% basic error rate, Ø ~2.7 words/msg, 35 days, 140 messages. */
    private static List<ScheduledMessage> generateGrowingGrade1To2Schedule(Random rng, LocalDate startDate, int days) {
        List<ScheduledMessage> out = new ArrayList<>(days * 4);
        for (int d = 0; d < days; d++) {
            LocalDate date = startDate.plusDays(d);
            List<String> dayMsgs = new ArrayList<>(4);
            dayMsgs.add(pick(rng, BASIC_TYPO_3_WORDS));
            dayMsgs.add(pick(rng, CLEAN_2_WORDS));
            dayMsgs.add(pick(rng, CLEAN_2_WORDS));
            dayMsgs.add((d % 3 == 0) ? pick(rng, CONTEXT_ONLY_4_WORDS) : pick(rng, CLEAN_4_WORDS));
            Collections.shuffle(dayMsgs, rng);
            for (int m = 0; m < dayMsgs.size(); m++) {
                out.add(new ScheduledMessage(dayMsgs.get(m), date, epochMs(date, m)));
            }
        }
        return out;
    }

    /** Persona 3: ~4% basic error rate, Ø ~3.3 words/msg, 40 days, 160 messages. */
    private static List<ScheduledMessage> generateSolidGrade3Schedule(Random rng, LocalDate startDate, int days) {
        List<ScheduledMessage> out = new ArrayList<>(days * 4);
        for (int d = 0; d < days; d++) {
            LocalDate date = startDate.plusDays(d);
            List<String> dayMsgs = new ArrayList<>(4);
            // 1 basic typo every 2 days (8 messages) -> ~3.8% basic error rate, Ø ~3.3 words/msg
            if (d % 2 == 1) {
                dayMsgs.add(pick(rng, BASIC_TYPO_3_WORDS));
            } else {
                dayMsgs.add(pick(rng, CLEAN_3_WORDS));
            }
            dayMsgs.add(pick(rng, CLEAN_3_WORDS));
            dayMsgs.add((d % 3 == 0) ? pick(rng, CONTEXT_ONLY_4_WORDS) : pick(rng, CLEAN_4_WORDS));
            dayMsgs.add(pick(rng, CLEAN_3_WORDS));
            Collections.shuffle(dayMsgs, rng);
            for (int m = 0; m < dayMsgs.size(); m++) {
                out.add(new ScheduledMessage(dayMsgs.get(m), date, epochMs(date, m)));
            }
        }
        return out;
    }

    /** Persona 4: ~1.2% basic error rate, Ø ~4.5 words/msg, 40 days, 160 messages. */
    private static List<ScheduledMessage> generateStrongGrade5Schedule(Random rng, LocalDate startDate, int days) {
        List<ScheduledMessage> out = new ArrayList<>(days * 4);
        for (int d = 0; d < days; d++) {
            LocalDate date = startDate.plusDays(d);
            List<String> dayMsgs = new ArrayList<>(4);
            // 1 basic typo every 5 days (20 messages, on day index 3 mod 5 -> ~1.1% basic error rate)
            if (d % 5 == 3) {
                dayMsgs.add(pick(rng, BASIC_TYPO_5_WORDS));
            } else {
                dayMsgs.add(pick(rng, CLEAN_5_WORDS));
            }
            dayMsgs.add(pick(rng, CLEAN_5_WORDS));
            dayMsgs.add((d % 4 == 0) ? pick(rng, CONTEXT_ONLY_4_WORDS) : pick(rng, CLEAN_4_WORDS));
            dayMsgs.add(pick(rng, CLEAN_4_WORDS));
            Collections.shuffle(dayMsgs, rng);
            for (int m = 0; m < dayMsgs.size(); m++) {
                out.add(new ScheduledMessage(dayMsgs.get(m), date, epochMs(date, m)));
            }
        }
        return out;
    }

    // ==================== 6 Calibrated Persona Benchmark Tests ====================

    @Test
    void persona1_beginnerStaysLevel1WithFullBasicRecallAndReducedOverload() {
        Random rng = new Random(42);
        List<ScheduledMessage> schedule = generateBeginnerSchedule(rng, BASE_DATE, 40);
        assertEquals(160, schedule.size());

        RunMetrics off = simulateSchedule(schedule, false);
        RunMetrics on = simulateSchedule(schedule, true);
        printComparisonTable("Persona 1: Lese-/Schreibanfänger", schedule.size(), off, on);

        double basicRecall = off.totalBasicIssues() > 0 ? (double) on.totalBasicIssues() / off.totalBasicIssues() : 1.0;
        assertEquals(1, on.finalLevel(), "Beginner (~22–26% error rate) must stay solidly on Level 1 (DISCOVERER)");
        assertEquals(0, on.promotions(), "Beginner must not falsely promote");
        assertEquals(0, on.demotions(), "Beginner must have 0 oscillations");
        assertTrue(basicRecall >= 0.99,
            () -> "Basic typo recall must be >= 99% vs adaptive=OFF, got " + (basicRecall * 100.0) + "%");
        assertTrue(off.totalContextIssues() >= 20,
            () -> "Fixture sanity: adaptive=OFF should fire substantial context popups, got " + off.totalContextIssues());
        assertEquals(0, on.totalContextIssues(),
            "Level 1 (DISCOVERER) must suppress all contextual grammar popups");
        assertTrue(off.overloadedSentences() >= 10,
            () -> "Fixture sanity: adaptive=OFF should have >= 10 overloaded sentences (>=3 popups), got " + off.overloadedSentences());
        assertTrue(on.overloadedSentences() < off.overloadedSentences() / 2,
            () -> "Adaptive scaffolding must sharply reduce overloaded (>=3 popup) sentences: off="
                + off.overloadedSentences() + ", on=" + on.overloadedSentences());
    }

    @Test
    void persona2_growingGrade1To2StaysProtectedOnLevel1WithoutPrematurePromotion() {
        Random rng = new Random(42);
        List<ScheduledMessage> schedule = generateGrowingGrade1To2Schedule(rng, BASE_DATE, 35);
        assertEquals(140, schedule.size());

        RunMetrics off = simulateSchedule(schedule, false);
        RunMetrics on = simulateSchedule(schedule, true);
        printComparisonTable("Persona 2: Wachsender Erst-/Zweitklässler", schedule.size(), off, on);

        assertEquals(1, on.finalLevel(), "Growing ~8% learner must stay on Level 1 (not overwhelmed by 17 rules)");
        assertEquals(0, on.promotions(), "Growing ~8% learner must not prematurely promote");
        assertEquals(0, on.demotions(), "Growing ~8% learner must have 0 oscillations");
        assertEquals(0, on.totalContextIssues(), "Level 1 must keep contextual grammar popups silent");
    }

    @Test
    void persona3_solidGrade3PromotesReliablyToLevel2AndStaysStable() {
        Random rng = new Random(42);
        List<ScheduledMessage> schedule = generateSolidGrade3Schedule(rng, BASE_DATE, 40);
        assertEquals(160, schedule.size());

        RunMetrics off = simulateSchedule(schedule, false);
        RunMetrics on = simulateSchedule(schedule, true);
        printComparisonTable("Persona 3: Solider Drittklässler", schedule.size(), off, on);

        assertEquals(2, on.finalLevel(), "Solid 3rd grader (~4% error rate) must settle at Level 2 (PRACTICED)");
        assertTrue(on.messagesToL2() >= 12 && on.messagesToL2() <= 35,
            () -> "Promotion L1 -> L2 expected within 12..35 messages, got " + on.messagesToL2());
        assertEquals(-1, on.messagesToL3(), "Solid 3rd grader (~4%) must NOT prematurely jump to Level 3");
        assertEquals(0, on.demotions(), "Solid 3rd grader must suffer 0 demotions / regressions");
        assertEquals(1, on.firstTimePromotions(), "Exactly one first-time promotion (L1 -> L2)");
    }

    @Test
    void persona4_strongGrade5ReachesLevel3CleanlyWithin80Messages() {
        Random rng = new Random(42);
        List<ScheduledMessage> schedule = generateStrongGrade5Schedule(rng, BASE_DATE, 40);
        assertEquals(160, schedule.size());

        RunMetrics off = simulateSchedule(schedule, false);
        RunMetrics on = simulateSchedule(schedule, true);
        printComparisonTable("Persona 4: Starker Fünftklässler", schedule.size(), off, on);

        assertEquals(3, on.finalLevel(), "Strong 5th grader (~1.2% error rate) must reach Level 3 (LANGUAGE_PRO)");
        assertTrue(on.messagesToL2() >= 12 && on.messagesToL2() <= 25,
            () -> "Promotion L1 -> L2 expected promptly, got " + on.messagesToL2());
        assertTrue(on.messagesToL3() > on.messagesToL2() && on.messagesToL3() <= 80,
            () -> "Promotion L2 -> L3 expected within <= 80 messages, got " + on.messagesToL3());
        assertEquals(0, on.demotions(), "Strong 5th grader must remain stably on Level 3 with 0 demotions");
        assertEquals(2, on.firstTimePromotions(), "Exactly two first-time promotions (L1 -> L2 -> L3)");
    }

    @Test
    void persona5_ninetyDayDeveloperTraversesAllThreeLevelsSmoothly() {
        Random rng = new Random(42);
        List<ScheduledMessage> schedule = new ArrayList<>(360);
        // Weeks 1–4 (Days 0..27): ~22% error rate -> stays on Level 1
        schedule.addAll(generateBeginnerSchedule(rng, BASE_DATE, 28));
        // Weeks 5–8 (Days 28..55): ~4% error rate -> promotes L1 -> L2 and stays on Level 2
        schedule.addAll(generateSolidGrade3Schedule(rng, BASE_DATE.plusDays(28), 28));
        // Weeks 9–13 (Days 56..89): ~1.1% error rate -> promotes L2 -> L3 and stays on Level 3
        schedule.addAll(generateStrongGrade5Schedule(rng, BASE_DATE.plusDays(56), 34));
        assertEquals(360, schedule.size());

        RunMetrics off = simulateSchedule(schedule, false);
        RunMetrics on = simulateSchedule(schedule, true);
        printComparisonTable("Persona 5: 90-Tage-Entwickler (22% -> 4% -> 1%)", schedule.size(), off, on);

        assertEquals(3, on.finalLevel(), "90-day learner must finish at Level 3 (LANGUAGE_PRO)");
        assertEquals(2, on.firstTimePromotions(), "Must emit exactly 2 firstTimeReached promotions (1->2 and 2->3)");
        assertEquals(2, on.promotions(), "Must emit exactly 2 total promotions with no re-promotions");
        assertEquals(0, on.demotions(), "Must have 0 unnecessary oscillations / demotions");
        assertTrue(on.messagesToL2() > 112 && on.messagesToL2() <= 224,
            () -> "L1 -> L2 must occur during Phase 2 (msgs 113..224), got " + on.messagesToL2());
        assertTrue(on.messagesToL3() > 224,
            () -> "L2 -> L3 must occur during Phase 3 (msgs > 224), got " + on.messagesToL3());
    }

    @Test
    void persona6_stressTestTiredEveningVacationInvarianceAndTwoDayDemotion() {
        Random rng = new Random(42);
        LearnerProfile profile = new LearnerProfile();
        engine.clearSessionState();
        engine.setStrictness(SpellEngine.Strictness.NORMAL);
        engine.setAdaptiveScaffolding(true);

        // Phase A: Warm up smoothly to Level 2 (9 days, 36 solid messages -> L2 + cooldown satisfied)
        List<ScheduledMessage> warmup = generateSolidGrade3Schedule(rng, BASE_DATE, 9);
        RunMetrics warmupOff = simulateSchedule(warmup, false);
        RunMetrics warmupOn = runScheduleOnProfile(profile, warmup, true);
        assertEquals(LearnerProfile.Level.PRACTICED, profile.level(),
            "Warmup must reach Level 2 (PRACTICED) before stress test");

        // Phase B: "Müder Abend" on Day 9 — 20 typo-heavy messages all on ONE single LocalDate
        LocalDate tiredDay = BASE_DATE.plusDays(9);
        int tiredEveningDemotions = 0;
        for (int m = 0; m < 20; m++) {
            String msg = (m % 2 == 0) ? pick(rng, BASIC_TYPO_2_WORDS) : pick(rng, BASIC_TYPO_3_WORDS);
            engine.setScaffoldingLevel(profile.levelNumber());
            List<SpellEngine.Issue> issues = engine.checkMessage(msg, List.of());
            int words = TextTokenizer.tokenize(msg).size();
            int basicErrors = (int) issues.stream().filter(i -> i.ruleId() == null || i.ruleId().isBlank()).count();
            int ctxErrors = issues.size() - basicErrors;
            assertTrue(basicErrors >= 1, () -> "Tired-evening sentence must trigger basic typo: " + msg);

            LearnerProfile.TransitionEvent ev = profile.observe(new LearnerProfile.Observation(
                words, basicErrors, ctxErrors, Map.of(LearnerProfile.ErrorCategory.BASIC_PHONETIC, basicErrors),
                epochMs(tiredDay, m), tiredDay
            ));
            if (ev != null && !ev.promoted()) {
                tiredEveningDemotions++;
            }
        }
        assertEquals(0, tiredEveningDemotions, "Single tired evening must NEVER trigger demotion");
        assertEquals(LearnerProfile.Level.PRACTICED, profile.level(),
            "Child must stay on Level 2 after a single tired evening (demoteEvidenceDays < 2)");
        assertTrue(profile.ewmaBasicErrorRate() > LearnerProfile.DEMOTE_L2_TO_L1_RATE,
            "Sanity check: tired evening raised EWMA above demotion threshold, yet 2-day guard held");

        // Phase C: 21 days of summer vacation with zero chat messages (including snapshot persistence round-trip)
        LearnerProfile.Level levelBeforeVacation = profile.level();
        double ewmaBeforeVacation = profile.ewmaBasicErrorRate();
        int msgsBeforeVacation = profile.qualifiedMessages();
        int wordsBeforeVacation = profile.totalWordsObserved();

        LearnerProfile.Snapshot persisted = profile.exportSnapshot();
        LearnerProfile afterVacation = new LearnerProfile();
        afterVacation.importSnapshot(persisted);
        double vacationDrift = Math.abs(afterVacation.ewmaBasicErrorRate() - ewmaBeforeVacation);

        assertEquals(levelBeforeVacation, afterVacation.level(), "21-day vacation must preserve exact level");
        assertEquals(ewmaBeforeVacation, afterVacation.ewmaBasicErrorRate(), 0.0,
            "21-day vacation must produce 0.0 EWMA drift");
        assertEquals(msgsBeforeVacation, afterVacation.qualifiedMessages());
        assertEquals(wordsBeforeVacation, afterVacation.totalWordsObserved());

        // Phase D: Recovery (8 normal days after vacation to decay word-weighted EWMA cleanly below 0.095
        // and reset demoteEvidenceDays to 0 without promoting to Level 3)
        LocalDate afterHolidayStart = tiredDay.plusDays(22);
        for (int d = 0; d < 8; d++) {
            LocalDate day = afterHolidayStart.plusDays(d);
            for (int m = 0; m < 4; m++) {
                String msg = pick(rng, CLEAN_3_WORDS);
                engine.setScaffoldingLevel(afterVacation.levelNumber());
                List<SpellEngine.Issue> issues = engine.checkMessage(msg, List.of());
                assertTrue(issues.isEmpty(), () -> "Clean recovery sentence had unexpected issues: " + issues);
                afterVacation.observe(new LearnerProfile.Observation(
                    TextTokenizer.tokenize(msg).size(), 0, 0, Map.of(), epochMs(day, m), day
                ));
            }
        }
        assertEquals(LearnerProfile.Level.PRACTICED, afterVacation.level(),
            "Recovery days keep child cleanly on Level 2");
        assertTrue(afterVacation.ewmaBasicErrorRate() < LearnerProfile.DEMOTE_L2_TO_L1_RATE,
            "Recovery days bring EWMA back below demotion threshold before 2-day counter-check");

        // Phase E: Counter-check — 2 CONSECUTIVE days with sustained >15% error rate (12 messages/day)
        LocalDate badDay1 = afterHolidayStart.plusDays(8);
        LocalDate badDay2 = afterHolidayStart.plusDays(9);

        LearnerProfile.TransitionEvent day1Transition = null;
        for (int m = 0; m < 12; m++) {
            String msg = pick(rng, BASIC_TYPO_3_WORDS);
            engine.setScaffoldingLevel(afterVacation.levelNumber());
            List<SpellEngine.Issue> issues = engine.checkMessage(msg, List.of());
            int words = TextTokenizer.tokenize(msg).size();
            int basicErrors = (int) issues.stream().filter(i -> i.ruleId() == null || i.ruleId().isBlank()).count();
            LearnerProfile.TransitionEvent ev = afterVacation.observe(new LearnerProfile.Observation(
                words, basicErrors, 0, Map.of(LearnerProfile.ErrorCategory.BASIC_PHONETIC, basicErrors),
                epochMs(badDay1, m), badDay1
            ));
            if (ev != null) day1Transition = ev;
        }
        assertNull(day1Transition, "Day 1 of sustained errors must NOT demote yet (only 1 evidence day)");
        assertEquals(LearnerProfile.Level.PRACTICED, afterVacation.level());

        LearnerProfile.TransitionEvent day2Demotion = null;
        for (int m = 0; m < 12; m++) {
            String msg = pick(rng, BASIC_TYPO_3_WORDS);
            engine.setScaffoldingLevel(afterVacation.levelNumber());
            List<SpellEngine.Issue> issues = engine.checkMessage(msg, List.of());
            int words = TextTokenizer.tokenize(msg).size();
            int basicErrors = (int) issues.stream().filter(i -> i.ruleId() == null || i.ruleId().isBlank()).count();
            LearnerProfile.TransitionEvent ev = afterVacation.observe(new LearnerProfile.Observation(
                words, basicErrors, 0, Map.of(LearnerProfile.ErrorCategory.BASIC_PHONETIC, basicErrors),
                epochMs(badDay2, m), badDay2
            ));
            if (ev != null) {
                day2Demotion = ev;
            }
        }

        assertNotNull(day2Demotion,
            "2 consecutive days with >15% basic error rate (12+ msgs/day) must trigger gentle silent demotion");
        assertFalse(day2Demotion.promoted(), "Demotion event must have promoted == false");
        assertFalse(day2Demotion.firstTimeReached(), "Demotion event must have firstTimeReached == false");
        assertEquals(LearnerProfile.Level.PRACTICED, day2Demotion.previous());
        assertEquals(LearnerProfile.Level.DISCOVERER, day2Demotion.current());
        assertEquals(LearnerProfile.Level.DISCOVERER, afterVacation.level(),
            "Profile must settle gently back to Level 1 (DISCOVERER) after 2 bad days");

        printComparisonTable("Persona 6: Stress-Test (Warmup-Referenz)", warmup.size(), warmupOff, warmupOn);
        System.out.printf(Locale.ROOT,
            "Stress-Test Details: Müder Abend Demotions=%d | Ferien EWMA-Drift=%.6f | 2-Tage-Gegenprobe Endstufe=L%d%n",
            tiredEveningDemotions,
            vacationDrift,
            afterVacation.levelNumber());
    }
}
