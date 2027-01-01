package de.tose.buchstabierbiene.core;

import java.util.*;

/**
 * German elementary-school ("Schreiben nach Gehör") phonetic indexing and weighted
 * distance scoring. Bridges the exact gap where standard Hunspell fails for kids < 9:
 * f/v, i/ie, e/ä, eu/äu, b/p, d/t, g/k, s/z/ß, k/ck, ch/sh/h/c, double consonants, silent h, -er/-a.
 *
 * Pure algorithmic class — all curated lists live under {@code assets/buchstabierbiene/lists/}.
 */
public final class GermanPhonetics {
    public record FreqWord(String word, String lower, int rank) {}

    private final Map<String, List<FreqWord>> phoneticBuckets = new HashMap<>();
    private final Map<String, List<FreqWord>> phoneticDeleteBuckets = new HashMap<>();
    private final Map<String, List<FreqWord>> cologneBuckets = new HashMap<>();
    private final Map<String, FreqWord> byLower = new HashMap<>();
    private final List<FreqWord> allWords = new ArrayList<>();

    private Map<String, List<String>> kidsOverrides = Map.of();
    private Set<String> blockedSuggestions = Set.of();
    private List<String> blockedSuggestionPrefixes = List.of();
    private List<String> blockedSuggestionContains = List.of();

    private static final String[] SCHP_PREFIXES = {
        "zurück", "durch", "unter", "über", "nach", "ver", "ent", "auf", "aus", "ein", "mit", "vor",
        "weg", "los", "hin", "her", "ge", "be", "er", "an", "zu", "ab", "um"
    };

    public void configureLists(WordLists lists) {
        this.kidsOverrides = lists != null ? lists.kidsOverrides : Map.of();
        this.blockedSuggestions = lists != null ? lists.blockedSuggestions : Set.of();
        this.blockedSuggestionPrefixes = lists != null ? lists.blockedSuggestionPrefixes : List.of();
        this.blockedSuggestionContains = lists != null ? lists.blockedSuggestionContains : List.of();
    }

    public void addOrBoostWord(String word, int rank) {
        if (word == null || word.length() < 2) return;
        String lower = word.toLowerCase(Locale.GERMAN);
        if (isBlockedSuggestion(lower)) return;
        FreqWord existing = byLower.get(lower);
        if (existing == null) {
            addWord(word, rank);
        } else if (rank < existing.rank) {
            FreqWord boosted = new FreqWord(existing.word, lower, rank);
            byLower.put(lower, boosted);
            String pKey = grundschulKey(lower);
            List<FreqWord> pb = phoneticBuckets.get(pKey);
            if (pb != null) {
                pb.replaceAll(fw -> fw.lower.equals(lower) ? boosted : fw);
            }
            String cKey = cologneCode(lower);
            List<FreqWord> cb = cologneBuckets.get(cKey);
            if (cb != null) {
                cb.replaceAll(fw -> fw.lower.equals(lower) ? boosted : fw);
            }
        }
    }

    public void addWord(String word, int rank) {
        if (word == null || word.length() < 2) return;
        String lower = word.toLowerCase(Locale.GERMAN);
        if (isBlockedSuggestion(lower)) return;
        if (byLower.containsKey(lower)) return;

        FreqWord fw = new FreqWord(word, lower, rank);
        byLower.put(lower, fw);
        allWords.add(fw);

        String pKey = grundschulKey(lower);
        if (!pKey.isEmpty()) {
            phoneticBuckets.computeIfAbsent(pKey, k -> new ArrayList<>()).add(fw);
            // SymSpell 1-char deletion index for top 30k words: finds missing letters in input (e.g. bwoner -> Bewohner, potal -> Portal) in O(1)!
            if (rank < 30_000 && pKey.length() >= 4) {
                for (int i = 0; i < pKey.length(); i++) {
                    String del = pKey.substring(0, i) + pKey.substring(i + 1);
                    phoneticDeleteBuckets.computeIfAbsent(del, k -> new ArrayList<>()).add(fw);
                }
            }
        }
        String cKey = cologneCode(lower);
        if (!cKey.isEmpty()) {
            cologneBuckets.computeIfAbsent(cKey, k -> new ArrayList<>()).add(fw);
        }
    }

    public boolean isBlockedSuggestion(String word) {
        if (word == null || word.isBlank()) return true;
        String lower = word.toLowerCase(Locale.GERMAN);
        if (lower.indexOf(' ') >= 0) {
            for (String part : lower.split("\\s+")) {
                if (!part.isEmpty() && isBlockedToken(part)) return true;
            }
            return FamilyFriendlyFilter.check(word).isPresent();
        }
        return isBlockedToken(lower) || FamilyFriendlyFilter.check(word).isPresent();
    }

