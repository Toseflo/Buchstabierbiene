package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Fast, high-signal blind &amp; corpus-wide benchmark suite covering the four auxiliary core
 * subsystems of Buchstabierbiene:
 * <ol>
 *   <li>{@link GermanPhonetics#isPureKeyboardSlip(String, String)} blind mechanical slip vs.
 *       genuine elementary-school spelling error classifier,</li>
 *   <li>{@link FamilyFriendlyFilter} 25,000-word German Scunthorpe false-positive audit +
 *       allowlist scan + obfuscated insult/swear recall &amp; tier separation,</li>
 *   <li>{@link ChatTextHelpers} Caps-Lock, {@link SpellEngine#restoreNaturalCasing}, and
 *       character-flood detection &amp; blind word restoration,</li>
 *   <li>{@link NicknameMemory} / {@link SpellEngine#observeSentMessage} precision on blind
 *       everyday typos vs. recall on synthetic Minecraft player names.</li>
 * </ol>
 */
class AuxiliaryCoreBenchmarksTest {
    private static SpellEngine engine;

    private record SlipSample(String typed, String correct, String category) {}

    /**
     * Transparently documented exclusion list of genuine slurs / profanities / Nazi terms
     * present in the bundled German frequency corpus ({@code de_word_frequency.txt}).
     * Every excluded word actually appearing in the Top 25,000 is verified to trigger the filter.
     */
    private static final Set<String> CORPUS_GENUINE_PROFANITY_EXCLUSIONS = Set.of(
        "hitler", "hitlers", "nazi", "nazis", "neger", "negerin", "negern", "negers",
        "zigeuner", "zigeunerin", "zigeunern", "zigeuners",
        "scheiße", "scheisse", "arsch", "arschloch", "arschlöcher",
        "ficken", "fick", "hure", "huren", "hurensohn", "nutte", "nutten",
        "fotze", "wichser", "bastard", "schlampe", "schlampen", "kacke", "pisse",
        "spast", "spasti", "mongo", "schwuchtel", "kanake", "missgeburt",
        "fuck", "shit", "bitch", "asshole", "whore", "slut"
    );

    @BeforeAll
    static void initEngine() {
        engine = SharedTestEngine.get();
        assertTrue(engine.isReady(), "SharedTestEngine must be ready");
    }

    @BeforeEach
    void resetBefore() {
        SharedTestEngine.resetDefault(engine);
    }

    @AfterEach
    void resetAfter() {
        SharedTestEngine.resetDefault(engine);
    }

    // =========================================================================
    // A. Keyboard-Slip vs. Elementary-School Spelling-Error Blind Benchmark
    // =========================================================================

    @Test
    void keyboardSlipClassifierBlindBenchmark() throws IOException {
        List<String> rawWords = SharedTestEngine.loadFrequencyWords(15_000);
        List<String> cleanWords = new ArrayList<>(rawWords.size());
        for (String w : rawWords) {
            if (w.length() >= 4 && isLowerGermanAlpha(w)) {
                cleanWords.add(w);
            }
        }
        Random rng = new Random(20260502L);

        // ---- 1,000 genuine mechanical keyboard slips (4 x 250) ----
        List<SlipSample> slips = new ArrayList<>(1_000);

        // 1) 250 adjacent transpositions (excluding ei<->ie and eu<->ue)
        int attempts = 0;
        while (slips.size() < 250 && attempts++ < 20_000) {
            String w = cleanWords.get(rng.nextInt(cleanWords.size()));
            int idx = rng.nextInt(w.length() - 1);
            char a = w.charAt(idx);
            char b = w.charAt(idx + 1);
            if (a == b) continue;
            if ((a == 'e' && b == 'i') || (a == 'i' && b == 'e')) continue;
            if ((a == 'e' && b == 'u') || (a == 'u' && b == 'e')) continue;
            String typed = w.substring(0, idx) + b + a + w.substring(idx + 2);
            slips.add(new SlipSample(typed, w, "Slip: Dreher (o. ei/eu)"));
        }
        assertEquals(250, slips.size(), "Must generate 250 transposition slips");

        // 2) 250 pure non-phonetic QWERTZ neighbor substitutions (cost == 0.72)
        String qwertzAlphabet = "abcdefghijklmnopqrstuvwxyzäöü";
        attempts = 0;
        while (slips.size() < 500 && attempts++ < 30_000) {
            String w = cleanWords.get(rng.nextInt(cleanWords.size()));
            int idx = rng.nextInt(w.length());
            char orig = w.charAt(idx);
            List<Character> neighbors = new ArrayList<>(6);
            for (int k = 0; k < qwertzAlphabet.length(); k++) {
                char cand = qwertzAlphabet.charAt(k);
                if (cand != orig
                        && GermanPhonetics.isQwertzNeighbor(cand, orig)
                        && !isPhoneticSubstitutionPair(cand, orig)) {
                    neighbors.add(cand);
                }
            }
            if (neighbors.isEmpty()) continue;
            char rep = neighbors.get(rng.nextInt(neighbors.size()));
            String typed = w.substring(0, idx) + rep + w.substring(idx + 1);
            slips.add(new SlipSample(typed, w, "Slip: QWERTZ-Nachbar"));
        }
        assertEquals(500, slips.size(), "Must generate 250 pure QWERTZ substitution slips");

        // 3) 250 fat-finger neighbor insertions (no doubled letter, no silent h, no ck/tz)
        attempts = 0;
        while (slips.size() < 750 && attempts++ < 40_000) {
            String w = cleanWords.get(rng.nextInt(cleanWords.size()));
            int pos = rng.nextInt(w.length() + 1);
            char left = pos > 0 ? w.charAt(pos - 1) : 0;
            char right = pos < w.length() ? w.charAt(pos) : 0;
            List<Character> fatFinger = new ArrayList<>(8);
            for (int k = 0; k < qwertzAlphabet.length(); k++) {
                char extra = qwertzAlphabet.charAt(k);
                if (extra == left || extra == right) continue;
                if (extra == 'h' && left != 0 && isGermanVowel(left)) continue;
                if (extra == 'c' && right == 'k') continue;
                if (extra == 't' && right == 'z') continue;
                boolean adjLeft = left != 0
                    && GermanPhonetics.isQwertzNeighbor(extra, left)
                    && !isPhoneticSubstitutionPair(extra, left);
                boolean adjRight = right != 0
                    && GermanPhonetics.isQwertzNeighbor(extra, right)
                    && !isPhoneticSubstitutionPair(extra, right);
                if (adjLeft || adjRight) {
                    fatFinger.add(extra);
                }
            }
            if (fatFinger.isEmpty()) continue;
            char extra = fatFinger.get(rng.nextInt(fatFinger.size()));
            String typed = w.substring(0, pos) + extra + w.substring(pos);
            slips.add(new SlipSample(typed, w, "Slip: Fat-Finger"));
        }
        assertEquals(750, slips.size(), "Must generate 250 fat-finger insertion slips");

        // 4) 250 1-character space-boundary shifts across two words
        attempts = 0;
        while (slips.size() < 1_000 && attempts++ < 10_000) {
            String w1 = cleanWords.get(rng.nextInt(cleanWords.size()));
            String w2 = cleanWords.get(rng.nextInt(cleanWords.size()));
            if (w1.length() < 3 || w2.length() < 3) continue;
            String correct = w1 + " " + w2;
            String typed = rng.nextBoolean()
                ? w1.substring(0, w1.length() - 1) + " " + w1.charAt(w1.length() - 1) + w2
                : w1 + w2.charAt(0) + " " + w2.substring(1);
            slips.add(new SlipSample(typed, correct, "Slip: Space-Shift"));
        }
        assertEquals(1_000, slips.size(), "Must generate 250 space-shift slips");

        // ---- 1,200+ genuine elementary-school spelling errors (all 13 subtypes x 100 = 1,300) ----
        List<SlipSample> spellingErrors = new ArrayList<>(1_300);

        // 1) ie <-> i (50x ie->i, 50x i->ie avoiding coincidental QWERTZ e-right-neighbor wrds)
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: ie <-> i", w -> {
            int idx = w.indexOf("ie");
            if (idx < 0 || (idx > 0 && w.charAt(idx - 1) == 'e')) return null;
            return w.substring(0, idx) + "i" + w.substring(idx + 2);
        });
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: ie <-> i", w -> {
            for (int i = 0; i < w.length(); i++) {
                if (w.charAt(i) == 'i') {
                    char prev = i > 0 ? w.charAt(i - 1) : 0;
                    char next = i + 1 < w.length() ? w.charAt(i + 1) : 0;
                    if (prev != 'e' && prev != 'a' && prev != 'i'
                            && next != 'e' && next != 'i' && "wrds".indexOf(next) < 0) {
                        return w.substring(0, i + 1) + "e" + w.substring(i + 1);
                    }
                }
            }
            return null;
        });

        // 2) ei <-> ie
        addSpellingSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: ei <-> ie", w -> {
            int ei = w.indexOf("ei");
            int ie = w.indexOf("ie");
            if (ei >= 0 && (ie < 0 || rng.nextBoolean())) {
                return w.substring(0, ei) + "ie" + w.substring(ei + 2);
            }
            if (ie >= 0) {
                return w.substring(0, ie) + "ei" + w.substring(ie + 2);
            }
            return null;
        });

        // 3) eu <-> äu
        addSpellingSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: eu <-> äu", w -> {
            int eu = w.indexOf("eu");
            int aeu = w.indexOf("äu");
            if (eu >= 0) return w.substring(0, eu) + "äu" + w.substring(eu + 2);
            if (aeu >= 0) return w.substring(0, aeu) + "eu" + w.substring(aeu + 2);
            return null;
        });

        // 4) eu <-> ue
        addSpellingSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: eu <-> ue", w -> {
            int eu = w.indexOf("eu");
            if (eu >= 0) return w.substring(0, eu) + "ue" + w.substring(eu + 2);
            int ue = w.indexOf("ue");
            if (ue >= 0) return w.substring(0, ue) + "eu" + w.substring(ue + 2);
            return null;
        });

        // 5) f <-> v
        addCharSwapSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: f <-> v", 'f', 'v');
        // 6) b <-> p
        addCharSwapSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: b <-> p", 'b', 'p');
        // 7) d <-> t
        addCharSwapSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: d <-> t", 'd', 't');
        // 8) g <-> k
        addCharSwapSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: g <-> k", 'g', 'k');
        // 9) s <-> ß
        addCharSwapSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: s <-> ß", 'ß', 's');

        // 10) Fehlender Umlaut ä/ö/ü -> a/o/u
        addSpellingSubtype(spellingErrors, cleanWords, rng, 100, "Fehler: Umlaut ä/ö/ü", w -> {
            for (int i = 0; i < w.length(); i++) {
                char c = w.charAt(i);
                if (c == 'ä') return w.substring(0, i) + 'a' + w.substring(i + 1);
                if (c == 'ö') return w.substring(0, i) + 'o' + w.substring(i + 1);
                if (c == 'ü') return w.substring(0, i) + 'u' + w.substring(i + 1);
            }
            return null;
        });

        // 11) Doppelkonsonant-Fehler (50x Vereinfachung ll->l, 50x Verdoppelung l->ll)
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: Doppelkonsonant", w -> {
            for (int i = 0; i < w.length() - 1; i++) {
                char c = w.charAt(i);
                if (c == w.charAt(i + 1) && "bcdfgklmnprst".indexOf(c) >= 0) {
                    return w.substring(0, i) + w.substring(i + 1);
                }
            }
            return null;
        });
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: Doppelkonsonant", w -> {
            for (int i = 1; i < w.length() - 1; i++) {
                char c = w.charAt(i);
                if ("klmnprstf".indexOf(c) >= 0 && w.charAt(i - 1) != c && w.charAt(i + 1) != c) {
                    return w.substring(0, i) + c + c + w.substring(i + 1);
                }
            }
            return null;
        });

        // 12) ck / tz Hyperkorrektur (50x k->ck, 50x z->tz)
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: ck/tz-Hyperkorr.", w -> {
            for (int i = 1; i < w.length(); i++) {
                if (w.charAt(i) == 'k' && w.charAt(i - 1) != 'c') {
                    return w.substring(0, i) + "ck" + w.substring(i + 1);
                }
            }
            return null;
        });
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: ck/tz-Hyperkorr.", w -> {
            for (int i = 1; i < w.length(); i++) {
                if (w.charAt(i) == 'z' && w.charAt(i - 1) != 't') {
                    return w.substring(0, i) + "tz" + w.substring(i + 1);
                }
            }
            return null;
        });

        // 13) Dehnungs-h-Fehler (50x Weglassung Vh->V, 50x Einfügung V->Vh)
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: Dehnungs-h", w -> {
            for (int i = 1; i < w.length(); i++) {
                if (w.charAt(i) == 'h' && isGermanVowel(w.charAt(i - 1))) {
                    return w.substring(0, i) + w.substring(i + 1);
                }
            }
            return null;
        });
        addSpellingSubtype(spellingErrors, cleanWords, rng, 50, "Fehler: Dehnungs-h", w -> {
            for (int i = 0; i < w.length() - 1; i++) {
                if (isGermanVowel(w.charAt(i)) && w.charAt(i + 1) != 'h') {
                    return w.substring(0, i + 1) + 'h' + w.substring(i + 1);
                }
            }
            return null;
        });

        assertTrue(spellingErrors.size() >= 1_200, "Must evaluate at least 1,200 spelling errors");

        // Evaluate classifier and aggregate per-category stats
        Map<String, int[]> perCat = new LinkedHashMap<>();
        int tp = 0, fn = 0, fp = 0, tn = 0;
        List<String> fpExamples = new ArrayList<>();

        for (SlipSample s : slips) {
            boolean pred = GermanPhonetics.isPureKeyboardSlip(s.typed, s.correct);
            int[] c = perCat.computeIfAbsent(s.category, k -> new int[2]);
            c[0]++;
            if (pred) {
                tp++;
                c[1]++;
            } else {
                fn++;
            }
        }
        for (SlipSample s : spellingErrors) {
            boolean pred = GermanPhonetics.isPureKeyboardSlip(s.typed, s.correct);
            int[] c = perCat.computeIfAbsent(s.category, k -> new int[2]);
            c[0]++;
            if (pred) {
                fp++;
                c[1]++;
                if (fpExamples.size() < 15) {
                    fpExamples.add(s.category + ": " + s.typed + " -> " + s.correct);
                }
            } else {
                tn++;
            }
        }

        double recall = (double) tp / (tp + fn);
        double precision = (tp + fp) == 0 ? 0.0 : (double) tp / (tp + fp);
        double fpr = (double) fp / (fp + tn);

        String sep = "+--------------------------+-------+---------+----------+";
        System.out.println();
        System.out.println("=== BENCHMARK A: KEYBOARD-SLIP-KLASSIFIKATOR (BLIND, TOP-15K) ===");
        System.out.println(sep);
        System.out.printf(Locale.US, "| %-24s | %5s | %7s | %8s |%n", "Kategorie", "N", "Slip=T", "Rate");
        System.out.println(sep);
        for (var e : perCat.entrySet()) {
            int n = e.getValue()[0];
            int pos = e.getValue()[1];
            System.out.printf(Locale.US, "| %-24s | %5d | %7d | %7.2f%% |%n",
                e.getKey(), n, pos, (100.0 * pos) / n);
        }
        System.out.println(sep);
        System.out.printf(Locale.US,
            "Gesamt: TP=%d FN=%d FP=%d TN=%d | Recall=%.2f%% | Precision=%.2f%% | FPR=%.2f%%%n",
            tp, fn, fp, tn, recall * 100.0, precision * 100.0, fpr * 100.0);

        assertEquals(0, fp, () -> "FPR auf echten Rechtschreibfehlern muss 0,0 % sein! Beispiele: " + fpExamples);
        assertEquals(1.0, precision, 1e-9, "Precision auf Flüchtigkeitsfehlern muss 100,0 % sein");
        assertTrue(recall >= 0.95, () -> String.format(Locale.US, "Recall %.2f%% < 95.0%%", recall * 100.0));
    }

    // =========================================================================
    // B. FamilyFriendlyFilter 25k Scunthorpe Audit + Obfuscation Benchmark
    // =========================================================================

    @Test
    void familyFriendlyFilter25kScunthorpeAndObfuscationBenchmark() throws IOException {
        List<String> top25k = SharedTestEngine.loadFrequencyWords(25_000);
        assertEquals(25_000, top25k.size(), "Must load all 25,000 top German words");

        int corpusExcludedCount = 0;
        int corpusBenignScanned = 0;
        List<String> corpusFalsePositives = new ArrayList<>();
        List<String> excludedFoundInCorpus = new ArrayList<>();

        for (String w : top25k) {
            String low = w.toLowerCase(Locale.GERMAN);
            if (CORPUS_GENUINE_PROFANITY_EXCLUSIONS.contains(low)) {
                corpusExcludedCount++;
                excludedFoundInCorpus.add(low);
                assertTrue(FamilyFriendlyFilter.check(w, FamilyFriendlyFilter.FilterMode.ALL).isPresent(),
                    () -> "Excluded corpus word must actually be a genuine filter hit: " + w);
                continue;
            }
            corpusBenignScanned++;
            var hit = FamilyFriendlyFilter.check(w, FamilyFriendlyFilter.FilterMode.ALL);
            if (hit.isPresent()) {
                corpusFalsePositives.add(w + " [" + hit.get().category() + "]");
            }
        }

        // Load and scan ALL modular allowlist words
        WordLists lists = WordLists.load(rel -> {
            Path p = SharedTestEngine.ASSETS_ROOT.resolve(rel);
            try {
                return Files.exists(p) ? Files.newInputStream(p) : null;
            } catch (IOException e) {
                return null;
            }
        });
        assertFalse(lists.allowlist.isEmpty(), "Allowlist must be loaded");

        List<String> allowlistFalsePositives = new ArrayList<>();
        for (String w : lists.allowlist) {
            var hit = FamilyFriendlyFilter.check(w, FamilyFriendlyFilter.FilterMode.ALL);
            if (hit.isPresent()) {
                allowlistFalsePositives.add(w + " [" + hit.get().category() + "]");
            }
        }

        // Classic Scunthorpe & benign-veto stress words (incl. "Fugger", "Kaktus", "Kakao", "Maulwurf")
        List<String> scunthorpeStress = List.of(
            "Fugger", "Kaktus", "Kakao", "Maulwurf", "Fiktion", "fiktiv", "Viktor", "Viktoria",
            "Nuten", "Schied", "sit", "barsch", "Wick", "wicks", "schlampig", "Mongolei",
            "Hurra", "fozil", "titen", "fickle", "dick", "Assistent", "Klasse", "Kassette",
            "Passwort", "Scunthorpe", "Arsenal", "Cocktail", "Wixsite", "nazional"
        );
        List<String> scunthorpeFps = new ArrayList<>();
        for (String w : scunthorpeStress) {
            if (FamilyFriendlyFilter.check(w, FamilyFriendlyFilter.FilterMode.ALL).isPresent()) {
                scunthorpeFps.add(w);
            }
        }

        // 54 obfuscated insults (34) and general swears (20): leetspeak, stretching, phonetic kid spellings
        List<String> obfuscatedInsults = List.of(
            "f1ck dich", "f4ck you", "fiiick dich", "fik dich", "figg dich", "fck you",
            "arschl0ch", "arschlooooch", "arschloc", "ashloch", "ashloc", "arschloecher",
            "hurenzon", "hurenshon", "hurrensohn", "huensohn", "hurnsohn",
            "f0tze", "fodze", "w1chser", "w1xer", "wixxer",
            "schlambe", "folidiot", "volidiot", "misgeburt", "missgeburd",
            "kanacke", "b1tch", "n1gga", "h0re", "du idioooot", "verpiiiss dich", "k1ll yourself"
        );
        List<String> obfuscatedSwears = List.of(
            "f4ck", "fuuuuck", "fuking", "sh1t", "shiiiit", "schit", "shity",
            "scheisssse", "scheise", "schaise", "fiken", "figgen", "f1cken",
            "verf1ckt", "ferfikt", "kake", "kaaaacke", "aaarsch", "wtttf", "bullsh1t"
        );

        int insultCaughtAll = 0;
        int insultCaughtInsultsOnly = 0;
        int insultLeakedOff = 0;
        List<String> missedInsults = new ArrayList<>();
        for (String s : obfuscatedInsults) {
            var allHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.ALL);
            var insHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.INSULTS_ONLY);
            var offHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.OFF);
            if (allHit.isPresent() && allHit.get().category() == FamilyFriendlyFilter.Category.INSULT) {
                insultCaughtAll++;
            } else {
                missedInsults.add(s);
            }
            if (insHit.isPresent() && insHit.get().category() == FamilyFriendlyFilter.Category.INSULT) {
                insultCaughtInsultsOnly++;
            }
            if (offHit.isPresent()) {
                insultLeakedOff++;
            }
        }

        int swearCaughtAll = 0;
        int swearAllowedInInsultsOnly = 0;
        int swearLeakedOff = 0;
        List<String> missedSwears = new ArrayList<>();
        List<String> tierLeakSwears = new ArrayList<>();
        for (String s : obfuscatedSwears) {
            var allHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.ALL);
            var insHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.INSULTS_ONLY);
            var offHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.OFF);
            if (allHit.isPresent() && allHit.get().category() == FamilyFriendlyFilter.Category.SWEAR) {
                swearCaughtAll++;
            } else {
                missedSwears.add(s);
            }
            if (insHit.isEmpty()) {
                swearAllowedInInsultsOnly++;
            } else {
                tierLeakSwears.add(s);
            }
            if (offHit.isPresent()) {
                swearLeakedOff++;
            }
        }

        int totalObfuscated = obfuscatedInsults.size() + obfuscatedSwears.size();
        int totalCaughtAll = insultCaughtAll + swearCaughtAll;
        double obfuscatedRecall = (double) totalCaughtAll / totalObfuscated;
        double corpusFpr = (double) corpusFalsePositives.size() / corpusBenignScanned;
        double allowFpr = (double) allowlistFalsePositives.size() / lists.allowlist.size();
        double tierSeparation = (double) (insultCaughtInsultsOnly + swearAllowedInInsultsOnly) / totalObfuscated;

        String sep = "+----------------------------------+--------+--------+----------+";
        System.out.println();
        System.out.println("=== BENCHMARK B: FAMILY-FRIENDLY-FILTER (25K SCUNTHORPE + OBFUSKATION) ===");
        System.out.println(sep);
        System.out.printf(Locale.US, "| %-32s | %6s | %6s | %8s |%n", "Prüfbereich", "Geprüft", "Treffer", "Quote");
        System.out.println(sep);
        System.out.printf(Locale.US, "| %-32s | %6d | %6d | %7.2f%% |%n",
            "Top-25k Korpus (exkl. " + corpusExcludedCount + " echte)", corpusBenignScanned, corpusFalsePositives.size(), corpusFpr * 100.0);
        System.out.printf(Locale.US, "| %-32s | %6d | %6d | %7.2f%% |%n",
            "Allowlist komplett", lists.allowlist.size(), allowlistFalsePositives.size(), allowFpr * 100.0);
        System.out.printf(Locale.US, "| %-32s | %6d | %6d | %7.2f%% |%n",
            "Scunthorpe-Stresswörter", scunthorpeStress.size(), scunthorpeFps.size(), (100.0 * scunthorpeFps.size()) / scunthorpeStress.size());
        System.out.printf(Locale.US, "| %-32s | %6d | %6d | %7.2f%% |%n",
            "Obfuskierte Beleidigungen (ALL)", obfuscatedInsults.size(), insultCaughtAll, (100.0 * insultCaughtAll) / obfuscatedInsults.size());
        System.out.printf(Locale.US, "| %-32s | %6d | %6d | %7.2f%% |%n",
            "Obfuskierte Flüche (ALL)", obfuscatedSwears.size(), swearCaughtAll, (100.0 * swearCaughtAll) / obfuscatedSwears.size());
        System.out.printf(Locale.US, "| %-32s | %6d | %6d | %7.2f%% |%n",
            "Stufen-Trennung INSULTS_ONLY/ALL", totalObfuscated, insultCaughtInsultsOnly + swearAllowedInInsultsOnly, tierSeparation * 100.0);
        System.out.println(sep);
        System.out.println("Dokumentierte Korpus-Ausschlüsse in Top-25k (" + corpusExcludedCount + "): " + excludedFoundInCorpus);

        assertTrue(corpusFalsePositives.isEmpty(),
            () -> "Scunthorpe-FPR auf Top-25k muss 0,0 % sein! FPs: " + corpusFalsePositives);
        assertTrue(allowlistFalsePositives.isEmpty(),
            () -> "Scunthorpe-FPR auf Allowlist muss 0,0 % sein! FPs: " + allowlistFalsePositives);
        assertTrue(scunthorpeFps.isEmpty(),
            () -> "Scunthorpe-Stresswörter dürfen keine FPs liefern! FPs: " + scunthorpeFps);
        assertTrue(obfuscatedRecall >= 0.92,
            () -> String.format(Locale.US, "Obfuskations-Recall %.2f%% < 92.0%% (missed insults=%s, swears=%s)",
                obfuscatedRecall * 100.0, missedInsults, missedSwears));
        assertEquals(obfuscatedInsults.size(), insultCaughtInsultsOnly,
            () -> "Alle Beleidigungen müssen auch in INSULTS_ONLY erkannt werden! Missed: " + missedInsults);
        assertEquals(obfuscatedSwears.size(), swearAllowedInInsultsOnly,
            () -> "Allgemeine Flüche dürfen in INSULTS_ONLY nicht triggern! Leaks: " + tierLeakSwears);
        assertEquals(0, insultLeakedOff + swearLeakedOff, "FilterMode.OFF muss 0 Treffer liefern");
    }

    // =========================================================================
    // C. ChatTextHelpers: Caps-Lock, restoreNaturalCasing & Character Flood
    // =========================================================================

    @Test
    void chatHelpersCapsLockCasingAndFloodBenchmark() throws IOException {
        List<String> onlinePlayers = List.of("AlexCraft99", "MilaQueen", "BenPVP", "LunaFox");

        // ---- C1. Caps-Lock: 30 true Caps-Lock vs. 40 normal messages ----
        List<String> trueCapsLock = List.of(
            "HALLO ZUSAMMEN ICH BAUE EIN HAUS",
            "WO SEID IHR ALLE GERADE?",
            "ICH BRAUCHE NOCH HOLZ UND EISEN!",
            "KANN MIR JEMAND KURZ HELFEN?",
            "KOMMT MAL ALLE SCHNELL ZUM SPAWN",
            "WARTE BITTE KURZ AUF MICH",
            "EIN CREEPER HAT MEIN HAUS GESPRENGT",
            "ICH BIN GLEICH WIEDER ZURÜCK",
            "HABT IHR NOCH ETWAS BROT ÜBRIG?",
            "DAS SIEHT WIRKLICH MEGA COOL AUS",
            "WIR TREFFEN UNS AM LEUCHTTURM",
            "MEINE SPITZHACKE IST GERADE KAPUTT",
            "ICH HABE ZWÖLF DIAMANTEN GEFUNDEN!",
            "WER WILL EINE RUNDE BEDWARS SPIELEN?",
            "SCHAUT MAL OBEN AUF DEM BERG",
            "ICH GEHE SCHNELL IN DIE HÖHLE",
            "VERGISS NICHT DEINE RÜSTUNG ANZUZIEHEN",
            "DAS NETHERPORTAL IST JETZT FERTIG",
            "WIR BAUEN EINE RIESIGE BURG",
            "GUTE NACHT AN ALLE SPIELER HIER",
            "/g KOMMT ALLE ZUR NEUEN FARM!",
            "/msg Alex ICH BIN AM MARKTPLATZ",
            "hALLO ICH HABE CAPS LOCK AN",
            "wIR GEHEN JETZT ZUSAMMEN LOS!",
            "ICH SUCHE NOCH EIN PAAR FACKELN",
            "DER ENDERDRACHE IST ENDLICH BESIEGT",
            "MEIN HUND SITZT VOR DER TÜR",
            "KÖNNEN WIR MORGEN WEITER BAUEN?",
            "VIELEN DANK FÜR DIE TOLLE HILFE",
            "ALLES KLAR ICH BRINGE STEINE MIT"
        );
        assertEquals(30, trueCapsLock.size());

        List<String> normalNotCaps = List.of(
            "Hallo zusammen, ich baue ein Haus",
            "Wo seid ihr alle gerade?",
            "Ich brauche noch Holz und Eisen!",
            "Kann mir jemand kurz helfen?",
            "GG WP AFK BRB",
            "PVP TNT XP NPC",
            "OMG LOL XD GG",
            "OK HI BRB CU",
            "GLHF GG WP EZ",
            "FPS PC TV WLAN",
            "VIP SMP MLG OP",
            "Hi ALEXCRAFT99",
            "Danke ALEX!",
            "Komm MILAQUEEN",
            "Hallo BENPVP und LUNAFOX",
            "GG ALEXCRAFT99 WP!",
            "Hi ALEX, bist du AFK?",
            "TNT und PVP sind hier aus",
            "Ich habe gute FPS am PC",
            "Mein WLAN ist gerade langsam",
            "/TP ALEX",
            "/GAMEMODE CREATIVE",
            "/GIVE ALEX DIAMOND",
            "/TIME SET DAY",
            "/WARP SPAWN",
            "/PLOT HOME",
            "JA!",
            "NEIN!",
            "HILFE!",
            "COOL!",
            "SUPER!",
            "DANKE!",
            "Schau mal https://EXAMPLE.COM/ABCDEFGH",
            "Link www.MINECRAFT.NET/DOWNLOADS",
            "<color:#FF00FF>Hallo</color> Welt",
            "xaero-waypoint:BASE:B:100:64:200:0:false:0:Internal",
            "Ich baue ein Baumhaus mit TNT im SMP",
            "Wer hat noch XP für den Zaubertisch?",
            "Bei uns gibt es einen neuen NPC am Spawn",
            "Bis morgen dann, GLHF und GG!"
        );
        assertEquals(40, normalNotCaps.size());

        int capsTp = 0;
        List<String> capsFnList = new ArrayList<>();
        for (String s : trueCapsLock) {
            if (ChatTextHelpers.isAccidentalCapsLock(s, onlinePlayers)) capsTp++;
            else capsFnList.add(s);
        }
        int capsFp = 0;
        List<String> capsFpList = new ArrayList<>();
        for (String s : normalNotCaps) {
            if (ChatTextHelpers.isAccidentalCapsLock(s, onlinePlayers)) {
                capsFp++;
                capsFpList.add(s);
            }
        }

        // ---- C2. restoreNaturalCasing: 30 realistic German + Minecraft sentences ----
        record CasingCase(String upper, String expected) {}
        List<CasingCase> casingCases = List.of(
            new CasingCase("ICH SCHREIBE IN GROẞBUCHSTABEN UND BAUE EIN BAUMHAUS MIT HOLZ UND TNT IM NETHERPORTAL FÜR ALEX!",
                "Ich schreibe in Großbuchstaben und baue ein Baumhaus mit Holz und TNT im Netherportal für Alex!"),
            new CasingCase("DU BIST COOL :) UND NETT",
                "Du bist cool :) und nett"),
            new CasingCase("UM 14:30 BIN ICH WIEDER IM DORF",
                "Um 14:30 bin ich wieder im Dorf"),
            new CasingCase("HALLO ALEXCRAFT99! KOMMST DU ZUM SPAWN?",
                "Hallo AlexCraft99! Kommst du zum Spawn?"),
            new CasingCase("MILA HAT EIN NEUES DIAMANTSCHWERT UND EINE SPITZHACKE",
                "Mila hat ein neues Diamantschwert und eine Spitzhacke"),
            new CasingCase("ICH BIN KURZ AFK UND KOMME GLEICH ZURÜCK",
                "Ich bin kurz AFK und komme gleich zurück"),
            new CasingCase("WIR SPIELEN HEUTE PVP UND PVE AUF DEM SMP",
                "Wir spielen heute PVP und PVE auf dem SMP"),
            new CasingCase("DER NPC AM MARKT VERKAUFT HOLZ UND WOLLE",
                "Der NPC am Markt verkauft Holz und Wolle"),
            new CasingCase("ICH HABE GENUG XP FÜR DIE RÜSTUNG",
                "Ich habe genug XP für die Rüstung"),
            new CasingCase("MEIN PC HAT HEUTE SUPER FPS UND SCHNELLES WLAN",
                "Mein PC hat heute super FPS und schnelles WLAN"),
            new CasingCase("IN DER HÖHLE HABE ICH VIEL EISEN UND DIAMANTEN GEFUNDEN",
                "In der Höhle habe ich viel Eisen und Diamanten gefunden"),
            new CasingCase("WIR BAUEN EINE GROẞE BURG IM WALD",
                "Wir bauen eine große Burg im Wald"),
            new CasingCase("DAS LAGERFEUER BRENNT VOR DER BRÜCKE AM FLUSS",
                "Das Lagerfeuer brennt vor der Brücke am Fluss"),
            new CasingCase("ICH BRAUCHE NOCH FACKELN UND EINE SCHAUFEL",
                "Ich brauche noch Fackeln und eine Schaufel"),
            new CasingCase("MEIN HUND UND MEINE KATZE SITZEN IM GARTEN",
                "Mein Hund und meine Katze sitzen im Garten"),
            new CasingCase("WIR GEHEN UM 18:00 IN DIE STADT",
                "Wir gehen um 18:00 in die Stadt"),
            new CasingCase("VIEL SPAẞ IM GARTEN! BIS MORGEN IN DER SCHULE!",
                "Viel Spaß im Garten! Bis morgen in der Schule!"),
            new CasingCase("DER DRACHE FLIEGT ÜBER DIE INSEL UND DEN TURM",
                "Der Drache fliegt über die Insel und den Turm"),
            new CasingCase("GIB MIR BITTE BESCHEID WENN DU ZEIT HAST",
                "Gib mir bitte Bescheid wenn du Zeit hast"),
            new CasingCase("DIE BETTEN STEHEN OBEN IM HAUS AN DER WAND",
                "Die Betten stehen oben im Haus an der Wand"),
            new CasingCase("ICH HABE KEINE ANGST VOR DER NACHT IM KELLER",
                "Ich habe keine Angst vor der Nacht im Keller"),
            new CasingCase("UNSER FREUND BRINGT BROT UND WASSER MIT",
                "Unser Freund bringt Brot und Wasser mit"),
            new CasingCase("DIE DORFBEWOHNER WOHNEN NEBEN DER STRAẞE",
                "Die Dorfbewohner wohnen neben der Straße"),
            new CasingCase("WIR WERFEN EINEN SCHNEEBALL ÜBER DEN PLATZ",
                "Wir werfen einen Schneeball über den Platz"),
            new CasingCase("ICH LEGTE DAS SCHWERT IN DIE KISTE AUF DEN TISCH",
                "Ich legte das Schwert in die Kiste auf den Tisch"),
            new CasingCase("EIN VIP HAT EINEN COOLEN MLG GESCHAFFT :D UND GEWONNEN",
                "Ein VIP hat einen coolen MLG geschafft :D und gewonnen"),
            new CasingCase("DAS FEUER LEUCHTET IN DER GANZEN WELT",
                "Das Feuer leuchtet in der ganzen Welt"),
            new CasingCase("MEIN PFERD STEHT HINTER DEM BLOCK AM TOR",
                "Mein Pferd steht hinter dem Block am Tor"),
            new CasingCase("SEIT DREI TAGEN UND VIELEN STUNDEN BAUEN WIR HIER",
                "Seit drei Tagen und vielen Stunden bauen wir hier"),
            new CasingCase("ICH SCHAUE TV ODER SPIELE MC MIT ALEX UND MILA",
                "Ich schaue TV oder spiele MC mit Alex und Mila")
        );
        assertEquals(30, casingCases.size());

        int totalCasingWords = 0;
        int matchedCasingWords = 0;
        List<String> casingDiffs = new ArrayList<>();
        for (CasingCase cc : casingCases) {
            String actual = engine.restoreNaturalCasing(cc.upper, onlinePlayers);
            String[] expToks = cc.expected.split("\\s+");
            String[] actToks = actual.split("\\s+");
            assertEquals(expToks.length, actToks.length, "Token count mismatch for: " + actual);
            for (int i = 0; i < expToks.length; i++) {
                totalCasingWords++;
                if (expToks[i].equals(actToks[i])) {
                    matchedCasingWords++;
                } else if (casingDiffs.size() < 15) {
                    casingDiffs.add(expToks[i] + " != " + actToks[i]);
                }
            }
        }
        double casingWordAccuracy = (double) matchedCasingWords / totalCasingWords;

        // ---- C3. Character Flood: 40 normal (FPR = 0%) + 100 blind flooded words ----
        List<String> normalNotFlood = List.of(
            "Ich habe 1000000 Blöcke gesammelt",
            "Koordinaten x 1000 z 2000",
            "Mein Kontostand ist 9999999 Münzen",
            "Warte mal kurz...",
            "Hmm... ich überlege noch...",
            "Okay... dann gehen wir los...",
            "Farbe #000000 oder #111111",
            "https://example.com/aaaaaaaaaaaa",
            "www.minecraft-server.de/ooooooooo",
            "<color:#000000>Hallo</color> Welt",
            "xaero-waypoint:Farm:F:100000:64:200000:0:false:0:Internal",
            "Soooo cool und jaaa mega!!!",
            "Jaaa! Das klappt bestimmt!",
            "Soooo ein schönes Baumhaus!",
            "Okaaay ich komme gleich!",
            "Neee ich habe kein Eisen mehr",
            "Hiii zusammen, wie geht es euch?",
            "Byeee bis morgen nach der Schule!",
            "Hallooo Leute!",
            "Bittee gib mir kurz eine Schaufel",
            "Haha das war echt witzig",
            "Hahaha guter Trick!",
            "Hahahaha das war knapp!",
            "Schifffahrt und Brennnessel sind deutsche Wörter",
            "Die Betttuch und Sauerstoffflasche Wörter",
            "/tp aaaaaaaaaa",
            "/warp bbbbbbbbbb",
            "123456789000000",
            "Seed 00000000001",
            "Port 25565 oder 10000",
            "Ich brauche 640000 Holz",
            "X 10000 Y 64 Z 20000",
            "Das kostet 500000 Taler",
            "Naaa gut, dann bauen wir weiter",
            "Ohhh das habe ich nicht gesehen",
            "Wooww sieht super aus!!",
            "Komm mal her!! Bitte!!",
            "Wie geht das??",
            "Gute Nacht zusammen :)",
            "Alles klar, bis später!"
        );
        assertEquals(40, normalNotFlood.size());

        int floodFp = 0;
        List<String> floodFpList = new ArrayList<>();
        for (String s : normalNotFlood) {
            if (ChatTextHelpers.isCharacterFlood(s)) {
                floodFp++;
                floodFpList.add(s);
            }
        }

        // 100 blind flooded everyday words (Random(20260505L))
        List<String> top2k = SharedTestEngine.loadFrequencyWords(2_000);
        List<String> everydayPool = new ArrayList<>();
        for (String w : top2k) {
            if (w.length() >= 4 && w.length() <= 10
                    && isLowerNoEszett(w)
                    && !hasTripleLetter(w)
                    && engine.isAccepted(w, Set.of())) {
                everydayPool.add(w);
            }
        }
        Random rng = new Random(20260505L);
        Collections.shuffle(everydayPool, rng);
        List<String> floodTargets = everydayPool.subList(0, 100);

        int floodDetected = 0;
        int floodExactRestored = 0;
        List<String> missedRestores = new ArrayList<>();
        for (String orig : floodTargets) {
            String flooded = floodWord(orig, rng);
            if (ChatTextHelpers.isCharacterFlood(flooded)) {
                floodDetected++;
            }
            String restored = ChatTextHelpers.shortenCharacterFlood(flooded, engine);
            if (restored.equalsIgnoreCase(orig)) {
                floodExactRestored++;
            } else if (missedRestores.size() < 15) {
                missedRestores.add(orig + " -> " + flooded + " -> " + restored);
            }
        }

        double capsRecall = (double) capsTp / trueCapsLock.size();
        double capsFpr = (double) capsFp / normalNotCaps.size();
        double floodFpr = (double) floodFp / normalNotFlood.size();
        double floodRecall = (double) floodDetected / floodTargets.size();
        double floodRestoreAcc = (double) floodExactRestored / floodTargets.size();

        String sep = "+----------------------------------+-------+---------+----------+";
        System.out.println();
        System.out.println("=== BENCHMARK C: CHAT-HELPER (CAPS-LOCK, CASING, ZEICHENFLUT) ===");
        System.out.println(sep);
        System.out.printf(Locale.US, "| %-32s | %5s | %7s | %8s |%n", "Teil-Benchmark", "N", "Ergebnis", "Quote");
        System.out.println(sep);
        System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n", "Caps-Lock Recall", trueCapsLock.size(), capsTp, capsRecall * 100.0);
        System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n", "Caps-Lock FPR", normalNotCaps.size(), capsFp, capsFpr * 100.0);
        System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n", "restoreNaturalCasing (Wörter)", totalCasingWords, matchedCasingWords, casingWordAccuracy * 100.0);
        System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n", "Zeichenflut FPR (Normal)", normalNotFlood.size(), floodFp, floodFpr * 100.0);
        System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n", "Zeichenflut Recall (Blind)", floodTargets.size(), floodDetected, floodRecall * 100.0);
        System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n", "Zeichenflut Wiederherstellung", floodTargets.size(), floodExactRestored, floodRestoreAcc * 100.0);
        System.out.println(sep);

        assertEquals(trueCapsLock.size(), capsTp, () -> "Caps-Lock Recall muss 100 % sein! FN: " + capsFnList);
        assertEquals(0, capsFp, () -> "Caps-Lock FPR muss 0,0 % sein! FP: " + capsFpList);
        assertTrue(casingWordAccuracy >= 0.93,
            () -> String.format(Locale.US, "restoreNaturalCasing Wortgenauigkeit %.2f%% < 93.0%% (Diffs: %s)",
                casingWordAccuracy * 100.0, casingDiffs));
        assertEquals(0, floodFp, () -> "Zeichenflut FPR muss 0,0 % sein! FP: " + floodFpList);
        assertEquals(floodTargets.size(), floodDetected, "Zeichenflut Recall muss 100 % sein");
        assertTrue(floodRestoreAcc >= 0.92,
            () -> String.format(Locale.US, "Zeichenflut Wiederherstellung %.2f%% < 92.0%% (Misses: %s)",
                floodRestoreAcc * 100.0, missedRestores));
    }

    // =========================================================================
    // D. NicknameMemory Precision (Blind Typos) & Recall (Synthetic Players)
    // =========================================================================

    @Test
    void nicknameMemoryPrecisionAndRecallBenchmark() throws IOException {
        List<String> top1500 = SharedTestEngine.loadFrequencyWords(1_500);
        List<String> typoBaseWords = new ArrayList<>();
        for (String w : top1500) {
            if (w.length() >= 5 && w.length() <= 10 && isLowerGermanAlpha(w)) {
                typoBaseWords.add(w);
            }
        }
        Random rng = new Random(20260506L);
        Collections.shuffle(typoBaseWords, rng);

        // Generate 100 blind everyday typos (guaranteed not already accepted words)
        List<String> blindTypos = new ArrayList<>(100);
        Set<String> seenTypos = new HashSet<>();
        int idx = 0;
        while (blindTypos.size() < 100 && idx < typoBaseWords.size() * 4) {
            String base = typoBaseWords.get(idx++ % typoBaseWords.size());
            String typo = makeEverydayTypo(base, rng);
            if (typo == null || typo.length() < 4 || typo.length() > 14) continue;
            if (!seenTypos.add(typo)) continue;
            if (engine.isAccepted(typo, Set.of())) continue;
            if (FamilyFriendlyFilter.check(typo, FamilyFriendlyFilter.FilterMode.ALL).isPresent()) continue;
            blindTypos.add(typo);
        }
        assertEquals(100, blindTypos.size(), "Must generate 100 blind everyday typos");

        // 80 synthetic Minecraft player names (not in de_DE/en_US/allowlist)
        List<String> syntheticPlayers = List.of(
            "Mila", "Vexi", "Zaro", "Lumi", "Zuri", "Miko", "Sora", "Tavi",
            "Riko", "Yuki", "Kazu", "Jaro", "Bexo", "Fynx", "Goro", "Haku",
            "Myro", "Nyxo", "Qira", "Rexo", "Sylo", "Tiko", "Viro", "Wexo",
            "Yaro", "Ziko", "Kairox", "Milax", "Vexor", "Norix", "Zaron", "Lumix",
            "Zelix", "Mavix", "Sorix", "Tavon", "Yorik", "Jorik", "Brixo", "Dravo",
            "Galix", "Halor", "Jexor", "Kovix", "Lorik", "Morix", "Navix", "Orixa",
            "Pyrox", "Quixo", "Ralix", "Savix", "Torix", "Urixa", "Valix", "Wrixo",
            "Xalor", "Yalix", "Zalix", "Crixo", "Drixo", "Elixa", "Flixo", "Grixo",
            "Krixo", "Prixo", "Trixo", "Nymra", "Velyx", "Zorik", "Kynor", "Daxor",
            "Fylix", "Tazik", "Rynex", "Vaxor", "Luvix", "Noxir", "Bavik", "Juvix"
        );
        assertEquals(80, syntheticPlayers.size(), "Must test 80 synthetic player names");

        String[] greetings = {"Hi", "Danke", "Moin"};
        List<String> learnedTypoFps = new ArrayList<>();
        List<String> missedPlayers = new ArrayList<>();

        try {
            // 1) Feed each blind everyday typo twice after a greeting cue
            for (int i = 0; i < blindTypos.size(); i++) {
                String typo = blindTypos.get(i);
                String g1 = greetings[i % greetings.length];
                String g2 = greetings[(i + 1) % greetings.length];
                engine.observeSentMessage(g1 + " " + typo, Set.of());
                List<String> persisted = engine.observeSentMessage(g2 + " " + typo, Set.of());
                boolean learnedPersistent = !persisted.isEmpty()
                    || engine.listPersistentNicknames().contains(typo);
                boolean learnedSession = engine.listSessionNicknames().contains(typo);
                if (learnedPersistent || learnedSession) {
                    learnedTypoFps.add(typo);
                }
            }

            // Reset session state before recall phase (and remove any stray persistent entries)
            for (String p : engine.listPersistentNicknames()) {
                engine.removeNickname(p);
            }
            engine.clearSessionState();

            // 2) Feed each of the 80 synthetic player names twice after a greeting cue
            int recalledPlayers = 0;
            for (int i = 0; i < syntheticPlayers.size(); i++) {
                String player = syntheticPlayers.get(i);
                String g1 = greetings[i % greetings.length];
                String g2 = greetings[(i + 1) % greetings.length];
                engine.observeSentMessage(g1 + " " + player, Set.of());
                List<String> persisted = engine.observeSentMessage(g2 + " " + player, Set.of());
                String low = player.toLowerCase(Locale.GERMAN);
                if (persisted.contains(low) || engine.listPersistentNicknames().contains(low)) {
                    recalledPlayers++;
                } else {
                    missedPlayers.add(player);
                }
            }

            double typoFpr = (double) learnedTypoFps.size() / blindTypos.size();
            double playerRecall = (double) recalledPlayers / syntheticPlayers.size();

            String sep = "+----------------------------------+-------+---------+----------+";
            System.out.println();
            System.out.println("=== BENCHMARK D: NICKNAME-MEMORY PRECISION & RECALL ===");
            System.out.println(sep);
            System.out.printf(Locale.US, "| %-32s | %5s | %7s | %8s |%n", "Prüfset (2x Gruß-Cue)", "N", "Gelernt", "Quote");
            System.out.println(sep);
            System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n",
                "Alltags-Tippfehler (FPR <= 2%)", blindTypos.size(), learnedTypoFps.size(), typoFpr * 100.0);
            System.out.printf(Locale.US, "| %-32s | %5d | %7d | %7.2f%% |%n",
                "Synthetische Spielernamen (Rec)", syntheticPlayers.size(), recalledPlayers, playerRecall * 100.0);
            System.out.println(sep);

            assertTrue(typoFpr <= 0.02,
                () -> String.format(Locale.US, "Nickname-FPR auf Alltags-Tippfehlern %.2f%% > 2.0%% (FPs: %s)",
                    typoFpr * 100.0, learnedTypoFps));
            assertTrue(playerRecall >= 0.90,
                () -> String.format(Locale.US, "Nickname-Recall auf Spielernamen %.2f%% < 90.0%% (Missed: %s)",
                    playerRecall * 100.0, missedPlayers));
        } finally {
            // Leave SharedTestEngine completely clean for sibling test classes
            for (String p : engine.listPersistentNicknames()) {
                engine.removeNickname(p);
            }
            engine.clearSessionState();
        }
    }

    // =========================================================================
    // Deterministic Helpers
    // =========================================================================

    @FunctionalInterface
    private interface WordMutator {
        String mutate(String word);
    }

    private static void addSpellingSubtype(
        List<SlipSample> target,
        List<String> pool,
        Random rng,
        int count,
        String category,
        WordMutator mutator
    ) {
        int added = 0;
        int attempts = 0;
        while (added < count && attempts++ < 80_000) {
            String w = pool.get(rng.nextInt(pool.size()));
            String mutated = mutator.mutate(w);
            if (mutated != null && !mutated.equals(w)) {
                target.add(new SlipSample(mutated, w, category));
                added++;
            }
        }
        assertEquals(count, added, "Could not generate " + count + " samples for " + category);
    }

    private static void addCharSwapSubtype(
        List<SlipSample> target,
        List<String> pool,
        Random rng,
        int count,
        String category,
        char c1,
        char c2
    ) {
        addSpellingSubtype(target, pool, rng, count, category, w -> {
            int i1 = w.indexOf(c1);
            int i2 = w.indexOf(c2);
            if (i1 >= 0 && (i2 < 0 || rng.nextBoolean())) {
                return w.substring(0, i1) + c2 + w.substring(i1 + 1);
            }
            if (i2 >= 0) {
                return w.substring(0, i2) + c1 + w.substring(i2 + 1);
            }
            return null;
        });
    }

    private static boolean isPhoneticSubstitutionPair(char a, char b) {
        return (a == 'ä' && b == 'e') || (a == 'e' && b == 'ä')
            || (a == 'ä' && b == 'a') || (a == 'a' && b == 'ä')
            || (a == 'ö' && b == 'o') || (a == 'o' && b == 'ö')
            || (a == 'ü' && b == 'u') || (a == 'u' && b == 'ü')
            || (a == 'f' && b == 'v') || (a == 'v' && b == 'f')
            || (a == 'w' && b == 'v') || (a == 'v' && b == 'w')
            || (a == 'b' && b == 'p') || (a == 'p' && b == 'b')
            || (a == 'd' && b == 't') || (a == 't' && b == 'd')
            || (a == 'g' && b == 'k') || (a == 'k' && b == 'g')
            || (a == 's' && b == 'z') || (a == 'z' && b == 's')
            || (a == 's' && b == 'ß') || (a == 'ß' && b == 's')
            || (a == 'm' && b == 'n') || (a == 'n' && b == 'm')
            || (a == 'i' && b == 'e') || (a == 'e' && b == 'i');
    }

    private static boolean isGermanVowel(char c) {
        return "aeiouäöüy".indexOf(c) >= 0;
    }

    private static boolean isLowerGermanAlpha(String w) {
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || c == 'ä' || c == 'ö' || c == 'ü' || c == 'ß';
            if (!ok) return false;
        }
        return true;
    }

    private static boolean isLowerNoEszett(String w) {
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || c == 'ä' || c == 'ö' || c == 'ü';
            if (!ok) return false;
        }
        return true;
    }

    private static boolean hasTripleLetter(String w) {
        for (int i = 0; i + 2 < w.length(); i++) {
            if (w.charAt(i) == w.charAt(i + 1) && w.charAt(i) == w.charAt(i + 2)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Floods a clean everyday word by stretching 1 or 2 runs to length 6-8 (triggering
     * {@link ChatTextHelpers#isCharacterFlood} with 100% certainty while staying within
     * {@code unstretchFloodedWord}'s 7-stretched-run bound).
     */
    private static String floodWord(String word, Random rng) {
        record Run(char ch, int len) {}
        List<Run> runs = new ArrayList<>();
        for (int i = 0; i < word.length(); ) {
            char c = word.charAt(i);
            int j = i + 1;
            while (j < word.length() && word.charAt(j) == c) j++;
            runs.add(new Run(c, j - i));
            i = j;
        }
        int stretchIdx1 = rng.nextInt(runs.size());
        int stretchIdx2 = (runs.size() >= 3 && rng.nextBoolean()) ? rng.nextInt(runs.size()) : -1;
        StringBuilder sb = new StringBuilder(word.length() + 14);
        for (int r = 0; r < runs.size(); r++) {
            Run run = runs.get(r);
            int outLen = run.len;
            if (r == stretchIdx1) {
                outLen = 6 + rng.nextInt(3); // 6..8 -> guarantees isCharacterFlood == true
            } else if (r == stretchIdx2) {
                outLen = 4 + rng.nextInt(3); // 4..6 -> multi-run stretch
            }
            for (int k = 0; k < outLen; k++) {
                sb.append(run.ch);
            }
        }
        return sb.toString();
    }

    private static String makeEverydayTypo(String base, Random rng) {
        int len = base.length();
        int op = rng.nextInt(4);
        if (op == 0) {
            // Adjacent transposition (dist = 0.50)
            int idx = rng.nextInt(len - 1);
            char a = base.charAt(idx);
            char b = base.charAt(idx + 1);
            if (a != b) {
                return base.substring(0, idx) + b + a + base.substring(idx + 2);
            }
        }
        if (op == 1) {
            // QWERTZ neighbor substitution (dist = 0.72)
            String alpha = "abcdefghijklmnopqrstuvwxyzäöü";
            int idx = 1 + rng.nextInt(len - 1);
            char orig = base.charAt(idx);
            for (int k = 0; k < alpha.length(); k++) {
                char cand = alpha.charAt((k + rng.nextInt(alpha.length())) % alpha.length());
                if (cand != orig && GermanPhonetics.isQwertzNeighbor(cand, orig)) {
                    return base.substring(0, idx) + cand + base.substring(idx + 1);
                }
            }
        }
        if (op == 2) {
            // Phonetic substitution (dist <= 0.35, same Grundschul phonetic key)
            for (int i = 0; i < len; i++) {
                char c = base.charAt(i);
                char rep = switch (c) {
                    case 'f' -> 'v';
                    case 'v' -> 'f';
                    case 'b' -> 'p';
                    case 'p' -> 'b';
                    case 'd' -> 't';
                    case 't' -> 'd';
                    case 'g' -> 'k';
                    case 'k' -> 'g';
                    case 'ä' -> 'a';
                    case 'ö' -> 'o';
                    case 'ü' -> 'u';
                    case 'ß' -> 's';
                    default -> 0;
                };
                if (rep != 0) {
                    return base.substring(0, i) + rep + base.substring(i + 1);
                }
            }
        }
        // Single interior char deletion (dist <= 1.00)
        int idx = 1 + rng.nextInt(len - 2);
        return base.substring(0, idx) + base.substring(idx + 1);
    }
}
