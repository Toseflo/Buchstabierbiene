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
 * 1. 7-day daily bucket aggregation, today marker, rest days & exact sums
 * 2. 30-day aggregation into 10 contiguous 3-day blocks without gaps or double-counting
 * 3. 12-month calendar aggregation including Dec -> Jan year rollover
 * 4. Rolling 366-day retention pruning boundary (today - 365 kept, today - 366 removed)
 * 5. Encouraging footers & parent-praise .txt export with strict zero-negativity guarantees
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
        ProgressStats.DailyProgress dp = new ProgressStats.DailyProgress();
        dp.beesEarned = bees;
        dp.cleanMessages = clean;
        dp.improvedWords = improved;
        dp.masteredWords = mastered;
        dp.clozeRounds = cloze;
        dp.wordPractices = wordPractices;
        dp.activeLevel = level;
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
    void monthAggregation_tenThreeDayBlocks_coversAll30DaysWithoutGapOrOverlap() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();

        // Put 1 clean message & 1 bee on every single day of the last 30 days (today-29 .. today)
        for (int i = 0; i < 30; i++) {
            map.put(today.minusDays(i).toString(), day(1, 2, 1, 0, 1, 0, 2));
        }
        // Add an extra day just before the 30-day window (today - 30) that must NOT be counted
        map.put(today.minusDays(30).toString(), day(50, 50, 50, 50, 50, 50, 3));

        ProgressStats.PeriodSummary summary = ProgressStats.summarizeMonth(map, today);

        assertEquals(10, summary.buckets().size());
        assertEquals(30, summary.activeDays(), "All 30 days must be covered exactly once");
        assertEquals(30, summary.beesEarned());
        assertEquals(60, summary.cleanMessages());
        assertEquals(30, summary.practicedCount());
        assertEquals(30, summary.improvedWords());

        int sumBees = 0;
        int sumClean = 0;
        for (int i = 0; i < 10; i++) {
            ProgressStats.Bucket b = summary.buckets().get(i);
            assertEquals(3, b.beesEarned(), "Each 3-day block must sum exactly 3 days");
            assertEquals(6, b.cleanMessages());
            assertEquals(i == 9, b.todayOrCurrent());
            sumBees += b.beesEarned();
            sumClean += b.cleanMessages();
        }
        assertEquals(30, sumBees);
        assertEquals(60, sumClean);
        assertTrue(summary.buckets().get(0).fullLabel().contains("–"));
        assertTrue(summary.buckets().get(9).fullLabel().endsWith("10.05."));
    }

    @Test
    void yearAggregation_twelveCalendarMonths_handlesYearRolloverDecToJan() {
        // March 15, 2027 -> 12 months are Apr 2026 .. Mar 2027 (crosses Dec 2026 -> Jan 2027!)
        LocalDate today = LocalDate.of(2027, 3, 15);
        Map<String, ProgressStats.DailyProgress> map = new LinkedHashMap<>();

        // Too old (March 2026 -> outside 12-month window)
        map.put("2026-03-31", day(10, 10, 10, 10, 10, 10, 1));
        // First included month: Apr 2026
        map.put("2026-04-01", day(2, 3, 1, 1, 0, 1, 1));
        // Year rollover: Dec 2026 & Jan 2027
        map.put("2026-12-24", day(4, 5, 0, 2, 1, 0, 2));
        map.put("2027-01-02", day(3, 6, 1, 1, 2, 0, 2));
        // Current month: Mar 2027 (on today)
        map.put("2027-03-15", day(1, 2, 0, 0, 1, 0, 3));
        // Future date later in Mar 2027 must not be included
        map.put("2027-03-20", day(99, 99, 99, 99, 99, 99, 3));

        ProgressStats.PeriodSummary summary = ProgressStats.summarizeYear(map, today);

        assertEquals(12, summary.buckets().size());
        assertEquals(4, summary.activeDays());
        assertEquals(10, summary.beesEarned());
        assertEquals(16, summary.cleanMessages());
        assertEquals(4, summary.masteredWords());
        assertEquals(5, summary.practicedCount());

        // Check month labels across the year boundary
        assertEquals("Ap", summary.buckets().get(0).shortLabel());
        assertEquals("Apr 2026", summary.buckets().get(0).fullLabel());
        assertEquals("De", summary.buckets().get(8).shortLabel());
        assertEquals("Dez 2026", summary.buckets().get(8).fullLabel());
        assertEquals(4, summary.buckets().get(8).beesEarned());
        assertEquals("Ja", summary.buckets().get(9).shortLabel());
        assertEquals("Jan 2027", summary.buckets().get(9).fullLabel());
        assertEquals(3, summary.buckets().get(9).beesEarned());
        assertEquals("Mä", summary.buckets().get(11).shortLabel());
        assertEquals("Mär 2027", summary.buckets().get(11).fullLabel());
        assertTrue(summary.buckets().get(11).todayOrCurrent());
        assertFalse(summary.buckets().get(10).todayOrCurrent());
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
        map.put(today.minusDays(4).toString(), day(3, 6, 2, 1, 1, 1, 2));
        map.put(today.toString(), day(2, 4, 1, 2, 1, 0, 2));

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
            List.of("Abenteuer", "vielleicht", "Freund"),
            LearnerProfile.Level.PRACTICED,
            true
        );

        assertTrue(export.contains("7 Tage"), "Export must include 7 Tage row");
        assertTrue(export.contains("30 T."), "Export must include 30 T. row");
        assertTrue(export.contains("12 Mon."), "Export must include 12 Mon. row");
        assertTrue(export.contains("Sterne"), "Export must use unified 'Sterne' terminology");
        assertFalse(export.contains("Bienchen"), "Export must no longer use legacy 'Bienchen' terminology");
        assertTrue(export.contains("Honig-Woche"), "Export must include Honig-Woche bar chart");
        assertTrue(export.contains("LOB-IDEEN"), "Export must include LOB-IDEEN section for parents");
        assertTrue(export.contains("Ruhetag"), "Export must gently label rest days as Ruhetag");
        assertTrue(export.contains("Abenteuer"), "Export praise ideas should celebrate concrete mastered words");
        assertTrue(export.contains("2 Bienenstreifen"), "Export praise ideas should celebrate current Bienenstreifen level");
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
        List<String> forbidden = List.of("fehlerquote", "schlechter", "note", "%", "abgestiegen", "verloren");
        for (String bad : forbidden) {
            assertFalse(lower.contains(bad),
                "Positive progress text must NEVER contain '" + bad + "', got:\n" + text);
        }
    }
}
