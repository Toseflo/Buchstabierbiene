package de.tose.buchstabierbiene.core;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Per-server vocabulary memory that learns server-specific terms (e.g. custom world names,
 * currencies, events) through two strictly guarded tiers:
 * - Tier 1: Trusted server UI sources (scoreboard sidebar, dimensions, warp/server commands, system broadcasts)
 * - Tier 2: Trusted-player chat consensus (>= 15 words, >= 92% accuracy, >= 2 distinct trusted senders,
 *           >= 1 capitalized occurrence, plus phonetic/2-word-split/blocklist guards).
 *
 * Terms decay strictly based on actual play activity (min of active play days and observed chat messages),
 * so vacation breaks or busy single afternoons cause zero false forgetting, while old seasonal events
 * fade gently through a soft-guard band before being pruned.
 *
 * Privacy guarantee: Per-sender accuracy counters, chat votes, and session blocklists exist strictly
 * in RAM, are NEVER exported or persisted to disk, NEVER displayed in any UI, and are wiped
 * immediately on {@link #clear()} (disconnect / server change).
 */
public final class ServerVocabMemory {
    public static final double INITIAL_SERVER_UI_WEIGHT = 1.5;
    public static final double INITIAL_CHAT_CONSENSUS_WEIGHT = 1.0;
    public static final double MAX_WEIGHT = 3.0;
    public static final double REFRESH_BONUS = 0.5;
    public static final double ACCEPT_THRESHOLD = 0.50;
    public static final double SOFT_GUARD_THRESHOLD = 0.25;
    public static final double DAYS_HALF_LIFE = 20.0;
    public static final double MESSAGES_HALF_LIFE = 1200.0;
    public static final long ABANDONED_SERVER_DAYS = 180L;
    public static final int MAX_TERMS = 128;

    public enum Source {
        SERVER_UI,
        CHAT_CONSENSUS
    }

    /**
     * Anonymous persisted representation of a learned server term (contains no player data).
     */
    public static final class LearnedTerm {
        public String displayWord;
        public String lower;
        public Source source;
        public double weight;
        public int lastSeenActiveDay;
        public long lastSeenMessageCount;
        public long lastSeenEpochDay;

        /** No-arg constructor for Gson deserialization. */
        public LearnedTerm() {}

        public LearnedTerm(
            String displayWord,
            String lower,
            Source source,
            double weight,
            int lastSeenActiveDay,
            long lastSeenMessageCount,
            long lastSeenEpochDay
        ) {
            this.displayWord = displayWord;
            this.lower = lower;
            this.source = source;
            this.weight = weight;
            this.lastSeenActiveDay = lastSeenActiveDay;
            this.lastSeenMessageCount = lastSeenMessageCount;
            this.lastSeenEpochDay = lastSeenEpochDay;
        }

        public String displayWord() { return displayWord; }
        public String lower() { return lower; }
        public Source source() { return source; }
        public double weight() { return weight; }
        public int lastSeenActiveDay() { return lastSeenActiveDay; }
        public long lastSeenMessageCount() { return lastSeenMessageCount; }
        public long lastSeenEpochDay() { return lastSeenEpochDay; }

        public LearnedTerm copy() {
            return new LearnedTerm(
                displayWord,
                lower,
                source,
                weight,
                lastSeenActiveDay,
                lastSeenMessageCount,
                lastSeenEpochDay
            );
        }
    }

    /** Read-only UI snapshot entry for the "Wörter & Namen" management screen. */
    public record TermView(
        String displayWord,
        String lower,
        Source source,
        double effectiveWeight,
        boolean accepted
    ) {}

    /**
     * Anonymous persisted server vocabulary state (strictly free of player names, votes, or accuracy stats).
     */
    public static final class PersistedServerState {
        public int activeDays;
        public long observedMessages;
        public long lastActiveEpochDay = -1L;
        public List<LearnedTerm> terms = new ArrayList<>();

        /** No-arg constructor for Gson deserialization. */
        public PersistedServerState() {}

        public PersistedServerState(
            int activeDays,
            long observedMessages,
            long lastActiveEpochDay,
            List<LearnedTerm> terms
        ) {
            this.activeDays = activeDays;
            this.observedMessages = observedMessages;
            this.lastActiveEpochDay = lastActiveEpochDay;
            this.terms = terms != null ? new ArrayList<>(terms) : new ArrayList<>();
        }

        public int activeDays() { return activeDays; }
        public long observedMessages() { return observedMessages; }
        public long lastActiveEpochDay() { return lastActiveEpochDay; }
        public List<LearnedTerm> terms() { return terms; }

        public PersistedServerState copy() {
            List<LearnedTerm> copiedTerms = new ArrayList<>(terms != null ? terms.size() : 0);
            if (terms != null) {
                for (LearnedTerm t : terms) {
                    if (t != null) copiedTerms.add(t.copy());
                }
            }
            return new PersistedServerState(activeDays, observedMessages, lastActiveEpochDay, copiedTerms);
        }
    }

    private final Object lock = new Object();

    // Anonymous server-vocab state (eligible for persistence)
    private final Map<String, LearnedTerm> terms = new LinkedHashMap<>();
    private int activeDays = 0;
    private long observedMessages = 0L;
    private long lastActiveEpochDay = -1L;
    private long currentEpochDay = -1L;
    private boolean dirty = false;

    // Strictly RAM-only session state — NEVER persisted, NEVER exported, wiped on clear()
    private final Map<String, int[]> sessionSenderAccuracy = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> sessionServerWordVotes = new ConcurrentHashMap<>();
    private final Map<String, String> sessionServerWordCapitalized = new ConcurrentHashMap<>();
    private final Set<String> sessionBlockedTerms = new HashSet<>();

    /**
     * Computes activity-based effective weight for a learned term.
     * Uses min(deltaDays / 20.0, deltaMsgs / 1200.0) so breaks and busy single afternoons do not decay terms,
     * plus a gentle >180 calendar-day abandoned-server cleanup halving.
     */
    public static double effectiveWeight(LearnedTerm t, int curActiveDays, long curMessages, long curEpochDay) {
        if (t == null || t.weight <= 0.0) return 0.0;
        int deltaDays = Math.max(0, curActiveDays - t.lastSeenActiveDay);
        long deltaMsgs = Math.max(0L, curMessages - t.lastSeenMessageCount);
        double effectiveSteps = Math.min(deltaDays / DAYS_HALF_LIFE, deltaMsgs / MESSAGES_HALF_LIFE);
        double w = t.weight * Math.pow(0.5, effectiveSteps);
        if (curEpochDay >= 0L && t.lastSeenEpochDay >= 0L) {
            long calendarAge = curEpochDay - t.lastSeenEpochDay;
            if (calendarAge > ABANDONED_SERVER_DAYS) {
                double extraHalvings = Math.ceil((calendarAge - ABANDONED_SERVER_DAYS) / (double) ABANDONED_SERVER_DAYS);
                w *= Math.pow(0.5, Math.max(1.0, extraHalvings));
            }
        }
        return w;
    }

    public void recordActivityOnEpochDay(long epochDay) {
        synchronized (lock) {
            recordActivityLocked(epochDay);
        }
    }

    public int activeDays() {
        synchronized (lock) {
            return activeDays;
        }
    }

    public long observedMessages() {
        synchronized (lock) {
            return observedMessages;
        }
    }

    public long lastActiveEpochDay() {
        synchronized (lock) {
            return lastActiveEpochDay;
        }
    }

    public boolean hasDirtyState() {
        synchronized (lock) {
            return dirty;
        }
    }

    public void markClean() {
        synchronized (lock) {
            dirty = false;
        }
    }

    public boolean contains(String lower) {
        synchronized (lock) {
            return containsLocked(lower, resolveCurrentEpochDayLocked());
        }
    }

    public boolean contains(String lower, long epochDay) {
        synchronized (lock) {
            return containsLocked(lower, epochDay);
        }
    }

    public boolean isSoftProtected(String lower) {
        synchronized (lock) {
            return isSoftProtectedLocked(lower, resolveCurrentEpochDayLocked());
        }
    }

    public boolean isSoftProtected(String lower, long epochDay) {
        synchronized (lock) {
            return isSoftProtectedLocked(lower, epochDay);
        }
    }

    public double effectiveWeightOf(String lower) {
        synchronized (lock) {
            return effectiveWeightOfLocked(lower, resolveCurrentEpochDayLocked());
        }
    }

    public double effectiveWeightOf(String lower, long epochDay) {
        synchronized (lock) {
            return effectiveWeightOfLocked(lower, epochDay);
        }
    }

    /**
     * Removes a learned term immediately and blocks it for the remainder of this session (RAM-only)
     * so periodic scoreboard/tablist scanners cannot immediately re-add it.
     */
    public boolean removeAndBlockForSession(String lower) {
        if (lower == null || lower.isBlank()) return false;
        String key = lower.trim().toLowerCase(Locale.GERMAN);
        sessionServerWordVotes.remove(key);
        sessionServerWordCapitalized.remove(key);
        synchronized (lock) {
            sessionBlockedTerms.add(key);
            LearnedTerm removed = terms.remove(key);
            if (removed != null) {
                dirty = true;
                return true;
            }
            return false;
        }
    }

    /** Returns all active and soft-protected terms sorted by descending effective weight. */
    public List<TermView> listTermsSnapshot() {
        synchronized (lock) {
            return listTermsSnapshotLocked(resolveCurrentEpochDayLocked());
        }
    }

    public List<TermView> listTermsSnapshot(long epochDay) {
        synchronized (lock) {
            return listTermsSnapshotLocked(epochDay);
        }
    }

    public int pruneExpired() {
        synchronized (lock) {
            return pruneExpiredLocked(resolveCurrentEpochDayLocked());
        }
    }

    public int pruneExpired(long curEpochDay) {
        synchronized (lock) {
            if (curEpochDay > currentEpochDay) {
                currentEpochDay = curEpochDay;
            }
            return pruneExpiredLocked(curEpochDay);
        }
    }

    /**
     * Exports ONLY anonymous learned terms and server-level activity counters.
     * Player accuracy counters, chat votes, and session blocklists are never included.
     */
    public PersistedServerState exportPersistedState() {
        synchronized (lock) {
            return exportPersistedStateLocked(resolveCurrentEpochDayLocked());
        }
    }

    public PersistedServerState exportPersistedState(long epochDay) {
        synchronized (lock) {
            return exportPersistedStateLocked(epochDay);
        }
    }

    /**
     * Imports persisted anonymous server vocabulary, re-validating every word through {@code safetyValidator}
     * and pruning expired or excess terms immediately.
     */
    public void importPersistedState(PersistedServerState state, Predicate<String> safetyValidator) {
        importPersistedState(state, safetyValidator, LocalDate.now().toEpochDay());
    }

    public void importPersistedState(PersistedServerState state, Predicate<String> safetyValidator, long curEpochDay) {
        synchronized (lock) {
            clearLocked();
            this.currentEpochDay = curEpochDay;
            if (state == null) return;

            this.activeDays = Math.max(0, state.activeDays);
            this.observedMessages = Math.max(0L, state.observedMessages);
            this.lastActiveEpochDay = state.lastActiveEpochDay;

            boolean modified = false;
            if (state.terms != null) {
                for (LearnedTerm raw : state.terms) {
                    if (raw == null) {
                        modified = true;
                        continue;
                    }
                    String display = raw.displayWord != null ? raw.displayWord.trim() : "";
                    String low = (raw.lower != null && !raw.lower.isBlank())
                        ? raw.lower.trim().toLowerCase(Locale.GERMAN)
                        : display.toLowerCase(Locale.GERMAN);
                    if (low.length() < 4 || low.length() > 22) {
                        modified = true;
                        continue;
                    }
                    if (display.isEmpty()) {
                        display = low;
                    }
                    if (FamilyFriendlyFilter.check(display).isPresent() || FamilyFriendlyFilter.check(low).isPresent()) {
                        modified = true;
                        continue;
                    }
                    if (safetyValidator != null && !safetyValidator.test(low)) {
                        modified = true;
                        continue;
                    }
                    Source src = raw.source != null ? raw.source : Source.CHAT_CONSENSUS;
                    double clampedWeight = Math.min(MAX_WEIGHT, Math.max(0.0, raw.weight));
                    int lastDay = Math.min(this.activeDays, Math.max(0, raw.lastSeenActiveDay));
                    long lastMsgs = Math.min(this.observedMessages, Math.max(0L, raw.lastSeenMessageCount));
                    long lastEpoch = raw.lastSeenEpochDay;
                    LearnedTerm clean = new LearnedTerm(display, low, src, clampedWeight, lastDay, lastMsgs, lastEpoch);
                    double eff = effectiveWeight(clean, this.activeDays, this.observedMessages, curEpochDay);
                    if (eff < SOFT_GUARD_THRESHOLD) {
                        modified = true;
                        continue;
                    }
                    LearnedTerm existing = terms.get(low);
                    if (existing == null || eff > effectiveWeight(existing, this.activeDays, this.observedMessages, curEpochDay)) {
                        terms.put(low, clean);
                    }
                }
            }
            if (pruneExpiredLocked(curEpochDay) > 0) {
                modified = true;
            }
            this.dirty = modified;
        }
    }

    public void clear() {
        synchronized (lock) {
            clearLocked();
        }
    }

    public void observeServerUiText(
        String text,
        GermanPhonetics phonetics,
        Predicate<String> isKnownStatic,
        Predicate<String> isForceFlagged,
        BiPredicate<String, String> isCorrectInDictionaries,
        Function<String, List<SpellEngine.Suggestion>> suggester
    ) {
        observeServerUiText(
            text, phonetics, isKnownStatic, isForceFlagged, isCorrectInDictionaries, suggester,
            LocalDate.now().toEpochDay()
        );
    }

    public void observeServerUiText(
        String text,
        GermanPhonetics phonetics,
        Predicate<String> isKnownStatic,
        Predicate<String> isForceFlagged,
        BiPredicate<String, String> isCorrectInDictionaries,
        Function<String, List<SpellEngine.Suggestion>> suggester,
        long epochDay
    ) {
        if (text == null || text.isBlank()) return;
        List<TextTokenizer.Token> tokens = TextTokenizer.tokenize(text);
        if (tokens.isEmpty()) return;

        synchronized (lock) {
            recordActivityLocked(epochDay);
        }

        Set<String> seenInCall = new HashSet<>();
        for (TextTokenizer.Token tok : tokens) {
            String w = tok.text();
            String lower = w.toLowerCase(Locale.GERMAN);
            if (lower.length() < 4 || lower.length() > 22) continue;
            if (!seenInCall.add(lower)) continue;

            // Fast path under lock: skip session-blocked terms or refresh active/soft-protected terms immediately
            boolean handled = false;
            synchronized (lock) {
                if (sessionBlockedTerms.contains(lower)) {
                    handled = true;
                } else {
                    LearnedTerm existing = terms.get(lower);
                    if (existing != null
                            && effectiveWeight(existing, activeDays, observedMessages, epochDay) >= SOFT_GUARD_THRESHOLD) {
                        refreshExistingTermLocked(existing, w, Source.SERVER_UI, epochDay);
                        handled = true;
                    }
                }
            }
            if (handled) continue;

            if (isKnownStatic.test(lower)) continue;
            if (isForceFlagged.test(lower) || !phonetics.overrideSuggestions(lower).isEmpty()) continue;
            if (FamilyFriendlyFilter.check(w).isPresent()) continue;
            if (isCorrectInDictionaries.test(w, lower)) continue;

            // Guard even Tier-1 against obvious 1-char typos of very common everyday German words
            List<SpellEngine.Suggestion> sugs = suggester.apply(w);
            if (!sugs.isEmpty()) {
                String bestLow = sugs.get(0).word().toLowerCase(Locale.GERMAN);
                int rank = phonetics.frequencyRank(bestLow);
                double dist = GermanPhonetics.weightedDistance(lower, bestLow);
                if (rank < 5_000 && dist <= 0.90) continue;
            }
            addOrRefreshTerm(lower, w, Source.SERVER_UI, epochDay);
        }
    }

    public void observePlayerChat(
        String senderKey,
        String body,
        Set<String> playerNames,
        GermanPhonetics phonetics,
        Predicate<String> isForceFlagged,
        BiPredicate<String, Set<String>> isAccepted,
        Function<String, List<SpellEngine.Suggestion>> suggester
    ) {
        observePlayerChat(
            senderKey, body, playerNames, phonetics, isForceFlagged, isAccepted, suggester,
            LocalDate.now().toEpochDay()
        );
    }

    public void observePlayerChat(
        String senderKey,
        String body,
        Set<String> playerNames,
        GermanPhonetics phonetics,
        Predicate<String> isForceFlagged,
        BiPredicate<String, Set<String>> isAccepted,
        Function<String, List<SpellEngine.Suggestion>> suggester,
        long epochDay
    ) {
        List<TextTokenizer.Token> tokens = TextTokenizer.tokenize(body);
        if (tokens.isEmpty()) return;

        synchronized (lock) {
            recordActivityLocked(epochDay);
            observedMessages++;
            if (!terms.isEmpty()) {
                dirty = true;
            }
        }

        if (senderKey == null || senderKey.isBlank()) return;
        if (sessionSenderAccuracy.size() > 250 && !sessionSenderAccuracy.containsKey(senderKey)) {
            return;
        }
        int[] stats = sessionSenderAccuracy.computeIfAbsent(senderKey, k -> new int[2]);
        boolean trustedBefore = isTrustedSender(stats);

        Map<String, String> refreshCandidates = null;
        List<String> unknownCandidates = null;

        for (TextTokenizer.Token tok : tokens) {
            String w = tok.text();
            if (w.length() < 3) continue;
            String low = w.toLowerCase(Locale.GERMAN);
            boolean ok = isAccepted.test(w, playerNames);
            synchronized (stats) {
                stats[1]++;
                if (ok) stats[0]++;
            }

            if (w.length() >= 4 && w.length() <= 22) {
                boolean canRefresh;
                synchronized (lock) {
                    LearnedTerm existing = terms.get(low);
                    canRefresh = !sessionBlockedTerms.contains(low)
                        && existing != null
                        && effectiveWeight(existing, activeDays, observedMessages, epochDay) >= SOFT_GUARD_THRESHOLD;
                }
                if (canRefresh) {
                    if (refreshCandidates == null) refreshCandidates = new LinkedHashMap<>();
                    refreshCandidates.putIfAbsent(low, w);
                }
            }

            if (!ok && w.length() >= 4 && w.length() <= 20) {
                boolean blocked;
                synchronized (lock) {
                    blocked = sessionBlockedTerms.contains(low);
                }
                if (!blocked && (sessionServerWordVotes.size() < 512 || sessionServerWordVotes.containsKey(low))) {
                    sessionServerWordVotes.computeIfAbsent(low, k -> ConcurrentHashMap.newKeySet()).add(senderKey);
                    if (Character.isUpperCase(w.charAt(0))) {
                        sessionServerWordCapitalized.putIfAbsent(low, w);
                    }
                    if (unknownCandidates == null) unknownCandidates = new ArrayList<>();
                    unknownCandidates.add(low);
                }
            }
        }

        boolean trustedNow = isTrustedSender(stats);
        if (refreshCandidates != null && (trustedNow || trustedBefore)) {
            synchronized (lock) {
                for (Map.Entry<String, String> entry : refreshCandidates.entrySet()) {
                    if (sessionBlockedTerms.contains(entry.getKey())) continue;
                    LearnedTerm existing = terms.get(entry.getKey());
                    if (existing != null
                            && effectiveWeight(existing, activeDays, observedMessages, epochDay) >= SOFT_GUARD_THRESHOLD) {
                        refreshExistingTermLocked(existing, entry.getValue(), Source.CHAT_CONSENSUS, epochDay);
                    }
                }
            }
        }

        if (unknownCandidates == null) return;
        Set<String> checkedInCall = new HashSet<>();
        for (String low : unknownCandidates) {
            if (!checkedInCall.add(low)) continue;
            synchronized (lock) {
                if (sessionBlockedTerms.contains(low) || containsLocked(low, epochDay)) continue;
            }
            String displayWord = sessionServerWordCapitalized.get(low);
            if (displayWord == null) continue;
            Set<String> voters = sessionServerWordVotes.get(low);
            if (voters == null || voters.size() < 2) continue;

            int trustedVotes = 0;
            for (String v : voters) {
                int[] st = sessionSenderAccuracy.get(v);
                if (st != null && isTrustedSender(st)) {
                    trustedVotes++;
                }
            }
            if (trustedVotes < 2) continue;
            if (isSafeCandidate(low, phonetics, isForceFlagged, suggester)) {
                addOrRefreshTerm(low, displayWord, Source.CHAT_CONSENSUS, epochDay);
            }
        }
    }

    private static boolean isTrustedSender(int[] stats) {
        int ok, tot;
        synchronized (stats) {
            ok = stats[0];
            tot = stats[1];
        }
        return tot >= 15 && ok * 100 >= tot * 92;
    }

    private boolean isSafeCandidate(
        String low,
        GermanPhonetics phonetics,
        Predicate<String> isForceFlagged,
        Function<String, List<SpellEngine.Suggestion>> suggester
    ) {
        if (isForceFlagged.test(low) || !phonetics.overrideSuggestions(low).isEmpty()) return false;
        if (FamilyFriendlyFilter.check(low).isPresent()) return false;

        // 2-word split guard: never learn accidental merged common words like "garnicht" or "nichtmehr"
        for (int i = 2; i <= low.length() - 2; i++) {
            String a = low.substring(0, i);
            String b = low.substring(i);
            if (phonetics.frequencyRank(a) < 3_000 && phonetics.frequencyRank(b) < 3_000) {
                return false;
            }
        }

        // Phonetic & frequency-coupled distance guard against common kid & Minecraft/allowlist typos
        // ("vileicht", "heuser", "fergessen", "reperatur", "creativ", "villiger", "ambos")
        String cap = Character.toUpperCase(low.charAt(0)) + low.substring(1);
        List<SpellEngine.Suggestion> sugs = suggester.apply(cap);
        if (matchesKnownTypoTarget(low, sugs, phonetics, false)) {
            return false;
        }
        // Fallback O(1) phonetic/Cologne bucket check for non-fantasy words when SpellEngine.suggest abstained
        // (e.g. "Villiger" where obscure "williger" outscored allowlist-boosted "Villager" in TitleCase).
        // Leaves fantasy/server world names like "Phantasia" completely untouched.
        if (!hasFantasyNameEnding(low)) {
            String lowKey = GermanPhonetics.grundschulKey(low);
            String lowCologne = GermanPhonetics.cologneCode(low);
            char first = low.charAt(0);
            for (String cand : phonetics.suggestPhonetic(low, 6, false)) {
                String cLow = cand.toLowerCase(Locale.GERMAN);
                if (cLow.isEmpty() || cLow.equals(low)) continue;
                int rank = phonetics.frequencyRank(cLow);
                double dist = GermanPhonetics.weightedDistance(low, cLow);
                boolean sameKey = lowKey.equals(GermanPhonetics.grundschulKey(cLow));
                boolean sameFirst = cLow.charAt(0) == first;
                boolean sameFirstAndCologne = sameFirst
                    && !lowCologne.isEmpty()
                    && lowCologne.equals(GermanPhonetics.cologneCode(cLow));
                if (rank < 50_000 && ((sameKey && dist <= 1.05) || (sameFirstAndCologne && dist <= 1.05))) {
                    return false;
                }
                if (rank < 80_000 && sameKey && sameFirst && dist <= 0.45) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean matchesKnownTypoTarget(
        String low,
        List<SpellEngine.Suggestion> sugs,
        GermanPhonetics phonetics,
        boolean requireSameFirst
    ) {
        if (sugs == null || sugs.isEmpty()) return false;
        char first = low.charAt(0);
        for (SpellEngine.Suggestion sug : sugs) {
            String topLow = sug.word().toLowerCase(Locale.GERMAN);
            if (topLow.isEmpty()) continue;
            if (requireSameFirst && topLow.charAt(0) != first) continue;
            int rank = phonetics.frequencyRank(topLow);
            double dist = GermanPhonetics.weightedDistance(low, topLow);
            boolean sameKey = GermanPhonetics.grundschulKey(low).equals(GermanPhonetics.grundschulKey(topLow));
            if (rank < 50_000 && (dist <= 1.05 || sameKey)) {
                return true;
            }
            // Also reject ultra-close Hunspell dictionary typos (e.g. "Ambos" -> "Amboss", dist 0.20)
            // even when the valid German target word is rare in corpus frequency tables (rank >= 50_000).
            if (dist <= 0.65 || (sameKey && dist <= 0.85)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasFantasyNameEnding(String lower) {
        if (lower.length() < 5) return false;
        return lower.endsWith("ia") || lower.endsWith("ir")
            || lower.endsWith("ax") || lower.endsWith("ix")
            || lower.endsWith("ox") || lower.endsWith("ex");
    }

    private void addOrRefreshTerm(String lower, String displayWord, Source source, long epochDay) {
        synchronized (lock) {
            if (sessionBlockedTerms.contains(lower)) return;
            recordActivityLocked(epochDay);
            LearnedTerm existing = terms.get(lower);
            if (existing != null) {
                double eff = effectiveWeight(existing, activeDays, observedMessages, epochDay);
                if (eff >= SOFT_GUARD_THRESHOLD) {
                    refreshExistingTermLocked(existing, displayWord, source, epochDay);
                    return;
                }
                // Expired term is replaced fresh
                terms.remove(lower);
            }
            if (terms.size() >= MAX_TERMS) {
                pruneExpiredLocked(epochDay);
                while (terms.size() >= MAX_TERMS) {
                    evictWeakestLocked(epochDay);
                }
            }
            double startWeight = initialWeight(source);
            String chosenDisplay = chooseDisplayWord(null, displayWord, lower);
            terms.put(lower, new LearnedTerm(
                chosenDisplay,
                lower,
                source,
                startWeight,
                activeDays,
                observedMessages,
                epochDay
            ));
            dirty = true;
        }
    }

    private void refreshExistingTermLocked(LearnedTerm term, String seenDisplay, Source seenSource, long epochDay) {
        double eff = effectiveWeight(term, activeDays, observedMessages, epochDay);
        // Any re-sighting refreshes by +0.5 and immediately lifts soft-protected terms back to >= 1.0 (or source baseline)
        double baseFloor = Math.max(INITIAL_CHAT_CONSENSUS_WEIGHT, initialWeight(seenSource));
        double nextWeight = Math.min(MAX_WEIGHT, Math.max(baseFloor, eff + REFRESH_BONUS));
        Source nextSource = (term.source == Source.SERVER_UI || seenSource == Source.SERVER_UI)
            ? Source.SERVER_UI
            : Source.CHAT_CONSENSUS;
        String nextDisplay = chooseDisplayWord(term.displayWord, seenDisplay, term.lower);

        boolean changed = Math.abs(nextWeight - term.weight) > 1e-6
            || term.source != nextSource
            || !Objects.equals(term.displayWord, nextDisplay)
            || term.lastSeenActiveDay != activeDays
            || term.lastSeenMessageCount != observedMessages
            || term.lastSeenEpochDay != epochDay;

        term.weight = nextWeight;
        term.source = nextSource;
        term.displayWord = nextDisplay;
        term.lastSeenActiveDay = activeDays;
        term.lastSeenMessageCount = observedMessages;
        term.lastSeenEpochDay = epochDay;
        if (changed) {
            dirty = true;
        }
    }

    private static double initialWeight(Source source) {
        return source == Source.SERVER_UI ? INITIAL_SERVER_UI_WEIGHT : INITIAL_CHAT_CONSENSUS_WEIGHT;
    }

    private static String chooseDisplayWord(String existing, String candidate, String lower) {
        String cand = (candidate != null && !candidate.isBlank()) ? candidate.trim() : lower;
        if (existing == null || existing.isBlank()) {
            return cand;
        }
        boolean existingTitle = isTitleCase(existing);
        boolean candTitle = isTitleCase(cand);
        if (!existingTitle && candTitle) {
            return cand;
        }
        return existing;
    }

    private static boolean isTitleCase(String w) {
        if (w == null || w.isEmpty()) return false;
        if (!Character.isUpperCase(w.charAt(0))) return false;
        return w.length() <= 3 || !w.equals(w.toUpperCase(Locale.GERMAN));
    }

    private void recordActivityLocked(long epochDay) {
        if (epochDay > currentEpochDay) {
            currentEpochDay = epochDay;
        }
        if (epochDay > lastActiveEpochDay) {
            lastActiveEpochDay = epochDay;
            activeDays++;
            if (!terms.isEmpty()) {
                dirty = true;
            }
        }
    }

    private long resolveCurrentEpochDayLocked() {
        if (currentEpochDay >= 0L) return currentEpochDay;
        if (lastActiveEpochDay >= 0L) return lastActiveEpochDay;
        return LocalDate.now().toEpochDay();
    }

    private boolean containsLocked(String lower, long epochDay) {
        if (lower == null || lower.isEmpty()) return false;
        LearnedTerm t = terms.get(lower.toLowerCase(Locale.GERMAN));
        if (t == null) return false;
        return effectiveWeight(t, activeDays, observedMessages, epochDay) >= ACCEPT_THRESHOLD;
    }

    private boolean isSoftProtectedLocked(String lower, long epochDay) {
        if (lower == null || lower.isEmpty()) return false;
        LearnedTerm t = terms.get(lower.toLowerCase(Locale.GERMAN));
        if (t == null) return false;
        double w = effectiveWeight(t, activeDays, observedMessages, epochDay);
        return w >= SOFT_GUARD_THRESHOLD && w < ACCEPT_THRESHOLD;
    }

    private double effectiveWeightOfLocked(String lower, long epochDay) {
        if (lower == null || lower.isEmpty()) return 0.0;
        LearnedTerm t = terms.get(lower.toLowerCase(Locale.GERMAN));
        if (t == null) return 0.0;
        return effectiveWeight(t, activeDays, observedMessages, epochDay);
    }

    private List<TermView> listTermsSnapshotLocked(long epochDay) {
        List<TermView> out = new ArrayList<>(terms.size());
        for (LearnedTerm t : terms.values()) {
            double w = effectiveWeight(t, activeDays, observedMessages, epochDay);
            if (w < SOFT_GUARD_THRESHOLD) continue;
            out.add(new TermView(t.displayWord, t.lower, t.source, w, w >= ACCEPT_THRESHOLD));
        }
        out.sort(Comparator.comparingDouble(TermView::effectiveWeight).reversed()
            .thenComparing(TermView::displayWord, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(out);
    }

    private int pruneExpiredLocked(long curEpochDay) {
        int removed = 0;
        Iterator<Map.Entry<String, LearnedTerm>> it = terms.entrySet().iterator();
        while (it.hasNext()) {
            LearnedTerm t = it.next().getValue();
            if (effectiveWeight(t, activeDays, observedMessages, curEpochDay) < SOFT_GUARD_THRESHOLD) {
                it.remove();
                removed++;
            }
        }
        while (terms.size() > MAX_TERMS) {
            evictWeakestLocked(curEpochDay);
            removed++;
        }
        if (removed > 0) {
            dirty = true;
        }
        return removed;
    }

    private void evictWeakestLocked(long curEpochDay) {
        String worstKey = null;
        double worstWeight = Double.POSITIVE_INFINITY;
        LearnedTerm worstTerm = null;
        for (Map.Entry<String, LearnedTerm> entry : terms.entrySet()) {
            LearnedTerm t = entry.getValue();
            double w = effectiveWeight(t, activeDays, observedMessages, curEpochDay);
            if (worstTerm == null
                    || w < worstWeight - 1e-9
                    || (Math.abs(w - worstWeight) <= 1e-9 && isOlderThan(t, worstTerm))) {
                worstWeight = w;
                worstTerm = t;
                worstKey = entry.getKey();
            }
        }
        if (worstKey != null) {
            terms.remove(worstKey);
        }
    }

    private static boolean isOlderThan(LearnedTerm a, LearnedTerm b) {
        if (a.lastSeenActiveDay != b.lastSeenActiveDay) {
            return a.lastSeenActiveDay < b.lastSeenActiveDay;
        }
        if (a.lastSeenMessageCount != b.lastSeenMessageCount) {
            return a.lastSeenMessageCount < b.lastSeenMessageCount;
        }
        if (a.lastSeenEpochDay != b.lastSeenEpochDay) {
            return a.lastSeenEpochDay < b.lastSeenEpochDay;
        }
        return a.lower.compareTo(b.lower) < 0;
    }

    private PersistedServerState exportPersistedStateLocked(long epochDay) {
        pruneExpiredLocked(epochDay);
        List<LearnedTerm> copy = new ArrayList<>(terms.size());
        for (LearnedTerm t : terms.values()) {
            copy.add(t.copy());
        }
        copy.sort(Comparator.comparingDouble((LearnedTerm t) ->
            effectiveWeight(t, activeDays, observedMessages, epochDay)).reversed());
        return new PersistedServerState(activeDays, observedMessages, lastActiveEpochDay, copy);
    }

    private void clearLocked() {
        terms.clear();
        activeDays = 0;
        observedMessages = 0L;
        lastActiveEpochDay = -1L;
        currentEpochDay = -1L;
        dirty = false;
        sessionSenderAccuracy.clear();
        sessionServerWordVotes.clear();
        sessionServerWordCapitalized.clear();
        sessionBlockedTerms.clear();
    }
}
