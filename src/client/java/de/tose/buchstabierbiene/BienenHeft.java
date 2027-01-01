package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.tose.buchstabierbiene.core.GermanPhonetics;
import de.tose.buchstabierbiene.core.LearnerProfile;
import de.tose.buchstabierbiene.core.ProgressStats;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.*;

/**
 * The child's personal "Bienen-Heft" (learning notebook).
 * Builds individually from the child's own chat messages (no fixed word list, 100% local).
 * Prevents Bienchen farming via long-term spaced-repetition cooldowns, rewards self-typing and true retention.
 */
public final class BienenHeft {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path HEFT_PATH = FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("heft.json");

    private static final long COOLDOWN_HONEYCOMB_2_MS = 15 * 60_000L;     // 15 min before 2nd honeycomb
    private static final long COOLDOWN_HONEYCOMB_3_MS = 12 * 3_600_000L;  // 12 hours / next day before 3rd ("Kann ich!") honeycomb
    public static final int MASTERY_GOAL = 3;
    public static final int RULE_MASTERY_GOAL = 3;
    public static final int CLEAN_STREAK_GOAL = 5;
    public static final int MAX_CLEAN_STREAK_REWARDS_PER_DAY = 3;
    public static final int MAX_WORD_EFFORT_BEES_PER_DAY = 2;
    public static final int WORD_EFFORT_GOAL = 3;
    public static final int WORD_MASTERY_BONUS_STARS = 2;
    public static final int MAX_WORD_MASTERY_BEES_PER_DAY = 3;
    public static final int MAX_CHAT_MASTERY_BEES_PER_DAY = 5;
    public static final int MAX_REWARDED_CLOZE_ROUNDS_PER_DAY = 6;
    private static final long CLEAN_STREAK_COOLDOWN_MS = 5 * 60_000L; // 5 min cooldown between clean-chat celebrations

    private static int lastPracticeBeesAwarded = 0;
    private static int lastChatMasteryStarsAwarded = 0;
    /** RAM-only one-off mechanical keyboard-slip buffer (used from 2+ Bienenstreifen so accidental slips only enter the heft if repeated). */
    private static final Set<String> RECENT_KEYBOARD_SLIPS = new HashSet<>();

    /** Spaced-repetition cooldown: 0s for 1st honeycomb, 15 min for 2nd, 12 hours for final 3rd honeycomb! */
    public static long requiredCooldownMs(WordEntry entry) {
        if (entry == null || entry.timesMastered <= 0) return 0L;
        if (entry.timesMastered == 1) return COOLDOWN_HONEYCOMB_2_MS;
        return COOLDOWN_HONEYCOMB_3_MS;
    }

    /**
     * Long-term spaced-repetition cooldown for grammar/sound rules (including unlimited prestige levels >= 3):
     * 0 → immediate, 1 → 15 min, 2 → 12 h, 3 → 3 days (★2), 4 → 7 days (★3), >= 5 → 14 days (★4+).
     */
    public static long requiredRuleCooldownMs(int currentLevel) {
        if (currentLevel <= 0) return 0L;
        if (currentLevel == 1) return 15 * 60_000L;
        if (currentLevel == 2) return 12 * 3_600_000L;
        if (currentLevel == 3) return 3L * 86_400_000L;
        if (currentLevel == 4) return 7L * 86_400_000L;
        return 14L * 86_400_000L;
    }

    /** Growing sentence count per rule level: 0 → 3, 1 → 4, 2 → 5, >= 3 → 6 sentences. */
    public static int sentencesForRuleLevel(int currentLevel) {
        if (currentLevel <= 0) return 3;
        if (currentLevel == 1) return 4;
        if (currentLevel == 2) return 5;
        return 6;
    }

    /** Required first-try correct answers to advance a rule (2/3, 3/4, 4/5, 5/6). */
    public static int passThresholdForRuleCount(int count) {
        return Math.max(1, count - 1);
    }

    public static final class WordEntry {
        public String word;
        public String lastTypo;
        public int timesHelped;
        public int timesMastered;
        public long lastSeenMs;
        public long lastBeeMs;

        public WordEntry() {}

        public WordEntry(String word, String lastTypo) {
            this.word = word;
            this.lastTypo = lastTypo;
            this.timesHelped = 1;
            this.timesMastered = 0;
            this.lastSeenMs = System.currentTimeMillis();
            this.lastBeeMs = 0L;
        }

        public boolean isMastered() {
            return timesMastered >= MASTERY_GOAL;
        }
    }

    public static final class RuleProgress {
        public int timesTriggeredInChat;
        public int honeycombs;
        public long lastPracticedMs;
        public boolean needsReview;

        public RuleProgress() {}

        public boolean isMastered() {
            return honeycombs >= RULE_MASTERY_GOAL;
        }
    }

    public record RulePracticeResult(
            boolean honeycombFilled,
            int beesAwarded,
            int cooldownSeconds,
            int totalHoneycombs,
            boolean mastered
    ) {}

    private static final class StoreData {
        int totalBienchen = 0;
        String lastPracticeDate = "";
        int practicedToday = 0;
        int wordMasteryBeesToday = 0;
        int wordPracticeEffortProgress = 0;
        int wordPracticeEffortBeesToday = 0;
        int chatMasteryBeesToday = 0;
        int rewardedTrainingRoundsToday = 0;
        int cleanMessageStreak = 0;
        int cleanStreakRewardsToday = 0;
        long lastCleanStreakMs = 0L;
        boolean dailyFirstPracticeBonusAwardedToday = false;
        int totalClozeRoundsCompleted = 0;
        int totalCleanMessages = 0;
        int totalImprovedWords = 0;
        int totalWordPractices = 0;
        int totalActiveDays = 0;
        int totalWordsChecked = 0;
        int totalCorrectWordsChecked = 0;
        String lastActiveDate = "";
        Map<String, WordEntry> entries = new LinkedHashMap<>();
        Map<String, RuleProgress> ruleProgress = new LinkedHashMap<>();
        Map<String, ProgressStats.DailyProgress> dailyProgress = new LinkedHashMap<>();
    }

