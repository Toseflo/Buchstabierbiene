package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Large-scale blind benchmark &amp; adversarial false-positive audit for single-character
 * space-boundary shift detection ({@code "ic hgehe" -> "ich gehe"}, {@code "da swar" -> "das war"},
 * {@code "wirs uchen" -> "wir suchen"}).
 *
 * <p>Evaluates:
 * <ol>
 *   <li>A deterministic blind positive corpus ({@code new Random(20260501L)}, ~340–380 cases)
 *       generated from a broad, held-out pool of real German &amp; Minecraft chat bigrams
 *       (distinct from {@link ContextRulesTest}), broken down into
 *       {@code Early-Shift (beide ungültig)}, {@code Early-Shift (erstes gültig)}, and
 *       {@code Late-Shift (zweites ungültig)}, with mixed sentence-initial capitalization
 *       and natural short sentence frames.</li>
 *   <li>An adversarial false-positive trap matrix (170+ cases) covering valid everyday pairs,
 *       blind-generated 1-char end-of-word-A mutations before valid word B, blind-generated
 *       doubled initial keys behind valid word A, QWERTZ fat-finger traps, strong single-word
 *       phonetic typos, pedagogical homophone traps, ungrammatical bigrams, and inter-token
 *       punctuation barriers.</li>
 * </ol>
 *
 * <p>Reports a compact ASCII summary table to {@code System.out} including the theoretical
 * single-word oracle upper bound ({@code 0.0%}, since single-token spellcheckers cannot shift
 * characters across whitespace boundaries).
 */
class SpaceBoundaryShiftBenchmarkTest {

    private static final long SEED = 20260501L;

    private static SpellEngine engine;

    enum ShiftBucket {
        EARLY_BOTH_INVALID("Early-Shift (beide ungueltig)"),
        EARLY_FIRST_VALID("Early-Shift (erstes gueltig)"),
        LATE_SECOND_INVALID("Late-Shift (zweites ungueltig)");

        final String label;

        ShiftBucket(String label) {
            this.label = label;
        }
    }

    enum TrapCategory {
        VALID_EVERYDAY("Gueltige Alltagspaare"),
        BLIND_END_MUTATION("Blind 1-Char-Ende-A + gueltig B"),
        BLIND_DOUBLED_KEY("Blind Doppel-Taste am Anfang B"),
        QWERTZ_FAT_FINGER("QWERTZ-Fat-Finger-Fallen"),
        PHONETIC_SINGLE_WORD("Starke Einzelwort-Phonetik"),
        PEDAGOGICAL_HOMOPHONE("Paedagogische Homophon-Fallen"),
        UNGRAMMATICAL_BIGRAM("Ungrammatische Bigramme"),
        PUNCTUATION_BARRIER("Satzzeichen zwischen Tokens");

        final String label;

        TrapCategory(String label) {
            this.label = label;
        }
    }

    private record PositiveCase(
        ShiftBucket bucket,
        String sentence,
        String shiftedPair,
        String expectedPair
    ) {}

    private record AdversarialTrap(
        TrapCategory category,
        String sentence,
        boolean mustBeCompletelySilent
    ) {}

    private static final class BucketStats {
        int total;
        int tp;
        int fp;
        int fn;
    }

    private static final class TrapStats {
        int total;
        int fp;
    }

    /**
     * Morphologically immune sentence prefixes that never fuse with or steal a character from
     * a following shifted token (empty string = sentence start, testing mixed capitalization).
     */
    private static final String[] IMMUNE_PREFIXES = {
        "", "", "", "",
        "ok", "okay", "hey", "moin", "naja", "sorry",
        "gestern", "vorhin", "nachher", "jetzt", "bald",
        "vielleicht", "hoffentlich", "jedenfalls", "trotzdem",
        "deshalb", "deswegen", "irgendwie", "manchmal", "sowieso"
    };

    /** Safe trailing words for realistic short chat frames. */
    private static final String[] SAFE_SUFFIXES = {
        "", "",
        "hier", "heute", "dort", "bitte", "gleich",
        "jetzt", "gestern", "morgen", "trotzdem", "sowieso", "ok"
    };

