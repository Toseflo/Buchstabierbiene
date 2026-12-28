package de.tose.buchstabierbiene.core;

import java.util.*;

/**
 * German elementary-school ("Schreiben nach Gehör") phonetic indexing and weighted
 * distance scoring. Bridges the exact gap where standard Hunspell fails for kids < 9:
 * f/v, i/ie, e/ä, eu/äu, b/p, d/t, s/z/ß, k/ck, ch/sh/h, double consonants, silent h.
 */
public final class GermanPhonetics {
    public record FreqWord(String word, String lower, int rank) {}

    /**
     * Direct curated helpers for very short or extreme "Schreiben nach Gehör" words
     * observed in real kids' chat (where 1-2 letters differ from 3-4 letter words).
     */
    private static final Map<String, List<String>> KIDS_OVERRIDES = Map.ofEntries(
        Map.entry("fil", List.of("viel")),
        Map.entry("ni", List.of("nie")),
        Map.entry("wi", List.of("wie", "wir")),
        Map.entry("hir", List.of("hier")),
        Map.entry("ish", List.of("ich")),
        Map.entry("ioch", List.of("ich")),
        Map.entry("auh", List.of("auch")),
        Map.entry("aur", List.of("auch", "auf", "aus")),
        Map.entry("sain", List.of("sein")),
        Map.entry("nain", List.of("nein")),
        Map.entry("dan", List.of("dann")),
        Map.entry("kan", List.of("kann")),
        Map.entry("wan", List.of("wann")),
        Map.entry("ain", List.of("ein")),
        Map.entry("aine", List.of("eine")),
        Map.entry("noh", List.of("noch")),
        Map.entry("nict", List.of("nicht")),
        Map.entry("kanst", List.of("kannst")),
        Map.entry("gipt", List.of("gibt")),
        Map.entry("disen", List.of("diesen")),
        Map.entry("jetst", List.of("jetzt")),
        Map.entry("mahe", List.of("mache")),
        Map.entry("braure", List.of("brauche")),
        Map.entry("brare", List.of("brauche")),
        Map.entry("potal", List.of("Portal")),
        Map.entry("mackiren", List.of("markieren")),
        Map.entry("platziren", List.of("platzieren")),
        Map.entry("befohr", List.of("bevor")),
        Map.entry("bettwesche", List.of("Bettwäsche")),
        Map.entry("heusern", List.of("Häusern")),
        Map.entry("heuser", List.of("Häuser")),
        Map.entry("beume", List.of("Bäume")),
        Map.entry("meuse", List.of("Mäuse")),
        Map.entry("serwern", List.of("Servern")),
        Map.entry("geshänk", List.of("Geschenk")),
        Map.entry("gesänk", List.of("Geschenk")),
        Map.entry("bwoner", List.of("Bewohner")),
        Map.entry("endkristal", List.of("Endkristall")),
        Map.entry("kürbisd", List.of("Kürbis")),
        Map.entry("axolotle", List.of("Axolotl")),
        Map.entry("axolotel", List.of("Axolotl")),
        Map.entry("axelotel", List.of("Axolotl")),
        Map.entry("schüs", List.of("tschüss")),
        Map.entry("tolete", List.of("Toilette")),
        Map.entry("eingesbert", List.of("eingesperrt")),
        Map.entry("vielire", List.of("verliere")),
        Map.entry("heslig", List.of("hässlich")),
        Map.entry("heise", List.of("heiße")),
        Map.entry("spass", List.of("Spaß")),
        Map.entry("gross", List.of("groß")),
        Map.entry("grosse", List.of("große")),
        Map.entry("grosses", List.of("großes")),
        Map.entry("strasse", List.of("Straße")),
        Map.entry("weiss", List.of("weiß")),
        Map.entry("heisst", List.of("heißt")),
        Map.entry("draussen", List.of("draußen")),
        Map.entry("gesbert", List.of("gesperrt")),
        Map.entry("deke", List.of("Decke", "denke")),
        Map.entry("kutz", List.of("kurz")),
        Map.entry("sgte", List.of("sagte")),
        Map.entry("wa", List.of("war", "was")),
        Map.entry("bisin", List.of("bisschen")),
        Map.entry("uterwks", List.of("unterwegs")),
        Map.entry("insoldi", List.of("Entschuldigung")),
        Map.entry("neder", List.of("Nether")),
        Map.entry("redsdon", List.of("Redstone")),
        Map.entry("pilligar", List.of("Pillager")),
        Map.entry("spactator", List.of("Spectator")),
        Map.entry("zumglück", List.of("zum Glück")),
        Map.entry("aufjedenfall", List.of("auf jeden Fall")),
        Map.entry("bescheidsagen", List.of("Bescheid sagen")),
        Map.entry("inruhe", List.of("in Ruhe")),
        Map.entry("schonwieder", List.of("schon wieder")),
        Map.entry("unteruns", List.of("unter uns")),
        // English false friends that are almost always German kid typos
        Map.entry("must", List.of("musst")),
        Map.entry("felt", List.of("fehlt", "fällt")),
        Map.entry("said", List.of("seid", "seit")),
        Map.entry("sits", List.of("sitzt")),
        Map.entry("gets", List.of("geht's", "geht"))
    );

    /** Words that should never be suggested to children under 9. */
    private static final Set<String> CHILD_UNSAFE_OR_OBSCURE = Set.of(
        "libidinös", "insolent", "kürend", "eheusern", "westtibetische", "westtibetisch",
        "mesomeren", "mineralarm", "lackiren", "packiren", "hackiren", "backiren",
        "kutan", "sann", "saun", "bäke", "kose", "mausversehen", "hausversehen", "spas"
    );

