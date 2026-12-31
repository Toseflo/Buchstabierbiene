package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ClozeTrainer}: validates all 27 rules (17 confusion pairs + 10 sound/FRESCH/chat rules),
 * sentence quality & length bounds, child-friendly rule tips without grammar jargon,
 * Swiss-German {@code ß → ss} handling, adaptive priority & mistake-word boosting,
 * and balanced two-side single-rule practice.
 */
class ClozeTrainerTest {

    private static final List<String> EXPECTED_CONFUSION_PAIRS = List.of(
            "seid_seit", "tot_tod", "wieder_wider", "viel_fiel", "war_wahr",
            "mehr_meer", "man_mann", "den_denn", "wen_wenn", "im_ihm",
            "in_ihn", "ist_isst", "das_dass", "du_verb", "wir_verb",
            "ihr_verb", "als_wie"
    );

    private static final List<String> EXPECTED_SOUND_RULES = List.of(
            "ie_i", "aeu_eu", "ck_tz", "dehnung_h", "auslaut_bdg", "v_f", "ss_sz",
            "merkwoerter", "doppelkonsonant", "getrennt_zusammen"
    );

    @Test
    void allExpectedRulesExistWithCleanMetadata() {
        List<ClozeTrainer.RuleInfo> all = ClozeTrainer.getAllRules(false);
        assertEquals(27, all.size(), "Expected 17 confusion pairs + 10 sound/FRESCH/chat rules");

        Map<String, ClozeTrainer.RuleInfo> byId = new HashMap<>();
        for (ClozeTrainer.RuleInfo r : all) {
            assertNotNull(r.id());
            assertFalse(r.id().isBlank());
            assertNotNull(r.kind());
            assertFalse(r.title().isBlank(), "Title must not be blank for " + r.id());
            assertFalse(r.shortRule().isBlank(), "shortRule must not be blank for " + r.id());
            assertFalse(r.tip().isBlank(), "tip must not be blank for " + r.id());
            assertNull(byId.put(r.id(), r), "Duplicate rule ID: " + r.id());
        }

        for (String id : EXPECTED_CONFUSION_PAIRS) {
            assertTrue(byId.containsKey(id), "Missing confusion pair rule: " + id);
            assertEquals(ClozeTrainer.Kind.CONFUSION_PAIR, byId.get(id).kind(),
                    "Rule " + id + " must be CONFUSION_PAIR");
            assertEquals(Optional.of(byId.get(id)), ClozeTrainer.findRule(id));
        }

        for (String id : EXPECTED_SOUND_RULES) {
            assertTrue(byId.containsKey(id), "Missing sound rule: " + id);
            assertEquals(ClozeTrainer.Kind.SOUND_RULE, byId.get(id).kind(),
                    "Rule " + id + " must be SOUND_RULE");
            assertEquals(Optional.of(byId.get(id)), ClozeTrainer.findRule(id));
        }

        assertEquals(Optional.empty(), ClozeTrainer.findRule(null));
        assertEquals(Optional.empty(), ClozeTrainer.findRule("unknown_rule"));
    }