    /**
     * Broad, realistic pool of held-out German &amp; Minecraft chat bigrams
     * (deliberately excluding all hardcoded pairs from {@link ContextRulesTest}).
     */
    private static final String[][] HELD_OUT_BIGRAMS = {
        // Pronomen + Verb
        {"ich", "gehe"}, {"ich", "komme"}, {"ich", "mache"}, {"ich", "baue"},
        {"ich", "suche"}, {"ich", "finde"}, {"ich", "nehme"}, {"ich", "gebe"},
        {"ich", "sehe"}, {"ich", "frage"}, {"ich", "sage"}, {"ich", "zeige"},
        {"ich", "hole"}, {"ich", "warte"}, {"ich", "bleibe"}, {"ich", "spiele"},
        {"ich", "laufe"}, {"ich", "fahre"}, {"ich", "schreibe"}, {"ich", "denke"},
        {"ich", "glaube"}, {"ich", "hoffe"}, {"ich", "kenne"}, {"ich", "weiß"},
        {"ich", "kann"}, {"ich", "will"}, {"ich", "muss"}, {"ich", "darf"},
        {"ich", "soll"}, {"ich", "habe"}, {"ich", "war"}, {"ich", "kaufe"},
        {"ich", "brauche"}, {"ich", "bringe"}, {"ich", "helfe"},
        {"wir", "gehen"}, {"wir", "kommen"}, {"wir", "machen"}, {"wir", "bauen"},
        {"wir", "suchen"}, {"wir", "finden"}, {"wir", "spielen"}, {"wir", "warten"},
        {"wir", "bleiben"}, {"wir", "helfen"}, {"wir", "haben"}, {"wir", "können"},
        {"wir", "müssen"}, {"wir", "wollen"}, {"wir", "waren"}, {"wir", "werden"},
        {"ihr", "habt"}, {"ihr", "seid"}, {"ihr", "könnt"}, {"ihr", "wollt"},
        {"ihr", "müsst"}, {"ihr", "kommt"}, {"ihr", "geht"}, {"ihr", "baut"},
        {"ihr", "spielt"}, {"ihr", "wart"},
        {"sie", "hat"}, {"sie", "war"}, {"sie", "geht"}, {"sie", "kommt"},
        {"sie", "baut"}, {"sie", "sucht"}, {"sie", "spielt"}, {"sie", "kann"},
        {"sie", "will"}, {"sie", "muss"}, {"sie", "hilft"},
        {"man", "kann"}, {"man", "muss"}, {"man", "darf"}, {"man", "sieht"},
        {"man", "findet"}, {"man", "braucht"}, {"man", "baut"},
        {"du", "kannst"}, {"du", "willst"}, {"du", "musst"}, {"du", "gehst"},
        {"du", "kommst"}, {"du", "machst"}, {"du", "baust"}, {"du", "spielst"},
        {"du", "suchst"}, {"du", "findest"}, {"du", "hilfst"}, {"du", "siehst"},
        {"du", "weißt"}, {"du", "warst"}, {"du", "wirst"},
        {"er", "geht"}, {"er", "kommt"}, {"er", "kann"}, {"er", "will"},
        {"er", "muss"}, {"er", "wird"}, {"er", "baut"}, {"er", "spielt"},
        {"es", "ist"}, {"es", "geht"}, {"es", "wird"}, {"es", "kann"},
        {"es", "muss"}, {"es", "klappt"}, {"es", "reicht"}, {"es", "stimmt"},
        {"das", "war"}, {"das", "hat"}, {"das", "geht"}, {"das", "macht"},
        {"das", "klappt"}, {"das", "reicht"}, {"das", "stimmt"}, {"das", "kostet"},
        {"das", "wird"}, {"das", "kann"}, {"das", "muss"}, {"das", "haus"},
        {"das", "dorf"}, {"das", "holz"}, {"das", "gold"}, {"das", "boot"},
        {"das", "pferd"}, {"das", "buch"}, {"das", "spiel"}, {"das", "team"},
        {"was", "war"}, {"was", "hat"}, {"was", "geht"}, {"was", "macht"},
        {"was", "kostet"}, {"was", "fehlt"}, {"was", "kommt"},
        {"wer", "hat"}, {"wer", "ist"}, {"wer", "war"}, {"wer", "kommt"},
        {"wer", "geht"}, {"wer", "baut"}, {"wer", "hilft"}, {"wer", "spielt"},

        // Verb + Adverb / Artikel / Pronomen (inkl. viele erste-Haelfte-gueltig Faelle!)
        {"bin", "gleich"}, {"bin", "schon"}, {"bin", "noch"}, {"bin", "wieder"},
        {"bin", "jetzt"}, {"bin", "bald"}, {"bin", "fertig"}, {"bin", "bereit"},
        {"ist", "schon"}, {"ist", "noch"}, {"ist", "gleich"}, {"ist", "jetzt"},
        {"ist", "bald"}, {"ist", "wieder"}, {"ist", "fertig"}, {"ist", "echt"},
        {"ist", "sehr"}, {"ist", "voll"}, {"ist", "super"}, {"ist", "klein"},
        {"ist", "neu"}, {"ist", "gut"}, {"ist", "weit"}, {"ist", "tief"},
        {"ist", "hoch"}, {"ist", "leer"}, {"ist", "stark"}, {"ist", "warm"},
        {"ist", "schnell"}, {"ist", "schwer"}, {"ist", "leicht"}, {"ist", "sicher"},
        {"ist", "richtig"}, {"ist", "wichtig"}, {"ist", "das"}, {"ist", "die"},
        {"ist", "der"}, {"ist", "hier"}, {"ist", "dort"}, {"ist", "cool"},
        {"war", "echt"}, {"war", "sehr"}, {"war", "gut"}, {"war", "super"},
        {"war", "schon"}, {"war", "noch"}, {"war", "gestern"}, {"war", "heute"},
        {"hat", "schon"}, {"hat", "noch"}, {"hat", "viel"}, {"hat", "genug"},
        {"hat", "kein"}, {"hat", "eine"}, {"hat", "einen"}, {"hat", "das"},
        {"hat", "die"}, {"hat", "den"},
        {"bist", "du"}, {"bist", "schon"}, {"bist", "noch"}, {"bist", "echt"},
        {"bist", "sehr"}, {"bist", "gleich"}, {"bist", "jetzt"}, {"bist", "fertig"},
        {"wird", "schon"}, {"wird", "noch"}, {"wird", "gleich"}, {"wird", "echt"},
        {"wird", "sehr"}, {"wird", "gut"}, {"wird", "bald"}, {"wird", "auch"},
        {"habe", "schon"}, {"habe", "noch"}, {"habe", "viel"}, {"habe", "genug"},
        {"habe", "ein"}, {"habe", "eine"}, {"habe", "einen"}, {"habe", "kein"},
        {"habe", "keine"}, {"habe", "die"}, {"habe", "den"}, {"habe", "hier"},
        {"gehe", "gleich"}, {"gehe", "jetzt"}, {"gehe", "noch"}, {"gehe", "mal"},
        {"gehe", "bald"}, {"gehe", "schon"}, {"gehe", "wieder"}, {"gehe", "kurz"},
        {"mache", "gleich"}, {"mache", "jetzt"}, {"mache", "noch"}, {"mache", "mal"},
        {"mache", "es"}, {"mache", "ein"}, {"mache", "eine"}, {"mache", "kurz"},
        {"baue", "gleich"}, {"baue", "jetzt"}, {"baue", "noch"}, {"baue", "ein"},
        {"baue", "eine"}, {"baue", "das"}, {"baue", "hier"}, {"baue", "mal"},
        {"suche", "noch"}, {"suche", "ein"}, {"suche", "eine"}, {"suche", "das"},
        {"suche", "die"}, {"suche", "den"}, {"suche", "hier"}, {"suche", "jetzt"},
        {"finde", "das"}, {"finde", "die"}, {"finde", "den"}, {"finde", "ein"},
        {"finde", "eine"}, {"finde", "es"}, {"finde", "hier"}, {"finde", "nichts"},
        {"komme", "gleich"}, {"komme", "jetzt"}, {"komme", "bald"}, {"komme", "schon"},
        {"komme", "noch"}, {"komme", "wieder"}, {"komme", "mal"}, {"komme", "kurz"},
        {"spiele", "gleich"}, {"spiele", "jetzt"}, {"spiele", "noch"}, {"spiele", "gerne"},
        {"spiele", "heute"}, {"spiele", "mit"}, {"spiele", "hier"},
        {"warte", "kurz"}, {"warte", "bitte"}, {"warte", "mal"}, {"warte", "hier"},
        {"bleibe", "hier"}, {"bleibe", "noch"}, {"bleibe", "kurz"}, {"bleibe", "da"},
        {"glaube", "das"}, {"glaube", "wir"}, {"glaube", "es"}, {"glaube", "er"},
        {"denke", "das"}, {"denke", "wir"}, {"denke", "es"}, {"denke", "schon"},
        {"hoffe", "das"}, {"hoffe", "wir"}, {"hoffe", "es"}, {"hoffe", "mal"},
        {"kenne", "das"}, {"kenne", "die"}, {"kenne", "den"}, {"kenne", "es"},
        {"brauche", "noch"}, {"brauche", "ein"}, {"brauche", "eine"}, {"brauche", "das"},
        {"brauche", "viel"}, {"brauche", "mehr"}, {"brauche", "holz"}, {"brauche", "eisen"},
        {"geht", "schon"}, {"geht", "noch"}, {"geht", "gleich"}, {"geht", "gut"},
        {"geht", "sehr"}, {"geht", "auch"}, {"geht", "nicht"}, {"geht", "jetzt"},
        {"kommt", "gleich"}, {"kommt", "bald"}, {"kommt", "schon"}, {"kommt", "noch"},
        {"kommt", "jetzt"}, {"kommt", "auch"}, {"kommt", "mit"}, {"kommt", "wieder"},
        {"macht", "das"}, {"macht", "es"}, {"macht", "viel"}, {"macht", "echt"},
        {"macht", "noch"}, {"macht", "auch"}, {"macht", "spaß"},
        {"spielt", "mit"}, {"spielt", "noch"}, {"spielt", "auch"}, {"spielt", "heute"},
        {"hast", "schon"}, {"hast", "noch"}, {"hast", "viel"}, {"hast", "ein"},
        {"hast", "eine"}, {"hast", "das"}, {"hast", "du"},
        {"kann", "schon"}, {"kann", "noch"}, {"kann", "nicht"}, {"kann", "gut"},
        {"kann", "schnell"}, {"kann", "gleich"}, {"kann", "jetzt"}, {"kann", "man"},
        {"muss", "noch"}, {"muss", "gleich"}, {"muss", "jetzt"}, {"muss", "bald"},
        {"muss", "erst"}, {"muss", "kurz"}, {"muss", "mal"},
        {"will", "noch"}, {"will", "gleich"}, {"will", "jetzt"}, {"will", "auch"},
        {"will", "nur"}, {"will", "mal"}, {"will", "ein"}, {"will", "eine"},
        {"will", "das"}, {"will", "mit"},

        // Konjunktionen / Adverbien / Artikel / Praepositionen + Wort
        {"und", "ich"}, {"und", "wir"}, {"und", "ihr"}, {"und", "sie"},
        {"und", "das"}, {"und", "die"}, {"und", "der"}, {"und", "den"},
        {"und", "ein"}, {"und", "eine"}, {"und", "dann"}, {"und", "noch"},
        {"und", "auch"}, {"und", "jetzt"}, {"und", "bald"},
        {"aber", "ich"}, {"aber", "wir"}, {"aber", "das"}, {"aber", "die"},
        {"aber", "der"}, {"aber", "es"}, {"aber", "er"}, {"aber", "sie"},
        {"aber", "noch"}, {"aber", "auch"}, {"aber", "jetzt"}, {"aber", "dann"},
        {"oder", "wir"}, {"oder", "ich"}, {"oder", "das"}, {"oder", "ein"},
        {"oder", "eine"}, {"oder", "noch"},
        {"weil", "ich"}, {"weil", "wir"}, {"weil", "das"}, {"weil", "sie"},
        {"weil", "man"}, {"weil", "es"},
        {"wenn", "ich"}, {"wenn", "wir"}, {"wenn", "das"}, {"wenn", "sie"},
        {"wenn", "man"}, {"wenn", "es"}, {"wenn", "du"},
        {"noch", "nicht"}, {"noch", "mehr"}, {"noch", "ein"}, {"noch", "eine"},
        {"noch", "einen"}, {"noch", "da"}, {"noch", "hier"},
        {"schon", "wieder"}, {"schon", "fertig"}, {"schon", "weg"}, {"schon", "da"},
        {"schon", "gut"}, {"schon", "mal"},
        {"sehr", "gut"}, {"sehr", "klein"}, {"sehr", "schön"}, {"sehr", "nett"},
        {"sehr", "schnell"}, {"sehr", "hoch"}, {"sehr", "tief"}, {"sehr", "weit"},
        {"echt", "gut"}, {"echt", "cool"}, {"echt", "schön"}, {"echt", "schwer"},
        {"echt", "nett"}, {"echt", "stark"},
        {"viel", "holz"}, {"viel", "stein"}, {"viel", "eisen"}, {"viel", "gold"},
        {"viel", "zeit"}, {"viel", "glück"}, {"viel", "spaß"}, {"viel", "arbeit"},
        {"viel", "essen"}, {"viel", "wasser"},
        {"kein", "holz"}, {"kein", "stein"}, {"kein", "eisen"}, {"kein", "gold"},
        {"kein", "wasser"}, {"kein", "platz"}, {"kein", "problem"},
        {"keine", "zeit"}, {"keine", "lust"}, {"keine", "ahnung"}, {"keine", "frage"},
        {"mein", "haus"}, {"mein", "schwert"}, {"mein", "bogen"}, {"mein", "boot"},
        {"mein", "pferd"}, {"mein", "hund"}, {"mein", "turm"}, {"mein", "dorf"},
        {"mein", "plan"}, {"mein", "bett"},
        {"meine", "kiste"}, {"meine", "truhe"}, {"meine", "welt"}, {"meine", "stadt"},
        {"meine", "sachen"}, {"meine", "zeit"}, {"meine", "karte"}, {"meine", "frage"},
        {"dein", "haus"}, {"dein", "schwert"}, {"dein", "turm"}, {"dein", "dorf"},
        {"dein", "plan"}, {"dein", "boot"},
        {"deine", "kiste"}, {"deine", "welt"}, {"deine", "stadt"}, {"deine", "idee"},
        {"ein", "haus"}, {"ein", "turm"}, {"ein", "dorf"}, {"ein", "boot"},
        {"ein", "pferd"}, {"ein", "schwert"}, {"ein", "bogen"}, {"ein", "wald"},
        {"ein", "berg"}, {"ein", "apfel"}, {"ein", "kuchen"}, {"ein", "plan"},
        {"eine", "burg"}, {"eine", "brücke"}, {"eine", "höhle"}, {"eine", "insel"},
        {"eine", "kiste"}, {"eine", "truhe"}, {"eine", "welt"}, {"eine", "stadt"},
        {"eine", "frage"}, {"eine", "idee"}, {"eine", "karte"},
        {"alle", "sind"}, {"alle", "haben"}, {"alle", "kommen"}, {"alle", "bauen"},
        {"alles", "klar"}, {"alles", "gut"}, {"alles", "fertig"}, {"alles", "neu"},
        {"gute", "idee"}, {"gute", "nacht"}, {"gute", "zeit"}, {"gute", "welt"},
        {"neue", "welt"}, {"neue", "stadt"}, {"neue", "burg"}, {"neue", "brücke"},
        {"heute", "noch"}, {"heute", "auch"}, {"heute", "nicht"}, {"heute", "mal"},
        {"gerne", "mit"}, {"gerne", "noch"}, {"gerne", "auch"}, {"gerne", "mal"},
        {"etwas", "holz"}, {"etwas", "eisen"}, {"etwas", "gold"}, {"etwas", "zeit"},
        {"nichts", "mehr"}, {"nichts", "da"}, {"nichts", "hier"},
        {"für", "mich"}, {"für", "dich"}, {"für", "uns"}, {"für", "euch"},
        {"für", "das"}, {"für", "die"}, {"für", "den"}, {"für", "ein"}, {"für", "eine"},
        {"mit", "mir"}, {"mit", "dir"}, {"mit", "uns"}, {"mit", "euch"},
        {"mit", "dem"}, {"mit", "der"}, {"mit", "einem"}, {"mit", "einer"},
        {"auf", "dem"}, {"auf", "der"}, {"auf", "den"}, {"auf", "das"},
        {"aus", "dem"}, {"aus", "der"}, {"von", "dem"}, {"von", "der"},
        {"bei", "dem"}, {"bei", "der"}, {"durch", "die"}, {"durch", "den"},
        {"durch", "das"}, {"gegen", "die"}, {"gegen", "den"},
        {"ohne", "dich"}, {"ohne", "mich"}, {"ohne", "uns"},
        {"zum", "turm"}, {"zum", "dorf"}, {"zum", "wald"}, {"zum", "berg"},
        {"zur", "burg"}, {"zur", "höhle"}, {"zur", "insel"}, {"zur", "stadt"},
        {"im", "dorf"}, {"im", "wald"}, {"im", "turm"}, {"im", "keller"},
        {"im", "wasser"}, {"im", "spiel"}, {"im", "bett"},
        {"am", "berg"}, {"am", "turm"}, {"am", "wasser"},
        {"zu", "spät"}, {"zu", "früh"}, {"zu", "viel"}, {"zu", "wenig"},
        {"zu", "schwer"}, {"zu", "klein"}, {"zu", "schnell"}, {"zu", "dunkel"},
        {"so", "schön"}, {"so", "klein"}, {"so", "stark"}, {"so", "spät"},
        {"so", "früh"}, {"so", "schwer"}, {"so", "einfach"}, {"so", "lustig"},
        {"so", "fertig"}, {"so", "müde"}
    };