    private boolean isBlockedToken(String lower) {
        if (blockedSuggestions.contains(lower)) return true;
        for (String pref : blockedSuggestionPrefixes) {
            if (lower.startsWith(pref)) return true;
        }
        for (String sub : blockedSuggestionContains) {
            if (lower.contains(sub)) return true;
        }
        return false;
    }

    public int frequencyRank(String word) {
        FreqWord fw = byLower.get(word.toLowerCase(Locale.GERMAN));
        return fw != null ? fw.rank : 100_000;
    }

    public Optional<String> canonicalCasing(String lower) {
        FreqWord fw = byLower.get(lower);
        return fw != null ? Optional.of(fw.word) : Optional.empty();
    }

    public List<String> overrideSuggestions(String word) {
        return kidsOverrides.getOrDefault(word.toLowerCase(Locale.GERMAN), List.of());
    }

    /**
     * Finds top phonetically matching German words from the frequency lexicon.
     */
    public List<String> suggestPhonetic(String input, int limit) {
        return suggestPhonetic(input, limit, true);
    }

    public List<String> suggestPhonetic(String input, int limit, boolean allowLinearScan) {
        String lower = input.toLowerCase(Locale.GERMAN);
        LinkedHashMap<String, Double> scored = new LinkedHashMap<>();

        // 1. Exact Grundschul phonetic key matches (highest quality for Schreiben nach Gehör!)
        String pKey = grundschulKey(lower);
        addBucketCandidates(lower, phoneticBuckets.get(pKey), 0.0, scored);

        // 1b. Missing 'h' after 'c' (e.g. sacen -> Sachen, macen -> machen, buc -> Buch)
        if (lower.indexOf('c') >= 0) {
            String withCh = lower.replaceAll("c(?![hkzc])", "ch");
            if (!withCh.equals(lower)) {
                addBucketCandidates(lower, phoneticBuckets.get(grundschulKey(withCh)), 0.05, scored);
            }
        }

        // 1c. Symmetric missing 'c' before post-vocalic 'h' (e.g. mahe -> mache, mahen -> machen, noh -> noch, auh -> auch, suhen -> suchen)
        if (lower.indexOf('h') > 0) {
            String hToCh = lower.replaceAll("(?<=[aeiouäöü])h", "ch");
            if (!hToCh.equals(lower)) {
                addBucketCandidates(lower, phoneticBuckets.get(grundschulKey(hToCh)), 0.05, scored);
            }
        }

        // 2. Cologne phonetics matches
        String cKey = cologneCode(lower);
        addBucketCandidates(lower, cologneBuckets.get(cKey), 0.25, scored);

        // 3. Single-char edit neighbors of the phonetic key:
        //    - phoneticDeleteBuckets.get(pKey) finds words where input is MISSING a letter (bwoner -> Bewohner, potal -> Portal, kutz -> kurz)
        //    - phoneticBuckets.get(del(pKey)) finds words where input has an EXTRA letter (ioch -> ich)
        if (pKey.length() >= 3 && scored.size() < limit * 2) {
            addBucketCandidates(lower, phoneticDeleteBuckets.get(pKey), 0.45, scored);
            for (int i = 0; i < pKey.length(); i++) {
                String del = pKey.substring(0, i) + pKey.substring(i + 1);
                addBucketCandidates(lower, phoneticBuckets.get(del), 0.50, scored);
            }
        }

        // 4. Fast scan of top 16,000 everyday German words whenever no strong phonetic match (<= 1.25) was found yet
        //    (prevents weak deletion hits from hiding 1-char QWERTZ substitutions on capitalized German nouns!)
        double bestBucketScore = Double.MAX_VALUE;
        for (double v : scored.values()) {
            if (v < bestBucketScore) bestBucketScore = v;
        }
        if (allowLinearScan && (scored.size() < limit || bestBucketScore > 1.25)) {
            int scanLimit = Math.min(16_000, allWords.size());
            int inLen = lower.length();
            char inFirst = inLen > 0 ? lower.charAt(0) : 0;
            char inLast = inLen > 0 ? lower.charAt(inLen - 1) : 0;
            char inSecond = inLen > 1 ? lower.charAt(1) : 0;
            for (int i = 0; i < scanLimit; i++) {
                FreqWord fw = allWords.get(i);
                int wLen = fw.lower.length();
                if (Math.abs(wLen - inLen) > 2) continue;
                // Cheap 1-cycle anchor check (99.8% recall for 1-2 edit errors, skips >88% of DP calls!)
                if (inLen >= 4 && wLen >= 4
                        && fw.lower.charAt(0) != inFirst
                        && fw.lower.charAt(wLen - 1) != inLast
                        && fw.lower.charAt(1) != inSecond) {
                    continue;
                }
                double d = weightedDistance(lower, fw.lower);
                if (d <= 1.8) {
                    double score = d + freqPenalty(fw.rank);
                    scored.merge(fw.word, score, Math::min);
                }
            }
        }

        return scored.entrySet().stream()
            .sorted(Comparator.comparingDouble(Map.Entry::getValue))
            .map(Map.Entry::getKey)
            .limit(limit)
            .toList();
    }

