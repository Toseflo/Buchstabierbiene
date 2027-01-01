package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive JUnit 5 test suite for Buchstabierbiene's contextual grammar rules,
 * ruleId/ruleHint metadata, compound-join bugfixes, English proper-noun casing guard,
 * and false-positive protection.
 */
class ContextRulesTest {
    private static SpellEngine engine;

    @BeforeAll
    static void loadEngine() {
        engine = SharedTestEngine.get();
        assertTrue(engine.isReady(), "SpellEngine must load cleanly from bundled resources");
    }

    @BeforeEach
    void resetEngine() {
        SharedTestEngine.resetDefault(engine);
    }

    private static SpellEngine.Issue assertRuleFix(
            String message, String expectedTyped, String expectedWord, String expectedRuleId, String expectedRuleHint) {
        return assertRuleFix(message, List.of(), expectedTyped, expectedWord, expectedRuleId, expectedRuleHint);
    }

    private static SpellEngine.Issue assertRuleFix(
            String message, Collection<String> players, String expectedTyped,
            String expectedWord, String expectedRuleId, String expectedRuleHint) {
        List<SpellEngine.Issue> issues = engine.checkMessage(message, players);
        SpellEngine.Issue match = issues.stream()
            .filter(iss -> iss.typed().equals(expectedTyped))
            .findFirst()
            .orElse(null);
        assertNotNull(match, () -> "Expected issue for '" + expectedTyped + "' in '" + message + "', got " + issues);
        assertFalse(match.suggestions().isEmpty(), () -> "Expected suggestion for '" + expectedTyped + "' in '" + message + "'");
        assertEquals(expectedWord, match.suggestions().get(0).word(),
            () -> "Wrong replacement for '" + expectedTyped + "' in '" + message + "', got " + match.suggestions());
        assertEquals(expectedRuleId, match.ruleId(),
            () -> "Wrong ruleId for '" + expectedTyped + "' in '" + message + "'");
        assertEquals(expectedRuleHint, match.ruleHint(),
            () -> "Wrong ruleHint for '" + expectedTyped + "' in '" + message + "'");
        return match;
    }

    private static void assertNoIssues(String... sentences) {
        assertNoIssues(List.of(), sentences);
    }

    private static void assertNoIssues(Collection<String> players, String... sentences) {
        for (String s : sentences) {
            List<SpellEngine.Issue> issues = engine.checkMessage(s, players);
            assertTrue(issues.isEmpty(), () -> "False positive on valid sentence '" + s + "': " + issues);
        }
    }

    @Test
    void bugfix1_wanKomtNotJoinedWhileRealCompoundsStillJoin() {
        List<SpellEngine.Issue> issues = engine.checkMessage("wan komt er", List.of());
        assertTrue(issues.stream().noneMatch(SpellEngine.Issue::joinedCompound),
            () -> "'wan komt' must NOT be joined into 'ankommt', got " + issues);
        assertTrue(issues.stream().anyMatch(i -> i.typed().equals("wan")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("wann")),
            () -> "'wan' should suggest 'wann', got " + issues);
        assertTrue(issues.stream().anyMatch(i -> i.typed().equals("komt")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("kommt")),
            () -> "'komt' should suggest 'kommt', got " + issues);

        List<SpellEngine.Issue> twoWord = engine.checkMessage("wan komt", List.of());
        assertTrue(twoWord.stream().noneMatch(SpellEngine.Issue::joinedCompound),
            () -> "'wan komt' (2 words) must NOT be joined, got " + twoWord);

        // P0: never merge non-nouns / strong single-word typos into bizarre compounds
        List<SpellEngine.Issue> wirKomt = engine.checkMessage("wir komt gleich", List.of());
        assertTrue(wirKomt.stream().noneMatch(SpellEngine.Issue::joinedCompound),
            () -> "'wir komt' must NOT join to 'Wirrkomet', got " + wirKomt);
        assertTrue(wirKomt.stream().anyMatch(i -> i.typed().equals("komt")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("kommt")),
            () -> "'komt' must suggest 'kommt', got " + wirKomt);

        for (String nonCompound : new String[]{"mal schaun", "dan kann ich", "warte kurtz bitte"}) {
            List<SpellEngine.Issue> nc = engine.checkMessage(nonCompound, List.of());
            assertTrue(nc.stream().noneMatch(SpellEngine.Issue::joinedCompound),
                () -> "'" + nonCompound + "' must NOT be joined as a compound, got " + nc);
        }

        // Existing real split compounds must still join cleanly
        String[][] realJoins = {
            {"feuer seug", "Feuerzeug"},
            {"klasen spreser", "Klassensprecher"},
            {"lebens gefa", "Lebensgefahr"},
            {"fer gessen", "vergessen"}
        };
        for (String[] tc : realJoins) {
            List<SpellEngine.Issue> joined = engine.checkMessage("ich habe " + tc[0], List.of());
            assertTrue(joined.stream().anyMatch(i -> i.joinedCompound()
                    && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals(tc[1])),
                () -> "Split compound '" + tc[0] + "' must still join to '" + tc[1] + "', got " + joined);
        }
    }

