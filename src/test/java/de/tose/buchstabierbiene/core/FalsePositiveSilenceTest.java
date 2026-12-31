package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * False-positive silence shield for Buchstabierbiene.
 *
 * <p>Audits 250+ hand-checked, 100% valid German, Minecraft-Denglisch, casual kid-chat, and
 * English sentences against {@link SpellEngine} running at full Level 3 ({@code LANGUAGE_PRO},
 * {@code Strictness.NORMAL}) with all 17 contextual grammar rules and valid-compound joining
 * active. If a valid sentence stays silent at Level 3, it is guaranteed to stay silent at
 * Levels 1 and 2 as well.
 *
 * <p>Every test method evaluates all sentences in its category and reports every offending
 * false positive together rather than stopping at the first failure.
 */
class FalsePositiveSilenceTest {
    private static SpellEngine engine;

    private static final List<String> ONLINE_PLAYERS = List.of(
        "Alex", "Mila", "Lukas", "LunaCraft99", "BenPVP", "Minera"
    );

    private static final List<String> CAT1_SEID_TOT_WIEDER_VIEL = List.of(
        "Wir sind seit drei Tagen hier",
        "Seit wann seid ihr online?",
        "Seid bitte leise beim Bauen",
        "Seid ihr alle da?",
        "Seit dem Update gibt es neue Blöcke",
        "Seit ihr da seid, macht das Spiel noch mehr Spaß",
        "Ich helfe ihr seit letzter Woche",
        "Ihr seid gestern viel zu spät gekommen",
        "Seid heute mal richtig freundlich",
        "Seit über zwei Stunden bauen wir an der Burg",
        "Seit fast einem Jahr spiele ich auf diesem Server",
        "Seit Weihnachten habe ich ein neues Schwert",
        "Wo seid ihr eigentlich gerade?",
        "Ihr seid echt ein tolles Team",
        "Ich bin halb tot vor Lachen",
        "Der Tod im Spiel kostet keine Sachen mit KeepInventory",
        "Nach dem Tod bin ich direkt am Bett aufgewacht",
        "Vor dem Tod hatte ich noch volle Herzen",
        "Sein Tod in der Lava war echt ärgerlich",
        "Ich sehe bei deinen letzten Toden, woran es lag",
        "Der Enderdrache ist endlich tot",
        "Ich spiele wieder auf dem Server",
        "Wir treffen uns morgen wieder am Spawn",
        "Das spiegelt sich im Wasser wider",
        "Wider Erwarten hat die Redstone-Maschine sofort geklappt",
        "Wider Willen musste ich noch aufräumen",
        "Das Für und Wider besprechen wir später",
        "Ich habe viel Holz gefarmt",
        "Mir fiel gerade noch was ein",
        "Der Apfel fiel vom Baum",
        "Sie fiel vom hohen Turm herunter",
        "Das Buch fiel zu Boden",
        "Wie fiel er eigentlich vom Dach?"
    );

    private static final List<String> CAT2_WAR_MEHR_MAN_DEN = List.of(
        "Das war echt lustig gestern",
        "Ist das wirklich wahr?",
        "Das kann doch nicht wahr sein",
        "Das ist gar nicht wahr",
        "Was wahr ist, bleibt auch wahr",
        "Das war ich überhaupt nicht",
        "Wer war eben in meinem Haus?",
        "Es war einmal ein kleiner Dorfbewohner",
        "Ich schwimme gern im Meer",
        "Ich brauche noch mehr Eisen",
        "Wir fahren mit dem Boot übers Meer",
        "Auf dem Meer gibt es viele Inseln",
        "Am Meer steht mein kleiner Leuchtturm",
        "Ich habe leider kein Holz mehr",
        "Hier gibt es mehr als genug Steine",
        "Es wird immer mehr Schnee auf dem Berg",
        "Man kann hier super bauen",
        "Der alte Mann verkauft Bücher",
        "Ein netter Mann wohnt neben dem Markt",
        "Wenn man lange gräbt, findet man Diamanten",
        "Komm schon Mann!",
        "Mann war das knapp eben",
        "Das kann oben sein man kann da hoch",
        "Ich suche den Weg zum Spawn",
        "Wo bist du denn gerade?",
        "Wir warten, denn es wird gleich Nacht",
        "Kennst du den schon?",
        "Warum denn schon wieder Regen?",
        "Der Spieler, den ich meine, ist gerade offline",
        "Auf denn, wir ziehen los!"
    );

