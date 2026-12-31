package de.tose.buchstabierbiene.core;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java daily learning progress aggregation, rolling 366-day retention pruning,
 * encouraging kid-friendly messages, and parent-praise export formatting.
 *
 * Zero Minecraft/Fabric dependencies so all math and pedagogical invariants are 100% unit-testable.
 * Pedagogical rule: strictly positive framing — never computes or displays error rates, percentages,
 * grades, or punishing zeroes on rest days.
 */
public final class ProgressStats {
    private static final DateTimeFormatter DAY_MONTH_FMT = DateTimeFormatter.ofPattern("dd.MM.");

    public static final String[] RANK_NAMES = {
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
    };

    public static final int[] RANK_GOALS = { 0, 6, 16, 30, 50, 75, 110, 155, 210, 280, 360, 450 };

    public static final int GOLDEN_PRESTIGE_STEP = 100;

    private static final String[] ROMAN_NUMERALS = {
        "", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"
    };

    public record RankStatus(
        int baseIndex,
        String displayName,
        String nextDisplayName,
        int currentFloor,
        int nextGoal,
        int goldenTier
    ) {}

    /**
     * Computes the child's current beehive rank, progress bounds, and endless Golden Bee prestige tier
     * (from 450 ★ onward: Goldene Biene, Goldene Biene II, ..., Goldene Biene X, Goldene Biene 11, ...).
     */
    public static RankStatus rankStatusFor(int stars) {
        int clamped = Math.max(0, stars);
        int lastIdx = RANK_GOALS.length - 1;
        int goldenStart = RANK_GOALS[lastIdx];

        if (clamped >= goldenStart) {
            int goldenTier = 1 + (clamped - goldenStart) / GOLDEN_PRESTIGE_STEP;
            int currentFloor = goldenStart + (goldenTier - 1) * GOLDEN_PRESTIGE_STEP;
            int nextGoal = currentFloor + GOLDEN_PRESTIGE_STEP;
            return new RankStatus(
                lastIdx,
                goldenTierName(goldenTier),
                goldenTierName(goldenTier + 1),
                currentFloor,
                nextGoal,
                goldenTier
            );
        }

        int idx = 0;
        for (int i = 0; i < lastIdx; i++) {
            if (clamped >= RANK_GOALS[i]) {
                idx = i;
            }
        }
        return new RankStatus(
            idx,
            RANK_NAMES[idx],
            RANK_NAMES[idx + 1],
            RANK_GOALS[idx],
            RANK_GOALS[idx + 1],
            0
        );
    }

    private static String goldenTierName(int tier) {
        String base = RANK_NAMES[RANK_NAMES.length - 1];
        if (tier <= 1) {
            return base;
        }
        if (tier < ROMAN_NUMERALS.length) {
            return base + " " + ROMAN_NUMERALS[tier];
        }
        return base + " " + tier;
    }

    private ProgressStats() {}

    /** Per-day positive learning counters stored in {@code heft.json} under ISO-8601 date keys. */
    public static final class DailyProgress {
        public int cleanMessages;
        public int improvedWords;
        public int masteredWords;
        public int clozeRounds;
        public int wordPractices;
        public int beesEarned;
        public int activeLevel;

        public DailyProgress() {}

        public int practicedCount() {
            return Math.max(0, clozeRounds) + Math.max(0, wordPractices);
        }

        public int activityScore() {
            int bees = Math.max(0, beesEarned);
            int clean = Math.max(0, cleanMessages);
            int improved = Math.max(0, improvedWords);
            int mastered = Math.max(0, masteredWords);
            int practiced = practicedCount();
            return bees * 2 + clean + improved + mastered * 3 + practiced * 2;
        }

        public boolean hasActivity() {
            return activityScore() > 0;
        }
    }

    /** Time windows selectable in the Bienen-Heft progress view. */
    public enum Range {
        WEEK_7D("7 Tage"),
        MONTH_30D("30 Tage"),
        YEAR_12M("1 Jahr"),
        ALL_TIME("Gesamt");

        private final String label;

