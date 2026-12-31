package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-Java JUnit 5 tests for {@link ProgressStats}:
 * 1. 7-day daily bucket aggregation (min 8 words/dot), today marker, rest days & exact sums
 * 2. 30-day aggregation into 15 contiguous 2-day blocks (min 10 words/dot) without gaps or double-counting
 * 3. 364-day aggregation into 26 contiguous 14-day blocks (min 15 words/dot) with 12 non-overlapping month labels
 * 4. Word-weighted accuracy percent, min-word thresholds, and accuracy trend delta
 * 5. Bienenstreifen level-up milestone detection (baseline protection, promotions only, never demotions)
 * 6. Rolling 366-day retention pruning boundary (today - 365 kept, today - 366 removed)
 * 7. Encouraging footers & parent-praise .txt export with positive writing-confidence framing & zero negativity
 */
class BienenHeftProgressTest {

    private static ProgressStats.DailyProgress day(
        int bees,
        int clean,
        int improved,
        int mastered,
        int cloze,
        int wordPractices,
        int level
    ) {
        return day(bees, clean, improved, mastered, cloze, wordPractices, level, 0, 0);
    }

    private static ProgressStats.DailyProgress day(
        int bees,
        int clean,
        int improved,
        int mastered,
        int cloze,
        int wordPractices,
        int level,
        int wordsChecked,
        int correctWordsChecked
    ) {
        ProgressStats.DailyProgress dp = new ProgressStats.DailyProgress();
        dp.beesEarned = bees;
        dp.cleanMessages = clean;
        dp.improvedWords = improved;
        dp.masteredWords = mastered;
        dp.clozeRounds = cloze;
        dp.wordPractices = wordPractices;
        dp.activeLevel = level;
        dp.totalWordsChecked = wordsChecked;
        dp.correctWordsChecked = correctWordsChecked;
        return dp;
    }

    @Test
    void weekAggregation_sevenBuckets_todayMarked_restDaysZero_exactSums() {
        // 2026-04-19 is a Sunday -> window is Mon 13.04. .. Sun 19.04.
        LocalDate today = LocalDate.of(2026, 4, 19);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();
        // Outside window (8 days ago -> must be ignored)
        map.put(today.minusDays(7).toString(), day(9, 9, 9, 9, 9, 9, 2));
        // Mon (today - 6): active
        map.put(today.minusDays(6).toString(), day(2, 5, 1, 1, 1, 0, 1));
        // Thu (today - 3): active
        map.put(today.minusDays(3).toString(), day(3, 4, 2, 0, 0, 2, 2));
        // Sun (today): active
        map.put(today.toString(), day(1, 3, 0, 2, 1, 1, 2));

        ProgressStats.PeriodSummary summary = ProgressStats.summarizeWeek(map, today);

        assertEquals(7, summary.buckets().size());
        assertEquals(8, summary.minWordsForDot());
        assertEquals(3, summary.activeDays());
        assertEquals(6, summary.beesEarned());
        assertEquals(12, summary.cleanMessages());
        assertEquals(3, summary.masteredWords());
        assertEquals(5, summary.practicedCount());
        assertEquals(3, summary.improvedWords());

        // Labels & weekday order Mon..Sun
        List<String> expectedShort = List.of("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So");
        for (int i = 0; i < 7; i++) {
            ProgressStats.Bucket b = summary.buckets().get(i);
            assertEquals(expectedShort.get(i), b.shortLabel());
            assertEquals(i == 6, b.todayOrCurrent(), "Only the final bucket should be marked today");
        }
        assertEquals("Mo, 13.04.", summary.buckets().get(0).fullLabel());
        assertEquals("So, 19.04.", summary.buckets().get(6).fullLabel());

        // Rest days have score == 0 and hasActivity() == false
        assertFalse(summary.buckets().get(1).hasActivity());
        assertEquals(0, summary.buckets().get(1).activityScore());
        assertFalse(summary.buckets().get(2).hasActivity());
        assertFalse(summary.buckets().get(4).hasActivity());
        assertFalse(summary.buckets().get(5).hasActivity());

        // Verify activityScore formula on Monday: 2*2 + 5 + 1 + 1*3 + 1*2 = 15
        assertEquals(15, summary.buckets().get(0).activityScore());
    }