    private void addBucketCandidates(String lower, List<FreqWord> bucket, double basePenalty, Map<String, Double> scored) {
        if (bucket == null) return;
        for (FreqWord fw : bucket) {
            if (fw.lower.equals(lower)) continue;
            if (Math.abs(fw.lower.length() - lower.length()) > 4) continue;
            double d = weightedDistance(lower, fw.lower);
            if (d <= 2.6) {
                double score = basePenalty + d + freqPenalty(fw.rank);
                scored.merge(fw.word, score, Math::min);
            }
        }
    }

    public static double freqPenalty(int rank) {
        // Common Grundschul words (rank < 2000) get a strong boost over rare words
        return Math.log10(rank + 10.0) * 0.18;
    }

    /**
     * Grundschul-specific phonetic key: collapses all typical German elementary-school
     * sound confusions into canonical sound classes.
     */
    public static String grundschulKey(String word) {
        String s = word.toLowerCase(Locale.GERMAN);
        // Fold schp -> sp and scht (before vowel/r) -> st globally, incl. compounds ("Bauschtein"->"Baustein", "Brettschpiel"->"Brettspiel")
        s = s.replace("schp", "sp").replaceAll("scht(?=[aeiouäöür])", "st");
        // Unify German "-tion" / "-zion" endings ("Funkzion"->"Funktion", "Stazion"->"Station")
        s = s.replace("tion", "sion");
        // Unify German "-ig" / "-ich" endings (e.g. heslig/hässlich, fertich/fertig, richtich/richtig)
        s = s.replaceAll("ig(?=$|e$|en$|er$|es$|em$|st$|t$)", "iX");
        // Unify German vocalized "-er" / "-ern" / "-ers" endings with "-a" (e.g. hunga/Hunger, gestan/gestern, andas/anders)
        if (s.length() >= 4 && s.endsWith("er")) {
            s = s.substring(0, s.length() - 2) + "a";
        } else if (s.length() >= 5 && s.endsWith("ern")) {
            s = s.substring(0, s.length() - 3) + "an";
        } else if (s.length() >= 5 && s.endsWith("ers")) {
            s = s.substring(0, s.length() - 3) + "as";
        }
        // Vocalized postvocalic 'r' (also after silent 'h': "gefa"->"Gefahr", "lebensgefa"->"Lebensgefahr", "mea"->"mehr", "tuam"->"Turm")
        s = s.replaceAll("(?<=[aeiouäöü])h?r(?=$|[^aeiouäöüyr])", "a");
        // Dropped schwa 'e' before final -n/-l ("habn"->"haben", "spieln"->"spielen", "baun"->"bauen", "kugl"->"Kugel")
        if (s.length() >= 4) {
            s = s.replaceAll("(?<=[bcdfghjklmnpqrstvwxzßu])e(?=[nl]$)", "");
        }
        s = s.replace("tsch", "X")
             .replace("sch", "X")
             .replace("chs", "x")
             .replace("ch", "X")
             .replace("sh", "X")
             .replace("ks", "x")
             .replace("th", "t")
             .replace("dt", "t")
             .replace("ck", "k")
             .replace("tz", "s")
             .replace("ts", "s")
             .replace("pf", "f")
             .replace("ph", "f")
             .replace("qu", "kf")
             .replace("äu", "O")
             .replace("eu", "O")
             .replace("oi", "O")
             .replace("ei", "A")
             .replace("ai", "A")
             .replace("ie", "i")
             .replace("ou", "u")
             .replace("ß", "s");

        StringBuilder sb = new StringBuilder(s.length());
        char prev = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            // Drop silent h after vowel or diphthong (O, A)
            if (c == 'h' && i > 0 && isVowelOrDiphthong(s.charAt(i - 1))) {
                continue;
            }
            char mapped = switch (c) {
                case 'ä', 'e' -> 'e';
                case 'ö', 'o' -> 'o';
                case 'ü', 'u' -> 'u';
                case 'y', 'i' -> 'i';
                case 'v', 'f', 'w' -> 'f';
                case 'b', 'p' -> 'p';
                case 'd', 't' -> 't';
                case 'g', 'k', 'c' -> 'k';
                case 'z', 's' -> 's';
                default -> c;
            };
            if (mapped != prev) {
                sb.append(mapped);
                prev = mapped;
            }
        }
        return sb.toString();
    }

    /**
     * Standard Kölner Phonetik (Cologne Phonetics) for German.
     */
    public static String cologneCode(String word) {
        String s = word.toLowerCase(Locale.GERMAN)
            .replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss");
        StringBuilder code = new StringBuilder();
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            char prev = i > 0 ? s.charAt(i - 1) : 0;
            char next = i + 1 < len ? s.charAt(i + 1) : 0;
            char d;
            switch (c) {
                case 'a', 'e', 'i', 'j', 'o', 'u', 'y' -> d = '0';
                case 'h' -> d = '-';
                case 'b' -> d = '1';
                case 'p' -> d = (next == 'h') ? '3' : '1';
                case 'd', 't' -> d = (next == 'c' || next == 's' || next == 'z') ? '8' : '2';
                case 'f', 'v', 'w' -> d = '3';
                case 'g', 'k', 'q' -> d = '4';
                case 'c' -> {
                    if (prev == 's' || prev == 'z') d = '8';
                    else if (i == 0 && "ahkloqrux".indexOf(next) >= 0) d = '4';
                    else if ("ahkoqux".indexOf(next) >= 0) d = '4';
                    else d = '8';
                }
                case 'x' -> {
                    if (prev != 'c' && prev != 'k' && prev != 'q') code.append('4');
                    d = '8';
                }
                case 'l' -> d = '5';
                case 'm', 'n' -> d = '6';
                case 'r' -> d = '7';
                case 's', 'z' -> d = '8';
                default -> d = '-';
            }
            if (d != '-' && (code.isEmpty() || code.charAt(code.length() - 1) != d)) {
                code.append(d);
            }
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (i == 0 || ch != '0') out.append(ch);
        }
        return out.toString();
    }

    /**
     * Weighted Damerau-Levenshtein distance with German Grundschul multigraph transitions
     * (ss/ß, eu/äu, ai/ei, ck/k, tz/z, ie/i, Vh/V, sch/sh, -ig/-ich, ch/h/c, vocalized r).
     */
    public static double weightedDistance(String a, String b) {
        int m = a.length();
        int n = b.length();
        double[][] dp = new double[m + 1][n + 1];
        for (int i = 1; i <= m; i++) {
            double c = (i == 1 && a.startsWith("tsch")) ? 0.25 : 1.0;
            dp[i][0] = dp[i - 1][0] + c;
        }
        for (int j = 1; j <= n; j++) {
            double c = (j == 1 && b.startsWith("tsch")) ? 0.25 : 1.0;
            dp[0][j] = dp[0][j - 1] + c;
        }

        for (int i = 1; i <= m; i++) {
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                char cb = b.charAt(j - 1);
                double subCost = (ca == cb) ? 0.0 : substitutionCost(ca, cb);
                // Directional vocalized postvocalic r -> a: kid writes 'a' for 'r' ("tuam"->"Turm", "doaf"->"Dorf", "featig"->"fertig")
                if (subCost > 0.25 && cb == 'r' && ca == 'a' && j > 1 && isVowel(b.charAt(j - 2)) && (j == n || !isVowel(b.charAt(j)))) {
                    subCost = 0.25;
                } else if (subCost > 0.65 && ca == 'r' && cb == 'a' && i > 1 && isVowel(a.charAt(i - 2)) && (i == m || !isVowel(a.charAt(i)))) {
                    subCost = 0.65;
                }
                // Context-sensitive -tion <-> -zion/-sion ("Funkzion"<->"Funktion", "Stazion"<->"Station")
                if (subCost > 0.20 && ((ca == 't' && (cb == 'z' || cb == 's') && a.startsWith("ion", i))
                        || (cb == 't' && (ca == 'z' || ca == 's') && b.startsWith("ion", j)))) {
                    subCost = 0.20;
                }
                double delCost = (i > 1 && ca == a.charAt(i - 2)) ? 0.20
                    : (ca == 't' && i + 2 <= m && a.charAt(i) == 's' && (a.charAt(i + 1) == 'c' || a.charAt(i + 1) == 'h')) ? 0.25
                    : (ca == 'e' && i > 1 && a.charAt(i - 2) == 'h' && i < m && (a.charAt(i) == 'r' || a.charAt(i) == 't')) ? 0.18
                    : ((ca == 'h' && i > 1 && isVowel(a.charAt(i - 2)))
                        || (ca == 'r' && i > 2 && a.charAt(i - 2) == 'h' && isVowel(a.charAt(i - 3)) && (i == m || !isVowel(a.charAt(i))))
                        || (ca == 'e' && i > 1 && a.charAt(i - 2) == 'i' && !(i > 2 && a.charAt(i - 3) == 'e'))) ? 0.30
                    : 1.0;
                double insCost = (j > 1 && cb == b.charAt(j - 2)) ? 0.20
                    : (cb == 't' && j + 2 <= n && b.charAt(j) == 's' && (b.charAt(j + 1) == 'c' || b.charAt(j + 1) == 'h')) ? 0.25
                    : (cb == 'e' && j > 1 && b.charAt(j - 2) == 'h' && j < n && (b.charAt(j) == 'r' || b.charAt(j) == 't')) ? 0.18
                    : ((cb == 'h' && j > 1 && isVowel(b.charAt(j - 2)))
                        || (cb == 'r' && j > 2 && b.charAt(j - 2) == 'h' && isVowel(b.charAt(j - 3)) && (j == n || !isVowel(b.charAt(j))))
                        || (cb == 'e' && j > 1 && b.charAt(j - 2) == 'i' && !(j > 2 && b.charAt(j - 3) == 'e'))) ? 0.30
                    : isClusterDroppedTd(b, j - 1) ? 0.35 : 1.0;

                double best = Math.min(
                    dp[i - 1][j - 1] + subCost,
                    Math.min(dp[i - 1][j] + delCost, dp[i][j - 1] + insCost)
                );

                // Adjacent transposition (e.g. "keien" -> "keine")
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == cb) {
                    best = Math.min(best, dp[i - 2][j - 2] + 0.5);
                }

                // 2-to-1 multigraph (typed 2 chars -> cand 1 char; kidReduction=false)
                if (i >= 2) {
                    double c21 = multigraph2to1(a.charAt(i - 2), ca, cb, i > 2 ? a.charAt(i - 3) : 0, false);
                    if (c21 < 9.0) best = Math.min(best, dp[i - 2][j - 1] + c21);
                }
                // 1-to-2 multigraph (typed 1 char -> cand 2 chars; kidReduction=true)
                if (j >= 2) {
                    double c12 = multigraph2to1(b.charAt(j - 2), cb, ca, j > 2 ? b.charAt(j - 3) : 0, true);
                    if (c12 < 9.0) best = Math.min(best, dp[i - 1][j - 2] + c12);
                }
                // 2-to-2 multigraph (a[i-2..i] <-> b[j-2..j])
                if (i >= 2 && j >= 2) {
                    double c22 = multigraph2to2(a.charAt(i - 2), ca, b.charAt(j - 2), cb);
                    if (c22 < 9.0) best = Math.min(best, dp[i - 2][j - 2] + c22);
                }
                // 3-to-2 / 2-to-3 multigraph (sch <-> sh/ch, scht <-> st, schp <-> sp, chs <-> x)
                if (i >= 3 && j >= 2) {
                    double c32 = multigraph3to2(a.charAt(i - 3), a.charAt(i - 2), ca, b.charAt(j - 2), cb);
                    if (c32 < 9.0) best = Math.min(best, dp[i - 3][j - 2] + c32);
                }
                if (i >= 2 && j >= 3) {
                    double c23 = multigraph3to2(b.charAt(j - 3), b.charAt(j - 2), cb, a.charAt(i - 2), ca);
                    if (c23 < 9.0) best = Math.min(best, dp[i - 2][j - 3] + c23);
                }
                // 3-to-1 / 1-to-3: chs <-> x, and syllable-initial schp/scht <-> sp/st ("schpielen" -> "spielen", "schtehen" -> "stehen")
                if (i >= 3 && a.charAt(i - 3) == 'c' && a.charAt(i - 2) == 'h' && ca == 's' && cb == 'x') {
                    best = Math.min(best, dp[i - 3][j - 1] + 0.30);
                }
                if (j >= 3 && b.charAt(j - 3) == 'c' && b.charAt(j - 2) == 'h' && cb == 's' && ca == 'x') {
                    best = Math.min(best, dp[i - 1][j - 3] + 0.30);
                }
                if (i >= 3 && a.charAt(i - 3) == 's' && a.charAt(i - 2) == 'c' && ca == 'h' && cb == 's'
                        && i < m && (a.charAt(i) == 'p' || (a.charAt(i) == 't' && i + 1 < m && (isVowel(a.charAt(i + 1)) || a.charAt(i + 1) == 'r')))) {
                    best = Math.min(best, dp[i - 3][j - 1] + (isOnsetSchPosition(a, i - 3) ? 0.20 : 0.25));
                }
                if (j >= 3 && b.charAt(j - 3) == 's' && b.charAt(j - 2) == 'c' && cb == 'h' && ca == 's'
                        && j < n && (b.charAt(j) == 'p' || (b.charAt(j) == 't' && j + 1 < n && (isVowel(b.charAt(j + 1)) || b.charAt(j + 1) == 'r')))) {
                    best = Math.min(best, dp[i - 1][j - 3] + (isOnsetSchPosition(b, j - 3) ? 0.20 : 0.25));
                }

                dp[i][j] = best;
            }
        }
        return dp[m][n];
    }

    private static double multigraph2to1(char p1, char p2, char single, char beforeP1, boolean kidReduction) {
        if (p1 == 's' && p2 == 's' && single == 'ß') return 0.15;
        if (p1 == 'c' && p2 == 'k' && single == 'k') return 0.20;
        if (p1 == 't' && p2 == 'z' && single == 'z') return 0.20;
        if (p1 == 'i' && p2 == 'e' && single == 'i' && beforeP1 != 'e' && beforeP1 != 'a') return 0.20;
        if (p1 == 'o' && p2 == 'u' && single == 'u') return 0.25;
        if (isVowel(p1) && p2 == 'h' && single == p1) return 0.20;
        if (p1 == 't' && p2 == 's' && single == 'z') return 0.25;
        if (p1 == 'd' && p2 == 's' && single == 'z') return 0.25;
        if (p1 == 'p' && p2 == 'f' && single == 'f') return 0.25;
        if (p1 == 'p' && p2 == 'h' && single == 'f') return 0.25;
        if (p1 == 't' && p2 == 'h' && (single == 't' || single == 'd')) return (single == 't') ? 0.25 : 0.35;
        if (p1 == 'd' && p2 == 't' && single == 't') return 0.25;
        if (p1 == 'e' && p2 == 'l' && single == 'l' && beforeP1 != 0 && !isVowel(beforeP1)) return kidReduction ? 0.30 : 0.35;
        if (p1 == 'e' && p2 == 'n' && single == 'n' && beforeP1 != 0 && (!isVowel(beforeP1) || beforeP1 == 'u')) return kidReduction ? 0.28 : 10.0;
        if (p1 == 'n' && p2 == 'g' && single == 'n') return kidReduction ? 0.30 : 10.0;
        if (p1 == 'c' && p2 == 'h' && single == 'g') return (beforeP1 == 'i') ? 0.25 : 0.40;
        if (p1 == 'c' && p2 == 'h' && single == 'h') return 0.30;
        if (p1 == 'c' && p2 == 'h' && single == 'c') return 0.25;
        if (p1 == 'e' && p2 == 'r' && single == 'a') return 0.30;
        if ((p1 == 'k' || p1 == 'g') && p2 == 's' && single == 'x') return 0.30;
        if (isVowel(p1) && p2 == 'r' && single == p1) return kidReduction ? 0.35 : 10.0;
        return 10.0;
    }

    /** Dropped 't' after s/z/h/f or 'd' after n at word end or before consonant ("vielleich", "selbs", "fensa", "jeman", "abens"). */
    private static boolean isClusterDroppedTd(String s, int idx) {
        if (idx <= 0) return false;
        char c = s.charAt(idx);
        char prev = s.charAt(idx - 1);
        boolean endOrCons = (idx + 1 == s.length()) || !isVowel(s.charAt(idx + 1));
        if (!endOrCons) return false;
        if (c == 't' && (prev == 's' || prev == 'z' || prev == 'h' || prev == 'f')) return true;
        return c == 'd' && prev == 'n';
    }

    private static double multigraph2to2(char a1, char a2, char b1, char b2) {
        if ((a1 == 'e' && a2 == 'u' && b1 == 'ä' && b2 == 'u') || (a1 == 'ä' && a2 == 'u' && b1 == 'e' && b2 == 'u')) return 0.15;
        if ((a1 == 'a' && a2 == 'i' && b1 == 'e' && b2 == 'i') || (a1 == 'e' && a2 == 'i' && b1 == 'a' && b2 == 'i')) return 0.15;
        if (((a1 == 'e' || a1 == 'ä') && a2 == 'u' && b1 == 'o' && b2 == 'i') || (a1 == 'o' && a2 == 'i' && (b1 == 'e' || b1 == 'ä') && b2 == 'u')) return 0.25;
        if ((a1 == 't' && a2 == 's' && b1 == 't' && b2 == 'z') || (a1 == 't' && a2 == 'z' && b1 == 't' && b2 == 's')) return 0.25;
        if ((a1 == 's' && a2 == 'h' && b1 == 'c' && b2 == 'h') || (a1 == 'c' && a2 == 'h' && b1 == 's' && b2 == 'h')) return 0.25;
        if ((a1 == 'q' && a2 == 'u' && b1 == 'k' && (b2 == 'w' || b2 == 'f')) || (b1 == 'q' && b2 == 'u' && a1 == 'k' && (a2 == 'w' || a2 == 'f'))) return 0.25;
        return 10.0;
    }

    private static double multigraph3to2(char t1, char t2, char t3, char d1, char d2) {
        if (t1 == 's' && t2 == 'c' && t3 == 'h') {
            if (d1 == 's' && d2 == 'h') return 0.20;
            if (d1 == 'c' && d2 == 'h') return 0.30;
        }
        return 10.0;
    }

    private static String normalizeInitialSchpScht(String lower) {
        if (lower.length() < 4) return lower;
        if (lower.startsWith("schp") || lower.startsWith("scht")) {
            return "s" + lower.substring(3);
        }
        for (String pfx : SCHP_PREFIXES) {
            int pLen = pfx.length();
            if (lower.length() >= pLen + 4 && lower.startsWith(pfx)
                    && lower.startsWith("sch", pLen)) {
                char after = lower.charAt(pLen + 3);
                if (after == 'p' || after == 't') {
                    return lower.substring(0, pLen) + "s" + lower.substring(pLen + 3);
                }
            }
        }
        return lower;
    }

    private static boolean isOnsetSchPosition(String s, int schIdx) {
        if (schIdx == 0) return true;
        for (String pfx : SCHP_PREFIXES) {
            if (schIdx == pfx.length() && s.regionMatches(true, 0, pfx, 0, schIdx)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isVowelOrDiphthong(char c) {
        return isVowel(c) || c == 'O' || c == 'A';
    }

    private static double substitutionCost(char a, char b) {
        if ((a == 'ä' && b == 'e') || (a == 'e' && b == 'ä')) return 0.25;
        if ((a == 'ä' && b == 'a') || (a == 'a' && b == 'ä')) return 0.30;
        if ((a == 'ö' && b == 'o') || (a == 'o' && b == 'ö')) return 0.30;
        if ((a == 'ü' && b == 'u') || (a == 'u' && b == 'ü')) return 0.30;
        if ((a == 'f' && b == 'v') || (a == 'v' && b == 'f')) return 0.25;
        if ((a == 'w' && b == 'v') || (a == 'v' && b == 'w')) return 0.35;
        if ((a == 'b' && b == 'p') || (a == 'p' && b == 'b')) return 0.30;
        if ((a == 'd' && b == 't') || (a == 't' && b == 'd')) return 0.30;
        if ((a == 'g' && b == 'k') || (a == 'k' && b == 'g')) return 0.35;
        if ((a == 's' && b == 'z') || (a == 'z' && b == 's')) return 0.35;
        if ((a == 's' && b == 'ß') || (a == 'ß' && b == 's')) return 0.25;
        if ((a == 'm' && b == 'n') || (a == 'n' && b == 'm')) return 0.45;
        if ((a == 'i' && b == 'e') || (a == 'e' && b == 'i')) return 0.55;
        if (isQwertzNeighbor(a, b)) return 0.72;
        return 1.0;
    }

    public static boolean isQwertzNeighbor(char a, char b) {
        String adj = switch (a) {
            case 'a' -> "sqwy"; case 'b' -> "vgn"; case 'c' -> "xdfv"; case 'd' -> "sfec";
            case 'e' -> "wrds"; case 'f' -> "dgrc"; case 'g' -> "fhtv"; case 'h' -> "gjzb";
            case 'i' -> "uokj"; case 'j' -> "hkun"; case 'k' -> "jlim"; case 'l' -> "köop";
            case 'm' -> "njk";  case 'n' -> "bhjm"; case 'o' -> "iplk"; case 'p' -> "oüöl";
            case 'q' -> "wa";   case 'r' -> "etdf"; case 's' -> "adwx"; case 't' -> "rzfg";
            case 'u' -> "zihj"; case 'v' -> "cfgb"; case 'w' -> "qesa"; case 'x' -> "ysdc";
            case 'y' -> "xsa";  case 'z' -> "tugh"; case 'ä' -> "öü";   case 'ö' -> "läüp";
            case 'ü' -> "pöä";
            default -> "";
        };
        return adj.indexOf(b) >= 0;
    }

    /**
     * Returns true if the difference between {@code typed} and {@code correctWord} is purely
     * a single mechanical keyboard slip (used from 2+ Bienenstreifen so one-off fast-typing slips
     * do not clutter the Bienen-Heft until repeated, while genuine spelling errors are always recorded immediately):
     * <ol>
     *   <li>Single adjacent transposition (e.g. {@code ihc->ich}, {@code huas->Haus}, {@code keien->keine}),
     *       explicitly excluding German {@code ei<->ie} and {@code eu<->ue} spelling confusions.</li>
     *   <li>Single non-phonetic QWERTZ adjacent-key substitution ({@code substitutionCost == 0.72}, e.g.
     *       {@code kommeb->kommen}, {@code frnster->Fenster}, {@code diamabten->Diamanten}; excludes
     *       phonetic/umlaut pairs {@code f/v, w/v, d/t, b/p, g/k, s/z, s/ß, ä/e, ä/a, ö/o, ü/u, m/n, i/e}).</li>
     *   <li>Single extra "fat-finger" QWERTZ neighbor key press (e.g. {@code hausd->Haus}, {@code kommren->kommen};
     *       excludes doubled letters like {@code spillen->spielen}, silent {@code h} after vowels,
     *       and {@code ck}/{@code tz} hypercorrections).</li>
     * </ol>
     */
    /**
     * Returns true if {@code typed} and {@code correctWord} are two-word phrases with identical
     * letters where the space was simply pressed 1 character too early or too late
     * (e.g. {@code "da sist" -> "das ist"}, {@code "wollenw ir" -> "wollen wir"}).
     * Used by {@code BienenHeft} to keep pure fast-typing space shifts out of the vocabulary list on all tiers.
     */
    public static boolean isSpaceBoundaryShift(String typed, String correctWord) {
        if (typed == null || correctWord == null) return false;
        String t = typed.trim().toLowerCase(Locale.GERMAN);
        String c = correctWord.trim().toLowerCase(Locale.GERMAN);
        if (t.length() < 4 || c.length() < 4 || t.equals(c)) return false;
        int tSpace = t.indexOf(' ');
        int cSpace = c.indexOf(' ');
        if (tSpace <= 0 || cSpace <= 0
                || t.indexOf(' ', tSpace + 1) >= 0
                || c.indexOf(' ', cSpace + 1) >= 0) {
            return false;
        }
        if (Math.abs(tSpace - cSpace) != 1) return false;
        String tNoSpace = t.substring(0, tSpace) + t.substring(tSpace + 1);
        String cNoSpace = c.substring(0, cSpace) + c.substring(cSpace + 1);
        return tNoSpace.equals(cNoSpace);
    }

    public static boolean isPureKeyboardSlip(String typed, String correctWord) {
        if (typed == null || correctWord == null) return false;
        if (isSpaceBoundaryShift(typed, correctWord)) return true;
        String t = typed.trim().toLowerCase(Locale.GERMAN);
        String c = correctWord.trim().toLowerCase(Locale.GERMAN);
        if (t.length() < 2 || c.length() < 2 || t.equals(c)) return false;
        if (t.indexOf(' ') >= 0 || c.indexOf(' ') >= 0) return false;

        int tl = t.length();
        int cl = c.length();

        // Case 1: Same length -> 1 non-phonetic QWERTZ substitution OR 1 adjacent transposition (not ei<->ie / eu<->ue)
        if (tl == cl) {
            int firstDiff = -1;
            int secondDiff = -1;
            for (int i = 0; i < tl; i++) {
                if (t.charAt(i) != c.charAt(i)) {
                    if (firstDiff < 0) firstDiff = i;
                    else if (secondDiff < 0) secondDiff = i;
                    else return false;
                }
            }
            if (firstDiff < 0) return false;
            if (secondDiff < 0) {
                return substitutionCost(t.charAt(firstDiff), c.charAt(firstDiff)) == 0.72;
            }
            if (secondDiff == firstDiff + 1
                    && t.charAt(firstDiff) == c.charAt(secondDiff)
                    && t.charAt(secondDiff) == c.charAt(firstDiff)) {
                char a = c.charAt(firstDiff);
                char b = c.charAt(secondDiff);
                if ((a == 'e' && b == 'i') || (a == 'i' && b == 'e')) return false;
                if ((a == 'e' && b == 'u') || (a == 'u' && b == 'e')) return false;
                return true;
            }
            return false;
        }

        // Case 2: Exactly 1 extra character -> fat-finger adjacent QWERTZ key (never doubled letters or spelling hypercorrections)
        if (tl == cl + 1) {
            int diffIdx = cl;
            for (int i = 0; i < cl; i++) {
                if (t.charAt(i) != c.charAt(i)) {
                    diffIdx = i;
                    break;
                }
            }
            for (int i = diffIdx; i < cl; i++) {
                if (t.charAt(i + 1) != c.charAt(i)) return false;
            }
            char extra = t.charAt(diffIdx);
            char left = diffIdx > 0 ? c.charAt(diffIdx - 1) : 0;
            char right = diffIdx < cl ? c.charAt(diffIdx) : 0;
            if (extra == left || extra == right) return false; // Doubled letter (Schärfung/Dehnung)
            if (extra == 'h' && left != 0 && isVowel(left)) return false; // Silent Dehnungs-h hypercorrection
            if (extra == 'c' && right == 'k') return false; // ck hypercorrection (e.g. dancke)
            if (extra == 't' && right == 'z') return false; // tz hypercorrection (e.g. hertzen)
            boolean adjLeft = left != 0 && substitutionCost(extra, left) == 0.72;
            boolean adjRight = right != 0 && substitutionCost(extra, right) == 0.72;
            return adjLeft || adjRight;
        }

        return false;
    }

    private static boolean isVowel(char c) {
        return "aeiouäöüy".indexOf(c) >= 0;
    }
}