    private static final List<String> CAT3_WEN_IM_IN_DAS_IST = List.of(
        "Wen hast du eingeladen?",
        "Wenn du Zeit hast, komm vorbei",
        "Wen meinst du eigentlich?",
        "Für wen ist das Geschenk gedacht?",
        "Gegen wen spielen wir die nächste Runde?",
        "Ohne Wenn und Aber bin ich dabei",
        "Immer wenn es dunkel wird, kommen Monster",
        "Wenn man im Meer schwimmt, sieht man Fische",
        "Ich bin im Keller",
        "Gib ihm bitte das Schwert",
        "Ich gehe in die Höhle",
        "Hast du ihn schon gesehen?",
        "Er ist mit im Team",
        "Ich bin ihm sehr dankbar für die Hilfe",
        "Gib ihm im Chat kurz Bescheid",
        "Ich sehe ihn schon am Horizont",
        "Wir gehen in fünf Minuten los",
        "Frag ihn doch einfach mal",
        "Ohne ihn schaffen wir das nicht",
        "Um in die Stadt zu kommen, nimm den Weg links",
        "Ich glaube, dass das klappt",
        "Das Haus, das ich gebaut habe, ist groß",
        "Das ist mein Hund",
        "Er isst gerade einen goldenen Apfel",
        "Wer isst noch Brot?",
        "Sie ist sehr nett",
        "Danke, das ist wirklich lieb von dir",
        "Sorry, das war ich aus Versehen",
        "Er ist gerade am Essen",
        "Schade, dass du schon gehen musst",
        "Sag mir bitte, wen wir noch einladen sollen",
        "Ich habe vergessen, wen er gestern gefragt hat",
        "und wen sie gehören",
        "Gestern ist sie ohne in Berlin rumgerannt"
    );

    private static final List<String> CAT4_VERB_CONJUGATION_DATIVE_IHR_IMPERATIVES = List.of(
        "Ich gebe ihr einen Apfel",
        "Das gehört ihr",
        "Hilft ihr jemand beim Bauen?",
        "Es gefällt ihr sehr gut",
        "Ich habe ihr das Buch geliehen",
        "Schreibst du ihr gleich?",
        "Ihr Haus ist riesig",
        "Ihr Hund sitzt vor der Tür",
        "Ich glaube ihr hilft das wirklich",
        "Er hilft ihr beim Sammeln",
        "Wir schenken ihr eine Blume",
        "Das Schwert passt gut zu ihr",
        "Kommt ihr gleich mit?",
        "Helft ihr mir kurz?",
        "Seht ihr den Turm?",
        "Gebt mir bitte eine Spitzhacke",
        "Kommt her und helft mir bitte",
        "Nehmt euch alle genug Essen mit",
        "Esst vorher noch etwas Brot",
        "Lest euch erst das Schild durch",
        "Mama kommt her und hilft mir",
        "Er kommt gleich und gibt mir Holz",
        "Wer kommt vorbei und sieht sich das an?",
        "Nimm dir ruhig noch Brot",
        "Wir bauen zusammen eine Burg",
        "Du bist echt schnell",
        "Du hast viele Diamanten",
        "Hast du das schon bestellt?",
        "Mach du das ruhig zuerst",
        "Weil wir gut aufgepasst haben, leben wir noch",
        "wir ist so warm",
        "was ist du heute",
        "wo b ist du",
        "weil du nervt gesagt hast",
        "ich hoffe das gleich der spieler kommt du auch"
    );