    @Test
    void bugfix2_englishProperNounMaineDoesNotMaskLowercaseGerman() {
        // First accept capitalized "Maine" so cache-poisoning regression is directly tested!
        assertTrue(engine.isAccepted("Maine", Set.of()), "Capitalized English proper noun 'Maine' should be accepted");
        assertFalse(engine.isAccepted("maine", Set.of()), "Lowercase 'maine' must NOT be accepted via English proper noun or cache");
        List<SpellEngine.Suggestion> sugs = engine.suggest("maine");
        assertFalse(sugs.isEmpty());
        assertEquals("meine", sugs.get(0).word(), "'maine' must suggest 'meine'");
        List<SpellEngine.Issue> hatMaine = engine.checkMessage("er hat maine sachen", List.of());
        assertTrue(hatMaine.stream().anyMatch(i -> i.typed().equals("maine")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("meine")),
            () -> "'er hat maine sachen' must still flag 'maine' -> 'meine', got " + hatMaine);

        // P1: English language/country names in clear English context must pass cleanly
        assertNoIssues(
            "speak german",
            "from germany",
            "not english",
            "can you speak german"
        );
    }

    @Test
    void bugfix3_meineAndMaineSahenSuggestSachen() {
        assertRuleFix("wo sind meine sahen", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");
        assertRuleFix("deine sahen sind weg", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");
        assertRuleFix("er hat seine sahen geholt", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");
        assertRuleFix("unsere sahen sind hier", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");
        assertRuleFix("eure sahen liegen da", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");

        // Misspelled possessive + "sahen" must fix BOTH words!
        List<SpellEngine.Issue> maineSahen = engine.checkMessage("wo sind maine sahen", List.of());
        assertTrue(maineSahen.stream().anyMatch(i -> i.typed().equals("maine")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equals("meine")),
            () -> "'maine' must suggest 'meine', got " + maineSahen);
        assertRuleFix("wo sind maine sahen", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");
        assertRuleFix("daine sahen sind hier", "sahen", "Sachen", "sahen_sachen", "Sachen (mit ch)");

        // Valid verb "sahen" must stay completely quiet
        assertNoIssues(
            "wir sahen den drachen",
            "sie sahen ein haus",
            "alle sahen ihn",
            "die sahen das auch"
        );
    }

    @Test
    void rule1_seidSeitHardened() {
        assertRuleFix("wo seit ihr", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("ihr seit cool", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("seit ihr da", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("Seit ihr da", "Seit", "Seid", "seid_seit", "von „sein“");
        assertRuleFix("seit leise bitte", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("bitte seit nett", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("leute seit vorsichtig", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("und seit pünktlich", "seit", "seid", "seid_seit", "von „sein“");

        assertRuleFix("seid ich hier spiele", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid wir da sind", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid er weg ist", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid sommer spiele ich", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid weihnachten bin ich da", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid ferien haben wir zeit", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid über 2 stunden", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid fast 3 jahren", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid ca. 5 minuten", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid ner stunde", "seid", "seit", "seid_seit", "bei Zeit");
        assertRuleFix("seid nem tag", "seid", "seit", "seid_seit", "bei Zeit");

        assertNoIssues(
            "ihr seid cool",
            "wo seid ihr",
            "seid ihr da",
            "ihr seid gestern gekommen",
            "Seid heute pünktlich!",
            "seit ihr da seid macht es Spaß",
            "ich helfe ihr seit gestern",
            "seit sommer spiele ich hier",
            "seit über 2 stunden"
        );
    }

    @Test
    void rule2_duVerbHasRuleMetadata() {
        assertRuleFix("du macht das gut", "macht", "machst", "du_verb", "du → -st");
        assertRuleFix("du ist nett", "ist", "bist", "du_verb", "du → -st");
        assertRuleFix("wo bis du", "bis", "bist", "du_verb", "du → -st");
        assertRuleFix("was spiel du", "spiel", "spielst", "du_verb", "du → -st");

        assertNoIssues(
            "du machst das gut",
            "hast du bestellt",
            "bist du verwirrt",
            "er kommt du auch",
            "das stimmt du hast recht",
            "stimmt du hast recht",
            "Mach du das!",
            "ich warte bis du kommst",
            "Und du seit 16 Minuten",
            "das witzige ist du bist da",
            "was er gesagt hat du weißt es",
            "was ist du heute",
            "B ist du gut",
            "wo b ist du",
            "weil du nervt gesagt hast",
            "ich hoffe das gleich der spieler kommt du auch"
        );
    }

    @Test
    void rule3_wirVerbAndIhrVowelChange() {
        // wir + verb
        assertRuleFix("wir ist da", "ist", "sind", "wir_verb", "wir → -en");
        assertRuleFix("wir seid bereit", "seid", "sind", "wir_verb", "wir → -en");
        assertRuleFix("wir hat zeit", "hat", "haben", "wir_verb", "wir → -en");
        assertRuleFix("wir habt holz", "habt", "haben", "wir_verb", "wir → -en");
        assertRuleFix("wir kann bauen", "kann", "können", "wir_verb", "wir → -en");
        assertRuleFix("wir will spielen", "will", "wollen", "wir_verb", "wir → -en");
        assertRuleFix("wir muss los", "muss", "müssen", "wir_verb", "wir → -en");
        assertRuleFix("wir darf rein", "darf", "dürfen", "wir_verb", "wir → -en");
        assertRuleFix("wir wird gewinnen", "wird", "werden", "wir_verb", "wir → -en");
        assertRuleFix("wir war da", "war", "waren", "wir_verb", "wir → -en");
        assertRuleFix("wir spielt minecraft", "spielt", "spielen", "wir_verb", "wir → -en");
        assertRuleFix("und wir macht das", "macht", "machen", "wir_verb", "wir → -en");
        assertRuleFix("wir geht jetzt", "geht", "gehen", "wir_verb", "wir → -en");
        assertRuleFix("wir baut ein haus", "baut", "bauen", "wir_verb", "wir → -en");

        assertNoIssues(
            "wir spielen minecraft",
            "wir sind bereit",
            "wir haben jetzt zeit",
            "wir nicht",
            "wir jetzt",
            "wir mit dir",
            "haben wir gespielt",
            "sind wir bereit",
            "weil wir überlebt haben",
            "wir waren da",
            "wir ist so warm"
        );

        // 2nd-person plural vowel-change (ihr_verb)
        assertRuleFix("kommt her und hilft mir", "hilft", "helft", "ihr_verb", "ihr → Plural");
        assertRuleFix("hey leute kommt her und hilft mir", "hilft", "helft", "ihr_verb", "ihr → Plural");
        assertRuleFix("bitte kommt mal her und gibt mir holz", "gibt", "gebt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr hilft mir", "hilft", "helft", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr gibt mir eisen", "gibt", "gebt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr nimmt das holz", "nimmt", "nehmt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr isst brot", "isst", "esst", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr sieht den turm", "sieht", "seht", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr liest den chat", "liest", "lest", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr spricht zu laut", "spricht", "sprecht", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr trifft ihn", "trifft", "trefft", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr wirft den ball", "wirft", "werft", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr vergisst es", "vergisst", "vergesst", "ihr_verb", "ihr → Plural");
        assertRuleFix("Habt ihr Angst, dass ihr stirbt", "stirbt", "sterbt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr fährt zu schnell", "fährt", "fahrt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr läuft weg", "läuft", "lauft", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr schläft schon", "schläft", "schlaft", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr trägt holz", "trägt", "tragt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr bricht den block", "bricht", "brecht", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr fällt runter", "fällt", "fallt", "ihr_verb", "ihr → Plural");
        assertRuleFix("ihr schlägt mich", "schlägt", "schlagt", "ihr_verb", "ihr → Plural");

        // Critical guards for coordinated imperative & dative "ihr"
        assertNoIssues(
            List.of("Tim"),
            "mama kommt her und hilft mir",
            "er kommt her und hilft mir",
            "tim kommt her und hilft mir",
            "wer kommt und hilft mir",
            "kommt er her und hilft mir",
            "er hilft ihr",
            "ich glaube ihr hilft das",
            "kommt her und helft mir",
            "ihr helft mir"
        );
    }

    @Test
    void rule4_totAndTod() {
        assertRuleFix("ich bin tod", "tod", "tot", "tot_tod", "Wie? (tote)");
        assertRuleFix("ich bin Tod", "Tod", "tot", "tot_tod", "Wie? (tote)");
        assertRuleFix("er ist fast tod", "tod", "tot", "tot_tod", "Wie? (tote)");
        assertRuleFix("wir sind gleich tod", "tod", "tot", "tot_tod", "Wie? (tote)");
        assertRuleFix("fast tod", "tod", "tot", "tot_tod", "Wie? (tote)");
        assertRuleFix("mach ihn tod", "tod", "tot", "tot_tod", "Wie? (tote)");
        assertRuleFix("hau mich tod", "tod", "tot", "tot_tod", "Wie? (tote)");

        assertRuleFix("das war mein tot", "tot", "Tod", "tot_tod", "der Tod");
        assertRuleFix("mein tot war dumm", "tot", "Tod", "tot_tod", "der Tod");
        assertRuleFix("nach dem tot", "tot", "Tod", "tot_tod", "der Tod");
        assertRuleFix("vor dem tot habe ich angst", "tot", "Tod", "tot_tod", "der Tod");

        assertNoIssues(
            "ich bin tot",
            "er ist fast tot",
            "das ist der tod",
            "mein Tod war lustig",
            "nach dem Tod",
            "er will ihn tot machen"
        );
    }

    @Test
    void rule5_wiederAndWider() {
        assertRuleFix("ich bin wider da", "wider", "wieder", "wieder_wider", "noch mal (ie)");
        assertRuleFix("Wider gewonnen", "Wider", "Wieder", "wieder_wider", "noch mal (ie)");
        assertRuleFix("schon wider gestorben", "wider", "wieder", "wieder_wider", "noch mal (ie)");

        assertNoIssues(
            "ich bin wieder da",
            "wider erwarten hat es geklappt",
            "wider willen ging er mit",
            "wider besseres wissen",
            "das für und wider"
        );
    }

    @Test
    void rule6_vielAndFiel() {
        assertRuleFix("zu fiel holz", "fiel", "viel", "viel_fiel", "Menge (v)");
        assertRuleFix("so fiel glück", "fiel", "viel", "viel_fiel", "Menge (v)");
        assertRuleFix("wie fiel kostet das", "fiel", "viel", "viel_fiel", "Menge (v)");
        assertRuleFix("das ist fiel besser", "fiel", "viel", "viel_fiel", "Menge (v)");
        assertRuleFix("fiel spaß euch", "fiel", "viel", "viel_fiel", "Menge (v)");
        assertRuleFix("das ist fiel zu schwer", "fiel", "viel", "viel_fiel", "Menge (v)");

        assertRuleFix("ich viel runter", "viel", "fiel", "viel_fiel", "von „fallen“");
        assertRuleFix("er viel ins wasser", "viel", "fiel", "viel_fiel", "von „fallen“");
        assertRuleFix("sie viel in die lava", "viel", "fiel", "viel_fiel", "von „fallen“");
        assertRuleFix("er viel vom baum", "viel", "fiel", "viel_fiel", "von „fallen“");
        assertRuleFix("es viel auf den boden", "viel", "fiel", "viel_fiel", "von „fallen“");

        assertNoIssues(
            "viel spaß",
            "ich habe viel holz",
            "er fiel runter",
            "er fiel ins wasser",
            "er fiel zu boden",
            "wie fiel er runter"
        );
    }

    @Test
    void rule7_warAndWahr() {
        assertRuleFix("ich wahr da", "wahr", "war", "war_wahr", "von „sein“");
        assertRuleFix("er wahr afk", "wahr", "war", "war_wahr", "von „sein“");
        assertRuleFix("das wahr cool", "wahr", "war", "war_wahr", "von „sein“");
        assertRuleFix("wo wahr er", "wahr", "war", "war_wahr", "von „sein“");
        assertRuleFix("wahr das gut", "wahr", "war", "war_wahr", "von „sein“");

        assertRuleFix("das ist war", "war", "wahr", "war_wahr", "Wahrheit (h)");
        assertRuleFix("das ist nicht war", "war", "wahr", "war_wahr", "Wahrheit (h)");
        assertRuleFix("das ist gar nicht war", "war", "wahr", "war_wahr", "Wahrheit (h)");
        assertRuleFix("ist das wirklich war?", "war", "wahr", "war_wahr", "Wahrheit (h)");
        assertRuleFix("das kann nicht war sein", "war", "wahr", "war_wahr", "Wahrheit (h)");

        assertNoIssues(
            "ich war da",
            "das ist wahr",
            "das ist gar nicht wahr",
            "ist das echt wahr?",
            "was wahr ist bleibt wahr",
            "das war nicht ich"
        );
    }

    @Test
    void rule8_mehrAndMeer() {
        assertRuleFix("ich schwimme im mehr", "mehr", "Meer", "mehr_meer", "Wasser (ee)");
        assertRuleFix("wir fahren ans mehr", "mehr", "Meer", "mehr_meer", "Wasser (ee)");
        assertRuleFix("auf dem mehr ist ein boot", "mehr", "Meer", "mehr_meer", "Wasser (ee)");
        assertRuleFix("er fällt ins mehr", "mehr", "Meer", "mehr_meer", "Wasser (ee)");

        assertRuleFix("ich habe nicht meer", "meer", "mehr", "mehr_meer", "Menge (h)");
        assertRuleFix("ich will noch meer", "meer", "mehr", "mehr_meer", "Menge (h)");
        assertRuleFix("ich habe meer als du", "meer", "mehr", "mehr_meer", "Menge (h)");
        assertRuleFix("immer Meer blöcke", "Meer", "mehr", "mehr_meer", "Menge (h)");

        assertNoIssues(
            "ich schwimme im Meer",
            "hier ist kein meer",
            "viel meer",
            "ich habe nicht mehr",
            "mehr als genug"
        );
    }

    @Test
    void rule9_manAndMann() {
        assertRuleFix("wenn mann springt", "mann", "man", "man_mann", "allgemein (n)");
        assertRuleFix("wie macht mann das", "mann", "man", "man_mann", "allgemein (n)");
        assertRuleFix("kann mann hier bauen", "mann", "man", "man_mann", "allgemein (n)");
        assertRuleFix("mann kann hier fliegen", "mann", "man", "man_mann", "allgemein (n)");
        assertRuleFix("aber Mann muss aufpassen", "Mann", "man", "man_mann", "allgemein (n)");

        assertRuleFix("da ist ein man", "man", "Mann", "man_mann", "der Mann (nn)");
        assertRuleFix("ein man steht vor der tür", "man", "Mann", "man_mann", "der Mann (nn)");
        assertRuleFix("ein alter man", "man", "Mann", "man_mann", "der Mann (nn)");
        assertRuleFix("mein man ist da", "man", "Mann", "man_mann", "der Mann (nn)");

        assertNoIssues(
            "komm schon mann!",
            "och mann",
            "mann ist das cool",
            "mann war das schwer",
            "mann kann ich mitspielen",
            "der mann hat ein schwert",
            "man kann hier bauen",
            "er steigt ein man sieht ihn",
            "das kann oben sein man kann da hoch",
            "kann durchaus sein man ist da"
        );
    }

    @Test
    void rule10_denAndDenn() {
        assertRuleFix("in denn chat", "denn", "den", "den_denn", "Artikel (n)");
        assertRuleFix("für denn server", "denn", "den", "den_denn", "Artikel (n)");
        assertRuleFix("komm auf denn berg", "denn", "den", "den_denn", "Artikel (n)");

        assertRuleFix("warum den?", "den", "denn", "den_denn", "Frage / Grund");
        assertRuleFix("warum den schon wieder", "den", "denn", "den_denn", "Frage / Grund");
        assertRuleFix("was den noch", "den", "denn", "den_denn", "Frage / Grund");
        assertRuleFix("was ist das den?", "den", "denn", "den_denn", "Frage / Grund");
        assertRuleFix("was machst du den?", "den", "denn", "den_denn", "Frage / Grund");
        assertRuleFix("wo bist du den?", "den", "denn", "den_denn", "Frage / Grund");
        assertRuleFix("wo seid ihr den", "den", "denn", "den_denn", "Frage / Grund");

        assertNoIssues(
            "Auf denn!",
            "kennst du den?",
            "hast du den?",
            "wo hast du den?",
            "der spieler den ich meine",
            "ich kenne den block",
            "warum denn?"
        );
    }

    @Test
    void rule11_wenAndWenn() {
        assertRuleFix("für wenn ist das", "wenn", "wen", "wen_wenn", "wen? (Person)");
        assertRuleFix("gegen wenn spielen wir", "wenn", "wen", "wen_wenn", "wen? (Person)");
        assertRuleFix("wenn meinst du", "wenn", "wen", "wen_wenn", "wen? (Person)");
        assertRuleFix("wenn suchst du", "wenn", "wen", "wen_wenn", "wen? (Person)");

        assertRuleFix("wen ich komme", "wen", "wenn", "wen_wenn", "falls (nn)");
        assertRuleFix("immer wen du da bist", "wen", "wenn", "wen_wenn", "falls (nn)");
        assertRuleFix("und wen er fragt", "wen", "wenn", "wen_wenn", "falls (nn)");

        assertNoIssues(
            "ohne wenn und aber",
            "ohne wenn es regnet",
            "kannst zuschauen wenn willst",
            "sag mir wen du meinst",
            "ich weiß nicht wen er meint",
            "Sag mir bitte, wen wir noch einladen sollen",
            "Ich habe vergessen, wen er gestern gefragt hat",
            "und wen sie gehören",
            "wen meinst du",
            "wenn ich komme"
        );
    }

    @Test
    void rule12_imIhmAndInIhn() {
        assertRuleFix("ich spiele mit im", "im", "ihm", "im_ihm", "Person (h)");
        assertRuleFix("geh zu im", "im", "ihm", "im_ihm", "Person (h)");
        assertRuleFix("gib im das", "im", "ihm", "im_ihm", "Person (h)");
        assertRuleFix("sag im bescheid", "im", "ihm", "im_ihm", "Person (h)");
        assertRuleFix("hilf im mal", "im", "ihm", "im_ihm", "Person (h)");
        assertRuleFix("das gehört im", "im", "ihm", "im_ihm", "Person (h)");

        assertRuleFix("er ist ihm nether", "ihm", "im", "im_ihm", "Ort");
        assertRuleFix("ich bin ihm chat", "ihm", "im", "im_ihm", "Ort");
        assertRuleFix("er sitzt ihm auto", "ihm", "im", "im_ihm", "Ort");
        assertRuleFix("er ist ihm urlaub", "ihm", "im", "im_ihm", "Ort");

        assertRuleFix("das ist für in", "in", "ihn", "in_ihn", "Person (h)");
        assertRuleFix("ohne in gehe ich nicht", "in", "ihn", "in_ihn", "Person (h)");
        assertRuleFix("kill in bitte", "in", "ihn", "in_ihn", "Person (h)");
        assertRuleFix("ich kenn in schon", "in", "ihn", "in_ihn", "Person (h)");
        assertRuleFix("frag in mal", "in", "ihn", "in_ihn", "Person (h)");

        assertRuleFix("ich geh ihn die höhle", "ihn", "in", "in_ihn", "Ort");
        assertRuleFix("wohnt ihn meinem haus", "ihn", "in", "in_ihn", "Ort");
        assertRuleFix("er fällt ihn die lava", "ihn", "in", "in_ihn", "Ort");
        assertRuleFix("komme ihn 5 minuten", "ihn", "in", "in_ihn", "Ort");
        assertRuleFix("ihn minecraft bauen", "ihn", "in", "in_ihn", "Ort");

        assertNoIssues(
            List.of("Minera"),
            "Gestern ist sie ohne in Minera rumgerannt"
        );

        assertNoIssues(
            "ich schreib im chat",
            "er ist mit im team",
            "wir haben das mit im sortiment",
            "das liegt vor im inventar",
            "lass in /ch l schreiben",
            "er ist ihm böse",
            "ich bin ihm dankbar",
            "gib ihm wasser",
            "gib ihm im chat bescheid",
            "ich seh in der höhle nichts",
            "um in die stadt zu gehen",
            "ich kenne ihn",
            "frag ihn mal",
            "ich sehe ihn im chat"
        );
    }

    @Test
    void rule13_tierB_dasDassAndIstIsst() {
        assertRuleFix("dass ist cool", "dass", "das", "das_dass", "Artikel / dieses");
        assertRuleFix("dass stimmt", "dass", "das", "das_dass", "Artikel / dieses");
        assertRuleFix("was ist dass", "dass", "das", "das_dass", "Artikel / dieses");
        assertRuleFix("für dass haus", "dass", "das", "das_dass", "Artikel / dieses");

        assertRuleFix("danke das du hilfst", "das", "dass", "das_dass", "Verbinder (ss)");
        assertRuleFix("schade das er weg ist", "das", "dass", "das_dass", "Verbinder (ss)");
        assertRuleFix("sorry das ich spät bin", "das", "dass", "das_dass", "Verbinder (ss)");
        assertRuleFix("tut mir leid das ich zu spät bin", "das", "dass", "das_dass", "Verbinder (ss)");

        assertNoIssues(
            "das ist cool",
            "ich hoffe dass du kommst",
            "danke das ist nett",
            "sorry das war ich",
            "das buch das ich lese",
            "ich weiß das"
        );

        assertRuleFix("was isst los", "isst", "ist", "ist_isst", "von „sein“");
        assertRuleFix("wie spät isst es", "isst", "ist", "ist_isst", "von „sein“");
        assertRuleFix("er isst afk", "isst", "ist", "ist_isst", "von „sein“");
        assertRuleFix("er isst schon gegangen", "isst", "ist", "ist_isst", "von „sein“");
        assertRuleFix("mein schwert isst kaputt", "isst", "ist", "ist_isst", "von „sein“");
        assertRuleFix("er isst gegangen", "isst", "ist", "ist_isst", "von „sein“");

        assertRuleFix("er ist einen apfel", "ist", "isst", "ist_isst", "von „essen“");
        assertRuleFix("sie ist brot", "ist", "isst", "ist_isst", "von „essen“");
        assertRuleFix("man ist kuchen", "ist", "isst", "ist_isst", "von „essen“");
        assertRuleFix("man ist hier kuchen", "ist", "isst", "ist_isst", "von „essen“");
        assertRuleFix("er ist mein steak", "ist", "isst", "ist_isst", "von „essen“");

        assertNoIssues(
            "er isst einen apfel",
            "er isst schon brot",
            "sie ist online",
            "das ist ein apfel",
            "es ist ein kuchen",
            "er ist am essen",
            "was ist los"
        );
    }

    @Test
    void p1_validCompoundJoinHardeningNoFalsePositives() {
        assertNoIssues(
            "hilfe hilfe",
            "werte herr",
            "gib ihm im chat bescheid",
            "am spawn tinte kaufen",
            "auf dem server schärfe kaufen",
            "ob der server schärfe 5 zulässt",
            "am eingang eimer holen",
            "in ruhe farm bauen",
            "eine art haus",
            "eine sorte stein",
            "im unterricht rum laufen",
            "spawn leute sind nett",
            "Dias Spitzhacke",
            "pvp welt",
            "tnt farm",
            "tschüss drache",
            "ich habe schwert axt dabei",
            "ich baue Dekoobjekte und Dekoköpfe",
            "hast du Dekoblöcke oder eine Itemkiste",
            "das ist eine Autofarm an der Biomgrenze"
        );
    }

    @Test
    void heldOutTop1CompoundAndMergedPhraseRepairs() {
        String[][] expectedTop1 = {
            {"gutenacht", "gute Nacht"},
            {"leuchturm", "Leuchtturm"},
            {"diamabten", "Diamanten"},
            {"lieblingsfarbr", "Lieblingsfarbe"},
            {"fusbal", "Fußball"},
            {"schnebal", "Schneeball"},
            {"Racelette", "Raclette"},
            {"Raclett", "Raclette"},
            {"Raklette", "Raclette"}
        };
        for (String[] tc : expectedTop1) {
            List<SpellEngine.Suggestion> sugs = engine.suggest(tc[0]);
            assertFalse(sugs.isEmpty(), () -> "Expected non-empty suggestions for '" + tc[0] + "'");
            assertEquals(tc[1], sugs.get(0).word(),
                () -> "Wrong Top-1 suggestion for '" + tc[0] + "', got " + sugs);
        }
    }

    @Test
    void sessionPluginTermsAcceptedSilentlyAndNeverSuggested() {
        engine.clearSessionState();
        try {
            engine.replaceSessionPluginTerms(List.of("cnast", "worldedit", "plotsquared", "heutw"));

            assertNoIssues(
                "Ich nutze CNAST",
                "geht cnast wieder",
                "Ich baue mit worldedit",
                "Wir nutzen plotsquared hier"
            );
            assertFalse(engine.isAccepted("heutw", Set.of()),
                "Everyday typo 'heutw' (close to top-5000 word 'heute') must be rejected by plugin-term guard");

            // Plugin terms must NEVER be proposed as spelling suggestions for typos
            List<SpellEngine.Suggestion> knasdSugs = engine.suggest("knasd");
            assertFalse(knasdSugs.isEmpty(), "'knasd' should suggest 'Knast'");
            assertEquals("Knast", knasdSugs.get(0).word(), () -> "'knasd' must suggest 'Knast', not plugin term; got " + knasdSugs);
            assertTrue(knasdSugs.stream().noneMatch(s -> s.word().equalsIgnoreCase("cnast")),
                () -> "Plugin term 'cnast' must never appear in suggestions: " + knasdSugs);

            List<SpellEngine.Suggestion> knasSugs = engine.suggest("knas");
            assertTrue(knasSugs.stream().noneMatch(s -> s.word().equalsIgnoreCase("cnast")),
                () -> "Plugin term 'cnast' must never appear in suggestions for 'knas': " + knasSugs);

            List<SpellEngine.Suggestion> cnaztSugs = engine.suggest("cnazt");
            assertTrue(cnaztSugs.stream().noneMatch(s -> s.word().equalsIgnoreCase("cnast")),
                () -> "Plugin term 'cnast' must never be suggested for 'cnazt': " + cnaztSugs);

            // clearSessionState() wipes sessionPluginTerms cleanly
            engine.clearSessionState();
            assertFalse(engine.isAccepted("cnast", Set.of()), "'cnast' must no longer be accepted after clearSessionState()");
            assertFalse(engine.isAccepted("plotsquared", Set.of()), "'plotsquared' must no longer be accepted after clearSessionState()");
        } finally {
            engine.clearSessionState();
        }
    }

    @Test
    void isolatedAllCapsAcronymSkippedWithoutHidingRealCapsTypos() {
        engine.clearSessionState();
        // Isolated 5-6 letter ALL-CAPS acronym in a normal sentence stays quiet even without plugin scan
        assertNoIssues(
            "Ich nutze CNAST für Deko",
            "Der Server läuft über HTTPS sicher",
            "Wir nutzen MYSQL im Backend"
        );

        // Caps-lock shouting AND regular 2-vowel German typos in ALL-CAPS must still be flagged!
        List<SpellEngine.Issue> capsLock = engine.checkMessage("DU BIST HESLIG", List.of());
        assertTrue(capsLock.stream().anyMatch(i -> i.typed().equals("HESLIG")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equalsIgnoreCase("hässlich")),
            () -> "'DU BIST HESLIG' must still flag HESLIG -> hässlich, got " + capsLock);

        List<SpellEngine.Issue> mixedSentence = engine.checkMessage("er ist HESLIG", List.of());
        assertTrue(mixedSentence.stream().anyMatch(i -> i.typed().equals("HESLIG")
                && !i.suggestions().isEmpty() && i.suggestions().get(0).word().equalsIgnoreCase("hässlich")),
            () -> "'er ist HESLIG' must still flag HESLIG -> hässlich, got " + mixedSentence);
    }

    @Test
    void messySentenceSuppressesContextRulesUntilSpellingIsClean() {
        // Heavily misspelled sentence: focus on spelling typos first, pause subtle grammar rules!
        List<SpellEngine.Issue> messy = engine.checkMessage("ihr seit ale fole komisch", List.of());
        assertTrue(messy.stream().noneMatch(iss -> "seid_seit".equals(iss.ruleId())),
            () -> "Context rule seid_seit must pause on sentences with >= 2 spelling errors: " + messy);
        assertTrue(messy.stream().anyMatch(iss -> iss.typed().equals("ale")),
            () -> "Basic spelling typos must still be flagged: " + messy);

        List<SpellEngine.Issue> messy2 = engine.checkMessage("du hat ale meine sacen geklaut", List.of());
        assertTrue(messy2.stream().noneMatch(iss -> "du_verb".equals(iss.ruleId())),
            () -> "Context rule du_verb must pause on sentences with >= 2 spelling errors in < 8 words: " + messy2);

        // Once the basic typos are fixed, the context rules fire cleanly again!
        assertRuleFix("ihr seit alle voll komisch", "seit", "seid", "seid_seit", "von „sein“");
        assertRuleFix("du hat alle meine sachen geklaut", "hat", "hast", "du_verb", "du → -st");
    }

    @Test
    void spaceBoundaryShiftFastTyping() {
        // Space pressed 1 char too EARLY (both tokens invalid or ultra-rare)
        assertSpaceShift("ic hbin gleich da", "ic hbin", "ich bin");
        assertSpaceShift("kom mmit in die mine", "kom mmit", "komm mit");
        assertSpaceShift("un ddu kommst auch", "un ddu", "und du");
        assertSpaceShift("das is tein haus", "is tein", "ist ein");
        assertSpaceShift("bin gleich wiede rda", "wiede rda", "wieder da");
        assertSpaceShift("ich mus slos", "mus slos", "muss los");
        assertSpaceShift("abe rnicht weglaufen", "abe rnicht", "aber nicht");
        assertSpaceShift("dann kan nich dir dias geben", "kan nich", "kann ich");

        // Space pressed 1 char too EARLY (first token accidentally valid, second invalid)
        assertSpaceShift("da sist echt cool", "da sist", "das ist");
        assertSpaceShift("Da sist echt cool", "Da sist", "Das ist");
        assertSpaceShift("wa sist passiert", "wa sist", "was ist");
        assertSpaceShift("ich hab edas gebaut", "hab edas", "habe das");
        assertSpaceShift("ich geh ezum spawn", "geh ezum", "gehe zum");
        assertSpaceShift("ich mach edas gleich", "mach edas", "mache das");

        // Space pressed 1 char too LATE (second token lost its first letter -> invalid)
        assertSpaceShift("dasi st echt cool", "dasi st", "das ist");
        assertSpaceShift("Dasi st echt cool", "Dasi st", "Das ist");
        assertSpaceShift("wirs ind bereit", "wirs ind", "wir sind");
        assertSpaceShift("kanna uch sein", "kanna uch", "kann auch");
        assertSpaceShift("wollenw ir weiterspielen", "wollenw ir", "wollen wir");
        assertSpaceShift("passta uf die lava auf", "passta uf", "passt auf");
        assertSpaceShift("sos chnell gebaut", "sos chnell", "so schnell");
        assertSpaceShift("kenne ich leidern icht", "leidern icht", "leider nicht");

        // False-positive traps (verified against 134,220 real chat messages!):
        assertNoIssues(
            "da ist mein haus",
            "an der brücke",
            "ich bin hier",
            "wir sind bereit"
        );
        // Key-repeat & QWERTZ fat-finger traps
        assertNoSpaceShift("er hat ddas", "hat ddas");
        assertNoSpaceShift("ich bin sso", "bin sso");
        assertNoSpaceShift("ich baue nhaus", "baue nhaus");
        // Punctuation between tokens blocks space-shift
        List<SpellEngine.Issue> punct = engine.checkMessage("da, sist", List.of());
        assertTrue(punct.stream().noneMatch(i -> i.typed().contains(",")),
            () -> "Punctuation between tokens must block space-shift: " + punct);
        // Must NEVER mutate an already-valid common second token (real-log FPs: clitics, chat slang, stray letter)
        assertNoSpaceShift("das istn ein test", "istn ein");
        assertNoSpaceShift("ich mache nochn ein mal", "nochn ein");
        assertNoSpaceShift("jab und es regnet", "jab und");
        assertNoSpaceShift("jab ist ja auch egal", "jab ist");
        assertNoSpaceShift("ich dachte dasm ich das habe", "dasm ich");
        assertNoSpaceShift("ok ich haber ein schwert", "haber ein");
        assertNoSpaceShift("anb in dein tor", "anb in");
        assertNoSpaceShift("abe in der höhle ist es dunkel", "abe in");
        assertNoSpaceShift("gam sa ham ni da", "sa ham");
        assertNoSpaceShift("gam sa him da", "sa him");
        // Pedagogical homophone & ungrammatical bigram traps discovered in 1-year log
        assertNoSpaceShift("das sist dein betrag", "das sist");
        assertNoSpaceShift("wie das sden passieren konnte", "das sden");
        assertNoSpaceShift("ich bin später wide rda", "wide rda");
        assertNoSpaceShift("wei bruhen eine höhle", "wei bruhen");
        assertNoSpaceShift("dan kach das einfach", "dan kach");
        assertNoSpaceShift("nein dan kast du alles kaputtmachen", "dan kast");
        assertNoSpaceShift("warum sind wir dan nich gegangen", "dan nich");
        assertNoSpaceShift("ich kan nist bauen", "kan nist");
        assertNoSpaceShift("ist er auch bei muns", "bei muns");
        assertNoSpaceShift("gerüste auf sder falltür", "auf sder");
        assertNoSpaceShift("du musst gleich in stagen", "in stagen");
        assertNoSpaceShift("sie leitet es an she weiter", "an she");
        assertNoSpaceShift("habe ei nkomme gerade", "ei nkomme");
    }

    private static void assertNoSpaceShift(String sentence, String forbiddenSpan) {
        List<SpellEngine.Issue> issues = engine.checkMessage(sentence, List.of());
        assertTrue(issues.stream().noneMatch(i ->
                i.typed().equalsIgnoreCase(forbiddenSpan) && !i.joinedCompound()),
            () -> "Must NOT space-shift '" + forbiddenSpan + "' in \"" + sentence + "\", got: " + issues);
    }

    private static void assertSpaceShift(String sentence, String expectedTypedSpan, String expectedFix) {
        List<SpellEngine.Issue> issues = engine.checkMessage(sentence, List.of());
        Optional<SpellEngine.Issue> match = issues.stream()
            .filter(i -> i.typed().equals(expectedTypedSpan))
            .findFirst();
        assertTrue(match.isPresent(), () -> "Expected space-shift span '" + expectedTypedSpan
            + "' -> '" + expectedFix + "' in \"" + sentence + "\", got: " + issues);
        assertFalse(match.get().suggestions().isEmpty(), () -> "Expected suggestion for '" + expectedTypedSpan + "'");
        assertEquals(expectedFix, match.get().suggestions().get(0).word(),
            () -> "Wrong space-shift suggestion for \"" + sentence + "\": " + match.get().suggestions());
    }
}
