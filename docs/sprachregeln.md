# Sprachregeln & Phonetik-Architektur im Detail

Technische Referenz für Entwickler: **welche Sprach- und Phonetik-Regeln an welcher Stelle im Code greifen**, welche Schwellenwerte gelten und wie Fehlkorrekturen (*False Positives*) verhindert werden.

*(Für einen kompakten Überblick ohne Code-Details siehe **[wie-die-biene-denkt.md](wie-die-biene-denkt.md)**.)*

> **Empirische Basis & Benchmarks:** Sämtliche unten dokumentierten Regeln, Lautgewichte und Frequenzschwellen wurden an einem Korpus von **134.220 echten deutschen Minecraft-Chatnachrichten (1 komplettes Jahr, 414 Spieler, 466.000+ Wörter)** entwickelt und gegen 4 unabhängige Test-Suiten verifiziert:
> 1. **2.445 ungesehene Blind-Wörter** über 10 Fehlerkategorien (**95,8 % Top-1 / 98,0 % Top-3**, `ß → ss` **99,5 %**, Doppelfehler **86,8 %**, Antwortrate **99,9 %**, 0 feste Direkt-Korrekturen — reproduzierbar per `Random(42)` aus den Top 15.000 deutschen Alltagswörtern mit `4–14` Buchstaben gezogen, je bis zu 250 Mutationen pro Kategorie unter Ausschluss zufällig gültiger Wörter),
> 2. **600 Minecraft- & Chat-Begriffe** (440 Blöcke/Items/Mobs aus 1.0–26.4 + 160 Chat-Wörter: **100,0 %** akzeptiert, zusätzlich gegen die offiziellen `de_de.json` bis `26.4.1` „Deep Freeze“ abgeglichen),
> 3. **300 Phantasie-, RPG- & Server-Weltennamen** (**83,7 %** Ruhequote ohne Rate-Popup),
> 4. **0 Fehlalarme** des Beleidigungs-Filters auf allen 134.220 Jahres-Nachrichten.

---

## 1. Wörterbücher, Worthäufigkeiten & zentrale Wortlisten

