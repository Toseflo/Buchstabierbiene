package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Adversarial Red-Team False-Positive Audit Suite for Buchstabierbiene.
 *
 * <p>Exercises 160+ tricky, real-world German &amp; Minecraft chat sentences across all 6 red-team
 * attack surfaces at maximum scaffolding ({@code scaffoldingLevel = 3} / {@code LANGUAGE_PRO},
 * {@code Strictness.NORMAL}):
 * <ol>
 *   <li>Space-shift traps (valid pairs, clitics, chat slang, pedagogical homophones, doubled keys, QWERTZ, English, punctuation, numbers)</li>
 *   <li>Compound-joining traps (plural measures/containers, 3-/4-item lists, time/place adverbials, subordinate clauses, dative+accusative, 2-word lists)</li>
 *   <li>Merged-phrase splitter &amp; hybrid-compound traps (separable verbs, MC compounds, capitalized fantasy/proper names)</li>
 *   <li>All 17 contextual grammar rules adversarial traps</li>
 *   <li>English short phrases, Denglisch, dative plural/subjunctive/preterite, Swiss German, and short exclamations</li>
 *   <li>Chat helpers &amp; {@link FamilyFriendlyFilter} (negated insults, Swiss "spasst"/"spassten", names, Scunthorpe, flood FPR, Caps-Lock FPR)</li>
 * </ol>
 */
class AdversarialFalsePositiveTest {
    private static SpellEngine engine;

    private static final List<String> ONLINE_PLAYERS = List.of(
        "Alex", "Mila", "Lukas", "ALEXCRAFT", "Shaista"
    );

    private static final Map<String, int[]> AUDIT_RESULTS = Collections.synchronizedMap(new LinkedHashMap<>());

    // =========================================================================
    // Kat. 1 — Leerzeichen-Shift-Fallen (22 Sätze: 9 gültig + 13 Tippfehler-Traps)
    // =========================================================================
    private static final List<String> CAT1_VALID_PAIRS = List.of(
        "Da ist mein neues Haus",
        "An der Brücke steht ein Turm",
        "Es gibt ein neues Update",
        "Das gibtn gutes Haus",
        "Jop das mache ich gleich",
        "Jap ich komme sofort rüber",
        "Jep das stimmt total",
        "Let us go to the nether",
        "Ich bin in 5 min wieder da"
    );

    private static final List<String> CAT1_FORBIDDEN_SPACE_SHIFT_TRAPS = List.of(
        "Das istn guter Plan",
        "Ich brauche nochn paar Steine",
        "Das hamwa das letzte Mal auch gemacht",
        "Ich mache jab und weiche aus",
        "Das ist für den nserver gedacht",
        "Hallo ihr sei tcool drauf",
        "Und dan nist es dunkel",
        "Ich bin to dmüde heute",
        "Ich glaube das sist falsch",
        "Ich bin bald wide rda",
        "Er hat ddas Haus gebaut",
        "Ich baue nhaus am See",
        "Da, sist mein Hund"
    );

    // =========================================================================
    // Kat. 2 — Komposita-Zusammenzieh-Fallen (26 Sätze -> 0 false compound joins / 0 Issues)
    // =========================================================================
    private static final List<String> CAT2_COMPOUND_JOIN_TRAPS = List.of(
        // Plural-Mengenangaben & Behälter (7)
        "Ich habe zwei Kisten Holz im Lager",
        "Da stehen drei Truhen Stein bereit",
        "Nimm noch zwei Flaschen Wasser mit",
        "Ich hole einen Topf Wasser aus der Küche",
        "Hier ist eine Box Holz für dein Dach",
        "Wir brauchen eine Ladung Stein für die Mauer",
        "Ich habe ein Bündel Holz gesammelt",
        // 3er-/4er-Aufzählungen (4)
        "Mit Holz Stein und Eisen baue ich ein Haus",
        "Ich brauche Sand Stein Glas und Holz",
        "Ich farme Gold Stein Holz und Kohle",
        "Ich habe ein Schwert Bogen und Pfeile dabei",
        // Zeitangaben (4)
        "Wir werden am Abend Zeit haben",
        "Wir wollen am Tag Holz farmen",
        "Ich muss in der Nacht Wasser trinken",
        "Wir wollen am Morgen Brot backen",
        // Ortsangaben (4)
        "Ich gehe im Garten Holz sammeln",
        "Ich muss im Haus Wasser holen",
        "Wir gehen am Fluss Wasser holen",
        "Ich kann auf dem Tisch Bücher stapeln",
        // Nebensätze Subjekt + Objekt (4)
        "Weil der Spieler Holz farmt wird es spät",
        "Wenn mein Freund Zeit hat spielen wir",
        "Wenn der Wald Feuer fängt löschen wir es",
        "Ich schaue ob das Haus Feuer fängt",
        // Dativ + Akkusativ (2)
        "Ich zeige dem Lehrer Bücher aus der Bibliothek",
        "Ich bringe dem Dorf Wasser vom Brunnen",
        // 2-Wort-Antwort (1)
        "Brot Wasser"
    );

