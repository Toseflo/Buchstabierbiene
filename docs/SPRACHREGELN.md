# Sprachregeln & Phonetik-Architektur im Detail

Technische Referenz für Entwickler: **welche Sprach- und Phonetik-Regeln an welcher Stelle im Code greifen**, welche Schwellenwerte gelten und wie Fehlkorrekturen (*False Positives*) verhindert werden.

*(Für einen schnellen 2-Minuten-Überblick siehe **[WIE_DIE_BIENE_DENKT.md](WIE_DIE_BIENE_DENKT.md)**.)*

> **Empirische Basis & Benchmarks:** Sämtliche unten dokumentierten Regeln, Lautgewichte und Frequenzschwellen wurden nicht theoretisch geschätzt, sondern an einem Korpus von **70.628 echten deutschen Minecraft-Chatnachrichten (3 Monate)** entwickelt und gegen 4 unabhängige Test-Suiten verifiziert: **2.445 ungesehene Blind-Wörter** über 10 Fehlerkategorien (**95,8 % Top-1 / 98,2 % Top-3**, Doppelfehler **86,4 %**, 0 Overrides), **223 Minecraft- & Chat-Begriffe** (**100,0 %** akzeptiert), **100 Phantasie-/Weltennamen** (**83,0 %** Ruhequote ohne Rate-Popup) sowie **0 Fehlalarme** des Freundlichkeits-Filters auf allen 70.628 Nachrichten.

---

## 1. Zentrale Wortlisten (`assets/buchstabierbiene/lists/`)

Alle sprachlichen Algorithmen liegen frei von hardcodierten Wortwänden in `src/client/java/de/tose/buchstabierbiene/core/`. Sämtliche kuratierten Listen werden beim Start über `WordLists.java` geladen:

| Datei unter `lists/` | Einträge | Zweck & Abgrenzung zu allgemeinen Regeln |
| :--- | :---: | :--- |
| `allowlist.txt` | 590 | Chat-Grüße, Jugend-/Gaming-Wörter (`gg`, `afk`, `cringe`), erlaubte kurze 3–4-Buchstaben-Englischwörter (`nice`, `mace`, `raid`) sowie Minecraft-Begriffe. **Besonderheit:** Großgeschriebene Nomen `>= 5` Buchstaben (`Nether`, `Redstone`, `Parkour`, `Axolotl`, `Obsidian` …) landen zusätzlich in `suggestableAllowlistTerms` (Rang `14.000` im Phonetik-Index + Erstglied für Hybrid-Komposita). |
| `kids_overrides.txt` | 39 | Minimaler Kern echter Spezialfälle: 1) ultrakurze 2–3-Buchstaben- & Dialektformen (`is → ist`, `nd → nicht, und`, `fil → viel`), bei denen sonst hochfrequente Nachbarn (`will`, `See`, `Zeit`) gewinnen würden, 2) extreme Wortverzerrungen mit Edit-Distanz `> 2` (`insoldi → Entschuldigung`, `gesänk → Geschenk`), 3) kurze englische/veraltete *False Friends* (`halo → Hallo`, `file → viele`, `felt → fehlt, fällt`, `said → seid, seit`). |
| `colloquial_modes.txt` | 72 | Steuert die 3 Strenge-Stufen (`[relaxed_only]`: 12, `[strict_disallowed]`: 43), erzwingt Markierung trotz `de_DE.dic`-Treffer (`[force_flag]`: 13, z. B. `halo`, `file`, `stelen`, `hols`) und löst die **4 echten Nomen/Verb-Homographen** auf, bei denen auch das Verb hochfrequent ist (`[prefer_capitalized]`: `freund`, `diamanten`, `bescheid`, `wolle`). |
| `blocked_suggestions.txt` | 61 | Jugendschutz-Sperrliste für Vorschläge (Alkohol-/Drogen-/Erwachsenenbegriffe + obskures Hunspell-Rauschen). |
| `unfriendly_filter.txt` | 92 | Wortgrenzen-geschützte Muster (`[exact]`, `[prefixes]`, `[phrases]`) für `FamilyFriendlyFilter.java` (inkl. 1- und 2-Zeichen-Kollaps bei Dehnungen wie `scheisssse`) — 0 Fehlalarme bei *Kakao*, *Kaktus* oder *wahrscheinlich*. |

---

## 2. Stufe 1: Tokenisierung, Befehle & Dehnung (`TextTokenizer.java`)

<p align="center">
  <img src="screenshots/flowchart_pruefung.svg" alt="Akzeptanz-Kaskade" width="840"/>