    private static final String[] VALID_EVERYDAY_SENTENCES = {
        "da ist mein haus",
        "an der alten brücke",
        "es gibt ein problem",
        "ich gehe zum dorf",
        "wir bauen eine burg",
        "du hast recht heute",
        "sie kommt bald wieder",
        "er sucht noch eisen",
        "man kann hier bauen",
        "das war echt lustig",
        "ich habe viel holz",
        "wir brauchen mehr stein",
        "komm bitte kurz her",
        "warte mal einen moment",
        "auf dem berg liegt schnee",
        "im wald stehen bäume",
        "vor der tür steht jemand",
        "nach dem spiel essen wir",
        "ich nehme das schwert mit",
        "wir finden die höhle bald",
        "mein pferd wartet draußen",
        "dein turm ist sehr hoch",
        "die sonne scheint heute warm",
        "am wasser steht ein boot",
        "alle spieler sind bereit"
    };

    private static final String[] BLIND_MUT_WORD_A = {
        "ist", "das", "war", "hat", "bin", "wir", "ich", "mal", "noch", "auch",
        "hier", "dann", "aber", "mein", "dein", "sein", "kein", "kann", "will", "muss",
        "sehr", "viel", "mehr", "doch", "schon", "nicht", "immer", "heute", "gleich", "einfach"
    };