Alle sprachlichen Algorithmen liegen frei von hardcodierten Wortwänden in `src/client/java/de/tose/buchstabierbiene/core/` und laufen zu 100 % lokal über Apache Lucene Hunspell (`SpellEngine.load`). Vollständige Lizenz- und Urheberangaben stehen in **[`THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md)**.

### Gebündelte Basis-Wörterbücher & Frequenzdaten (`assets/buchstabierbiene/`)

| Ressource | Umfang | Herkunft & Lizenz | Rolle in `SpellEngine` |
| :--- | :---: | :--- | :--- |
| `dictionaries/de_DE.dic` + `.aff` | ~258.000 Stämme | **igerman98** (Björn Jacke) mit der **`de_DE_frami`**-Erweiterung (Franz Michael Baumann), **GPLv2/v3** | Primäre deutsche Morphologie-, Flexions- und Komposita-Prüfung (`deHunspell`, `deSuggester`). |
| `frequency/de_word_frequency.txt` | Top 80.000 Wörter | Abgeleitet aus **SymSpell `de-100k.txt`** (Wolf Garbe, **MIT**), kombiniert Häufigkeitszählungen aus **Google Books Ngrams** (**CC BY 3.0**) mit deutschen Hunspell-Wortlisten (`round(10 * log10(count))`) | Speist den O(1)-Phonetik- & SymSpell-1-Delete-Index (`2..18` Zeichen), das Frequenz-Scoring (`freqPen`) und die 3.-Person-Verbprobe. |
| `dictionaries/en_US.dic` + `.aff` | ~48.000 Stämme | **SCOWL / Aspell Wordlists** (`wordlist.aspell.net`, Kevin Atkinson, Version `2026.02.25`), BSD/MIT-ähnlich | Akzeptiert englisches Gaming-Vokabular (`>= 5` Zeichen) sowie mehrteilige englische Sätze (`enHunspell`). |

### Kuratierte, modulare Spezial-Listen (`assets/buchstabierbiene/lists/`, geladen über `WordLists.java`)

| Datei unter `lists/` | Einträge | Zweck & Abgrenzung zu allgemeinen Regeln |
| :--- | :---: | :--- |
| `allowlist_chat.txt`<br/>`allowlist_minecraft.txt`<br/>`allowlist_kids_world.txt`<br/>`allowlist_english_short.txt` | **972** gesamt<br/>*(307 / 523 / 50 / 92)* | Modular nach Themen aufgeteilt: Chat-Grüße & Kürzel (`gg`, `wc`, `bzw`, `usw`, `öm`, `cringe`, `hundi`), Minecraft **1.0–26.4 („Deep Freeze“)** (`Netherit`, `Brucheis`, `Seelenfels`, `Frostbite`, `Enderchest`, `Lapis`, `Bedwars` + automatische Verb-Flexion `farme`/`craftet`/`sneake`), Kinder-Lebenswelt (`Roblox`, `Capybara`, `Toniebox`) sowie erlaubte kurze 3–4-Buchstaben-Englischwörter (`nice`, `mace`, `raid`). **Besonderheit:** **388** großgeschriebene Nomen `>= 5` Buchstaben landen zusätzlich in `suggestableAllowlistTerms` (Rang `14.000` im Phonetik-Index + Erstglied für Hybrid-Komposita). |
| `kids_overrides.txt` | 52 | **Feste Direkt-Korrekturen** (`falsch = richtig`) für echte Spezialfälle: 1) ultrakurze 2–4-Buchstaben- & Dialektformen (`is → ist`, `nd → nicht, und`, `jetz → jetzt`, `tüs → Tschüss`), 2) extreme Wortverzerrungen (`insoldi / tschuldigung → Entschuldigung`), 3) kurze englische/homophone *False Friends* (`kuken → gucken, Küken`, `halo → Hallo`, `hols → Holz, hol's`). |
| `colloquial_modes.txt` | 153 | Steuert die 3 Strenge-Stufen (`[relaxed_only]`: 20, `[strict_disallowed]`: 74), erzwingt Markierung trotz `de_DE.dic`/`en_US.dic`-Treffer (`[force_flag]`: 42, z. B. `gros`, `spas`, `heist`, `wehrend`, `genomen`, `muter`, `walt`, `gelt`) und bevorzugt Großschreibung bei **17 hochfrequenten Nomen/Verb-Homographen** (`[prefer_capitalized]`, inkl. `Vögeln`-Jugendschutz, `Zeit`, `Angst`, `Wand`, `Schaufel`). |
| `blocked_suggestions.txt` | 487 | Dreistufige Jugendschutz- & Rausch-Sperrliste für Vorschläge (`[contains]`: 28 komposita-sichere Langstämme, `[prefixes]`: 183 Wortanfänge, `[exact]`: 276 Einzelwörter inkl. Nachnamen wie `Schmidt`/`Brandt`, die sonst `Schmied`/`Brand` verdrängen; sperrt >1.500 Wortformen und wird ebenfalls in `isCompoundPartValid` & `tryJoinCompound` geprüft). |
| `unfriendly_filter.txt` | 135 | Zweistufige Grundmuster-Liste für `FamilyFriendlyFilter.java`: **Stufe 1 (`[insult_*]`)** direkte Beleidigungen, Abwertungen, Belästigung & gezielte Angriffe (`fuck you`, `fick dich`, `f1ck dich`); **Stufe 2 (`[swear_*]`)** allgemeine Kraftausdrücke (`fuck`, `wtf`, `scheiße`, `kacke`). Umlaute (`ä↔ae`), Dehnungen (`scheisssse`), Zahlen-Leetspeak (`f4ck`, `arschl0ch`) und Grundschul-Lautskelette (`scheise`, `fiken`, `fodze`, `hurenzon`, `wixer`, `folidiot`) werden **algorithmisch im Code** (auch innerhalb von Phrasen) mit Wörterbuch-Veto (`benignWordVeto`) normalisiert — 0 Fehlalarme bei `Fiktion`, `Viktor`, `Nuten`, `Schied`, `fozil`, `titen`, `Kakao`, `Kaktus`, `Maulwurf` oder `nazional`. |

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

## 3. Stufe 2: Akzeptanz-Kaskade, Teilwort-Prüfung & Kurz-Nachrichten (`SpellEngine.java`)

Reihenfolge in `isAccepted(word, playerNames)`:
1. **Dynamischer Spieler-Check (außerhalb von `correctCache`):** Online-Spielernamen + abgeleitete Rufnamen (`AlexCraft99 → alex`), Genitiv-`-s` (`Milas`, `Alexs`), `NicknameMemory` sowie gedehnte Spielernamen (`Aleeex`).
2. **Lokale & Server-Wörter:** `woerter.txt` (`customWords`), `server_words.txt` (`resourcePackWords`) und `ServerVocabMemory`.
3. **Strenge-Stufen & Force-Flag:**
   - `Locker`: akzeptiert zusätzlich `[relaxed_only]` (`is`, `nich`, `net`, `ned`, `nd`, `schaun`, `gesehn` …).
   - `Streng`: lehnt `[strict_disallowed]` (`hab`, `gibts`, `gehts`, `kannste`, `naja`, `achso`, `nix`, `nen` …) aktiv ab.
   - `[force_flag]` (`halo`, `file`, `stelen`, `stak`, `hols`, `kom`, `wiso`, `fer`, `get`, `bet`, `sat`, `sin`) wird immer markiert.
   - `Locker` & `Normal`: akzeptieren `[strict_disallowed]`, `allowlist` und `domainTerms` (Minecraft-Registry-IDs).
4. **Wörterbuch- & Teilwort-Prüfung (`isCorrectInDictionaries`, gecacht in `correctCache`):**
   - **Exakter `de_DE.dic`-Treffer** (Original, kleingeschrieben oder großgeschrieben, inkl. regulärer Hunspell-Komposita).
   - **Allgemeine `ss`↔`ß`-Weiche (`hasGermanEszettCounterpart`):** Ergibt bei einem nicht in `de_DE.dic` gültigen Wort die Ersetzung `ss → ß` ein gültiges deutsches Wort (`groß`, `großes`, `weiß`, `Straße`), liefert die Methode sofort `return swissGerman;`. Dadurch verdecken im Standarddeutsch weder `-s`-Klitika (`weiss`) noch Englisch (`gross`) ein fehlendes `ß`; im Schweizer-Deutsch-Modus werden alle `ss`-Formen akzeptiert (und Vorschläge in `suggest()` ebenfalls auf `ss` konvertiert).
   - **Apostroph-Kontraktionen:** `geht's`, `hab's`, `wie's`, `mach's`, Schweizer `heisst's` (über `spellDe`).
   - **Teilwort-Zerlegung langer Komposita & Verb-Verbindungen:** Lange zusammengesetzte Wörter werden bereits beim Prüfen in Einzelteile zerlegt:
     - *Hybrid-Komposita (`isValidHybridCompound`, `7..24` Zeichen):* Testet jede Trennstelle `k` (`3 .. len - 4`) auf `[Minecraft-/Gaming-Erstglied] + [deutsches Nomen >= 4 Zeichen]`. Gültig, sobald `isHybridCompoundHead(left)` zutrifft (`suggestableAllowlistTerms` wie `Nether`, `Creeper`, `Redstone`, Kurz-Stämme `SHORT_MC_COMPOUND_HEADS` wie `dia`, `dias`, `pvp`, `tnt`, `mob`, `plot`, `spawn`, `farm` … oder `domainTerms >= 4` Zeichen; geschützt gegen `[force_flag]` und `kids_overrides`) und `capitalize(right)` in `de_DE.dic` gültig ist sowie einen Großbuchstaben-Nomenstamm (`hasUppercaseNounRoot`) besitzt (`Nether` + `Portal` → `Netherportal`, `Dia` + `Schwert` → `Diaschwert`, `Creeper` + `Farm` → `Creeperfarm`).
     - *Produktive `mit-` + Simplex-Verben (`>= 7` Zeichen):* `mit-` + `isProductiveSimplexVerb` (oder Verb aus `allowlist`), z. B. `mitsuchen`, `mitgraben`, `mitsammeln`, `mitfarmen`.
     - *Umgangssprachliche Kurzpräfixe (nicht in `Streng`, `>= 6` Zeichen):* `raus-`, `rein-`, `runter-`, `rauf-`, `rüber-`, `rum-` → `heraus-`/`herein-…` (`rausgenommen`).
   - **1.-Person-/Imperativ-Verb ohne `-e` (nicht in `Streng`):** `freu`, `bekomm`, `vergess` + `ess`, `geb`, `les`, `seh`.
   - **Verb-Klitika:** `-s` (`machs`, `verstehs` — `Locker` & `Normal`, mit Override-Guard) sowie `-ste` (`willste`, `brauchste` — nur `Locker`).
   - **Englisch-Schutz (`en_US.dic`):** Ohne Kontext nur ab **`>= 5` Buchstaben** (oder mit Apostroph `I'm`, `don't`). Kurze 2–4-Buchstaben-Englischwörter (`dine`, `bite`, `ale`, `jab`) sind außerhalb von `allowlist_english_short.txt` nur erlaubt, wenn `isEnglishWordInEnglishContext` einen echten englischen Phrasen-/Satzkontext nachweist (`"Sea of Thieves"`, `"want to dine"`, `"that is so gross"`).
5. **Satzebene & laschere Filterung bei kurzen 1–2-Wort-Nachrichten (`checkMessage` & `isHighConfidenceShortMsgTypo`):**
   - Vor dem Einzelwort-Vorschlag prüft `checkMessage` nacheinander: 2-Wort-Zusammenziehung (`tryJoinCompound`: `fer schlafen → verschlafen`, unter Schutz echter englischer Satzkontexte), kontextabhängige Verb-Klitika (`isContextualVerbClitic`: *„ich hols kurz“* / *„hols mir“* = *hole es* frei in *Locker/Normal*, während *„gib mir hols“* auf `Holz` zeigt), `FamilyFriendlyFilter`-Vorrang, Englisch-Satzkontext (`isEnglishWordInEnglishContext`) und Gruß-Spitznamen (`isLikelyAddressedNickname`: `Hi Mila`).
   - **Lascherer Filter für 1–2 Wörter (`tokens.size() <= 2`):** Kurze Nachrichten mit nur 1 oder 2 Token sind im Spiel oft kurze Rufe, Insider oder Kosenamen (*„Yeet“*, *„Stüß“*, *„Beeber“*). Bei `tokens.size() <= 2` meldet `checkMessage` ein unbekanntes Wort nur dann, wenn `isHighConfidenceShortMsgTypo(typed, sugs)` einen sehr eindeutigen Alltags-Tippfehler bestätigt:
     1. `[force_flag]` oder Eintrag in `kids_overrides.txt`,
     2. Getrennt-Schreibungs-Vorschlag (`sugs.get(0).word().contains(" ")`),
     3. identischer `grundschulKey` mit `rank < 8.000` (oder `dist <= 0,40` bei `rank < 40.000`),
     4. `dist <= 0,85` bei `rank < 5.000` oder bei langen Wörtern (`length >= 8`),
     5. ab `length >= 5` ein einzelner fehlender/vertauschter Buchstabe (`weightedDistance <= 1,0`) auf ein Top-3.000-Alltagswort (z. B. `10 Stunen` → `Stunden`).
   - Ab **3 Token** (`tokens.size() >= 3`) greift die volle Satzprüfung.

---

## 4. Stufe 3: Automatische Nomen-Großschreibung (`isDenominalNounHomograph`)

Da `de_word_frequency.txt` komplett kleingeschrieben ist und hunderte Nomen (`holz`, `platz`, `feuer`, `block`, `fackel`, `schule`, `vögel`) in `de_DE.dic` zufällig mit seltenen denominalen Verb-Imperativen (*holzen*, *fackeln*, *schulen*) zusammenfallen, erkennt `SpellEngine.java` Nomen beim Index-Aufbau automatisch:

1. **O(1)-Vorfilter:** Kein `-en`-Ende und keine kleingeschriebene Adjektiv-Dativform auf `-em` (`schnell → schnellem`).
2. **Wurzel-Check (`deHunspell.getRoots`):** `lower` ist kein eigenes kleingeschriebenes Lemma (`!lowRoots.contains(lower)`), alle Wurzeln von `lower` sind kleingeschriebene Verben (`-en/-eln/-ern`), und `capitalize(lower)` besitzt einen Großbuchstaben-Nomenstamm.
3. **3.-Person-Singular-Frequenzprobe (`best3sgRank` & `estimateTrueVerbRank`):** Um nicht durch feminine Nomenplurale getäuscht zu werden (`die Fackeln` / `die Schulen` haben dieselbe Kleinschreibung wie der Verb-Infinitiv!), wird bei Nomen-Kollision die Verbfrequenz über die **3. Person Singular** gemessen — inklusive starker Vokalwechsel (`fällt`, `hält`, `läuft`, `gibt`, `liest`, `sieht`, `isst`, `hilft`). Nur wenn das Verb selten ist (`> Math.max(16_000, nounRank * 1.4)`), wird auf Großschreibung promoviert (`Holz`, `Fackel`, `Schule`, `Vögel` groß; `falle`, `halte`, `lese`, `bitte`, `danke` sicher klein).

---

## 5. Stufe 4: Phonetik, Splitter, Teilwort-Reparatur & Scoring (`suggest`)

<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Vorschlags-Engine" width="840"/>
</p>

1. **Grundschul-Phonetik (`GermanPhonetics.java`):**
   - `grundschulKey`: faltet `schp→sp` und `scht`(+Vokal/`r`)`→st` **global inkl. Komposita** (`Bauschtein→Baustein`, `Brettschpiel→Brettspiel`), `-tion→-sion` (`Funkzion→Funktion`, `Stazion→Station`), `-ig`(+Flexion)`→iX`, Endungen `-er/-ern/-ers→-a/-an/-as`, **vokalisiertes postvokalisches `r→a`** (`tuam→Turm`, `wuast→Wurst`, `duach→durch`, `doaf→Dorf`, `fead→Pferd`), **verschlucktes Schwa-`e` vor `-n`/`-l`** (`habn→haben`, `baun→bauen`, `kugl→Kugel`), **`tsch/sch/ch/sh→X`** (`shüs→Tschüss`, `deusch→deutsch`), `th/dt→t`, `ck→k`, `tz/ts/ß/z→s`, `pf/ph/v/w→f`, `qu→kf`, `äu/eu/oi→O`, `ei/ai→A`, `ie/y→i`, `ou→u`, `ä→e`, `ö→o`, `ü→u`, `b→p`, `d→t`, `g/c→k`, entfernt stummes `h` nach Vokal/Diphthong und kollabiert Doppelbuchstaben.
   - Kontextsensitive Übergänge in `weightedDistance`: u. a. `r↔a` nach Vokal (`0,25`), `t↔z/s` vor `ion` (`0,20`), anlautendes `t` vor `sch` (`0,25`), verschlucktes `t`/`d` in Konsonantenclustern (`-st/-zt/-cht/-ft/-nd`, `0,35`: `vielleich→vielleicht`, `selbs→selbst`, `fensa→Fenster`), `en↔n` (`0,28`), `ng↔n` (`0,30`: `finer→Finger`) sowie `sch↔s` vor `p`/`t` (`0,20`/`0,25`).
   - Symmetrische Nachbarn für fehlendes `h` nach `c` (`sacen → Sachen`) und fehlendes `c` vor postvokalischem `h` (`mahe → mache`, `noh → noch`).
   - 4 Suchstufen: 1) exakter `grundschulKey`-Bucket (Top 80k + MC-/Chat-Nomen via `addOrBoostWord` mind. Rang 14k), 2) `cologneCode`-Bucket, 3) 1-Delete-SymSpell-Index (Top 30k, `potal → Portal`), 4) Top-16k-Scan mit 1-Zyklus-Buchstabenanker für QWERTZ-Verklicker auf Nomen (`frnster → Fenster` in `< 0,5 ms`).