</p>

1. **Chat-Befehle vs. Gameplay-Befehle (`extractChatBodyStart`):**
   - Normale Slash-Befehle (`/gamemode`, `/plot home`, `/tp`) geben `-1` zurück und werden komplett ignoriert.
   - Bekannte Chat-Kanäle (`/g`, `/l`, `/s`, `/sc`, `/tc`, `/pc`, `/ac`, `/staff`, `/tm`, `/teammsg`, `/say`, `/r`, `/reply`, `/me`) sowie Zielspieler-Befehle (`/msg <Name> ...`, `/tell`, `/w`, `/whisper`) werden bis zum eigentlichen Nachrichtentext übersprungen.
   - Zusätzlich scannt `ServerContextScanner.java` asynchron den Brigadier-Command-Tree nach Befehlen mit `MessageArgument` oder `GREEDY_PHRASE` (ohne Literal-Unterbefehle) und registriert Server-Chatkanäle dynamisch.
2. **Token-Filter (`tokenize`):**
   - Überspringt URLs, Inline-Befehle im Satz (`"nutz /plot"`), Einzelbuchstaben, Zahlen/Koordinaten/Spielernamen mit Ziffern (`Alex99`), Nicht-Latein-Schriften, kurze Großbuchstaben-Kürzel `<= 4` Zeichen (`AFK`, `PVP`, `TNT`, während geschriene Fehler wie `HESLIG` geprüft werden) sowie Lacher (`haha`, `hehe`, `jajaja`, `lolll`, `xDDD`).
3. **Asymmetrische Buchstabendehnung (`unstretchCandidates` & `isStretchedRun`):**
   - Chat-Betonungen wie `sooooo`, `bittee`, `dankee`, `neiin`, `guute`, `neinnn` werden entdehnt.
   - **Schutzregel gegen Dehnungsfehler:** Doppeltes `aa`, `ee`, `oo` **im Wortinneren** gilt erst ab **3+** gleichen Vokalen als Chat-Dehnung (`run >= 3`), damit echte Rechtschreibfehler wie `Schaaf`, `geehn` oder `Spieelr` **nicht** versehentlich zu `Schaf`/`gehen` entdehnt werden. Konsonanten im Wortinneren gelten erst ab `run >= 4` als Dehnung (fängt `immmer` ab).
   - **Kein Bypass von Sperrlisten (`SpellEngine.isAccepted`):** Entdehnte Kandidaten werden nur akzeptiert, wenn sie weder in `[force_flag]` (`"haloo"` ≠ `"halo"`) noch im Modus `Streng` in `[strict_disallowed]` (`"achsooo"`) stehen.

---

## 3. Stufe 2: Akzeptanz-Kaskade & Grammatikregeln (`SpellEngine.java`)

Reihenfolge in `isAccepted(word, playerNames)`:
1. **Dynamischer Spieler-Check (außerhalb von `correctCache`):** Online-Spielernamen + abgeleitete Rufnamen (`AlexCraft99 → alex`), Genitiv-`-s` (`Milas`, `Alexs`), `NicknameMemory` sowie gedehnte Spielernamen (`Aleeex`).
2. **Lokale & Server-Wörter:** `woerter.txt` (`customWords`), `server_words.txt` (`resourcePackWords`) und `ServerVocabMemory`.
3. **Strenge-Stufen & Force-Flag:**
   - `Locker`: akzeptiert zusätzlich `[relaxed_only]` (`is`, `nich`, `net`, `ned`, `nd`, `schaun`, `gesehn` …).
   - `Streng`: lehnt `[strict_disallowed]` (`hab`, `gibts`, `gehts`, `kannste`, `naja`, `achso`, `nix`, `nen` …) aktiv ab.
   - `[force_flag]` (`halo`, `file`, `stelen`, `stak`, `hols`, `kom`, `wiso`, `fer`, `get`, `bet`, `sat`, `sin`) wird immer markiert.
   - `Locker` & `Normal`: akzeptieren `[strict_disallowed]`, `allowlist` und `domainTerms` (Minecraft-Registry-IDs).