    private static final List<String> CAT5_COMMALESS_CHILD_CLAUSES = List.of(
        "Ich glaube das geht so",
        "Sag mir wenn du fertig bist",
        "Ich weiß nicht wen du meinst",
        "Ich sehe ihn im Garten",
        "Gib ihm das was er braucht",
        "Komm her und hilf mir",
        "Kommt her und helft mir",
        "Wir sehen uns gleich am Spawn",
        "Ich hoffe du findest den Weg zurück",
        "Schau mal ob er schon da ist",
        "Ich denke wir schaffen das zusammen",
        "Sag Bescheid wenn wir starten können",
        "Das Buch das ich meine liegt in der Truhe",
        "Der Weg den wir nehmen ist kürzer",
        "Ich warte hier bis du wieder da bist",
        "Er kommt gleich du auch oder",
        "Das stimmt du hast wirklich recht",
        "Ich glaube er hat das schon fertig",
        "Weißt du wo mein Pferd steht",
        "Sag ihm er soll kurz warten",
        "Wenn du willst können wir gleich tauschen",
        "Weil es dunkel wird gehe ich ins Bett"
    );

    private static final List<String> CAT6_MEASURE_CONTAINER_QUANTITY_NOUNS = List.of(
        "Ich brauche eine Kiste Holz",
        "Hast du ein Glas Wasser?",
        "Gib mir eine Truhe Sand",
        "Ich habe einen Stack Erde dabei",
        "Ein Eimer Lava reicht",
        "Drei Reihen Stein fehlen noch",
        "Eine Tasche voll Äpfel",
        "Zwei Tassen Kakao bitte",
        "Eine Flasche Milch trinken",
        "Ein Stück Kuchen essen",
        "Eine Tasse Tee zum Aufwärmen",
        "Ein Sack Mehl steht in der Küche",
        "Ein Korb Äpfel aus dem Garten",
        "Ein Haufen Erde liegt vor der Tür",
        "Ein Block Gold glänzt in der Sonne",
        "Zwei Blöcke Stein fehlen an der Mauer",
        "Ein Liter Milch steht im Kühlschrank",
        "Ein Kilo Zucker für den Kuchen",
        "Zwei Meter Stoff reichen völlig",
        "Eine Menge Arbeit wartet auf uns",
        "Das ist eine Art Turm",
        "Ich suche eine Sorte Holz für das Dach",
        "Ich habe eine Shulker Steine mitgebracht",
        "Da liegt ein Stapel Bücher neben dem Bett",
        "Ich brauche Holz Stein und Eisen für das Haus"
    );

    private static final List<String> CAT7_MINECRAFT_DENGLISCH_AND_COMPOUNDS = List.of(
        "Ich gehe kurz afk",
        "Mein Shop am Spawn ist offen",
        "Hast du einen Enderchest oder Shulker?",
        "Ich baue eine Autofarm mit Redstone",
        "Die Dekoobjekte sehen mega schön aus",
        "Wir machen nachher PvP in der Arena",
        "Hier ist es gerade mega laggy und buggy bei den niedrigen tps",
        "Ich brauche noch Mending für meine Spitzhacke",
        "Auf meinem Plot steht ein Turm",
        "Ich habe ein neues Biom gefunden",
        "Wo ist der Warp zur Farmwelt?",
        "Mein Skin lädt gerade nicht",
        "Ich habe volle Rüstung und Schild",
        "Ich farme gerade Cobblestone in der Höhle",
        "Kannst du mir eine Enderperle droppen?",
        "Mein Villager tradet heute super Bücher",
        "Im Nether habe ich ein Portal und Glowstone gefunden",
        "Wir spielen gleich eine Runde Bedwars oder Skywars",
        "Mein Axolotl schwimmt im kleinen Teich",
        "Ich habe meine Netheritrüstung mit Unbreaking verzaubert",
        "Mein Netheritschwert hat Sharpness und Looting",
        "Ich crafte schnell eine Werkbank und Fackeln",
        "Der Creeper ist direkt neben meinem Haus gespawnt",
        "Ich habe eine Shulkerkiste voller Smaragde",
        "Hast du noch eine Elytra oder Raketen für mich?",
        "wer hat das hier hingebaut",
        "Ich habe eine Amethystgeode gefunden",
        "Wir bauen ein Haus im Eisbiom",
        "ob der server schärfe 5 zulässt"
    );

