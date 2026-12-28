package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * RAM-only server vocabulary memory that learns server-specific terms (e.g. world names like "Phantasia",
 * currencies, events) through two strictly guarded tiers:
 * - Tier 1: Trusted server UI sources (scoreboard sidebar, dimensions, warp/server commands, system broadcasts)
 * - Tier 2: Trusted-player chat consensus (>= 15 words, >= 92% accuracy, >= 2 distinct trusted senders,
 *           >= 1 capitalized occurrence, plus phonetic/2-word-split/blocklist guards).
 *
 * Privacy guarantee: Per-sender accuracy counters exist strictly in RAM, are NEVER persisted to disk,
 * NEVER displayed in any UI, and are wiped immediately on disconnect / server change.
 */
public final class ServerVocabMemory {
    private final Set<String> sessionServerTerms = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Map<String, int[]> sessionSenderAccuracy = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> sessionServerWordVotes = new ConcurrentHashMap<>();
    private final Set<String> sessionServerWordCapitalized = ConcurrentHashMap.newKeySet();

    public boolean contains(String lower) {
        return sessionServerTerms.contains(lower);
    }

    public void clear() {
        sessionServerTerms.clear();
        sessionSenderAccuracy.clear();
        sessionServerWordVotes.clear();
        sessionServerWordCapitalized.clear();
    }

    public void observeServerUiText(
        String text,
        GermanPhonetics phonetics,
        Predicate<String> isKnownStatic,
        Predicate<String> isForceFlagged,
        BiPredicate<String, String> isCorrectInDictionaries,
        Function<String, List<SpellEngine.Suggestion>> suggester
    ) {
        if (text == null || text.isBlank()) return;
        for (TextTokenizer.Token tok : TextTokenizer.tokenize(text)) {
            String w = tok.text();
            String lower = w.toLowerCase(Locale.GERMAN);
            if (lower.length() < 4 || lower.length() > 22) continue;
            if (sessionServerTerms.contains(lower) || isKnownStatic.test(lower)) continue;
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
            addTerm(lower);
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
        List<TextTokenizer.Token> tokens = TextTokenizer.tokenize(body);
        if (tokens.isEmpty()) return;

        if (sessionSenderAccuracy.size() > 250 && !sessionSenderAccuracy.containsKey(senderKey)) {
            return;
        }
        int[] stats = sessionSenderAccuracy.computeIfAbsent(senderKey, k -> new int[2]);
        List<String> unknownCandidates = null;

        for (TextTokenizer.Token tok : tokens) {
            String w = tok.text();
            if (w.length() < 3) continue;
            boolean ok = isAccepted.test(w, playerNames);
            synchronized (stats) {
                stats[1]++;
                if (ok) stats[0]++;
            }
            if (!ok && w.length() >= 4 && w.length() <= 20) {
                String low = w.toLowerCase(Locale.GERMAN);
                if (sessionServerWordVotes.size() < 512 || sessionServerWordVotes.containsKey(low)) {
                    sessionServerWordVotes.computeIfAbsent(low, k -> ConcurrentHashMap.newKeySet()).add(senderKey);
                    if (Character.isUpperCase(w.charAt(0))) {
                        sessionServerWordCapitalized.add(low);
                    }
                    if (unknownCandidates == null) unknownCandidates = new ArrayList<>();
                    unknownCandidates.add(low);
                }
            }
        }

        if (unknownCandidates == null) return;
        for (String low : unknownCandidates) {
            if (sessionServerTerms.contains(low)) continue;
            if (!sessionServerWordCapitalized.contains(low)) continue;
            Set<String> voters = sessionServerWordVotes.get(low);
            if (voters == null || voters.size() < 2) continue;

            int trustedVotes = 0;
            for (String v : voters) {
                int[] st = sessionSenderAccuracy.get(v);
                if (st != null) {
                    int ok, tot;
                    synchronized (st) { ok = st[0]; tot = st[1]; }
                    if (tot >= 15 && ok * 100 >= tot * 92) {
                        trustedVotes++;
                    }
                }
            }
            if (trustedVotes < 2) continue;
            if (isSafeCandidate(low, phonetics, isForceFlagged, suggester)) {
                addTerm(low);
            }
        }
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

        // Phonetic & frequency-coupled distance guard against common kid typos ("vileicht", "heuser", "fergessen")
        String cap = Character.toUpperCase(low.charAt(0)) + low.substring(1);
        List<SpellEngine.Suggestion> sugs = suggester.apply(cap);
        if (!sugs.isEmpty()) {
            String topLow = sugs.get(0).word().toLowerCase(Locale.GERMAN);
            int rank = phonetics.frequencyRank(topLow);
            double dist = GermanPhonetics.weightedDistance(low, topLow);
            boolean sameKey = GermanPhonetics.grundschulKey(low).equals(GermanPhonetics.grundschulKey(topLow));
            if ((rank < 20_000 && dist < 0.95) || (sameKey && rank < 25_000)) {
                return false;
            }
        }
        return true;
    }

    private void addTerm(String lower) {
        synchronized (sessionServerTerms) {
            if (sessionServerTerms.size() >= 256) {
                Iterator<String> it = sessionServerTerms.iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            sessionServerTerms.add(lower);
        }
    }
}