2. **Grammatischer Getrennt-Splitter & Umgangssprache-Kontraktionen (`trySplitMergedWords` & `addColloquialContractionSplits`):**
   - Trennt 2- und 3-Wort-Phrasen (`garnicht → gar nicht`, `ausversehen → aus Versehen`, `zumglück → zum Glück`, `aufjedenfall → auf jeden Fall`, `bescheidsagen → Bescheid sagen`).
   - **Allgemeine gesprochene Kontraktionen (ohne Hardcoding je Wort):**
     - `-ma → <Verb/Adverb> mal` (`guckma → guck mal`, `machma → mach mal`, `lassma → lass mal`, `wartma → warte mal`, `schonma → schon mal`),
     - `-ste/-ßte → <Verb> du` (`gehste → gehst du`, `haste → hast du`, `findste → findest du`, `weisste → weißt du`) und `-stn/-ßtn → <Verb> du denn` (`bistn → bist du denn`, `willstn → willst du denn`, `machstn → machst du denn`),
     - Verb-/Funktionswort-Klitika auf `-s` im `STRICT`-Modus (`habs → habe es`, `gehts → geht es`, `gibts → gibt es`, `machs → mache es`, `dus/obs/wirs`, streng auf Verben/Pronomen begrenzt, damit Adjektive wie `herbs → Herbst` unberührt bleiben),
     - Präposition + verschmolzener Artikel (`mitm → mit dem`, `aufm → auf dem`, `ausm → aus dem`, `fürn → für einen`, `aufn → auf den`, `durchn → durch den`),
     - Einzelwort-Kurzformen (`addColloquialSingleWordCandidates`): `i- → irgend-` (`iwann/iwas/iwer/iwi/iwie/iwo`) sowie verschliffene Verb-Infinitive auf `-[aeiouäöühr]n → -en` (`gehn → gehen`, `baun → bauen`, `schaun → schauen`, `wärn → wären`).
   - **4 Schutzregeln:** 1) niemals Nomen+Nomen (*Deppenleerzeichen*-Schutz: `Kohleblock`), 2) niemals trennbares Präfix + Simplex-Verb (`mitsuchen`, `mitsammeln`, `hinbauen`), 3) vor Nomen nur Präposition/Determinierer oder flektiertes Adjektiv auf `-e/-en/-er/-es/-em` (blockiert `rotwolle`), 4) zwingende Großschreibung nach `zum/zur/im/beim/vom/fürs/ans/ins/ums` sowie bei untrennbaren Nominalisierungen (`aus Versehen`).
