package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Automated JUnit 5 verification suite for Buchstabierbiene's core spelling engine,
 * German elementary-school phonetics, two-tier family-friendly filter, word diffing,
 * Caps-Lock natural casing, and flood unstretching. Runs automatically in Gradle & GitHub CI.
 */
class SpellEngineTest {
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

    @Test
    void generalPhoneticAndCompoundRules() {
        String[][] cases = {
            {"heuser", "Häuser"}, {"beume", "Bäume"}, {"meuse", "Mäuse"},
            {"bettwesche", "Bettwäsche"}, {"potal", "Portal"}, {"bwoner", "Bewohner"}, {"befohr", "bevor"},
            {"mahe", "mache"}, {"mahen", "machen"}, {"noh", "noch"}, {"auh", "auch"}, {"suhen", "suchen"}, {"sacen", "Sachen"},
            {"sain", "sein"}, {"nain", "nein"}, {"ain", "ein"}, {"aine", "eine"},
            {"dan", "dann"}, {"kan", "kann"}, {"wan", "wann"}, {"hir", "hier"},
            {"wil", "will"}, {"woltest", "wolltest"}, {"kutz", "kurz"}, {"amchen", "machen"}, {"keien", "keine"},
            {"walt", "Wald"}, {"hunt", "Hund"}, {"berk", "Berg"}, {"gipt", "gibt"},
            {"unterweks", "unterwegs"}, {"gesbert", "gesperrt"}, {"eingesbert", "eingesperrt"},
            {"ekelich", "eklig"}, {"fertich", "fertig"},
            {"gross", "groß"}, {"grosses", "großes"}, {"weiss", "weiß"}, {"weisst", "weißt"}, {"spass", "Spaß"}, {"strasse", "Straße"},
            {"neder", "Nether"}, {"redsdon", "Redstone"}, {"endkristal", "Endkristall"},
            {"packur", "Parkour"}, {"spactator", "Spectator"}, {"opsidian", "Obsidian"}, {"emeral", "Emerald"},
            {"axolotle", "Axolotl"}, {"axolotel", "Axolotl"}, {"axelotel", "Axolotl"},
            {"netherpotal", "Netherportal"}, {"diaschwerd", "Diaschwert"},
            {"frosdbite", "Frostbite"}, {"bruhceis", "Brucheis"},
            {"schpielen", "spielen"}, {"schprechen", "sprechen"}, {"schpringen", "springen"},
            {"schpaß", "Spaß"}, {"schpitzhacke", "Spitzhacke"}, {"schpinne", "Spinne"},
            {"schtehen", "stehen"}, {"schtein", "Stein"}, {"schtark", "stark"},
            {"schtadt", "Stadt"}, {"schtraße", "Straße"}, {"verschtehen", "verstehen"},
            {"fusball", "Fußball"}, {"geburztag", "Geburtstag"}, {"weihnachzbaum", "Weihnachtsbaum"},
            {"schmit", "Schmied"}, {"brant", "Brand"},
            {"gros", "groß"}, {"heist", "heißt"}, {"wehrend", "während"}, {"muter", "Mutter"},
            {"fata", "Vater"}, {"gelt", "Geld"}, {"genomen", "genommen"}, {"gluck", "Glück"},
            {"hoc", "hoch"}, {"feil", "Pfeil"},
            {"garnicht", "gar nicht"}, {"ausversehen", "aus Versehen"}, {"jedenfall", "jeden Fall"},
            {"wielang", "wie lang"}, {"zumglück", "zum Glück"}, {"aufjedenfall", "auf jeden Fall"},
            {"bescheidsagen", "Bescheid sagen"}, {"inruhe", "in Ruhe"}, {"schonwieder", "schon wieder"},
            {"unteruns", "unter uns"}, {"keineahnung", "keine Ahnung"}, {"gutenacht", "gute Nacht"},
            {"vielendank", "vielen Dank"}, {"zuspät", "zu spät"}, {"nichtmehr", "nicht mehr"},
            {"ambesten", "am besten"}, {"zumbeispiel", "zum Beispiel"}, {"aufkeinenfall", "auf keinen Fall"},
            {"hastdu", "hast du"}, {"bistdu", "bist du"}, {"willstdu", "willst du"}, {"istes", "ist es"},
            {"tüs", "Tschüss"}, {"shüs", "tschüss"}, {"shüss", "tschüss"}, {"schüs", "tschüss"}, {"deusch", "deutsch"}, {"ersmal", "erstmal"}, {"smaragte", "Smaragde"}, {"wat", "was"},
            // New general elementary-school phonetic rules (vocalized r->a, schwa -en/-el, compound schp/scht, cluster t/d, -tion/-zion, ng->n)
            {"tuam", "Turm"}, {"wuast", "Wurst"}, {"duach", "durch"}, {"doaf", "Dorf"}, {"fead", "Pferd"}, {"gefa", "Gefahr"}, {"lebensgefa", "Lebensgefahr"},
            {"habn", "haben"}, {"baun", "bauen"}, {"kugl", "Kugel"},
            {"bauschtein", "Baustein"}, {"brettschpiel", "Brettspiel"},
            {"vielleich", "vielleicht"}, {"selbs", "selbst"}, {"fensa", "Fenster"},
            {"funkzion", "Funktion"}, {"stazion", "Station"}, {"finer", "Finger"}
        };
        for (String[] pair : cases) {
            List<String> sugs = engine.suggest(pair[0]).stream().map(SpellEngine.Suggestion::word).toList();
            assertTrue(sugs.stream().anyMatch(w -> w.equalsIgnoreCase(pair[1])),
                () -> "'" + pair[0] + "' expected '" + pair[1] + "', got " + sugs);
        }
    }