        Range(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Single bar/bucket in a progress chart (1 day, 3-day block, or 1 calendar month). */
    public record Bucket(
        String shortLabel,
        String fullLabel,
        int beesEarned,
        int cleanMessages,
        int masteredWords,
        int practicedCount,
        int improvedWords,
        int activityScore,
        boolean todayOrCurrent
    ) {
        public boolean hasActivity() {
            return activityScore > 0;
        }
    }

    /** Aggregated positive metrics + chart buckets for a selected time range. */
    public record PeriodSummary(
        int activeDays,
        int beesEarned,
        int cleanMessages,
        int masteredWords,
        int practicedCount,
        int improvedWords,
        List<Bucket> buckets
    ) {
        public boolean hasAnyActivity() {
            return activeDays > 0
                || beesEarned > 0
                || cleanMessages > 0
                || masteredWords > 0
                || practicedCount > 0
                || improvedWords > 0;
        }
    }

    /**
     * Prunes entries strictly older than {@code today.minusDays(365)} (rolling 366-day window inclusive).
     *
     * @return number of removed entries
     */
    public static int pruneOlderThan(Map<String, DailyProgress> map, LocalDate today) {
        if (map == null || map.isEmpty() || today == null) {
            return 0;
        }
        LocalDate cutoff = today.minusDays(365);
        int removed = 0;
        Iterator<Map.Entry<String, DailyProgress>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, DailyProgress> entry = it.next();
            String key = entry.getKey();
            if (key == null || entry.getValue() == null) {
                it.remove();
                removed++;
                continue;
            }
            try {
                LocalDate parsed = LocalDate.parse(key);
                if (parsed.isBefore(cutoff)) {
                    it.remove();
                    removed++;
                }
            } catch (DateTimeParseException ignored) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    /** Summarizes the last 7 days including {@code today} into 7 daily buckets. */
    public static PeriodSummary summarizeWeek(Map<String, DailyProgress> map, LocalDate today) {
        LocalDate ref = today != null ? today : LocalDate.now();
        List<Bucket> buckets = new ArrayList<>(7);
        int activeDays = 0;
        int totalBees = 0;
        int totalClean = 0;
        int totalMastered = 0;
        int totalPracticed = 0;
        int totalImproved = 0;

        for (int offset = 6; offset >= 0; offset--) {
            LocalDate day = ref.minusDays(offset);
            DailyProgress dp = lookup(map, day);
            int bees = dp != null ? Math.max(0, dp.beesEarned) : 0;
            int clean = dp != null ? Math.max(0, dp.cleanMessages) : 0;
            int mastered = dp != null ? Math.max(0, dp.masteredWords) : 0;
            int practiced = dp != null ? dp.practicedCount() : 0;
            int improved = dp != null ? Math.max(0, dp.improvedWords) : 0;
            int score = dp != null ? dp.activityScore() : 0;

            if (score > 0) {
                activeDays++;
            }
            totalBees += bees;
            totalClean += clean;
            totalMastered += mastered;
            totalPracticed += practiced;
            totalImproved += improved;

            String wd = weekdayShort(day.getDayOfWeek());
            String full = wd + ", " + day.format(DAY_MONTH_FMT);
            buckets.add(new Bucket(wd, full, bees, clean, mastered, practiced, improved, score, offset == 0));
        }
        return new PeriodSummary(
            activeDays, totalBees, totalClean, totalMastered, totalPracticed, totalImproved,
            List.copyOf(buckets)
        );
    }

    /** Summarizes the last 30 days ({@code today - 29 .. today}) into 10 contiguous 3-day buckets. */
    public static PeriodSummary summarizeMonth(Map<String, DailyProgress> map, LocalDate today) {
        LocalDate ref = today != null ? today : LocalDate.now();
        LocalDate start = ref.minusDays(29);
        List<Bucket> buckets = new ArrayList<>(10);

        int activeDays = 0;
        int totalBees = 0;
        int totalClean = 0;
        int totalMastered = 0;
        int totalPracticed = 0;
        int totalImproved = 0;

        for (int block = 0; block < 10; block++) {
            LocalDate blockStart = start.plusDays(block * 3L);
            LocalDate blockEnd = blockStart.plusDays(2);
            int bBees = 0;
            int bClean = 0;
            int bMastered = 0;
            int bPracticed = 0;
            int bImproved = 0;
            int bScore = 0;

            for (int d = 0; d < 3; d++) {
                DailyProgress dp = lookup(map, blockStart.plusDays(d));
                if (dp == null) continue;
                int score = dp.activityScore();
                if (score > 0) {
                    activeDays++;
                }
                bBees += Math.max(0, dp.beesEarned);
                bClean += Math.max(0, dp.cleanMessages);
                bMastered += Math.max(0, dp.masteredWords);
                bPracticed += dp.practicedCount();
                bImproved += Math.max(0, dp.improvedWords);
                bScore += score;
            }

            totalBees += bBees;
            totalClean += bClean;
            totalMastered += bMastered;
            totalPracticed += bPracticed;
            totalImproved += bImproved;

            String shortLbl = (block == 9) ? "Heute" : blockStart.format(DAY_MONTH_FMT);
            String fullLbl = blockStart.format(DAY_MONTH_FMT) + "–" + blockEnd.format(DAY_MONTH_FMT);
            buckets.add(new Bucket(
                shortLbl, fullLbl, bBees, bClean, bMastered, bPracticed, bImproved, bScore, block == 9
            ));
        }
        return new PeriodSummary(
            activeDays, totalBees, totalClean, totalMastered, totalPracticed, totalImproved,
            List.copyOf(buckets)
        );
    }

    /** Summarizes the last 12 calendar months including {@code today}'s month into 12 monthly buckets. */
    public static PeriodSummary summarizeYear(Map<String, DailyProgress> map, LocalDate today) {
        LocalDate ref = today != null ? today : LocalDate.now();
        YearMonth currentYm = YearMonth.from(ref);
        List<Bucket> buckets = new ArrayList<>(12);

        int activeDays = 0;
        int totalBees = 0;
        int totalClean = 0;
        int totalMastered = 0;
        int totalPracticed = 0;
        int totalImproved = 0;

        for (int offset = 11; offset >= 0; offset--) {
            YearMonth ym = currentYm.minusMonths(offset);
            int lastDay = (offset == 0) ? ref.getDayOfMonth() : ym.lengthOfMonth();
            int mBees = 0;
            int mClean = 0;
            int mMastered = 0;
            int mPracticed = 0;
            int mImproved = 0;
            int mScore = 0;

            for (int dayOfMonth = 1; dayOfMonth <= lastDay; dayOfMonth++) {
                DailyProgress dp = lookup(map, ym.atDay(dayOfMonth));
                if (dp == null) continue;
                int score = dp.activityScore();
                if (score > 0) {
                    activeDays++;
                }
                mBees += Math.max(0, dp.beesEarned);
                mClean += Math.max(0, dp.cleanMessages);
                mMastered += Math.max(0, dp.masteredWords);
                mPracticed += dp.practicedCount();
                mImproved += Math.max(0, dp.improvedWords);
                mScore += score;
            }

            totalBees += mBees;
            totalClean += mClean;
            totalMastered += mMastered;
            totalPracticed += mPracticed;
            totalImproved += mImproved;

            String shortLbl = monthShort2(ym.getMonth());
            String fullLbl = monthShort3(ym.getMonth()) + " " + ym.getYear();
            buckets.add(new Bucket(
                shortLbl, fullLbl, mBees, mClean, mMastered, mPracticed, mImproved, mScore, offset == 0
            ));
        }
        return new PeriodSummary(
            activeDays, totalBees, totalClean, totalMastered, totalPracticed, totalImproved,
            List.copyOf(buckets)
        );
    }

    /** Builds a lifetime {@link PeriodSummary} without chart buckets for the {@link Range#ALL_TIME} view. */
    public static PeriodSummary summarizeAllTime(
        int totalActiveDays,
        int totalBienchen,
        int totalCleanMessages,
        int totalMasteredWords,
        int totalPracticed,
        int totalImprovedWords
    ) {
        return new PeriodSummary(
            Math.max(0, totalActiveDays),
            Math.max(0, totalBienchen),
            Math.max(0, totalCleanMessages),
            Math.max(0, totalMasteredWords),
            Math.max(0, totalPracticed),
            Math.max(0, totalImprovedWords),
            List.of()
        );
    }

    /**
     * Always returns a short, warm, 100% encouraging German footer sentence for kids.
     * Even after long pauses, celebrates returning without guilt or negativity.
     */
    public static String encouragingFooter(
        Range range,
        PeriodSummary summary,
        int currentLevel,
        boolean anyLifetimeActivity
    ) {
        boolean hasPeriod = summary != null && summary.hasAnyActivity();
        if (!hasPeriod) {
            if (anyLifetimeActivity) {
                return "Schön, dass du wieder da bist — dein Fortschritt bleibt bei dir!";
            }
            return "Willkommen! Schreib einfach los — jedes Wort zählt!";
        }
        if (summary.masteredWords() >= 3) {
            return "Wow, schon " + summary.masteredWords() + " Wörter gemeistert — richtig stark!";
        }
        if (summary.cleanMessages() >= 10) {
            return "Klasse! " + summary.cleanMessages() + " fehlerfreie Nachrichten — super geschrieben!";
        }
        if (range == Range.WEEK_7D && summary.activeDays() >= 5) {
            return "Fleißige Biene! An " + summary.activeDays() + " von 7 Tagen aktiv gewesen!";
        }
        if (summary.practicedCount() >= 3) {
            return "Toll geübt! Mit jeder Runde werden die Wörter sicherer!";
        }
        if (summary.masteredWords() >= 1) {
            return summary.masteredWords() == 1
                ? "Super! Wieder ein neues Wort sicher gemeistert!"
                : "Super! Wieder " + summary.masteredWords() + " neue Wörter sicher gemeistert!";
        }
        if (currentLevel >= 3) {
            return "Sprach-Profi! Du schreibst schon richtig sicher und flott!";
        }
        if (summary.beesEarned() >= 1) {
            return summary.beesEarned() == 1
                ? "Prima! 1 Stern ★ gesammelt — weiter so!"
                : "Prima! " + summary.beesEarned() + " Sterne ★ gesammelt — weiter so!";
        }
        return "Jede kleine Übung bringt dich weiter — schön, dass du da bist!";
    }

    /**
     * Builds the warm, parent-friendly progress overview, 7-day honey-bar chart, and concrete
     * praise ideas section for {@code bienen-heft-uebersicht.txt}.
     *
     * Guaranteed strictly positive: never contains error rates, percentages, grades, or demotions.
     */
    public static String buildExportProgressSection(
        Map<String, DailyProgress> dailyMap,
        LocalDate today,
        int totalActiveDays,
        int totalBienchen,
        int totalCleanMessages,
        int totalMasteredWords,
        int totalPracticed,
        int totalImprovedWords,
        List<String> recentMasteredWords,
        LearnerProfile.Level currentLevel,
        boolean adaptiveEnabled
    ) {
        LocalDate ref = today != null ? today : LocalDate.now();
        PeriodSummary week = summarizeWeek(dailyMap, ref);
        PeriodSummary month = summarizeMonth(dailyMap, ref);
        PeriodSummary year = summarizeYear(dailyMap, ref);

        int lifeDays = Math.max(Math.max(0, totalActiveDays), year.activeDays());
        int lifeBees = Math.max(Math.max(0, totalBienchen), year.beesEarned());
        int lifeClean = Math.max(Math.max(0, totalCleanMessages), year.cleanMessages());
        int lifeMastered = Math.max(Math.max(0, totalMasteredWords), year.masteredWords());
        int lifePracticed = Math.max(Math.max(0, totalPracticed), year.practicedCount());
        int lifeImproved = Math.max(Math.max(0, totalImprovedWords), year.improvedWords());

        StringBuilder sb = new StringBuilder();
        sb.append("--------------------------------------------------\n");
        sb.append("DEIN FORTSCHRITT (7 Tage · 30 Tage · 12 Monate)\n");
        sb.append("--------------------------------------------------\n");
        sb.append("Zeitraum | Tage | Sterne ★ | Fehlerfrei | Gemeistert | Geübt\n");
        sb.append("---------+------+----------+------------+------------+------\n");
        appendSummaryRow(sb, "7 Tage", week.activeDays(), week.beesEarned(), week.cleanMessages(), week.masteredWords(), week.practicedCount());
        appendSummaryRow(sb, "30 T.", month.activeDays(), month.beesEarned(), month.cleanMessages(), month.masteredWords(), month.practicedCount());
        appendSummaryRow(sb, "12 Mon.", year.activeDays(), year.beesEarned(), year.cleanMessages(), year.masteredWords(), year.practicedCount());
        appendSummaryRow(sb, "Gesamt", lifeDays, lifeBees, lifeClean, lifeMastered, lifePracticed);
        sb.append('\n');

        sb.append("Deine Honig-Woche (letzte 7 Tage):\n");
        int maxScore = 1;
        for (Bucket b : week.buckets()) {
            if (b.activityScore() > maxScore) {
                maxScore = b.activityScore();
            }
        }
        for (Bucket b : week.buckets()) {
            if (!b.hasActivity()) {
                sb.append("  ").append(b.fullLabel()).append("  · (Ruhetag)\n");
            } else {
                int filled = Math.max(1, Math.min(10, (int) Math.round((b.activityScore() * 10.0) / maxScore)));
                String bar = "#".repeat(filled) + " ".repeat(10 - filled);
                sb.append("  ").append(b.fullLabel())
                  .append("  [").append(bar).append("]  ")
                  .append(formatPositiveHighlights(b))
                  .append('\n');
            }
        }
        sb.append('\n');

        sb.append("--------------------------------------------------\n");
        sb.append("LOB-IDEEN FÜR ELTERN (konkrete Anlässe zum Mitfreuen!)\n");
        sb.append("--------------------------------------------------\n");
        List<String> praiseIdeas = buildParentPraiseIdeas(
            week, month, lifePracticed, lifeImproved, recentMasteredWords, currentLevel, adaptiveEnabled
        );
        for (String idea : praiseIdeas) {
            sb.append("- ").append(idea).append('\n');
        }
        sb.append('\n');
        return sb.toString();
    }

    private static List<String> buildParentPraiseIdeas(
        PeriodSummary week,
        PeriodSummary month,
        int lifePracticed,
        int lifeImproved,
        List<String> recentMasteredWords,
        LearnerProfile.Level currentLevel,
        boolean adaptiveEnabled
    ) {
        List<String> ideas = new ArrayList<>(4);

        if (recentMasteredWords != null && !recentMasteredWords.isEmpty()) {
            List<String> samples = new ArrayList<>(3);
            for (String w : recentMasteredWords) {
                if (w != null && !w.isBlank()) {
                    samples.add("„" + w.trim() + "“");
                    if (samples.size() == 3) break;
                }
            }
            if (!samples.isEmpty()) {
                ideas.add("„Du hast " + String.join(", ", samples)
                    + " schon 3-mal ganz allein richtig geschrieben — richtig stark!“");
            }
        }

        if (week.cleanMessages() > 0) {
            ideas.add("„Diese Woche waren schon " + week.cleanMessages()
                + (week.cleanMessages() == 1 ? " Nachricht" : " Nachrichten")
                + " ganz fehlerfrei — super aufmerksam geschrieben!“");
        } else if (month.cleanMessages() > 0) {
            ideas.add("„In den letzten 30 Tagen waren schon " + month.cleanMessages()
                + (month.cleanMessages() == 1 ? " Nachricht" : " Nachrichten")
                + " ganz fehlerfrei — da steckt viel Konzentration drin!“");
        }

        if (week.practicedCount() > 0) {
            ideas.add("„Du hast diese Woche " + week.practicedCount()
                + "-mal freiwillig im Bienen-Heft geübt — genau so bleiben Wörter im Kopf!“");
        } else if (lifePracticed > 0) {
            ideas.add("„Du hast schon " + lifePracticed
                + "-mal freiwillig geübt — richtig toll, wie du dranbleibst!“");
        } else if (lifeImproved > 0) {
            ideas.add("„Du hast schon " + lifeImproved
                + (lifeImproved == 1 ? " Wort" : " Wörter")
                + " bewusst verbessert — genau so lernt man beim Schreiben!“");
        }

        if (currentLevel != null && adaptiveEnabled) {
            String levelPraise = switch (currentLevel) {
                case DISCOVERER -> "„Mit deinem 1. Bienenstreifen (Basis-Entdecker) sammelst du in Ruhe Sicherheit bei wichtigen Alltagswörtern — prima Start!“";
                case PRACTICED -> "„Du trägst schon 2 Bienenstreifen (Sicherer Schreiber) und meisterst jetzt auch knifflige Wortpaare!“";
                case LANGUAGE_PRO -> "„Alle 3 Bienenstreifen (Sprach-Profi)! Du schreibst so sicher, dass die Biene dir schon alle feinen Deutsch-Tipps zutraut!“";
            };
            ideas.add(levelPraise);
        } else if (ideas.size() < 2) {
            ideas.add("„Schön, dass du dir beim Schreiben Zeit nimmst — jeder kleine Schritt zählt!“");
        }

        if (ideas.size() < 2) {
            ideas.add("„Ein kurzes gemeinsames Freuen über neue Sterne ★ und gemeisterte Wörter motiviert am allermeisten!“");
        }
        return ideas.size() > 4 ? ideas.subList(0, 4) : ideas;
    }

    private static void appendSummaryRow(
        StringBuilder sb,
        String label,
        int days,
        int bees,
        int clean,
        int mastered,
        int practiced
    ) {
        sb.append(String.format("%-8s | %4d | %8d | %10d | %10d | %5d%n",
            label, days, bees, clean, mastered, practiced));
    }

    private static String formatPositiveHighlights(Bucket b) {
        List<String> parts = new ArrayList<>(4);
        if (b.beesEarned() > 0) {
            parts.add(b.beesEarned() + " ★");
        }
        if (b.cleanMessages() > 0) {
            parts.add(b.cleanMessages() + " fehlerfrei");
        }
        if (b.masteredWords() > 0) {
            parts.add(b.masteredWords() + " gemeistert");
        }
        if (b.practicedCount() > 0) {
            parts.add(b.practicedCount() + "× geübt");
        }
        if (parts.isEmpty() && b.improvedWords() > 0) {
            parts.add(b.improvedWords() + " verbessert");
        }
        return parts.isEmpty() ? "aktiv gewesen" : String.join(" · ", parts);
    }

    private static DailyProgress lookup(Map<String, DailyProgress> map, LocalDate date) {
        if (map == null || date == null) {
            return null;
        }
        return map.get(date.toString());
    }

    private static String weekdayShort(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "Mo";
            case TUESDAY -> "Di";
            case WEDNESDAY -> "Mi";
            case THURSDAY -> "Do";
            case FRIDAY -> "Fr";
            case SATURDAY -> "Sa";
            case SUNDAY -> "So";
        };
    }

    private static String monthShort2(Month month) {
        return switch (month) {
            case JANUARY -> "Ja";
            case FEBRUARY -> "Fe";
            case MARCH -> "Mä";
            case APRIL -> "Ap";
            case MAY -> "Ma";
            case JUNE -> "Jn";
            case JULY -> "Jl";
            case AUGUST -> "Au";
            case SEPTEMBER -> "Se";
            case OCTOBER -> "Ok";
            case NOVEMBER -> "No";
            case DECEMBER -> "De";
        };
    }

    private static String monthShort3(Month month) {
        return switch (month) {
            case JANUARY -> "Jan";
            case FEBRUARY -> "Feb";
            case MARCH -> "Mär";
            case APRIL -> "Apr";
            case MAY -> "Mai";
            case JUNE -> "Jun";
            case JULY -> "Jul";
            case AUGUST -> "Aug";
            case SEPTEMBER -> "Sep";
            case OCTOBER -> "Okt";
            case NOVEMBER -> "Nov";
            case DECEMBER -> "Dez";
        };
    }
}