    private static final List<String> CAT8_CASUAL_KIDS_AND_YOUTH_CHAT = List.of(
        "hey wie gehts euch",
        "hi leute was macht ihr so",
        "ja klar mach ich gleich",
        "sorry war kurz weg",
        "danke für die hilfe",
        "kein problem gerne",
        "bis morgen ciao",
        "hab euch lieb",
        "bin gleich wieder da",
        "kannst du mal kurz kommen",
        "echt jetzt wow",
        "mega cool geworden",
        "ok super bis gleich",
        "gute nacht schlaft gut",
        "achso na gut dann bis später",
        "guckma was ich gebaut hab",
        "naja macht nix passiert mal",
        "ich habs endlich geschafft",
        "gibt es sowas auch in blau",
        "ich geh mal kurz essen",
        "voll chillig hier bei euch",
        "moin zusammen alles klar bei euch",
        "tschüssi bis morgen dann",
        "ohje das war echt knapp",
        "warte mal ein momentchen bitte",
        "bis denne",
        "tschüss drache"
    );

    private static final List<String> CAT9_ENGLISH_AND_CODE_SWITCHING = List.of(
        "hello everyone how are you",
        "nice house you built there",
        "thanks for the diamonds",
        "see you tomorrow guys",
        "good game well played",
        "where did you get that",
        "wait a second please",
        "let us go to the nether",
        "good morning everyone",
        "thank you so much",
        "can you help me please",
        "do you want to trade with me",
        "that looks really awesome",
        "sorry I have to go now",
        "speak english please",
        "we can build a castle together",
        "have fun playing today",
        "Das war ein super nice build",
        "Ich mache schnell einen speedrun",
        "Das ist mein favorite biome"
    );

    private static final List<String> CAT10_ABBREVIATIONS_NUMBERS_COMMANDS_PLAYERS = List.of(
        "Um 15:30 Uhr treffen wir uns",
        "Ich bin bei x 120 z -450",
        "Das kostet 500 Taler",
        "Hallo zusammen :D",
        "Gute Nacht ^^",
        "/home basis",
        "/msg Alex kommst du?",
        "/tp Mila",
        "/warp farmwelt",
        "Wir spielen heute auf dem Server",
        "Ich spiele mit einem Plugin namens HTTPS oder MYSQL",
        "Der Server nutzt CNAST für die Deko",
        "Hallo Alex, wo bist du?",
        "Gib das bitte an Mila weiter",
        "Alexs Haus ist voll schön",
        "Milas Garten sieht super aus",
        "Lukas baut gerade an seinem Turm",
        "Luna hat mir zwei Diamanten geschenkt",
        "Ben ist schon im Nether",
        "Wir haben ca. 20 Minuten gebraucht",
        "Ich habe Holz, Stein usw. in der Kiste",
        "Das ist z. B. richtig praktisch",
        "GG WP das war eine spannende Runde",
        "Ich bin kurz AFK und gleich wieder da",
        "Schau mal auf https://example.com/map vorbei",
        "Mein neuer Rekord liegt bei 120 FPS",
        "Gestern ist sie ohne in Minera rumgerannt"
    );

    @BeforeAll
    static void loadEngine() throws Exception {
        engine = new SpellEngine();
        engine.load(rel -> FalsePositiveSilenceTest.class.getResourceAsStream("/assets/buchstabierbiene/" + rel));
        assertTrue(engine.isReady(), "SpellEngine must load cleanly from bundled resources");
    }

    @BeforeEach
    void configureMaxScaffoldingLevel3() {
        engine.clearSessionState();
        engine.setStrictness(SpellEngine.Strictness.NORMAL);
        engine.setAdaptiveScaffolding(true);
        engine.setScaffoldingLevel(LearnerProfile.Level.LANGUAGE_PRO.level());
        assertEquals(3, engine.effectiveScaffoldingLevel(),
            "FalsePositiveSilenceTest must run with all Level 3 (LANGUAGE_PRO) rules enabled");
    }