3. **Teilwort-Reparatur langer Komposita (`trySplitCompoundCorrection`, `7..24` Zeichen):**
   - Ist in einem zusammengesetzten Wort nur ein Teil vertippt, scheitern klassische Ganzwort-Suchen oft. Sobald kein starker Direkt-Treffer vorliegt (`!hasStrongFastMatch`), zerlegt `trySplitCompoundCorrection` das Wort an jeder Trennstelle `k` (`3 .. len - 3`) in `left` und `right`.
   - `isCompoundPartValid(part)` prüft (mit `!phonetics.isBlockedSuggestion(part)`-Jugendschutz), ob eine Hälfte bereits ein gültiges deutsches Wort (`deHunspell.spell` klein/groß), ein `isHybridCompoundHead` oder ab 5 Zeichen ein deutscher Stamm mit Fugen-`-s`/`-n` (`geburts` → `Geburt`, `fichten` → `Fichte`) ist.
   - Ist genau eine Hälfte gültig, wird gezielt **nur die fehlerhafte Hälfte** über den O(1)-Phonetik-Index (`phonetics.suggestPhonetic(part, 6, allowLinearScan = false)`, `weightedDistance <= 1,35`, inkl. Fugen-`-s`-Reparatur auf dem Erstglied wie `geburz` + `tag` → `Geburtstag`) korrigiert und gegen `deHunspell.spell` bzw. `hasUppercaseNounRoot` validiert:
     - `Diamant` ✓ + `spizhacke` → `Diamantspitzhacke`
     - `Nether` ✓ + `potal` → `Netherportal`
     - `geburz` + `tag` ✓ → `Geburtstag`
     - `fus` + `ball` ✓ → `Fußball`