    @Test
    void everyQuestionIsValidShortAndUnique() {
        Set<String> seenIds = new HashSet<>();
        int totalQuestions = 0;

        for (ClozeTrainer.RuleInfo rule : ClozeTrainer.getAllRules(false)) {
            List<ClozeTrainer.ClozeQuestion> questions = ClozeTrainer.getQuestionsForRule(rule.id(), false);
            assertTrue(questions.size() >= 6,
                    "Rule " + rule.id() + " must have at least 6 sentences, found " + questions.size());

            for (ClozeTrainer.ClozeQuestion q : questions) {
                totalQuestions++;
                assertTrue(seenIds.add(q.id()), "Duplicate question ID: " + q.id());
                assertEquals(rule.id(), q.ruleId());
                assertEquals(rule.title(), q.ruleTitle());
                assertEquals(rule.tip(), q.memoryTip());

                assertNotNull(q.sentenceBefore());
                assertNotNull(q.sentenceAfter());
                assertFalse(q.sentenceBefore().isBlank(), "sentenceBefore blank for " + q.id());
                assertFalse(q.sentenceAfter().isBlank(), "sentenceAfter blank for " + q.id());
                assertFalse(q.wrongHint().isBlank(), "wrongHint blank for " + q.id());

                // Child-friendly length check for 480x270 BienenHeftScreen
                String displayed = q.formattedSentence();
                assertTrue(displayed.contains("____"), "Formatted sentence must contain blank for " + q.id());
                assertTrue(displayed.length() <= 70,
                        "Sentence too long (" + displayed.length() + " chars) for " + q.id() + ": " + displayed);
                assertFalse(displayed.contains(" ?") || displayed.contains(" !"),
                        "No stray space before sentence-end punctuation in " + q.id() + ": " + displayed);

                // Options validity
                int optCount = q.options().size();
                if (rule.kind() == ClozeTrainer.Kind.CONFUSION_PAIR) {
                    assertEquals(2, optCount, "Confusion pair " + q.id() + " must have 2 options");
                } else {
                    assertTrue(optCount >= 2 && optCount <= 3,
                            "Sound rule " + q.id() + " must have 2-3 options, got " + optCount);
                }
                assertTrue(q.correctIndex() >= 0 && q.correctIndex() < optCount,
                        "Invalid correctIndex for " + q.id());

                Set<String> uniqueOpts = new HashSet<>();
                for (String opt : q.options()) {
                    assertNotNull(opt);
                    assertFalse(opt.isBlank(), "Blank option in " + q.id());
                    assertTrue(uniqueOpts.add(opt), "Duplicate option '" + opt + "' in " + q.id());
                }
            }
        }

        assertEquals(ClozeTrainer.getTotalQuestionCount(false), totalQuestions);
        assertTrue(totalQuestions >= 180, "Expected at least 180 questions total, found " + totalQuestions);
    }

