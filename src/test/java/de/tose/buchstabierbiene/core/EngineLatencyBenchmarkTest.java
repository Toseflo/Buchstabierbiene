package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end processing latency benchmark suite for {@link SpellEngine} and auxiliary chat
 * pipelines ({@link FamilyFriendlyFilter}, {@link ChatTextHelpers}, {@code restoreNaturalCasing}).
 *
 * <p>Performs a 100-message JIT warmup before timing, then measures exact {@link System#nanoTime()}
 * latency distributions (p50, p95, p99, max, throughput in msg/s) cleanly separated into
 * Cold-Cache ({@link SpellEngine#clearSessionState()} before each profile) and Warm-Cache
 * (second pass) across four realistic Minecraft chat workload profiles.
 */
class EngineLatencyBenchmarkTest {
    private static SpellEngine engine;

    private static final List<String> ONLINE_PLAYERS = List.of(
        "AlexCraft99", "MilaQueen", "BenPVP", "LunaFox", "LukasHD", "TobiPlays"
    );

    private record LatencyStats(
        String label,
        int count,
        double p50Ms,
        double p95Ms,
        double p99Ms,
        double maxMs,
        double throughputMsgPerSec
    ) {}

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

    @Test
    void latencyProfilesColdAndWarmCacheBenchmark() throws IOException {
        List<String> profile1Mixed = buildProfile1MixedChat();
        List<String> profile2TypoHeavy = buildProfile2TypoHeavy(new Random(20260504L));
        List<String> profile3WorstCase = buildProfile3WorstCase();
        List<String> profile4CapsInputs = buildProfile4CapsInputs(profile1Mixed);
        List<String> profile4FloodInputs = buildProfile4FloodInputs();

        assertEquals(200, profile1Mixed.size(), "Profile 1 must contain 200 mixed chat messages");
        assertEquals(150, profile2TypoHeavy.size(), "Profile 2 must contain 150 typo-heavy messages");
        assertEquals(30, profile3WorstCase.size(), "Profile 3 must contain 30 worst-case messages");

        // 100-message JIT warmup across spellchecking + all auxiliary helpers
        int warmupSink = 0;
        for (int i = 0; i < 100; i++) {
            // Stride across clean, typo, context, and space-shift messages so JIT warms up all paths evenly
            String msg = profile1Mixed.get((i * 2) % profile1Mixed.size());
            warmupSink += engine.checkMessage(msg, ONLINE_PLAYERS).size();
            warmupSink += FamilyFriendlyFilter.check(msg, FamilyFriendlyFilter.FilterMode.ALL).isPresent() ? 1 : 0;
            warmupSink += engine.restoreNaturalCasing(profile4CapsInputs.get(i % profile4CapsInputs.size()), ONLINE_PLAYERS).length();
            String floodMsg = profile4FloodInputs.get(i % profile4FloodInputs.size());
            warmupSink += ChatTextHelpers.isCharacterFlood(floodMsg) ? 1 : 0;
            warmupSink += ChatTextHelpers.shortenCharacterFlood(floodMsg, engine).length();
        }
        assertTrue(warmupSink > 0, "Warmup must perform real work");

        List<LatencyStats> rows = new ArrayList<>();
        long blackhole = 0L;

        // ==================== Profile 1: Everyday & Minecraft Mixed Chat (200 msgs) ====================
        engine.clearSessionState();
        long[] p1ColdNanos = new long[profile1Mixed.size()];
        long p1ColdTotal = 0L;
        for (int i = 0; i < profile1Mixed.size(); i++) {
            long t0 = System.nanoTime();
            List<SpellEngine.Issue> issues = engine.checkMessage(profile1Mixed.get(i), ONLINE_PLAYERS);
            long dt = System.nanoTime() - t0;
            p1ColdNanos[i] = dt;
            p1ColdTotal += dt;
            blackhole += issues.size();
        }
        LatencyStats p1Cold = summarize("P1 Alltags-/MC-Chat (Cold)", p1ColdNanos, p1ColdTotal);
        rows.add(p1Cold);

        long[] p1WarmNanos = new long[profile1Mixed.size()];
        long p1WarmTotal = 0L;
        for (int i = 0; i < profile1Mixed.size(); i++) {
            long t0 = System.nanoTime();
            List<SpellEngine.Issue> issues = engine.checkMessage(profile1Mixed.get(i), ONLINE_PLAYERS);
            long dt = System.nanoTime() - t0;
            p1WarmNanos[i] = dt;
            p1WarmTotal += dt;
            blackhole += issues.size();
        }
        LatencyStats p1Warm = summarize("P1 Alltags-/MC-Chat (Warm)", p1WarmNanos, p1WarmTotal);
        rows.add(p1Warm);

        // ==================== Profile 2: Typo-Heavy Top-5000 Corpus (150 msgs) ====================
        engine.clearSessionState();
        long[] p2ColdNanos = new long[profile2TypoHeavy.size()];
        long p2ColdTotal = 0L;
        for (int i = 0; i < profile2TypoHeavy.size(); i++) {
            long t0 = System.nanoTime();
            List<SpellEngine.Issue> issues = engine.checkMessage(profile2TypoHeavy.get(i), ONLINE_PLAYERS);
            long dt = System.nanoTime() - t0;
            p2ColdNanos[i] = dt;
            p2ColdTotal += dt;
            blackhole += issues.size();
        }
        LatencyStats p2Cold = summarize("P2 Tippfehler-Chat (Cold)", p2ColdNanos, p2ColdTotal);
        rows.add(p2Cold);

        long[] p2WarmNanos = new long[profile2TypoHeavy.size()];
        long p2WarmTotal = 0L;
        for (int i = 0; i < profile2TypoHeavy.size(); i++) {
            long t0 = System.nanoTime();
            List<SpellEngine.Issue> issues = engine.checkMessage(profile2TypoHeavy.get(i), ONLINE_PLAYERS);
            long dt = System.nanoTime() - t0;
            p2WarmNanos[i] = dt;
            p2WarmTotal += dt;
            blackhole += issues.size();
        }
        LatencyStats p2Warm = summarize("P2 Tippfehler-Chat (Warm)", p2WarmNanos, p2WarmTotal);
        rows.add(p2Warm);

        // ==================== Profile 3: Worst-Case 18-24 Words + Hunspell Fallback (30 msgs) ====================
        engine.clearSessionState();
        long[] p3ColdNanos = new long[profile3WorstCase.size()];
        long p3ColdTotal = 0L;
        for (int i = 0; i < profile3WorstCase.size(); i++) {
            long t0 = System.nanoTime();
            List<SpellEngine.Issue> issues = engine.checkMessage(profile3WorstCase.get(i), ONLINE_PLAYERS);
            long dt = System.nanoTime() - t0;
            p3ColdNanos[i] = dt;
            p3ColdTotal += dt;
            blackhole += issues.size();
        }
        LatencyStats p3Cold = summarize("P3 Worst-Case 20+ W (Cold)", p3ColdNanos, p3ColdTotal);
        rows.add(p3Cold);

        long[] p3WarmNanos = new long[profile3WorstCase.size()];
        long p3WarmTotal = 0L;
        for (int i = 0; i < profile3WorstCase.size(); i++) {
            long t0 = System.nanoTime();
            List<SpellEngine.Issue> issues = engine.checkMessage(profile3WorstCase.get(i), ONLINE_PLAYERS);
            long dt = System.nanoTime() - t0;
            p3WarmNanos[i] = dt;
            p3WarmTotal += dt;
            blackhole += issues.size();
        }
        LatencyStats p3Warm = summarize("P3 Worst-Case 20+ W (Warm)", p3WarmNanos, p3WarmTotal);
        rows.add(p3Warm);

        // ==================== Profile 4: Auxiliary Pipeline (Filter, Casing, Flood) ====================
        engine.clearSessionState();
        int p4Count = profile1Mixed.size();
        long[] p4ColdNanos = new long[p4Count];
        long p4ColdTotal = 0L;
        for (int i = 0; i < p4Count; i++) {
            String msg = profile1Mixed.get(i);
            String capsMsg = profile4CapsInputs.get(i);
            String floodMsg = profile4FloodInputs.get(i % profile4FloodInputs.size());
            long t0 = System.nanoTime();
            boolean bad = FamilyFriendlyFilter.check(msg, FamilyFriendlyFilter.FilterMode.ALL).isPresent();
            String cased = engine.restoreNaturalCasing(capsMsg, ONLINE_PLAYERS);
            boolean flooded = ChatTextHelpers.isCharacterFlood(floodMsg);
            String shortened = flooded ? ChatTextHelpers.shortenCharacterFlood(floodMsg, engine) : floodMsg;
            long dt = System.nanoTime() - t0;
            p4ColdNanos[i] = dt;
            p4ColdTotal += dt;
            blackhole += (bad ? 1 : 0) + cased.length() + shortened.length();
        }
        LatencyStats p4Cold = summarize("P4 Filter+Helfer (Cold)", p4ColdNanos, p4ColdTotal);
        rows.add(p4Cold);

        long[] p4WarmNanos = new long[p4Count];
        long p4WarmTotal = 0L;
        for (int i = 0; i < p4Count; i++) {
            String msg = profile1Mixed.get(i);
            String capsMsg = profile4CapsInputs.get(i);
            String floodMsg = profile4FloodInputs.get(i % profile4FloodInputs.size());
            long t0 = System.nanoTime();
            boolean bad = FamilyFriendlyFilter.check(msg, FamilyFriendlyFilter.FilterMode.ALL).isPresent();
            String cased = engine.restoreNaturalCasing(capsMsg, ONLINE_PLAYERS);
            boolean flooded = ChatTextHelpers.isCharacterFlood(floodMsg);
            String shortened = flooded ? ChatTextHelpers.shortenCharacterFlood(floodMsg, engine) : floodMsg;
            long dt = System.nanoTime() - t0;
            p4WarmNanos[i] = dt;
            p4WarmTotal += dt;
            blackhole += (bad ? 1 : 0) + cased.length() + shortened.length();
        }
        LatencyStats p4Warm = summarize("P4 Filter+Helfer (Warm)", p4WarmNanos, p4WarmTotal);
        rows.add(p4Warm);

        printLatencyTable(rows);
        assertTrue(blackhole > 0L, "Benchmark blackhole must be positive");

        // ==================== CI-Safe Regression Assertions ====================
        // Cold-cache p99 reflects the ~1-2% of unlisted/multi-edit words entering Apache Lucene's
        // Hunspell FST fallback on a 512 MB test JVM (in-game AsyncSpellTracker runs 100% off the render thread).
        assertTrue(p1Cold.p50Ms < 8.0,
            () -> String.format(Locale.US, "Profil 1 (Cold) p50 %.3f ms >= 8.0 ms", p1Cold.p50Ms));
        assertTrue(p1Cold.p99Ms < 800.0,
            () -> String.format(Locale.US, "Profil 1 (Cold) p99 %.3f ms >= 800.0 ms", p1Cold.p99Ms));

        assertTrue(p1Warm.p50Ms < 5.0,
            () -> String.format(Locale.US, "Profil 1 (Warm) p50 %.3f ms >= 5.0 ms", p1Warm.p50Ms));
        assertTrue(p1Warm.p99Ms < 50.0,
            () -> String.format(Locale.US, "Profil 1 (Warm) p99 %.3f ms >= 50.0 ms", p1Warm.p99Ms));

        assertTrue(p2Warm.p50Ms < 10.0,
            () -> String.format(Locale.US, "Profil 2 (Warm) p50 %.3f ms >= 10.0 ms", p2Warm.p50Ms));
        assertTrue(p2Warm.p99Ms < 25.0,
            () -> String.format(Locale.US, "Profil 2 (Warm) p99 %.3f ms >= 25.0 ms", p2Warm.p99Ms));

        assertTrue(p3Cold.p50Ms < 100.0,
            () -> String.format(Locale.US, "Profil 3 (Worst-Case Cold) p50 %.3f ms >= 100.0 ms", p3Cold.p50Ms));
        assertTrue(p3Warm.p99Ms < 50.0,
            () -> String.format(Locale.US, "Profil 3 (Worst-Case Warm) p99 %.3f ms >= 50.0 ms", p3Warm.p99Ms));

        assertTrue(p4Cold.p99Ms < 5.0,
            () -> String.format(Locale.US, "Profil 4 (Filter & Helfer Cold) p99 %.3f ms >= 5.0 ms", p4Cold.p99Ms));
        assertTrue(p4Warm.p99Ms < 5.0,
            () -> String.format(Locale.US, "Profil 4 (Filter & Helfer Warm) p99 %.3f ms >= 5.0 ms", p4Warm.p99Ms));
    }

    // ==================== Workload Builders ====================

    /**
     * Builds 200 realistic German & Minecraft chat messages:
     * 80 clean, 60 with 1-2 typical typos, 30 context-rule triggers, 30 space-shifts.
     */
    private static List<String> buildProfile1MixedChat() {
        List<String> msgs = new ArrayList<>(200);

        String[] cleanBase = {
            "Hallo zusammen, ich baue gerade ein Baumhaus am Fluss",
            "Kann mir jemand kurz mit dem Redstone-Tor helfen?",
            "Ich komme gleich zum Spawn und bringe noch Eisen mit",
            "Wir haben eben zwölf Diamanten in der tiefen Höhle gefunden",
            "Hast du noch etwas Holz oder Steine für meine Burg?",
            "Danke Alex, das neue Dach sieht wirklich mega gut aus!",
            "Ich gehe schnell ins Lager und hole eine neue Spitzhacke",
            "Warte mal kurz bitte, ich muss eben meine Rüstung reparieren",
            "Wer will gleich zusammen eine Runde BedWars spielen?",
            "Mein kleiner Hund sitzt noch vor der Tür am Marktplatz",
            "Wir treffen uns in fünf Minuten neben dem Leuchtturm",
            "Das Portal zum Nether steht jetzt direkt hinter dem Garten",
            "Ich habe genug Brot und gebratenes Fleisch für uns alle",
            "Schau mal oben auf dem Turm, dort leuchten schon die Fackeln",
            "Mila hat heute schon den halben Wald wieder aufgeforstet",
            "Vergiss nicht deine Truhe abzuschließen, bevor es dunkel wird",
            "Oh nein, ein Creeper hat gerade meine kleine Brücke gesprengt",
            "Ich farme noch etwas Wolle für bunte Betten im Dorf",
            "Können wir morgen gemeinsam den Enderdrachen besiegen?",
            "Super gemacht Leute, die neue Farm läuft total rund!",
            "Ich brauche nur noch drei Bücher für den Zaubertisch",
            "Hier unten im Keller habe ich eine geheime Kammer gebaut",
            "Kommt alle her, am Lagerfeuer gibt es frischen Fisch",
            "Ich bin kurz afk und gleich wieder zurück im Spiel",
            "Schöne Aussicht von hier oben auf die verschneiten Berge",
            "Wer hat eigentlich die coole Achterbahn durch das Tal gebaut?",
            "Ich tausche gerne Kupfer gegen ein paar grüne Smaragde",
            "Der Händler verkauft heute seltene Setzlinge und Laternen",
            "Vorsicht vor der Lava, da vorne fehlt noch eine Mauer",
            "Bis später zusammen, ich muss jetzt erstmal Hausaufgaben machen",
            "Ich habe ein neues Pferd gezähmt und ihm einen Sattel gegeben",
            "Auf der kleinen Insel im Meer bauen wir einen Hafen",
            "Lukas hat uns eine Schatzkarte aus dem Schiffswrack mitgebracht",
            "Das Gewitter ist endlich vorbei, die Sonne kommt wieder raus",
            "Ich pflanze am Feld noch Weizen, Möhren und Kartoffeln an",
            "Kannst du mir bitte kurz deine Koordinaten im Chat schreiben?",
            "Die Eisengolems beschützen unser Dorf jede Nacht zuverlässig",
            "Ich probiere gerade einen neuen Parkour über den Wolken aus",
            "Alles klar, ich bringe Schaufeln und Eimer mit zur Baustelle",
            "Gute Nacht an alle, wir sehen uns morgen nach der Schule!"
        };
        for (int i = 0; i < 80; i++) {
            String base = cleanBase[i % cleanBase.length];
            msgs.add(i < cleanBase.length ? base : "/g " + base);
        }

        String[] typoBase = {
            "Ich brauhce noch fil Holz für mein neus Haus",
            "Kanst du mir kutz bei der Redstone Maschiene helfen?",
            "Wir habn gesteren einen riesigen Schaz in der Höle gefunden",
            "Ich kom gliech zum Spawn und bringe Eissen mit",
            "Mein kliner Hunt wartet noch vor dem Dorfplatz",
            "Warte bite einen Momment, ich suche meine Schpitzhacke",
            "Hast du vieleicht noch ein paar Fakeln für den Keler?",
            "Der Kriper hat gerade meine schöhne Brüke kaput gemacht",
            "Ich wil heute endlich eine große Burk aus Schtein bauen",
            "Wir gehen zusamen in den Walt und sameln Beeren",
            "Ich habe leider kain Brot mer in meiner Kiste",
            "Kann jemannd mir sagen wo das Neterportal ist?",
            "Mein Ferdt ist weggelaufen als es dunckel wurde",
            "Ich muß noch scnell meine Rüstug verzaubern gehen",
            "Schau mal hir oben auf dem hoen Turm brent Feuer",
            "Das wahr eine echt lustige Runde mitt euch allen",
            "Ich suhce noch Diamabten tief unten bei der Lafa",
            "Wir trefen uns morge nach der Shule wieder hier",
            "Danke für die Hife, das Dach sit jetzt super aus",
            "Ich kan dir gerne meine alte Shaufel leihen",
            "Hast du schohn den neuen Hänndler am Markt gesehen?",
            "Ich baue gerade einen geheimen Gank unter dem Gartn",
            "Die Monnster komen immer raus wenn es regnet",
            "Ich habe vergesen wie man einen Kompas craftet",
            "Wolen wir glich noch eine kleien Insel erkunden?",
            "Mein Rucksak ist vol mit Kupfer und Kolen",
            "Komm schmell her, ich habe einen Tempell entdeckt!",
            "Ich glabe ich habe mich in der Mine verlaufen",
            "Wir braucen mehr Wole für das große Buntglas Dach",
            "Gute Naht zusammen, bis morge im Chat!"
        };
        for (int i = 0; i < 60; i++) {
            String base = typoBase[i % typoBase.length];
            msgs.add(i < typoBase.length ? base : "Hey Alex, " + base);
        }

        String[] contextBase = {
            "Ihr seit heute wirklich ein super Team beim Bauen",
            "Ich bin fast tod wegen der vielen Monster in der Höhle",
            "Ich komme morgen wider auf den Server zum Spielen",
            "Wir schwimmen im mehr und suchen nach alten Wracks",
            "Wen du Zeit hast, komm gerne zu meiner Baustelle",
            "Ich glaube das wir das zusammen locker schaffen",
            "Er ist gerade einen goldenen Apfel vor dem Kampf",
            "Ich wahr gestern den ganzen Nachmittag am Bauen",
            "Das haus gefält mir echt gut, es ist zu fiel Holz",
            "Gib in bitte kurz das Schwert aus der Truhe",
            "Ich spiele mit im eine neue Runde am Spawn",
            "Seit ihr alle bereit für den großen Ausflug?",
            "Wir ist gleich fertig mit dem neuen Turm",
            "Du hat wirklich viele Diamanten gesammelt heute",
            "Ich bin wider da, hat jemand Holz für mich?"
        };
        for (int i = 0; i < 30; i++) {
            String base = contextBase[i % contextBase.length];
            msgs.add(i < contextBase.length ? base : base + "!");
        }

        String[] spaceShiftBase = {
            "da sist mein neues Haus am See",
            "ic hbin gleich wieder am Spawn",
            "wirge hen jetzt zusammen in die Mine",
            "ichha be noch genug Brot für alle",
            "kom mmal kurz zu meinem Turm rüber",
            "kanns tdu mir kurz etwas Eisen geben?",
            "ichba ue gerade eine lange Brücke",
            "wobis tdu eigentlich gerade unterwegs?",
            "daswa r eben ganz schön knapp im Kampf",
            "ichko mme in zwei Minuten zum Markt",
            "hastd u noch ein paar Fackeln übrig?",
            "wirma chen heute den Garten schön bunt",
            "danke dir fü rdie tolle Hilfe heute",
            "ic hsuche noch eine tiefe Höhle unten",
            "erha t schon zwanzig Smaragde getauscht"
        };
        for (int i = 0; i < 30; i++) {
            String base = spaceShiftBase[i % spaceShiftBase.length];
            msgs.add(i < spaceShiftBase.length ? base : "Hey, " + base);
        }

        return msgs;
    }

    /**
     * Builds 150 typo-heavy sentences deterministically from the top 5,000 German frequency words.
     */
    private static List<String> buildProfile2TypoHeavy(Random rng) throws IOException {
        List<String> raw = SharedTestEngine.loadFrequencyWords(5_000);
        List<String> pool = new ArrayList<>(raw.size());
        for (String w : raw) {
            if (w.length() >= 4 && w.length() <= 12 && isLowerGermanAlpha(w)) {
                pool.add(w);
            }
        }
        assertTrue(pool.size() >= 2_000, "Expected at least 2000 clean words from top 5000");

        List<String> sentences = new ArrayList<>(150);
        for (int s = 0; s < 150; s++) {
            int wordCount = 6 + rng.nextInt(4); // 6-9 words
            int typosToInject = 2 + rng.nextInt(2); // 2-3 typos per sentence
            Set<Integer> typoPositions = new HashSet<>();
            while (typoPositions.size() < typosToInject) {
                typoPositions.add(rng.nextInt(wordCount));
            }
            StringBuilder sb = new StringBuilder(64);
            for (int wIdx = 0; wIdx < wordCount; wIdx++) {
                if (wIdx > 0) sb.append(' ');
                String word = pool.get(rng.nextInt(pool.size()));
                if (typoPositions.contains(wIdx)) {
                    word = mutateWord(word, rng);
                }
                if (wIdx == 0) {
                    word = Character.toUpperCase(word.charAt(0)) + word.substring(1);
                }
                sb.append(word);
            }
            sentences.add(sb.toString());
        }
        return sentences;
    }

    /**
     * Builds 30 worst-case 18-24 word sentences containing 5-6 heavy typos and unknown fantasy
     * names that intentionally trigger Hunspell fallback paths.
     */
    private static List<String> buildProfile3WorstCase() {
        String[] fantasyNames = {
            "Zyrkoth", "Xelvarion", "Qorvath", "Brakzul", "Vexoria", "Thaldrim",
            "Kragmoth", "Nyxarion", "Dravok", "Mylthra", "Sylvarok", "Ghorvex",
            "Tralion", "Krythos", "Vornak", "Zeldris", "Braxion", "Quorim",
            "Faldorix", "Morvath", "Kaelthox", "Zorvath", "Vyrkane", "Xyloth",
            "Draxul", "Belythor", "Noxarim", "Quilvox", "Trazmok", "Vorlath"
        };
        String[] heavyTypos = {
            "Kastelbauwrks", "Spizhakkengrif", "Dyamantrüstng", "Redstohnemaschne",
            "Netherportlram", "Schazkistenraum", "Drachenkmpfplaz", "Zauberbuchtisch",
            "Eisenfarmkonstrukt", "Holzfällerhüte", "Werkbankecke", "Fakelbeleuchtng",
            "Bogenverzaubrung", "Brükenpfeilerbau", "Wasserfallhöhle", "Lagerfeurstelle",
            "Dorfbewohnhaus", "Smaragdhändlr", "Schneeballschlcht", "Wolkenparkurweg"
        };
        String[] templates = {
            "Gestern sind wir mit %s und %s weit durch das dunkle Tal gewandert um %s sowie %s neben %s und %s fertig zu bauen",
            "Heute nach der Schule wollten %s und %s sofort %s überprüfen aber vorher mussten wir noch %s und %s sowie %s im Lager reparieren",
            "Wenn morgen früh alle Freunde inklusive %s und %s online kommen dann starten wir direkt mit %s und %s hinter %s neben %s im Gebirge"
        };

        List<String> out = new ArrayList<>(30);
        for (int i = 0; i < 30; i++) {
            String f1 = fantasyNames[i % fantasyNames.length];
            String f2 = fantasyNames[(i * 7 + 3) % fantasyNames.length];
            String t1 = heavyTypos[(i * 3) % heavyTypos.length];
            String t2 = heavyTypos[(i * 3 + 1) % heavyTypos.length];
            String t3 = heavyTypos[(i * 3 + 2) % heavyTypos.length];
            String t4 = heavyTypos[(i * 5 + 4) % heavyTypos.length];
            String sentence = String.format(Locale.ROOT, templates[i % templates.length], f1, f2, t1, t2, t3, t4);
            int words = sentence.split("\\s+").length;
            assertTrue(words >= 18 && words <= 26, "Worst-case sentence must have 18-26 words, got " + words);
            out.add(sentence);
        }
        return out;
    }

    private static List<String> buildProfile4CapsInputs(List<String> baseMessages) {
        List<String> out = new ArrayList<>(baseMessages.size());
        for (String msg : baseMessages) {
            out.add(msg.toUpperCase(Locale.GERMAN));
        }
        return out;
    }

    private static List<String> buildProfile4FloodInputs() {
        return List.of(
            "Hhhhhhaaaaaaallllllooooooo zusammen!",
            "Biiiiiiitttttteeeee komm schnell zum Spawn!",
            "Kooooommmmm mal her zu meinem Baumhaus!",
            "Neeeeeeiiiiiiinnnnn ein Creeper ist im Garten!",
            "Waaaaaarteeeeeee kurz auf mich bitte!",
            "Sooooorrrryyyy das war echt keine Absicht!",
            "Ich bin gleich da und bringe 1000000 Steine mit...",
            "Schau mal hier https://example.com/aaaaaaaaa vorbei",
            "Daaaaankeeeee für das coole Diamantschwert!",
            "Jaaaaaaaaaaaa wir haben die Runde gewonnen!!!"
        );
    }

    private static String mutateWord(String word, Random rng) {
        int len = word.length();
        int op = rng.nextInt(4);
        if (op == 0 && len >= 4) {
            // Adjacent transposition
            int idx = rng.nextInt(len - 1);
            char a = word.charAt(idx);
            char b = word.charAt(idx + 1);
            if (a != b) {
                return word.substring(0, idx) + b + a + word.substring(idx + 2);
            }
        }
        if (op == 1 && len >= 5) {
            // Delete 1 interior char
            int idx = 1 + rng.nextInt(len - 2);
            return word.substring(0, idx) + word.substring(idx + 1);
        }
        if (op == 2) {
            // Substitute 1 letter with a QWERTZ neighbor
            String alphabet = "abcdefghijklmnopqrstuvwxyzäöü";
            int idx = rng.nextInt(len);
            char orig = word.charAt(idx);
            for (int k = 0; k < alphabet.length(); k++) {
                char cand = alphabet.charAt((k + rng.nextInt(alphabet.length())) % alphabet.length());
                if (cand != orig && GermanPhonetics.isQwertzNeighbor(cand, orig)) {
                    return word.substring(0, idx) + cand + word.substring(idx + 1);
                }
            }
        }
        // Fallback: duplicate a vowel/consonant or swap with phonetic cousin
        int idx = 1 + rng.nextInt(len - 1);
        char ch = word.charAt(idx);
        char rep = switch (ch) {
            case 't' -> 'd';
            case 'd' -> 't';
            case 'f' -> 'v';
            case 'v' -> 'f';
            case 'b' -> 'p';
            case 'p' -> 'b';
            case 'g' -> 'k';
            case 'k' -> 'g';
            default -> (ch == 'a') ? 'e' : 'a';
        };
        return word.substring(0, idx) + rep + word.substring(idx + 1);
    }

    private static boolean isLowerGermanAlpha(String w) {
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || c == 'ä' || c == 'ö' || c == 'ü' || c == 'ß';
            if (!ok) return false;
        }
        return true;
    }

    private static LatencyStats summarize(String label, long[] rawNanos, long totalNanos) {
        long[] sorted = Arrays.copyOf(rawNanos, rawNanos.length);
        Arrays.sort(sorted);
        double p50 = percentileMs(sorted, 50.0);
        double p95 = percentileMs(sorted, 95.0);
        double p99 = percentileMs(sorted, 99.0);
        double max = sorted[sorted.length - 1] / 1_000_000.0;
        double seconds = Math.max(totalNanos, 1L) / 1_000_000_000.0;
        double throughput = sorted.length / seconds;
        return new LatencyStats(label, sorted.length, p50, p95, p99, max, throughput);
    }

    private static double percentileMs(long[] sortedNanos, double percentile) {
        int idx = (int) Math.ceil((percentile / 100.0) * sortedNanos.length) - 1;
        idx = Math.max(0, Math.min(sortedNanos.length - 1, idx));
        return sortedNanos[idx] / 1_000_000.0;
    }

    private static void printLatencyTable(List<LatencyStats> rows) {
        String sep = "+------------------------------+-------+----------+----------+----------+----------+------------+";
        System.out.println();
        System.out.println("=== BUCHSTABIERBIENE ENGINE LATENCY BENCHMARK (nach 100 Warmup-Nachrichten) ===");
        System.out.println(sep);
        System.out.printf(Locale.US, "| %-28s | %5s | %8s | %8s | %8s | %8s | %10s |%n",
            "Profil", "Msgs", "p50 (ms)", "p95 (ms)", "p99 (ms)", "Max (ms)", "Msg / sek");
        System.out.println(sep);
        for (LatencyStats s : rows) {
            System.out.printf(Locale.US, "| %-28s | %5d | %8.3f | %8.3f | %8.3f | %8.3f | %10.1f |%n",
                s.label, s.count, s.p50Ms, s.p95Ms, s.p99Ms, s.maxMs, s.throughputMsgPerSec);
        }
        System.out.println(sep);
    }
}