4. **Fast-Path, Einmal-Timeout, Scoring & Abstention:**
   - Liegt bereits ein Split-, Kompositum-, `s- → sch-`-Anlaut- (`trySchOnsetCandidates`: `sule → Schule`, `slafen → schlafen`, `swert → Schwert`) oder starker Phonetik-Treffer (`samePKey && dist <= 0.90` bzw. `dist <= 0.80` bei `Rang < 25.000`) vor, wird Hunspells FST-Fallback komplett übersprungen (**< 1 ms**, ~95 % aller Fälle).
   - Nur bei den verbleibenden ~5 % läuft Hunspell einmalig im Hintergrund mit einem `80 / 50 ms`-Timeout mit; das fertige Ergebnis landet im `suggestionCache` (bis 10.000 Einträge) und wird **einmalig flackerfrei** angezeigt — kein nachträgliches Umspringen.
   - `score = dist + phoneticBonus + freqPen`; vokallose Konsonantenskelette (`isVowellessSingleVowelDrop`: `tst → Test`, `btt → Bett`, `brg → Berg`) erhalten einen gezielten Vokal-Auslassungs-Bonus; bei 1-Edit-Wörtern ≥ 6 Zeichen (`abgehot → abgeholt`) sind auch Top-50k-Partizipien als Zweit-/Drittvorschlag freigeschaltet, während weit entfernte Kurzwort-Trittbrettfahrer (`len <= 4 && dist > 1.05`, z. B. `tst → zu`) ausgefiltert werden.
   - `isConfidentSuggestion` hält **83,7 %** unbekannter Phantasienamen (`Valoria`, `Sternenpfad`) komplett ruhig (`[]`).

