package de.tose.buchstabierbiene.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java offline cloze-sentence ("Lückentext") & German confusion-pair trainer
 * for elementary-school players (ages 7–12) in the Bienen-Heft.
 *
 * <p>Covers 17 high-frequency German confusion pairs ({@link Kind#CONFUSION_PAIR})
 * and 10 classic elementary-school orthographic, FRESCH &amp; Minecraft-chat rules ({@link Kind#SOUND_RULE}),
 * with adaptive round generation, Swiss-German {@code ß → ss} normalization,
 * and zero Minecraft dependencies.
 */
public final class ClozeTrainer {

    public static final String RULE_SS_SZ = "ss_sz";

    public enum Kind {
        CONFUSION_PAIR,
        SOUND_RULE
    }

    public record RuleInfo(
            String id,
            Kind kind,
            String title,
            String shortRule,
            String tip
    ) {}

    public record ClozeQuestion(
            String id,
            String ruleId,
            String ruleTitle,
            String memoryTip,
            String sentenceBefore,
            String sentenceAfter,
            List<String> options,
            int correctIndex,
            String wrongHint
    ) {
        public ClozeQuestion {
            options = List.copyOf(options);
        }

        /** Returns the exact correct option text. */
        public String correctAnswer() {
            return options.get(correctIndex);
        }

        /** Formats the sentence with a blank placeholder ({@code ____}). */
        public String formattedSentence() {
            String before = sentenceBefore == null ? "" : sentenceBefore.trim();
            String after = sentenceAfter == null ? "" : sentenceAfter.trim();
            if (before.isEmpty()) {
                return startsWithPunctuation(after) ? "____" + after : "____ " + after;
            }
            if (after.isEmpty()) {
                return before + " ____";
            }
            return startsWithPunctuation(after)
                    ? before + " ____" + after
                    : before + " ____ " + after;
        }

        /** Returns the completed sentence with the correct answer filled in. */
        public String completedSentence() {
            String before = sentenceBefore == null ? "" : sentenceBefore.trim();
            String after = sentenceAfter == null ? "" : sentenceAfter.trim();
            String answer = correctAnswer();
            if (before.isEmpty()) {
                return startsWithPunctuation(after) ? answer + after : answer + " " + after;
            }
            if (after.isEmpty()) {
                return before + " " + answer;
            }
            return startsWithPunctuation(after)
                    ? before + " " + answer + after
                    : before + " " + answer + " " + after;
        }

        private static boolean startsWithPunctuation(String s) {
            if (s == null || s.isEmpty()) {
                return false;
            }
            char c = s.charAt(0);
            return c == '.' || c == '!' || c == '?' || c == ',' || c == ';' || c == ':';
        }
    }

    private record QuestionTemplate(
            String id,
            String ruleId,
            int side,
            String sentenceBefore,
            String sentenceAfter,
            List<String> canonicalOptions, // index 0 is always the canonical correct answer
            String wrongHint
    ) {}

    private static final Pattern DEHNUNG_H_PATTERN = Pattern.compile("[aeiouäöü]h[lmnr]");
    private static final Pattern AUSLAUT_BDG_PATTERN = Pattern.compile(".*[a-zäöü]{2}[bdg]");
    private static final Pattern DOPPELKONSONANT_PATTERN = Pattern.compile("(nn|ll|mm|tt|pp|ff|rr)");
    private static final Set<String> DOPPELKONSONANT_HINTS = Set.of(
            "dan", "kan", "kanst", "kom", "must", "wilkommen", "past", "sin", "rüstung", "rüsstung"
    );
    private static final Set<String> GETRENNT_HINTS = Set.of(
            "garnicht", "gar nicht", "immernoch", "immer noch", "wieviel", "wie viel",
            "ausversehen", "aus versehen", "zuende", "zu ende", "vorallem", "vor allem",
            "aufjedenfall", "auf jeden fall"
    );
    private static final Set<String> MERKWOERTER_HINTS = Set.of(
            "bisschen", "bischen", "bißchen",
            "vielleicht", "vileicht", "vielleich", "fieleicht",
            "plötzlich", "plözlich",
            "nämlich", "nehmlich", "nähmlich",
            "überhaupt", "überhaubt",
            "eigentlich", "eigendlich",
            "reparatur", "reperatur"
    );

    private static final Map<String, RuleInfo> RULES;
    private static final Map<String, List<QuestionTemplate>> TEMPLATES_BY_RULE;

    static {
        Map<String, RuleInfo> rules = new LinkedHashMap<>();
        Map<String, List<QuestionTemplate>> templates = new LinkedHashMap<>();

        // =========================================================================
        // 17 CONFUSION PAIRS (Kind.CONFUSION_PAIR) — balanced across both sides
        // =========================================================================

        registerRule(rules, templates, new RuleInfo(
                "seid_seit", Kind.CONFUSION_PAIR,
                "seid ↔ seit", "ihr seid / Zeit",
                "Bei ‚ihr‘ → seid (ihr seid da). Bei Zeit → seit mit t (seit gestern)!"
        ), List.of(
                q("seid_seit_1", "seid_seit", 0, "Ihr", "super schnell beim Bauen!",
                        List.of("seid", "seit"),
                        "Bei ‚ihr‘ kommt ‚seid‘ — es gehört zum Tunwort ‚sein‘!"),
                q("seid_seit_2", "seid_seit", 0, "Wo", "ihr gerade in der Höhle?",
                        List.of("seid", "seit"),
                        "Mit ‚ihr‘ schreibst du ‚seid‘ mit d (von ‚sein‘)!"),
                q("seid_seit_3", "seid_seit", 0, "Wann", "ihr wieder auf dem Server?",
                        List.of("seid", "seit"),
                        "Hier steckt ‚ihr‘ drin — da gehört ‚seid‘ mit d hin!"),
                q("seid_seit_4", "seid_seit", 0, "Warum", "ihr heute so fröhlich?",
                        List.of("seid", "seit"),
                        "Es geht um ‚ihr‘ (von ‚sein‘), darum ‚seid‘ mit d!"),
                q("seid_seit_5", "seid_seit", 1, "Wir bauen", "gestern an der Burg.",
                        List.of("seit", "seid"),
                        "‚gestern‘ ist eine Zeit — Zeit und ‚seit‘ haben beide ein t!"),
                q("seid_seit_6", "seid_seit", 1, "Ich spiele", "einer Stunde Minecraft.",
                        List.of("seit", "seid"),
                        "Bei einer Zeitangabe wie ‚einer Stunde‘ steht ‚seit‘ mit t!"),
                q("seid_seit_7", "seid_seit", 1, "Es regnet", "heute Morgen im Dorf.",
                        List.of("seit", "seid"),
                        "Geht es um Zeit? Dann nimm ‚seit‘ mit t wie ‚Zeit‘!"),
                q("seid_seit_8", "seid_seit", 1, "Mein Hund wartet", "zehn Minuten hier.",
                        List.of("seit", "seid"),
                        "‚zehn Minuten‘ zeigt eine Zeit — deshalb ‚seit‘ mit t!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "tot_tod", Kind.CONFUSION_PAIR,
                "tot ↔ Tod", "Wie ist es? / der Tod",
                "Wie ist etwas? → tot (klein, mit t). Mit ‚der‘ davor → der Tod (groß, mit d)!"
        ), List.of(
                q("tot_tod_1", "tot_tod", 0, "Der Enderdrache ist", "und wir haben gewonnen!",
                        List.of("tot", "Tod"),
                        "Wie ist der Drache? Das Wie-Wort ‚tot‘ schreibt man klein mit t!"),
                q("tot_tod_2", "tot_tod", 0, "Die kleine Blume war", "ohne Wasser im Topf.",
                        List.of("tot", "Tod"),
                        "Es beschreibt, wie die Blume war — also klein ‚tot‘ mit t!"),
                q("tot_tod_3", "tot_tod", 0, "Der Boss im Spiel ist", "und wir jubeln laut!",
                        List.of("tot", "Tod"),
                        "Wie ist der Boss im Spiel? ‚tot‘ ist ein Wie-Wort: klein mit t!"),
                q("tot_tod_4", "tot_tod", 1, "Vor dem", "im Spiel schützt ein Totem.",
                        List.of("Tod", "tot"),
                        "Hier steht ‚dem‘ davor — das Namenwort ‚Tod‘ schreibt man groß mit d!"),
                q("tot_tod_5", "tot_tod", 1, "Nach einem", "im Spiel starte ich sofort neu.",
                        List.of("Tod", "tot"),
                        "Nach ‚einem‘ kommt das Namenwort ‚Tod‘ — groß und mit d!"),
                q("tot_tod_6", "tot_tod", 1, "Ein", "durch einen Creeper kostet nur XP.",
                        List.of("Tod", "tot"),
                        "Mit ‚Ein‘ davor ist ‚Tod‘ ein Namenwort: groß mit d!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "wieder_wider", Kind.CONFUSION_PAIR,
                "wieder ↔ wider", "nochmal / gegen",
                "Nochmal → wieder mit ie (wieder spielen). Gegen → wider ohne e (wider den Strom)!"
        ), List.of(
                q("wieder_wider_1", "wieder_wider", 0, "Morgen spielen wir", "zusammen auf dem Server.",
                        List.of("wieder", "wider"),
                        "Meinst du ‚noch einmal‘? Dann gehört ‚wieder‘ mit ie hin!"),
                q("wieder_wider_2", "wieder_wider", 0, "Kommst du gleich", "zurück ins Dorf?",
                        List.of("wieder", "wider"),
                        "Für ‚nochmal‘ oder ‚zurück‘ schreibt man ‚wieder‘ mit ie!"),
                q("wieder_wider_3", "wieder_wider", 0, "Die Sonne scheint", "über unserem Haus.",
                        List.of("wieder", "wider"),
                        "Die Sonne scheint erneut — also ‚wieder‘ mit ie!"),
                q("wieder_wider_4", "wieder_wider", 1, "Das kleine Boot fährt", "den starken Strom.",
                        List.of("wider", "wieder"),
                        "Hier bedeutet es ‚gegen den Strom‘ — darum ‚wider‘ ohne e!"),
                q("wieder_wider_5", "wieder_wider", 1, "Der Ritter handelte", "alle strengen Regeln.",
                        List.of("wider", "wieder"),
                        "Es bedeutet ‚gegen alle Regeln‘ — dafür steht ‚wider‘ nur mit i!"),
                q("wieder_wider_6", "wieder_wider", 1, "Der Plan klappt", "Erwarten richtig gut!",
                        List.of("wider", "wieder"),
                        "‚wider Erwarten‘ heißt ‚gegen die Erwartung‘ — also ‚wider‘ ohne e!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "viel_fiel", Kind.CONFUSION_PAIR,
                "viel ↔ fiel", "Menge / fallen",
                "Große Menge → viel mit v (viel Eisen). Von ‚fallen‘ → fiel mit f (der Apfel fiel)!"
        ), List.of(
                q("viel_fiel_1", "viel_fiel", 0, "Ich habe", "Eisen in der Mine gefunden.",
                        List.of("viel", "fiel"),
                        "Es geht um eine große Menge Eisen — darum ‚viel‘ mit v!"),
                q("viel_fiel_2", "viel_fiel", 0, "Wir hatten heute", "Spaß beim Bauen!",
                        List.of("viel", "fiel"),
                        "Eine große Menge Spaß: ‚viel‘ beginnt immer mit v!"),
                q("viel_fiel_3", "viel_fiel", 0, "Die Biene sammelt", "Honig auf der Wiese.",
                        List.of("viel", "fiel"),
                        "Wie viel Honig? Bei einer Menge schreibt man ‚viel‘ mit v!"),
                q("viel_fiel_4", "viel_fiel", 1, "Ein Apfel", "plötzlich vom hohen Baum.",
                        List.of("fiel", "viel"),
                        "Der Apfel ist gefallen — von ‚fallen‘ kommt ‚fiel‘ mit f!"),
                q("viel_fiel_5", "viel_fiel", 1, "Mein Block", "leider tief in die Schlucht.",
                        List.of("fiel", "viel"),
                        "Hier fällt etwas herunter! Von ‚fallen‘ kommt ‚fiel‘ mit f!"),
                q("viel_fiel_6", "viel_fiel", 1, "Gestern", "endlich der erste Schnee.",
                        List.of("fiel", "viel"),
                        "Der Schnee ist vom Himmel gefallen — also ‚fiel‘ mit f!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "war_wahr", Kind.CONFUSION_PAIR,
                "war ↔ wahr", "gestern war / Wahrheit",
                "Von ‚sein‘ → war ohne h (gestern war ich da). Stimmt echt → wahr mit h (Wahrheit)!"
        ), List.of(
                q("war_wahr_1", "war_wahr", 0, "Gestern", "ich lange in der Tropfsteinhöhle.",
                        List.of("war", "wahr"),
                        "Es ist die Vergangenheit von ‚sein‘ — darum ‚war‘ ohne h!"),
                q("war_wahr_2", "war_wahr", 0, "Das Abenteuer", "richtig spannend heute!",
                        List.of("war", "wahr"),
                        "Hier steckt ‚sein‘ in der Vergangenheit drin: ‚war‘ ohne h!"),
                q("war_wahr_3", "war_wahr", 0, "Die Schatztruhe", "unter dem Sand versteckt.",
                        List.of("war", "wahr"),
                        "Wo war die Truhe? Von ‚sein‘ kommt ‚war‘ ganz ohne h!"),
                q("war_wahr_4", "war_wahr", 1, "Diese Geschichte ist", "und nicht erfunden.",
                        List.of("wahr", "war"),
                        "Es geht um die Wahrheit — ‚wahr‘ schreibt man mit h!"),
                q("war_wahr_5", "war_wahr", 1, "Ist das wirklich", "oder nur ein Scherz?",
                        List.of("wahr", "war"),
                        "Stimmt es echt? Wie in ‚Wahrheit‘ steht hier ‚wahr‘ mit h!"),
                q("war_wahr_6", "war_wahr", 1, "Endlich wird mein Traum", "in unserer Stadt!",
                        List.of("wahr", "war"),
                        "‚wahr werden‘ gehört zur Wahrheit — also ‚wahr‘ mit h!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "mehr_meer", Kind.CONFUSION_PAIR,
                "mehr ↔ Meer", "noch dazu / das Meer",
                "Noch dazu → mehr mit h (mehr Holz). Großes Wasser → das Meer mit ee (am Meer)!"
        ), List.of(
                q("mehr_meer_1", "mehr_meer", 0, "Ich brauche", "Holz für das neue Dach.",
                        List.of("mehr", "Meer"),
                        "Willst du noch etwas dazu? Dann schreibt man ‚mehr‘ mit h!"),
                q("mehr_meer_2", "mehr_meer", 0, "Wir haben", "Fackeln als gestern dabei.",
                        List.of("mehr", "Meer"),
                        "Für eine größere Menge steht klein ‚mehr‘ mit h!"),
                q("mehr_meer_3", "mehr_meer", 0, "Gibt es noch", "Brot in der Vorratstruhe?",
                        List.of("mehr", "Meer"),
                        "Es geht um die Menge — also ‚mehr‘ klein und mit h!"),
                q("mehr_meer_4", "mehr_meer", 1, "Unser Boot segelt über das", "bis zur Insel.",
                        List.of("Meer", "mehr"),
                        "‚das Meer‘ ist das große Wasser — groß und mit zwei e!"),
                q("mehr_meer_5", "mehr_meer", 1, "Im tiefen", "schwimmen bunte Delfine.",
                        List.of("Meer", "mehr"),
                        "Hier ist das Wasser gemeint: das Namenwort ‚Meer‘ hat ee!"),
                q("mehr_meer_6", "mehr_meer", 1, "Am blauen", "bauen wir einen Leuchtturm.",
                        List.of("Meer", "mehr"),
                        "Es geht um das weite Wasser — ‚Meer‘ schreibt man groß mit ee!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "man_mann", Kind.CONFUSION_PAIR,
                "man ↔ Mann", "irgendwer / der Mann",
                "Irgendwer → man (klein, ein n: man baut). Person → der Mann (groß, nn: ein Mann)!"
        ), List.of(
                q("man_mann_1", "man_mann", 0, "Wie baut", "am besten eine geheime Tür?",
                        List.of("man", "Mann"),
                        "Hier ist ‚irgendwer‘ gemeint — also klein ‚man‘ mit einem n!"),
                q("man_mann_2", "man_mann", 0, "Bei Nacht sieht", "die Sterne besonders klar.",
                        List.of("man", "Mann"),
                        "Für ‚alle‘ oder ‚jemand‘ schreibt man klein ‚man‘ mit einem n!"),
                q("man_mann_3", "man_mann", 0, "Hier kann", "wunderbar Weizen anbauen.",
                        List.of("man", "Mann"),
                        "Es ist keine bestimmte Person gemeint: ‚man‘ mit nur einem n!"),
                q("man_mann_4", "man_mann", 1, "Der freundliche", "tauscht mit uns Smaragde.",
                        List.of("Mann", "man"),
                        "Hier steht ‚Der‘ davor — ‚Mann‘ ist eine Person: groß mit nn!"),
                q("man_mann_5", "man_mann", 1, "Ein älterer", "winkt uns vom Marktplatz.",
                        List.of("Mann", "man"),
                        "Nach ‚Ein‘ folgt das Namenwort ‚Mann‘ — groß und mit nn!"),
                q("man_mann_6", "man_mann", 1, "Dieser kluge", "kennt den Weg zur Festung.",
                        List.of("Mann", "man"),
                        "Es ist eine echte Person gemeint: ‚Mann‘ schreibt man groß mit nn!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "den_denn", Kind.CONFUSION_PAIR,
                "den ↔ denn", "Begleiter / Grund",
                "Begleiter → den mit einem n (den Turm). Grund oder Frage → denn mit nn (was denn?)!"
        ), List.of(
                q("den_denn_1", "den_denn", 0, "Siehst du", "großen Turm dort hinten?",
                        List.of("den", "denn"),
                        "Vor einem Namenwort (den Turm) steht ‚den‘ mit nur einem n!"),
                q("den_denn_2", "den_denn", 0, "Ich finde", "Eingang zur Höhle nicht.",
                        List.of("den", "denn"),
                        "Es gehört zu ‚Eingang‘ (den Eingang) — darum ‚den‘ mit einem n!"),
                q("den_denn_3", "den_denn", 0, "Wir pflücken", "reifen Apfel vom Baum.",
                        List.of("den", "denn"),
                        "Es begleitet ‚Apfel‘ — der Begleiter ‚den‘ hat nur ein n!"),
                q("den_denn_4", "den_denn", 1, "Wo bist du", "die ganze Zeit gewesen?",
                        List.of("denn", "den"),
                        "In einer neugierigen Frage steht ‚denn‘ mit doppeltem n!"),
                q("den_denn_5", "den_denn", 1, "Ich nehme Fackeln mit,", "die Höhle ist dunkel.",
                        List.of("denn", "den"),
                        "Hier folgt eine Begründung (wie ‚weil‘) — also ‚denn‘ mit nn!"),
                q("den_denn_6", "den_denn", 1, "Was baust du", "gerade aus dem bunten Glas?",
                        List.of("denn", "den"),
                        "In dieser Frage passt ‚denn‘ mit zwei n — es ist kein Begleiter!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "wen_wenn", Kind.CONFUSION_PAIR,
                "wen ↔ wenn", "Person? / falls",
                "Fragt nach einer Person → wen (ein n: wen siehst du?). Falls/sobald → wenn (nn)!"
        ), List.of(
                q("wen_wenn_1", "wen_wenn", 0, "Weißt du,", "wir heute im Dorf treffen?",
                        List.of("wen", "wenn"),
                        "Es fragt nach einer Person — ‚wen‘ schreibt man mit einem n!"),
                q("wen_wenn_2", "wen_wenn", 0, "Ich frage mich,", "die Biene da besucht.",
                        List.of("wen", "wenn"),
                        "Hier suchst du eine Person oder ein Wesen — darum ‚wen‘ mit einem n!"),
                q("wen_wenn_3", "wen_wenn", 0, "Sag mal,", "hast du in dein Team geholt?",
                        List.of("wen", "wenn"),
                        "Wer wurde geholt? Nach einer Person fragt man mit ‚wen‘ (ein n)!"),
                q("wen_wenn_4", "wen_wenn", 1, "Wir spielen weiter,", "die Sonne aufgeht.",
                        List.of("wenn", "wen"),
                        "Hier passt ‚sobald‘ oder ‚falls‘ — darum ‚wenn‘ mit zwei n!"),
                q("wen_wenn_5", "wen_wenn", 1, "Ruf mich gern,", "du Hilfe beim Dach brauchst.",
                        List.of("wenn", "wen"),
                        "Kannst du ‚falls‘ einsetzen? Dann gehört ‚wenn‘ mit nn hin!"),
                q("wen_wenn_6", "wen_wenn", 1, "Ich freue mich,", "mein Freund online kommt.",
                        List.of("wenn", "wen"),
                        "Es geht um den Zeitpunkt (sobald/falls) — also ‚wenn‘ mit nn!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "im_ihm", Kind.CONFUSION_PAIR,
                "im ↔ ihm", "in dem / Person",
                "Kurz für ‚in dem‘ → im (im Haus). Für eine Person → ihm mit h (ich helfe ihm)!"
        ), List.of(
                q("im_ihm_1", "im_ihm", 0, "Die Schatzkarte liegt", "alten Bücherregal.",
                        List.of("im", "ihm"),
                        "Hier passt ‚in dem Regal‘ — kurz ‚im‘ ohne h!"),
                q("im_ihm_2", "im_ihm", 0, "Wir treffen uns", "großen Garten am Bach.",
                        List.of("im", "ihm"),
                        "‚in dem Garten‘ wird kurz zu ‚im‘ — ganz ohne h!"),
                q("im_ihm_3", "im_ihm", 0, "Es gibt Gold", "tiefen Bergwerk drüben.",
                        List.of("im", "ihm"),
                        "Kannst du ‚in dem‘ sagen? Dann steht ‚im‘ ohne h!"),
                q("im_ihm_4", "im_ihm", 1, "Ich gebe", "einen knackigen Apfel ab.",
                        List.of("ihm", "im"),
                        "Wem gibst du den Apfel? Einer Person — also ‚ihm‘ mit h!"),
                q("im_ihm_5", "im_ihm", 1, "Wir helfen", "gerne beim Brückenbau.",
                        List.of("ihm", "im"),
                        "Es geht um eine Person (ihm helfen) — deshalb ‚ihm‘ mit h!"),
                q("im_ihm_6", "im_ihm", 1, "Der kleine Hund läuft", "fröhlich hinterher.",
                        List.of("ihm", "im"),
                        "Wem läuft der Hund hinterher? ‚ihm‘ steht für eine Person (mit h)!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "in_ihn", Kind.CONFUSION_PAIR,
                "in ↔ ihn", "hinein / Person",
                "Ort oder Richtung → in (in die Höhle). Eine Person → ihn mit h (ich sehe ihn)!"
        ), List.of(
                q("in_ihn_1", "in_ihn", 0, "Wir gehen zusammen", "die helle Höhle.",
                        List.of("in", "ihn"),
                        "Wohin geht ihr? Bei einem Ort steht ‚in‘ ganz ohne h!"),
                q("in_ihn_2", "in_ihn", 0, "Leg die Diamanten", "die sichere Truhe.",
                        List.of("in", "ihn"),
                        "Es zeigt einen Ort (in die Truhe) — darum ‚in‘ ohne h!"),
                q("in_ihn_3", "in_ihn", 0, "Der Fuchs springt", "das hohe Gras hinein.",
                        List.of("in", "ihn"),
                        "Hier geht es um die Richtung — da schreibt man ‚in‘ ohne h!"),
                q("in_ihn_4", "in_ihn", 1, "Hast du", "heute schon im Dorf gesehen?",
                        List.of("ihn", "in"),
                        "Wen hast du gesehen? ‚ihn‘ steht für eine Person — mit h!"),
                q("in_ihn_5", "in_ihn", 1, "Wir laden", "zu unserer kleinen Feier ein.",
                        List.of("ihn", "in"),
                        "Wen ladet ihr ein? Für eine Person steht ‚ihn‘ mit h!"),
                q("in_ihn_6", "in_ihn", 1, "Ich habe", "gerade am Lagerfeuer gehört.",
                        List.of("ihn", "in"),
                        "Es ist jemand Bestimmtes gemeint — darum ‚ihn‘ mit h!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "ist_isst", Kind.CONFUSION_PAIR,
                "ist ↔ isst", "sein / essen",
                "Von ‚sein‘ → ist mit einem s (er ist da). Von ‚essen‘ → isst mit ss (er isst Brot)!"
        ), List.of(
                q("ist_isst_1", "ist_isst", 0, "Unser Baumhaus", "endlich komplett fertig!",
                        List.of("ist", "isst"),
                        "Hier wird nichts gegessen — von ‚sein‘ kommt ‚ist‘ mit einem s!"),
                q("ist_isst_2", "ist_isst", 0, "Die Katze", "sehr neugierig und flink.",
                        List.of("ist", "isst"),
                        "Es geht um ‚sein‘, nicht ums Essen — darum ‚ist‘ mit einem s!"),
                q("ist_isst_3", "ist_isst", 0, "Heute", "das Wetter richtig sonnig.",
                        List.of("ist", "isst"),
                        "Von ‚sein‘ kommt ‚ist‘ — nur ein s!"),
                q("ist_isst_4", "ist_isst", 1, "Mein Freund", "gerade ein Stück Kuchen.",
                        List.of("isst", "ist"),
                        "Hier wird gegessen! Von ‚essen‘ kommt ‚isst‘ mit doppeltem s!"),
                q("ist_isst_5", "ist_isst", 1, "Der Panda", "genüsslich frischen Bambus.",
                        List.of("isst", "ist"),
                        "Der Panda futtert Bambus — wie bei ‚essen‘ hat ‚isst‘ zwei s!"),
                q("ist_isst_6", "ist_isst", 1, "Nach der Mine", "Mia eine warme Suppe.",
                        List.of("isst", "ist"),
                        "Suppe kann man essen — darum ‚isst‘ mit ss!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "das_dass", Kind.CONFUSION_PAIR,
                "das ↔ dass", "dieses / Satzbrücke",
                "Passt ‚dieses‘? → das (das Haus). Satz-Verbinder → dass mit ss (ich hoffe, dass …)!"
        ), List.of(
                q("das_dass_1", "das_dass", 0, "Schau mal,", "Haus hat ein rotes Dach!",
                        List.of("das", "dass"),
                        "Du kannst ‚dieses Haus‘ sagen — darum ‚das‘ mit einem s!"),
                q("das_dass_2", "das_dass", 0, "Das ist", "Schwert aus echtem Diamant.",
                        List.of("das", "dass"),
                        "Hier passt ‚dieses Schwert‘ — also ‚das‘ mit nur einem s!"),
                q("das_dass_3", "das_dass", 0, "Ich mag", "Buch über kleine Bienen.",
                        List.of("das", "dass"),
                        "Du kannst ‚dieses Buch‘ einsetzen — darum ‚das‘ mit einem s!"),
                q("das_dass_4", "das_dass", 1, "Ich glaube,", "dort ein Schatz liegt.",
                        List.of("dass", "das"),
                        "‚dieses‘ passt hier nicht! Die Satzbrücke ‚dass‘ hat zwei s!"),
                q("das_dass_5", "das_dass", 1, "Wie schön,", "du heute mit uns spielst!",
                        List.of("dass", "das"),
                        "Hier kannst du kein ‚dieses‘ einsetzen — also ‚dass‘ mit ss!"),
                q("das_dass_6", "das_dass", 1, "Ich hoffe,", "wir die Höhle bald finden.",
                        List.of("dass", "das"),
                        "Die Probe ‚dieses/welches‘ passt nicht — darum ‚dass‘ mit ss!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "du_verb", Kind.CONFUSION_PAIR,
                "du + -st", "du -st / er -t",
                "Bei ‚du‘ endet das Tunwort auf -st (du baust). Bei ‚er/sie‘ auf -t (er baut)!"
        ), List.of(
                q("du_verb_1", "du_verb", 0, "Du", "eine richtig hohe Burg!",
                        List.of("baust", "baut"),
                        "Bei ‚du‘ gehört ein -st ans Ende: du baust!"),
                q("du_verb_2", "du_verb", 0, "Heute", "du wieder auf dem Server.",
                        List.of("spielst", "spielt"),
                        "Hier steht ‚du‘ im Satz — darum ‚spielst‘ mit -st!"),
                q("du_verb_3", "du_verb", 0, "Du", "ein echt guter Baumeister!",
                        List.of("bist", "ist"),
                        "Zu ‚du‘ gehört immer ‚bist‘ (mit b und -st)!"),
                q("du_verb_4", "du_verb", 0, "Wie viele Fackeln", "du im Inventar?",
                        List.of("hast", "hat"),
                        "Bei ‚du‘ endet das Tunwort auf -st: du hast!"),
                q("du_verb_5", "du_verb", 1, "Mein Bruder", "gerade ein Baumhaus.",
                        List.of("baut", "baust"),
                        "Hier geht es um ‚er‘ (mein Bruder), nicht ‚du‘ — also ‚baut‘!"),
                q("du_verb_6", "du_verb", 1, "Lina", "uns ein leckeres Brot.",
                        List.of("macht", "machst"),
                        "Lina ist ‚sie‘, nicht ‚du‘ — deshalb ‚macht‘ ohne s!"),
                q("du_verb_7", "du_verb", 1, "Tim", "gleich mit dem Boot rüber.",
                        List.of("kommt", "kommst"),
                        "Tim ist ‚er‘, nicht ‚du‘ — da endet es auf -t: kommt!"),
                q("du_verb_8", "du_verb", 1, "Mein Wolf", "einen roten Knochen.",
                        List.of("hat", "hast"),
                        "Es geht um den Wolf (er), nicht ‚du‘ — also ‚hat‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "wir_verb", Kind.CONFUSION_PAIR,
                "wir + -en", "wir -en / er -t",
                "Bei ‚wir‘ endet das Tunwort auf -en (wir bauen). Bei ‚er/sie‘ auf -t (er baut)!"
        ), List.of(
                q("wir_verb_1", "wir_verb", 0, "Wir", "zusammen eine lange Brücke.",
                        List.of("bauen", "baut"),
                        "Bei ‚wir‘ endet das Tunwort auf -en: wir bauen!"),
                q("wir_verb_2", "wir_verb", 0, "Morgen", "wir in den dunklen Wald.",
                        List.of("gehen", "geht"),
                        "Im Satz steht ‚wir‘ — darum ‚gehen‘ mit -en!"),
                q("wir_verb_3", "wir_verb", 0, "Wir", "schon viele Diamanten im Lager.",
                        List.of("haben", "hat"),
                        "Zu ‚wir‘ gehört die Mehrzahl ‚haben‘ mit -en!"),
                q("wir_verb_4", "wir_verb", 0, "Wir", "heute ein starkes Team!",
                        List.of("sind", "ist"),
                        "Bei ‚wir‘ heißt es immer ‚wir sind‘!"),
                q("wir_verb_5", "wir_verb", 1, "Mia", "gerne mit den kleinen Bienen.",
                        List.of("spielt", "spielen"),
                        "Mia ist nur eine Person (sie) — darum ‚spielt‘ mit -t!"),
                q("wir_verb_6", "wir_verb", 1, "Der Eisengolem", "das Dorf gut beschützen.",
                        List.of("kann", "können"),
                        "Es ist nur ein Eisengolem (er) — also ‚kann‘!"),
                q("wir_verb_7", "wir_verb", 1, "Unser Hund", "heute besonders brav.",
                        List.of("ist", "sind"),
                        "Es ist ein einzelner Hund (er) — darum ‚ist‘, nicht ‚sind‘!"),
                q("wir_verb_8", "wir_verb", 1, "Der Biber", "einen Damm aus Ästen.",
                        List.of("baut", "bauen"),
                        "Es ist ein einzelner Biber (er) — deshalb ‚baut‘ mit -t!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "ihr_verb", Kind.CONFUSION_PAIR,
                "ihr + -t", "ihr helft / er hilft",
                "Bei ‚ihr‘ bleibt der Selbstlaut gleich: ihr helft, ihr fahrt. Bei ‚er‘: er hilft!"
        ), List.of(
                q("ihr_verb_1", "ihr_verb", 0, "Wohin", "ihr mit dem Boot?",
                        List.of("fahrt", "fährt"),
                        "Bei ‚ihr‘ bleibt der Selbstlaut gleich: fahren → ihr fahrt!"),
                q("ihr_verb_2", "ihr_verb", 0, "Kommt her und", "mir beim Bauen!",
                        List.of("helft", "hilft"),
                        "Du sprichst ‚ihr‘ an — da bleibt das e: helfen → helft!"),
                q("ihr_verb_3", "ihr_verb", 0, "Warum", "ihr dem Dorfbewohner Smaragde?",
                        List.of("gebt", "gibt"),
                        "Bei ‚ihr‘ bleibt das e aus ‚geben‘: ihr gebt!"),
                q("ihr_verb_4", "ihr_verb", 0, "Hoffentlich", "ihr genug Fackeln mit!",
                        List.of("nehmt", "nimmt"),
                        "Bei ‚ihr‘ bleibt der Selbstlaut von ‚nehmen‘: ihr nehmt!"),
                q("ihr_verb_5", "ihr_verb", 0, "Wann", "ihr den hohen Turm am Horizont?",
                        List.of("seht", "sieht"),
                        "Zu ‚ihr‘ gehört ‚seht‘ — ohne i, wie in ‚sehen‘!"),
                q("ihr_verb_6", "ihr_verb", 0, "Was", "ihr nach dem Abenteuer gern?",
                        List.of("esst", "isst"),
                        "Bei ‚ihr‘ bleibt das e von ‚essen‘: ihr esst!"),
                q("ihr_verb_7", "ihr_verb", 1, "Mein Freund", "mir gerne beim Dach.",
                        List.of("hilft", "helft"),
                        "Es ist nur eine Person (er) — da wechselt es zu ‚hilft‘!"),
                q("ihr_verb_8", "ihr_verb", 1, "Der kleine Fuchs", "die rote Beere mit.",
                        List.of("nimmt", "nehmt"),
                        "Es ist ein einzelner Fuchs (er) — darum ‚nimmt‘!"),
                q("ihr_verb_9", "ihr_verb", 1, "Mia", "die geheime Schatztruhe zuerst.",
                        List.of("sieht", "seht"),
                        "Mia ist ‚sie‘ (eine Person) — hier wechselt es zu ‚sieht‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "als_wie", Kind.CONFUSION_PAIR,
                "als ↔ wie", "größer als / so wie",
                "Gleich → wie (so groß wie du). Anders/ungleich → als (größer als du)!"
        ), List.of(
                q("als_wie_1", "als_wie", 0, "Mein Turm ist höher", "deiner.",
                        List.of("als", "wie"),
                        "Die Türme sind ungleich (höher) — da steht immer ‚als‘!"),
                q("als_wie_2", "als_wie", 0, "Ein Diamantschwert ist stärker", "ein Holzschwert.",
                        List.of("als", "wie"),
                        "Nach ‚stärker‘ (ungleich!) gehört immer ‚als‘!"),
                q("als_wie_3", "als_wie", 0, "Der Gepard rennt schneller", "jedes Pferd.",
                        List.of("als", "wie"),
                        "Ungleich (schneller) braucht immer ‚als‘, nie ‚wie‘!"),
                q("als_wie_4", "als_wie", 1, "Mein Haus ist genauso groß", "deins.",
                        List.of("wie", "als"),
                        "Beide Häuser sind gleich groß — bei ‚genauso‘ steht ‚wie‘!"),
                q("als_wie_5", "als_wie", 1, "Diese Höhle ist so dunkel", "die Nacht.",
                        List.of("wie", "als"),
                        "Bei ‚so … wie‘ ist beides gleich — darum ‚wie‘!"),
                q("als_wie_6", "als_wie", 1, "Mein Wolf ist so mutig", "ein kleiner Löwe.",
                        List.of("wie", "als"),
                        "Hier vergleichst du etwas Gleiches (so mutig) — also ‚wie‘!")
        ));

        // =========================================================================
        // 10 SOUND, FRESCH & CHAT RULES (Kind.SOUND_RULE)
        // =========================================================================

        registerRule(rules, templates, new RuleInfo(
                "ie_i", Kind.SOUND_RULE,
                "ie oder i?", "langes i → ie",
                "Klingt das i richtig lang? Dann schreibst du meist ‚ie‘ (Biene, spielen, tief)!"
        ), List.of(
                q("ie_i_1", "ie_i", 0, "Wir wollen gleich", "auf dem Server.",
                        List.of("spielen", "spilen"),
                        "Hör mal genau hin: spiiielen klingt lang — darum ‚ie‘!"),
                q("ie_i_2", "ie_i", 0, "Eine kleine", "fliegt zur gelben Blume.",
                        List.of("Biene", "Bine"),
                        "Biiiene hat ein langes i — also schreibt man ‚ie‘!"),
                q("ie_i_3", "ie_i", 0, "Die Schafe", "gemütlich auf der Wiese.",
                        List.of("liegen", "ligen"),
                        "In ‚liegen‘ klingt das i lang — darum ‚ie‘!"),
                q("ie_i_4", "ie_i", 0, "Ich schreibe einen", "an meinen Freund.",
                        List.of("Brief", "Brif"),
                        "Briiiief klingt lang — hier steht ‚ie‘!"),
                q("ie_i_5", "ie_i", 0, "Welches", "magst du im Spiel am liebsten?",
                        List.of("Tier", "Tir"),
                        "Tiiiier hat ein langes i — deshalb ‚ie‘!"),
                q("ie_i_6", "ie_i", 0, "Der Schatz liegt", "unten in der Mine.",
                        List.of("tief", "tif"),
                        "Tiiiief klingt richtig lang — also mit ‚ie‘!"),
                q("ie_i_7", "ie_i", 0, "Wir sammeln", "Holz für die große Halle.",
                        List.of("viel", "fil", "vil"),
                        "Bei ‚viel‘ hörst du ein langes i und es beginnt mit v!"),
                q("ie_i_8", "ie_i", 0, "Komm schnell", "her, ich habe Diamanten!",
                        List.of("hier", "hir"),
                        "In ‚hier‘ klingt das i lang — darum schreibt man ‚ie‘!"),
                q("ie_i_9", "ie_i", 0, "Was", "du oben vom Leuchtturm aus?",
                        List.of("siehst", "siest"),
                        "Von ‚sehen‘ kommt ‚siehst‘ — mit langem ‚ie‘ und stummem ‚h‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "aeu_eu", Kind.SOUND_RULE,
                "äu oder eu?", "von au → äu, sonst eu",
                "Ableiten von ‚au‘ → äu (Haus → Häuser). Kein ‚au‘-Wort? → eu (Freund, Feuer)!"
        ), List.of(
                q("aeu_eu_1", "aeu_eu", 0, "Im Dorf stehen viele", "mit rotem Dach.",
                        List.of("Häuser", "Heuser"),
                        "Ein Haus, viele Häuser — aus ‚au‘ wird immer ‚äu‘!"),
                q("aeu_eu_2", "aeu_eu", 0, "Hinter dem Fluss wachsen", "in den Himmel.",
                        List.of("Bäume", "Beume"),
                        "Ein Baum, viele Bäume — von ‚au‘ kommt ‚äu‘!"),
                q("aeu_eu_3", "aeu_eu", 0, "Die frechen", "suchen unseren Schatz.",
                        List.of("Räuber", "Reuber"),
                        "Räuber kommt von ‚rauben‘ (au) — darum ‚äu‘!"),
                q("aeu_eu_4", "aeu_eu", 0, "Nachts habe ich tolle", "von Abenteuern.",
                        List.of("Träume", "Treume"),
                        "Ein Traum, viele Träume — aus ‚au‘ wird ‚äu‘!"),
                q("aeu_eu_5", "aeu_eu", 1, "Mein bester", "hilft mir beim Bauen.",
                        List.of("Freund", "Fräund"),
                        "Es gibt kein Wort mit ‚au‘ dazu — also ‚Freund‘ mit ‚eu‘!"),
                q("aeu_eu_6", "aeu_eu", 1, "Am Abend wärmt uns das", "vor dem Zelt.",
                        List.of("Feuer", "Fäuer"),
                        "Zu ‚Feuer‘ passt kein ‚au‘-Wort — deshalb ‚eu‘!"),
                q("aeu_eu_7", "aeu_eu", 1, "Eine kleine", "sitzt hoch in der Eiche.",
                        List.of("Eule", "Äule"),
                        "Für ‚Eule‘ gibt es kein ‚au‘-Wort — also schreibt man ‚eu‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "ck_tz", Kind.SOUND_RULE,
                "ck / tz", "kurzer Laut → ck/tz",
                "Nach kurzem Selbstlaut steht ‚ck‘ oder ‚tz‘ (Zucker, Schatz) — nie nach l, n, r!"
        ), List.of(
                q("ck_tz_1", "ck_tz", 0, "Für den Kuchen brauchen wir", "und Milch.",
                        List.of("Zucker", "Zuker", "Zukker"),
                        "Das u in ‚Zucker‘ klingt kurz — danach kommt ‚ck‘!"),
                q("ck_tz_2", "ck_tz", 0, "Stell noch eine", "in die dunkle Ecke!",
                        List.of("Fackel", "Fakel", "Fakkel"),
                        "Nach dem kurzen a in ‚Fackel‘ steht immer ‚ck‘!"),
                q("ck_tz_3", "ck_tz", 0, "Wir bauen eine", "über den breiten Fluss.",
                        List.of("Brücke", "Brüke", "Brükke"),
                        "Nach dem kurzen ü in ‚Brücke‘ schreibt man ‚ck‘!"),
                q("ck_tz_4", "ck_tz", 1, "Die Katzen", "gern auf meiner Kiste.",
                        List.of("sitzen", "sizen"),
                        "In ‚sitzen‘ ist das i kurz — darum kommt ‚tz‘!"),
                q("ck_tz_5", "ck_tz", 1, "Unter dem Sand liegt ein", "aus Gold!",
                        List.of("Schatz", "Schaz"),
                        "Das a in ‚Schatz‘ klingt kurz — danach steht ‚tz‘!"),
                q("ck_tz_6", "ck_tz", 1, "Im Gewitter", "die Wolken richtig hell.",
                        List.of("blitzen", "blizen"),
                        "Das i in ‚blitzen‘ ist ganz kurz — darum ‚tz‘!"),
                q("ck_tz_7", "ck_tz", 2, "Ich schaue nur", "in die Schatztruhe.",
                        List.of("kurz", "kurtz"),
                        "Merkregel: Nach l, n, r steht nie ‚tz‘ — darum ‚kurz‘ nur mit ‚z‘!"),
                q("ck_tz_8", "ck_tz", 1, "Kommst du", "mit zum neuen Dorf?",
                        List.of("jetzt", "jetz"),
                        "In ‚jetzt‘ stecken zwei t: ein ‚tz‘ und noch ein ‚t‘ am Ende!"),
                q("ck_tz_9", "ck_tz", 0, "Wo wollen wir die Kiste", "vor den Räubern?",
                        List.of("verstecken", "versteken", "verstekken"),
                        "Nach dem kurzen e in ‚verstecken‘ steht immer ‚ck‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "dehnung_h", Kind.SOUND_RULE,
                "Stummes h", "Stummes h vor l/m/n/r",
                "Vor l, m, n, r macht ein stummes ‚h‘ den Selbstlaut lang (Höhle, fahren, Uhr)!"
        ), List.of(
                q("dehnung_h_1", "dehnung_h", 0, "Mit der Lore", "wir schnell zur Basis.",
                        List.of("fahren", "faren"),
                        "Das a in ‚fahren‘ klingt lang — vor dem r steckt ein stummes h!"),
                q("dehnung_h_2", "dehnung_h", 0, "In der tiefen", "glitzern blaue Kristalle.",
                        List.of("Höhle", "Höle"),
                        "In ‚Höhle‘ macht das stumme h vor dem l das ö lang!"),
                q("dehnung_h_3", "dehnung_h", 0, "Bei Nacht lauert", "hinter den Bäumen.",
                        List.of("Gefahr", "Gefar"),
                        "In ‚Gefahr‘ steht vor dem r ein stummes h!"),
                q("dehnung_h_4", "dehnung_h", 0, "Neben dem Tisch steht ein", "aus Eiche.",
                        List.of("Stuhl", "Stul"),
                        "In ‚Stuhl‘ klingt das u lang — vor dem l steht ein h!"),
                q("dehnung_h_5", "dehnung_h", 0, "Meine goldene", "zeigt mir die Tageszeit.",
                        List.of("Uhr", "Ur"),
                        "Das u in ‚Uhr‘ ist lang — darum steht vor dem r ein h!"),
                q("dehnung_h_6", "dehnung_h", 0, "Für das Pferd", "wir drei Smaragde.",
                        List.of("zahlen", "zalen"),
                        "‚zahlen‘ hat ein langes a und ein stummes h vor dem l!"),
                q("dehnung_h_7", "dehnung_h", 0, "Morgen finden wir", "noch mehr Gold.",
                        List.of("wahrscheinlich", "warscheinlich"),
                        "In ‚wahrscheinlich‘ steckt ‚wahr‘ mit stummem ‚h‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "auslaut_bdg", Kind.SOUND_RULE,
                "b/p, d/t, g/k am Ende", "Verlängern hilft!",
                "Verlängern hilft: Hund → Hunde, Berg → Berge, Dieb → Diebe — dann hörst du es!"
        ), List.of(
                q("auslaut_bdg_1", "auslaut_bdg", 0, "Mein treuer", "bewacht unser Lagerfeuer.",
                        List.of("Hund", "Hunt"),
                        "Verlängere das Wort: viele Hun-de — du hörst das d!"),
                q("auslaut_bdg_2", "auslaut_bdg", 0, "Im grünen", "sammeln wir heute Pilze.",
                        List.of("Wald", "Walt"),
                        "Mach es länger: viele Wäl-der — darum ‚Wald‘ mit d!"),
                q("auslaut_bdg_3", "auslaut_bdg", 1, "Auf dem hohen", "steht unsere Schneeburg.",
                        List.of("Berg", "Berk"),
                        "Verlängere es: viele Ber-ge — da hörst du das g!"),
                q("auslaut_bdg_4", "auslaut_bdg", 1, "Unsere", "hat vier große Türme.",
                        List.of("Burg", "Burk"),
                        "Mach es länger: zwei Bur-gen — darum ‚Burg‘ mit g!"),
                q("auslaut_bdg_5", "auslaut_bdg", 2, "Der listige", "hat unsere Karotten stibitzt!",
                        List.of("Dieb", "Diep"),
                        "Mach das Wort länger: zwei Die-be — also ‚Dieb‘ mit b!"),
                q("auslaut_bdg_6", "auslaut_bdg", 2, "Im bunten", "liegen Äpfel und Beeren.",
                        List.of("Korb", "Korp"),
                        "Verlängere es: viele Kör-be — du hörst klar das b!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "v_f", Kind.SOUND_RULE,
                "v oder f?", "ver-/vor- & Merkwörter",
                "Mit ‚ver-‘ und Merkwörter → v (Vogel, vergessen). Sonst meist → f (Fuchs, fertig)!"
        ), List.of(
                q("v_f_1", "v_f", 0, "Ein bunter", "singt auf dem Eichenast.",
                        List.of("Vogel", "Fogel"),
                        "‚Vogel‘ ist ein Merkwort — es beginnt mit v!"),
                q("v_f_2", "v_f", 0, "Mein", "baut mit mir eine Achterbahn.",
                        List.of("Vater", "Fater"),
                        "‚Vater‘ gehört zu den v-Merkwörtern!"),
                q("v_f_3", "v_f", 0, "Hoffentlich", "wir die Karte nicht!",
                        List.of("vergessen", "fergessen"),
                        "Die Vorsilbe ‚ver-‘ schreibt man immer mit v!"),
                q("v_f_4", "v_f", 0, "Wir", "den Diamanten unter dem Teppich.",
                        List.of("verstecken", "ferstecken"),
                        "Bei ‚ver-‘ steht am Anfang immer ein v: verstecken!"),
                q("v_f_5", "v_f", 1, "Im klaren Fluss schwimmt ein", "vorbei.",
                        List.of("Fisch", "Visch"),
                        "‚Fisch‘ ist kein v-Merkwort — man schreibt es mit f!"),
                q("v_f_6", "v_f", 1, "Der schlaue", "schläft unter der Tanne.",
                        List.of("Fuchs", "Vuchs"),
                        "‚Fuchs‘ beginnt ganz normal mit f!"),
                q("v_f_7", "v_f", 1, "Durch das", "sehen wir die hellen Sterne.",
                        List.of("Fenster", "Venster"),
                        "‚Fenster‘ ist kein v-Merkwort — es beginnt mit f!"),
                q("v_f_8", "v_f", 1, "Unser großes Baumhaus ist", "zum Einziehen!",
                        List.of("fertig", "vertig"),
                        "Aufgepasst: ‚fertig‘ gehört nicht zu ‚ver-‘ — es beginnt mit ‚f‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                RULE_SS_SZ, Kind.SOUND_RULE,
                "ß oder ss?", "lang → ß, kurz → ss",
                "Langer Laut oder ‚ei‘ → ß (groß, weiß). Kurzer Selbstlaut → ss (Wasser, Fluss)!"
        ), List.of(
                q("ss_sz_1", RULE_SS_SZ, 0, "Unser neues Baumhaus ist", "und gemütlich.",
                        List.of("groß", "gross"),
                        "Das o in ‚groß‘ klingt lang — darum steht ‚ß‘!"),
                q("ss_sz_2", RULE_SS_SZ, 0, "Durch das Dorf führt eine", "aus Stein.",
                        List.of("Straße", "Strasse"),
                        "In ‚Straße‘ ist das a lang — deshalb ‚ß‘!"),
                q("ss_sz_3", RULE_SS_SZ, 0, "Die Wolle von dem Schaf ist", "wie Schnee.",
                        List.of("weiß", "weiss", "weis"),
                        "Nach dem Doppellaut ‚ei‘ schreibt man immer ‚ß‘: weiß!"),
                q("ss_sz_4", RULE_SS_SZ, 0, "Die Lava in der Tiefe ist", "und leuchtet.",
                        List.of("heiß", "heiss"),
                        "Nach ‚ei‘ steht immer ein ‚ß‘ — darum ‚heiß‘!"),
                q("ss_sz_5", RULE_SS_SZ, 1, "Aus dem Eimer fließt klares", "den Berg hinab.",
                        List.of("Wasser", "Waßer"),
                        "Das a in ‚Wasser‘ klingt kurz — darum zwei s (ss)!"),
                q("ss_sz_6", RULE_SS_SZ, 1, "Auf dem Hügel steht ein", "mit Zugbrücke.",
                        List.of("Schloss", "Schloß"),
                        "In ‚Schloss‘ ist das o ganz kurz — also ‚ss‘!"),
                q("ss_sz_7", RULE_SS_SZ, 1, "Über den", "baut Mia eine Holzbrücke.",
                        List.of("Fluss", "Fluß"),
                        "Das u in ‚Fluss‘ klingt kurz — darum schreibt man ‚ss‘!"),
                q("ss_sz_8", RULE_SS_SZ, 0, "Ich", "schon den geheimen Weg zur Burg!",
                        List.of("weiß", "weis", "weiss"),
                        "Nach dem Doppellaut ‚ei‘ steht ‚ß‘ — darum ‚ich weiß‘!"),
                q("ss_sz_9", RULE_SS_SZ, 0, "Das gemeinsame Bauen macht", "für alle!",
                        List.of("Spaß", "Spass", "Spas"),
                        "Das a in ‚Spaß‘ klingt lang — darum schreibt man ‚ß‘!"),
                q("ss_sz_10", RULE_SS_SZ, 0, "Wie", "dein kleiner Wolf im Spiel?",
                        List.of("heißt", "heist", "heisst"),
                        "Nach ‚ei‘ steht immer ‚ß‘ — deshalb ‚heißt‘!"),
                q("ss_sz_11", RULE_SS_SZ, 0, "Das kleine Kätzchen ist", "und ganz flauschig.",
                        List.of("süß", "süss", "süs"),
                        "Das ü in ‚süß‘ klingt lang — darum schreibt man ‚ß‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "merkwoerter", Kind.SOUND_RULE,
                "Merkwörter", "Stolperwörter merken",
                "Merk dir diese Stolperwörter gut: bisschen, vielleicht, plötzlich, nämlich, Reparatur!"
        ), List.of(
                q("merkwoerter_1", "merkwoerter", 0, "Ich brauche noch ein", "Holz für die Tür.",
                        List.of("bisschen", "bischen"),
                        "‚bisschen‘ schreibt man immer mit doppeltem s (ss)!"),
                q("merkwoerter_2", "merkwoerter", 0, "Wir finden", "gleich eine Schatzkarte!",
                        List.of("vielleicht", "vileicht", "fieleicht"),
                        "‚vielleicht‘ steckt aus ‚viel‘ + ‚leicht‘ zusammen (v + ie + ll)!"),
                q("merkwoerter_3", "merkwoerter", 0, "Hinter dem Baum sprang", "ein Fuchs hervor.",
                        List.of("plötzlich", "plözlich"),
                        "Das ö in ‚plötzlich‘ ist kurz — danach steht ‚tz‘!"),
                q("merkwoerter_4", "merkwoerter", 0, "Ich nehme Fackeln mit, es wird", "bald dunkel.",
                        List.of("nämlich", "nehmlich"),
                        "‚nämlich‘ kommt von ‚Name‘ — darum mit ä und ohne h vor dem l!"),
                q("merkwoerter_5", "merkwoerter", 0, "Das war", "nicht schwer zu bauen!",
                        List.of("überhaupt", "überhaubt"),
                        "In ‚überhaupt‘ steckt ‚Haupt‘ mit p am Ende!"),
                q("merkwoerter_6", "merkwoerter", 0, "Wir wollten", "nur kurz Eisen holen.",
                        List.of("eigentlich", "eigendlich"),
                        "In ‚eigentlich‘ steht ein t vor dem l — nicht d!"),
                q("merkwoerter_7", "merkwoerter", 0, "Für die Spitzhacke ist", "die beste Verzauberung!",
                        List.of("Reparatur", "Reperatur"),
                        "Achtung Zauber-Falle: ‚Reparatur‘ schreibt man mit ‚a‘ in der Mitte!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "doppelkonsonant", Kind.SOUND_RULE,
                "Doppelte Mitlaute", "kurz → nn/ll/mm",
                "Nach kurzem Selbstlaut wird der Mitlaut oft doppelt: dann, komm, passt, willkommen!"
        ), List.of(
                q("doppelkonsonant_1", "doppelkonsonant", 0, "Erst essen wir Brot,", "gehen wir in die Mine.",
                        List.of("dann", "dan"),
                        "Das a in ‚dann‘ klingt kurz — darum zwei n (nn)!"),
                q("doppelkonsonant_2", "doppelkonsonant", 0, "Du", "gern mit uns am Turm bauen!",
                        List.of("kannst", "kanst"),
                        "‚kannst‘ kommt von ‚können‘ mit kurzem a — also zwei n!"),
                q("doppelkonsonant_3", "doppelkonsonant", 0, "Bitte", "schnell her, hier ist ein Schatz!",
                        List.of("komm", "kom"),
                        "Das o in ‚komm‘ klingt kurz — darum ‚mm‘ wie in ‚kommen‘!"),
                q("doppelkonsonant_4", "doppelkonsonant", 0, "Du", "die Fackeln nicht vergessen!",
                        List.of("musst", "must"),
                        "Das u in ‚musst‘ ist kurz — darum ‚ss‘ wie bei ‚müssen‘!"),
                q("doppelkonsonant_5", "doppelkonsonant", 0, "Herzlich", "auf unserer kleinen Insel!",
                        List.of("willkommen", "wilkommen"),
                        "In ‚willkommen‘ stecken ‚will‘ (ll) und ‚kommen‘ (mm)!"),
                q("doppelkonsonant_6", "doppelkonsonant", 0, "Der neue Helm", "perfekt zu deinem Schild.",
                        List.of("passt", "past"),
                        "Das a in ‚passt‘ klingt kurz — darum ‚ss‘ wie in ‚passen‘!"),
                q("doppelkonsonant_7", "doppelkonsonant", 0, "Eine Brücke über die Lava macht", "für alle.",
                        List.of("Sinn", "Sin"),
                        "Das i in ‚Sinn‘ ist kurz — deshalb schreibt man ‚nn‘!"),
                q("doppelkonsonant_8", "doppelkonsonant", 1, "Meine neue", "aus Eisen glänzt richtig schön.",
                        List.of("Rüstung", "Rüsstung"),
                        "Achtung Falle: In ‚Rüstung‘ steht vor dem ‚t‘ nur ein ‚s‘!")
        ));

        registerRule(rules, templates, new RuleInfo(
                "getrennt_zusammen", Kind.SOUND_RULE,
                "Getrennt schreiben", "gar nicht · immer noch",
                "Diese Wörter bleiben immer getrennt: gar nicht, immer noch, aus Versehen, wie viel!"
        ), List.of(
                q("getrennt_zusammen_1", "getrennt_zusammen", 0, "Die kleine Spinne ist", "so gruselig.",
                        List.of("gar nicht", "garnicht"),
                        "Merksatz: ‚gar nicht‘ wird gar nicht zusammengeschrieben!"),
                q("getrennt_zusammen_2", "getrennt_zusammen", 0, "Es regnet", "über unserem Baumhaus.",
                        List.of("immer noch", "immernoch"),
                        "‚immer noch‘ sind zwei Wörter — sie bleiben getrennt!"),
                q("getrennt_zusammen_3", "getrennt_zusammen", 0, "Weißt du,", "Eisen wir im Lager haben?",
                        List.of("wie viel", "wieviel"),
                        "‚wie viel‘ schreibt man heute als zwei Wörter getrennt!"),
                q("getrennt_zusammen_4", "getrennt_zusammen", 0, "Ich habe den Block", "abgebaut, tut mir leid!",
                        List.of("aus Versehen", "ausversehen"),
                        "‚aus Versehen‘ bleibt getrennt und ‚Versehen‘ groß!"),
                q("getrennt_zusammen_5", "getrennt_zusammen", 0, "Gleich ist unsere Runde", "und wir feiern!",
                        List.of("zu Ende", "zuende"),
                        "‚zu Ende‘ schreibt man getrennt und ‚Ende‘ groß!"),
                q("getrennt_zusammen_6", "getrennt_zusammen", 0, "Ich mag Tiere,", "kleine Bienen und Füchse.",
                        List.of("vor allem", "vorallem"),
                        "‚vor allem‘ sind zwei Wörter und bleiben getrennt!"),
                q("getrennt_zusammen_7", "getrennt_zusammen", 0, "Morgen spielen wir", "zusammen weiter!",
                        List.of("auf jeden Fall", "aufjedenfall"),
                        "‚auf jeden Fall‘ besteht aus drei einzelnen Wörtern!")
        ));

        RULES = Collections.unmodifiableMap(rules);
        TEMPLATES_BY_RULE = Collections.unmodifiableMap(templates);
    }

    private ClozeTrainer() {}

    private static void registerRule(
            Map<String, RuleInfo> rules,
            Map<String, List<QuestionTemplate>> templates,
            RuleInfo info,
            List<QuestionTemplate> list
    ) {
        rules.put(info.id(), info);
        templates.put(info.id(), List.copyOf(list));
    }

    private static QuestionTemplate q(
            String id,
            String ruleId,
            int side,
            String before,
            String after,
            List<String> options,
            String wrongHint
    ) {
        return new QuestionTemplate(id, ruleId, side, before, after, List.copyOf(options), wrongHint);
    }

    /**
     * Returns all available rules in display order.
     * In Swiss-German mode ({@code swissGerman == true}), {@code ss_sz} is excluded
     * and any {@code ß} in rule text is converted to {@code ss}.
     */
    public static List<RuleInfo> getAllRules(boolean swissGerman) {
        List<RuleInfo> result = new ArrayList<>(RULES.size());
        for (RuleInfo info : RULES.values()) {
            if (swissGerman && RULE_SS_SZ.equals(info.id())) {
                continue;
            }
            result.add(adaptRuleInfo(info, swissGerman));
        }
        return List.copyOf(result);
    }

    /**
     * Looks up a rule by its ID.
     */
    public static Optional<RuleInfo> findRule(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = ruleId.trim();
        RuleInfo direct = RULES.get(trimmed);
        if (direct != null) {
            return Optional.of(direct);
        }
        return Optional.ofNullable(RULES.get(trimmed.toLowerCase(Locale.ROOT)));
    }

    /**
     * Returns all canonical questions for a given rule (without option shuffling),
     * adapted for Swiss-German mode if requested.
     */
    public static List<ClozeQuestion> getQuestionsForRule(String ruleId, boolean swissGerman) {
        if (ruleId == null || ruleId.isBlank()) {
            return List.of();
        }
        String key = resolveRuleKey(ruleId, swissGerman);
        if (key == null) {
            return List.of();
        }
        RuleInfo rule = adaptRuleInfo(RULES.get(key), swissGerman);
        List<QuestionTemplate> list = TEMPLATES_BY_RULE.get(key);
        List<ClozeQuestion> result = new ArrayList<>(list.size());
        for (QuestionTemplate tpl : list) {
            result.add(materialize(tpl, rule, swissGerman, null));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the total number of sentences available across all active rules.
     */
    public static int getTotalQuestionCount(boolean swissGerman) {
        int total = 0;
        for (Map.Entry<String, List<QuestionTemplate>> entry : TEMPLATES_BY_RULE.entrySet()) {
            if (swissGerman && RULE_SS_SZ.equals(entry.getKey())) {
                continue;
            }
            total += entry.getValue().size();
        }
        return total;
    }

    /**
     * Builds an adaptive, varied training round (e.g. {@code count = 5}).
     *
     * <ul>
     *   <li>Prioritizes rules from {@code priorityRuleIds} (e.g. recent chat confusion-pair tips),
     *       picking contrasting sides when a rule appears twice, while capping per-rule count at
     *       max 2 in a standard 5-question round for variety.</li>
     *   <li>Applies a soft bonus to {@link Kind#SOUND_RULE} rules whose spelling patterns appear
     *       in {@code recentMistakeWords} ({@code ie}, {@code äu/eu}, {@code ck/tz}, {@code ß/ss},
     *       {@code v/f}, silent {@code h}, final {@code b/d/g}).</li>
     *   <li>Randomizes option order per question with an accurately adjusted {@code correctIndex}.</li>
     *   <li>In {@code swissGerman} mode, omits {@code ss_sz} and replaces all {@code ß} with {@code ss}.</li>
     * </ul>
     */
    public static List<ClozeQuestion> buildRound(
            int count,
            Set<String> priorityRuleIds,
            Set<String> recentMistakeWords,
            boolean swissGerman,
            Random rng
    ) {
        if (count <= 0) {
            return List.of();
        }
        Random random = rng != null ? rng : new Random();

        List<String> activeRuleIds = new ArrayList<>();
        for (String id : RULES.keySet()) {
            if (swissGerman && RULE_SS_SZ.equals(id)) {
                continue;
            }
            activeRuleIds.add(id);
        }
        if (activeRuleIds.isEmpty()) {
            return List.of();
        }

        List<String> priorityRules = new ArrayList<>();
        if (priorityRuleIds != null) {
            Set<String> seen = new LinkedHashSet<>();
            for (String rawId : priorityRuleIds) {
                String resolved = resolveRuleKey(rawId, swissGerman);
                if (resolved != null && seen.add(resolved)) {
                    priorityRules.add(resolved);
                }
            }
        }
        Collections.shuffle(priorityRules, random);

        Map<String, Integer> soundBonus = inferSoundRuleWeights(recentMistakeWords, swissGerman);

        // Max 2 questions from the same rule in a standard 5-question round (scales up only if count > 2 * rules)
        int maxPerRule = Math.max(2, (int) Math.ceil((double) count / activeRuleIds.size()));

        List<QuestionTemplate> chosen = new ArrayList<>(count);
        Set<String> usedQuestionIds = new LinkedHashSet<>();
        Map<String, Integer> perRuleCount = new LinkedHashMap<>();
        Map<String, Set<Integer>> usedSidesByRule = new LinkedHashMap<>();

        // Pass 1: One question per priority rule (ensures every active priority rule appears)
        for (String ruleId : priorityRules) {
            if (chosen.size() >= count) {
                break;
            }
            pickFromRule(ruleId, random, usedQuestionIds, usedSidesByRule, perRuleCount, chosen);
        }

        // Pass 2: Soft bonus for sound rules inferred from recentMistakeWords (reserve room so mistakes matter)
        if (chosen.size() < count && !soundBonus.isEmpty()) {
            int maxBonusSlots = priorityRules.isEmpty()
                    ? Math.min(Math.max(2, count / 2), count - chosen.size())
                    : Math.min(Math.max(1, count / 3), count - chosen.size());
            List<String> bonusPool = new ArrayList<>(soundBonus.keySet());
            int addedBonus = 0;
            while (addedBonus < maxBonusSlots && chosen.size() < count && !bonusPool.isEmpty()) {
                String pickedRule = weightedPickRule(bonusPool, soundBonus, random);
                bonusPool.remove(pickedRule);
                if (perRuleCount.getOrDefault(pickedRule, 0) < maxPerRule) {
                    if (pickFromRule(pickedRule, random, usedQuestionIds, usedSidesByRule, perRuleCount, chosen)) {
                        addedBonus++;
                    }
                }
            }
        }

        // Pass 3: Second contrasting question for priority rules (up to maxPerRule = 2),
        // leaving at least 1 slot for general variety when count >= 3 and only 1 priority rule was given.
        if (chosen.size() < count && !priorityRules.isEmpty()) {
            int reserveForVariety = (priorityRules.size() == 1 && count >= 3) ? 1 : 0;
            for (String ruleId : priorityRules) {
                if (chosen.size() >= count - reserveForVariety) {
                    break;
                }
                if (perRuleCount.getOrDefault(ruleId, 0) < maxPerRule) {
                    pickFromRule(ruleId, random, usedQuestionIds, usedSidesByRule, perRuleCount, chosen);
                }
            }
        }

        // Pass 4: Fill remaining slots with fresh, unused rules first (softly weighting soundBonus)
        List<String> unusedRules = new ArrayList<>();
        for (String ruleId : activeRuleIds) {
            if (perRuleCount.getOrDefault(ruleId, 0) == 0) {
                unusedRules.add(ruleId);
            }
        }
        while (chosen.size() < count && !unusedRules.isEmpty()) {
            String ruleId = weightedPickRuleWithBase(unusedRules, soundBonus, random);
            unusedRules.remove(ruleId);
            pickFromRule(ruleId, random, usedQuestionIds, usedSidesByRule, perRuleCount, chosen);
        }

        // Pass 5: If count exceeds the number of distinct rules, fill up to maxPerRule, then any remaining questions
        while (chosen.size() < count) {
            List<String> eligible = new ArrayList<>();
            for (String ruleId : activeRuleIds) {
                if (perRuleCount.getOrDefault(ruleId, 0) < maxPerRule
                        && hasUnusedTemplate(ruleId, usedQuestionIds)) {
                    eligible.add(ruleId);
                }
            }
            if (eligible.isEmpty()) {
                for (String ruleId : activeRuleIds) {
                    if (hasUnusedTemplate(ruleId, usedQuestionIds)) {
                        eligible.add(ruleId);
                    }
                }
            }
            if (eligible.isEmpty()) {
                break; // Exhausted entire question bank
            }
            String ruleId = weightedPickRuleWithBase(eligible, soundBonus, random);
            pickFromRule(ruleId, random, usedQuestionIds, usedSidesByRule, perRuleCount, chosen);
        }

        // Shuffle round order and gently avoid back-to-back questions from the same rule when possible
        Collections.shuffle(chosen, random);
        spreadAdjacentSameRule(chosen);

        List<ClozeQuestion> result = new ArrayList<>(chosen.size());
        for (QuestionTemplate tpl : chosen) {
            RuleInfo rule = adaptRuleInfo(RULES.get(tpl.ruleId()), swissGerman);
            result.add(materialize(tpl, rule, swissGerman, random));
        }
        return List.copyOf(result);
    }

    /**
     * Builds a focused practice session for a single rule (e.g. {@code count = 4}).
     * For rules with multiple contrasting sides (all confusion pairs and multi-side sound rules),
     * balances the selected sentences evenly across sides (e.g. 2 from side 0 and 2 from side 1
     * when {@code count == 4} and both sides have at least 2 sentences), shuffles the resulting
     * order, and never includes duplicates.
     */
    public static List<ClozeQuestion> buildRulePractice(
            String ruleId,
            int count,
            boolean swissGerman,
            Random rng
    ) {
        if (count <= 0 || ruleId == null || ruleId.isBlank()) {
            return List.of();
        }
        String key = resolveRuleKey(ruleId, swissGerman);
        if (key == null) {
            return List.of();
        }
        Random random = rng != null ? rng : new Random();
        List<QuestionTemplate> all = TEMPLATES_BY_RULE.get(key);
        if (all == null || all.isEmpty()) {
            return List.of();
        }

        // Group templates by side so multi-side rules always cover contrasting sides evenly
        Map<Integer, List<QuestionTemplate>> bySide = new LinkedHashMap<>();
        for (QuestionTemplate tpl : all) {
            bySide.computeIfAbsent(tpl.side(), k -> new ArrayList<>()).add(tpl);
        }
        List<List<QuestionTemplate>> buckets = new ArrayList<>(bySide.values());
        for (List<QuestionTemplate> bucket : buckets) {
            Collections.shuffle(bucket, random);
        }
        Collections.shuffle(buckets, random);

        List<QuestionTemplate> selected = new ArrayList<>(Math.min(count, all.size()));
        int roundIndex = 0;
        while (selected.size() < count) {
            boolean progressed = false;
            for (List<QuestionTemplate> bucket : buckets) {
                if (selected.size() >= count) {
                    break;
                }
                if (roundIndex < bucket.size()) {
                    selected.add(bucket.get(roundIndex));
                    progressed = true;
                }
            }
            if (!progressed) {
                break;
            }
            roundIndex++;
        }

        // Shuffle selected sentences so sides do not appear in a predictable alternating pattern
        Collections.shuffle(selected, random);

        RuleInfo rule = adaptRuleInfo(RULES.get(key), swissGerman);
        List<ClozeQuestion> result = new ArrayList<>(selected.size());
        for (QuestionTemplate tpl : selected) {
            result.add(materialize(tpl, rule, swissGerman, random));
        }
        return List.copyOf(result);
    }

    // =========================================================================
    // Internal helpers
    // =========================================================================

    private static String resolveRuleKey(String rawId, boolean swissGerman) {
        if (rawId == null || rawId.isBlank()) {
            return null;
        }
        String trimmed = rawId.trim();
        String key = RULES.containsKey(trimmed) ? trimmed : trimmed.toLowerCase(Locale.ROOT);
        if (!RULES.containsKey(key)) {
            return null;
        }
        if (swissGerman && RULE_SS_SZ.equals(key)) {
            return null;
        }
        return key;
    }

    private static Map<String, Integer> inferSoundRuleWeights(Set<String> recentMistakeWords, boolean swissGerman) {
        if (recentMistakeWords == null || recentMistakeWords.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> weights = new LinkedHashMap<>();
        for (String raw : recentMistakeWords) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String word = raw.trim().toLowerCase(Locale.GERMAN);
            if (word.length() < 2) {
                continue;
            }
            if (word.contains("ie")) {
                weights.merge("ie_i", 2, Integer::sum);
            }
            if (word.contains("äu")) {
                weights.merge("aeu_eu", 3, Integer::sum);
            } else if (word.contains("eu")) {
                weights.merge("aeu_eu", 2, Integer::sum);
            }
            if (word.contains("ck") || word.contains("tz")) {
                weights.merge("ck_tz", 2, Integer::sum);
            }
            if (!swissGerman && (word.contains("ß") || word.contains("ss"))) {
                weights.merge(RULE_SS_SZ, word.contains("ß") ? 3 : 2, Integer::sum);
            }
            if (word.startsWith("v") || word.startsWith("ver") || word.startsWith("vor")) {
                weights.merge("v_f", 2, Integer::sum);
            }
            if (DEHNUNG_H_PATTERN.matcher(word).find()) {
                weights.merge("dehnung_h", 1, Integer::sum);
            }
            if (AUSLAUT_BDG_PATTERN.matcher(word).matches()) {
                weights.merge("auslaut_bdg", 1, Integer::sum);
            }
            if (MERKWOERTER_HINTS.contains(word)) {
                weights.merge("merkwoerter", 3, Integer::sum);
            }
            if (DOPPELKONSONANT_HINTS.contains(word) || DOPPELKONSONANT_PATTERN.matcher(word).find()) {
                weights.merge("doppelkonsonant", DOPPELKONSONANT_HINTS.contains(word) ? 3 : 1, Integer::sum);
            }
            if (GETRENNT_HINTS.contains(word)) {
                weights.merge("getrennt_zusammen", 3, Integer::sum);
            }
        }
        return weights;
    }

    private static boolean pickFromRule(
            String ruleId,
            Random random,
            Set<String> usedQuestionIds,
            Map<String, Set<Integer>> usedSidesByRule,
            Map<String, Integer> perRuleCount,
            List<QuestionTemplate> out
    ) {
        List<QuestionTemplate> pool = TEMPLATES_BY_RULE.get(ruleId);
        if (pool == null || pool.isEmpty()) {
            return false;
        }
        Set<Integer> usedSides = usedSidesByRule.computeIfAbsent(ruleId, k -> new LinkedHashSet<>());
        List<QuestionTemplate> freshSideCandidates = new ArrayList<>();
        List<QuestionTemplate> anyUnusedCandidates = new ArrayList<>();
        for (QuestionTemplate tpl : pool) {
            if (usedQuestionIds.contains(tpl.id())) {
                continue;
            }
            anyUnusedCandidates.add(tpl);
            if (!usedSides.contains(tpl.side())) {
                freshSideCandidates.add(tpl);
            }
        }
        List<QuestionTemplate> candidates = !freshSideCandidates.isEmpty()
                ? freshSideCandidates
                : anyUnusedCandidates;
        if (candidates.isEmpty()) {
            return false;
        }
        QuestionTemplate picked = candidates.get(random.nextInt(candidates.size()));
        usedQuestionIds.add(picked.id());
        usedSides.add(picked.side());
        perRuleCount.merge(ruleId, 1, Integer::sum);
        out.add(picked);
        return true;
    }

    private static boolean hasUnusedTemplate(String ruleId, Set<String> usedQuestionIds) {
        List<QuestionTemplate> pool = TEMPLATES_BY_RULE.get(ruleId);
        if (pool == null) {
            return false;
        }
        for (QuestionTemplate tpl : pool) {
            if (!usedQuestionIds.contains(tpl.id())) {
                return true;
            }
        }
        return false;
    }

    private static String weightedPickRule(List<String> candidates, Map<String, Integer> weights, Random random) {
        int totalWeight = 0;
        for (String id : candidates) {
            totalWeight += Math.max(1, weights.getOrDefault(id, 1));
        }
        int roll = random.nextInt(totalWeight);
        int acc = 0;
        for (String id : candidates) {
            acc += Math.max(1, weights.getOrDefault(id, 1));
            if (roll < acc) {
                return id;
            }
        }
        return candidates.get(candidates.size() - 1);
    }

    private static String weightedPickRuleWithBase(List<String> candidates, Map<String, Integer> bonus, Random random) {
        int totalWeight = 0;
        for (String id : candidates) {
            totalWeight += 1 + Math.max(0, bonus.getOrDefault(id, 0));
        }
        int roll = random.nextInt(totalWeight);
        int acc = 0;
        for (String id : candidates) {
            acc += 1 + Math.max(0, bonus.getOrDefault(id, 0));
            if (roll < acc) {
                return id;
            }
        }
        return candidates.get(candidates.size() - 1);
    }

    private static void spreadAdjacentSameRule(List<QuestionTemplate> list) {
        for (int i = 1; i < list.size(); i++) {
            if (list.get(i).ruleId().equals(list.get(i - 1).ruleId())) {
                for (int j = i + 1; j < list.size(); j++) {
                    if (!list.get(j).ruleId().equals(list.get(i - 1).ruleId())) {
                        Collections.swap(list, i, j);
                        break;
                    }
                }
            }
        }
    }

    private static ClozeQuestion materialize(
            QuestionTemplate tpl,
            RuleInfo rule,
            boolean swissGerman,
            Random shuffleRng
    ) {
        String correctText = adaptText(tpl.canonicalOptions().get(0), swissGerman);
        List<String> opts = new ArrayList<>(tpl.canonicalOptions().size());
        for (String opt : tpl.canonicalOptions()) {
            opts.add(adaptText(opt, swissGerman));
        }
        if (shuffleRng != null && opts.size() > 1) {
            Collections.shuffle(opts, shuffleRng);
        }
        int correctIdx = opts.indexOf(correctText);
        if (correctIdx < 0) {
            correctIdx = 0;
        }
        return new ClozeQuestion(
                tpl.id(),
                rule.id(),
                rule.title(),
                rule.tip(),
                adaptText(tpl.sentenceBefore(), swissGerman),
                adaptText(tpl.sentenceAfter(), swissGerman),
                opts,
                correctIdx,
                adaptText(tpl.wrongHint(), swissGerman)
        );
    }

    private static RuleInfo adaptRuleInfo(RuleInfo info, boolean swissGerman) {
        if (!swissGerman) {
            return info;
        }
        return new RuleInfo(
                info.id(),
                info.kind(),
                adaptText(info.title(), true),
                adaptText(info.shortRule(), true),
                adaptText(info.tip(), true)
        );
    }

    private static String adaptText(String text, boolean swissGerman) {
        if (!swissGerman || text == null || text.isEmpty()) {
            return text;
        }
        return text.replace("ß", "ss").replace("ẞ", "SS");
    }
}