    private final Map<String, List<FreqWord>> phoneticBuckets = new HashMap<>();
    private final Map<String, List<FreqWord>> cologneBuckets = new HashMap<>();
    private final Map<String, FreqWord> byLower = new HashMap<>();
    private final List<FreqWord> allWords = new ArrayList<>();

    public void addWord(String word, int rank) {
        if (word == null || word.length() < 2) return;
        String lower = word.toLowerCase(Locale.GERMAN);
        if (CHILD_UNSAFE_OR_OBSCURE.contains(lower)) return;
        if (byLower.containsKey(lower)) return;

        FreqWord fw = new FreqWord(word, lower, rank);
        byLower.put(lower, fw);
        allWords.add(fw);

        String pKey = grundschulKey(lower);
        if (!pKey.isEmpty()) {
            phoneticBuckets.computeIfAbsent(pKey, k -> new ArrayList<>()).add(fw);
        }
        String cKey = cologneCode(lower);
        if (!cKey.isEmpty()) {
            cologneBuckets.computeIfAbsent(cKey, k -> new ArrayList<>()).add(fw);
        }
    }

    public boolean isBlockedSuggestion(String word) {
        return word == null || CHILD_UNSAFE_OR_OBSCURE.contains(word.toLowerCase(Locale.GERMAN));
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
        return KIDS_OVERRIDES.getOrDefault(word.toLowerCase(Locale.GERMAN), List.of());
    }

    /**
     * Finds top phonetically matching German words from the frequency lexicon.
     */
    public List<String> suggestPhonetic(String input, int limit) {
        String lower = input.toLowerCase(Locale.GERMAN);
        LinkedHashMap<String, Double> scored = new LinkedHashMap<>();

        // 1. Exact Grundschul phonetic key matches (highest quality for Schreiben nach Gehör!)
        String pKey = grundschulKey(lower);
        addBucketCandidates(lower, phoneticBuckets.get(pKey), 0.0, scored);

        // 2. Cologne phonetics matches
        String cKey = cologneCode(lower);
        addBucketCandidates(lower, cologneBuckets.get(cKey), 0.25, scored);

        // 3. Single-char edit neighbors of the phonetic key (for missing/extra consonant like bwoner -> Bewohner, mackiren -> markieren)
        if (pKey.length() >= 3 && scored.size() < limit * 2) {
            for (int i = 0; i < pKey.length(); i++) {
                String del = pKey.substring(0, i) + pKey.substring(i + 1);
                addBucketCandidates(lower, phoneticBuckets.get(del), 0.55, scored);
            }
        }

        // 4. Fallback scan of top 6000 most common words if still few candidates (takes < 1 ms)
        if (scored.size() < limit) {
            int scanLimit = Math.min(6000, allWords.size());
            for (int i = 0; i < scanLimit; i++) {
                FreqWord fw = allWords.get(i);
                if (Math.abs(fw.lower.length() - lower.length()) > 3) continue;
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

    private static double freqPenalty(int rank) {
        // Common Grundschul words (rank < 2000) get a strong boost over rare words
        return Math.log10(rank + 10.0) * 0.18;
    }

    /**
     * Grundschul-specific phonetic key: collapses all typical German elementary-school
     * sound confusions into canonical sound classes.
     */
    public static String grundschulKey(String word) {
        String s = word.toLowerCase(Locale.GERMAN);
        s = s.replace("sch", "X")
             .replace("ch", "X")
             .replace("sh", "X")
             .replace("ck", "k")
             .replace("tz", "s")
             .replace("ts", "s")
             .replace("pf", "f")
             .replace("ph", "f")
             .replace("qu", "kf")
             .replace("äu", "O")
             .replace("eu", "O")
             .replace("ei", "A")
             .replace("ai", "A")
             .replace("ie", "i")
             .replace("ß", "s");

        StringBuilder sb = new StringBuilder(s.length());
        char prev = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            // Drop silent h after vowel
            if (c == 'h' && i > 0 && isVowel(s.charAt(i - 1))) {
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
        // Remove all '0' except at index 0
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (i == 0 || ch != '0') out.append(ch);
        }
        return out.toString();
    }

    /**
     * Weighted Damerau-Levenshtein distance where German phonetic substitutions
     * (f/v, e/ä, b/p, d/t, s/z, k/g, doubled letters, silent h, ie/i) have very low cost.
     */
    public static double weightedDistance(String a, String b) {
        int m = a.length();
        int n = b.length();
        double[][] dp = new double[m + 1][n + 1];
        for (int i = 1; i <= m; i++) dp[i][0] = i;
        for (int j = 1; j <= n; j++) dp[0][j] = j;

        for (int i = 1; i <= m; i++) {
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                char cb = b.charAt(j - 1);
                double subCost = (ca == cb) ? 0.0 : substitutionCost(ca, cb);
                double delCost = (i > 1 && ca == a.charAt(i - 2)) || (ca == 'h' && i > 1 && isVowel(a.charAt(i - 2))) ? 0.35 : 1.0;
                double insCost = (j > 1 && cb == b.charAt(j - 2)) || (cb == 'h' && j > 1 && isVowel(b.charAt(j - 2))) || (cb == 'e' && j > 1 && b.charAt(j - 2) == 'i') ? 0.35 : 1.0;

                double best = Math.min(
                    dp[i - 1][j - 1] + subCost,
                    Math.min(dp[i - 1][j] + delCost, dp[i][j - 1] + insCost)
                );
                // Adjacent transposition (e.g. "keien" -> "keine")
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == cb) {
                    best = Math.min(best, dp[i - 2][j - 2] + 0.5);
                }
                dp[i][j] = best;
            }
        }
        return dp[m][n];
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
        return 1.0;
    }

    private static boolean isVowel(char c) {
        return "aeiouäöüy".indexOf(c) >= 0;
    }
}
