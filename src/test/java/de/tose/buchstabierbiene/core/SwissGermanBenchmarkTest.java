package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Blind benchmark and invariant suite for Swiss German ({@code de_CH}) mode in {@link SpellEngine}.
 *
 * <p>Verifies three core guarantees without hand-picked bias:
 * <ol>
 *   <li>All Top-20k frequency-list German words containing {@code 'ß'} are 100.0% accepted as
 *       {@code "ss"} (lowercase and capitalized, both standalone and in sentences) when
 *       {@code swissGerman=true}, while remaining overwhelmingly rejected as {@code 'ß'} errors
 *       when {@code swissGerman=false}.</li>
 *   <li>200 deterministic blind 1-edit typos derived from Top-20k {@code 'ß'} words never leak a
 *       single {@code 'ß'} or {@code 'ẞ'} in {@link SpellEngine#suggest(String)} while achieving
 *       high Top-1 (&ge; 80%) and Top-3 (&ge; 88%) recovery onto the {@code "ss"} target.</li>
 *   <li>Realistic Swiss sentences spanning space-shifts, compound joins, contextual grammar rules,
 *       ALL-CAPS restoration, and {@link FamilyFriendlyFilter} produce 0.0% {@code 'ß'}/{@code 'ẞ'}
 *       leaks and 0.0% false insult alarms.</li>
 * </ol>
 */
class SwissGermanBenchmarkTest {
    private static SpellEngine engine;

    private record MutatedCase(String originalEszett, String ssTarget, String mutated, String mutationKind) {}

    @BeforeAll
    static void loadEngine() {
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

    private static String capitalizeDe(String word) {
        if (word == null || word.isEmpty()) return "";
        return word.substring(0, 1).toUpperCase(Locale.GERMAN) + word.substring(1);
    }

    private static boolean containsEszett(String s) {
        return s != null && (s.indexOf('ß') >= 0 || s.indexOf('ẞ') >= 0);
    }

    private static List<String> loadValidTop20kEszettWords() throws IOException {
        engine.setSwissGerman(false);
        List<String> freq20k = SharedTestEngine.loadFrequencyWords(20_000);
        List<String> validEszett = new ArrayList<>();
        for (String w : freq20k) {
            if (w.indexOf('ß') >= 0 && engine.isAccepted(w, Set.of())) {
                validEszett.add(w);
            }
        }
        return validEszett;
    }

    @Test
    void blindAllTop20kEszettWordsAcceptedAsSs() throws IOException {
        List<String> eszettWords = loadValidTop20kEszettWords();
        assertTrue(eszettWords.size() >= 250,
            () -> "Expected ~272 valid eszett words in Top-20k frequency list, found " + eszettWords.size());

        // 1. Swiss mode ON: 100.0% acceptance (lowercase & capitalized, isAccepted & checkMessage)
        engine.setSwissGerman(true);
        List<String> swissFailures = new ArrayList<>();
        int lowerAccepted = 0;
        int capAccepted = 0;
        int sentenceLowerAccepted = 0;
        int sentenceCapAccepted = 0;

        for (String w : eszettWords) {
            String ssLower = w.replace("ß", "ss");
            String ssCap = capitalizeDe(ssLower);

            if (engine.isAccepted(ssLower, Set.of())) {
                lowerAccepted++;
            } else {
                swissFailures.add("isAccepted(lower) rejected '" + ssLower + "' (from '" + w + "')");
            }

            if (engine.isAccepted(ssCap, Set.of())) {
                capAccepted++;
            } else {
                swissFailures.add("isAccepted(cap) rejected '" + ssCap + "' (from '" + w + "')");
            }

            List<SpellEngine.Issue> lowIssues = engine.checkMessage("ich sehe " + ssLower + " hier", List.of());
            if (lowIssues.isEmpty()) {
                sentenceLowerAccepted++;
            } else {
                swissFailures.add("checkMessage(lower) flagged '" + ssLower + "': " + lowIssues);
            }

            List<SpellEngine.Issue> capIssues = engine.checkMessage("ich sehe " + ssCap + " hier", List.of());
            if (capIssues.isEmpty()) {
                sentenceCapAccepted++;
            } else {
                swissFailures.add("checkMessage(cap) flagged '" + ssCap + "': " + capIssues);
            }
        }

        // 2. Contrast check with Swiss mode OFF: unambiguous ß-words are flagged as ß-errors
        engine.setSwissGerman(false);
        int deRejected = 0;
        int deFlaggedWithEszettSuggestion = 0;
        List<String> deHomographs = new ArrayList<>();

        for (String w : eszettWords) {
            String ssLower = w.replace("ß", "ss");
            if (!engine.isAccepted(ssLower, Set.of())) {
                deRejected++;
                List<SpellEngine.Issue> issues = engine.checkMessage("ich sehe " + ssLower + " hier", List.of());
                boolean suggestsEszett = issues.stream()
                    .filter(iss -> iss.typed().equals(ssLower))
                    .flatMap(iss -> iss.suggestions().stream())
                    .anyMatch(sug -> containsEszett(sug.word()));
                if (suggestsEszett) {
                    deFlaggedWithEszettSuggestion++;
                }
            } else {
                deHomographs.add(ssLower + " (" + w + ")");
            }
        }

        int n = eszettWords.size();
        int totalSwissChecks = n * 4;
        double swissFprPct = (swissFailures.size() * 100.0) / totalSwissChecks;
        double deRejectPct = (deRejected * 100.0) / n;
        double deEszettSugPct = deRejected == 0 ? 0.0 : (deFlaggedWithEszettSuggestion * 100.0) / deRejected;

        System.out.println();
        System.out.println("+--------------------------------------------------------------+----------+---------+");
        System.out.println("| SwissGermanBenchmarkTest — Test 1 (Top-20k ß -> ss)          | Count    | Rate    |");
        System.out.println("+--------------------------------------------------------------+----------+---------+");
        System.out.printf(Locale.ROOT, "| Valid Top-20k words containing 'ß'                           | %8d | 100.0%%  |%n", n);
        System.out.printf(Locale.ROOT, "| swissGerman=true  isAccepted(lower)                          | %4d/%-3d | %6.2f%% |%n",
            lowerAccepted, n, (lowerAccepted * 100.0) / n);
        System.out.printf(Locale.ROOT, "| swissGerman=true  isAccepted(Capitalized)                    | %4d/%-3d | %6.2f%% |%n",
            capAccepted, n, (capAccepted * 100.0) / n);
        System.out.printf(Locale.ROOT, "| swissGerman=true  checkMessage('ich sehe <low> hier')        | %4d/%-3d | %6.2f%% |%n",
            sentenceLowerAccepted, n, (sentenceLowerAccepted * 100.0) / n);
        System.out.printf(Locale.ROOT, "| swissGerman=true  checkMessage('ich sehe <Cap> hier')        | %4d/%-3d | %6.2f%% |%n",
            sentenceCapAccepted, n, (sentenceCapAccepted * 100.0) / n);
        System.out.printf(Locale.ROOT, "| swissGerman=true  Combined False-Positive Rate (FPR)         | %4d/%-3d | %6.2f%% |%n",
            swissFailures.size(), totalSwissChecks, swissFprPct);
        System.out.printf(Locale.ROOT, "| swissGerman=false Contrast rejected (non-homograph ß-words)  | %4d/%-3d | %6.2f%% |%n",
            deRejected, n, deRejectPct);
        System.out.printf(Locale.ROOT, "| swissGerman=false Rejected & suggests 'ß' in checkMessage    | %4d/%-3d | %6.2f%% |%n",
            deFlaggedWithEszettSuggestion, deRejected, deEszettSugPct);
        System.out.println("+--------------------------------------------------------------+----------+---------+");
        System.out.println("  DE-DE valid ss-homographs (" + deHomographs.size() + "): "
            + String.join(", ", deHomographs.subList(0, Math.min(12, deHomographs.size()))));

        final int fDeRejected = deRejected;
        final int fDeFlagged = deFlaggedWithEszettSuggestion;
        assertTrue(swissFailures.isEmpty(),
            () -> swissFailures.size() + " Swiss-mode false positive(s) on Top-20k ß->ss words:\n"
                + String.join("\n", swissFailures.subList(0, Math.min(20, swissFailures.size()))));
        assertTrue(deRejectPct >= 90.0,
            () -> String.format(Locale.ROOT,
                "Expected >= 90.0%% of Top-20k ß->ss words to be rejected when swissGerman=false, got %.2f%% (%d/%d)",
                deRejectPct, fDeRejected, n));
        assertTrue(deEszettSugPct >= 90.0,
            () -> String.format(Locale.ROOT,
                "Expected >= 90.0%% of rejected DE-DE ß->ss words to suggest 'ß', got %.2f%% (%d/%d)",
                deEszettSugPct, fDeFlagged, fDeRejected));
    }

    @Test
    void blindMutatedEszettWordsNeverSuggestEszett() throws IOException {
        List<String> eligible = new ArrayList<>();
        for (String w : loadValidTop20kEszettWords()) {
            if (w.length() >= 5) {
                eligible.add(w);
            }
        }
        assertTrue(eligible.size() >= 200,
            () -> "Expected at least 200 Top-20k ß-words of length >= 5, found " + eligible.size());

        engine.setSwissGerman(true);
        Random rng = new Random(20260503L);
        Collections.shuffle(eligible, rng);

        List<MutatedCase> cases = new ArrayList<>(200);
        Set<String> seenInputs = new HashSet<>();

        for (int pass = 0; pass < 3 && cases.size() < 200; pass++) {
            for (String w : eligible) {
                if (cases.size() >= 200) break;
                String ssTarget = w.replace("ß", "ss");
                MutatedCase mc = generateSingleEditTypo(w, ssTarget, rng, seenInputs);
                if (mc != null) {
                    cases.add(mc);
                    seenInputs.add(mc.mutated());
                }
            }
        }
        assertEquals(200, cases.size(), "Must generate exactly 200 blind 1-edit mutated eszett test cases");

        int totalSuggestions = 0;
        int eszettLeaks = 0;
        int top1Hits = 0;
        int top3Hits = 0;
        List<String> leakDetails = new ArrayList<>();
        Map<String, int[]> byKind = new LinkedHashMap<>();
        for (String k : List.of("ss->s", "swap", "delete", "vowel")) {
            byKind.put(k, new int[3]); // [total, top1, top3]
        }

        for (MutatedCase mc : cases) {
            List<SpellEngine.Suggestion> sugs = engine.suggest(mc.mutated());
            int[] stats = byKind.get(mc.mutationKind());
            stats[0]++;

            for (SpellEngine.Suggestion s : sugs) {
                totalSuggestions++;
                if (containsEszett(s.word())) {
                    eszettLeaks++;
                    leakDetails.add(mc.mutated() + " (target=" + mc.ssTarget() + ") -> leaked '" + s.word() + "'");
                }
            }

            boolean hit1 = !sugs.isEmpty() && sugs.get(0).word().equalsIgnoreCase(mc.ssTarget());
            boolean hit3 = sugs.stream().limit(3).anyMatch(s -> s.word().equalsIgnoreCase(mc.ssTarget()));
            if (hit1) {
                top1Hits++;
                stats[1]++;
            }
            if (hit3) {
                top3Hits++;
                stats[2]++;
            }
        }

        double top1Pct = (top1Hits * 100.0) / cases.size();
        double top3Pct = (top3Hits * 100.0) / cases.size();
        double leakPct = totalSuggestions == 0 ? 0.0 : (eszettLeaks * 100.0) / totalSuggestions;

        System.out.println();
        System.out.println("+----------------------------------------+-------+-----------+-----------+");
        System.out.println("| SwissGermanBenchmarkTest — Test 2      | Cases | Top-1     | Top-3     |");
        System.out.println("+----------------------------------------+-------+-----------+-----------+");
        for (Map.Entry<String, int[]> e : byKind.entrySet()) {
            int tot = e.getValue()[0];
            int t1 = e.getValue()[1];
            int t3 = e.getValue()[2];
            double p1 = tot == 0 ? 0.0 : (t1 * 100.0) / tot;
            double p3 = tot == 0 ? 0.0 : (t3 * 100.0) / tot;
            System.out.printf(Locale.ROOT, "| Mutation kind: %-23s | %5d | %3d (%4.1f%%)| %3d (%4.1f%%)|%n",
                e.getKey(), tot, t1, p1, t3, p3);
        }
        System.out.println("+----------------------------------------+-------+-----------+-----------+");
        System.out.printf(Locale.ROOT, "| TOTAL (seed=20260503L)                 | %5d | %3d (%4.1f%%)| %3d (%4.1f%%)|%n",
            cases.size(), top1Hits, top1Pct, top3Hits, top3Pct);
        System.out.printf(Locale.ROOT, "| HARD INVARIANT: 'ß'/'ẞ' leaks          | %5d / %-5d suggestions (%4.2f%%) |%n",
            eszettLeaks, totalSuggestions, leakPct);
        System.out.println("+----------------------------------------+-------+-----------+-----------+");

        final int fEszettLeaks = eszettLeaks;
        final int fTop1Hits = top1Hits;
        final int fTop3Hits = top3Hits;
        assertEquals(0, fEszettLeaks,
            () -> "HARD INVARIANT VIOLATION: Found " + fEszettLeaks + " 'ß'/'ẞ' leak(s) in swissGerman=true:\n"
                + String.join("\n", leakDetails));
        assertTrue(top1Pct >= 80.0,
            () -> String.format(Locale.ROOT, "Expected Top-1 accuracy >= 80.0%% on blind Swiss typos, got %.2f%% (%d/%d)",
                top1Pct, fTop1Hits, cases.size()));
        assertTrue(top3Pct >= 88.0,
            () -> String.format(Locale.ROOT, "Expected Top-3 accuracy >= 88.0%% on blind Swiss typos, got %.2f%% (%d/%d)",
                top3Pct, fTop3Hits, cases.size()));
    }

    private MutatedCase generateSingleEditTypo(String origEszett, String ssTarget, Random rng, Set<String> seen) {
        String[] kinds = {"ss->s", "swap", "delete", "vowel"};
        int startKind = rng.nextInt(kinds.length);
        for (int offset = 0; offset < kinds.length; offset++) {
            String kind = kinds[(startKind + offset) % kinds.length];
            for (int attempt = 0; attempt < 5; attempt++) {
                String candidate = switch (kind) {
                    case "ss->s" -> mutateEszettToSingleS(origEszett);
                    case "swap" -> mutateAdjacentSwap(ssTarget, rng);
                    case "delete" -> mutateDeleteChar(ssTarget, rng);
                    case "vowel" -> mutateVowelTypo(ssTarget, rng);
                    default -> null;
                };
                if (candidate == null || candidate.length() < 4 || candidate.equalsIgnoreCase(ssTarget)) continue;
                if (seen.contains(candidate)) continue;
                if (engine.isAccepted(candidate, Set.of())) continue;
                if (FamilyFriendlyFilter.check(candidate, FamilyFriendlyFilter.FilterMode.ALL).isPresent()) continue;
                return new MutatedCase(origEszett, ssTarget, candidate, kind);
            }
        }
        return null;
    }

    private static String mutateEszettToSingleS(String origEszett) {
        int idx = origEszett.indexOf('ß');
        if (idx < 0) return null;
        return (origEszett.substring(0, idx) + "s" + origEszett.substring(idx + 1)).replace("ß", "ss");
    }

    private static String mutateAdjacentSwap(String s, Random rng) {
        if (s.length() < 5) return null;
        int start = 1 + rng.nextInt(s.length() - 2);
        for (int tries = 0; tries < s.length() - 2; tries++) {
            int i = 1 + ((start - 1 + tries) % (s.length() - 2));
            if (s.charAt(i) != s.charAt(i + 1)) {
                return s.substring(0, i) + s.charAt(i + 1) + s.charAt(i) + s.substring(i + 2);
            }
        }
        return null;
    }

    private static String mutateDeleteChar(String s, Random rng) {
        if (s.length() < 5) return null;
        int idx = 1 + rng.nextInt(s.length() - 2);
        return s.substring(0, idx) + s.substring(idx + 1);
    }

    private static String mutateVowelTypo(String s, Random rng) {
        List<Integer> vowelPositions = new ArrayList<>();
        for (int i = 1; i < s.length() - 1; i++) {
            if ("aeiouäöü".indexOf(s.charAt(i)) >= 0) {
                vowelPositions.add(i);
            }
        }
        if (vowelPositions.isEmpty()) return null;
        int idx = vowelPositions.get(rng.nextInt(vowelPositions.size()));
        char replacement = switch (s.charAt(idx)) {
            case 'a' -> 'e';
            case 'e' -> 'i';
            case 'i' -> 'e';
            case 'o' -> 'u';
            case 'u' -> 'o';
            case 'ä' -> 'e';
            case 'ö' -> 'o';
            case 'ü' -> 'u';
            default -> 'e';
        };
        return s.substring(0, idx) + replacement + s.substring(idx + 1);
    }

    @Test
    void swissSentencesCompoundsShiftsContextCapsAndFilter() {
        engine.setSwissGerman(true);

        // 1. Clean Swiss German sentences must produce 0 issues
        List<String> validSwissSentences = List.of(
            "Ich wohne an der grossen Strasse draussen",
            "Weisste wo mein Fussball draussen liegt?",
            "Wir geniessen Süssigkeiten und grüssen alle",
            "Das ist eine grosse Strasse durch die Stadt",
            "Er schliesst die grosse Tür von aussen ab",
            "Ich weiss nicht, wie der Spieler heisst",
            "Viel Spass beim Bauen auf dem grossen Server"
        );
        List<String> validFailures = new ArrayList<>();
        for (String sentence : validSwissSentences) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, List.of());
            if (!issues.isEmpty()) {
                validFailures.add("Unexpected issue in valid Swiss sentence '" + sentence + "': " + issues);
            }
        }

        // 2. Swiss typo, compound, space-shift, and context-rule sentences: 0 'ß'/'ẞ' leaks + expected repairs
        List<String> repairSentences = List.of(
            "da sweiss ich nicht genau",
            "wa sweisst du schon davon",
            "Ich spiele heute fus ball draussen",
            "Ich glaube du weiss es schon",
            "Ich wünsche dir fiel spass beim Bauen",
            "Sag mir was heist dass überhaupt",
            "Das ist ein grosser fusball auf der strase"
        );

        int totalIssues = 0;
        int totalSuggestions = 0;
        int eszettLeaks = 0;
        List<String> leakFailures = new ArrayList<>();

        for (String sentence : repairSentences) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, List.of());
            assertFalse(issues.isEmpty(), () -> "Expected at least one spelling/context issue in: " + sentence);
            for (SpellEngine.Issue issue : issues) {
                totalIssues++;
                for (SpellEngine.Suggestion sug : issue.suggestions()) {
                    totalSuggestions++;
                    if (containsEszett(sug.word())) {
                        eszettLeaks++;
                        leakFailures.add("Sentence '" + sentence + "' leaked 'ß'/'ẞ' in suggestion: " + sug.word());
                    }
                }
            }
        }

        // Spot-check key Swiss-adapted suggestions specifically
        List<SpellEngine.Issue> fusballIssues = engine.checkMessage("Ich spiele heute fus ball draussen", List.of());
        assertTrue(fusballIssues.stream().anyMatch(i -> i.joinedCompound()
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("Fussball")),
            () -> "Expected 'fus ball' -> 'Fussball' (with ss, not ß), got " + fusballIssues);

        List<SpellEngine.Issue> duWeissIssues = engine.checkMessage("Ich glaube du weiss es schon", List.of());
        assertTrue(duWeissIssues.stream().anyMatch(i -> i.typed().equals("weiss")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("weisst")),
            () -> "Expected 'du weiss' -> 'weisst' (with ss, not ß), got " + duWeissIssues);

        List<SpellEngine.Issue> fielSpassIssues = engine.checkMessage("Ich wünsche dir fiel spass beim Bauen", List.of());
        assertTrue(fielSpassIssues.stream().anyMatch(i -> i.typed().equals("fiel")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("viel")),
            () -> "Expected 'fiel spass' -> 'viel', got " + fielSpassIssues);
        assertTrue(fielSpassIssues.stream().noneMatch(i -> i.typed().equalsIgnoreCase("spass")),
            () -> "'spass' must be accepted in Swiss mode, got " + fielSpassIssues);

        List<SpellEngine.Issue> wasHeistDass = engine.checkMessage("Sag mir was heist dass überhaupt", List.of());
        assertTrue(wasHeistDass.stream().anyMatch(i -> i.typed().equals("heist")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("heisst")),
            () -> "Expected 'heist' -> 'heisst' in Swiss mode, got " + wasHeistDass);

        // 3. ALL-CAPS natural casing restoration in Swiss mode: 0 'ß'/'ẞ' leaks
        String capsInput = "ICH WOHNE AN DER GROSSEN STRASSE DRAUSSEN";
        String restored = engine.restoreNaturalCasing(capsInput, List.of());
        boolean capsLeaked = containsEszett(restored);
        if (capsLeaked) {
            eszettLeaks++;
            leakFailures.add("restoreNaturalCasing leaked 'ß'/'ẞ': " + restored);
        }

        // 4. FamilyFriendlyFilter on Swiss "spasst" / "spassten": 0 false insult alarms
        List<String> swissFilterSafe = List.of(
            "Du spasst doch nur rum, oder?",
            "Wir spassten gestern noch über den Creeper"
        );
        List<String> filterFailures = new ArrayList<>();
        for (String s : swissFilterSafe) {
            Optional<FamilyFriendlyFilter.Warning> warn =
                FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.ALL);
            if (warn.isPresent()) {
                filterFailures.add("False FamilyFriendlyFilter alarm on '" + s + "': " + warn.get());
            }
        }

        System.out.println();
        System.out.println("+--------------------------------------------------------------+----------+---------+");
        System.out.println("| SwissGermanBenchmarkTest — Test 3 (Sentences/Caps/Filter)    | Result   | Rate    |");
        System.out.println("+--------------------------------------------------------------+----------+---------+");
        System.out.printf(Locale.ROOT, "| Clean Swiss sentences silent (0 FP)                          | %4d/%-3d | %6.2f%% |%n",
            validSwissSentences.size() - validFailures.size(), validSwissSentences.size(),
            ((validSwissSentences.size() - validFailures.size()) * 100.0) / validSwissSentences.size());
        System.out.printf(Locale.ROOT, "| Repair/Shift/Compound/Context suggestions inspected          | %8d |  (%d iss)|%n",
            totalSuggestions, totalIssues);
        System.out.printf(Locale.ROOT, "| restoreNaturalCasing Swiss output ('ß'/'ẞ'-free)             | %8s | %6.2f%% |%n",
            capsLeaked ? "LEAK" : "CLEAN", capsLeaked ? 100.0 : 0.0);
        double totalLeakPct = (totalSuggestions + 1) == 0 ? 0.0 : (eszettLeaks * 100.0) / (totalSuggestions + 1);
        System.out.printf(Locale.ROOT, "| Total 'ß'/'ẞ' leaks across all outputs                       | %8d | %6.2f%% |%n",
            eszettLeaks, totalLeakPct);
        System.out.printf(Locale.ROOT, "| FamilyFriendlyFilter Swiss 'spasst'/'spassten' false alarms  | %4d/%-3d | %6.2f%% |%n",
            filterFailures.size(), swissFilterSafe.size(),
            (filterFailures.size() * 100.0) / swissFilterSafe.size());
        System.out.println("+--------------------------------------------------------------+----------+---------+");
        System.out.println("  Restored Swiss ALL-CAPS: \"" + restored + "\"");

        assertTrue(validFailures.isEmpty(), () -> String.join("\n", validFailures));
        assertEquals(0, eszettLeaks, () -> String.join("\n", leakFailures));
        assertEquals("Ich wohne an der grossen Strasse draussen", restored,
            "restoreNaturalCasing in Swiss mode must preserve 'ss' and natural German noun capitalization");
        assertTrue(filterFailures.isEmpty(), () -> String.join("\n", filterFailures));
    }
}