---

## 6. Stufe 5: Dynamisches Tipp-Timing & sanfte Chat-Helfer (`AsyncSpellTracker.java` & `BeeChatBar.java`)

- **Asynchrone Prüfung & adaptive Tipp-Pause (`AsyncSpellTracker.java`):**
  - Chat (`BeeChatBar`), Schilder (`BeeSignBar`), Bücher (`BeeBookBar`) und Amboss (`BeeAnvilBar`) teilen sich einen Daemon-Thread mit `DEBOUNCE_MS = 35 ms` (0 ms Render-Thread-Lag).
  - Bei jedem Einzelzeichen-Tastendruck im Bereich `40..1.500 ms` aktualisiert `onTextChanged` den gleitenden Durchschnitt des Tipptempos (`avgKeystrokeMs = avgKeystrokeMs * 0.8 + dt * 0.2`, Startwert `450 ms`).
  - `currentTypingPauseMs() = Math.min(1_000L, Math.round(avgKeystrokeMs * 1.5))` wartet beim aktuell getippten Wort unter dem Cursor das **1,5-Fache der eigenen Tippgeschwindigkeit** ab — nach oben gedeckelt auf **`MAX_TYPING_PAUSE_MS = 1.000 ms`** und ohne künstliches Unterlimit. Sowohl Rechtschreib-Popups/Unterstreichungen (`isActivelyTyping`) als auch der Freundlichkeits-Hinweis (`visibleWarning`) erscheinen erst nach einem Leer-/Satzzeichen oder nach Ablauf dieser individuellen Tipp-Pause.