    private static final String[] BLIND_MUT_WORD_B = {
        "ein", "eine", "ich", "du", "er", "sie", "es", "wir", "das", "die",
        "der", "den", "dem", "mit", "auf", "für", "von", "bei", "aus", "und",
        "oder", "hier", "dort", "gut", "cool"
    };

    private static final String[] BLIND_DBL_WORD_A = {
        "ich", "wir", "er", "sie", "es", "das", "bin", "bist", "ist", "sind",
        "war", "hat", "habe", "kann", "will", "muss", "sehe", "mache", "gehe", "komme"
    };

    private static final String[] BLIND_DBL_WORD_B = {
        "das", "so", "ich", "nicht", "mit", "gut", "hier", "dort", "auch", "noch",
        "schon", "kurz", "gleich", "jetzt", "heute", "morgen", "wieder", "immer", "alles", "nichts",
        "etwas", "viele", "alle", "mein", "dein", "sein", "kein", "eine", "holz", "haus"
    };

    private static final String[] QWERTZ_FAT_FINGER_TRAPS = {
        "ich baue nhaus heute",
        "ich baue nboot am see",
        "ich baue nburg am berg",
        "ich suche nhund im dorf",
        "ich suche nberg mit eisen",
        "ich sehe nbaum dort",
        "ich sehe nmeer von hier",
        "ich kaufe nbrot im laden",
        "ich kaufe nbett für mich",
        "ich finde nhöhle dort",
        "ich male nbild heute",
        "ich brauche nholz dafür"
    };