    // =========================================================================
    // Kat. 3 — Verschmolzene-Phrasen-Splitter- & Hybrid-Komposita-Fallen (20 Sätze)
    // =========================================================================
    private static final List<String> CAT3_KNOWN_COMPOUNDS_AND_VERBS = List.of(
        "Wer hat den Turm so hochgebaut?",
        "Wir müssen die Höhle schnell zubauen",
        "Lass uns die Brücke zusammenbauen",
        "Morgen können wir an der Burg weiterbauen",
        "Ich spiele am liebsten im Mehrspieler",
        "Wir bauen unten eine neue Slimefarm",
        "Hast du noch einen Slimeblock übrig?",
        "Wir haben endlich die Endfestung gefunden",
        "An meinem Eingang steht eine Pistontür",
        "Die Größe des Baus ist echt beeindruckend"
    );

    private static final List<String> CAT3_UNLISTED_VERBS_AND_PROPER_NAMES = List.of(
        "Ich will hier hochbauen",
        "Bitte nicht den ganzen Weg vollbauen",
        "Wir können die Mine komplett leerfarmen",
        "Ich spiele heute auf Einblock weiter",
        "Unsere Basis liegt in Neuewelt ganz im Norden",
        "Wir treffen uns vor Alteburg am Markt",
        "Der Händler wohnt in Imdorf neben dem Teich",
        "Meine Hütte steht in Amwald am See",
        "Der Weg führt nach Zurburg hinauf",
        "Unser Clan Warma baut heute eine Arena"
    );