    @Test
    void exactCasingAndTop1Priority() {
        String[][] exactCasing = {
            {"hols", "Holz"}, {"plaz", "Platz"}, {"feur", "Feuer"}, {"blok", "Block"},
            {"fackl", "Fackel"}, {"schuhle", "Schule"}, {"froind", "Freund"},
            {"fögel", "Vögel"}, {"fögeln", "Vögeln"}, {"zait", "Zeit"}, {"ankst", "Angst"},
            {"shaufel", "Schaufel"}, {"bite", "bitte"}, {"dankke", "danke"},
            {"schnel", "schnell"}, {"habbe", "habe"}, {"fale", "falle"}, {"halde", "halte"}, {"lesse", "lese"},
            {"zusammenbaun", "zusammenbauen"}, {"kaputmachen", "kaputtmachen"},
            {"zuende", "zu Ende"}, {"erstemal", "erste Mal"}, {"jedesmal", "jedes Mal"}
        };
        for (String[] pair : exactCasing) {
            List<String> sugs = engine.suggest(pair[0]).stream().map(SpellEngine.Suggestion::word).toList();
            assertTrue(sugs.contains(pair[1]), () -> "'" + pair[0] + "' expected exact '" + pair[1] + "', got " + sugs);
        }

        assertEquals("weißt", engine.suggest("weisst").get(0).word(), "'weisst' must rank 'weißt' #1");
        assertEquals("mehr", engine.suggest("meher").get(0).word(), "'meher' must rank 'mehr' #1");

        // Consonant-skeleton vowel drops & secondary-candidate confidence guard
        List<String> tstSugs = engine.suggest("tst").stream().map(SpellEngine.Suggestion::word).toList();
        assertTrue(tstSugs.contains("Test"), () -> "'tst' must include 'Test', got " + tstSugs);
        assertFalse(tstSugs.contains("zu"), () -> "'tst' must never suggest unrelated 'zu', got " + tstSugs);
        assertTrue(engine.suggest("btt").stream().map(SpellEngine.Suggestion::word).toList().contains("Bett"));
        assertTrue(engine.suggest("brg").stream().map(SpellEngine.Suggestion::word).toList().contains("Berg"));
        assertTrue(engine.suggest("abgehot").stream().map(SpellEngine.Suggestion::word).toList().contains("abgeholt"));
        assertTrue(engine.suggest("lagerfeur").stream().map(SpellEngine.Suggestion::word).toList().contains("Lagerfeuer"));
        assertTrue(engine.suggest("letzen").stream().map(SpellEngine.Suggestion::word).toList().contains("letzten"));

        // Elementary-school "s-" for "sch-" onset reduction
        String[][] schCases = {
            {"sule", "Schule"}, {"sön", "schön"}, {"slafen", "schlafen"},
            {"snell", "schnell"}, {"sreiben", "schreiben"}, {"swert", "Schwert"}, {"snee", "Schnee"}
        };
        for (String[] pair : schCases) {
            List<String> sugs = engine.suggest(pair[0]).stream().map(SpellEngine.Suggestion::word).toList();
            assertTrue(sugs.contains(pair[1]), () -> "'" + pair[0] + "' expected '" + pair[1] + "', got " + sugs);
        }
        assertEquals("Sonne", engine.suggest("sone").get(0).word(), "'sone' must still rank 'Sonne' #1");
    }

