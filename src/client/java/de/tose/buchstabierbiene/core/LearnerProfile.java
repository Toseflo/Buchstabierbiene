package de.tose.buchstabierbiene.core;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Adaptive 3-tier scaffolding profile for Buchstabierbiene (pure Java, zero Minecraft/Fabric dependencies).
 *
 * Tracks the child's recent basic-spelling error rate using a word-weighted, bias-corrected
 * exponentially weighted moving average (EWMA, per-word decay 0.990, capped at 20 words/msg) with
 * wide hysteresis, cooldowns, multi-day demotion protection, and a post-demotion same-day lock so
 * scaffolding levels progress smoothly without oscillation or "tired evening" regressions.
 *
 * Privacy guarantee: only aggregate numeric statistics, enum counters, and ISO dates are stored —
 * never chat text, individual words, player names, or server identifiers.
 */
public final class LearnerProfile {

    /** Adaptive scaffolding tip-package levels (what the bee checks in chat — decoupled from star ranks). */
    public enum Level {
        DISCOVERER(1, "Tipps 1/3 · Alltagswörter", "Alltagswörter"),
        PRACTICED(2, "Tipps 2/3 · + Wort-Paare", "+ Wort-Paare"),
        LANGUAGE_PRO(3, "Tipps 3/3 · + Profi-Tipps", "+ Profi-Tipps");

        private final int level;
        private final String label;
        private final String shortName;

        Level(int level, String label, String shortName) {
            this.level = level;
            this.label = label;
            this.shortName = shortName;
        }

        public int level() {
            return level;
        }

        public String label() {
            return label;
        }

        public String shortName() {
            return shortName;
        }

        public static Level fromInt(int n) {
            if (n <= 1) return DISCOVERER;
            if (n == 2) return PRACTICED;
            return LANGUAGE_PRO;
        }
    }

    /** Broad, privacy-safe error categories (no words or text stored). */
    public enum ErrorCategory {
        BASIC_PHONETIC,
        COMPOUND_JOIN,
        CASE_SPLIT,
        CONFUSION_PAIR,
        VERB_CONJUGATION
    }

    /** Emitted whenever the profile transitions up or down by one scaffolding level. */
    public record TransitionEvent(
        Level previous,
        Level current,
        boolean promoted,
        boolean firstTimeReached,
        long timestampMs
    ) {}

    /** Single observed chat message summary fed into {@link #observe(Observation)}. */
    public record Observation(
        int wordCount,
        int basicErrors,
        int contextErrors,
        Map<ErrorCategory, Integer> categoryHits,
        long timestampMs,
        LocalDate localDate
    ) {}

    /**
     * JSON-serializable persistence snapshot.
     * Privacy contract: contains exclusively numeric fields, valid {@link ErrorCategory} enum keys,
     * and ISO-8601 date strings — never words, chat texts, player names, or server IDs.
     */
    public static final class Snapshot {
        public int schemaVersion = 1;
        public int level = 1;
        public int highestLevelReached = 1;
        public double ewmaBasicErrorRate = 0.10;
        public double ewmaRawSum = 0.0;
        public double ewmaWeightSum = 0.0;
        public int qualifiedMessages = 0;
        public int totalWordsObserved = 0;
        public int promoteStreak = 0;
        public int demoteStreak = 0;
        public int messagesSinceLastTransition = 0;
        public String lastTransitionDate = "";
        public boolean lastTransitionWasDemotion = false;
        public String lastDemoteEvidenceDate = "";
        public int demoteEvidenceDays = 0;
        public Map<String, Integer> categoryCounts = new LinkedHashMap<>();

        public Snapshot() {}
    }

    // Calibrated constants tuned to real German elementary-school chat error rates (no sentence-length gate!)
    public static final double WORD_DECAY = 0.990;
    public static final int MAX_EWMA_WORDS_PER_MSG = 20;
    public static final int MIN_QUALIFIED_WORDS = 2;

    public static final double PROMOTE_L1_TO_L2_RATE = 0.055;
    public static final int PROMOTE_L1_TO_L2_MIN_MSGS = 12;
    public static final int PROMOTE_L1_TO_L2_MIN_WORDS = 40;
    public static final int PROMOTE_L1_TO_L2_STREAK = 6;
    public static final int PROMOTE_L1_TO_L2_COOLDOWN = 12;

    public static final double DEMOTE_L2_TO_L1_RATE = 0.095;
    public static final int DEMOTE_L2_TO_L1_STREAK = 18;
    public static final int DEMOTE_L2_TO_L1_COOLDOWN = 20;
    public static final int DEMOTE_MIN_EVIDENCE_DAYS = 2;