    @Test
    void all17ConfusionPairsAreBalancedAcrossBothSides() {
        for (String ruleId : EXPECTED_CONFUSION_PAIRS) {
            List<ClozeTrainer.ClozeQuestion> questions = ClozeTrainer.getQuestionsForRule(ruleId, false);
            assertTrue(questions.size() >= 6, ruleId + " must have >= 6 questions");

            if ("du_verb".equals(ruleId)) {
                long duSide = questions.stream().filter(q -> q.correctAnswer().endsWith("st")).count();
                long otherSide = questions.size() - duSide;
                assertTrue(duSide >= 3 && otherSide >= 3,
                        "du_verb must balance du (-st) and er/sie (-t), got " + duSide + " vs " + otherSide);
            } else if ("wir_verb".equals(ruleId)) {
                long wirSide = questions.stream()
                        .filter(q -> q.correctAnswer().endsWith("en") || q.correctAnswer().equals("sind"))
                        .count();
                long otherSide = questions.size() - wirSide;
                assertTrue(wirSide >= 3 && otherSide >= 3,
                        "wir_verb must balance wir (-en/sind) and er/sie (-t/ist/kann), got " + wirSide + " vs " + otherSide);
            } else if ("ihr_verb".equals(ruleId)) {
                Set<String> ihrForms = Set.of("fahrt", "helft", "gebt", "nehmt", "seht", "esst");
                long ihrSide = questions.stream().filter(q -> ihrForms.contains(q.correctAnswer())).count();
                long otherSide = questions.size() - ihrSide;
                assertTrue(ihrSide >= 6 && otherSide >= 3,
                        "ihr_verb must include all 6 ihr-forms and >= 3 er/sie contrasts, got " + ihrSide + " vs " + otherSide);
                Set<String> covered = questions.stream().map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet());
                assertTrue(covered.containsAll(ihrForms), "ihr_verb must cover " + ihrForms);
            } else {
                Map<String, Long> answerCounts = questions.stream()
                        .collect(Collectors.groupingBy(ClozeTrainer.ClozeQuestion::correctAnswer, Collectors.counting()));
                assertEquals(2, answerCounts.size(),
                        "Confusion pair " + ruleId + " must have exactly 2 distinct target answers, got " + answerCounts);
                for (Map.Entry<String, Long> e : answerCounts.entrySet()) {
                    assertTrue(e.getValue() >= 3,
                            "Confusion pair " + ruleId + " side '" + e.getKey() + "' needs >= 3 sentences, got " + e.getValue());
                }
            }
        }
    }

    @Test
    void newFreschAndChatPacksMeetRequirements() {
        // ihr_verb includes friendly everyday/Minecraft verbs (no "sterbt/stirbt")
        List<ClozeTrainer.ClozeQuestion> ihrQs = ClozeTrainer.getQuestionsForRule("ihr_verb", false);
        assertTrue(ihrQs.stream().anyMatch(q ->
                q.formattedSentence().equals("Wohin ____ ihr mit dem Boot?") && q.correctAnswer().equals("fahrt")));
        assertTrue(ihrQs.stream().anyMatch(q ->
                q.formattedSentence().equals("Kommt her und ____ mir beim Bauen!") && q.correctAnswer().equals("helft")));
        assertTrue(ihrQs.stream().noneMatch(q -> q.options().contains("sterbt") || q.options().contains("stirbt")),
                "ihr_verb cloze pack should stay playful and not include sterbt/stirbt");

        // als_wie covers both sides in buildRulePractice(2)
        Random rng = new Random(77L);
        for (int i = 0; i < 20; i++) {
            List<ClozeTrainer.ClozeQuestion> pair = ClozeTrainer.buildRulePractice("als_wie", 2, false, rng);
            assertEquals(Set.of("als", "wie"),
                    pair.stream().map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet()));
        }

        // merkwoerter covers all 7 requested FRESCH + Minecraft high-frequency words
        Set<String> merkAnswers = ClozeTrainer.getQuestionsForRule("merkwoerter", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer)
                .collect(Collectors.toSet());
        assertTrue(merkAnswers.containsAll(Set.of(
                "bisschen", "vielleicht", "plötzlich", "nämlich", "überhaupt", "eigentlich", "Reparatur"
        )));

        // Chat-mining top packs & additions
        Set<String> doppelAnswers = ClozeTrainer.getQuestionsForRule("doppelkonsonant", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer)
                .collect(Collectors.toSet());
        assertTrue(doppelAnswers.containsAll(Set.of(
                "dann", "kannst", "komm", "musst", "willkommen", "passt", "Sinn", "Rüstung"
        )));

        Set<String> getrenntAnswers = ClozeTrainer.getQuestionsForRule("getrennt_zusammen", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer)
                .collect(Collectors.toSet());
        assertTrue(getrenntAnswers.containsAll(Set.of(
                "gar nicht", "immer noch", "wie viel", "aus Versehen", "zu Ende", "vor allem", "auf jeden Fall"
        )));

        assertTrue(ClozeTrainer.getQuestionsForRule("ck_tz", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet())
                .containsAll(Set.of("kurz", "jetzt", "verstecken")));
        assertTrue(ClozeTrainer.getQuestionsForRule("ie_i", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet())
                .containsAll(Set.of("hier", "siehst")));
        assertTrue(ClozeTrainer.getQuestionsForRule("ss_sz", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet())
                .containsAll(Set.of("weiß", "Spaß", "heißt", "süß")));
        assertTrue(ClozeTrainer.getQuestionsForRule("dehnung_h", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet())
                .contains("wahrscheinlich"));
        assertTrue(ClozeTrainer.getQuestionsForRule("v_f", false).stream()
                .map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet())
                .contains("fertig"));
    }

    @Test
    void swissGermanModeExcludesSsSzAndRemovesAllEszett() {
        List<ClozeTrainer.RuleInfo> swissRules = ClozeTrainer.getAllRules(true);
        assertEquals(26, swissRules.size(), "Swiss-German mode must exclude ss_sz");
        assertTrue(swissRules.stream().noneMatch(r -> ClozeTrainer.RULE_SS_SZ.equals(r.id())),
                "ss_sz must not appear in getAllRules(true)");

        for (ClozeTrainer.RuleInfo r : swissRules) {
            assertNoEszett(r.title(), "RuleInfo.title " + r.id());
            assertNoEszett(r.shortRule(), "RuleInfo.shortRule " + r.id());
            assertNoEszett(r.tip(), "RuleInfo.tip " + r.id());

            for (ClozeTrainer.ClozeQuestion q : ClozeTrainer.getQuestionsForRule(r.id(), true)) {
                assertQuestionHasNoEszett(q);
            }
        }

        // Direct ss_sz practice or priority in Swiss-German mode must be skipped cleanly
        assertTrue(ClozeTrainer.buildRulePractice(ClozeTrainer.RULE_SS_SZ, 2, true, new Random(1)).isEmpty());
        assertTrue(ClozeTrainer.getQuestionsForRule(ClozeTrainer.RULE_SS_SZ, true).isEmpty());

        Random rng = new Random(42);
        for (int i = 0; i < 20; i++) {
            List<ClozeTrainer.ClozeQuestion> round = ClozeTrainer.buildRound(
                    5,
                    Set.of(ClozeTrainer.RULE_SS_SZ, "seid_seit"),
                    Set.of("groß", "Straße", "Spaß"),
                    true,
                    rng
            );
            assertEquals(5, round.size());
            for (ClozeTrainer.ClozeQuestion q : round) {
                assertNotEquals(ClozeTrainer.RULE_SS_SZ, q.ruleId());
                assertQuestionHasNoEszett(q);
            }
        }
    }

    @Test
    void buildRoundPrioritizesPriorityRulesAndCapsRepetition() {
        Random rng = new Random(12345L);
        Set<String> priority = Set.of("seid_seit", "tot_tod");

        for (int trial = 0; trial < 25; trial++) {
            List<ClozeTrainer.ClozeQuestion> round = ClozeTrainer.buildRound(5, priority, Set.of(), false, rng);
            assertEquals(5, round.size());

            // Distinct sentences within a round
            Set<String> ids = round.stream().map(ClozeTrainer.ClozeQuestion::id).collect(Collectors.toSet());
            assertEquals(5, ids.size(), "All questions in a 5-question round must be distinct");

            // Both priority rules must be included
            Set<String> ruleIds = round.stream().map(ClozeTrainer.ClozeQuestion::ruleId).collect(Collectors.toSet());
            assertTrue(ruleIds.contains("seid_seit"), "Priority rule seid_seit must be included");
            assertTrue(ruleIds.contains("tot_tod"), "Priority rule tot_tod must be included");

            // Max 2 questions of any single rule in a 5-question round
            Map<String, Long> perRule = round.stream()
                    .collect(Collectors.groupingBy(ClozeTrainer.ClozeQuestion::ruleId, Collectors.counting()));
            for (Map.Entry<String, Long> entry : perRule.entrySet()) {
                assertTrue(entry.getValue() <= 2,
                        "Rule " + entry.getKey() + " appeared " + entry.getValue() + " times (max 2)");
            }

            // Every question has valid shuffled correctIndex matching its canonical answer
            for (ClozeTrainer.ClozeQuestion q : round) {
                assertTrue(q.correctIndex() >= 0 && q.correctIndex() < q.options().size());
                String canonicalCorrect = ClozeTrainer.getQuestionsForRule(q.ruleId(), false).stream()
                        .filter(c -> c.id().equals(q.id()))
                        .findFirst()
                        .orElseThrow()
                        .correctAnswer();
                assertEquals(canonicalCorrect, q.correctAnswer(),
                        "Shuffled correctIndex must still point to the true answer for " + q.id());
            }
        }
    }

    @Test
    void buildRoundBoostsMatchingSoundRulesFromRecentMistakeWords() {
        Random rng = new Random(99L);
        int ckTzHits = 0;
        int trials = 40;
        for (int i = 0; i < trials; i++) {
            List<ClozeTrainer.ClozeQuestion> round = ClozeTrainer.buildRound(
                    5, Set.of(), Set.of("Zucker", "Fackel", "Schatz", "Brücke"), false, rng
            );
            assertEquals(5, round.size());
            if (round.stream().anyMatch(q -> "ck_tz".equals(q.ruleId()))) {
                ckTzHits++;
            }
        }
        assertTrue(ckTzHits >= 35,
                "Mistake words with ck/tz should strongly boost ck_tz in rounds, got " + ckTzHits + "/" + trials);
    }

    @Test
    void buildRulePracticeCoversBothSidesOfConfusionPair() {
        Random rng = new Random(2026L);
        for (int trial = 0; trial < 30; trial++) {
            List<ClozeTrainer.ClozeQuestion> pair = ClozeTrainer.buildRulePractice("seid_seit", 2, false, rng);
            assertEquals(2, pair.size());
            Set<String> answers = pair.stream()
                    .map(ClozeTrainer.ClozeQuestion::correctAnswer)
                    .collect(Collectors.toSet());
            assertEquals(Set.of("seid", "seit"), answers,
                    "buildRulePractice('seid_seit', 2, ...) must cover both 'seid' and 'seit'");
        }

        // Also check option shuffling actually varies correctIndex over multiple draws
        Set<Integer> observedIndices = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            List<ClozeTrainer.ClozeQuestion> pair = ClozeTrainer.buildRulePractice("tot_tod", 2, false, rng);
            assertEquals(2, pair.size());
            assertEquals(Set.of("tot", "Tod"),
                    pair.stream().map(ClozeTrainer.ClozeQuestion::correctAnswer).collect(Collectors.toSet()));
            pair.forEach(q -> observedIndices.add(q.correctIndex()));
        }
        assertEquals(Set.of(0, 1), observedIndices, "Options should be shuffled across index 0 and 1");
    }

    @Test
    void buildRulePracticeFourSentencesBalancesBothSidesForAll17ConfusionPairs() {
        Random rng = new Random(202604L);
        Set<String> ihrForms = Set.of("fahrt", "helft", "gebt", "nehmt", "seht", "esst");

        for (String ruleId : EXPECTED_CONFUSION_PAIRS) {
            for (int trial = 0; trial < 10; trial++) {
                List<ClozeTrainer.ClozeQuestion> batch = ClozeTrainer.buildRulePractice(ruleId, 4, false, rng);
                assertEquals(4, batch.size(), "Expected 4 questions for " + ruleId);

                Set<String> uniqueIds = batch.stream()
                        .map(ClozeTrainer.ClozeQuestion::id)
                        .collect(Collectors.toSet());
                assertEquals(4, uniqueIds.size(), "Expected 4 distinct sentences for " + ruleId);

                long side0;
                if ("du_verb".equals(ruleId)) {
                    side0 = batch.stream().filter(q -> q.correctAnswer().endsWith("st")).count();
                } else if ("wir_verb".equals(ruleId)) {
                    side0 = batch.stream()
                            .filter(q -> q.correctAnswer().endsWith("en") || q.correctAnswer().equals("sind"))
                            .count();
                } else if ("ihr_verb".equals(ruleId)) {
                    side0 = batch.stream().filter(q -> ihrForms.contains(q.correctAnswer())).count();
                } else {
                    Map<String, Long> counts = batch.stream()
                            .collect(Collectors.groupingBy(ClozeTrainer.ClozeQuestion::correctAnswer, Collectors.counting()));
                    assertEquals(2, counts.size(), "Both sides must appear for " + ruleId + ": " + counts);
                    side0 = counts.values().iterator().next();
                }
                assertEquals(2, side0,
                        "Expected exact 2+2 side balance for " + ruleId + " in 4-sentence practice, got side0=" + side0);
            }
        }
    }

    @Test
    void allRuleInfoTextsAreCompactAndFreeOfGrammarJargon() {
        List<String> forbiddenJargon = List.of(
                "präteritum", "akkusativ", "dativ", "konjunktion", "kopula",
                "vokal", "konsonant", "infinitiv", "modalverb", "auslautverhärtung"
        );

        for (ClozeTrainer.RuleInfo rule : ClozeTrainer.getAllRules(false)) {
            assertTrue(rule.shortRule().length() <= 24,
                    "shortRule too long (" + rule.shortRule().length() + " chars) for " + rule.id() + ": " + rule.shortRule());
            assertTrue(rule.tip().length() <= 110,
                    "tip too long (" + rule.tip().length() + " chars) for " + rule.id() + ": " + rule.tip());

            assertNoGrammarJargon(rule.title(), "RuleInfo.title " + rule.id(), forbiddenJargon);
            assertNoGrammarJargon(rule.shortRule(), "RuleInfo.shortRule " + rule.id(), forbiddenJargon);
            assertNoGrammarJargon(rule.tip(), "RuleInfo.tip " + rule.id(), forbiddenJargon);

            for (ClozeTrainer.ClozeQuestion q : ClozeTrainer.getQuestionsForRule(rule.id(), false)) {
                assertNoGrammarJargon(q.wrongHint(), "wrongHint " + q.id(), forbiddenJargon);
            }
        }
    }

    @Test
    void edgeCasesHandledGracefully() {
        Random rng = new Random(7L);
        assertTrue(ClozeTrainer.buildRound(0, Set.of("seid_seit"), Set.of(), false, rng).isEmpty());
        assertTrue(ClozeTrainer.buildRound(-3, null, null, false, null).isEmpty());
        assertTrue(ClozeTrainer.buildRulePractice("seid_seit", 0, false, rng).isEmpty());
        assertTrue(ClozeTrainer.buildRulePractice("nonexistent", 2, false, rng).isEmpty());
        assertTrue(ClozeTrainer.buildRulePractice(null, 2, false, rng).isEmpty());

        // Round with null priority/mistakes/rng still returns requested count
        List<ClozeTrainer.ClozeQuestion> round = ClozeTrainer.buildRound(5, null, null, false, null);
        assertEquals(5, round.size());
    }

    private static void assertQuestionHasNoEszett(ClozeTrainer.ClozeQuestion q) {
        assertNoEszett(q.ruleTitle(), q.id() + ".ruleTitle");
        assertNoEszett(q.memoryTip(), q.id() + ".memoryTip");
        assertNoEszett(q.sentenceBefore(), q.id() + ".sentenceBefore");
        assertNoEszett(q.sentenceAfter(), q.id() + ".sentenceAfter");
        assertNoEszett(q.wrongHint(), q.id() + ".wrongHint");
        for (String opt : q.options()) {
            assertNoEszett(opt, q.id() + ".option");
        }
    }

    private static void assertNoEszett(String value, String label) {
        assertNotNull(value, label + " must not be null");
        assertFalse(value.contains("ß") || value.contains("ẞ"),
                label + " must not contain ß/ẞ in Swiss-German mode: " + value);
    }

    private static void assertNoGrammarJargon(String value, String label, List<String> forbiddenJargon) {
        String lower = value.toLowerCase(java.util.Locale.GERMAN);
        for (String jargon : forbiddenJargon) {
            assertFalse(lower.contains(jargon),
                    label + " must not contain grammar jargon '" + jargon + "': " + value);
        }
    }
}