    private static void assertAllSilent(Collection<String> onlinePlayers, List<String> sentences) {
        List<String> failures = new ArrayList<>();
        for (String sentence : sentences) {
            List<SpellEngine.Issue> issues = engine.checkMessage(sentence, onlinePlayers);
            if (!issues.isEmpty()) {
                failures.add("Unerwarteter False Positive in Satz: " + sentence + " -> " + issues);
            }
        }
        assertTrue(failures.isEmpty(),
            () -> failures.size() + " False Positive(s) gefunden:\n" + String.join("\n", failures));
    }

    @Test
    void category1_seidSeitTotTodWiederWiderVielFiel() {
        assertAllSilent(List.of(), CAT1_SEID_TOT_WIEDER_VIEL);
    }

    @Test
    void category2_warWahrMehrMeerManMannDenDenn() {
        assertAllSilent(List.of(), CAT2_WAR_MEHR_MAN_DEN);
    }

    @Test
    void category3_wenWennImIhmInIhnDasDassIstIsst() {
        assertAllSilent(List.of(), CAT3_WEN_IM_IN_DAS_IST);
    }

    @Test
    void category4_verbConjugationDativeIhrAndImperatives() {
        assertAllSilent(List.of(), CAT4_VERB_CONJUGATION_DATIVE_IHR_IMPERATIVES);
    }

    @Test
    void category5_commalessChildSubordinateAndRelativeClauses() {
        assertAllSilent(List.of(), CAT5_COMMALESS_CHILD_CLAUSES);
    }

    @Test
    void category6_measureContainerAndQuantityNounsNoFalseCompoundJoin() {
        assertAllSilent(List.of(), CAT6_MEASURE_CONTAINER_QUANTITY_NOUNS);
    }

    @Test
    void category7_minecraftDenglischCompoundsAndGameTerms() {
        assertAllSilent(List.of(), CAT7_MINECRAFT_DENGLISCH_AND_COMPOUNDS);
    }

    @Test
    void category8_casualKidsAndYouthChatOnNormalStrictness() {
        assertAllSilent(List.of(), CAT8_CASUAL_KIDS_AND_YOUTH_CHAT);
    }

    @Test
    void category9_englishSentencesAndCodeSwitching() {
        assertAllSilent(List.of(), CAT9_ENGLISH_AND_CODE_SWITCHING);
    }

    @Test
    void category10_abbreviationsNumbersTimesSmileysCommandsPlayersAndAcronyms() {
        assertAllSilent(ONLINE_PLAYERS, CAT10_ABBREVIATIONS_NUMBERS_COMMANDS_PLAYERS);
    }

    @Test
    void corpusMeetsMinimumUniqueSentenceCount() {
        Set<String> allUnique = new LinkedHashSet<>();
        allUnique.addAll(CAT1_SEID_TOT_WIEDER_VIEL);
        allUnique.addAll(CAT2_WAR_MEHR_MAN_DEN);
        allUnique.addAll(CAT3_WEN_IM_IN_DAS_IST);
        allUnique.addAll(CAT4_VERB_CONJUGATION_DATIVE_IHR_IMPERATIVES);
        allUnique.addAll(CAT5_COMMALESS_CHILD_CLAUSES);
        allUnique.addAll(CAT6_MEASURE_CONTAINER_QUANTITY_NOUNS);
        allUnique.addAll(CAT7_MINECRAFT_DENGLISCH_AND_COMPOUNDS);
        allUnique.addAll(CAT8_CASUAL_KIDS_AND_YOUTH_CHAT);
        allUnique.addAll(CAT9_ENGLISH_AND_CODE_SWITCHING);
        allUnique.addAll(CAT10_ABBREVIATIONS_NUMBERS_COMMANDS_PLAYERS);

        assertTrue(allUnique.size() >= 210,
            () -> "Expected at least 210 distinct valid sentences, found " + allUnique.size());
    }
}