4. **Wörterbuch- & Morphologie-Prüfung (`isCorrectInDictionaries`, gecacht in `correctCache`):**
   - **Exakter `de_DE.dic`-Treffer** (Original, kleingeschrieben oder großgeschrieben).
   - **Allgemeine `ss`↔`ß`-Weiche (`hasGermanEszettCounterpart`):** Ergibt bei einem nicht in `de_DE.dic` gültigen Wort die Ersetzung `ss → ß` ein gültiges deutsches Wort (`groß`, `großes`, `weiß`, `Straße`), liefert die Methode sofort `return swissGerman;`. Dadurch verdecken im Standarddeutsch weder `-s`-Klitika (`weiss`) noch Englisch (`gross`) ein fehlendes `ß`; im Schweizer-Deutsch-Modus werden alle `ss`-Formen akzeptiert (und Vorschläge in `suggest()` ebenfalls auf `ss` konvertiert).
   - **Apostroph-Kontraktionen:** `geht's`, `hab's`, `wie's`, `mach's`, Schweizer `heisst's` (über `spellDe`).
   - **Kurzpräfixe (nicht in `Streng`):** `raus-`, `rein-`, `runter-`, `rauf-`, `rüber-`, `rum-` → `heraus-`/`herein-`.
   - **Produktive `mit-` + Simplex-Verben:** `mitsuchen`, `mitgraben`, `mitsammeln`, `mitfarmen`.
   - **Allgemeine Hybrid-Komposita (`7..24` Zeichen):** Akzeptiert `Netherportal`, `Enderdrache`, `Diaschwert`, `Diarüstung`, `Creeperfarm`, `Redstoneblock`, sobald das Erstglied in `isHybridCompoundHead` steht und das Zweitglied (`>= 4` Zeichen) in `de_DE.dic` einen Großbuchstaben-Nomenstamm (`hasUppercaseNounRoot`) besitzt.
   - **1.-Person-/Imperativ-Verb ohne `-e` (nicht in `Streng`):** `freu`, `bekomm`, `vergess` + `ess`, `geb`, `les`, `seh`.
   - **Verb-Klitika:** `-s` (`machs`, `verstehs` — `Locker` & `Normal`, mit Override-Guard) sowie `-ste` (`willste`, `brauchste` — nur `Locker`).
   - **Englisch-Schutz (`en_US.dic`):** Ohne Kontext nur ab **`>= 5` Buchstaben** (oder mit Apostroph `I'm`, `don't`). Kurze 2–4-Buchstaben-Englischwörter (`dine`, `bite`, `ale`, `jab`) sind außerhalb von `allowlist.txt` nur erlaubt, wenn `isEnglishWordInEnglishContext` einen echten englischen Phrasen-/Satzkontext nachweist (`"Sea of Thieves"`, `"want to dine"`, `"that is so gross"`).

---

## 4. Stufe 3: Automatische Nomen-Großschreibung (`isDenominalNounHomograph`)

Da `de_word_frequency.txt` komplett kleingeschrieben ist und hunderte Nomen (`holz`, `platz`, `feuer`, `block`, `fackel`, `schule`, `vögel`) in `de_DE.dic` zufällig mit seltenen denominalen Verb-Imperativen (*holzen*, *fackeln*, *schulen*) zusammenfallen, erkennt `SpellEngine.java` Nomen beim Index-Aufbau automatisch:

1. **O(1)-Vorfilter:** Kein `-en`-Ende und keine kleingeschriebene Adjektiv-Dativform auf `-em` (`schnell → schnellem`).
2. **Wurzel-Check (`deHunspell.getRoots`):** `lower` ist kein eigenes kleingeschriebenes Lemma (`!lowRoots.contains(lower)`), alle Wurzeln von `lower` sind kleingeschriebene Verben (`-en/-eln/-ern`), und `capitalize(lower)` besitzt einen Großbuchstaben-Nomenstamm.
3. **3.-Person-Singular-Frequenzprobe (`best3sgRank` & `estimateTrueVerbRank`):** Um nicht durch feminine Nomenplurale getäuscht zu werden (`die Fackeln` / `die Schulen` haben dieselbe Kleinschreibung wie der Verb-Infinitiv!), wird bei Nomen-Kollision die Verbfrequenz über die **3. Person Singular** gemessen — inklusive starker Vokalwechsel (`fällt`, `hält`, `läuft`, `gibt`, `liest`, `sieht`, `isst`, `hilft`). Nur wenn das Verb selten ist (`> Math.max(16_000, nounRank * 1.4)`), wird auf Großschreibung promoviert (`Holz`, `Fackel`, `Schule`, `Vögel` groß; `falle`, `halte`, `lese`, `bitte`, `danke` sicher klein).

---

## 5. Stufe 4: Phonetik, Splitter, Komposita & Scoring (`suggest`)

<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Vorschlags-Engine" width="840"/>
</p>