    private static int safeCurrentLevelNumber() {
        try {
            return LearnerProfileStore.levelNumber();
        } catch (Throwable ignored) {
            return 1;
        }
    }

    private static LearnerProfile.Level safeCurrentLevel() {
        try {
            LearnerProfile.Level lvl = LearnerProfileStore.level();
            return lvl != null ? lvl : LearnerProfile.Level.DISCOVERER;
        } catch (Throwable ignored) {
            return LearnerProfile.Level.DISCOVERER;
        }
    }

    private static boolean safeAdaptiveScaffolding() {
        try {
            ModConfig cfg = ModConfig.get();
            return cfg != null && cfg.adaptiveScaffolding;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static ProgressStats.DailyProgress touchToday() {
        LocalDate today = LocalDate.now();
        String key = today.toString();
        if (data.dailyProgress == null) {
            data.dailyProgress = new LinkedHashMap<>();
        }
        if (!key.equals(data.lastActiveDate) || data.dailyProgress.size() > 370) {
            ProgressStats.pruneOlderThan(data.dailyProgress, today);
        }
        if (!key.equals(data.lastActiveDate)) {
            data.totalActiveDays++;
            data.lastActiveDate = key;
        }
        ProgressStats.DailyProgress dp = data.dailyProgress.computeIfAbsent(key, k -> new ProgressStats.DailyProgress());
        dp.activeLevel = Math.max(dp.activeLevel, safeCurrentLevelNumber());
        return dp;
    }

    private static void ensureToday() {
        String today = LocalDate.now().toString();
        if (!today.equals(data.lastPracticeDate)) {
            data.lastPracticeDate = today;
            data.practicedToday = 0;
            data.wordMasteryBeesToday = 0;
            data.wordPracticeEffortBeesToday = 0;
            data.chatMasteryBeesToday = 0;
            data.rewardedTrainingRoundsToday = 0;
            data.cleanStreakRewardsToday = 0;
            data.dailyFirstPracticeBonusAwardedToday = false;
        }
    }

    /**
     * Awards a one-time-per-day "+1 ★" start bonus on the very first completed practice of the day
     * (100% un-farmable because persisted in {@code heft.json} and reset only on date rollover).
     */
    private static int maybeAwardDailyStartStar(ProgressStats.DailyProgress dp) {
        if (!data.dailyFirstPracticeBonusAwardedToday) {
            data.dailyFirstPracticeBonusAwardedToday = true;
            data.totalBienchen += 1;
            if (dp != null) {
                dp.beesEarned += 1;
            }
            return 1;
        }
        return 0;
    }

    private static void incrementPracticedToday() {
        ensureToday();
        data.practicedToday++;
    }

    public static synchronized int getPracticedTodayCount() {
        ensureToday();
        return data.practicedToday;
    }

    private static StoreData data = new StoreData();

    public static synchronized void load() {
        if (Files.exists(HEFT_PATH)) {
            try {
                String json = Files.readString(HEFT_PATH, StandardCharsets.UTF_8);
                StoreData loaded = GSON.fromJson(json, StoreData.class);
                if (loaded != null) {
                    if (loaded.entries == null) {
                        loaded.entries = new LinkedHashMap<>();
                    }
                    if (loaded.ruleProgress == null) {
                        loaded.ruleProgress = new LinkedHashMap<>();
                    }
                    if (loaded.lastPracticeDate == null) {
                        loaded.lastPracticeDate = "";
                    }
                    if (loaded.dailyProgress == null) {
                        loaded.dailyProgress = new LinkedHashMap<>();
                    }
                    if (loaded.lastActiveDate == null) {
                        loaded.lastActiveDate = "";
                    }
                    if (loaded.dailyProgress.size() > 370) {
                        ProgressStats.pruneOlderThan(loaded.dailyProgress, LocalDate.now());
                    }
                    data = loaded;
                }
            } catch (Exception e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte Bienen-Heft nicht laden.", e);
            }
        }
    }

    public static synchronized void save() {
        String snapshot = GSON.toJson(data);
        BuchstabierbieneClient.runAsyncIo(() -> {
            try {
                Files.createDirectories(HEFT_PATH.getParent());
                Path tmp = HEFT_PATH.resolveSibling(HEFT_PATH.getFileName() + ".tmp");
                Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
                Files.move(tmp, HEFT_PATH, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte Bienen-Heft nicht speichern.", e);
            }
        });
    }

    /**
     * Records that the child improved a misspelled word (either by 1-click or by copying from the popup).
     * Never awards stars or honeycombs directly so deliberately mistyping & fixing cannot be gamed —
     * honeycombs are only earned by writing the word from memory (in a sent chat message or in "Schau - Merk - Tipp!").
     *
     * From 2+ Bienenstreifen (or when adaptive scaffolding is disabled), one-off pure mechanical keyboard slips
     * (transpositions excluding ei/ie, non-phonetic QWERTZ neighbors, fat-finger extra neighbor keys) are only
     * buffered in RAM on first occurrence and only enter the Bienen-Heft (or demote a mastered word) if repeated.
     */
    public static synchronized boolean recordImproved(String typed, String correctWord, boolean selfTyped) {
        if (correctWord == null || correctWord.isBlank()) return false;
        // Pure 1-character space-boundary shifts ("da sist" -> "das ist", "wollenw ir" -> "wollen wir")
        // are mechanical fast-typing slips and NEVER belong in the Bienen-Heft vocabulary list (on any tier).
        if (GermanPhonetics.isSpaceBoundaryShift(typed, correctWord)) {
            ProgressStats.DailyProgress dp = touchToday();
            dp.improvedWords++;
            data.totalImprovedWords++;
            save();
            return false;
        }
        long now = System.currentTimeMillis();
        String key = correctWord.toLowerCase(Locale.GERMAN);
        WordEntry entry = data.entries.get(key);
        boolean filterOneOffSlips = (!safeAdaptiveScaffolding() || safeCurrentLevelNumber() >= 2)
            && GermanPhonetics.isPureKeyboardSlip(typed, correctWord);

        if (entry == null) {
            if (filterOneOffSlips && !RECENT_KEYBOARD_SLIPS.contains(key)) {
                if (RECENT_KEYBOARD_SLIPS.size() >= 256) {
                    RECENT_KEYBOARD_SLIPS.clear();
                }
                RECENT_KEYBOARD_SLIPS.add(key);
                ProgressStats.DailyProgress dp = touchToday();
                dp.improvedWords++;
                data.totalImprovedWords++;
                save();
                return false;
            }
            RECENT_KEYBOARD_SLIPS.remove(key);
            entry = new WordEntry(correctWord, typed);
            data.entries.put(key, entry);
        } else {
            entry.lastTypo = typed;
            entry.timesHelped++;
            entry.lastSeenMs = now;
            if (!selfTyped && entry.isMastered()) {
                if (filterOneOffSlips && !RECENT_KEYBOARD_SLIPS.contains(key)) {
                    if (RECENT_KEYBOARD_SLIPS.size() >= 256) {
                        RECENT_KEYBOARD_SLIPS.clear();
                    }
                    RECENT_KEYBOARD_SLIPS.add(key);
                } else {
                    RECENT_KEYBOARD_SLIPS.remove(key);
                    entry.timesMastered = Math.max(0, entry.timesMastered - 1);
                }
            }
        }
        ProgressStats.DailyProgress dp = touchToday();
        dp.improvedWords++;
        data.totalImprovedWords++;
        save();
        return false;
    }

    /**
     * Checks a sent message for previously tricky words that the child now wrote correctly
     * on their own! Uses the same staged cooldowns (0s / 15 min / 12 h) and skips words that were
     * just 1-click-inserted in the same message. Awards +1 honeycomb and +1 Bienchen (capped at
     * {@link #MAX_CHAT_MASTERY_BEES_PER_DAY} per day) until mastered (3x).
     */
    public static synchronized List<String> checkMasteredInSentMessage(String message, Set<String> excludeWords) {
        lastChatMasteryStarsAwarded = 0;
        if (message == null || message.isBlank() || data.entries.isEmpty()) {
            return List.of();
        }
        String lowerMsg = message.toLowerCase(Locale.GERMAN).replace('’', '\'').replaceAll("\\s+", " ");
        List<String> praised = new ArrayList<>();
        String[] parts = lowerMsg.split("[^a-zäöüß]+");
        Set<String> uniqueWords = new HashSet<>(Arrays.asList(parts));
        // Also detect multi-word ("gar nicht", "zum Glück") and apostrophe ("geht's") entries in the Heft!
        for (String key : data.entries.keySet()) {
            if (key.indexOf(' ') >= 0 || key.indexOf('\'') >= 0) {
                int idx = lowerMsg.indexOf(key);
                while (idx >= 0) {
                    boolean startOk = (idx == 0) || !Character.isLetter(lowerMsg.charAt(idx - 1));
                    int end = idx + key.length();
                    boolean endOk = (end == lowerMsg.length()) || !Character.isLetter(lowerMsg.charAt(end));
                    if (startOk && endOk) {
                        uniqueWords.add(key);
                        break;
                    }
                    idx = lowerMsg.indexOf(key, idx + 1);
                }
            }
        }
        boolean changed = false;
        long now = System.currentTimeMillis();
        ensureToday();

        for (String w : uniqueWords) {
            if (w.isEmpty() || (excludeWords != null && excludeWords.contains(w))) continue;
            WordEntry entry = data.entries.get(w);
            if (entry != null && !entry.isMastered() && entry.timesHelped > 0) {
                if (remainingPracticeCooldownSeconds(entry) == 0) {
                    ProgressStats.DailyProgress dp = touchToday();
                    entry.timesMastered++;
                    entry.lastSeenMs = now;
                    entry.lastBeeMs = now;
                    if (entry.isMastered()) {
                        dp.masteredWords++;
                    }
                    if (data.chatMasteryBeesToday < MAX_CHAT_MASTERY_BEES_PER_DAY) {
                        data.totalBienchen += 1;
                        data.chatMasteryBeesToday++;
                        dp.beesEarned += 1;
                        lastChatMasteryStarsAwarded++;
                    }
                    praised.add(entry.word);
                    changed = true;
                }
            }
        }
        if (changed) {
            save();
        }
        return praised;
    }

    /** Returns how many stars (★) were actually awarded by the most recent {@link #checkMasteredInSentMessage} call. */
    public static synchronized int getLastChatMasteryStarsAwarded() {
        return lastChatMasteryStarsAwarded;
    }

    /**
     * Records a single genuine chat mastery of a previously practiced word (+1 honeycomb, +1 ★ up to 5/day).
     */
    public static synchronized boolean recordChatMastery(String word) {
        if (word == null || word.isBlank()) return false;
        WordEntry entry = data.entries.get(word.toLowerCase(Locale.GERMAN));
        if (entry == null || entry.isMastered() || entry.timesHelped <= 0) return false;
        if (remainingPracticeCooldownSeconds(entry) > 0) return false;

        long now = System.currentTimeMillis();
        ensureToday();
        ProgressStats.DailyProgress dp = touchToday();
        entry.timesMastered++;
        entry.lastSeenMs = now;
        entry.lastBeeMs = now;
        if (entry.isMastered()) {
            dp.masteredWords++;
        }
        boolean awarded = false;
        if (data.chatMasteryBeesToday < MAX_CHAT_MASTERY_BEES_PER_DAY) {
            data.totalBienchen += 1;
            data.chatMasteryBeesToday++;
            dp.beesEarned += 1;
            awarded = true;
        }
        save();
        return awarded;
    }

    /**
     * Returns remaining spaced-repetition cooldown seconds before the next honeycomb for a word
     * (0 if ready now or already mastered).
     */
    public static int remainingPracticeCooldownSeconds(WordEntry entry) {
        if (entry == null || entry.isMastered() || entry.lastBeeMs <= 0L) return 0;
        long reqCd = requiredCooldownMs(entry);
        if (reqCd <= 0L) return 0;
        long elapsed = System.currentTimeMillis() - entry.lastBeeMs;
        if (elapsed >= reqCd) return 0;
        return (int) Math.ceil((reqCd - elapsed) / 1000.0);
    }

    /** Human-readable long-term cooldown format (e.g. "3 Tage", "1 Tag", "8 Std.", "14 Min.", "45s"). */
    public static String formatCooldown(int seconds) {
        if (seconds <= 0) return "";
        if (seconds >= 86_400) {
            int days = seconds / 86_400;
            return days == 1 ? "1 Tag" : days + " Tage";
        }
        if (seconds >= 3_600) {
            int hours = seconds / 3_600;
            return hours + " Std.";
        }
        if (seconds >= 60) {
            int mins = seconds / 60;
            return mins + " Min.";
        }
        return seconds + "s";
    }

    /** Compact cooldown format for 2-column training cards (e.g. "3T", "8h", "12m", "45s"). */
    public static String formatCooldownShort(int seconds) {
        if (seconds <= 0) return "";
        if (seconds >= 86_400) {
            return (seconds / 86_400) + "T";
        }
        if (seconds >= 3_600) {
            return (seconds / 3_600) + "h";
        }
        if (seconds >= 60) {
            return (seconds / 60) + "m";
        }
        return seconds + "s";
    }

    /**
     * Records a successful voluntary practice attempt inside the Bienen-Heft ("Schau - Merk - Tipp!").
     * Anti-farming:
     * - Every 3 practiced word honeycombs earn +1 ★ effort star (capped at {@link #MAX_WORD_EFFORT_BEES_PER_DAY}/day).
     * - Reaching full mastery (3/3) grants +{@link #WORD_MASTERY_BONUS_STARS} ★ (capped at {@link #MAX_WORD_MASTERY_BEES_PER_DAY}/day).
     * - First completed practice of the day also grants the +1 ★ daily start star.
     *
     * @return remaining cooldown seconds (>0) if practiced too recently, or 0 on success
     */
    public static synchronized int recordPracticeSuccess(String word) {
        lastPracticeBeesAwarded = 0;
        if (word == null || word.isBlank()) return 0;
        String key = word.toLowerCase(Locale.GERMAN);
        WordEntry entry = data.entries.get(key);
        if (entry == null || entry.isMastered()) return 0;

        int rem = remainingPracticeCooldownSeconds(entry);
        if (rem > 0) {
            return rem;
        }

        long now = System.currentTimeMillis();
        ensureToday();
        ProgressStats.DailyProgress dp = touchToday();
        entry.timesMastered++;
        entry.lastSeenMs = now;
        entry.lastBeeMs = now;
        dp.wordPractices++;
        data.totalWordPractices++;

        int awarded = 0;
        data.wordPracticeEffortProgress++;
        if (data.wordPracticeEffortProgress >= WORD_EFFORT_GOAL) {
            data.wordPracticeEffortProgress = 0;
            if (data.wordPracticeEffortBeesToday < MAX_WORD_EFFORT_BEES_PER_DAY) {
                data.totalBienchen += 1;
                data.wordPracticeEffortBeesToday++;
                dp.beesEarned += 1;
                awarded += 1;
            }
        }
        if (entry.isMastered()) {
            dp.masteredWords++;
            if (data.wordMasteryBeesToday < MAX_WORD_MASTERY_BEES_PER_DAY) {
                data.totalBienchen += WORD_MASTERY_BONUS_STARS;
                data.wordMasteryBeesToday++;
                dp.beesEarned += WORD_MASTERY_BONUS_STARS;
                awarded += WORD_MASTERY_BONUS_STARS;
            }
        }
        awarded += maybeAwardDailyStartStar(dp);
        lastPracticeBeesAwarded = awarded;
        incrementPracticedToday();
        save();
        return 0;
    }

    /** Alias for {@link #recordPracticeSuccess(String)} for consistent naming. */
    public static synchronized int recordPracticeCorrect(String correctWord) {
        return recordPracticeSuccess(correctWord);
    }

    /** Returns how many stars (★) the most recent {@link #recordPracticeSuccess(String)} call awarded. */
    public static synchronized int getLastPracticeBeesAwarded() {
        return lastPracticeBeesAwarded;
    }

    public static synchronized void removeWord(String word) {
        if (word == null) return;
        if (data.entries.remove(word.toLowerCase(Locale.GERMAN)) != null) {
            save();
        }
    }

    /** Moves a mastered word back into Übungswörter (0 honeycombs) while keeping all earned stars! */
    public static synchronized void resetWordForPractice(String word) {
        if (word == null) return;
        WordEntry entry = data.entries.get(word.toLowerCase(Locale.GERMAN));
        if (entry != null) {
            entry.timesMastered = 0;
            entry.lastBeeMs = 0L;
            entry.lastSeenMs = System.currentTimeMillis();
            save();
        }
    }

    /**
     * Collects error-free chat messages (with >= 3 words) without hard-resetting on mistakes!
     * Every 5 collected clean messages (with a 5-minute cooldown and capped at
     * {@link #MAX_CLEAN_STREAK_REWARDS_PER_DAY}/day = max. 6 ★/day), awards +2 ★.
     * Persisted in {@code heft.json} so short sessions keep their progress and restarts cannot exploit it.
     */
    public static synchronized boolean recordSentChatCleanliness(int wordCount, boolean hadAnyIssueOrAssist) {
        if (hadAnyIssueOrAssist) {
            return false; // Mistake simply doesn't count — never wipes earlier clean progress!
        }
        if (wordCount < 3) {
            return false; // Ignore tiny "hi"/"ok" messages
        }
        ensureToday();
        ProgressStats.DailyProgress dp = touchToday();
        dp.cleanMessages++;
        data.totalCleanMessages++;
        boolean rewarded = false;
        data.cleanMessageStreak++;
        if (data.cleanMessageStreak >= CLEAN_STREAK_GOAL) {
            if (data.cleanStreakRewardsToday < MAX_CLEAN_STREAK_REWARDS_PER_DAY) {
                long now = System.currentTimeMillis();
                if (data.lastCleanStreakMs == 0L || now - data.lastCleanStreakMs >= CLEAN_STREAK_COOLDOWN_MS) {
                    data.cleanMessageStreak = 0;
                    data.lastCleanStreakMs = now;
                    data.cleanStreakRewardsToday++;
                    data.totalBienchen += 2;
                    dp.beesEarned += 2;
                    rewarded = true;
                } else {
                    data.cleanMessageStreak = CLEAN_STREAK_GOAL;
                }
            } else {
                data.cleanMessageStreak = 0;
            }
        }
        save();
        return rewarded;
    }

    // =========================================================================
    // Cloze-Training ("Lückentext") & Confusion-Rule Progress (un-gameable!)
    // =========================================================================

    private static String normalizeRuleId(String ruleId) {
        return (ruleId == null) ? "" : ruleId.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Records that a grammar/confusion rule was triggered in chat so the Training tab
     * automatically prioritizes it for the child. For already mastered rules, the Meisterwabe
     * stays intact and only gets a gentle {@code needsReview} flag for optional review.
     */
    public static synchronized void recordRuleTriggered(String ruleId) {
        String key = normalizeRuleId(ruleId);
        if (key.isEmpty()) return;
        RuleProgress rp = data.ruleProgress.computeIfAbsent(key, k -> new RuleProgress());
        rp.timesTriggeredInChat++;
        if (rp.isMastered()) {
            rp.needsReview = true;
        }
        save();
    }

    /**
     * Returns true if a mastered rule was encountered again in chat and gently invites a quick review
     * (without ever removing honeycombs or downgrading the Meisterwabe).
     */
    public static synchronized boolean getRuleNeedsReview(String ruleId) {
        String key = normalizeRuleId(ruleId);
        if (key.isEmpty()) return false;
        RuleProgress rp = data.ruleProgress.get(key);
        return rp != null && rp.isMastered() && rp.needsReview;
    }

    /**
     * Returns rule IDs that were triggered in chat and are not yet mastered (honeycombs < 3),
     * ordered by most frequently triggered first, followed by mastered rules flagged with
     * {@code needsReview} so the 5-sentence honey round gently refreshes them.
     */
    public static synchronized Set<String> getPriorityRuleIds() {
        List<Map.Entry<String, RuleProgress>> unmasteredPriority = new ArrayList<>();
        List<Map.Entry<String, RuleProgress>> masteredReview = new ArrayList<>();
        for (Map.Entry<String, RuleProgress> e : data.ruleProgress.entrySet()) {
            RuleProgress rp = e.getValue();
            if (rp == null) continue;
            if (rp.timesTriggeredInChat > 0 && rp.honeycombs < RULE_MASTERY_GOAL) {
                unmasteredPriority.add(e);
            } else if (rp.isMastered() && rp.needsReview) {
                masteredReview.add(e);
            }
        }
        Comparator<Map.Entry<String, RuleProgress>> cmp = (a, b) -> {
            int trigCmp = Integer.compare(b.getValue().timesTriggeredInChat, a.getValue().timesTriggeredInChat);
            if (trigCmp != 0) return trigCmp;
            return Integer.compare(a.getValue().honeycombs, b.getValue().honeycombs);
        };
        unmasteredPriority.sort(cmp);
        masteredReview.sort(cmp);
        Set<String> result = new LinkedHashSet<>();
        for (Map.Entry<String, RuleProgress> e : unmasteredPriority) {
            result.add(e.getKey());
        }
        for (Map.Entry<String, RuleProgress> e : masteredReview) {
            result.add(e.getKey());
        }
        return result;
    }

    /** Returns 0..3 honeycombs earned for the given rule (3 = mastered!). */
    public static synchronized int getRuleHoneycombs(String ruleId) {
        return Math.min(RULE_MASTERY_GOAL, getRuleLevel(ruleId));
    }

    /** Returns the uncapped rule mastery level (0, 1, 2, 3, 4, ...; >= 3 means mastered / prestige!). */
    public static synchronized int getRuleLevel(String ruleId) {
        String key = normalizeRuleId(ruleId);
        if (key.isEmpty()) return 0;
        RuleProgress rp = data.ruleProgress.get(key);
        return rp != null ? Math.max(0, rp.honeycombs) : 0;
    }

    /** Returns prestige level of the Meisterwabe: 0 before mastery, ★1 at level 3, ★2 at level 4, ★3 at level 5, ... */
    public static int getRulePrestigeLevel(String ruleId) {
        int level = getRuleLevel(ruleId);
        return level >= RULE_MASTERY_GOAL ? (level - 2) : 0;
    }

    /** Returns how many times the child encountered this rule in chat. */
    public static synchronized int getRuleChatTriggers(String ruleId) {
        String key = normalizeRuleId(ruleId);
        if (key.isEmpty()) return 0;
        RuleProgress rp = data.ruleProgress.get(key);
        return rp != null ? Math.max(0, rp.timesTriggeredInChat) : 0;
    }

    /**
     * Returns remaining spaced-repetition cooldown seconds before the next honeycomb or prestige upgrade
     * for a rule (0 if ready now). Applies to both unmastered levels (1..2) and prestige levels (>= 3).
     */
    public static synchronized int remainingRuleCooldownSeconds(String ruleId) {
        String key = normalizeRuleId(ruleId);
        if (key.isEmpty()) return 0;
        RuleProgress rp = data.ruleProgress.get(key);
        if (rp == null || rp.honeycombs <= 0 || rp.lastPracticedMs <= 0L) return 0;
        long reqCd = requiredRuleCooldownMs(rp.honeycombs);
        if (reqCd <= 0L) return 0;
        long elapsed = System.currentTimeMillis() - rp.lastPracticedMs;
        if (elapsed >= reqCd) return 0;
        return (int) Math.ceil((reqCd - elapsed) / 1000.0);
    }

    /**
     * Records a completed 5-sentence (or custom) cloze training round.
     * No zero-rounds: every completed round awards at least +1 ★ for staying with it
     * (4–5/5 → +2 ★, 0–3/5 → +1 ★; for <5 sentences: >= 80% → +2 ★, else +1 ★), up to
     * {@link #MAX_REWARDED_CLOZE_ROUNDS_PER_DAY} rewarded rounds per day, plus the
     * one-time-per-day +1 ★ daily start star on the very first practice of the day.
     *
     * @return total number of stars (★) awarded
     */
    public static synchronized int recordClozeRoundCompleted(int correct, int total) {
        ensureToday();
        ProgressStats.DailyProgress dp = touchToday();
        data.totalClozeRoundsCompleted++;
        dp.clozeRounds++;
        incrementPracticedToday();

        int baseStars = 0;
        if (total > 0) {
            if (total >= 5) {
                baseStars = (correct >= 4) ? 2 : 1;
            } else {
                baseStars = (correct * 5 >= total * 4) ? 2 : 1;
            }
        }

        int awarded = 0;
        if (baseStars > 0 && data.rewardedTrainingRoundsToday < MAX_REWARDED_CLOZE_ROUNDS_PER_DAY) {
            data.rewardedTrainingRoundsToday++;
            data.totalBienchen += baseStars;
            awarded += baseStars;
            dp.beesEarned += baseStars;
        }
        if (total > 0) {
            awarded += maybeAwardDailyStartStar(dp);
        }
        save();
        return awarded;
    }

    /**
     * Records a successful single-rule practice (passing threshold reached on first try).
     * Fills +1 honeycomb or levels up the unlimited Meisterwabe (✦1 → ✦2 → ✦3 …) once the
     * spaced-repetition cooldown has elapsed. Awards +1 ★ for levels 1–2 and +2 ★ for reaching
     * the Meisterwabe (level 3) and every further prestige upgrade (level >= 4), against the
     * daily fair training limit ({@link #MAX_REWARDED_CLOZE_ROUNDS_PER_DAY}), plus the one-time
     * +1 ★ daily start star on the first practice of the day.
     * Never deducts honeycombs or sets cooldowns on failure (caller only invokes on pass).
     */
    public static synchronized RulePracticeResult recordRulePracticeSuccess(String ruleId) {
        String key = normalizeRuleId(ruleId);
        if (key.isEmpty()) {
            return new RulePracticeResult(false, 0, 0, 0, false);
        }
        ensureToday();
        ProgressStats.DailyProgress dp = touchToday();
        RuleProgress rp = data.ruleProgress.computeIfAbsent(key, k -> new RuleProgress());

        int remCd = remainingRuleCooldownSeconds(key);
        if (remCd > 0) {
            rp.needsReview = false;
            dp.clozeRounds++;
            int dailyBonus = maybeAwardDailyStartStar(dp);
            incrementPracticedToday();
            save();
            return new RulePracticeResult(false, dailyBonus, remCd, rp.honeycombs, rp.isMastered());
        }

        rp.honeycombs = Math.max(0, rp.honeycombs) + 1;
        rp.lastPracticedMs = System.currentTimeMillis();
        rp.needsReview = false;
        dp.clozeRounds++;
        int rewardAmount = rp.honeycombs >= RULE_MASTERY_GOAL ? 2 : 1;
        int awarded = 0;
        if (data.rewardedTrainingRoundsToday < MAX_REWARDED_CLOZE_ROUNDS_PER_DAY) {
            data.rewardedTrainingRoundsToday++;
            data.totalBienchen += rewardAmount;
            awarded += rewardAmount;
            dp.beesEarned += rewardAmount;
        }
        awarded += maybeAwardDailyStartStar(dp);
        incrementPracticedToday();
        save();
        return new RulePracticeResult(true, awarded, 0, rp.honeycombs, rp.isMastered());
    }

    /** Returns how many rewarded training rounds (cloze rounds / rule honeycombs) remain today. */
    public static synchronized int getRemainingRewardedRoundsToday() {
        ensureToday();
        return Math.max(0, MAX_REWARDED_CLOZE_ROUNDS_PER_DAY - data.rewardedTrainingRoundsToday);
    }

    /** Returns the number of language rules that have reached all 3 honeycombs. */
    public static synchronized int getMasteredRuleCount() {
        int count = 0;
        for (RuleProgress rp : data.ruleProgress.values()) {
            if (rp != null && rp.isMastered()) {
                count++;
            }
        }
        return count;
    }

    /** Returns the total number of completed cloze training rounds. */
    public static synchronized int getTotalClozeRoundsCompleted() {
        return data.totalClozeRoundsCompleted;
    }

    /** Returns an aggregated positive progress summary for the requested time range. */
    public static synchronized ProgressStats.PeriodSummary getProgressSummary(ProgressStats.Range range) {
        LocalDate today = LocalDate.now();
        Map<String, ProgressStats.DailyProgress> map = data.dailyProgress != null ? data.dailyProgress : Map.of();
        return switch (range != null ? range : ProgressStats.Range.WEEK_7D) {
            case WEEK_7D -> ProgressStats.summarizeWeek(map, today);
            case MONTH_30D -> ProgressStats.summarizeMonth(map, today);
            case YEAR_12M -> ProgressStats.summarizeYear(map, today);
            case ALL_TIME -> ProgressStats.summarizeAllTime(
                data.totalActiveDays,
                data.totalBienchen,
                data.totalCleanMessages,
                getMasteredWords().size(),
                data.totalClozeRoundsCompleted + data.totalWordPractices,
                data.totalImprovedWords,
                data.totalWordsChecked,
                data.totalCorrectWordsChecked
            );
        };
    }

    /**
     * Records basic-spelling word accuracy from a qualified sent chat message (>= 2 words).
     * Context/grammar rules from higher Bienenstreifen tiers are excluded from {@code correctBasicWords}
     * so leveling up never artificially lowers the child's writing-confidence curve.
     */
    public static synchronized void recordCheckedWords(int totalWords, int correctBasicWords) {
        if (totalWords <= 0) return;
        int clampedCorrect = Math.max(0, Math.min(totalWords, correctBasicWords));
        ProgressStats.DailyProgress dp = touchToday();
        dp.totalWordsChecked += totalWords;
        dp.correctWordsChecked += clampedCorrect;
        data.totalWordsChecked += totalWords;
        data.totalCorrectWordsChecked += clampedCorrect;
        save();
    }

    public static synchronized int getTotalWordsChecked() {
        return Math.max(0, data.totalWordsChecked);
    }

    public static synchronized int getTotalCorrectWordsChecked() {
        int words = Math.max(0, data.totalWordsChecked);
        return Math.max(0, Math.min(words, data.totalCorrectWordsChecked));
    }

    public static synchronized int getTotalActiveDays() {
        return Math.max(0, data.totalActiveDays);
    }

    public static synchronized int getTotalCleanMessages() {
        return Math.max(0, data.totalCleanMessages);
    }

    public static synchronized int getTotalImprovedWords() {
        return Math.max(0, data.totalImprovedWords);
    }

    public static synchronized int getTotalWordPractices() {
        return Math.max(0, data.totalWordPractices);
    }

    /** Returns up to 12 recent/frequent practice words for adaptive sound-rule selection in ClozeTrainer. */
    public static synchronized Set<String> getRecentMistakeWords() {
        Set<String> words = new LinkedHashSet<>();
        for (WordEntry e : getPracticeWords()) {
            if (e.word != null && !e.word.isBlank()) {
                words.add(e.word);
                if (words.size() >= 12) break;
            }
        }
        return words;
    }

    public static synchronized boolean hasWord(String word) {
        return word != null && data.entries.containsKey(word.toLowerCase(Locale.GERMAN));
    }

    public static synchronized int getMasteredCount(String word) {
        if (word == null) return 0;
        WordEntry entry = data.entries.get(word.toLowerCase(Locale.GERMAN));
        return entry != null ? entry.timesMastered : 0;
    }

    public static synchronized int getTotalBienchen() {
        return data.totalBienchen;
    }

    /** Alias for {@link #getTotalBienchen()} using the unified "Sterne (★)" terminology. */
    public static synchronized int getTotalStars() {
        return data.totalBienchen;
    }

    public static synchronized List<WordEntry> getPracticeWords() {
        return data.entries.values().stream()
            .filter(e -> !e.isMastered())
            // 1) "Almost mastered" words (2/3 honeycombs) for quick motivation
            // 2) Most frequent everyday typos (timesHelped) so kids see the biggest impact first
            // 3) Most recently seen
            .sorted((a, b) -> {
                boolean aAlmost = a.timesMastered == MASTERY_GOAL - 1;
                boolean bAlmost = b.timesMastered == MASTERY_GOAL - 1;
                if (aAlmost != bAlmost) return aAlmost ? -1 : 1;
                int freqCmp = Integer.compare(b.timesHelped, a.timesHelped);
                if (freqCmp != 0) return freqCmp;
                return Long.compare(b.lastSeenMs, a.lastSeenMs);
            })
            .toList();
    }

    public static synchronized List<WordEntry> getMasteredWords() {
        return data.entries.values().stream()
            .filter(WordEntry::isMastered)
            .sorted((a, b) -> Long.compare(b.lastSeenMs, a.lastSeenMs))
            .toList();
    }

    public static Path getExportPath() {
        return HEFT_PATH.resolveSibling("bienen-heft-uebersicht.txt");
    }

    /**
     * Builds an encouraging, parent- and teacher-friendly UTF-8 summary of the child's Bienen-Heft
     * (achievements first, never lists past typos as an "error log").
     */
    public static synchronized String buildSummaryText(String rankName, java.time.LocalDate date) {
        List<WordEntry> mastered = getMasteredWords();
        List<WordEntry> practice = getPracticeWords();
        int stars = data.totalBienchen;
        String resolvedRank = (rankName != null && !rankName.isBlank())
            ? rankName
            : ProgressStats.rankStatusFor(stars).displayName();
        String starWord = (stars == 1) ? "Stern" : "Sterne";
        String formattedDate = date.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));

        StringBuilder sb = new StringBuilder();
        sb.append("==================================================\n");
        sb.append("MEIN BIENEN-HEFT — LERNÜBERSICHT\n");
        sb.append("Stand: ").append(formattedDate).append('\n');
        sb.append("==================================================\n\n");

        int masteredRules = getMasteredRuleCount();
        int clozeRounds = data.totalClozeRoundsCompleted;

        sb.append("Rang: ").append(resolvedRank).append(" (").append(stars).append(' ').append(starWord).append(" ★ gesammelt)\n");
        sb.append("Gemeisterte Wörter: ").append(mastered.size())
          .append(" | Aktuelle Übungswörter: ").append(practice.size()).append('\n');
        sb.append("Sprachregeln gemeistert: ").append(masteredRules)
          .append(" | Lückentext-Runden geübt: ").append(clozeRounds).append('\n');
        sb.append(buildScaffoldingSummaryLine()).append('\n');

        if (mastered.isEmpty() && practice.isEmpty()) {
            sb.append("Das Bienen-Heft ist noch ganz frisch — sobald erste\n");
            sb.append("Wörter geübt werden, erscheinen sie hier.\n\n");
        } else {
            if (!mastered.isEmpty()) {
                sb.append("--------------------------------------------------\n");
                sb.append("KANN ICH SCHON! (3× selbst richtig geschrieben)\n");
                sb.append("--------------------------------------------------\n");
                for (WordEntry e : mastered) {
                    sb.append("- ").append(e.word).append('\n');
                }
                sb.append('\n');
            }
            if (!practice.isEmpty()) {
                sb.append("--------------------------------------------------\n");
                sb.append("GERADE AM ÜBEN (Honigwaben-Fortschritt)\n");
                sb.append("--------------------------------------------------\n");
                for (WordEntry e : practice) {
                    int combs = Math.min(MASTERY_GOAL, Math.max(0, e.timesMastered));
                    String note = combs == MASTERY_GOAL - 1 ? " — fast geschafft!" : "";
                    sb.append(String.format("- %-18s (%d/%d Waben%s)\n", e.word, combs, MASTERY_GOAL, note));
                }
                sb.append('\n');
            }
        }

        List<String> recentMastered = mastered.stream()
            .map(e -> e.word)
            .filter(w -> w != null && !w.isBlank())
            .limit(5)
            .toList();
        sb.append(ProgressStats.buildExportProgressSection(
            data.dailyProgress != null ? data.dailyProgress : Map.of(),
            date != null ? date : LocalDate.now(),
            data.totalActiveDays,
            stars,
            data.totalCleanMessages,
            mastered.size(),
            clozeRounds + data.totalWordPractices,
            data.totalImprovedWords,
            data.totalWordsChecked,
            data.totalCorrectWordsChecked,
            recentMastered,
            safeCurrentLevel(),
            safeAdaptiveScaffolding()
        ));

        sb.append("--------------------------------------------------\n");
        sb.append("Tipp für Eltern & Lehrkräfte:\n");
        sb.append("Diese Wörter stammen aus dem eigenen Schreiben im\n");
        sb.append("Spiel. Ein kurzes Lob für gemeisterte Wörter\n");
        sb.append("motiviert besonders! Bei Übungswörtern hilft oft\n");
        sb.append("ein gemeinsamer Blick auf die knifflige Stelle.\n\n");
        sb.append("(100 % lokal gespeichert — Buchstabierbiene)\n");
        return sb.toString();
    }

    private static String buildScaffoldingSummaryLine() {
        try {
            ModConfig cfg = ModConfig.get();
            if (cfg != null && cfg.adaptiveScaffolding) {
                var level = LearnerProfileStore.level();
                if (level != null && level.label() != null && !level.label().isBlank()) {
                    return "Aktuelle Tipp-Tiefe: " + level.label() + " (wächst automatisch mit)\n";
                }
            } else if (cfg != null) {
                return "Aktuelle Tipp-Tiefe: Alle Tipps dauerhaft aktiv\n";
            }
        } catch (Throwable ignored) {
            // Graceful fallback when called in headless unit tests without FabricLoader
        }
        return "Aktuelle Tipp-Tiefe: Alle Tipps dauerhaft aktiv\n";
    }

    /**
     * Atomically exports the child's Bienen-Heft summary to config/buchstabierbiene/bienen-heft-uebersicht.txt.
     */
    public static Path exportSummaryText(String rankName) throws IOException {
        String content = buildSummaryText(rankName, java.time.LocalDate.now());
        Path target = getExportPath();
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    /**
     * Seeds deterministic in-memory demo progress for automated client screenshot GameTests.
     * Does not touch production saves when used inside isolated GameTest worlds.
     */
    public static synchronized void seedDemoProgress(
            int totalStars,
            int totalActiveDays,
            int totalCleanMessages,
            int totalClozeRounds,
            Map<LocalDate, ProgressStats.DailyProgress> dailyEntries,
            Map<String, RuleProgress> ruleEntries
    ) {
        data.totalBienchen = Math.max(0, totalStars);
        data.totalActiveDays = Math.max(0, totalActiveDays);
        data.totalCleanMessages = Math.max(0, totalCleanMessages);
        data.totalClozeRoundsCompleted = Math.max(0, totalClozeRounds);
        data.totalWordsChecked = 0;
        data.totalCorrectWordsChecked = 0;
        data.dailyProgress = new LinkedHashMap<>();
        if (dailyEntries != null) {
            for (var e : dailyEntries.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                data.dailyProgress.put(e.getKey().toString(), e.getValue());
                data.totalWordsChecked += Math.max(0, e.getValue().totalWordsChecked);
                data.totalCorrectWordsChecked += Math.max(0, Math.min(e.getValue().totalWordsChecked, e.getValue().correctWordsChecked));
                data.lastActiveDate = e.getKey().toString();
            }
        }
        if (ruleEntries != null) {
            data.ruleProgress = new LinkedHashMap<>(ruleEntries);
        }
    }
}