    private static final String[] PHONETIC_SINGLE_WORD_TRAPS = {
        "ich sehe heuser am berg",
        "wir haben zu fil holz",
        "er gipt mir einen apfel",
        "mein hunt wartet dort",
        "im walt ist es dunkel",
        "der berk ist sehr hoch",
        "ich habe kaine zeit mehr",
        "das ist hier ferboten",
        "wir schpielen gleich weiter",
        "er färt sehr schnell weg",
        "ich kaufe shokolate heute",
        "ein groser drache fliegt"
    };

    private static final String[] PEDAGOGICAL_HOMOPHONE_TRAPS = {
        "das sist ein gutes haus",
        "das sist dein neuer plan",
        "wie das sden passieren konnte",
        "ob das sden spielern hilft",
        "bin gleich wide rda",
        "er kommt bald wide rda",
        "wir bauen für den nserver",
        "ich komme für den nshop",
        "ihr sei tcool zusammen",
        "ihr sei tnett heute",
        "ich bin schon to dmüde",
        "warum sind wir dan nich los",
        "er hat dan nist gesagt"
    };

    private static final String[] UNGRAMMATICAL_BIGRAM_TRAPS = {
        "ist er auch bei muns",
        "gerüste auf sder brücke",
        "du musst gleich in stagen",
        "ich kan nist bauen",
        "habe ei nkomme gerade",
        "sie leitet es an she weiter",
        "gam sa ham ni da",
        "gam sa him da",
        "wei bruhen eine höhle",
        "dan kach das einfach",
        "nein dan kast du alles",
        "komm bitte zu muns",
        "wir kommen vo mder burg",
        "ich will in sgehen heute",
        "wir wollen auf slaufen dort",
        "er mus sist gleich da",
        "sie wil lhat das schwert",
        "ich habe ei ngehe dort",
        "ich habe ei nmache das",
        "das liegt bei mder kiste",
        "wir gehen an sden fluss",
        "er dar fbist nicht weg",
        "er sol lwar hier bleiben"
    };

    private static final String[] PUNCTUATION_BARRIER_TRAPS = {
        "da, sist echt cool",
        "ich. bin gleich da",
        "ic, hbin wieder hier",
        "dasi, st mein turm",
        "wa; sist passiert",
        "kom: mmit in die höhle",
        "wirs! ind alle bereit",
        "un? ddu kommst mit",
        "hab, edas schon gebaut",
        "geh. ezum neuen dorf"
    };

    @BeforeAll
    static void initEngine() {
        engine = SharedTestEngine.get();
        assertTrue(engine.isReady(), "SharedTestEngine must be ready");
    }

    @BeforeEach
    void resetEngine() {
        SharedTestEngine.resetDefault(engine);
    }

    private static boolean isSpaceShiftIssue(SpellEngine.Issue issue) {
        return !issue.joinedCompound() && issue.typed().indexOf(' ') >= 0;
    }