    // =========================================================================
    // Kat. 4 — Alle 17 Kontext-Regeln Adversarial-Traps (60 Sätze -> 0 false context issues)
    // =========================================================================
    private static final List<String> CAT4_CONTEXT_RULE_TRAPS = List.of(
        // 1. sahen_sachen (3)
        "Ich meine sahen wir da nicht eben einen Creeper?",
        "Unsere sahen besser aus",
        "Meine sahen gestern besser aus",
        // 2. seid_seit (7)
        "Seit ihr fliegen könnt, macht das noch mehr Spaß",
        "Seit ihr uns helft, sind wir viel schneller",
        "Seit ihr das wisst, passt ihr immer auf",
        "Seit ihr 5 Minuten da seid, läuft alles rund",
        "Kinder seid heute nett!",
        "Seid 5 Minuten bitte leise!",
        "Seid es euch wert!",
        // 3. du_verb (6)
        "Wenn du bis Montag wartest, helfe ich dir",
        "Kletterst du bis oben auf den Turm?",
        "Hey du ist das dein Haus?",
        "Wer gewinnt du oder ich?",
        "Mein Bruder kommt du auch?",
        "Mein Haus brennt du hilf mir!",
        // 4. wir_verb (3)
        "Weil wir das schon bestellt haben, warten wir",
        "Weil wir gut aufgepasst haben, leben wir noch",
        "Wir haben gestern eine große Burg gebaut",
        // 5. ihr_verb (5)
        "Ihr hilft das bestimmt beim Bauen",
        "Aber ihr gibt er immer das beste Schwert",
        "Ihr fällt bestimmt noch eine gute Idee ein",
        "Kommt Alex her und hilft mir?",
        "Kommt da jemand vorbei und hilft uns?",
        // 6. tot_tod (3)
        "Der tot geglaubte Hund kam plötzlich zurück",
        "Ein tot geglaubter Hund wartet am Spawn",
        "Nach dem Tod bin ich direkt am Bett aufgewacht",
        // 7. wieder_wider (4)
        "Er tat es wider meinen Willen",
        "Das geht wider alle Vernunft",
        "Es gibt ein Für und ein Wider",
        "Die Fackeln spiegeln sich im Wasser wider",
        // 8. viel_fiel (5)
        "Wie fiel der Spieler eigentlich vom Dach?",
        "Die Tür fiel zu und blieb geschlossen",
        "Der Schaden fiel größer aus als gedacht",
        "Aus dem Baum fiel Holz auf den Boden",
        "Wirft er viel runter von dem Turm?",
        // 9. war_wahr (3)
        "Wie wahr!",
        "Ich nehme es deutlich wahr",
        "Was wahr war, bleibt auch wahr",
        // 10. mehr_meer (3)
        "Hier ist weit und breit nur noch Meer",
        "Ich mag das Meer als Biom am liebsten",
        "Wir fahren mit dem Boot über das Meer",
        // 11. man_mann (3)
        "Alter man sieht hier nichts!",
        "Mann muss der Server laggen?!",
        "Der alte Mann tauscht gute Bücher",
        // 12. den_denn (3)
        "Ich höre auf denn es wird schon spät",
        "Mach die Tür zu denn es kommen Monster",
        "Ich weiß nicht, was den so wütend macht",
        // 13. wen_wenn (3)
        "Wen du meinst, weiß ich nicht",
        "Keine Ahnung, wen du meinst",
        "Wir halten durch wenn alle helfen",
        // 14. im_ihm (2)
        "Ich habe ihm Wasser gebracht",
        "Ist ihm Eisen egal?",
        // 15. in_ihn (3)
        "Das ist für in die Truhe gedacht",
        "Ich seh in das Haus hinein",
        "Ich habe ihn 2 Stunden gesucht",
        // 16. das_dass (2)
        "Das Schwert, ohne das ich nicht kämpfen kann, liegt da",
        "Ich nehme an dass wir gleich gewinnen",
        // 17. ist_isst (2)
        "Er ist gerade essen",
        "Er ist ein Fisch"
    );

    // =========================================================================
    // Kat. 5 — Englisch, Denglisch, Morphologie, Schweizer Deutsch & Kurz-Nachrichten (18 Sätze)
    // =========================================================================
    private static final List<String> CAT5_STANDARD_SENTENCES = List.of(
        // Englisch (5)
        "I am here",
        "I am fine",
        "I am dead",
        "I am lost",
        "I go now",
        // Denglisch & Verb-Klitik (4)
        "Der Spieler wirkt irgendwie sus",
        "Die neue Rüstung ist ehrlich gesagt ziemlich mid",
        "Pass auf, vor dem Eingang ist eine trap",
        "Ich gehe schnell rüber und hols kurz ab",
        // Dativ-Plural, Konjunktiv & Präteritum (5)
        "Mit den neuen Büchern können wir besser verzaubern",
        "Bei den kleinen Dörfern gibt es oft Schmieden",
        "Es wäre super, wenn du mir kurz helfen könntest",
        "Ich hätte gern noch etwas Holz für das Dach",
        "Gestern liefen wir lange durch die tiefe Höhle",
        // Kurz-Nachricht (1)
        "Hoppala!"
    );

    private static final List<String> CAT5_SWISS_SENTENCES = List.of(
        "Ich wohne an der grossen Strasse draussen",
        "Weisste wo mein Fussball draussen liegt?",
        "Wir geniessen Süssigkeiten und grüssen alle"
    );