    public static final double PROMOTE_L2_TO_L3_RATE = 0.018;
    public static final int PROMOTE_L2_TO_L3_MIN_MSGS = 35;
    public static final int PROMOTE_L2_TO_L3_MIN_WORDS = 160;
    public static final int PROMOTE_L2_TO_L3_STREAK = 10;
    public static final int PROMOTE_L2_TO_L3_COOLDOWN = 20;

    public static final double DEMOTE_L3_TO_L2_RATE = 0.050;
    public static final int DEMOTE_L3_TO_L2_STREAK = 18;
    public static final int DEMOTE_L3_TO_L2_COOLDOWN = 20;

    private static final double DEFAULT_EWMA_RATE = 0.10;
    // Upper bound for legitimate word-weighted EWMA sum: 20 / (1 - 0.990^20) ~= 109.83
    private static final double MAX_EWMA_WEIGHT = 120.0;

    private static final Set<String> TIER_2_RULES = Set.of(
        "sahen_sachen",
        "du_verb",
        "seid_seit",
        "tot_tod",
        "wieder_wider",
        "viel_fiel",
        "war_wahr",
        "mehr_meer"
    );

    private static final Set<String> TIER_3_RULES = Set.of(
        "wir_verb",
        "ihr_verb",
        "man_mann",
        "den_denn",
        "wen_wenn",
        "im_ihm",
        "in_ihn",
        "das_dass",
        "ist_isst"
    );

    private static final Set<String> VERB_CONJUGATION_RULES = Set.of(
        "du_verb",
        "wir_verb",
        "ihr_verb"
    );

    private Level level = Level.DISCOVERER;
    private int highestLevelReached = 1;
    private double ewmaBasicErrorRate = DEFAULT_EWMA_RATE;
    private double ewmaRawSum = 0.0;
    private double ewmaWeightSum = 0.0;
    private int qualifiedMessages = 0;
    private int totalWordsObserved = 0;
    private int promoteStreak = 0;
    private int demoteStreak = 0;
    private int messagesSinceLastTransition = 0;
    private String lastTransitionDate = "";
    private boolean lastTransitionWasDemotion = false;
    private String lastDemoteEvidenceDate = "";
    private int demoteEvidenceDays = 0;
    private final EnumMap<ErrorCategory, Integer> categoryCounts = new EnumMap<>(ErrorCategory.class);

    public LearnerProfile() {}

    /**
     * Observes a completed chat message and updates the bias-corrected EWMA, hysteresis streaks,
     * and scaffolding level. Messages with fewer than {@link #MIN_QUALIFIED_WORDS} words are ignored.
     *
     * @return a {@link TransitionEvent} if the level changed, or {@code null} otherwise
     */
    public synchronized TransitionEvent observe(Observation obs) {
        if (obs == null || obs.wordCount() < MIN_QUALIFIED_WORDS) {
            return null;
        }

        int words = obs.wordCount();
        double clampedErrors = Math.max(0, Math.min(words, obs.basicErrors()));
        double msgRate = clampedErrors / (double) words;
        double w = Math.min(words, MAX_EWMA_WORDS_PER_MSG);
        double scaledErrors = msgRate * w;
        double decay = Math.pow(WORD_DECAY, w);

        ewmaRawSum = decay * ewmaRawSum + scaledErrors;
        ewmaWeightSum = decay * ewmaWeightSum + w;
        ewmaBasicErrorRate = ewmaWeightSum > 0.0 ? (ewmaRawSum / ewmaWeightSum) : DEFAULT_EWMA_RATE;

        qualifiedMessages++;
        totalWordsObserved += words;
        messagesSinceLastTransition++;

        if (obs.categoryHits() != null && !obs.categoryHits().isEmpty()) {
            for (Map.Entry<ErrorCategory, Integer> entry : obs.categoryHits().entrySet()) {
                ErrorCategory cat = entry.getKey();
                Integer count = entry.getValue();
                if (cat != null && count != null && count > 0) {
                    categoryCounts.merge(cat, count, Integer::sum);
                }
            }
        }

        LocalDate date = obs.localDate() != null ? obs.localDate() : LocalDate.now();
        String dateStr = date.toString();

        return evaluateTransition(msgRate, dateStr, obs.timestampMs());
    }