1. **Grundschul-Phonetik (`GermanPhonetics.java`):**
   - `grundschulKey`: faltet `-ig`(+Flexion)`→iX`, Endung `-er→-a`, `sch/ch/sh→X`, `th/dt→t`, `ck→k`, `tz/ts/ß/z→s`, `pf/ph/v/w→f`, `qu→kf`, `äu/eu→O`, `ei/ai→A`, `ie/y→i`, `ou→u`, `ä→e`, `ö→o`, `ü→u`, `b→p`, `d→t`, `g/c→k`, entfernt stummes `h` nach Vokal/Diphthong und kollabiert Doppelbuchstaben.
   - Symmetrische Nachbarn für fehlendes `h` nach `c` (`sacen → Sachen`) und fehlendes `c` vor postvokalischem `h` (`mahe → mache`, `noh → noch`).
   - 4 Suchstufen: 1) exakter `grundschulKey`-Bucket (Top 80k + MC-Nomen), 2) `cologneCode`-Bucket, 3) 1-Delete-SymSpell-Index (Top 30k, `potal → Portal`), 4) Top-16k-Scan mit 1-Zyklus-Buchstabenanker für QWERTZ-Verklicker auf Nomen (`frnster → Fenster` in `< 0,5 ms`).
2. **Grammatischer Getrennt-Splitter (`trySplitMergedWords`):**
   - Trennt 2- und 3-Wort-Phrasen (`garnicht → gar nicht`, `ausversehen → aus Versehen`, `zumglück → zum Glück`, `aufjedenfall → auf jeden Fall`, `bescheidsagen → Bescheid sagen`).
   - **4 Schutzregeln:** 1) niemals Nomen+Nomen (*Deppenleerzeichen*-Schutz: `Kohleblock`), 2) niemals trennbares Präfix + Simplex-Verb (`mitsuchen`, `mitsammeln`, `hinbauen`), 3) vor Nomen nur Präposition/Determinierer oder flektiertes Adjektiv auf `-e/-en/-er/-es/-em` (blockiert `rotwolle`), 4) zwingende Großschreibung nach `zum/zur/im/beim/vom/fürs/ans/ins/ums` sowie bei untrennbaren Nominalisierungen (`aus Versehen`).
3. **Kompositum-Reparatur (`trySplitCompoundCorrection`):**
   - Korrigiert die fehlerhafte Hälfte von `8..24` Zeichen langen Komposita über den O(1)-Phonetik-Index (`allowLinearScan = false`, inkl. Fugen-`-s/-n` und `isHybridCompoundHead`: `diamantspizhacke → Diamantspitzhacke`, `netherpotal → Netherportal`).
4. **Fast-Path, Scoring & Abstention:**
   - Liegt bereits ein Split-, Kompositum- oder starker Phonetik-Treffer (`samePKey && dist <= 0.90` bzw. `dist <= 0.80` bei `Rang < 25.000`) vor, wird Hunspells FST-Fallback übersprungen.
   - `score = dist + phoneticBonus + freqPen`; `isConfidentSuggestion` hält **83 %** unbekannter Phantasienamen (`Valoria`, `Sternenpfad`) komplett ruhig (`[]`).

---

## 6. Stufe 5: Dynamisches Lernen & Visuelles Bienen-Heft

- **`NicknameMemory.java` & `ServerVocabMemory.java`:** Lernen Spitznamen (ab 2 Gruß-Beobachtungen persistent, geschützt durch Phonetik-/Frequenz-Veto gegen `hi frund`) und Server-Begriffe (Tier 1 aus Scoreboard/Befehlen, Tier 2 ab 2 Sendern mit `>= 92 %` Genauigkeit & Großschreibung, rein im RAM).
- **`WordDiff.java` & `BienenHeftScreen.java` (Visuelles Wortbild ohne Regel-Jargon):**
  - Bewusst **keine** geschwätzigen Regeltexte im Heft („Weniger ist mehr“): Wörter stehen ruhig auf einzelnen blauen Schreiblinien, schwierige/geänderte Buchstaben leuchten per LCS-Diff (`WordDiff.diff`) mit gelbem Textmarker auf.
  - `heftCaseAwareDiff` hebt im Bienen-Heft zusätzlich einen verpassten Anfangs-Großbuchstaben hervor (`[Hä]user`, `[H]un[d]`).
  - Beim freiwilligen *„Schau – Merk – Tipp!“*-Üben vergleicht der kurze Blick nach einem Fehlversuch das Wort gezielt mit dem gerade getippten Versuch (`lastPracticeAttempt`), und `Spicken` deckt die Karte beim ersten Weiter-Tippen (`peekUntilMs = 0L`) sofort wieder zu.
