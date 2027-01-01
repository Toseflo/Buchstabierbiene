package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive 6-dimension held-out sentence &amp; word-boundary benchmark (~290 sentences),
 * strictly disjoint from {@link ContextRulesTest} and {@link FalsePositiveSilenceTest}.
 *
 * <p>Dimensions measured:
 * <ol>
 *   <li>1-Zeichen-Leerzeichen-Verschieber (Single-Word Oracle upper bound: 0.0%)</li>
 *   <li>Getrennte Komposita mit Tippfehler / {@code tryJoinCompound} (Single-Word Oracle: 0.0%)</li>
 *   <li>Getrennte gültige Komposita / {@code tryJoinValidCompound} (Single-Word Oracle: 0.0%)</li>
 *   <li>Verschmolzene Phrasen &amp; Kontraktionen / {@code trySplitMergedWords}</li>
 *   <li>Alle 17 Satz-Kontext-Regeln inkl. harter FP-Fallen (Single-Word Oracle: 0.0%)</li>
 *   <li>Gemischte Mehrwort-Sätze, Clean-Pass-Schutz &amp; Stufen-/Strenge-Check (L1/L2/L3 &amp; RELAXED/NORMAL/STRICT)</li>
 * </ol>
 */
class SentenceAndBoundaryBenchmarkTest {

    private static SpellEngine engine;

    private static final class DimMetrics {
        final String name;
        final String oracleBound;
        int nPos;
        int nNeg;
        int tp;
        int fp;
        int fn;
        final List<String> fpLog = new ArrayList<>();
        final List<String> fnLog = new ArrayList<>();

        DimMetrics(String name, String oracleBound) {
            this.name = name;
            this.oracleBound = oracleBound;
        }
    }

    private record SpanCase(String sentence, String expectedTyped, String expectedFix) {}
    private record RuleCase(String sentence, String expectedTyped, String expectedFix, String expectedRuleId) {}
    private record NegCase(String sentence, boolean mustBeCompletelySilent) {}
    private record MultiExpect(String typed, String expectedFix, boolean joinedCompound, String ruleIdOrNull) {}
    private record MultiSentenceCase(String sentence, List<MultiExpect> expectedIssues) {}

    // ==================== Dimension 1: 1-Zeichen-Leerzeichen-Verschieber ====================

    private static final List<SpanCase> DIM1_POSITIVES = List.of(
        // Early-Shift (beide ungueltig)
        new SpanCase("ic hgehe gleich zum dorf", "ic hgehe", "ich gehe"),
        new SpanCase("wi rbauen eine große burg", "wi rbauen", "wir bauen"),
        new SpanCase("ih rhabt genug steine", "ih rhabt", "ihr habt"),
        new SpanCase("un djetzt gehen wir los", "un djetzt", "und jetzt"),
        new SpanCase("mei nschwert ist neu", "mei nschwert", "mein Schwert"),
        new SpanCase("kei nholz mehr übrig", "kei nholz", "kein Holz"),
        new SpanCase("scho nfertig gebaut", "scho nfertig", "schon fertig"),
        new SpanCase("noc hmehr eisen suchen", "noc hmehr", "noch mehr"),
        // Early-Shift (erstes gueltig) + Satzanfang-Grossschreibung
        new SpanCase("Da swar echt lustig", "Da swar", "Das war"),
        new SpanCase("ich geh emal schnell los", "geh emal", "gehe mal"),
        new SpanCase("ich hab emehr holz", "hab emehr", "habe mehr"),
        new SpanCase("ich such edie truhe dort", "such edie", "suche die"),
        new SpanCase("ich glaub edas stimmt", "glaub edas", "glaube das"),
        new SpanCase("es wir dbald dunkel", "wir dbald", "wird bald"),
        // Late-Shift (zweites ungueltig)
        new SpanCase("Wirs uchen noch gold", "Wirs uchen", "Wir suchen"),
        new SpanCase("ichk omme bald zurück", "ichk omme", "ich komme"),
        new SpanCase("duk annst hier bauen", "duk annst", "du kannst"),
        new SpanCase("esi st schon spät", "esi st", "es ist"),
        new SpanCase("zuv iel stein im lager", "zuv iel", "zu viel"),
        new SpanCase("imd orf steht ein ofen", "imd orf", "im Dorf")
    );

    private static final List<NegCase> DIM1_NEGATIVES = List.of(
        // Clean valid sentences
        new NegCase("wir gehen bald zum turm", true),
        new NegCase("da war gestern ein boot", true),
        new NegCase("an der ecke steht ein baum", true),
        new NegCase("ich finde die brücke schön", true),
        new NegCase("es wird heute sehr warm", true),
        new NegCase("du kannst gern mitkommen", true),
        // Non-shift typo traps (must NOT space-shift)
        new NegCase("das istn ein schöner weg", false),
        new NegCase("ok ich haber ein pferd", false),
        new NegCase("glaube dasm ich das kenne", false),
        new NegCase("er sieht ddas haus dort", false),
        new NegCase("wir sind nnicht zu spät", false),
        new NegCase("ich baue nboot am ufer", false),
        new NegCase("ich suche nhund im wald", false),
        new NegCase("das sist dein neuer plan", false),
        new NegCase("wir bauen für den nserver", false),
        new NegCase("ich bin heute to dmüde", false),
        new NegCase("ihr sei tnett zueinander", false),
        new NegCase("komm bitte zu muns rüber", false),
        new NegCase("er mus sist gleich bereit", false),
        new NegCase("ic, hgehe jetzt los", false)
    );

    // ==================== Dimension 2: Getrennte Komposita mit Tippfehler (tryJoinCompound) ====================

