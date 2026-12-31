package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Manages player nickname recognition across two tiers:
 * 1) Persistent nicknames (online player names & greetings verified >= 2 times)
 * 2) RAM-only session nicknames (cleared on disconnect/server switch)
 */
public final class NicknameMemory {
    /** Canonical greeting cues (matched after repeat-collapsing so "heyyy", "wbbb", "hallooo" work automatically). */
    private static final Set<String> STRONG_GREETING_CUES = Set.of(
        "hi", "hey", "halo", "halu", "hiho", "heyho",
        "moin", "moinsen", "moinsens", "wb", "b", "bye", "tschüs", "cu",
        "gn", "gn8", "danke", "thx"
    );

    /** Greeting / direct-address cue words for live suppression while typing (includes "du"). */
    private static final Set<String> GREETING_CUES = Set.of(
        "hi", "hey", "halo", "halu", "hiho", "heyho",
        "moin", "moinsen", "moinsens", "wb", "b", "bye", "tschüs", "cu",
        "gn", "gn8", "danke", "thx", "du"
    );

    private final Set<String> persistentNicknames = ConcurrentHashMap.newKeySet();
    private final Set<String> sessionNicknames = Collections.synchronizedSet(new LinkedHashSet<>());
    private final Map<String, Integer> greetedCounts = new ConcurrentHashMap<>();

    public void addPersistent(Collection<String> names) {
        if (names == null) return;
        for (String n : names) {
            if (n != null && n.length() >= 3) {
                persistentNicknames.add(n.toLowerCase(Locale.GERMAN));
            }
        }
    }

    public boolean contains(String lower) {
        return persistentNicknames.contains(lower) || sessionNicknames.contains(lower);
    }

    public boolean containsPersistent(String lower) {
        return persistentNicknames.contains(lower);
    }

    public void addPersistentSingle(String lower) {
        persistentNicknames.add(lower);
    }

    public List<String> listPersistentSnapshot() {
        List<String> out = new ArrayList<>(persistentNicknames);
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(out);
    }