    private TransitionEvent evaluateTransition(double msgRate, String dateStr, long timestampMs) {
        boolean sameDayDemotionLock = lastTransitionWasDemotion && dateStr.equals(lastTransitionDate);
        switch (level) {
            case DISCOVERER -> {
                if (ewmaBasicErrorRate <= PROMOTE_L1_TO_L2_RATE) {
                    promoteStreak++;
                    clearDemoteEvidence();
                    if (!sameDayDemotionLock
                            && qualifiedMessages >= PROMOTE_L1_TO_L2_MIN_MSGS
                            && totalWordsObserved >= PROMOTE_L1_TO_L2_MIN_WORDS
                            && messagesSinceLastTransition >= PROMOTE_L1_TO_L2_COOLDOWN
                            && promoteStreak >= PROMOTE_L1_TO_L2_STREAK) {
                        return applyTransition(Level.PRACTICED, true, dateStr, timestampMs);
                    }
                } else {
                    promoteStreak = 0;
                    clearDemoteEvidence();
                }
            }
            case PRACTICED -> {
                if (ewmaBasicErrorRate <= PROMOTE_L2_TO_L3_RATE) {
                    promoteStreak++;
                    clearDemoteEvidence();
                    if (!sameDayDemotionLock
                            && qualifiedMessages >= PROMOTE_L2_TO_L3_MIN_MSGS
                            && totalWordsObserved >= PROMOTE_L2_TO_L3_MIN_WORDS
                            && messagesSinceLastTransition >= PROMOTE_L2_TO_L3_COOLDOWN
                            && promoteStreak >= PROMOTE_L2_TO_L3_STREAK) {
                        return applyTransition(Level.LANGUAGE_PRO, true, dateStr, timestampMs);
                    }
                } else if (ewmaBasicErrorRate >= DEMOTE_L2_TO_L1_RATE) {
                    promoteStreak = 0;
                    // Only count messages that actually contain basic errors as fresh demotion evidence;
                    // a clean recovery message after a tired evening must NEVER trigger a demotion!
                    if (msgRate >= DEMOTE_L2_TO_L1_RATE) {
                        demoteStreak++;
                        if (!dateStr.equals(lastDemoteEvidenceDate)) {
                            demoteEvidenceDays++;
                            lastDemoteEvidenceDate = dateStr;
                        }
                        if (demoteStreak >= DEMOTE_L2_TO_L1_STREAK
                                && messagesSinceLastTransition >= DEMOTE_L2_TO_L1_COOLDOWN
                                && demoteEvidenceDays >= DEMOTE_MIN_EVIDENCE_DAYS) {
                            return applyTransition(Level.DISCOVERER, false, dateStr, timestampMs);
                        }
                    }
                } else {
                    promoteStreak = 0;
                    clearDemoteEvidence();
                }
            }
            case LANGUAGE_PRO -> {
                if (ewmaBasicErrorRate >= DEMOTE_L3_TO_L2_RATE) {
                    promoteStreak = 0;
                    if (msgRate >= DEMOTE_L3_TO_L2_RATE) {
                        demoteStreak++;
                        if (!dateStr.equals(lastDemoteEvidenceDate)) {
                            demoteEvidenceDays++;
                            lastDemoteEvidenceDate = dateStr;
                        }
                        if (demoteStreak >= DEMOTE_L3_TO_L2_STREAK
                                && messagesSinceLastTransition >= DEMOTE_L3_TO_L2_COOLDOWN
                                && demoteEvidenceDays >= DEMOTE_MIN_EVIDENCE_DAYS) {
                            return applyTransition(Level.PRACTICED, false, dateStr, timestampMs);
                        }
                    }
                } else {
                    promoteStreak = 0;
                    clearDemoteEvidence();
                }
            }
        }
        return null;
    }

    private void clearDemoteEvidence() {
        demoteStreak = 0;
        demoteEvidenceDays = 0;
        lastDemoteEvidenceDate = "";
    }

    private TransitionEvent applyTransition(Level next, boolean promoted, String dateStr, long timestampMs) {
        Level previous = this.level;
        boolean firstTimeReached = promoted && next.level() > this.highestLevelReached;
        this.level = next;
        if (next.level() > this.highestLevelReached) {
            this.highestLevelReached = next.level();
        }
        this.promoteStreak = 0;
        this.demoteStreak = 0;
        this.messagesSinceLastTransition = 0;
        this.demoteEvidenceDays = 0;
        this.lastDemoteEvidenceDate = "";
        this.lastTransitionDate = dateStr;
        this.lastTransitionWasDemotion = !promoted;
        return new TransitionEvent(previous, next, promoted, firstTimeReached, timestampMs);
    }

    public synchronized Level level() {
        return level;
    }

    public synchronized int levelNumber() {
        return level.level();
    }

    public synchronized int highestLevelReached() {
        return highestLevelReached;
    }

    public synchronized double ewmaBasicErrorRate() {
        return ewmaBasicErrorRate;
    }