    private static final List<SpanCase> DIM2_POSITIVES = List.of(
        // fer- / for-Praefix-Verbindungen
        new SpanCase("wir wollen es fer suchen", "fer suchen", "versuchen"),
        new SpanCase("kannst du mich fer stehen", "fer stehen", "verstehen"),
        new SpanCase("ich will das fer kaufen", "fer kaufen", "verkaufen"),
        new SpanCase("wir können uns fer stecken", "fer stecken", "verstecken"),
        new SpanCase("ich will mein haus fer bessern", "fer bessern", "verbessern"),
        new SpanCase("ich will holz fer schenken", "fer schenken", "verschenken"),
        new SpanCase("wir müssen alles for bereiten", "for bereiten", "vorbereiten"),
        new SpanCase("kannst du dir das for stellen", "for stellen", "vorstellen"),
        new SpanCase("ich will ein buch for lesen", "for lesen", "vorlesen"),
        new SpanCase("das kann mal for kommen", "for kommen", "vorkommen"),
        // Phonetische & Step-4 Komposita-Reparaturen
        new SpanCase("ich habe meine haus aufkabe fertig", "haus aufkabe", "Hausaufgabe"),
        new SpanCase("morgen habe ich geburts tak", "geburts tak", "Geburtstag"),
        new SpanCase("mein neues holz schwet liegt hier", "holz schwet", "Holzschwert"),
        new SpanCase("am himmel fliegt ein flug tseug", "flug tseug", "Flugzeug"),
        new SpanCase("ich brauche gutes werk tseug", "werk tseug", "Werkzeug"),
        new SpanCase("wir bauen ein baum hauz", "baum hauz", "Baumhaus"),
        new SpanCase("wir treffen uns am markt plaz", "markt plaz", "Marktplatz"),
        new SpanCase("mein bruder geht in die grund schuhle", "grund schuhle", "Grundschule"),
        new SpanCase("im garten steht ein apfel baumm", "apfel baumm", "Apfelbaum"),
        new SpanCase("ich schmiede ein diamant schwet", "diamant schwet", "Diamantschwert"),
        new SpanCase("mein kinder zimer ist oben", "kinder zimer", "Kinderzimmer"),
        new SpanCase("die feuer weer fährt vorbei", "feuer weer", "Feuerwehr"),
        new SpanCase("ich stehe vor dem nether potal", "nether potal", "Netherportal"),
        new SpanCase("mein schlaf zimer ist oben", "schlaf zimer", "Schlafzimmer")
    );

    private static final List<NegCase> DIM2_NEGATIVES = List.of(
        // Nicht-Kompositum-Fallen mit Einzelwort-Tippfehler (duerfen NICHT joinedCompound ausloesen!)
        new NegCase("wan gehst du nach hause", false),
        new NegCase("wir komt bald ins dorf", false),
        new NegCase("mal schaun was da liegt", false),
        new NegCase("dan komt sie morgen vorbei", false),
        new NegCase("man komt hier gut hoch", false),
        new NegCase("kurz stehn bleiben bitte", false),
        new NegCase("wir gehn jetzt runter", false),
        new NegCase("das macht echt spass heute", false),
        new NegCase("warte kurtz vor der tür", false),
        new NegCase("er wa gestern am berg", false),
        new NegCase("wir haben zu fil stein", false),
        new NegCase("ich binn gleich zurück", false),
        new NegCase("wir mussen heute weiterbauen", false),
        new NegCase("ich wil noch etwas graben", false),
        new NegCase("wir haben kain brot mehr", false),
        // Saubere 2-Wort-Paare
        new NegCase("ich brauche gutes holz hier", true),
        new NegCase("wir bauen eine lange mauer", true),
        new NegCase("das wasser ist sehr kalt", true)
    );

    // ==================== Dimension 3: Getrennte gueltige Komposita (tryJoinValidCompound) ====================

    private static final List<SpanCase> DIM3_POSITIVES = List.of(
        // MC-Hybride & Kern-Komposita
        new SpanCase("wir öffnen das nether portal", "nether portal", "Netherportal"),
        new SpanCase("ich schmiede mein diamant schwert", "diamant schwert", "Diamantschwert"),
        new SpanCase("wir bauen ein baum haus", "baum haus", "Baumhaus"),
        new SpanCase("wir treffen uns auf dem spiel platz", "spiel platz", "Spielplatz"),
        new SpanCase("vor uns steht ein burg tor", "burg tor", "Burgtor"),
        new SpanCase("in der küche steht ein holz tisch", "holz tisch", "Holztisch"),
        new SpanCase("ich trage eine gold rüstung", "gold rüstung", "Goldrüstung"),
        new SpanCase("ich brauche eine diamant spitzhacke", "diamant spitzhacke", "Diamantspitzhacke"),
        new SpanCase("mein diamant helm glänzt schön", "diamant helm", "Diamanthelm"),
        new SpanCase("in der küche steht ein stein ofen", "stein ofen", "Steinofen"),
        new SpanCase("dort steht ein stein haus", "stein haus", "Steinhaus"),
        new SpanCase("oben steht ein wasser turm", "wasser turm", "Wasserturm"),
        new SpanCase("ich brauche ein feuer zeug", "feuer zeug", "Feuerzeug"),
        new SpanCase("wir finden eine schatz truhe", "schatz truhe", "Schatztruhe"),
        new SpanCase("da liegt eine schatz kiste", "schatz kiste", "Schatzkiste"),
        new SpanCase("über den fluss führt eine holz brücke", "holz brücke", "Holzbrücke"),
        new SpanCase("ich habe ein holz schwert", "holz schwert", "Holzschwert"),
        new SpanCase("wir brauchen ein flug zeug", "flug zeug", "Flugzeug"),
        new SpanCase("sie besucht eine musik schule", "musik schule", "Musikschule"),
        new SpanCase("wir bauen eine mob farm", "mob farm", "Mobfarm"),
        new SpanCase("mein dia schwert ist verzaubert", "dia schwert", "Diaschwert"),
        new SpanCase("hier steht eine creeper farm", "creeper farm", "Creeperfarm"),
        new SpanCase("im garten wächst ein apfel baum", "apfel baum", "Apfelbaum"),
        new SpanCase("wir bauen mit sand stein", "sand stein", "Sandstein")
    );

    private static final List<NegCase> DIM3_NEGATIVES = List.of(
        // Mengen / Behaelter / Plurale
        new NegCase("ich trinke eine flasche wasser", true),
        new NegCase("wir holen zwei eimer sand", true),
        new NegCase("im lager stehen drei kisten holz", true),
        new NegCase("ich trage einen sack kohle", true),
        new NegCase("wir haben zwei gläser saft", true),
        new NegCase("gib mir bitte ein stück fleisch", true),
        new NegCase("auf dem tisch steht ein korb brot", true),
        new NegCase("ich habe zwei stacks kies dabei", true),
        new NegCase("hier liegt eine box steine", true),
        new NegCase("im keller steht ein fass honig", true),
        // 3er- und 4er-Listen
        new NegCase("ich sammle holz stein und gold", true),
        new NegCase("wir brauchen sand glas erde und kies", true),
        new NegCase("in der truhe liegen brot käse und äpfel", true),
        new NegCase("ich habe wolle leder papier und ton", true),
        // Zeitangaben
        new NegCase("dieses jahr sommer wird sehr warm", true),
        new NegCase("am montag abend spielen wir zusammen", true),
        new NegCase("jeden freitag nachmittag bauen wir weiter", true),
        new NegCase("im winter schnee schippen macht müde", true),
        // Ortsangaben (standalone PP place nouns)
        new NegCase("am spawn holz verschenken ist nett", true),
        new NegCase("im keller gold lagern ist sicher", true),
        new NegCase("im dorf brot kaufen geht schnell", true),
        new NegCase("im wald steine suchen dauert lange", true),
        new NegCase("auf dem markt äpfel holen lohnt sich", true),
        new NegCase("im garten blumen pflanzen macht spaß", true),
        // Nebensaetze (Subjekt + Objekt)
        new NegCase("weil der spieler holz farmt warten wir", true),
        new NegCase("wenn mein freund zeit hat bauen wir", true),
        new NegCase("ob das haus feuer fängt prüfen wir", true),
        // Dativ + Akkusativ
        new NegCase("ich gebe dem lehrer bücher zurück", true),
        new NegCase("wir bringen dem dorf wasser mit", true),
        new NegCase("sie schenkt dem kind kuchen heute", true)
    );