    @Test
    void blockedSuggestionsSafetyAudit() {
        String[] riskyInputs = {
            "hodn", "goden", "busn", "aftr", "urn", "neher", "neker", "kks", "boks",
            "perma", "pornos", "pornografie", "softporno", "kondome", "bordelle",
            "suizide", "kokains", "orgasmen", "holzhoden", "hauskotze", "schulbusen", "droper", "boba"
        };
        Set<String> forbidden = Set.of(
            "hoden", "busen", "bush", "after", "urin", "neger", "negro", "koks",
            "sperma", "porno", "pornos", "pornografie", "softporno", "kondom", "kondome",
            "bordell", "bordelle", "suizid", "suizide", "kokain", "orgasmus", "orgasmen",
            "holzhoden", "hauskotze", "schulbusen", "tripper", "popper"
        );
        for (String in : riskyInputs) {
            List<String> sugs = engine.suggest(in).stream().map(s -> s.word().toLowerCase(Locale.GERMAN)).toList();
            for (String s : sugs) {
                assertFalse(forbidden.contains(s), () -> "Input '" + in + "' must never suggest '" + s + "', got " + sugs);
            }
        }
    }

    @Test
    void minecraftChatVocabAndTokenizerGuards() {
        String[] accepted = {
            "Drogerie", "Methoden", "Kotelett", "durchfallen", "haschen", "löscht", "wäscht",
            "Netheritspeer", "Netheritrüstung", "Nautiluspanzer", "Kupfergolemstatue", "Glühwürmchenbusch",
            "Eishöhlen", "Brucheis", "Seelenfels", "Soulshale", "Eiskristall", "Eiskugel", "Eisklumpen",
            "Erfrorener", "Frostbite", "Packeisziegel", "Schneeziegel", "Kalzitsäule", "Kalzitziegel", "Flurry",
            "wc", "tv", "öm", "äm", "bzw", "usw", "lapis", "enderchest",
            "farme", "farmst", "crafte", "craftet", "sneake", "sneakt", "tradet", "lootet",
            "Villagern", "Endermans", "resetten", "resettet", "porten", "ingame", "Hytale", "ChatGPT", "big", "game", "jump",
            "Bedwars", "Roblox", "Capybara", "hundi", "pferdi"
        };
        for (String w : accepted) {
            assertTrue(engine.isAccepted(w, Set.of()), () -> "Expected accepted: '" + w + "'");
        }
        assertTrue(TextTokenizer.tokenize("weißt du wann er k☠mmt ?").stream().noneMatch(t -> t.text().equals("mmt")));
        assertTrue(TextTokenizer.tokenize("ɪᴄʜ ᴋᴀɴɴ ᴏᴋ").isEmpty());
        assertTrue(TextTokenizer.tokenize("xaero-waypoint:ostern 8:O:-77:107:-1617:Internal-dim%minecraft").isEmpty());
    }