- **Sanfter 2×-Enter-Stopp bei direkten Beleidigungen (`Category.INSULT`):**
  - Nur bei direkten Beleidigungen (Stufe 1, 0 % Fehlalarme auf 134k Nachrichten) und aktivem Filter (`ALL` / `INSULTS_ONLY`) fängt das 1. `Enter` die Nachricht einmalig ab und zeigt 10 s lang *„Wirklich so senden? Das könnte verletzen — nochmal Enter sendet trotzdem.“* Das 2. `Enter` auf demselben Text sendet normal; bei Textänderung wird der Stopp sofort zurückgesetzt. Flüche (`SWEAR`), Caps Lock, Spam und Rechtschreibfehler senden immer direkt beim 1. `Enter`.
- **Caps-Lock-Helfer mit natürlicher Groß-/Kleinschreibung (`BeeChatBar.isAccidentalCapsLock` & `SpellEngine.restoreNaturalCasing`):**
  - Greift ab `>= 8` Buchstaben im Nachrichtentext, wenn `>= 75 %` davon großgeschrieben sind (`familyFriendlyHint` aktiv).
  - Zeigt neben der bebilderten Tastatur-Erklärkarte (`[Ausschalten?]` → `CapsLockHelpScreen`) direkt den 1-Klick-Knopf **`[Klein machen]`** samt Live-**Hover-Vorschau** (`drawActionPreviewTooltip`).
  - `restoreNaturalCasing` stellt intelligente Groß-/Kleinschreibung her: Satzanfänge (nach `. ! ? :`), exakte Online-Spielernamen & gelernte Nicknames (inkl. Genitiv-`-s`), Gaming-Akronyme (`TNT`, `PVP`, `PVE`, `AFK`, `FPS`, `NPC`, `SMP`, `VIP`, `MLG`), `[prefer_capitalized]`, kanonische Nomen & Komposita aus `de_DE.dic`, Hybrid-Komposita (`Netherportal`) sowie denominale Nomen-Homographen (`Holz`, `Fackel`).