    // ==================== Dimension 4: Verschmolzene Phrasen & Kontraktionen (trySplitMergedWords) ====================

    private static final List<SpanCase> DIM4_POSITIVES = List.of(
        new SpanCase("das stimmt garnicht so", "garnicht", "gar nicht"),
        new SpanCase("ich komme aufjedenfall mit", "aufjedenfall", "auf jeden Fall"),
        new SpanCase("das mache ich aufkeinenfall allein", "aufkeinenfall", "auf keinen Fall"),
        new SpanCase("zumglück habe ich fackeln dabei", "zumglück", "zum Glück"),
        new SpanCase("das war ausversehen passiert", "ausversehen", "aus Versehen"),
        new SpanCase("zumbeispiel kann man hier angeln", "zumbeispiel", "zum Beispiel"),
        new SpanCase("meinst du das imernst jetzt", "imernst", "im Ernst"),
        new SpanCase("das spiel ist noch nicht zuende", "zuende", "zu Ende"),
        new SpanCase("ich habe keineahnung wo das liegt", "keineahnung", "keine Ahnung"),
        new SpanCase("ich werde dir gleich bescheidsagen", "bescheidsagen", "Bescheid sagen"),
        new SpanCase("hastdu heute noch etwas zeit", "hastdu", "hast du"),
        new SpanCase("bistdu schon in der höhle", "bistdu", "bist du"),
        new SpanCase("istes draußen schon dunkel", "istes", "ist es"),
        new SpanCase("kannstdu mir kurz eine fackel leihen", "kannstdu", "kannst du"),
        new SpanCase("das ist mein erstemal hier", "erstemal", "erste Mal"),
        new SpanCase("ich freue mich jedesmal darauf", "jedesmal", "jedes Mal"),
        new SpanCase("kokmal was ich gebaut habe", "kokmal", "guck mal"),
        new SpanCase("kuckmal oben auf dem turm", "kuckmal", "guck mal"),
        new SpanCase("kommal bitte schnell herunter", "kommal", "komm mal"),
        new SpanCase("wartmal kurz am eingang", "wartmal", "warte mal"),
        new SpanCase("sagmal wo dein haus steht", "sagmal", "sag mal"),
        new SpanCase("was willstn heute noch bauen", "willstn", "willst du denn"),
        new SpanCase("was machstn gerade im keller", "machstn", "machst du denn"),
        new SpanCase("wohin gehstn jetzt noch schnell", "gehstn", "gehst du denn")
    );

    private static final List<NegCase> DIM4_NEGATIVES = List.of(
        // Trennbare Verben (hochbauen/zubauen duerfen NICHT gesplittet werden; produktive Verben bleiben still)
        new NegCase("ich will mich hier hochbauen", false),
        new NegCase("wir müssen das loch zubauen", false),
        new NegCase("kannst du gleich mitsuchen", true),
        new NegCase("wir wollen zusammen mitgraben", true),
        new NegCase("wer hat das dort hingebaut", true),
        new NegCase("ich habe den turm mitgebaut", true),
        new NegCase("wir wollen das dorf aufbauen", true),
        new NegCase("ich muss den kies abbauen", true),
        new NegCase("wir können das haus umbauen", true),
        new NegCase("ich will eine tür einbauen", true),
        // Echte Komposita (muessen still & ungesplittet bleiben)
        new NegCase("mein Baumhaus ist sehr gemütlich", true),
        new NegCase("das Diamantschwert liegt in der truhe", true),
        new NegCase("am Spielplatz treffen sich alle", true),
        new NegCase("die Schatztruhe steht im keller", true),
        new NegCase("das Netherportal leuchtet lila", true),
        new NegCase("der Schneeball flog sehr weit", true),
        new NegCase("das Feuerzeug brauche ich jetzt", true),
        new NegCase("das Schlafzimmer hat zwei fenster", true),
        // Eigennamen (duerfen NICHT in "Ein Block" / "Neue Welt" / "Im Dorf" gesplittet werden!)
        new NegCase("wir spielen heute auf Einblock", false),
        new NegCase("mein haus steht auf Neuewelt", false),
        new NegCase("wir treffen uns in Imdorf", false),
        new NegCase("er wohnt neben Vormtor hier", false),
        new NegCase("wir wandern nach Zumbach los", false),
        new NegCase("unser dorf heißt Warma heute", false)
    );

    // ==================== Dimension 5: Alle 17 Satz-Kontext-Regeln ====================

