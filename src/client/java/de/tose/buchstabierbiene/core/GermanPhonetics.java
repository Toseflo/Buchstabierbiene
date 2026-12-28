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
        Map.entry("nich", List.of("nicht")),
        Map.entry("nict", List.of("nicht")),
        Map.entry("is", List.of("ist")),
        Map.entry("tuhen", List.of("tun")),
        Map.entry("ausversehen", List.of("aus Versehen")),
        Map.entry("jedenfall", List.of("jeden Fall", "jedenfalls")),
        Map.entry("wielang", List.of("wie lang", "wie lange")),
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
        Map.entry("bisin", List.of("bisschen")),
        Map.entry("uterwks", List.of("unterwegs")),
        Map.entry("insoldi", List.of("Entschuldigung")),
        Map.entry("ihs", List.of("ich")),
        Map.entry("nigs", List.of("nichts")),
        Map.entry("packur", List.of("Parkour")),
        Map.entry("garnicht", List.of("gar nicht")),
        Map.entry("nd", List.of("nicht", "und")),
        Map.entry("ned", List.of("nicht")),
        Map.entry("nit", List.of("nicht", "mit")),
        Map.entry("bi", List.of("bin", "bei")),
        Map.entry("bil", List.of("Bild", "will")),
        Map.entry("kei", List.of("kein", "keine")),
        Map.entry("se", List.of("sie")),
        Map.entry("su", List.of("zu")),
        Map.entry("di", List.of("die")),
        Map.entry("dine", List.of("deine")),
        Map.entry("ig", List.of("ich")),
        Map.entry("wil", List.of("will")),
        Map.entry("drit", List.of("dritt")),
        Map.entry("wergesen", List.of("vergessen")),
        Map.entry("bewekliche", List.of("bewegliche")),
        Map.entry("mahen", List.of("machen")),
        Map.entry("ahbe", List.of("habe")),
        Map.entry("amchen", List.of("machen")),
        Map.entry("klik", List.of("klick")),
        Map.entry("troz", List.of("trotz")),
        Map.entry("rüsstung", List.of("Rüstung")),
        Map.entry("kurtz", List.of("kurz")),
        Map.entry("kapput", List.of("kaputt")),
        Map.entry("süs", List.of("süß")),
        Map.entry("solen", List.of("sollen")),
        Map.entry("kome", List.of("komme")),
        Map.entry("komen", List.of("kommen")),
        Map.entry("jemant", List.of("jemand")),
        Map.entry("nimand", List.of("niemand")),
        Map.entry("schnel", List.of("schnell")),
        Map.entry("weisst", List.of("weißt")),
        Map.entry("file", List.of("viele")),
        Map.entry("hunt", List.of("Hund")),
        Map.entry("walt", List.of("Wald")),
        Map.entry("berk", List.of("Berg")),
        Map.entry("hols", List.of("Holz")),
        Map.entry("halo", List.of("Hallo")),
        Map.entry("stelen", List.of("stehlen", "stellen")),
        Map.entry("stak", List.of("stark", "Stack")),
        Map.entry("smarakt", List.of("Smaragd")),
        Map.entry("ekelich", List.of("ekelig")),
        Map.entry("keien", List.of("keine")),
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

    /**
     * Words that should never be suggested to children as spelling corrections:
     * adult/vulgar/drug/NS terms that Hunspell could suggest by 1-letter proximity,
     * plus obscure/surname noise that displaced everyday Grundschul words.
     * Note: All FamilyFriendlyFilter words are ALSO automatically blocked in isBlockedSuggestion().
     */
    private static final Set<String> CHILD_UNSAFE_OR_OBSCURE = Set.of(
        // Adult / vulgar / drug / NS terms (never suggest to kids!)
        "libidinös", "dirne", "dirnen", "bordell", "puff", "porno", "pornos",
        "sperma", "spermien", "penis", "vagina", "dildo", "anal", "sex", "sexy", "erotik", "erotisch",
        "onanieren", "masturbieren", "suizid", "selbstmord",
        "kokain", "heroin", "heroine", "meth", "ecstasy", "nazi", "nazis", "hitler",
        "vergewaltigen", "vergewaltigung", "erektion", "orgasmus", "inzest", "sodomie",
        "schiss", "schissen", "scheiß", "scheiße", "scheißen",
        // Obscure Hunspell / surname / archaic noise
        "insolent", "kürend", "eheusern", "westtibetische", "westtibetisch",
        "mesomeren", "mineralarm", "lackiren", "packiren", "hackiren", "backiren",
        "kutan", "sann", "saun", "bäke", "kose", "mausversehen", "hausversehen",
        "spas", "fuße", "dar", "sparakt", "becker", "gatten", "lichts", "ehelich", "et"
    );

    /** Common everyday/Minecraft nouns whose lowercase forms happen to be rare verb imperatives in Hunspell. */
    private static final Set<String> PREFER_CAPITALIZED_NOUNS = Set.of(
        "platz", "schule", "freund", "fackel", "diamanten", "diamant", "smaragd",
        "wurm", "vogel", "vögel", "garten", "bäcker", "rüstung", "zucker", "schatz", "blitz",
        "katze", "hund", "kind", "wald", "berg", "tag", "geld", "haus", "häuser",
        "baum", "bäume", "maus", "mäuse", "portal", "monster", "zombie", "schwert", "kiste"
    );

    public static boolean preferCapitalizedNoun(String lower) {
        return PREFER_CAPITALIZED_NOUNS.contains(lower);
    }

    private final Map<String, List<FreqWord>> phoneticBuckets = new HashMap<>();
    private final Map<String, List<FreqWord>> phoneticDeleteBuckets = new HashMap<>();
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
            // SymSpell 1-char deletion index for top 15k words: finds missing letters in input (e.g. bwoner -> Bewohner, potal -> Portal) in O(1)!
            if (rank < 15_000 && pKey.length() >= 4) {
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
        return CHILD_UNSAFE_OR_OBSCURE.contains(lower) || FamilyFriendlyFilter.check(word).isPresent();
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

        // 1b. Missing 'h' after 'c' (e.g. sacen -> Sachen, macen -> machen, buc -> Buch)
        if (lower.indexOf('c') >= 0) {
            String withCh = lower.replaceAll("c(?![hkzc])", "ch");
            if (!withCh.equals(lower)) {
                addBucketCandidates(lower, phoneticBuckets.get(grundschulKey(withCh)), 0.05, scored);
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
        // Unify German "-ig" / "-ich" endings (e.g. heslig/hässlich, fertich/fertig, richtich/richtig)
        s = s.replaceAll("ig(?=$|e$|en$|er$|es$|em$|st$|t$)", "iX");
        // Unify German vocalized "-er" ending with "-a" (e.g. hunga/Hunger, wassa/Wasser, imma/immer, bessa/besser)
        if (s.length() >= 4 && s.endsWith("er")) {
            s = s.substring(0, s.length() - 2) + "a";
        }
        s = s.replace("sch", "X")
             .replace("ch", "X")
             .replace("sh", "X")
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
             .replace("ei", "A")
             .replace("ai", "A")
             .replace("ie", "i")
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
        // Remove all '0' except at index 0
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (i == 0 || ch != '0') out.append(ch);
        }
        return out.toString();
    }

    /**
     * Weighted Damerau-Levenshtein distance with German Grundschul multigraph transitions
     * (ss/ß, eu/äu, ai/ei, ck/k, tz/z, ie/i, Vh/V, sch/sh, -ig/-ich, ch/h, vocalized r).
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
                double delCost = (i > 1 && ca == a.charAt(i - 2)) ? 0.20
                    : ((ca == 'h' && i > 1 && isVowel(a.charAt(i - 2)))
                        || (ca == 'e' && i > 1 && a.charAt(i - 2) == 'i' && !(i > 2 && a.charAt(i - 3) == 'e'))) ? 0.35 : 1.0;
                double insCost = (j > 1 && cb == b.charAt(j - 2)) ? 0.20
                    : ((cb == 'h' && j > 1 && isVowel(b.charAt(j - 2)))
                        || (cb == 'e' && j > 1 && b.charAt(j - 2) == 'i' && !(j > 2 && b.charAt(j - 3) == 'e'))) ? 0.35 : 1.0;

                double best = Math.min(
                    dp[i - 1][j - 1] + subCost,
                    Math.min(dp[i - 1][j] + delCost, dp[i][j - 1] + insCost)
                );

                // Adjacent transposition (e.g. "keien" -> "keine")
                if (i > 1 && j > 1 && ca == b.charAt(j - 2) && a.charAt(i - 2) == cb) {
                    best = Math.min(best, dp[i - 2][j - 2] + 0.5);
                }

                // 2-to-1 multigraph (a[i-2..i] <-> b[j-1])
                if (i >= 2) {
                    double c21 = multigraph2to1(a.charAt(i - 2), ca, cb, i > 2 ? a.charAt(i - 3) : 0);
                    if (c21 < 9.0) best = Math.min(best, dp[i - 2][j - 1] + c21);
                }
                // 1-to-2 multigraph (a[i-1] <-> b[j-2..j])
                if (j >= 2) {
                    double c12 = multigraph2to1(b.charAt(j - 2), cb, ca, j > 2 ? b.charAt(j - 3) : 0);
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
                // 3-to-1 / 1-to-3: chs <-> x
                if (i >= 3 && a.charAt(i - 3) == 'c' && a.charAt(i - 2) == 'h' && ca == 's' && cb == 'x') {
                    best = Math.min(best, dp[i - 3][j - 1] + 0.30);
                }
                if (j >= 3 && b.charAt(j - 3) == 'c' && b.charAt(j - 2) == 'h' && cb == 's' && ca == 'x') {
                    best = Math.min(best, dp[i - 1][j - 3] + 0.30);
                }

                dp[i][j] = best;
            }
        }
        return dp[m][n];
    }

    private static double multigraph2to1(char p1, char p2, char single, char beforeP1) {
        if (p1 == 's' && p2 == 's' && single == 'ß') return 0.15;
        if (p1 == 'c' && p2 == 'k' && single == 'k') return 0.20;
        if (p1 == 't' && p2 == 'z' && single == 'z') return 0.20;
        if (p1 == 'i' && p2 == 'e' && single == 'i') return 0.20;
        if (isVowel(p1) && p2 == 'h' && single == p1) return 0.20;
        if (p1 == 't' && p2 == 's' && single == 'z') return 0.25;
        if (p1 == 'd' && p2 == 's' && single == 'z') return 0.25;
        if (p1 == 'p' && p2 == 'f' && single == 'f') return 0.25;
        if (p1 == 'p' && p2 == 'h' && single == 'f') return 0.25;
        if (p1 == 't' && p2 == 'h' && single == 't') return 0.25;
        if (p1 == 'd' && p2 == 't' && single == 't') return 0.25;
        if (p1 == 'c' && p2 == 'h' && single == 'g') return (beforeP1 == 'i') ? 0.25 : 0.40;
        if (p1 == 'c' && p2 == 'h' && single == 'h') return 0.30;
        if (p1 == 'c' && p2 == 'h' && single == 'c') return 0.25;
        if (p1 == 'e' && p2 == 'r' && single == 'a') return 0.30;
        if ((p1 == 'k' || p1 == 'g') && p2 == 's' && single == 'x') return 0.30;
        if (isVowel(p1) && p2 == 'r' && single == p1) return 0.45;
        return 10.0;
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

    private static boolean isQwertzNeighbor(char a, char b) {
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

    private static boolean isVowel(char c) {
        return "aeiouäöüy".indexOf(c) >= 0;
    }
}