    public synchronized int qualifiedMessages() {
        return qualifiedMessages;
    }

    public synchronized int totalWordsObserved() {
        return totalWordsObserved;
    }

    public synchronized Map<ErrorCategory, Integer> categoryCountsSnapshot() {
        if (categoryCounts.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new EnumMap<>(categoryCounts));
    }

    /**
     * Initializes a fresh profile starting at {@code initialLevel} (used for new users or
     * migrating existing Bienen-Heft users without stale counters).
     */
    public synchronized void initializeLevel(Level initialLevel) {
        Level target = initialLevel != null ? initialLevel : Level.DISCOVERER;
        this.level = target;
        this.highestLevelReached = target.level();
        this.ewmaBasicErrorRate = switch (target) {
            case DISCOVERER -> DEFAULT_EWMA_RATE;
            case PRACTICED -> 0.05;
            case LANGUAGE_PRO -> 0.015;
        };
        this.ewmaRawSum = 0.0;
        this.ewmaWeightSum = 0.0;
        this.qualifiedMessages = 0;
        this.totalWordsObserved = 0;
        this.promoteStreak = 0;
        this.demoteStreak = 0;
        this.messagesSinceLastTransition = 0;
        this.lastTransitionDate = "";
        this.lastTransitionWasDemotion = false;
        this.lastDemoteEvidenceDate = "";
        this.demoteEvidenceDays = 0;
        this.categoryCounts.clear();
    }

    /** Resets the profile cleanly back to Level 1 ({@link Level#DISCOVERER}). */
    public synchronized void reset() {
        initializeLevel(Level.DISCOVERER);
    }

    /** Exports a defensive, privacy-safe {@link Snapshot} for JSON persistence. */
    public synchronized Snapshot exportSnapshot() {
        Snapshot snap = new Snapshot();
        snap.schemaVersion = 1;
        snap.level = this.level.level();
        snap.highestLevelReached = this.highestLevelReached;
        snap.ewmaBasicErrorRate = this.ewmaBasicErrorRate;
        snap.ewmaRawSum = this.ewmaRawSum;
        snap.ewmaWeightSum = this.ewmaWeightSum;
        snap.qualifiedMessages = this.qualifiedMessages;
        snap.totalWordsObserved = this.totalWordsObserved;
        snap.promoteStreak = this.promoteStreak;
        snap.demoteStreak = this.demoteStreak;
        snap.messagesSinceLastTransition = this.messagesSinceLastTransition;
        snap.lastTransitionDate = this.lastTransitionDate != null ? this.lastTransitionDate : "";
        snap.lastTransitionWasDemotion = this.lastTransitionWasDemotion;
        snap.lastDemoteEvidenceDate = this.lastDemoteEvidenceDate != null ? this.lastDemoteEvidenceDate : "";
        snap.demoteEvidenceDays = this.demoteEvidenceDays;
        snap.categoryCounts = new LinkedHashMap<>();
        for (ErrorCategory cat : ErrorCategory.values()) {
            Integer count = this.categoryCounts.get(cat);
            if (count != null && count > 0) {
                snap.categoryCounts.put(cat.name(), count);
            }
        }
        return snap;
    }

    /**
     * Imports a persisted {@link Snapshot} with full defensive clamping against corrupt,
     * NaN/Infinite, negative, out-of-bounds, or non-whitelisted values.
     */
    public synchronized void importSnapshot(Snapshot snap) {
        if (snap == null) {
            reset();
            return;
        }
        Level importedLevel = Level.fromInt(snap.level);
        int importedHighest = Math.max(importedLevel.level(), Math.max(1, Math.min(3, snap.highestLevelReached)));

        double importedWeight = (Double.isFinite(snap.ewmaWeightSum) && snap.ewmaWeightSum >= 0.0)
            ? Math.min(MAX_EWMA_WEIGHT, snap.ewmaWeightSum)
            : 0.0;
        double importedRaw = (Double.isFinite(snap.ewmaRawSum) && snap.ewmaRawSum >= 0.0)
            ? Math.min(importedWeight, snap.ewmaRawSum)
            : 0.0;
        double importedRate;
        if (importedWeight > 0.0) {
            importedRate = clampRate(importedRaw / importedWeight);
        } else if (Double.isFinite(snap.ewmaBasicErrorRate)) {
            importedRate = clampRate(snap.ewmaBasicErrorRate);
        } else {
            importedRate = DEFAULT_EWMA_RATE;
        }

        this.level = importedLevel;
        this.highestLevelReached = importedHighest;
        this.ewmaWeightSum = importedWeight;
        this.ewmaRawSum = importedRaw;
        this.ewmaBasicErrorRate = importedRate;
        this.qualifiedMessages = Math.max(0, snap.qualifiedMessages);
        this.totalWordsObserved = Math.max(0, snap.totalWordsObserved);
        this.promoteStreak = Math.max(0, snap.promoteStreak);
        this.demoteStreak = Math.max(0, snap.demoteStreak);
        this.messagesSinceLastTransition = Math.max(0, snap.messagesSinceLastTransition);
        this.lastTransitionDate = sanitizeIsoDate(snap.lastTransitionDate);
        this.lastTransitionWasDemotion = snap.lastTransitionWasDemotion && !this.lastTransitionDate.isEmpty();
        this.lastDemoteEvidenceDate = sanitizeIsoDate(snap.lastDemoteEvidenceDate);
        this.demoteEvidenceDays = Math.max(0, snap.demoteEvidenceDays);

        this.categoryCounts.clear();
        if (snap.categoryCounts != null) {
            for (Map.Entry<String, Integer> entry : snap.categoryCounts.entrySet()) {
                ErrorCategory cat = parseErrorCategory(entry.getKey());
                Integer count = entry.getValue();
                if (cat != null && count != null && count > 0) {
                    this.categoryCounts.put(cat, count);
                }
            }
        }
    }