    private static final List<RuleCase> DIM5_POSITIVES = List.of(
        // 1. sahen_sachen (Tier 2)
        new RuleCase("wo liegen meine sahen denn", "sahen", "Sachen", "sahen_sachen"),
        new RuleCase("hast du unsere sahen gefunden", "sahen", "Sachen", "sahen_sachen"),
        new RuleCase("bring bitte deine sahen mit", "sahen", "Sachen", "sahen_sachen"),
        // 2. du_verb (Tier 2)
        new RuleCase("du baut eine riesige burg", "baut", "baust", "du_verb"),
        new RuleCase("du hat mein schwert gefunden", "hat", "hast", "du_verb"),
        new RuleCase("wann kommt du endlich vorbei", "kommt", "kommst", "du_verb"),
        new RuleCase("warum bis du noch wach", "bis", "bist", "du_verb"),
        new RuleCase("wo wohn du auf der karte", "wohn", "wohnst", "du_verb"),
        // 3. seid_seit (Tier 2)
        new RuleCase("wann seit ihr morgen online", "seit", "seid", "seid_seit"),
        new RuleCase("ihr seit wirklich richtig nett", "seit", "seid", "seid_seit"),
        new RuleCase("bitte seit ruhig und fair", "seit", "seid", "seid_seit"),
        new RuleCase("seid drei wochen bauen wir hier", "seid", "seit", "seid_seit"),
        new RuleCase("ich wohne hier seid gestern", "seid", "seit", "seid_seit"),
        new RuleCase("seid ostern spiele ich wieder", "seid", "seit", "seid_seit"),
        // 4. tot_tod (Tier 2)
        new RuleCase("der drache ist schon tod", "tod", "tot", "tot_tod"),
        new RuleCase("das skelett war tod", "tod", "tot", "tot_tod"),
        new RuleCase("wir sind komplett tod", "tod", "tot", "tot_tod"),
        new RuleCase("sein tot im nether war bitter", "tot", "Tod", "tot_tod"),
        new RuleCase("nach dem tot verliert man punkte", "tot", "Tod", "tot_tod"),
        // 5. wieder_wider (Tier 2)
        new RuleCase("wir bauen morgen wider weiter", "wider", "wieder", "wieder_wider"),
        new RuleCase("es regnet schon wider draußen", "wider", "wieder", "wieder_wider"),
        new RuleCase("komm bald wider zurück", "wider", "wieder", "wieder_wider"),
        // 6. viel_fiel (Tier 2)
        new RuleCase("ich habe sehr fiel stein gesammelt", "fiel", "viel", "viel_fiel"),
        new RuleCase("der neue turm ist fiel höher", "fiel", "viel", "viel_fiel"),
        new RuleCase("wir wünschen euch fiel erfolg", "fiel", "viel", "viel_fiel"),
        new RuleCase("er viel vom turm herab", "viel", "fiel", "viel_fiel"),
        new RuleCase("sie viel herunter in den schnee", "viel", "fiel", "viel_fiel"),
        // 7. war_wahr (Tier 2)
        new RuleCase("es wahr echt spät gestern", "wahr", "war", "war_wahr"),
        new RuleCase("wann wahr der kampf vorbei", "wahr", "war", "war_wahr"),
        new RuleCase("wahr er heute schon online", "wahr", "war", "war_wahr"),
        new RuleCase("ist es echt war", "war", "wahr", "war_wahr"),
        new RuleCase("es kann nicht war sein", "war", "wahr", "war_wahr"),
        // 8. mehr_meer (Tier 2)
        new RuleCase("wir segeln übers mehr nach süden", "mehr", "Meer", "mehr_meer"),
        new RuleCase("am mehr stehen hohe palmen", "mehr", "Meer", "mehr_meer"),
        new RuleCase("ich brauche bisschen meer holz", "meer", "mehr", "mehr_meer"),
        new RuleCase("wir haben etwas meer zeit heute", "meer", "mehr", "mehr_meer"),
        // 9. wir_verb (Tier 3)
        new RuleCase("wir sucht eine neue insel", "sucht", "suchen", "wir_verb"),
        new RuleCase("aber wir kommt gleich zurück", "kommt", "kommen", "wir_verb"),
        new RuleCase("wir wollt ein großes schloss bauen", "wollt", "wollen", "wir_verb"),
        new RuleCase("wir müsst noch eisen schmelzen", "müsst", "müssen", "wir_verb"),
        // 10. ihr_verb (Tier 3)
        new RuleCase("ihr hilft uns beim dach", "hilft", "helft", "ihr_verb"),
        new RuleCase("ihr nimmt bitte alle fackeln mit", "nimmt", "nehmt", "ihr_verb"),
        new RuleCase("ihr schläft heute sehr lange", "schläft", "schlaft", "ihr_verb"),
        new RuleCase("bitte geht rüber und gibt uns steine", "gibt", "gebt", "ihr_verb"),
        // 11. man_mann (Tier 3)
        new RuleCase("weil mann hier gut handeln kann", "mann", "man", "man_mann"),
        new RuleCase("hier findet mann viele smaragde", "mann", "man", "man_mann"),
        new RuleCase("ein netter man hilft beim bauen", "man", "Mann", "man_mann"),
        new RuleCase("dein man wartet schon draußen", "man", "Mann", "man_mann"),
        // 12. den_denn (Tier 3)
        new RuleCase("durch denn langen tunnel laufen wir", "denn", "den", "den_denn"),
        new RuleCase("über denn fluss führt eine brücke", "denn", "den", "den_denn"),
        new RuleCase("wieso den schon wieder regen", "den", "denn", "den_denn"),
        new RuleCase("wie heißt du den?", "den", "denn", "den_denn"),
        // 13. wen_wenn (Tier 3)
        new RuleCase("ohne wenn fangen wir nicht an", "wenn", "wen", "wen_wenn"),
        new RuleCase("wenn fragst du wegen dem holz", "wenn", "wen", "wen_wenn"),
        new RuleCase("wen wir genug eisen haben bauen wir", "wen", "wenn", "wen_wenn"),
        new RuleCase("nur wen sie pünktlich kommt starten wir", "wen", "wenn", "wen_wenn"),
        // 14. im_ihm (Tier 3)
        new RuleCase("ich war gestern bei im", "im", "ihm", "im_ihm"),
        new RuleCase("zeig im bitte den neuen weg", "im", "ihm", "im_ihm"),
        new RuleCase("wir sitzen ihm boot auf dem see", "ihm", "im", "im_ihm"),
        new RuleCase("er bleibt ihm wald bei den bäumen", "ihm", "im", "im_ihm"),
        // 15. in_ihn (Tier 3)
        new RuleCase("wir kämpfen gegen in in der arena", "in", "ihn", "in_ihn"),
        new RuleCase("ich suche in schon sehr lange", "in", "ihn", "in_ihn"),
        new RuleCase("ich laufe ihn den tiefen wald", "ihn", "in", "in_ihn"),
        new RuleCase("er springt ihn das kalte wasser", "ihn", "in", "in_ihn"),
        // 16. das_dass (Tier 3)
        new RuleCase("dass klappt bestimmt sehr gut", "dass", "das", "das_dass"),
        new RuleCase("über dass thema reden wir morgen", "dass", "das", "das_dass"),
        new RuleCase("danke das ihr gewartet habt", "das", "dass", "das_dass"),
        new RuleCase("schade das wir aufhören müssen", "das", "dass", "das_dass"),
        // 17. ist_isst (Tier 3)
        new RuleCase("mein bogen isst schon kaputt", "isst", "ist", "ist_isst"),
        new RuleCase("er isst gerade offline gegangen", "isst", "ist", "ist_isst"),
        new RuleCase("er ist gerne suppe", "ist", "isst", "ist_isst"),
        new RuleCase("sie ist gerade pizza", "ist", "isst", "ist_isst"),
        new RuleCase("man ist hier melone", "ist", "isst", "ist_isst")
    );