    @Test
    void monthAggregation_fifteenTwoDayBlocks_coversAll30DaysWithoutGapOrOverlap() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();

        // Put 1 clean message, 1 bee & 10 checked words (9 correct) on every single day of the last 30 days (today-29 .. today)
        for (int i = 0; i < 30; i++) {
            map.put(today.minusDays(i).toString(), day(1, 2, 1, 0, 1, 0, 2, 10, 9));
        }
        // Add an extra day just before the 30-day window (today - 30) that must NOT be counted
        map.put(today.minusDays(30).toString(), day(50, 50, 50, 50, 50, 50, 3, 500, 100));

        ProgressStats.PeriodSummary summary = ProgressStats.summarizeMonth(map, today);

        assertEquals(15, summary.buckets().size());
        assertEquals(10, summary.minWordsForDot());
        assertEquals(30, summary.activeDays(), "All 30 days must be covered exactly once");
        assertEquals(30, summary.beesEarned());
        assertEquals(60, summary.cleanMessages());
        assertEquals(30, summary.practicedCount());
        assertEquals(30, summary.improvedWords());
        assertEquals(300, summary.totalWordsChecked());
        assertEquals(270, summary.correctWordsChecked());
        assertEquals(90, summary.overallAccuracyPercent());

        int sumBees = 0;
        int sumClean = 0;
        int sumWords = 0;
        for (int i = 0; i < 15; i++) {
            ProgressStats.Bucket b = summary.buckets().get(i);
            assertEquals(2, b.beesEarned(), "Each 2-day block must sum exactly 2 days");
            assertEquals(4, b.cleanMessages());
            assertEquals(20, b.totalWordsChecked());
            assertEquals(18, b.correctWordsChecked());
            assertTrue(b.hasValidAccuracy(summary.minWordsForDot()));
            assertEquals(90, b.accuracyPercent());
            assertEquals(i == 14, b.todayOrCurrent());
            sumBees += b.beesEarned();
            sumClean += b.cleanMessages();
            sumWords += b.totalWordsChecked();
        }
        assertEquals(30, sumBees);
        assertEquals(60, sumClean);
        assertEquals(300, sumWords);
        assertTrue(summary.buckets().get(0).fullLabel().contains("–"));
        assertTrue(summary.buckets().get(14).fullLabel().endsWith("10.05."));
    }

    @Test
    void yearAggregation_twentySixFortnightlyBlocks_covers364DaysAndTwelveNonOverlappingMonthLabels() {
        // March 15, 2027 -> 364-day window is 2026-03-17 .. 2027-03-15 (crosses Dec 2026 -> Jan 2027!)
        LocalDate today = LocalDate.of(2027, 3, 15);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();

        // Too old (today - 364 = 2026-03-16 -> outside 364-day window)
        map.put(today.minusDays(364).toString(), day(10, 10, 10, 10, 10, 10, 1, 100, 50));
        // First included day (today - 363 = 2026-03-17)
        map.put(today.minusDays(363).toString(), day(2, 3, 1, 1, 0, 1, 1, 20, 16));
        // Year rollover: Dec 2026 & Jan 2027
        map.put("2026-12-24", day(4, 5, 0, 2, 1, 0, 2, 30, 27));
        map.put("2027-01-02", day(3, 6, 1, 1, 2, 0, 2, 25, 23));
        // Current day (today = 2027-03-15)
        map.put("2027-03-15", day(1, 2, 0, 0, 1, 0, 3, 25, 24));
        // Future date after today must not be included
        map.put("2027-03-20", day(99, 99, 99, 99, 99, 99, 3, 500, 500));

        ProgressStats.PeriodSummary summary = ProgressStats.summarizeYear(map, today);

        assertEquals(26, summary.buckets().size());
        assertEquals(15, summary.minWordsForDot());
        assertEquals(4, summary.activeDays());
        assertEquals(10, summary.beesEarned());
        assertEquals(16, summary.cleanMessages());
        assertEquals(4, summary.masteredWords());
        assertEquals(5, summary.practicedCount());
        assertEquals(100, summary.totalWordsChecked());
        assertEquals(90, summary.correctWordsChecked());
        assertEquals(90, summary.overallAccuracyPercent());
        assertTrue(summary.buckets().get(25).todayOrCurrent());
        assertFalse(summary.buckets().get(24).todayOrCurrent());

        // Verify monthAxisLabel: exactly 12 labels, each separated by >= 2 buckets (no visual overlap!)
        List<Integer> labelIndices = new java.util.ArrayList<>();
        for (int i = 0; i < summary.buckets().size(); i++) {
            String lbl = summary.buckets().get(i).monthAxisLabel();
            assertNotNull(lbl);
            if (!lbl.isEmpty()) {
                assertEquals(2, lbl.length(), "Month axis label must be 2 letters: " + lbl);
                if (!labelIndices.isEmpty()) {
                    int prev = labelIndices.get(labelIndices.size() - 1);
                    assertTrue(i - prev >= 2, "Month labels must be at least 2 buckets apart: " + prev + " & " + i);
                }
                labelIndices.add(i);
            }
        }
        assertEquals(12, labelIndices.size(), "26 fortnightly buckets must carry exactly 12 month axis labels");

        // Also check across multiple calendar alignments (including leap year) that spacing & count always hold
        for (LocalDate probe : List.of(
            LocalDate.of(2026, 2, 28),
            LocalDate.of(2028, 2, 29),
            LocalDate.of(2026, 7, 1),
            LocalDate.of(2026, 12, 31)
        )) {
            ProgressStats.PeriodSummary s = ProgressStats.summarizeYear(Map.of(), probe);
            assertEquals(26, s.buckets().size());
            int count = 0;
            int prevIdx = -10;
            for (int i = 0; i < 26; i++) {
                if (!s.buckets().get(i).monthAxisLabel().isEmpty()) {
                    assertTrue(i - prevIdx >= 2, "Overlap on date " + probe + " at bucket " + i);
                    prevIdx = i;
                    count++;
                }
            }
            assertEquals(12, count, "Expected 12 month labels for date " + probe);
        }
    }

    @Test
    void wordWeightedAccuracyAndTrendDelta_usesWordCountsNotUnweightedDayAverage() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();
        // Same 2-day block (today - 1 and today): Day 1 = 8/10 (80%), Day 2 = 90/90 (100%)
        // Word-weighted accuracy MUST be 98/100 = 98%, NOT unweighted average (80+100)/2 = 90%!
        map.put(today.minusDays(1).toString(), day(0, 0, 0, 0, 0, 0, 1, 10, 8));
        map.put(today.toString(), day(0, 0, 0, 0, 0, 0, 1, 90, 90));
        // Earlier 2-day block (today - 10): 16/20 = 80% (valid dot >= 10 words)
        map.put(today.minusDays(10).toString(), day(0, 0, 0, 0, 0, 0, 1, 20, 16));
        // Partial 2-day block (today - 6): 5/5 (below minWordsForDot = 10 -> no dot, but still active!)
        map.put(today.minusDays(6).toString(), day(0, 0, 0, 0, 0, 0, 1, 5, 5));

        ProgressStats.PeriodSummary month = ProgressStats.summarizeMonth(map, today);
        ProgressStats.Bucket lastBucket = month.buckets().get(14);
        assertEquals(100, lastBucket.totalWordsChecked());
        assertEquals(98, lastBucket.correctWordsChecked());
        assertTrue(lastBucket.hasValidAccuracy(month.minWordsForDot()));
        assertEquals(98, lastBucket.accuracyPercent(), "Bucket accuracy must be word-weighted (98/100 = 98%)");

        // Partial bucket (today - 6 is in block 11: start=today-29 -> block 11 covers today-7..today-6)
        ProgressStats.Bucket partialBucket = month.buckets().get(11);
        assertEquals(5, partialBucket.totalWordsChecked());
        assertTrue(partialBucket.hasActivity(), "Checked words count as activity even without stars");
        assertFalse(partialBucket.hasValidAccuracy(month.minWordsForDot()), "5 words < 10 minWordsForDot");

        // Trend delta: last valid bucket (98%) - first valid bucket (80%) = +18
        assertEquals(18, month.accuracyTrendDelta());
        // Overall word-weighted accuracy: (16 + 5 + 98) / (20 + 5 + 100) = 119 / 125 = 95.2% -> 95
        assertEquals(95, month.overallAccuracyPercent());
    }

    @Test
    void levelUpMilestoneDetection_usesHistoricalBaselineAndNeverMarksDemotions() {
        LocalDate today = LocalDate.of(2026, 6, 10);

        // Case 1: Existing level-2 user with NO pre-window data -> first active bucket sets baseline (no fake level-up!)
        Map<String, ProgressStats.DailyProgress> existingUserMap = new LinkedHashMap<>();
        existingUserMap.put(today.minusDays(5).toString(), day(1, 1, 0, 0, 0, 0, 2, 12, 11));
        existingUserMap.put(today.minusDays(3).toString(), day(1, 1, 0, 0, 0, 0, 1, 12, 10)); // silent demotion
        existingUserMap.put(today.minusDays(2).toString(), day(1, 1, 0, 0, 0, 0, 2, 12, 11)); // return to previous high
        existingUserMap.put(today.toString(), day(2, 2, 0, 0, 0, 0, 3, 15, 15));              // true new high (2 -> 3)!

        ProgressStats.PeriodSummary week1 = ProgressStats.summarizeWeek(existingUserMap, today);
        assertFalse(week1.buckets().get(1).levelUpHere(), "First observed active level sets baseline, not a fake level-up");
        assertFalse(week1.buckets().get(3).levelUpHere(), "Demotion must NEVER be marked");
        assertFalse(week1.buckets().get(4).levelUpHere(), "Returning to already-reached level must not re-trigger milestone");
        assertTrue(week1.buckets().get(6).levelUpHere(), "Genuine progression 2 -> 3 must set levelUpHere");
        assertEquals(3, week1.buckets().get(6).maxActiveLevel());

        // Case 2: Pre-window history at level 1 -> promotion to level 2 on first day of window IS a real level-up!
        Map<String, ProgressStats.DailyProgress> preWindowMap = new LinkedHashMap<>();
        preWindowMap.put(today.minusDays(10).toString(), day(1, 1, 0, 0, 0, 0, 1, 10, 9));
        preWindowMap.put(today.minusDays(6).toString(), day(2, 2, 0, 0, 0, 0, 2, 12, 11));
        ProgressStats.PeriodSummary week2 = ProgressStats.summarizeWeek(preWindowMap, today);
        assertTrue(week2.buckets().get(0).levelUpHere(), "Promotion 1 (pre-window) -> 2 (day 0) must be detected");
    }

    @Test
    void pruneOlderThan_keepsRolling366Days_removesOlderEntries() {
        LocalDate today = LocalDate.of(2026, 6, 15);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();
        String keepBoundary = today.minusDays(365).toString();
        String removeBoundary = today.minusDays(366).toString();
        String veryOld = today.minusDays(500).toString();
        String todayKey = today.toString();

        map.put(veryOld, day(1, 1, 0, 0, 0, 0, 1));
        map.put(removeBoundary, day(2, 2, 0, 0, 0, 0, 1));
        map.put(keepBoundary, day(3, 3, 0, 0, 0, 0, 2));
        map.put(todayKey, day(4, 4, 0, 0, 0, 0, 2));
        map.put("not-a-date", day(1, 0, 0, 0, 0, 0, 1));

        int removed = ProgressStats.pruneOlderThan(map, today);

        assertEquals(3, removed);
        assertFalse(map.containsKey(veryOld));
        assertFalse(map.containsKey(removeBoundary), "today - 366 must be pruned");
        assertFalse(map.containsKey("not-a-date"));
        assertTrue(map.containsKey(keepBoundary), "today - 365 must stay (rolling 366 days inclusive)");
        assertTrue(map.containsKey(todayKey));
    }

    @Test
    void encouragingFooterAndExportSection_positiveLanguageOnly_noNegativeWords() {
        LocalDate today = LocalDate.of(2026, 4, 19);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();
        map.put(today.minusDays(4).toString(), day(3, 6, 2, 1, 1, 1, 2, 50, 45));
        map.put(today.toString(), day(2, 4, 1, 2, 1, 0, 2, 50, 47));

        // 1) Footers across active, post-break, and brand-new states
        ProgressStats.PeriodSummary week = ProgressStats.summarizeWeek(map, today);
        String activeFooter = ProgressStats.encouragingFooter(ProgressStats.Range.WEEK_7D, week, 2, true);
        String emptyAfterBreak = ProgressStats.encouragingFooter(
            ProgressStats.Range.WEEK_7D, ProgressStats.summarizeWeek(Map.of(), today), 2, true
        );
        String brandNewFooter = ProgressStats.encouragingFooter(
            ProgressStats.Range.WEEK_7D, ProgressStats.summarizeWeek(Map.of(), today), 1, false
        );

        for (String footer : List.of(activeFooter, emptyAfterBreak, brandNewFooter)) {
            assertNotNull(footer);
            assertFalse(footer.isBlank());
            assertNoNegativeLanguage(footer);
        }
        assertTrue(emptyAfterBreak.contains("wieder da"), "Returning after a break must feel welcoming");

        // 2) Full .txt progress & parent-praise export section
        String export = ProgressStats.buildExportProgressSection(
            map,
            today,
            14,
            42,
            35,
            8,
            12,
            19,
            100,
            92,
            List.of("Abenteuer", "vielleicht", "Freund"),
            LearnerProfile.Level.PRACTICED,
            true
        );

        assertTrue(export.contains("7 Tage"), "Export must include 7 Tage row");
        assertTrue(export.contains("30 T."), "Export must include 30 T. row");
        assertTrue(export.contains("12 Mon."), "Export must include 12 Mon. row");
        assertTrue(export.contains("Sterne"), "Export must use unified 'Sterne' terminology");
        assertFalse(export.contains("Bienchen"), "Export must no longer use legacy 'Bienchen' terminology");
        assertTrue(export.contains("92 von 100 Wörtern auf Anhieb richtig"),
            "Export must include positive writing-confidence framing without % sign, got:\n" + export);
        assertTrue(export.contains("Honig-Woche"), "Export must include Honig-Woche bar chart");
        assertTrue(export.contains("LOB-IDEEN"), "Export must include LOB-IDEEN section for parents");
        assertTrue(export.contains("Ruhetag"), "Export must gently label rest days as Ruhetag");
        assertTrue(export.contains("Abenteuer"), "Export praise ideas should celebrate concrete mastered words");
        assertTrue(export.contains("+ Wort-Paare"), "Export praise ideas should celebrate unlocked tip package");
        assertNoNegativeLanguage(export);

        // Check encouragingFooter singular/plural star phrasing ("1 Stern" vs "3 Sterne")
        Map<String, ProgressStats.DailyProgress> oneStarMap = Map.of(today.toString(), day(1, 0, 0, 0, 0, 0, 1));
        String oneStarFooter = ProgressStats.encouragingFooter(
            ProgressStats.Range.WEEK_7D, ProgressStats.summarizeWeek(oneStarMap, today), 1, true
        );
        assertTrue(oneStarFooter.contains("1 Stern"), "Singular star footer must say '1 Stern', got: " + oneStarFooter);
        assertFalse(oneStarFooter.contains("Bienchen"));
        assertNoNegativeLanguage(oneStarFooter);

        Map<String, ProgressStats.DailyProgress> threeStarsMap = Map.of(today.toString(), day(3, 0, 0, 0, 0, 0, 1));
        String threeStarsFooter = ProgressStats.encouragingFooter(
            ProgressStats.Range.WEEK_7D, ProgressStats.summarizeWeek(threeStarsMap, today), 1, true
        );
        assertTrue(threeStarsFooter.contains("3 Sterne"), "Plural star footer must say '3 Sterne', got: " + threeStarsFooter);
        assertFalse(threeStarsFooter.contains("Bienchen"));
        assertNoNegativeLanguage(threeStarsFooter);

        // Also check completely empty export stays warm, uses Sterne, and stays positive
        String emptyExport = ProgressStats.buildExportProgressSection(
            Map.of(), today, 0, 0, 0, 0, 0, 0, List.of(), LearnerProfile.Level.DISCOVERER, false
        );
        assertTrue(emptyExport.contains("LOB-IDEEN"));
        assertTrue(emptyExport.contains("Ruhetag"));
        assertTrue(emptyExport.contains("Sterne"));
        assertFalse(emptyExport.contains("Bienchen"));
        assertNoNegativeLanguage(emptyExport);
    }

    private static void assertNoNegativeLanguage(String text) {
        String lower = text.toLowerCase(Locale.GERMAN);
        List<String> forbidden = List.of("fehlerrate", "fehlerquote", "schlechter", "note", "%", "abgestiegen", "verloren");
        for (String bad : forbidden) {
            assertFalse(lower.contains(bad),
                "Positive progress text must NEVER contain '" + bad + "', got:\n" + text);
        }
    }
}