    // =========================================================================
    // Kat. 6 — Chat-Helfer & Freundlichkeits-Filter (22 Sätze)
    // =========================================================================
    private static final List<String> CAT6_FILTER_DE_SAFE = List.of(
        "Du bist kein Idiot",
        "Du bist kein Opfer",
        "Wenn du kein Opfer werden willst, bau eine Mauer",
        "Warst du das Opfer vom Griefer?",
        "Ihr seid keine Idioten",
        "Hallo Shaista, kommst du in meine Welt?",
        "Ich habe unsere Server-Regeln auf einer Wixsite gesehen",
        "Ich trinke warmen Kakao neben dem Kaktus",
        "Ein kleiner Maulwurf gräbt unter dem Garten",
        "Ich habe einen Barsch geangelt vor dem langen Marsch",
        "Die Bretter haben saubere Nuten für die Wand"
    );

    private static final List<String> CAT6_FILTER_SWISS_SAFE = List.of(
        "Du spasst doch nur rum, oder?",
        "Wir spassten gestern noch über den Creeper"
    );

    private static final List<String> CAT6_FLOOD_SAFE = List.of(
        "Das kostet 1000000 Taler auf dem Markt",
        "x 1000 z 2000 y 1000 kostet 5000",
        "Warte mal... ich glaube... wir gehen... los...",
        "Soooo cool und jaaa mega!!!",
        "Schau auf https://example.com/#000000 vorbei",
        "Flussschifffahrt und Sauerstoffflasche sind lange Wörter"
    );

    private static final List<String> CAT6_CAPSLOCK_SAFE = List.of(
        "GG WP AFK BRB",
        "Bin AFK, BRB, CU",
        "Hi ALEXCRAFT"
    );

    @BeforeAll
    static void loadEngine() {
        engine = SharedTestEngine.get();
        assertTrue(engine.isReady(), "SharedTestEngine must be ready");
    }

    @BeforeEach
    void configureLanguagePro() {
        SharedTestEngine.resetDefault(engine);
        engine.setStrictness(SpellEngine.Strictness.NORMAL);
        engine.setAdaptiveScaffolding(true);
        engine.setScaffoldingLevel(LearnerProfile.Level.LANGUAGE_PRO.level());
        assertEquals(3, engine.effectiveScaffoldingLevel(),
            "AdversarialFalsePositiveTest must run at scaffoldingLevel=3 (LANGUAGE_PRO)");
    }

    @AfterEach
    void resetAfterEach() {
        SharedTestEngine.resetDefault(engine);
    }

    private static void recordAndPrintRow(String category, int fps, int total) {
        AUDIT_RESULTS.put(category, new int[]{fps, total});
        double fprPct = total == 0 ? 0.0 : (fps * 100.0) / total;
        System.out.printf(Locale.GERMANY, "  [AUDIT] %-46s : %2d / %2d = %4.1f %% FPR%n",
            category, fps, total, fprPct);
    }

    @AfterAll
    static void printSummaryAuditTable() {
        if (AUDIT_RESULTS.isEmpty()) return;
        int totalFps = 0;
        int totalCases = 0;
        System.out.println();
        System.out.println("+------------------------------------------------+--------------+-----------+");
        System.out.println("| AdversarialFalsePositiveTest — Audit Summary   | FP / Total   | FPR       |");
        System.out.println("+------------------------------------------------+--------------+-----------+");
        for (Map.Entry<String, int[]> e : AUDIT_RESULTS.entrySet()) {
            int fp = e.getValue()[0];
            int tot = e.getValue()[1];
            totalFps += fp;
            totalCases += tot;
            double pct = tot == 0 ? 0.0 : (fp * 100.0) / tot;
            System.out.printf(Locale.GERMANY, "| %-46s | %4d / %-5d | %6.1f %%  |%n",
                e.getKey(), fp, tot, pct);
        }
        System.out.println("+------------------------------------------------+--------------+-----------+");
        double overallPct = totalCases == 0 ? 0.0 : (totalFps * 100.0) / totalCases;
        System.out.printf(Locale.GERMANY, "| %-46s | %4d / %-5d | %6.1f %%  |%n",
            "GESAMT", totalFps, totalCases, overallPct);
        System.out.println("+------------------------------------------------+--------------+-----------+");
    }