    private static final List<String> DIM5_HARD_NEGATIVES = List.of(
        // Kommalose Nebensaetze
        "ich denke das funktioniert gut",
        "sag uns wenn ihr fertig seid",
        "ich weiß nicht wen sie heute fragt",
        "schau bitte ob das tor offen ist",
        "ich glaube wir bauen morgen weiter",
        "frag mal wen er eingeladen hat",
        // Dativ-ihr
        "ich leihe ihr mein schwert",
        "ihr gefällt die neue burg",
        "ihr fällt bestimmt noch was ein",
        "aber ihr gibt er das buch",
        "wir bauen ihr eine kleine hütte",
        "das neue dach passt gut zu ihr",
        // Relativsaetze
        "das schwert das ich geschmiedet habe",
        "der turm den wir gestern gebaut haben",
        "das dorf das am fluss liegt",
        "der spieler den ich eben gesehen habe",
        "das buch das auf dem tisch liegt",
        // Absentiv
        "er ist gerade essen",
        "sie ist brot kaufen",
        "er ist kuchen holen",
        "man ist kurz essen",
        "sie ist fleisch braten",
        // Imperative
        "Seid bitte heute Abend pünktlich!",
        "Seid 5 Minuten bitte ruhig!",
        "Kinder seid mal leise!",
        "Kommt bitte schnell her und helft uns!",
        "Mach du erst mal das Dach!",
        "Nehmt euch alle genug Fackeln mit!",
        // Subtile Homophon- & Grammatik-Schutzregeln
        "ich nehme das kaum wahr",
        "die lampe spiegelt sich im glas wider",
        "wie wahr",
        "er handelte wider die natur",
        "er fiel über den stein",
        "er ist ihm nicht böse",
        "ich habe ihn 3 tage lang gesucht",
        "ich habe ihn 2x gesehen",
        "er steigt ein man hört nichts",
        "wo hast du den gefunden"
    );

    // ==================== Dimension 6: Gemischte Mehrwort-Saetze & Clean-Pass / Tier-Check ====================

    private static final List<MultiSentenceCase> DIM6_MULTI_ERROR = List.of(
        new MultiSentenceCase("ich habe kain holz und will noch meer", List.of(
            new MultiExpect("kain", "kein", false, null),
            new MultiExpect("meer", "mehr", false, "mehr_meer")
        )),
        new MultiSentenceCase("wir gehen wider in den walt", List.of(
            new MultiExpect("wider", "wieder", false, "wieder_wider"),
            new MultiExpect("walt", "Wald", false, null)
        )),
        new MultiSentenceCase("du macht heute fil arbeit", List.of(
            new MultiExpect("macht", "machst", false, "du_verb"),
            new MultiExpect("fil", "viel", false, null)
        )),
        new MultiSentenceCase("wir ist gleich auf dem spiel platz", List.of(
            new MultiExpect("ist", "sind", false, "wir_verb"),
            new MultiExpect("spiel platz", "Spielplatz", true, null)
        )),
        new MultiSentenceCase("ich bin wider in mein baum haus geklettert", List.of(
            new MultiExpect("wider", "wieder", false, "wieder_wider"),
            new MultiExpect("baum haus", "Baumhaus", true, null)
        )),
        new MultiSentenceCase("er wahr gestern am nether portal", List.of(
            new MultiExpect("wahr", "war", false, "war_wahr"),
            new MultiExpect("nether portal", "Netherportal", true, null)
        )),
        new MultiSentenceCase("ich wahr garnicht da gestern", List.of(
            new MultiExpect("wahr", "war", false, "war_wahr"),
            new MultiExpect("garnicht", "gar nicht", false, null)
        )),
        new MultiSentenceCase("wir ist aufjedenfall dabei heute", List.of(
            new MultiExpect("ist", "sind", false, "wir_verb"),
            new MultiExpect("aufjedenfall", "auf jeden Fall", false, null)
        )),
        new MultiSentenceCase("ic hgehe heute in ein baum haus", List.of(
            new MultiExpect("ic hgehe", "ich gehe", false, null),
            new MultiExpect("baum haus", "Baumhaus", true, null)
        )),
        new MultiSentenceCase("ich habe mein werk tseug hir fer gessen", List.of(
            new MultiExpect("werk tseug", "Werkzeug", true, null),
            new MultiExpect("hir", "hier", false, null),
            new MultiExpect("fer gessen", "vergessen", true, null)
        )),
        new MultiSentenceCase("wir ist gestern hir gewesen und haben kain brot gefunden", List.of(
            new MultiExpect("ist", "sind", false, "wir_verb"),
            new MultiExpect("hir", "hier", false, null),
            new MultiExpect("kain", "kein", false, null)
        )),
        new MultiSentenceCase("ich habe gestern maine sahen im mehr vergessen", List.of(
            new MultiExpect("maine", "meine", false, null),
            new MultiExpect("sahen", "Sachen", false, "sahen_sachen"),
            new MultiExpect("mehr", "Meer", false, "mehr_meer")
        ))
    );

    private record CleanPassCase(String sentence, String suppressedRuleId, String expectedBasicTypo) {}

    private static final List<CleanPassCase> DIM6_CLEAN_PASS_CASES = List.of(
        new CleanPassCase("ihr seit hir fole lustig", "seid_seit", "hir"),
        new CleanPassCase("ich wahr gester hir unten", "war_wahr", "gester"),
        new CleanPassCase("du macht gester fole fehler", "du_verb", "gester"),
        new CleanPassCase("wir ist hir fole schnel", "wir_verb", "hir"),
        new CleanPassCase("er ist gester ain apfel", "ist_isst", "gester")
    );

    private static final List<String> DIM6_CLEAN_NEGATIVES = List.of(
        "wir haben gestern ein großes baumhaus am fluss gebaut",
        "ich glaube dass wir morgen wieder am spielplatz starten können",
        "er isst gerade brot und wartet seit zwei minuten auf uns",
        "wenn du noch genug holz hast bauen wir eine lange brücke",
        "ich habe ihm im chat gesagt dass das schwert wieder da ist",
        "wir gehen nach dem spiel zusammen ins dorf zurück"
    );

    @BeforeAll
    static void initEngine() {
        engine = SharedTestEngine.get();
        assertTrue(engine.isReady(), "SharedTestEngine must be ready");
    }