    private static String capitalizeFirst(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private List<PositiveCase> buildBlindPositiveCorpus() {
        Random rng = new Random(SEED);
        List<String[]> shuffled = new ArrayList<>(Arrays.asList(HELD_OUT_BIGRAMS));
        Collections.shuffle(shuffled, rng);

        List<PositiveCase> earlyBoth = new ArrayList<>();
        List<PositiveCase> earlyFirstValid = new ArrayList<>();
        List<PositiveCase> lateSecondInvalid = new ArrayList<>();
        Set<String> seenPairs = new HashSet<>();

        for (String[] pair : shuffled) {
            String w1 = pair[0];
            String w2 = pair[1];
            if (!engine.isAccepted(w1, Set.of()) || !engine.isAccepted(w2, Set.of())) {
                continue;
            }
            // Skip pairs whose direct concatenation is itself a valid German word (exact compound join)
            if (engine.isAccepted(w1 + w2, Set.of())) {
                continue;
            }

            // 1. Try Early-Shift (1 char too early: last char of w1 moves to start of w2)
            if (w1.length() >= 3 && w2.length() >= 2) {
                String a = w1.substring(0, w1.length() - 1);
                String b = w1.charAt(w1.length() - 1) + w2;
                boolean aOk = engine.isAccepted(a, Set.of());
                boolean bOk = engine.isAccepted(b, Set.of());
                boolean doubledKeyTrap = aOk && b.length() >= 2 && b.charAt(0) == b.charAt(1);
                if (!bOk && !doubledKeyTrap) {
                    ShiftBucket bucket = aOk ? ShiftBucket.EARLY_FIRST_VALID : ShiftBucket.EARLY_BOTH_INVALID;
                    int cap = (bucket == ShiftBucket.EARLY_FIRST_VALID) ? 95 : 140;
                    List<PositiveCase> targetList = (bucket == ShiftBucket.EARLY_FIRST_VALID) ? earlyFirstValid : earlyBoth;
                    String key = bucket.name() + ":" + a + " " + b;
                    if (targetList.size() < cap && seenPairs.add(key)) {
                        targetList.add(wrapInFrame(bucket, a, b, w1 + " " + w2, rng));
                    }
                }
            }

            // 2. Try Late-Shift (1 char too late: first char of w2 moves to end of w1)
            if (w1.length() >= 2 && w2.length() >= 3) {
                String a = w1 + w2.charAt(0);
                String b = w2.substring(1);
                boolean bOk = engine.isAccepted(b, Set.of());
                if (!bOk && lateSecondInvalid.size() < 140) {
                    String key = "LATE:" + a + " " + b;
                    if (seenPairs.add(key)) {
                        lateSecondInvalid.add(wrapInFrame(ShiftBucket.LATE_SECOND_INVALID, a, b, w1 + " " + w2, rng));
                    }
                }
            }
        }

        List<PositiveCase> all = new ArrayList<>(earlyBoth.size() + earlyFirstValid.size() + lateSecondInvalid.size());
        all.addAll(earlyBoth);
        all.addAll(earlyFirstValid);
        all.addAll(lateSecondInvalid);
        return all;
    }

    private PositiveCase wrapInFrame(ShiftBucket bucket, String shiftedA, String shiftedB, String expectedLower, Random rng) {
        String prefix = IMMUNE_PREFIXES[rng.nextInt(IMMUNE_PREFIXES.length)];
        String suffix = SAFE_SUFFIXES[rng.nextInt(SAFE_SUFFIXES.length)];
        boolean capSentenceStart = rng.nextInt(100) < 40;

        String typedA = shiftedA;
        String expected = expectedLower;
        String usedPrefix = prefix;

        if (usedPrefix.isEmpty()) {
            if (capSentenceStart) {
                typedA = capitalizeFirst(shiftedA);
                expected = capitalizeFirst(expectedLower);
            }
        } else if (capSentenceStart) {
            usedPrefix = capitalizeFirst(usedPrefix);
        }

        String shiftedPair = typedA + " " + shiftedB;
        StringBuilder sb = new StringBuilder();
        if (!usedPrefix.isEmpty()) {
            sb.append(usedPrefix).append(' ');
        }
        sb.append(shiftedPair);
        if (!suffix.isEmpty()) {
            sb.append(' ').append(suffix);
        }
        return new PositiveCase(bucket, sb.toString(), shiftedPair, expected);
    }

    private List<AdversarialTrap> buildAdversarialMatrix() {
        Random rng = new Random(SEED);
        List<AdversarialTrap> traps = new ArrayList<>();

        // 1. Valid everyday pairs (must stay completely silent)
        for (String s : VALID_EVERYDAY_SENTENCES) {
            traps.add(new AdversarialTrap(TrapCategory.VALID_EVERYDAY, s, true));
        }

        // 2. Blind-generated 1-char mutations at end of Word A before valid Word B (45 cases)
        String[] seededEndMutations = {
            "hier istn ein guter weg",
            "glaube dasm ich das schaffe",
            "ok ich haber ein kleines boot",
            "kann malm einer kurz schauen"
        };
        for (String s : seededEndMutations) {
            traps.add(new AdversarialTrap(TrapCategory.BLIND_END_MUTATION, s, false));
        }
        Set<String> seenEndMut = new HashSet<>();
        int generatedEndMut = 0;
        int guard = 0;
        while (generatedEndMut < 41 && guard++ < 2_000) {
            String wordA = BLIND_MUT_WORD_A[rng.nextInt(BLIND_MUT_WORD_A.length)];
            String wordB = BLIND_MUT_WORD_B[rng.nextInt(BLIND_MUT_WORD_B.length)];
            char extra = (char) ('a' + rng.nextInt(26));
            String mutA = wordA + extra;
            if (engine.isAccepted(mutA, Set.of()) || !engine.isAccepted(wordB, Set.of())) {
                continue;
            }
            String pair = mutA + " " + wordB;
            if (seenEndMut.add(pair)) {
                traps.add(new AdversarialTrap(
                    TrapCategory.BLIND_END_MUTATION,
                    "ok " + pair + " heute",
                    false
                ));
                generatedEndMut++;
            }
        }

        // 3. Blind-generated doubled keys at start of Word B behind valid Word A (35 cases)
        String[] seededDoubled = {
            "er sieht ddas heute",
            "es war sso gut",
            "heute bin iich da",
            "wir sind nnicht fertig",
            "komm bitte mmit hier"
        };
        for (String s : seededDoubled) {
            traps.add(new AdversarialTrap(TrapCategory.BLIND_DOUBLED_KEY, s, false));
        }
        Set<String> seenDoubled = new HashSet<>();
        int generatedDoubled = 0;
        guard = 0;
        while (generatedDoubled < 30 && guard++ < 2_000) {
            String wordA = BLIND_DBL_WORD_A[rng.nextInt(BLIND_DBL_WORD_A.length)];
            String wordB = BLIND_DBL_WORD_B[rng.nextInt(BLIND_DBL_WORD_B.length)];
            String doubledB = wordB.charAt(0) + wordB;
            if (!engine.isAccepted(wordA, Set.of()) || engine.isAccepted(doubledB, Set.of())) {
                continue;
            }
            String pair = wordA + " " + doubledB;
            if (seenDoubled.add(pair)) {
                traps.add(new AdversarialTrap(
                    TrapCategory.BLIND_DOUBLED_KEY,
                    "ok " + pair + " hier",
                    false
                ));
                generatedDoubled++;
            }
        }

        // 4. QWERTZ fat-finger traps
        for (String s : QWERTZ_FAT_FINGER_TRAPS) {
            traps.add(new AdversarialTrap(TrapCategory.QWERTZ_FAT_FINGER, s, false));
        }

        // 5. Strong single-word phonetic typos
        for (String s : PHONETIC_SINGLE_WORD_TRAPS) {
            traps.add(new AdversarialTrap(TrapCategory.PHONETIC_SINGLE_WORD, s, false));
        }

        // 6. Pedagogical homophone traps
        for (String s : PEDAGOGICAL_HOMOPHONE_TRAPS) {
            traps.add(new AdversarialTrap(TrapCategory.PEDAGOGICAL_HOMOPHONE, s, false));
        }

        // 7. Ungrammatical bigrams
        for (String s : UNGRAMMATICAL_BIGRAM_TRAPS) {
            traps.add(new AdversarialTrap(TrapCategory.UNGRAMMATICAL_BIGRAM, s, false));
        }

        // 8. Punctuation between tokens
        for (String s : PUNCTUATION_BARRIER_TRAPS) {
            traps.add(new AdversarialTrap(TrapCategory.PUNCTUATION_BARRIER, s, false));
        }

        return traps;
    }

    @Test
    void spaceBoundaryShiftBlindAndAdversarialBenchmark() {
        List<PositiveCase> positives = buildBlindPositiveCorpus();
        List<AdversarialTrap> traps = buildAdversarialMatrix();

        assertTrue(positives.size() >= 300,
            () -> "Expected at least 300 blind positive shift cases, generated " + positives.size());
        assertTrue(traps.size() >= 150,
            () -> "Expected at least 150 adversarial FP trap cases, generated " + traps.size());

        EnumMap<ShiftBucket, BucketStats> bucketStats = new EnumMap<>(ShiftBucket.class);
        for (ShiftBucket b : ShiftBucket.values()) {
            bucketStats.put(b, new BucketStats());
        }

        List<String> positiveFpDetails = new ArrayList<>();
        List<String> sampleFnDetails = new ArrayList<>();

        for (PositiveCase pc : positives) {
            BucketStats st = bucketStats.get(pc.bucket());
            st.total++;
            List<SpellEngine.Issue> issues = engine.checkMessage(pc.sentence(), List.of());

            boolean hitTp = false;
            int wrongShifts = 0;
            for (SpellEngine.Issue iss : issues) {
                if (!isSpaceShiftIssue(iss)) {
                    continue;
                }
                boolean exactSpan = iss.typed().equals(pc.shiftedPair());
                boolean exactTop1 = !iss.suggestions().isEmpty()
                    && iss.suggestions().get(0).word().equalsIgnoreCase(pc.expectedPair());
                if (exactSpan && exactTop1) {
                    hitTp = true;
                } else {
                    wrongShifts++;
                    String gotSug = iss.suggestions().isEmpty() ? "<none>" : iss.suggestions().get(0).word();
                    positiveFpDetails.add(pc.bucket() + " | \"" + pc.sentence() + "\" expected \""
                        + pc.shiftedPair() + "\" -> \"" + pc.expectedPair() + "\", got shift \""
                        + iss.typed() + "\" -> \"" + gotSug + "\"");
                }
            }

            if (hitTp) {
                st.tp++;
            } else {
                st.fn++;
                if (sampleFnDetails.size() < 15) {
                    sampleFnDetails.add(pc.bucket() + " | \"" + pc.sentence() + "\" ("
                        + pc.shiftedPair() + " -> " + pc.expectedPair() + ") got " + issues);
                }
            }
            st.fp += wrongShifts;
        }

        EnumMap<TrapCategory, TrapStats> trapStats = new EnumMap<>(TrapCategory.class);
        for (TrapCategory c : TrapCategory.values()) {
            trapStats.put(c, new TrapStats());
        }
        List<String> trapFpDetails = new ArrayList<>();

        for (AdversarialTrap trap : traps) {
            TrapStats ts = trapStats.get(trap.category());
            ts.total++;
            List<SpellEngine.Issue> issues = engine.checkMessage(trap.sentence(), List.of());
            boolean falseShift = issues.stream().anyMatch(SpaceBoundaryShiftBenchmarkTest::isSpaceShiftIssue);
            boolean brokenSilence = trap.mustBeCompletelySilent() && !issues.isEmpty();
            if (falseShift || brokenSilence) {
                ts.fp++;
                trapFpDetails.add(trap.category() + " | \"" + trap.sentence() + "\" -> " + issues);
            }
        }

        int totalPos = 0, totalTp = 0, totalPosFp = 0, totalFn = 0;
        for (BucketStats st : bucketStats.values()) {
            totalPos += st.total;
            totalTp += st.tp;
            totalPosFp += st.fp;
            totalFn += st.fn;
        }
        int totalTraps = 0, totalTrapFp = 0;
        for (TrapStats ts : trapStats.values()) {
            totalTraps += ts.total;
            totalTrapFp += ts.fp;
        }

        double posPrecision = (totalTp + totalPosFp) > 0
            ? (100.0 * totalTp) / (totalTp + totalPosFp) : 100.0;
        double posRecall = totalPos > 0 ? (100.0 * totalTp) / totalPos : 0.0;
        double posF1 = (posPrecision + posRecall) > 0.0
            ? (2.0 * posPrecision * posRecall) / (posPrecision + posRecall) : 0.0;
        double trapFpr = totalTraps > 0 ? (100.0 * totalTrapFp) / totalTraps : 0.0;
        double combinedPrecision = (totalTp + totalPosFp + totalTrapFp) > 0
            ? (100.0 * totalTp) / (totalTp + totalPosFp + totalTrapFp) : 100.0;

        StringBuilder report = new StringBuilder();
        report.append("\n================ SPACE-BOUNDARY SHIFT BENCHMARK (Random(20260501L)) ================\n");
        report.append(String.format(Locale.ROOT,
            "%-34s | %5s | %5s | %4s | %4s | %7s | %7s | %7s | %7s%n",
            "Positiv-Kategorie", "N", "TP", "FP", "FN", "Prec%", "Rec%", "F1%", "Oracle%"));
        report.append("-----------------------------------+-------+-------+------+------+---------+---------+---------+--------\n");
        for (ShiftBucket b : ShiftBucket.values()) {
            BucketStats st = bucketStats.get(b);
            double prec = (st.tp + st.fp) > 0 ? (100.0 * st.tp) / (st.tp + st.fp) : 100.0;
            double rec = st.total > 0 ? (100.0 * st.tp) / st.total : 0.0;
            double f1 = (prec + rec) > 0.0 ? (2.0 * prec * rec) / (prec + rec) : 0.0;
            report.append(String.format(Locale.ROOT,
                "%-34s | %5d | %5d | %4d | %4d | %6.2f%% | %6.2f%% | %6.2f%% |   0.00%%%n",
                b.label, st.total, st.tp, st.fp, st.fn, prec, rec, f1));
        }
        report.append("-----------------------------------+-------+-------+------+------+---------+---------+---------+--------\n");
        report.append(String.format(Locale.ROOT,
            "%-34s | %5d | %5d | %4d | %4d | %6.2f%% | %6.2f%% | %6.2f%% |   0.00%%%n",
            "GESAMT POSITIV-KORPUS", totalPos, totalTp, totalPosFp, totalFn, posPrecision, posRecall, posF1));
        report.append("\n");
        report.append(String.format(Locale.ROOT,
            "%-34s | %5s | %4s | %7s%n",
            "Adversarial-FP-Fallenmatrix", "N", "FP", "FPR%"));
        report.append("-----------------------------------+-------+------+--------\n");
        for (TrapCategory c : TrapCategory.values()) {
            TrapStats ts = trapStats.get(c);
            double fpr = ts.total > 0 ? (100.0 * ts.fp) / ts.total : 0.0;
            report.append(String.format(Locale.ROOT,
                "%-34s | %5d | %4d | %6.2f%%%n",
                c.label, ts.total, ts.fp, fpr));
        }
        report.append("-----------------------------------+-------+------+--------\n");
        report.append(String.format(Locale.ROOT,
            "%-34s | %5d | %4d | %6.2f%%  (Gesamt-Precision inkl. Fallen: %.2f%%)%n",
            "GESAMT FALLENMATRIX", totalTraps, totalTrapFp, trapFpr, combinedPrecision));
        report.append("Einzelwort-Orakel-Obergrenze: 0.0% (einzelwortbasierte Pruefer koennen keine Leerzeichen verschieben)\n");
        report.append("====================================================================================\n");
        System.out.print(report);

        final int fTotalTrapFp = totalTrapFp;
        final int fTotalTraps = totalTraps;
        final int fTotalTp = totalTp;
        final int fTotalPosFp = totalPosFp;
        final int fTotalPos = totalPos;
        assertTrue(trapFpr <= 1.0,
            () -> String.format(Locale.ROOT,
                "Adversarial FPR %.2f%% (%d/%d) exceeded 1.0%% limit:\n%s",
                trapFpr, fTotalTrapFp, fTotalTraps, String.join("\n", trapFpDetails)));
        assertTrue(posPrecision >= 96.0,
            () -> String.format(Locale.ROOT,
                "Positive-corpus precision %.2f%% (%d TP, %d FP) below 96.0%%:\n%s",
                posPrecision, fTotalTp, fTotalPosFp, String.join("\n", positiveFpDetails)));
        assertTrue(posRecall >= 80.0,
            () -> String.format(Locale.ROOT,
                "Positive-corpus recall %.2f%% (%d/%d) below 80.0%%. Sample FNs:\n%s",
                posRecall, fTotalTp, fTotalPos, String.join("\n", sampleFnDetails)));
    }
}