    /** Returns the minimum effective scaffolding level (1..3) required for a contextual rule. */
    public static int requiredLevelForRule(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return 1;
        }
        String key = ruleId.trim().toLowerCase(Locale.ROOT);
        if (TIER_2_RULES.contains(key)) {
            return 2;
        }
        if (TIER_3_RULES.contains(key)) {
            return 3;
        }
        // Unknown non-empty ruleId safely defaults to Tier 3
        return 3;
    }

    /** Returns whether the given contextual rule is active at {@code effectiveLevel}. */
    public static boolean isRuleEnabled(String ruleId, int effectiveLevel) {
        return effectiveLevel >= requiredLevelForRule(ruleId);
    }

    /** Returns whether valid 2-word compound joining ("das nether portal" -> "Netherportal") is enabled. */
    public static boolean isValidCompoundJoinEnabled(int effectiveLevel) {
        return effectiveLevel >= 3;
    }

    /** Maps a {@link SpellEngine.Issue} to its privacy-safe {@link ErrorCategory}. */
    public static ErrorCategory classifyIssue(SpellEngine.Issue issue) {
        if (issue == null) {
            return ErrorCategory.BASIC_PHONETIC;
        }
        if (issue.joinedCompound()) {
            return ErrorCategory.COMPOUND_JOIN;
        }
        String ruleId = issue.ruleId();
        if (ruleId != null && !ruleId.isBlank()) {
            String key = ruleId.trim().toLowerCase(Locale.ROOT);
            if (VERB_CONJUGATION_RULES.contains(key)) {
                return ErrorCategory.VERB_CONJUGATION;
            }
            return ErrorCategory.CONFUSION_PAIR;
        }
        if (issue.suggestions() != null && !issue.suggestions().isEmpty()) {
            String firstSug = issue.suggestions().get(0).word();
            String typed = issue.typed();
            if (firstSug != null && firstSug.indexOf(' ') >= 0 && (typed == null || typed.indexOf(' ') < 0)) {
                return ErrorCategory.CASE_SPLIT;
            }
        }
        return ErrorCategory.BASIC_PHONETIC;
    }

    /**
     * Combines the learner's profile level, parent strictness setting, and adaptive scaffolding toggle
     * into the effective scaffolding level (1..3) applied by {@link SpellEngine}.
     */
    public static int effectiveLevel(int profileLevel, SpellEngine.Strictness strictness, boolean adaptiveEnabled) {
        SpellEngine.Strictness safeStrictness = strictness != null ? strictness : SpellEngine.Strictness.NORMAL;
        if (safeStrictness == SpellEngine.Strictness.STRICT) {
            return 3;
        }
        if (!adaptiveEnabled) {
            return safeStrictness == SpellEngine.Strictness.RELAXED ? 2 : 3;
        }
        int clamped = Math.max(1, Math.min(3, profileLevel));
        return safeStrictness == SpellEngine.Strictness.RELAXED ? Math.min(2, clamped) : clamped;
    }

    private static double clampRate(double v) {
        if (!Double.isFinite(v)) return DEFAULT_EWMA_RATE;
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static String sanitizeIsoDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        try {
            return LocalDate.parse(trimmed).toString();
        } catch (DateTimeParseException ignored) {
            return "";
        }
    }

    private static ErrorCategory parseErrorCategory(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ErrorCategory.valueOf(raw.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