    @BeforeEach
    void resetEngine() {
        SharedTestEngine.resetDefault(engine);
    }

    private static boolean isSpaceShiftIssue(SpellEngine.Issue iss) {
        return !iss.joinedCompound() && iss.typed().indexOf(' ') >= 0;
    }

    private static boolean hasSpaceSplitSuggestion(List<SpellEngine.Issue> issues) {
        for (SpellEngine.Issue iss : issues) {
            if (iss.typed().indexOf(' ') >= 0) continue;
            for (SpellEngine.Suggestion sug : iss.suggestions()) {
                if (sug.word().indexOf(' ') >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void fullSixDimensionSentenceAndBoundaryBenchmark() {
        // Verify all 17 distinct context rule IDs are covered in Dimension 5
        Set<String> coveredRuleIds = new LinkedHashSet<>();
        for (RuleCase rc : DIM5_POSITIVES) {
            coveredRuleIds.add(rc.expectedRuleId());
        }
        assertEquals(17, coveredRuleIds.size(),
            () -> "Dimension 5 must cover all 17 context rules, found " + coveredRuleIds.size() + ": " + coveredRuleIds);

        DimMetrics d1 = evalDim1SpaceShift();
        DimMetrics d2 = evalDim2JoinCompoundWithTypo();
        DimMetrics d3 = evalDim3JoinValidCompound();
        DimMetrics d4 = evalDim4SplitMergedWords();
        DimMetrics d5 = evalDim5ContextRules();
        DimMetrics d6 = evalDim6MixedCleanPassAndTierGating();

        List<DimMetrics> allDims = List.of(d1, d2, d3, d4, d5, d6);

        int totPos = 0, totNeg = 0, totTp = 0, totFp = 0, totFn = 0;
        List<String> allFpLogs = new ArrayList<>();
        List<String> allFnLogs = new ArrayList<>();
        for (DimMetrics m : allDims) {
            totPos += m.nPos;
            totNeg += m.nNeg;
            totTp += m.tp;
            totFp += m.fp;
            totFn += m.fn;
            for (String s : m.fpLog) allFpLogs.add("[" + m.name + "] " + s);
            for (String s : m.fnLog) allFnLogs.add("[" + m.name + "] " + s);
        }

        double totPrec = (totTp + totFp) > 0 ? (100.0 * totTp) / (totTp + totFp) : 100.0;
        double totRec = (totTp + totFn) > 0 ? (100.0 * totTp) / (totTp + totFn) : 100.0;
        double totFpr = totNeg > 0 ? (100.0 * totFp) / totNeg : 0.0;

        StringBuilder table = new StringBuilder();
        table.append("\n========================= 6-DIMENSIONEN SATZ- & WORTGRENZEN-BENCHMARK =========================\n");
        table.append(String.format(Locale.ROOT,
            "%-34s | %5s | %5s | %4s | %3s | %3s | %7s | %7s | %6s | %6s%n",
            "Dimension", "N_pos", "N_neg", "TP", "FP", "FN", "Prec%", "Rec%", "FPR%", "Oracl"));
        table.append("-----------------------------------+-------+-------+------+-----+-----+---------+---------+--------+-------\n");
        for (DimMetrics m : allDims) {
            double prec = (m.tp + m.fp) > 0 ? (100.0 * m.tp) / (m.tp + m.fp) : 100.0;
            double rec = (m.tp + m.fn) > 0 ? (100.0 * m.tp) / (m.tp + m.fn) : 100.0;
            double fpr = m.nNeg > 0 ? (100.0 * m.fp) / m.nNeg : 0.0;
            table.append(String.format(Locale.ROOT,
                "%-34s | %5d | %5d | %4d | %3d | %3d | %6.2f%% | %6.2f%% | %5.2f%% | %6s%n",
                m.name, m.nPos, m.nNeg, m.tp, m.fp, m.fn, prec, rec, fpr, m.oracleBound));
        }
        table.append("-----------------------------------+-------+-------+------+-----+-----+---------+---------+--------+-------\n");
        table.append(String.format(Locale.ROOT,
            "%-34s | %5d | %5d | %4d | %3d | %3d | %6.2f%% | %6.2f%% | %5.2f%% | %6s%n",
            "GESAMT (6 Dimensionen)", totPos, totNeg, totTp, totFp, totFn, totPrec, totRec, totFpr, "0.0%*"));
        table.append("* Einzelwort-Orakel-Obergrenze = 0.0% auf Dim. 1, 2, 3 und 5 (wortgrenzen-/kontextabhaengig)\n");
        table.append("===============================================================================================\n");
        System.out.print(table);

        final int finalTotFp = totFp;
        assertEquals(0, finalTotFp,
            () -> String.format(Locale.ROOT,
                "Expected 0.0%% overall FPR, found %d FP(s) (FPR %.2f%%):\n%s",
                finalTotFp, totFpr, String.join("\n", allFpLogs)));
        assertTrue(totPrec >= 98.0,
            () -> String.format(Locale.ROOT, "Overall precision %.2f%% below 98.0%%:\n%s",
                totPrec, String.join("\n", allFpLogs)));
        assertTrue(totRec >= 90.0,
            () -> String.format(Locale.ROOT, "Overall recall %.2f%% below 90.0%%. FNs:\n%s",
                totRec, String.join("\n", allFnLogs)));
    }

    private DimMetrics evalDim1SpaceShift() {
        DimMetrics m = new DimMetrics("1. Leerzeichen-Verschieber", "0.0%");
        for (SpanCase tc : DIM1_POSITIVES) {
            m.nPos++;
            List<SpellEngine.Issue> issues = engine.checkMessage(tc.sentence(), List.of());
            boolean hit = false;
            for (SpellEngine.Issue iss : issues) {
                if (!isSpaceShiftIssue(iss)) continue;
                boolean ok = iss.typed().equals(tc.expectedTyped())
                    && !iss.suggestions().isEmpty()
                    && iss.suggestions().get(0).word().equalsIgnoreCase(tc.expectedFix());
                if (ok) {
                    hit = true;
                } else {
                    m.fp++;
                    m.fpLog.add("Pos wrong shift in \"" + tc.sentence() + "\": " + iss);
                }
            }
            if (hit) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("\"" + tc.sentence() + "\" expected \"" + tc.expectedTyped() + "\" -> \"" + tc.expectedFix() + "\", got " + issues);
            }
        }
        for (NegCase nc : DIM1_NEGATIVES) {
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(nc.sentence(), List.of());
            boolean falseShift = issues.stream().anyMatch(SentenceAndBoundaryBenchmarkTest::isSpaceShiftIssue);
            boolean brokenSilence = nc.mustBeCompletelySilent() && !issues.isEmpty();
            if (falseShift || brokenSilence) {
                m.fp++;
                m.fpLog.add("Neg FP in \"" + nc.sentence() + "\": " + issues);
            }
        }
        return m;
    }

    private DimMetrics evalDim2JoinCompoundWithTypo() {
        DimMetrics m = new DimMetrics("2. Getrennte Komposita (Tippf.)", "0.0%");
        for (SpanCase tc : DIM2_POSITIVES) {
            m.nPos++;
            List<SpellEngine.Issue> issues = engine.checkMessage(tc.sentence(), List.of());
            boolean hit = false;
            for (SpellEngine.Issue iss : issues) {
                if (!iss.joinedCompound()) continue;
                boolean ok = iss.typed().equals(tc.expectedTyped())
                    && !iss.suggestions().isEmpty()
                    && iss.suggestions().get(0).word().equals(tc.expectedFix());
                if (ok) {
                    hit = true;
                } else {
                    m.fp++;
                    m.fpLog.add("Pos wrong join in \"" + tc.sentence() + "\": " + iss);
                }
            }
            if (hit) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("\"" + tc.sentence() + "\" expected \"" + tc.expectedTyped() + "\" -> \"" + tc.expectedFix() + "\", got " + issues);
            }
        }
        for (NegCase nc : DIM2_NEGATIVES) {
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(nc.sentence(), List.of());
            boolean falseJoin = issues.stream().anyMatch(SpellEngine.Issue::joinedCompound);
            boolean brokenSilence = nc.mustBeCompletelySilent() && !issues.isEmpty();
            if (falseJoin || brokenSilence) {
                m.fp++;
                m.fpLog.add("Neg FP in \"" + nc.sentence() + "\": " + issues);
            }
        }
        return m;
    }

    private DimMetrics evalDim3JoinValidCompound() {
        DimMetrics m = new DimMetrics("3. Getrennte gueltige Komposita", "0.0%");
        for (SpanCase tc : DIM3_POSITIVES) {
            m.nPos++;
            List<SpellEngine.Issue> issues = engine.checkMessage(tc.sentence(), List.of());
            boolean hit = false;
            for (SpellEngine.Issue iss : issues) {
                if (!iss.joinedCompound()) continue;
                boolean ok = iss.typed().equals(tc.expectedTyped())
                    && !iss.suggestions().isEmpty()
                    && iss.suggestions().get(0).word().equals(tc.expectedFix());
                if (ok) {
                    hit = true;
                } else {
                    m.fp++;
                    m.fpLog.add("Pos wrong valid-join in \"" + tc.sentence() + "\": " + iss);
                }
            }
            if (hit) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("\"" + tc.sentence() + "\" expected \"" + tc.expectedTyped() + "\" -> \"" + tc.expectedFix() + "\", got " + issues);
            }
        }
        for (NegCase nc : DIM3_NEGATIVES) {
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(nc.sentence(), List.of());
            if (!issues.isEmpty()) {
                m.fp++;
                m.fpLog.add("Neg FP in \"" + nc.sentence() + "\": " + issues);
            }
        }
        return m;
    }

    private DimMetrics evalDim4SplitMergedWords() {
        DimMetrics m = new DimMetrics("4. Verschmolzene Phrasen/Kontr.", "n/a");
        for (SpanCase tc : DIM4_POSITIVES) {
            m.nPos++;
            List<SpellEngine.Issue> issues = engine.checkMessage(tc.sentence(), List.of());
            boolean hit = false;
            for (SpellEngine.Issue iss : issues) {
                if (iss.typed().equals(tc.expectedTyped())) {
                    if (!iss.suggestions().isEmpty()
                            && iss.suggestions().get(0).word().equalsIgnoreCase(tc.expectedFix())) {
                        hit = true;
                    } else {
                        m.fp++;
                        m.fpLog.add("Wrong split for \"" + tc.expectedTyped() + "\" in \"" + tc.sentence() + "\": " + iss);
                    }
                }
            }
            if (hit) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("\"" + tc.sentence() + "\" expected \"" + tc.expectedTyped() + "\" -> \"" + tc.expectedFix() + "\", got " + issues);
            }
        }
        for (NegCase nc : DIM4_NEGATIVES) {
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(nc.sentence(), List.of());
            boolean falseSplit = hasSpaceSplitSuggestion(issues);
            boolean brokenSilence = nc.mustBeCompletelySilent() && !issues.isEmpty();
            if (falseSplit || brokenSilence) {
                m.fp++;
                m.fpLog.add("Neg FP in \"" + nc.sentence() + "\": " + issues);
            }
        }
        return m;
    }