    @Test
    void twoTierFamilyFriendlyFilterAndZeroFalsePositives() {
        String[] swears = {"oh fuck bin in Lava", "wtf war das", "scheise mein Haus", "schaise", "fiken", "figgen", "kake", "der kak regen", "schit", "f4ck", "sh1t", "shity", "fuking"};
        for (String s : swears) {
            var allHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.ALL);
            assertTrue(allHit.isPresent() && allHit.get().category() == FamilyFriendlyFilter.Category.SWEAR, () -> "ALL must catch SWEAR: " + s);
            assertTrue(FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.INSULTS_ONLY).isEmpty(), () -> "INSULTS_ONLY must allow SWEAR: " + s);
        }

        String[] insults = {
            "fuck you", "fick dich", "f1ck dich", "fik dich", "figg dich", "fiiick dich", "f4ck you", "fck you",
            "arschloch", "arschloc", "ashloch", "ashloc", "arschl0ch", "arschloecher",
            "hurensohn", "hurenzon", "hurenshon", "hurrensohn", "huensohn", "hurnsohn", "hurensoehne",
            "fodze", "f0tze", "wixer", "wixxer", "w1xer", "w1chser", "schlambe", "folidiot", "volidiot",
            "misgeburt", "missgeburd", "kanacke", "b1tch", "n1gga", "h0re", "kacknoob", "gtfo", "du neger",
            "du idioooot", "du kleiner idiot", "ihr seid alle idioten", "verpisst euch", "verpiiiss dich",
            "fick deine mutter", "erhäng dich", "halt dein maul", "halts maul", "Hitlers Buch", "loesch dich", "toete dich selbst", "kys"
        };
        for (String s : insults) {
            var insHit = FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.INSULTS_ONLY);
            assertTrue(insHit.isPresent() && insHit.get().category() == FamilyFriendlyFilter.Category.INSULT, () -> "INSULTS_ONLY must catch INSULT: " + s);
            assertTrue(FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.OFF).isEmpty());
        }

        String[] benign = {
            "Fiktion", "fiktiv", "Viktor", "Viktoria", "Nuten", "Schied", "sit down",
            "barsch", "Wick", "wicks", "schlampig", "Mongolei", "Hurra", "Kaktus", "Kakao", "Maulwurf",
            "das ist nazional", "fozil", "titen", "fickle", "lass es oder ich töte dich"
        };
        for (String s : benign) {
            assertTrue(FamilyFriendlyFilter.check(s, FamilyFriendlyFilter.FilterMode.ALL).isEmpty(), () -> "Must NOT false-positive on: " + s);
        }
    }

    @Test
    void capsLockFloodContextualCliticsAndWordDiff() {
        assertEquals(
            "Ich schreibe in Großbuchstaben und baue ein Baumhaus mit Holz und TNT im Netherportal für Alex!",
            engine.restoreNaturalCasing("ICH SCHREIBE IN GROẞBUCHSTABEN UND BAUE EIN BAUMHAUS MIT HOLZ UND TNT IM NETHERPORTAL FÜR ALEX!", List.of("AlexCraft99"))
        );
        assertEquals("Du bist cool :) und nett", engine.restoreNaturalCasing("DU BIST COOL :) UND NETT", List.of()));
        assertEquals("hallo", engine.unstretchFloodedWord("hhhhhaaaaaaallllllooooooo").orElse(""));
        assertEquals("bitte", engine.unstretchFloodedWord("biiiiiiitttttteeeee").orElse(""));
        assertEquals("aaah", engine.unstretchFloodedWord("aaaaaaaaaaaaahhhhhhhhhhh").orElse(""));
        assertEquals("AAAH", engine.unstretchFloodedWord("AAAAAAAAAAAAHHHHHHHHHHH").orElse(""));
        assertEquals("sorry", engine.unstretchFloodedWord("sooooorrrryyyy").orElse(""));

        assertTrue(engine.checkMessage("ich hols kurz", List.of()).isEmpty());
        assertTrue(engine.checkMessage("bitte hols mal", List.of()).isEmpty());
        assertTrue(engine.checkMessage("komm hols ab", List.of()).isEmpty());
        assertEquals("Holz", engine.checkMessage("gib mir bitte hols", List.of()).get(0).suggestions().get(0).word());
        assertTrue(engine.checkMessage("play the bank heist today", List.of()).isEmpty());

        List<WordDiff.Segment> diff = WordDiff.diff("shule", "Schule");
        assertEquals(3, diff.size());
        assertFalse(diff.get(0).changed());
        assertEquals("S", diff.get(0).text());
        assertTrue(diff.get(1).changed());
        assertEquals("c", diff.get(1).text());
        assertFalse(diff.get(2).changed());
        assertEquals("hule", diff.get(2).text());
    }

    @Test
    void colloquialAndDialectCorrectionsInStrictMode() {
        SpellEngine.Strictness prev = engine.getStrictness();
        try {
            engine.setStrictness(SpellEngine.Strictness.STRICT);
            String[][] cases = {
                // Ultrashort dialect & everyday forms
                {"dat", "das"}, {"det", "das"}, {"dit", "das"}, {"wat", "was"},
                {"ick", "ich"}, {"icke", "ich"}, {"ik", "ich"},
                {"ham", "haben"}, {"hab", "habe"}, {"ma", "mal"}, {"nix", "nichts"}, {"un", "und"},
                {"nem", "einem"}, {"nen", "einen"}, {"ner", "einer"}, {"nh", "eine"},
                {"wär", "wäre"}, {"wärn", "wären"}, {"gehn", "gehen"}, {"schaun", "schauen"},
                // Colloquial abbreviations & clitics
                {"bissel", "bisschen"}, {"bissl", "bisschen"}, {"eigl", "eigentlich"},
                {"trz", "trotzdem"}, {"trzd", "trotzdem"}, {"tzd", "trotzdem"},
                {"iwas", "irgendwas"}, {"iwi", "irgendwie"}, {"iwie", "irgendwie"},
                {"iwo", "irgendwo"}, {"iwann", "irgendwann"}, {"iwer", "irgendwer"},
                {"garnix", "gar nichts"}, {"naja", "na ja"}, {"nagut", "na gut"},
                {"hamwa", "haben wir"}, {"simma", "sind wir"},
                {"isser", "ist er"}, {"isses", "ist es"}, {"isso", "ist so"},
                {"habs", "habe es"}, {"gehts", "geht es"}, {"gibts", "gibt es"}, {"machs", "mache es"}, {"sehs", "sehe es"}, {"funst", "funktioniert"},
                {"dus", "du es"}, {"obs", "ob es"}, {"wirs", "wir es"},
                // General "-stn" / "-ßtn" -> "<verb> du denn" & preposition+article contractions
                {"bistn", "bist du denn"}, {"hastn", "hast du denn"}, {"willstn", "willst du denn"}, {"machstn", "machst du denn"}, {"kennstn", "kennst du denn"},
                {"mitm", "mit dem"}, {"aufm", "auf dem"}, {"ausm", "aus dem"}, {"fürn", "für einen"}, {"aufn", "auf den"},
                // General "-ma" / "-mal" -> "<stem> mal" contractions
                {"gibma", "gib mal"}, {"guckma", "guck mal"}, {"kuckma", "guck mal"},
                {"kuckmal", "guck mal"}, {"kukmal", "guck mal"}, {"kokmal", "guck mal"},
                {"sagmal", "sag mal"}, {"wartmal", "warte mal"}, {"kommal", "komm mal"},
                {"machma", "mach mal"}, {"sagma", "sag mal"}, {"lassma", "lass mal"},
                {"wartma", "warte mal"}, {"zeigma", "zeig mal"}, {"nochma", "noch mal"}, {"schonma", "schon mal"},
                {"gehma", "geh mal"}, {"holma", "hol mal"}, {"fragma", "frag mal"}, {"bleibma", "bleib mal"},
                // General "-ste" / "-ßte" -> "<verb> du" contractions
                {"biste", "bist du"}, {"haste", "hast du"}, {"gehste", "gehst du"},
                {"machste", "machst du"}, {"sagste", "sagst du"}, {"kannste", "kannst du"},
                {"kommste", "kommst du"}, {"willste", "willst du"}, {"siehste", "siehst du"},
                {"brauchste", "brauchst du"}, {"denkste", "denkst du"}, {"findste", "findest du"},
                {"glaubste", "glaubst du"}, {"bekommste", "bekommst du"}, {"kriegste", "kriegst du"},
                {"weisste", "weißt du"}, {"weißte", "weißt du"}, {"guckste", "guckst du"}, {"hörste", "hörst du"}
            };
            for (String[] pair : cases) {
                assertFalse(engine.isAccepted(pair[0], Set.of()), () -> "STRICT must flag '" + pair[0] + "'");
                List<String> sugs = engine.suggest(pair[0]).stream().map(SpellEngine.Suggestion::word).toList();
                assertFalse(sugs.isEmpty(), () -> "'" + pair[0] + "' returned empty suggestions");
                assertEquals(pair[1], sugs.get(0), () -> "'" + pair[0] + "' expected Top-1 '" + pair[1] + "', got " + sugs);
            }
        } finally {
            engine.setStrictness(prev);
        }
    }

    @Test
    void contextualGrammarAndValidCompoundJoining() {
        // 1a. "du" + 2nd-person verb congruence
        String[][] ctxFixes = {
            {"wat macht du da", "machst"},
            {"du macht das gut", "machst"},
            {"du spielt minecraft", "spielst"},
            {"wo bis du", "bist"},
            {"was spiel du", "spielst"},
            {"du ist nett", "bist"},
            {"du hat recht", "hast"},
            {"hat du zeit", "hast"},
            // 1b. "seid" <-> "seit"
            {"wo seit ihr", "seid"},
            {"ihr seit cool", "seid"},
            {"seit ihr da", "seid"},
            {"ich bin seid gestern da", "seit"},
            {"seid 2 stunden", "seit"},
            {"seid zwei tagen", "seit"},
            {"ich bin seid heute hier", "seit"}
        };
        for (String[] tc : ctxFixes) {
            List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], Set.of());
            assertTrue(issues.stream().anyMatch(iss -> iss.suggestions().stream().anyMatch(s -> s.word().equalsIgnoreCase(tc[1]))),
                () -> "Context check failed for '" + tc[0] + "' expected '" + tc[1] + "', got " + issues);
        }

        // Zero false positives on valid sentences
        String[] validSentences = {
            "hast du bestellt",
            "bist du verwirrt",
            "du gut",
            "nicht du",
            "er kommt du auch",
            "das stimmt du hast recht",
            "ich warte bis du kommst",
            "Mach du das!",
            "du bis morgen",
            "seit ihr da seid macht es Spaß",
            "ich helfe ihr seit gestern",
            "ihr seid gestern gekommen",
            "Seid heute pünktlich!",
            // Valid non-compound noun/verb pairs
            "ein glas wasser",
            "ein block holz",
            "heute abend essen",
            "ein haus bauen",
            "ich brauche holz stein und eisen",
            "gut nacht",
            "viel spaß"
        };
        for (String s : validSentences) {
            List<SpellEngine.Issue> issues = engine.checkMessage(s, Set.of());
            assertTrue(issues.isEmpty(), () -> "False positive on valid sentence '" + s + "': " + issues);
        }

        // 2. Valid split-compound joining ("ein baum haus" -> "Baumhaus", "auf dem spiel platz" -> "Spielplatz")
        String[][] compoundJoins = {
            {"ein baum haus", "Baumhaus"},
            {"auf dem spiel platz", "Spielplatz"},
            {"mein diamant schwert", "Diamantschwert"},
            {"das nether portal", "Netherportal"}
        };
        for (String[] tc : compoundJoins) {
            List<SpellEngine.Issue> issues = engine.checkMessage(tc[0], Set.of());
            assertTrue(issues.stream().anyMatch(iss -> iss.joinedCompound()
                    && !iss.suggestions().isEmpty() && iss.suggestions().get(0).word().equals(tc[1])),
                () -> "Split-compound join failed for '" + tc[0] + "' expected '" + tc[1] + "', got " + issues);
        }

        // 3. Morphological "-e" -> "-en" plural ("Papageie" -> "Papageien", "Diamante" -> "Diamanten")
        String[][] plurals = {
            {"Papageie", "Papageien"},
            {"Diamante", "Diamanten"},
            {"Elefante", "Elefanten"},
            {"Pirate", "Piraten"}
        };
        for (String[] tc : plurals) {
            List<String> sugs = engine.suggest(tc[0]).stream().map(SpellEngine.Suggestion::word).toList();
            assertFalse(sugs.isEmpty(), () -> "'" + tc[0] + "' returned empty suggestions");
            assertEquals(tc[1], sugs.get(0), () -> "'" + tc[0] + "' expected Top-1 '" + tc[1] + "', got " + sugs);
        }
    }

    @Test
    void diminutiveOnlinePlayerNicknamesAcceptedSafely() {
        Set<String> expanded = TextTokenizer.expandPlayerNicknames(List.of("Archerymaister", "Toseflo", "Spieler99"));
        assertTrue(expanded.contains("archy"), () -> "Expected 'archy' in " + expanded);
        assertTrue(expanded.contains("archi"), () -> "Expected 'archi' in " + expanded);
        assertTrue(expanded.contains("archie"), () -> "Expected 'archie' in " + expanded);
        assertTrue(expanded.contains("tosy"), () -> "Expected 'tosy' in " + expanded);

        List<SpellEngine.Issue> nickIssues = engine.checkMessage("Hi Archy, kommst du gleich?", List.of("Archerymaister"));
        assertTrue(nickIssues.isEmpty(), () -> "Expected Archy to be accepted for online player Archerymaister, got " + nickIssues);

        List<SpellEngine.Issue> typoIssues = engine.checkMessage("ich spile heute mit", List.of("Spieler99"));
        assertTrue(typoIssues.stream().anyMatch(iss -> iss.typed().equals("spile")),
            () -> "Expected 'spile' to still be flagged as spelling error, got " + typoIssues);
    }

    @Test
    void quickRememberGuardrailsProtectChildrenFromSavingTypos() {
        // Real nickname / fantasy word (not close to a common German typo) MAY be quick-remembered when opt-in is enabled
        SpellEngine.Issue archyIssue = new SpellEngine.Issue(0, 5, "Archy", false, engine.suggest("Archy"));
        assertTrue(engine.canQuickRememberIssue(archyIssue),
            () -> "Expected 'Archy' to be allowed by canQuickRememberIssue, suggestions=" + archyIssue.suggestions());

        // Common spelling mistakes, overrides, context rules, compounds, space shifts & swear words MUST be blocked!
        String[] blockedTypos = {"heuser", "spilen", "fil", "gipt", "is", "halo"};
        for (String bad : blockedTypos) {
            List<SpellEngine.Issue> issues = engine.checkMessage("ich habe " + bad + " gesehen", List.of());
            SpellEngine.Issue hit = issues.stream().filter(i -> i.typed().equalsIgnoreCase(bad)).findFirst().orElse(null);
            assertNotNull(hit, () -> "Expected '" + bad + "' to be flagged");
            assertFalse(engine.canQuickRememberIssue(hit),
                () -> "Expected close typo/override '" + bad + "' to be BLOCKED from quick-remember");
        }

        // Context rule ("wo seit ihr") must be blocked
        List<SpellEngine.Issue> ctxIssues = engine.checkMessage("wo seit ihr", List.of());
        assertFalse(ctxIssues.isEmpty());
        assertFalse(engine.canQuickRememberIssue(ctxIssues.get(0)), "Context-rule issue must never be quick-remembered");

        // Space-boundary shift ("da sist") must be blocked
        List<SpellEngine.Issue> shiftIssues = engine.checkMessage("da sist gut", List.of());
        assertFalse(shiftIssues.isEmpty());
        assertFalse(engine.canQuickRememberIssue(shiftIssues.get(0)), "Space-boundary shift must never be quick-remembered");

        // Joined compound ("fer gessen") must be blocked
        List<SpellEngine.Issue> compIssues = engine.checkMessage("ich habe das fer gessen", List.of());
        assertTrue(compIssues.stream().anyMatch(SpellEngine.Issue::joinedCompound));
        SpellEngine.Issue comp = compIssues.stream().filter(SpellEngine.Issue::joinedCompound).findFirst().orElseThrow();
        assertFalse(engine.canQuickRememberIssue(comp), "Compound-join issue must never be quick-remembered");

        // Unfriendly word must be blocked
        SpellEngine.Issue swearIssue = new SpellEngine.Issue(0, 5, "Arsch", false, List.of());
        assertFalse(engine.canQuickRememberIssue(swearIssue), "Unfriendly word must never be quick-remembered");
    }
}