    @Test
    void category1_spaceShiftTraps() {
        List<String> failures = new ArrayList<>();
        int total = CAT1_VALID_PAIRS.size() + CAT1_FORBIDDEN_SPACE_SHIFT_TRAPS.size();

        for (String sentence : CAT1_VALID_PAIRS) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            if (!issues.isEmpty()) {
                failures.add("Valid sentence falsely flagged: '" + sentence + "' -> " + issues);
            }
        }

        for (String sentence : CAT1_FORBIDDEN_SPACE_SHIFT_TRAPS) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            boolean hasForbiddenSpaceShift = issues.stream()
                .anyMatch(iss -> !iss.joinedCompound() && iss.typed().contains(" "));
            if (hasForbiddenSpaceShift) {
                failures.add("Forbidden space-shift span triggered on: '" + sentence + "' -> " + issues);
            }
        }

        recordAndPrintRow("Kat. 1 — Leerzeichen-Shift-Fallen", failures.size(), total);
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " Kat. 1 failure(s):\n" + String.join("\n", failures));
    }

    @Test
    void category2_compoundJoinTraps() {
        List<String> failures = new ArrayList<>();
        int total = CAT2_COMPOUND_JOIN_TRAPS.size();

        for (String sentence : CAT2_COMPOUND_JOIN_TRAPS) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            if (!issues.isEmpty()) {
                failures.add("False compound join / issue on: '" + sentence + "' -> " + issues);
            }
        }

        recordAndPrintRow("Kat. 2 — Komposita-Zusammenzieh-Fallen", failures.size(), total);
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " Kat. 2 failure(s):\n" + String.join("\n", failures));
    }

    @Test
    void category3_mergedPhraseSplitterAndHybridCompoundTraps() {
        List<String> failures = new ArrayList<>();
        int total = CAT3_KNOWN_COMPOUNDS_AND_VERBS.size() + CAT3_UNLISTED_VERBS_AND_PROPER_NAMES.size();

        for (String sentence : CAT3_KNOWN_COMPOUNDS_AND_VERBS) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            if (!issues.isEmpty()) {
                failures.add("Known compound/verb falsely flagged: '" + sentence + "' -> " + issues);
            }
        }

        for (String sentence : CAT3_UNLISTED_VERBS_AND_PROPER_NAMES) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            boolean hasFalseMultiWordSplit = issues.stream()
                .flatMap(iss -> iss.suggestions().stream())
                .anyMatch(s -> s.word().contains(" "));
            boolean hasFalseCompoundJoin = issues.stream().anyMatch(SpellEngine.Issue::joinedCompound);
            if (hasFalseMultiWordSplit || hasFalseCompoundJoin) {
                failures.add("False multi-word split/join on: '" + sentence + "' -> " + issues);
            }
        }

        recordAndPrintRow("Kat. 3 — Splitter- & Hybrid-Komposita-Fallen", failures.size(), total);
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " Kat. 3 failure(s):\n" + String.join("\n", failures));
    }

    @Test
    void category4_all17ContextRulesAdversarialTraps() {
        List<String> failures = new ArrayList<>();
        int total = CAT4_CONTEXT_RULE_TRAPS.size();

        for (String sentence : CAT4_CONTEXT_RULE_TRAPS) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            if (!issues.isEmpty()) {
                failures.add("False context/spelling issue on: '" + sentence + "' -> " + issues);
            }
        }

        recordAndPrintRow("Kat. 4 — Alle 17 Kontext-Regeln Traps", failures.size(), total);
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " Kat. 4 failure(s):\n" + String.join("\n", failures));
    }

    @Test
    void category5_englishDenglischMorphologySwissAndShortMessages() {
        List<String> failures = new ArrayList<>();
        int total = CAT5_STANDARD_SENTENCES.size() + CAT5_SWISS_SENTENCES.size();

        for (String sentence : CAT5_STANDARD_SENTENCES) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
            if (!issues.isEmpty()) {
                failures.add("False positive in Kat. 5 (DE/EN): '" + sentence + "' -> " + issues);
            }
        }

        engine.setSwissGerman(true);
        try {
            for (String sentence : CAT5_SWISS_SENTENCES) {
                List<SpellEngine.Issue> issues = engine.checkMessage(sentence, ONLINE_PLAYERS);
                if (!issues.isEmpty()) {
                    failures.add("False positive in Kat. 5 (Swiss): '" + sentence + "' -> " + issues);
                }
            }
        } finally {
            engine.setSwissGerman(false);
        }

        recordAndPrintRow("Kat. 5 — EN/Denglisch/Morphologie/CH/Kurz", failures.size(), total);
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " Kat. 5 failure(s):\n" + String.join("\n", failures));
    }

    @Test
    void category6_chatHelpersAndFamilyFriendlyFilter() {
        List<String> failures = new ArrayList<>();
        int total = CAT6_FILTER_DE_SAFE.size()
            + CAT6_FILTER_SWISS_SAFE.size()
            + CAT6_FLOOD_SAFE.size()
            + CAT6_CAPSLOCK_SAFE.size();

        for (String sentence : CAT6_FILTER_DE_SAFE) {
            Optional<FamilyFriendlyFilter.Warning> warn =
                FamilyFriendlyFilter.check(sentence, FamilyFriendlyFilter.FilterMode.ALL);
            if (warn.isPresent()) {
                failures.add("False FamilyFriendlyFilter warning (DE): '" + sentence + "' -> " + warn.get());
            }
        }

        engine.setSwissGerman(true);
        try {
            for (String sentence : CAT6_FILTER_SWISS_SAFE) {
                Optional<FamilyFriendlyFilter.Warning> warn =
                    FamilyFriendlyFilter.check(sentence, FamilyFriendlyFilter.FilterMode.ALL);
                if (warn.isPresent()) {
                    failures.add("False FamilyFriendlyFilter warning (CH): '" + sentence + "' -> " + warn.get());
                }
            }
        } finally {
            engine.setSwissGerman(false);
        }

        for (String sentence : CAT6_FLOOD_SAFE) {
            if (ChatTextHelpers.isCharacterFlood(sentence)) {
                failures.add("False isCharacterFlood banner on: '" + sentence + "'");
            }
        }

        for (String sentence : CAT6_CAPSLOCK_SAFE) {
            if (ChatTextHelpers.isAccidentalCapsLock(sentence, ONLINE_PLAYERS)) {
                failures.add("False isAccidentalCapsLock banner on: '" + sentence + "'");
            }
        }

        recordAndPrintRow("Kat. 6 — Chat-Helfer & Freundlichkeits-Filter", failures.size(), total);
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " Kat. 6 failure(s):\n" + String.join("\n", failures));
    }

    @Test
    void corpusMeetsMinimumAdversarialSentenceCount() {
        Set<String> allUnique = new LinkedHashSet<>();
        allUnique.addAll(CAT1_VALID_PAIRS);
        allUnique.addAll(CAT1_FORBIDDEN_SPACE_SHIFT_TRAPS);
        allUnique.addAll(CAT2_COMPOUND_JOIN_TRAPS);
        allUnique.addAll(CAT3_KNOWN_COMPOUNDS_AND_VERBS);
        allUnique.addAll(CAT3_UNLISTED_VERBS_AND_PROPER_NAMES);
        allUnique.addAll(CAT4_CONTEXT_RULE_TRAPS);
        allUnique.addAll(CAT5_STANDARD_SENTENCES);
        allUnique.addAll(CAT5_SWISS_SENTENCES);
        allUnique.addAll(CAT6_FILTER_DE_SAFE);
        allUnique.addAll(CAT6_FILTER_SWISS_SAFE);
        allUnique.addAll(CAT6_FLOOD_SAFE);
        allUnique.addAll(CAT6_CAPSLOCK_SAFE);

        assertTrue(allUnique.size() >= 140,
            () -> "Expected at least 140 unique adversarial sentences, found " + allUnique.size());
    }
}