    private DimMetrics evalDim5ContextRules() {
        DimMetrics m = new DimMetrics("5. Alle 17 Satz-Kontext-Regeln", "0.0%");
        for (RuleCase rc : DIM5_POSITIVES) {
            m.nPos++;
            List<SpellEngine.Issue> issues = engine.checkMessage(rc.sentence(), List.of());
            boolean hit = false;
            for (SpellEngine.Issue iss : issues) {
                if (iss.ruleId() == null) continue;
                boolean ok = iss.typed().equals(rc.expectedTyped())
                    && rc.expectedRuleId().equals(iss.ruleId())
                    && !iss.suggestions().isEmpty()
                    && iss.suggestions().get(0).word().equals(rc.expectedFix())
                    && iss.ruleHint() != null && !iss.ruleHint().isBlank();
                if (ok) {
                    hit = true;
                } else {
                    m.fp++;
                    m.fpLog.add("Wrong rule in \"" + rc.sentence() + "\": " + iss);
                }
            }
            if (hit) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("\"" + rc.sentence() + "\" expected " + rc.expectedRuleId() + " (" + rc.expectedTyped()
                    + " -> " + rc.expectedFix() + "), got " + issues);
            }
        }
        for (String validSentence : DIM5_HARD_NEGATIVES) {
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(validSentence, List.of());
            if (!issues.isEmpty()) {
                m.fp++;
                m.fpLog.add("Neg FP in \"" + validSentence + "\": " + issues);
            }
        }
        return m;
    }

    private DimMetrics evalDim6MixedCleanPassAndTierGating() {
        DimMetrics m = new DimMetrics("6. Gemischte Saetze/Stufen-Gate", "n/a");

        // 6a. Multi-error sentences (2-3 distinct error types in one sentence)
        for (MultiSentenceCase mc : DIM6_MULTI_ERROR) {
            List<SpellEngine.Issue> issues = engine.checkMessage(mc.sentence(), List.of());
            Set<Integer> matchedIndices = new HashSet<>();
            for (MultiExpect exp : mc.expectedIssues()) {
                m.nPos++;
                int foundIdx = -1;
                for (int k = 0; k < issues.size(); k++) {
                    SpellEngine.Issue iss = issues.get(k);
                    boolean ruleMatch = Objects.equals(exp.ruleIdOrNull(), iss.ruleId());
                    boolean fixMatch = !iss.suggestions().isEmpty()
                        && iss.suggestions().get(0).word().equalsIgnoreCase(exp.expectedFix());
                    if (iss.typed().equals(exp.typed())
                            && iss.joinedCompound() == exp.joinedCompound()
                            && ruleMatch && fixMatch) {
                        foundIdx = k;
                        break;
                    }
                }
                if (foundIdx >= 0) {
                    m.tp++;
                    matchedIndices.add(foundIdx);
                } else {
                    m.fn++;
                    m.fnLog.add("Multi \"" + mc.sentence() + "\" missed " + exp + ", got " + issues);
                }
            }
            for (int k = 0; k < issues.size(); k++) {
                if (!matchedIndices.contains(k)) {
                    m.fp++;
                    m.fpLog.add("Multi extra issue in \"" + mc.sentence() + "\": " + issues.get(k));
                }
            }
        }

        // 6b. Clean-pass protection (messy sentences must suppress context rules while keeping basic typos)
        for (CleanPassCase cp : DIM6_CLEAN_PASS_CASES) {
            m.nPos++;
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(cp.sentence(), List.of());
            boolean basicFound = issues.stream().anyMatch(i -> i.typed().equals(cp.expectedBasicTypo()));
            boolean contextLeaked = issues.stream().anyMatch(i -> cp.suppressedRuleId().equals(i.ruleId()));
            if (basicFound) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("Clean-pass missed basic typo '" + cp.expectedBasicTypo() + "' in \"" + cp.sentence() + "\": " + issues);
            }
            if (contextLeaked) {
                m.fp++;
                m.fpLog.add("Clean-pass leaked rule '" + cp.suppressedRuleId() + "' in \"" + cp.sentence() + "\": " + issues);
            }
        }

        // 6c. Clean multi-clause sentences (must stay completely silent)
        for (String clean : DIM6_CLEAN_NEGATIVES) {
            m.nNeg++;
            List<SpellEngine.Issue> issues = engine.checkMessage(clean, List.of());
            if (!issues.isEmpty()) {
                m.fp++;
                m.fpLog.add("Clean multi-clause FP in \"" + clean + "\": " + issues);
            }
        }

        // 6d. Tier & Strictness gating matrix (L1/L2/L3 x RELAXED/NORMAL/STRICT)
        verifyTierAndStrictnessMatrix(m);
        return m;
    }

    private void verifyTierAndStrictnessMatrix(DimMetrics m) {
        String basicSent = "ich habe kain brot";
        String tier2Sent = "ich bin wider da";
        String tier3Sent = "wir sucht ein haus";
        String validCompSent = "wir bauen ein baum haus";
        String relaxedColloqSent = "ich will mal schaun";
        String strictColloqSent = "ich habs geschafft";

        record ConfigExpect(
            int level, SpellEngine.Strictness strictness, int expectedEffLevel,
            boolean basicFires, boolean tier2Fires, boolean tier3Fires,
            boolean validCompFires, boolean relaxedColloqFires, boolean strictColloqFires
        ) {}

        List<ConfigExpect> matrix = List.of(
            new ConfigExpect(1, SpellEngine.Strictness.NORMAL,  1, true, false, false, false, true,  false),
            new ConfigExpect(2, SpellEngine.Strictness.NORMAL,  2, true, true,  false, false, true,  false),
            new ConfigExpect(3, SpellEngine.Strictness.NORMAL,  3, true, true,  true,  true,  true,  false),
            new ConfigExpect(3, SpellEngine.Strictness.RELAXED, 2, true, true,  false, false, false, false),
            new ConfigExpect(1, SpellEngine.Strictness.STRICT,  3, true, true,  true,  true,  true,  true)
        );

        try {
            for (ConfigExpect cfg : matrix) {
                engine.setAdaptiveScaffolding(true);
                engine.setScaffoldingLevel(cfg.level());
                engine.setStrictness(cfg.strictness());
                assertEquals(cfg.expectedEffLevel(), engine.effectiveScaffoldingLevel(),
                    () -> "Unexpected effectiveScaffoldingLevel for L" + cfg.level() + "/" + cfg.strictness());

                String tag = "L" + cfg.level() + "/" + cfg.strictness();
                checkGate(m, tag + " basic", basicSent, cfg.basicFires(),
                    issues -> issues.stream().anyMatch(i -> i.typed().equals("kain")));
                checkGate(m, tag + " tier2", tier2Sent, cfg.tier2Fires(),
                    issues -> issues.stream().anyMatch(i -> "wieder_wider".equals(i.ruleId())));
                checkGate(m, tag + " tier3", tier3Sent, cfg.tier3Fires(),
                    issues -> issues.stream().anyMatch(i -> "wir_verb".equals(i.ruleId())));
                checkGate(m, tag + " validComp", validCompSent, cfg.validCompFires(),
                    issues -> issues.stream().anyMatch(SpellEngine.Issue::joinedCompound));
                checkGate(m, tag + " relaxedColloq", relaxedColloqSent, cfg.relaxedColloqFires(),
                    issues -> issues.stream().anyMatch(i -> i.typed().equals("schaun")));
                checkGate(m, tag + " strictColloq", strictColloqSent, cfg.strictColloqFires(),
                    issues -> issues.stream().anyMatch(i -> i.typed().equals("habs")));
            }
        } finally {
            SharedTestEngine.resetDefault(engine);
        }
    }

    private void checkGate(
            DimMetrics m,
            String label,
            String sentence,
            boolean shouldFire,
            java.util.function.Predicate<List<SpellEngine.Issue>> detector) {
        List<SpellEngine.Issue> issues = engine.checkMessage(sentence, List.of());
        boolean fired = detector.test(issues);
        if (shouldFire) {
            m.nPos++;
            if (fired) {
                m.tp++;
            } else {
                m.fn++;
                m.fnLog.add("Gate " + label + " expected fire on \"" + sentence + "\", got " + issues);
            }
        } else {
            m.nNeg++;
            if (fired) {
                m.fp++;
                m.fpLog.add("Gate " + label + " expected silence on \"" + sentence + "\", got " + issues);
            }
        }
    }
}
