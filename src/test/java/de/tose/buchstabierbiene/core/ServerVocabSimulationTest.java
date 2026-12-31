package de.tose.buchstabierbiene.core;

import com.google.gson.Gson;
import de.tose.buchstabierbiene.ServerVocabStore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deterministic multi-day simulation suite for {@link ServerVocabMemory} and {@link ServerVocabStore}.
 * Uses explicit {@code epochDay} progression (no sleeps, no wall-clock flakiness).
 */
class ServerVocabSimulationTest {
    private static SpellEngine engine;
    private static WordLists wordLists;
    private static GermanPhonetics phonetics;

    private static final long BASE_DAY = LocalDate.of(2026, 3, 1).toEpochDay();
    private static final String CLEAN_FILLER_MSG =
        "Hallo zusammen wir bauen heute ein großes Haus aus Holz und Stein am schönen Fluss";

    @BeforeAll
    static void initDictionaries() throws Exception {
        engine = new SpellEngine();
        engine.load(ServerVocabSimulationTest::openResource);
        assertTrue(engine.isReady(), "SpellEngine muss aus den gebündelten Ressourcen laden");

        wordLists = WordLists.load(ServerVocabSimulationTest::openResource);
        phonetics = new GermanPhonetics();
        phonetics.configureLists(wordLists);

        try (InputStream is = openResource("frequency/de_word_frequency.txt")) {
            assertNotNull(is, "de_word_frequency.txt muss vorhanden sein");
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                int rank = 0;
                while ((line = br.readLine()) != null && rank < 80_000) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int sep = line.indexOf(' ');
                    if (sep < 0) sep = line.indexOf('\t');
                    String raw = (sep > 0 ? line.substring(0, sep) : line).trim();
                    if (raw.length() < 2 || raw.length() > 18) continue;
                    phonetics.addWord(raw, rank++);
                }
            }
        }
        for (String term : wordLists.suggestableAllowlistTerms) {
            phonetics.addOrBoostWord(term, 14_000);
        }
    }

    private static InputStream openResource(String rel) {
        return ServerVocabSimulationTest.class.getResourceAsStream("/assets/buchstabierbiene/" + rel);
    }

    private static void observeUi(ServerVocabMemory mem, String text, long epochDay) {
        observeUi(mem, text, epochDay, Set.of());
    }

    private static void observeUi(ServerVocabMemory mem, String text, long epochDay, Set<String> treatAsUnknown) {
        mem.observeServerUiText(
            text,
            phonetics,
            lower -> !treatAsUnknown.contains(lower) && wordLists.allowlist.contains(lower),
            lower -> wordLists.forceFlag.contains(lower),
            (w, low) -> !treatAsUnknown.contains(low) && engine.isAccepted(w, Set.of()),
            engine::suggest,
            epochDay
        );
    }

    private static void observeChat(ServerVocabMemory mem, String sender, String body, long epochDay) {
        observeChat(mem, sender, body, epochDay, Set.of());
    }

    private static void observeChat(
        ServerVocabMemory mem,
        String sender,
        String body,
        long epochDay,
        Set<String> treatAsUnknown
    ) {
        mem.observePlayerChat(
            sender,
            body,
            Set.of(),
            phonetics,
            lower -> wordLists.forceFlag.contains(lower),
            (w, names) -> {
                String low = w.toLowerCase(Locale.GERMAN);
                if (mem.contains(low, epochDay)) return true;
                if (treatAsUnknown.contains(low)) return false;
                return engine.isAccepted(w, names);
            },
            engine::suggest,
            epochDay
        );
    }

    private static void warmUpTrustedSender(ServerVocabMemory mem, String sender, long epochDay) {
        // Two clean German messages (~26 valid tokens >= 3 chars -> 100% accuracy, >= 15 words)
        observeChat(mem, sender, CLEAN_FILLER_MSG, epochDay);
        observeChat(mem, sender, "Morgen gehen meine Freunde wieder zusammen in den Wald und sammeln Blumen", epochDay);
    }

    @Test
    void ferienTest21TagePauseKeineAbwertung() {
        ServerVocabMemory mem = new ServerVocabMemory();

        // Tag 1: Phantasia über Server-UI gelernt
        observeUi(mem, "Willkommen in Phantasia", BASE_DAY);
        assertTrue(mem.contains("phantasia", BASE_DAY));
        double weightDay1 = mem.effectiveWeightOf("phantasia", BASE_DAY);
        assertEquals(ServerVocabMemory.INITIAL_SERVER_UI_WEIGHT, weightDay1, 1e-9);

        // 21 Tage Ferien ohne ein einziges Spiel
        long afterHoliday = BASE_DAY + 21;
        assertEquals(weightDay1, mem.effectiveWeightOf("phantasia", afterHoliday), 1e-9,
            "Nach 21 Tagen Spielpause darf es 0 % Gewichtsverlust geben");
        assertTrue(mem.contains("phantasia", afterHoliday),
            "Nach 21 Tagen Pause muss 'phantasia' sofort wieder akzeptiert sein");

        // Selbst beim ersten Login am 22. Tag (ohne neue Chatnachrichten): noch immer 0 % Verlust
        mem.recordActivityOnEpochDay(afterHoliday);
        assertEquals(weightDay1, mem.effectiveWeightOf("phantasia", afterHoliday), 1e-9);
        assertTrue(mem.contains("phantasia", afterHoliday));
    }

    @Test
    void wochenendSpielerTest8WochenNurSamstags() {
        ServerVocabMemory mem = new ServerVocabMemory();

        // Samstag 0: Phantasia (Server-UI) und Mysteria (Chat-Konsens) gelernt
        observeUi(mem, "Welt: Phantasia", BASE_DAY);
        warmUpTrustedSender(mem, "spieler_a", BASE_DAY);
        warmUpTrustedSender(mem, "spieler_b", BASE_DAY);
        observeChat(mem, "spieler_a", "Ich gehe kurz nach Mysteria", BASE_DAY);
        observeChat(mem, "spieler_b", "Ich warte in Mysteria auf dich", BASE_DAY);

        assertTrue(mem.contains("phantasia", BASE_DAY));
        assertTrue(mem.contains("mysteria", BASE_DAY));

        // 8 Wochen lang jeden Samstag 50 Nachrichten ohne erneute Nennung der beiden Wörter
        long lastSaturday = BASE_DAY;
        for (int week = 1; week <= 8; week++) {
            lastSaturday = BASE_DAY + week * 7L;
            for (int m = 0; m < 50; m++) {
                observeChat(mem, "spieler_a", "Wir bauen heute noch ein kleines Haus", lastSaturday);
            }
        }

        // deltaDays = 8, deltaMsgs = 400 -> effectiveSteps = min(8/20, 400/1200) = 0.333
        assertTrue(mem.contains("phantasia", lastSaturday),
            "Phantasia muss 8 Wochen Wochenend-Spielen problemlos überleben");
        assertTrue(mem.effectiveWeightOf("phantasia", lastSaturday) > 1.10);
        assertTrue(mem.contains("mysteria", lastSaturday),
            "Auch ein Chat-Konsens-Wort (Startgewicht 1.0) überlebt 8 Wochenenden");
        assertTrue(mem.effectiveWeightOf("mysteria", lastSaturday) > 0.75);
    }

    @Test
    void vollerNachmittagTest1000NachrichtenAnEinemTag() {
        ServerVocabMemory mem = new ServerVocabMemory();

        observeUi(mem, "Server: Phantasia", BASE_DAY);
        double initialWeight = mem.effectiveWeightOf("phantasia", BASE_DAY);
        assertEquals(1.5, initialWeight, 1e-9);

        // 1.000 Chat-Nachrichten an exakt demselben Tag (deltaDays == 0)
        for (int i = 0; i < 1000; i++) {
            observeChat(mem, "chatter_" + (i % 10), "Hallo wir spielen heute lange zusammen", BASE_DAY);
        }

        assertEquals(1, mem.activeDays(), "Alle Nachrichten am selben Tag zählen als 1 aktiver Spieltag");
        assertEquals(1000L, mem.observedMessages());
        assertEquals(initialWeight, mem.effectiveWeightOf("phantasia", BASE_DAY), 1e-9,
            "1.000 Nachrichten an einem Tag (deltaDays == 0) dürfen 0 % Gewichtsverlust verursachen");
        assertTrue(mem.contains("phantasia", BASE_DAY));
    }

    @Test
    void eventPruningTest55AktiveTageMit60Nachrichten() {
        ServerVocabMemory mem = new ServerVocabMemory();
        Set<String> unknownEvent = Set.of("osterjagd");

        // Tag 1: Osterjagd über Server-UI gelernt (Startgewicht 1.5)
        observeUi(mem, "Event gestartet: Osterjagd", BASE_DAY, unknownEvent);
        assertTrue(mem.contains("osterjagd", BASE_DAY));
        assertFalse(mem.isSoftProtected("osterjagd", BASE_DAY));

        boolean sawSoftGuard = false;
        long lastDay = BASE_DAY;

        // 55 aktive Spieltage mit je 60 Nachrichten (= 3.300 Nachrichten) ohne Sichtung von Osterjagd
        // -> effectiveSteps = min(55/20, 3300/1200) = 2.75 -> 1.5 * 0.5^2.75 ≈ 0.223 < 0.25
        for (int d = 1; d <= 55; d++) {
            lastDay = BASE_DAY + d;
            for (int m = 0; m < 60; m++) {
                observeChat(mem, "spieler_" + (m % 5), "Wir suchen Holz und bauen eine Brücke", lastDay, unknownEvent);
            }
            if (mem.isSoftProtected("osterjagd", lastDay)) {
                sawSoftGuard = true;
                assertFalse(mem.contains("osterjagd", lastDay),
                    "Im Soft-Guard (0.25..0.50) darf contains() nicht mehr true sein");
                double w = mem.effectiveWeightOf("osterjagd", lastDay);
                assertTrue(w >= ServerVocabMemory.SOFT_GUARD_THRESHOLD && w < ServerVocabMemory.ACCEPT_THRESHOLD,
                    "Soft-Guard-Gewicht muss in [0.25, 0.50) liegen, war " + w);
            }
        }

        assertTrue(sawSoftGuard, "Osterjagd muss vor dem Pruning sauber durch den Soft-Guard-Bereich laufen");
        assertEquals(56, mem.activeDays());
        assertEquals(3300L, mem.observedMessages());
        assertTrue(mem.effectiveWeightOf("osterjagd", lastDay) < ServerVocabMemory.SOFT_GUARD_THRESHOLD,
            "Nach 55 Tagen und 3.300 Nachrichten muss Osterjagd unter 0.25 gesunken sein");

        int pruned = mem.pruneExpired(lastDay);
        assertEquals(1, pruned, "Osterjagd muss sauber gepruned werden");
        assertFalse(mem.contains("osterjagd", lastDay));
        assertFalse(mem.isSoftProtected("osterjagd", lastDay));
        assertEquals(0.0, mem.effectiveWeightOf("osterjagd", lastDay), 1e-9);
        assertTrue(mem.listTermsSnapshot(lastDay).isEmpty());
    }

    @Test
    void auffrischungsTestAusSoftGuardViaChatUndServerUi() {
        ServerVocabMemory mem = new ServerVocabMemory();
        Set<String> unknownEvents = Set.of("osterjagd");

        // Zwei Begriffe an Tag 1 lernen (Osterjagd + reiner Fantasiename Kristallia)
        observeUi(mem, "Willkommen in Osterjagd und Kristallia", BASE_DAY, unknownEvents);
        assertTrue(mem.contains("osterjagd", BASE_DAY));
        assertTrue(mem.contains("kristallia", BASE_DAY));

        // 36 aktive Tage mit je 60 Nachrichten (= 2.160 Msgs) -> beide sinken in Soft-Guard (1.5 * 0.5^1.8 ≈ 0.431)
        long day = BASE_DAY;
        for (int d = 1; d <= 36; d++) {
            day = BASE_DAY + d;
            for (int m = 0; m < 60; m++) {
                observeChat(mem, "alltag_" + (m % 4), "Heute sammeln wir Steine und bauen Türme", day, unknownEvents);
            }
        }

        assertTrue(mem.isSoftProtected("osterjagd", day), "Osterjagd muss im Soft-Guard sein");
        assertFalse(mem.contains("osterjagd", day));
        assertTrue(mem.isSoftProtected("kristallia", day), "Kristallia muss im Soft-Guard sein");
        assertFalse(mem.contains("kristallia", day));

        // Fall A: 1× von einem einzelnen vertrauenswürdigen Spieler genutzt -> sofort >= 1.0!
        warmUpTrustedSender(mem, "vertraut_1", day);
        observeChat(mem, "vertraut_1", "Kommst du heute wieder zur Osterjagd mit", day, unknownEvents);
        assertTrue(mem.contains("osterjagd", day), "Osterjagd muss nach 1× Chat-Sichtung sofort wieder akzeptiert sein");
        assertTrue(mem.effectiveWeightOf("osterjagd", day) >= 1.0,
            "Gewicht nach Auffrischung aus Soft-Guard muss >= 1.0 sein, war " + mem.effectiveWeightOf("osterjagd", day));
        assertFalse(mem.isSoftProtected("osterjagd", day));

        // Fall B: 1× in Server-UI gesehen -> sofort >= 1.0 (1.5)!
        observeUi(mem, "Portal nach Kristallia geöffnet", day, unknownEvents);
        assertTrue(mem.contains("kristallia", day), "Kristallia muss nach 1× UI-Sichtung sofort wieder akzeptiert sein");
        assertTrue(mem.effectiveWeightOf("kristallia", day) >= 1.0,
            "Gewicht nach UI-Auffrischung muss >= 1.0 sein, war " + mem.effectiveWeightOf("kristallia", day));
    }

    @Test
    void kleingeschriebenerRefreshFuerBereitsGelernteBegriffe() {
        ServerVocabMemory mem = new ServerVocabMemory();

        // Tag 1: Phantasia gelernt (displayWord = "Phantasia", Gewicht 1.5)
        observeUi(mem, "Willkommen in Phantasia", BASE_DAY);
        assertTrue(mem.contains("phantasia", BASE_DAY));

        // 20 aktive Tage × 60 Nachrichten (= 1.200 Msgs) -> Gewicht halbiert auf 0.75 (noch accepted!)
        long day = BASE_DAY;
        for (int d = 1; d <= 20; d++) {
            day = BASE_DAY + d;
            for (int m = 0; m < 60; m++) {
                observeChat(mem, "chatter_" + (m % 4), "Wir bauen heute zusammen an unserem Haus", day);
            }
        }
        double decayedAccepted = mem.effectiveWeightOf("phantasia", day);
        assertTrue(decayedAccepted >= 0.70 && decayedAccepted < 0.80,
            "Erwartetes Zerfallsgewicht ~0.75, war " + decayedAccepted);

        // Vertrauenswürdiger Spieler schreibt "phantasia" KLEIN -> muss trotzdem auffrischen (ok == true Pfad)!
        warmUpTrustedSender(mem, "lena", day);
        observeChat(mem, "lena", "ich gehe jetzt nach phantasia und baue weiter", day);
        double afterLowerRefresh = mem.effectiveWeightOf("phantasia", day);
        assertTrue(afterLowerRefresh >= 1.20,
            "Kleingeschriebene Sichtung eines akzeptierten Begriffs muss Gewicht auffrischen, war " + afterLowerRefresh);
        assertEquals("Phantasia", mem.listTermsSnapshot(day).get(0).displayWord(),
            "Großgeschriebenes displayWord 'Phantasia' muss bei kleingeschriebenem Refresh erhalten bleiben");

        // Nun weiter altern lassen bis in den Soft-Guard (36 Tage × 60 Msgs seit Refresh -> 1.25 * 0.5^1.8 ≈ 0.359)
        for (int d = 1; d <= 36; d++) {
            day++;
            for (int m = 0; m < 60; m++) {
                observeChat(mem, "chatter_" + (m % 4), "Heute sammeln wir wieder Holz und Eisen", day);
            }
        }
        assertTrue(mem.isSoftProtected("phantasia", day), "Phantasia muss im Soft-Guard sein");
        assertFalse(mem.contains("phantasia", day));

        // 1× kleingeschriebene Nutzung im Chat durch vertrauenswürdigen Spieler hebt direkt wieder auf >= 1.0!
        warmUpTrustedSender(mem, "tim", day);
        observeChat(mem, "tim", "komm mal bitte nach phantasia rüber", day);
        assertTrue(mem.contains("phantasia", day), "Kleingeschriebenes 'phantasia' muss aus Soft-Guard retten");
        assertTrue(mem.effectiveWeightOf("phantasia", day) >= 1.0);
        assertEquals("Phantasia", mem.listTermsSnapshot(day).get(0).displayWord());

        // Gegenprobe: Ein BRANDNEUES Wort, das nur kleingeschrieben vorkommt, wird weiterhin NICHT gelernt!
        observeChat(mem, "lena", "wir treffen uns in neuweltia gleich", day);
        observeChat(mem, "tim", "ja ich komme nach neuweltia rüber", day);
        assertFalse(mem.contains("neuweltia", day),
            "Erst-Aufnahme über Tier-2-Chat erfordert weiterhin strikt Großschreibung");
    }

    @Test
    void mcUndAllowlistTippfehlerWerdenAbgewiesen() {
        ServerVocabMemory mem = new ServerVocabMemory();

        String[] trusted = {"alice", "bob", "clara"};
        for (int d = 0; d < 3; d++) {
            long day = BASE_DAY + d;
            for (String s : trusted) {
                warmUpTrustedSender(mem, s, day);
                // Ausreichend fehlerfreie Nachrichten, damit die Trefferquote sicher >= 94 % bleibt
                for (int k = 0; k < 8; k++) {
                    observeChat(mem, s, CLEAN_FILLER_MSG, day);
                }
                observeChat(mem, s, "Ich brauche Reperatur und suche einen Villiger beim Ambos im Creativ", day);
                observeChat(mem, s, "Hat jemand reperatur oder einen villiger oder ambos für creativ", day);
            }
        }

        long finalDay = BASE_DAY + 2;
        for (String mcTypo : List.of("villiger", "reperatur", "creativ", "ambos")) {
            assertFalse(mem.contains(mcTypo, finalDay), "MC-Tippfehler '" + mcTypo + "' darf nicht gelernt werden");
            assertFalse(mem.isSoftProtected(mcTypo, finalDay), "MC-Tippfehler '" + mcTypo + "' darf nicht im Soft-Guard landen");
        }

        // Gegenprobe mit denselben Sendern (beweist Trefferquote >= 92 %!): Echter Servername wird sauber gelernt
        observeChat(mem, "alice", "Ich gehe kurz nach Phantasia", finalDay);
        observeChat(mem, "bob", "Warte auf mich in Phantasia", finalDay);
        assertTrue(mem.contains("phantasia", finalDay), "Echter Servername 'Phantasia' muss weiterhin gelernt werden");
    }

    @Test
    void tippfehlerSchutzTestUeberMehrereTageUndVieleNachrichten() {
        ServerVocabMemory mem = new ServerVocabMemory();

        // 3 vertrauenswürdige Spieler über 5 Tage hinweg
        String[] trusted = {"alice", "bob", "clara"};
        for (int d = 0; d < 5; d++) {
            long day = BASE_DAY + d;
            for (String s : trusted) {
                warmUpTrustedSender(mem, s, day);
                // Gute Sätze, damit Trefferquote der Spieler konstant >= 94 % bleibt
                for (int k = 0; k < 6; k++) {
                    observeChat(mem, s, CLEAN_FILLER_MSG, day);
                }
                // Mehrere Nachrichten mit typischen Kinder-Tippfehlern (auch großgeschrieben!)
                observeChat(mem, s, "Das ist vileicht gut und Vileicht kommen noch mehr", day);
                observeChat(mem, s, "Wir bauen heute viele heuser und schöne Heuser", day);
                observeChat(mem, s, "Das stimmt garnicht und Garnicht wahr", day);
            }
        }

        long finalDay = BASE_DAY + 4;
        for (String typo : List.of("vileicht", "heuser", "garnicht")) {
            assertFalse(mem.contains(typo, finalDay), "Tippfehler '" + typo + "' darf niemals akzeptiert werden");
            assertFalse(mem.isSoftProtected(typo, finalDay), "Tippfehler '" + typo + "' darf niemals im Soft-Guard landen");
        }
        assertTrue(mem.listTermsSnapshot(finalDay).isEmpty(),
            "Keine Kinder-Tippfehler dürfen im Snapshot auftauchen: " + mem.listTermsSnapshot(finalDay));
    }

    @Test
    void datenschutzReloadUndSessionSperreTest() {
        ServerVocabMemory mem = new ServerVocabMemory();

        // Lernen über Server-UI und Chat-Konsens mit identifizierbaren Spielernamen
        observeUi(mem, "Willkommen in Phantasia und Bugwort", BASE_DAY);
        warmUpTrustedSender(mem, "GeheimKind123", BASE_DAY);
        warmUpTrustedSender(mem, "PrivatFreund99", BASE_DAY);
        observeChat(mem, "GeheimKind123", "Wir treffen uns heute in Valoria", BASE_DAY);
        observeChat(mem, "PrivatFreund99", "Ich komme gleich nach Valoria", BASE_DAY);

        assertTrue(mem.contains("phantasia", BASE_DAY));
        assertTrue(mem.contains("bugwort", BASE_DAY));
        assertTrue(mem.contains("valoria", BASE_DAY));
        assertTrue(mem.hasDirtyState());

        // Export & Datenschutz-Prüfung (JSON darf KEINE Spielernamen oder Accuracy-Daten enthalten!)
        ServerVocabMemory.PersistedServerState exported = mem.exportPersistedState(BASE_DAY);
        String json = new Gson().toJson(exported);
        String jsonLower = json.toLowerCase(Locale.ROOT);

        assertTrue(json.contains("Phantasia"));
        assertTrue(json.contains("Valoria"));
        assertFalse(jsonLower.contains("geheimkind123"), "Spielernamen dürfen niemals exportiert werden");
        assertFalse(jsonLower.contains("privatfreund99"), "Spielernamen dürfen niemals exportiert werden");
        assertFalse(jsonLower.contains("accuracy"), "Accuracy-Zähler dürfen niemals exportiert werden");
        assertFalse(jsonLower.contains("votes"), "Chat-Votes dürfen niemals exportiert werden");
        assertEquals(1, exported.activeDays());
        assertTrue(exported.observedMessages() >= 6);

        // Manipulierten unerlaubten Eintrag hinzufügen -> safetyValidator muss ihn beim Import ablehnen
        exported.terms.add(new ServerVocabMemory.LearnedTerm(
            "VerbotenesWort", "verboteneswort", ServerVocabMemory.Source.CHAT_CONSENSUS, 2.0, 1, 6, BASE_DAY
        ));

        // Clear + Re-Import simuliert Neustart / Server-Reconnect
        mem.clear();
        assertFalse(mem.contains("phantasia", BASE_DAY));
        assertFalse(mem.hasDirtyState());

        mem.importPersistedState(exported, word -> !word.equals("verboteneswort"), BASE_DAY + 2);
        assertTrue(mem.contains("phantasia", BASE_DAY + 2), "Gelerntes Wort muss nach Reload aktiv bleiben");
        assertTrue(mem.contains("valoria", BASE_DAY + 2), "Chat-Konsens-Wort muss nach Reload aktiv bleiben");
        assertTrue(mem.contains("bugwort", BASE_DAY + 2));
        assertFalse(mem.contains("verboteneswort", BASE_DAY + 2), "safetyValidator muss abgelehnte Wörter verwerfen");

        // Snapshot muss nach effektivem Gewicht absteigend sortiert sein
        List<ServerVocabMemory.TermView> snapshot = mem.listTermsSnapshot(BASE_DAY + 2);
        assertEquals(3, snapshot.size());
        assertTrue(snapshot.get(0).effectiveWeight() >= snapshot.get(1).effectiveWeight());
        assertTrue(snapshot.get(1).effectiveWeight() >= snapshot.get(2).effectiveWeight());

        // Session-Sperre: manuell entferntes "bugwort" darf vom 5-Sekunden-Scoreboard-Scanner nicht wieder angelegt werden
        mem.markClean();
        assertFalse(mem.hasDirtyState());
        assertTrue(mem.removeAndBlockForSession("bugwort"));
        assertTrue(mem.hasDirtyState());
        assertFalse(mem.contains("bugwort", BASE_DAY + 2));

        // Simuliere wiederholte 5-Sekunden-Scoreboard-Scans in derselben Session
        for (int scan = 0; scan < 5; scan++) {
            observeUi(mem, "Scoreboard: Bugwort Phantasia", BASE_DAY + 2);
        }
        assertFalse(mem.contains("bugwort", BASE_DAY + 2),
            "In derselben Session gesperrtes Wort darf nicht erneut über Server-UI hinzugefügt werden");
        assertFalse(mem.isSoftProtected("bugwort", BASE_DAY + 2));
        assertTrue(mem.listTermsSnapshot(BASE_DAY + 2).stream().noneMatch(t -> t.lower().equals("bugwort")));
    }

    @Test
    void serverKeyAnonymisierungAbandonRegelUndHardCap128() {
        // 1. Anonyme Server-Schlüssel (keine Klartext-IPs / Adressen, idempotent, Port 25565 normalisiert)
        String k1 = ServerVocabStore.normalizeServerKey("play.craftopia.de:25565");
        String k2 = ServerVocabStore.normalizeServerKey("PLAY.CRAFTOPIA.DE.");
        String k3 = ServerVocabStore.normalizeServerKey("192.168.1.42:25565");
        assertEquals(k1, k2);
        assertEquals(k1, ServerVocabStore.normalizeServerKey(k1), "normalizeServerKey muss idempotent sein");
        assertNotEquals(k1, k3);
        assertTrue(k1.startsWith("srv_") && k1.length() == 20);
        assertFalse(k1.contains("craftopia"));
        assertFalse(k3.contains("192"));
        assertEquals("", ServerVocabStore.normalizeServerKey("   "));

        // 2. Langzeit-Aufräumregel für verlassene Server (> 180 Tage ohne Sichtung)
        ServerVocabMemory mem = new ServerVocabMemory();
        observeUi(mem, "Willkommen in Veldoria", BASE_DAY);
        double wDay1 = mem.effectiveWeightOf("veldoria", BASE_DAY);
        double wDay180 = mem.effectiveWeightOf("veldoria", BASE_DAY + 180);
        double wDay181 = mem.effectiveWeightOf("veldoria", BASE_DAY + 181);
        double wDay750 = mem.effectiveWeightOf("veldoria", BASE_DAY + 750);
        assertEquals(1.5, wDay1, 1e-9);
        assertEquals(wDay1, wDay180, 1e-9, "Bis inkl. 180 Tage keine Extra-Halbierung");
        assertEquals(wDay1 * 0.5, wDay181, 1e-9, "Ab > 180 Tagen extra halbieren");
        assertTrue(wDay750 < ServerVocabMemory.SOFT_GUARD_THRESHOLD);
        assertEquals(1, mem.pruneExpired(BASE_DAY + 750));

        // 3. Hartes Cap von 128 Wörtern pro Server
        ServerVocabMemory capMem = new ServerVocabMemory();
        for (int i = 0; i < 145; i++) {
            String suffix = String.format("%c%c%c", 'a' + (i / 26), 'a' + (i % 26), 'x');
            observeUi(capMem, "Zonex" + suffix, BASE_DAY + i);
        }
        assertTrue(capMem.listTermsSnapshot(BASE_DAY + 144).size() <= ServerVocabMemory.MAX_TERMS,
            "Pro Server dürfen höchstens 128 Wörter gespeichert bleiben");
        assertEquals(ServerVocabMemory.MAX_TERMS, capMem.listTermsSnapshot(BASE_DAY + 144).size());
    }
}