- **Zeichenflut- & Doppel-Nachrichten-Helfer (`isCharacterFlood`, `shortenCharacterFlood`, `isDuplicateRecentSend`):**
  - Greift ab **`>= 6` identischen Nicht-Leerzeichen am Stück** (`??????????`, `aaaaaaaaaaaaahhhhhhhhhhh`), bei **mehrfach gedehnten Wörtern** (ab `>= 4` überzähligen Wiederholungszeichen in Läufen `run >= 3`, sodass auch `hhhhhaaaaaaallllllooooooo` erkannt wird) sowie bei wiederholten Buchstabenpaaren und zeigt eine ruhige Bienen-Sprechblase mit **`[Kürzen]`**-Knopf + Live-**Hover-Vorschau** (kurze Gefühls-Dehnungen wie `soooo` oder `neiiin` bleiben unberührt).
  - **`[Kürzen]` mit Wörterbuch-Entdehnung:** Führt überdehnte Wörter per Wörterbuch-Abgleich direkt auf das echte Wort zurück (`hhhhhaaaaaaallllllooooooo` → `hallo`, `biiiiitttteeee!!!!!` → `bitte!!`) und kürzt reine Laut-/Satzzeichenfluten natürlich ein (`aaaaaaaaaaaaahhhhhhhhhhh` → `aaah`, `??????????` → `??`).
  - **Mehrfach-Spam & Gedulds-Hinweis (`detectMultiMessageSpamHint` + `ChatComponentMixin`):**
    - *Wiederholung:* Dieselbe Nachricht (`>= 8` Zeichen) innerhalb von **3 Minuten** (auch über dazwischenliegende `???` hinweg) → ruhiger Hinweis.
    - *Schnellfeuer:* `>= 3` gesendete Nachrichten innerhalb von **10 Sekunden** → ruhiger Hinweis.
    - *Geduld bei `?`/`???`:* Tippt das Kind innerhalb von **90 Sekunden** nach der eigenen letzten Nachricht (und **bevor ein anderer Spieler geantwortet hat**) ein `??`/`???` oder nach einer bereits mit `?` endenden Frage ein weiteres `?`, erinnert die Biene freundlich: *„Hab kurz Geduld — andere tippen oder lesen vielleicht gerade!“* (Ein vergessenes `?` nach einer Frage ohne `?` bleibt bewusst ruhig.)

---

## 7. Stufe 6: Dynamisches Lernen & Visuelles Bienen-Heft

- **`NicknameMemory.java` & `ServerVocabMemory.java`:** Lernen Spitznamen (ab 2 Gruß-Beobachtungen persistent, geschützt durch Phonetik-/Frequenz-Veto gegen `hi frund`) und Server-Begriffe (Tier 1 aus Scoreboard/Befehlen, Tier 2 ab 2 Sendern mit `>= 92 %` Genauigkeit & Großschreibung, rein im RAM).
- **`WordDiff.java` & `BienenHeftScreen.java` (Visuelles Wortbild ohne Regel-Jargon):**
  - Bewusst **keine** geschwätzigen Regeltexte im Heft („Weniger ist mehr“): Wörter stehen ruhig auf einzelnen blauen Schreiblinien, schwierige/geänderte Buchstaben leuchten per LCS-Diff (`WordDiff.diff`) mit gelbem Textmarker auf.
  - `heftCaseAwareDiff` hebt im Bienen-Heft zusätzlich einen verpassten Anfangs-Großbuchstaben hervor (`[Hä]user`, `[H]un[d]`).
  - Beim freiwilligen *„Schau – Merk – Tipp!“*-Üben vergleicht der kurze Blick nach einem Fehlversuch das Wort gezielt mit dem gerade getippten Versuch (`lastPracticeAttempt`), und `Spicken` deckt die Karte beim ersten Weiter-Tippen (`peekUntilMs = 0L`) sofort wieder zu.