    public List<String> listSessionSnapshot() {
        List<String> out = new ArrayList<>();
        synchronized (sessionNicknames) {
            for (String n : sessionNicknames) {
                if (!persistentNicknames.contains(n)) {
                    out.add(n);
                }
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(out);
    }

    public boolean removeEverywhere(String lower) {
        if (lower == null || lower.isBlank()) return false;
        String key = lower.trim().toLowerCase(Locale.GERMAN);
        boolean removed = persistentNicknames.remove(key);
        synchronized (sessionNicknames) {
            removed |= sessionNicknames.remove(key);
        }
        greetedCounts.remove(key);
        return removed;
    }

    public boolean promoteSessionToPersistent(String lower) {
        if (lower == null || lower.isBlank()) return false;
        String key = lower.trim().toLowerCase(Locale.GERMAN);
        if (key.length() < 3) return false;
        synchronized (sessionNicknames) {
            sessionNicknames.remove(key);
        }
        greetedCounts.remove(key);
        return persistentNicknames.add(key);
    }

    public void clearSession() {
        sessionNicknames.clear();
        greetedCounts.clear();
    }

    /**
     * Safely learns a player nickname ONLY when a message is actually sent (never mid-typing!),
     * right after a strong greeting without sentence-ending punctuation, and with frequency-coupled
     * distance + phonetic veto so real German typos (like "hi frund") are NEVER learned.
     */
    public List<String> observeSentMessage(
        String message,
        Set<String> playerNames,
        GermanPhonetics phonetics,
        Predicate<String> isForceFlagged,
        BiPredicate<String, Set<String>> isAccepted,
        Function<String, List<SpellEngine.Suggestion>> suggester
    ) {
        if (message == null || message.isBlank() || message.startsWith("/")) return List.of();
        List<TextTokenizer.Token> tokens = TextTokenizer.tokenize(message);
        if (tokens.size() < 2) return List.of();

        List<String> readyToPersist = new ArrayList<>();
        for (int i = 1; i < tokens.size(); i++) {
            TextTokenizer.Token prev = tokens.get(i - 1);
            TextTokenizer.Token cur = tokens.get(i);
            String prevCollapsed = SpellEngine.collapseRepeats(prev.text().toLowerCase(Locale.GERMAN));
            if (!STRONG_GREETING_CUES.contains(prevCollapsed)) continue;

            // Only whitespace, comma, or colon allowed between greeting and name (no '.', '!', '?')
            String between = message.substring(prev.end(), cur.start());
            if (between.indexOf('.') >= 0 || between.indexOf('!') >= 0 || between.indexOf('?') >= 0) continue;

            String word = cur.text();
            String lower = word.toLowerCase(Locale.GERMAN);
            if (lower.length() < 3 || lower.length() > 16) continue;
            if (isForceFlagged.test(lower) || !phonetics.overrideSuggestions(lower).isEmpty()) continue;
            if (persistentNicknames.contains(lower) || playerNames.contains(lower)) continue;

            boolean alreadySession = sessionNicknames.contains(lower);
            if (!alreadySession && isAccepted.test(word, playerNames)) continue;
            if (FamilyFriendlyFilter.check(word).isPresent()) continue;

            boolean safeNickname = alreadySession;
            if (!safeNickname) {
                List<SpellEngine.Suggestion> sugs = suggester.apply(word);
                if (sugs.isEmpty()) {
                    safeNickname = true;
                } else {
                    String bestWord = sugs.get(0).word();
                    String bestLow = bestWord.toLowerCase(Locale.GERMAN);
                    double dist = GermanPhonetics.weightedDistance(lower, bestLow);
                    int rank = phonetics.frequencyRank(bestWord);
                    boolean samePKey = GermanPhonetics.grundschulKey(lower).equals(GermanPhonetics.grundschulKey(bestLow));
                    if (samePKey && rank < 15_000) {
                        safeNickname = false; // Phonetic veto (blocks "froind", "schats", etc.)
                    } else if (rank < 3_000) {
                        safeNickname = dist > 1.05; // Blocks 1-char typos of common words ("frund", "leut", "shön")
                    } else {
                        safeNickname = dist >= 0.95; // Allows real nicknames near rare words ("Milo"->"Mile", "Leni"->"Lene")
                    }
                }
            }

            if (safeNickname) {
                synchronized (sessionNicknames) {
                    if (sessionNicknames.size() >= 64) {
                        Iterator<String> it = sessionNicknames.iterator();
                        if (it.hasNext()) {
                            it.next();
                            it.remove();
                        }
                    }
                    sessionNicknames.add(lower);
                }
                int seen = greetedCounts.merge(lower, 1, Integer::sum);
                if (seen >= 2) {
                    persistentNicknames.add(lower);
                    readyToPersist.add(lower);
                }
            }
        }
        return readyToPersist;
    }

    public boolean isLikelyAddressedNickname(
        List<TextTokenizer.Token> tokens,
        int idx,
        GermanPhonetics phonetics,
        Predicate<String> isForceFlagged,
        Function<String, List<SpellEngine.Suggestion>> suggester
    ) {
        if (idx <= 0) return false;
        String prevCollapsed = SpellEngine.collapseRepeats(tokens.get(idx - 1).text().toLowerCase(Locale.GERMAN));
        if (!GREETING_CUES.contains(prevCollapsed)) return false;
        String word = tokens.get(idx).text();
        String lower = word.toLowerCase(Locale.GERMAN);
        if (lower.length() < 3 || isForceFlagged.test(lower) || !phonetics.overrideSuggestions(lower).isEmpty()) {
            return false;
        }
        // Only treat as nickname if it has no very close everyday German phonetic match (so "danke shön" is still caught!)
        List<SpellEngine.Suggestion> sugs = suggester.apply(word);
        if (sugs.isEmpty()) return true;
        String bestLow = sugs.get(0).word().toLowerCase(Locale.GERMAN);
        double dist = GermanPhonetics.weightedDistance(lower, bestLow);
        return dist >= 0.75;
    }
}
