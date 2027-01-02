# Sprachregeln & Phonetik-Architektur im Detail

Technische Entwickler-Referenz: **welche Sprach-, Phonetik-, Kontext- und UI-Regeln an welcher Stelle im Code greifen**, welche exakten Kosten und Schwellenwerte gelten und wie Fehlkorrekturen (*False Positives*) verhindert werden.

*(Für einen kompakten, code-freien Überblick siehe **[wie-die-biene-denkt.md](wie-die-biene-denkt.md)** & **[lernen-und-leveln.md](lernen-und-leveln.md)** · Zurück zur **[README](../README.md)**.)*

> **Reproduzierbare Benchmarks:**
> 1. **3.945 ungesehene Blind-Wörter** über **16 Fehlerkategorien** (`Random(42)` aus den Top 15.000 Alltagswörtern, `4–14` Buchstaben, je bis zu 250 Mutationen ohne feste Direkt-Korrekturen): **91,8 % Top-1 / 96,5 % Top-3**, `ß → ss` **99,5 %**, `schp/scht/-a` **98,8 %**, Hyperkorrektur **99,2 %**, Doppelfehler **85,2 %**, `s- → sch-` **75,6 %**, Antwortrate **99,5 %**.
> 2. **600 Minecraft- & Chat-Begriffe** (440 Blöcke/Items/Mobs aus `1.0–26.4` + 160 Chat-Wörter): **100,0 %** akzeptiert *(abgeglichen gegen offizielle `de_de.json` bis `26.4.1` „Deep Freeze“)*.
> 3. **300 Phantasie-, RPG- & Server-Weltennamen:** **94,0 %** (`282/300`) Ruhequote ohne Rate-Popup.
> 4. **341-Satz-Kontext-Benchmark (19 Regel-Kategorien, 204 Positiv + 137 False-Positive-Fallen):** **100,0 % Precision / 100,0 % Recall / 0,0 % FPR** (`1,69 ms` Ø Latenz).
> 5. **False-Positive-Silence-Schild (`FalsePositiveSilenceTest` + `AdversarialFalsePositiveTest`) & Multi-Wochen-Persona-Benchmark (`LearnerProfilePersonaBenchmarkTest`):** **282** gültige Alltagssätze + **168** fiese Red-Team-Adversarial-Fallen über 6 Kategorien bleiben auf höchster Stufe (`LANGUAGE_PRO`) komplett still (**0 / 450 = 0,00 % FPR**); 6 deterministische Kinder-Chat-Personas über 35–90 Spieltage prüfen Aufstiegs-Latenz, Urlaubs-Invarianz, 2-Tages-Demote-Schutz & Popup-Entlastung.
> 6. **Blind-Space-Shift-Benchmark (`SpaceBoundaryShiftBenchmarkTest`, `Random(20260501L)`):** **375** blind erzeugte Early-/Late-Leerzeichen-Verschiebungen (**100,0 % Precision / 80,0 % Recall / 88,9 % F1**, Einzelwort-Orakel **0,0 %**) + **175** Adversarial-FP-Fallen (**0 / 175 = 0,00 % FPR**); zusätzlich auditiert an **134.220 echten Chat-Nachrichten** (**90 Treffer, 97,8 %–98,9 % Precision, < 0,001 % FPR**).
> 7. **6-Dimensionen Satz- & Wortgrenzen-Benchmark (`SentenceAndBoundaryBenchmarkTest`):** **368** Held-Out-Sätze (215 Positiv + 153 Negativ über Space-Shifts, getrennte Komposita mit/ohne Tippfehler, verschmolzene Phrasen, alle 17 Kontextregeln & gemischte Sätze/Stufen-Matrix): **100,0 % Precision (`207/207`) · 96,3 % Recall (`207/215`) · 0,00 % FPR (`0/153`)**.
> 8. **Schweizer-Deutsch-Benchmark (`SwissGermanBenchmarkTest`, `Random(20260503L)`):** Alle **272** gültigen `ß`-Wörter aus den Top 20.000 als `ss` (**1.088/1.088 = 100,0 % akzeptiert, 0,00 % FPR**), **200** blind mutierte Wörter (**85,0 % Top-1 / 91,5 % Top-3 · 0 / 251 `ß`-Leaks**) + CH-Sätze, `restoreNaturalCasing` & Filter (`spasst`/`spassten` **0 % FPR**).
> 9. **Latenz- & Worst-Case-Benchmark (`EngineLatencyBenchmarkTest`):** Alltags-/MC-Chat **2,37 ms** Cold / **2,01 ms** Warm Median (`p50`); Tippfehler-Chat Warm **3,19 ms** `p50` / **7,94 ms** `p99`; Filter + Chat-Helfer **0,31 ms** `p50` / **0,92 ms** `p99` (**~2.900 Msg/s**).
> 10. **Flüchtigkeits-, Scunthorpe-, Chat-Helfer- & Nickname-Benchmarks (`AuxiliaryCoreBenchmarksTest`):** `isPureKeyboardSlip` **100,0 % Precision / 100,0 % Recall / 0,00 % FPR** (`1.000` Slips vs. `1.300` echte Rechtschreibfehler); `FamilyFriendlyFilter` **0 / 26.021 = 0,00 % Scunthorpe-FPR** (`24.994` Top-25k + `997` Allowlist + `30` Stresswörter) bei **100,0 %** Obfuskations-Recall (`54/54`); `ChatTextHelpers` Caps-Lock & Zeichenflut **0,00 % FPR / 100,0 % Recall**, `restoreNaturalCasing` **99,2 %** (`247/249`); `NicknameMemory` **1,0 % FPR** (`1/100` Blind-Tippfehler) / **92,5 % Recall** (`74/80` Namen).

---

## 1. Wörterbücher, Frequenzdaten & modulare Wortlisten

Alle algorithmischen Klassen liegen in `src/client/java/de/tose/buchstabierbiene/core/` und laufen zu 100 % lokal über **[Apache Lucene](https://lucene.apache.org/)** Hunspell (`SpellEngine.load`). Vollständige Urheber- und Lizenzangaben stehen in **[`THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md)**.

### 1.1 Basis-Wörterbücher & Frequenzdaten (`assets/buchstabierbiene/`)

| Ressource | Umfang | Herkunft & Lizenz | Rolle in `SpellEngine` |
| :--- | :---: | :--- | :--- |
| `dictionaries/de_DE.dic` + `.aff` | ~258.200 Stämme | **[igerman98](https://www.j3e.de/ispell/igerman98/)** (Björn Jacke) + **`de_DE_frami`** (Franz Michael Baumann), **GPLv2/v3** | Primäre deutsche Morphologie-, Flexions-, Wurzel- und Komposita-Prüfung (`deHunspell`, `deSuggester`). |
| `frequency/de_word_frequency.txt` | **99.918** Einträge *(Top **80.000** geladen, `2..18` Zeichen)* | Abgeleitet aus **[SymSpell `de-100k.txt`](https://github.com/wolfgarbe/SymSpell/tree/master/SymSpell.FrequencyDictionary)** (Wolf Garbe, **MIT**; **[Google Books Ngrams](https://storage.googleapis.com/books/ngrams/books/datasetsv2.html)**, **CC BY 3.0** + Hunspell) | Speist den O(1)-Phonetik- & SymSpell-1-Delete-Index, `freqPen` und die 3.-Person-Verbprobe. |
| `dictionaries/en_US.dic` + `.aff` | ~47.550 Stämme | **[SCOWL / Aspell Wordlists](https://wordlist.aspell.net/)** (`2026.02.25`, Kevin Atkinson) | Akzeptiert englisches Gaming-Vokabular (`>= 5` Zeichen) und englische Mehrwort-Sätze (`enHunspell`). |

### 1.2 Kuratierte Spezial-Listen (`assets/buchstabierbiene/lists/`, geladen über `WordLists.java`)

| Datei | Einträge | Aufschlüsselung & Zweck |
| :--- | :---: | :--- |
| `allowlist_chat.txt` | **309** | Chat-Grüße, Kürzel, Kosenamen & Jugendsprache (`1` suggestable; inkl. `jop`, `mid`, `sus`). |
| `allowlist_minecraft.txt` | **529** | Minecraft `1.0–26.4` („Deep Freeze“), Verzauberungen, PvP, Denglisch-Verben & Modi (`350` suggestable). |
| `allowlist_kids_world.txt` | **52** | Kinder-Lebenswelt, Spiele & Hobbys (`42` suggestable). |
| `allowlist_english_short.txt` | **99** | Erlaubte kurze 3–4-Buchstaben-Englischwörter (`nice`, `cool`, `game`, `mace`, `raid`, `trap`, `scam`, `heal`, `rush`; `0` suggestable). |
| **Allowlist gesamt** | **989** | **393** großgeschriebene Nomen `>= 5` Zeichen landen zusätzlich in `suggestableAllowlistTerms` (via `addOrBoostWord` mind. Rang `14.000` im Phonetik-Index + Erstglied für Hybrid-Komposita). |
| `kids_overrides.txt` | **79** | Feste Direkt-Korrekturen (`falsch = richtig`) in **4 Blöcken**: (1) ultrakurze 2–4-Buchstaben- & Dialektformen (`is→ist`, `wat→was`, `dat→das`, `tüs→Tschüss`), (2) extreme Verzerrungen (`insoldi→Entschuldigung`), (3) kurze *False Friends* (`kuken→gucken, Küken`, `hols→Holz, hol's`), (4) Umgangssprache-Kürzungen für `Streng` (`aso`, `bissel`, `eigl`, `funst`, `garnix`, `hamwa`, `isser/isses/isso`, `naja`, `simma`, `trz/trzd/tzd`). |
| `colloquial_modes.txt` | **154** | `[relaxed_only]` (**21**), `[strict_disallowed]` (**73**), `[force_flag]` (**43**, z. B. `halo`, `gros`, `heist`, `spas`, `letzen`), `[prefer_capitalized]` (**17**, u. a. `Zeit`, `Angst`, `Wand`, `Schaufel`, `Vögeln`-Schutz). |
| `blocked_suggestions.txt` | **488** | `[contains]` (**28**, `len >= 5`), `[prefixes]` (**183**, `len >= 3`), `[exact]` (**277**). `GermanPhonetics.isBlockedSuggestion` prüft bei Mehrwort-Vorschlägen jedes Teilwort einzeln, delegiert zusätzlich an `FamilyFriendlyFilter.check` und sperrt durchgehend in `addWord`, `addOrBoostWord`, `suggest`, `trySchOnsetCandidates`, `tryShiftSpaceBoundary`, `tryJoinCompound`, `tryJoinValidCompound`, `trySplitMergedWords`, `addColloquialSingleWordCandidates` & `addColloquialContractionSplits`. |
| `unfriendly_filter.txt` | **136** | **Stufe 1 (`INSULT`, 110):** 79 `[insult_exact]`, 17 `[insult_prefixes]`, 14 `[insult_phrases]`. **Stufe 2 (`SWEAR`, 26):** 18 `[swear_exact]`, 8 `[swear_prefixes]`. |

### 1.3 Automatisches lokalisiertes Minecraft- & Mod-Vokabular (`BuchstabierbieneClient.java`)

Zusätzlich zu den statischen Listen synchronisiert `BuchstabierbieneClient` automatisch alle lokalisierten **Block-, Item- und Kreaturnamen** (Vanilla + installierte Mods) direkt aus Minecrafts aktivem Sprachsystem (`de_de` etc.):
- **Initialer Snapshot beim Start (`collectMinecraftRegistryTerms`):** Liest `BuiltInRegistries.ITEM`, `BuiltInRegistries.BLOCK` und `BuiltInRegistries.ENTITY_TYPE` (englische Registry-ID-Teile `>= 3` Zeichen sowie lokalisierte Namen über `item/block/entityType.getDescriptionId()` gegen `Language.getInstance()`).
- **Automatischer Reload- & Lazy-Sync (`syncLocalizedMinecraftTermsIfNeeded`):** Registriert einen `ResourceManagerReloadListener` am `ReloadableResourceManager` und führt zusätzlich einen Referenzvergleich (~1 ns: `current == lastSyncedLanguage`) nach Sprach- oder Ressourcenpaket-Wechseln aus. Die Extraktion läuft asynchron auf `Buchstabierbiene-IO` und übergibt neue Begriffe per `ENGINE.addDomainTerms(localized)`.
- **Filter-Hygiene (`addLocalizedName`):** Trennt Übersetzungen an `NON_LETTER_SPLIT` (`[^\p{L}]+`), übernimmt nur rein alphabetische Wörter `>= 4` Zeichen (`Locale.GERMAN` klein), dedupliziert per `HashSet` und schließt Treffer von `FamilyFriendlyFilter.check(..., FilterMode.ALL)` aus.

---

## 2. Stufe 1: Tokenisierung, Befehle & Dehnung (`TextTokenizer.java` & `ServerContextScanner.java`)

<p align="center">
  <img src="screenshots/flowchart_pruefung.svg" alt="Echter Minecraft-Chat-Satz im Röntgenblick" width="840"/>
</p>

1. **Chat- vs. Gameplay-Befehle (`extractChatBodyStart`):**
   - Normale Slash-Befehle (`/tp`, `/plot home`, `/gamemode`) liefern `-1` und werden ignoriert.
   - Bekannte Chat-Kanäle (`/g`, `/l`, `/s`, `/sc`, `/tc`, `/pc`, `/ac`, `/staff`, `/tm`, `/teammsg`, `/say`, `/r`, `/reply`, `/me`) sowie Zielspieler-Befehle (`/msg <Name> ...`, `/tell`, `/w`, `/whisper`) werden bis zum Nachrichtentext übersprungen.
   - `ServerContextScanner.java` scannt zusätzlich den Brigadier-Command-Tree nach Befehlen mit `MessageArgument` oder `GREEDY_PHRASE` *(bei `GREEDY_PHRASE` nur wenn der Argumentname `msg`, `message`, `chat` oder `nachricht` enthält und keine Literal-Unterbefehle existieren)*.
2. **Maskierung & Token-Filter (`tokenize`):**
   - `MASK_PATTERN` maskiert vorab **URLs**, **Xaero-Waypoints** (`xaero-waypoint:.*$`) und **MiniMessage-Tags** (`<(?:click|hover|color|gradient|rainbow|font|insertion|key|lang|score|selector|nbt):[^>]+>`).
   - Überspringt Inline-Befehle (`"nutz /plot"`), Einzelbuchstaben, Ziffern/Spielernamen mit Ziffern (`Alex99`), Nicht-Standard-Latein (`isStandardLatinLetter`: ASCII + `U+00C0..U+00FF` ohne `×`/`÷` + `ẞ`; filtert Small-Caps `ɪᴄʜ` & punktloses `ı`), Fragmente direkt neben dekorativen Unicode-Symbolen (`isDecorativeSymbol`: `OTHER_SYMBOL`, `MATH_SYMBOL`, `PRIVATE_USE`, Surrogates `> 0x024F`, z. B. `k☠mmt`), kurze Großbuchstaben-Kürzel `<= 4` Zeichen (`AFK`, `PVP`, `TNT`) sowie Lacher (`LAUGH_PATTERN`: `haha`, `hehe`, `jajaja`, `muhaha`, `lolll`, `xDDD`; schützt `"mama"` & `"momo"`). Binnen-Apostrophe (`'`/`’`) vor Buchstaben bleiben im Token (`geht's`).
3. **Asymmetrische Buchstabendehnung (`isStretchedRun` & `unstretchCandidates`):**
   - **Vokale:** `run >= 3` immer Dehnung; `run == 2` nur **am Wortende** (`dankee`, `helloo`, `jaa`) oder im Wortinneren für `i, u, ä, ö, ü` (`neiin`, `guute`). Doppeltes `aa`, `ee`, `oo` im Wortinneren gilt erst ab **`run >= 3`** als Dehnung, damit echte Rechtschreibfehler (`Schaaf`, `geehn`) nicht entdehnt werden.
   - **Konsonanten:** Am Wortende ab **`run >= 3`** (`neinnn`, `mannn`), im Wortinneren erst ab **`run >= 4`** (`immmer`).
   - `unstretchCandidates` liefert bis zu 3 Kandidaten (`smart`, `one`, `two`); in `isAccepted` sind `[force_flag]` (`haloo ≠ halo`) und im Modus `Streng` `[strict_disallowed]` (`achsooo`) vom Entdehnungs-Bypass ausgeschlossen.
4. **Spielernamen-Extraktion (`expandPlayerNicknames` & `getOnlinePlayerNames`):**
   - Strippt `[0-9_]+$` sowie 13 Gaming-Suffixe (`pvp|mc|yt|tv|hd|lp|xd|queen|king|hero|flo|boy|girl`) ab 3 Zeichen + ersten alphabetischen Chunk `>= 3` Zeichen und leitet zusätzlich typische Ruf-/Koseformen (`addDiminutiveNicknames`: Konsonant-Anfangsstamm 3–6 Zeichen + `-y / -i / -ie`, z. B. `Archerymaister → Archy / Archi / Archie`, `Toseflo → Tosy / Tosi`) automatisch ab; `ServerContextScanner` übernimmt zusätzlich TabList-Display-Tokens `>= 3` Zeichen.

---

## 3. Stufe 2: Akzeptanz-Kaskade, Kontext-Grammatik & Komposita (`SpellEngine.java`)

### 3.1 Einzelwort-Akzeptanz (`isAccepted` & `isCorrectInDictionaries`)
1. **Dynamischer Spieler-Check (außerhalb `correctCache`):** Online-Spielernamen + Rufnamen, Genitiv-`-s` (`Milas`), `NicknameMemory` und gedehnte Spielernamen (`Aleeex`).
2. **Lokale & Server-Wörter:** `woerter.txt` (`customWords`), `server_words.txt` (`resourcePackWords`), `ServerVocabMemory`.
3. **Strenge-Stufen & Force-Flag:**
   - `Locker`: akzeptiert zusätzlich `[relaxed_only]`.
   - `Streng`: lehnt `[strict_disallowed]` und alle 14 `PREP_ARTICLE_CONTRACTIONS` (`mitm`, `aufm`, `fürn` …) aktiv ab.
   - `[force_flag]` wird immer markiert; `Locker` & `Normal` akzeptieren `[strict_disallowed]`, `allowlist` und `domainTerms`.
4. **Wörterbuch- & Morphologie-Prüfung (`isCorrectInDictionaries`, gecacht bis `20.000` Einträge in `correctCache`):**
   - **Exakter `de_DE.dic`-Treffer** (Original, klein, groß inkl. produktiver Hunspell-Komposita).
   - **Allgemeine `ss`↔`ß`-Weiche (`hasGermanEszettCounterpart`):** Ergibt `ss → ß` ein gültiges deutsches Wort (`groß`, `weiß`, `Straße`), sofort `return swissGerman;` (schützt vor Englisch `gross` und `-s`-Klitika `weiss`).
   - **Apostroph-Kontraktionen:** `geht's`, `hab's`, `mach's`, Schweizer `heisst's` (über `spellDe`).
   - **Allowlist-Verb-Flexion (`isInflectedAllowlistVerb`, `>= 4` Zeichen):** Akzeptiert reguläre deutsche Flexionen (`-e/-t/-st/-et/-est/-te/-ten` sowie `ge-…-t/et`) von Allowlist-Verben auf `-en` (`farme`, `craftet`, `gefarmt`), geschützt durch `!isForceFlagged`.
   - **Hybrid-Komposita (`isValidHybridCompound`, `6..28` Zeichen, `k = 3 .. len - 3`):** Prüft `isHybridCompoundHead(left)` (`suggestableAllowlistTerms`, 32 `SHORT_MC_COMPOUND_HEADS` [`dia, dias, pvp, pve, tnt, mob, mobs, plot, plots, spawn, warp, farm, shop, clan, team, boss, loot, raid, void, mace, wirr, moos, deko, item, items, biom, skin, holo, mini, mega, auto`] oder `domainTerms >= 4`, ohne `[force_flag]`/`kids_overrides`) + deutsches Nomen `right` (`>= 4` Zeichen oder 3-buchstabiges reines Nomen mit `!spellDe(right)` wie `Diaaxt`, `Diaerz`, `Mobtür`, `Dekoobjekte`, `Itemkiste`) mit `hasUppercaseNounRoot`.
   - **Produktive `mit-` + Simplex-Verben (`>= 7` Zeichen):** `mit-` + `isProductiveSimplexVerb` (schließt 8 untrennbare Präfixe `ver, be, ent, emp, er, zer, miss, ge` aus) oder Verb aus `allowlist` (`mitsammeln`, `mitfarmen`).
   - **Umgangssprachliche Kurzpräfixe (`HER_PREFIXES`, nicht in `Streng`, `>= 6` Zeichen):** `raus-`, `rein-`, `runter-`, `rauf-`, `rüber-`, `rum-` → `heraus-`/… oder `rest >= 4` in `spellDe`/`allowlist` (`rausgenommen`, `rausfarmen`).
   - **Verb ohne `-e` (nicht in `Streng`):** `freu`, `bekomm`, `vergess` + `SHORT_ELIDED_VERBS` (`ess`, `geb`, `les`, `seh`).
   - **Verb-Klitika:** `-s` (`machs` — `Locker` & `Normal`, Override-Guard) sowie `-ste` (`willste` — nur `Locker`).
   - **Englisch (`en_US.dic`, casing-sicherer `correctCache`-Key `U:`/`L:`):** Alleinstehend ab **`>= 5` Buchstaben** nur bei kleingeschriebenem `enHunspell.spell(normEnLow)` oder echt großgeschriebenem Eigennamen (`enHunspell.spell(normEn)` — verhindert, dass englische Eigennamen wie `Maine` kleingeschriebene deutsche Tippfehler wie `maine → meine` maskieren!). Kurze 2–4-Buchstaben-Wörter sowie kleingeschriebene Sprach-/Ländernamen (`german`, `english`, `germany`) sind nur zulässig, wenn `isEnglishWordInEnglishContext` einen englischen Satzkontext nachweist (`EN_SHORT_2`, `CORE_ENGLISH_MARKERS`, `isPurelyEnglishWord`).
   - **Kurz-Collapse-Fallback:** `collapseRepeats` (`3..10` → `<= 3` Zeichen) gegen `allowlist` / `playerNames`.

### 3.2 Satzebene: Getrennte Komposita, 17 Kontext-Regeln & Kurz-Nachrichten (`checkMessage`)
Vor der Einzelwort-Vorschlagsgenerierung laufen in `checkMessage` vier kontextsensitive Prüfungen (alle 2-Wort-Regeln verlangen `isPureWhitespaceGap` zwischen den Tokens). Ein Vorab-Pass (`sentenceCleanForContextRules`) prüft, ob der Satz weitgehend frei von Basis-Tippfehlern ist (`realTypoCount == 0`, `1` ab `4` Tokens oder `2` ab `8` Tokens), damit Kinder zuerst Grundfehler korrigieren und keine Fehl-Grammatiktipps auf stark vertippten Sätzen entstehen; zusätzlich steuert `effLevel = effectiveScaffoldingLevel()` (siehe **Abschnitt 8.1**), welche Satzregeln aktiv sind:

1. **Getrennte Komposita mit Tippfehler (`tryJoinCompound`, ab 1 Bienenstreifen, `a.len >= 3`, `b.len >= 3`, Summe `>= 7`, keine Overrides, durchgängig `allowLinearScan = false`):**
   - Stufe 1: direkter Treffer `a + b` (`rank < 30.000`),
   - Stufe 2: Präfix-Reparatur `fer→ver` (`rank < 30.000`) & `for→vor` (`rank < 20.000`),
   - Stufe 3: Phonetik-Treffer auf `a + b` (`dist <= 1.25`, `rank < 20.000`) mit **Anlaut-Guard** (`isPhoneticOnsetPair`) & **Einzelwort-Überlegenheits-Guard** (`dist > 0.70 && distA + distB < dist - 0.15` verhindert `wan komt → ankommt`),
   - Stufe 4: gezielte Teilreparatur (`feuer seug → Feuerzeug`, `klasen spreser → Klassensprecher`, `lebens gefa → Lebensgefahr`) ohne Umdichten gültiger Nicht-Nomen, Abbruch bei starken Alltagswort-Einzelkorrekturen (`rank < 10.000 && dist <= 0.85`) und strenger Zielwort-Prüfung (`rank < 50.000 || allowlist || isValidHybridCompound`).
   - **1-Zeichen-Leerzeichen-Verschieber (`tryShiftSpaceBoundary`, Vorrang nach exaktem 0-Edit-Kompositum, aber vor unscharfem `tryJoinCompound`):** Erkennt beim schnellen Tippen um genau 1 Buchstaben zu früh (`da sist → das ist`, `wiede rda → wieder da`, `hab edas → habe das`, `kom mmit → komm mit`) oder zu spät (`dasi st → das ist`, `wollenw ir → wollen wir`, `passta uf → passt auf`, `leidern icht → leider nicht`) gedrückte Leerzeichen. Streng auf **134.220 echten Chat-Nachrichten** kalibriert (**90 Treffer, 97,8 %–98,9 % Precision, < 0,001 % FPR**):
     - verlangt, dass das zweite Token fehlerhaft oder ultra-selten (`rank >= 50.000`, z. B. `is tein` wegen seltenem *Tein*) ist — verändert niemals bereits gültige Zweitwörter (`istn ein`, `nochn ein`, `jab und`, `dasm ich`, `haber ein`, `anb in`),
     - schützt englische Wörter hinter 2-Zeichen-Fragmenten (`sa ham`/`sa him`), Doppel-Tasten (`ddas`, `sso`), QWERTZ-Fat-Finger (`ich baue nhaus` vs. Top-120-Anker `ich mach edas`), starke Phonetik-Tippfehler (`dist <= 0.55`), 2-Zeichen-Elementsymbole (`He`), pädagogische Homophon-Fallen (`das sist ≠ dass ist`, `wide rda ≠ wider da`, `dan nich ≠ dann ich`), ungrammatische Bigramme (`beim uns`, `aufs der`, `ins tagen`, `kann ist`, `ein komme`) und fordert bei zwei ungültigen Tokens mindestens ein Top-1.000-Alltagswort (`minRank < 1.000`, `maxRank < 25.000`).
     - Über `GermanPhonetics.isSpaceBoundaryShift` in `BienenHeft.recordImproved` auf **allen** Stufen dauerhaft vom Bienen-Heft ausgenommen *(niemals Übungswort in „Schau – Merk – Tipp!“; `BeeChatBar` zeigt sauber `„Verbessert: …“` statt `„Ins Heft: …“`)*!
2. **Getrennte Komposita aus zwei gültigen Einzelwörtern (`tryJoinValidCompound`, aktiv in `Normal` & `Streng` ab 3 Bienenstreifen via `LearnerProfile.isValidCompoundJoinEnabled(effLevel)`):**
   - `w1/w2 >= 3`, `!w1Low.equals(w2Low)` (`Hilfehilfe`), Summe `>= 7`, genau 1 Leerzeichen, kein Spieler-/Nickname, kein Englischkontext *(außer `hybridHead && hasDeterminerAnchor` wie `das nether portal`)*.
   - **Strenge Wortart-Guards:**
     - `w2` muss ein Nomen (`spell(Cap)` & `hasUppercaseNounRoot`) sein, nicht in `COMPOUND_BLOCKED_TAILS` (`bescheid, rum, main, leute, ding, dinger, dinge, schein, sachen`), kein Adjektiv (`!spell(w2+"em")`), kein Allowlist-Verb auf `-en` (`dias farmen` gesperrt), kein `strictDisallowedColloquial` (`jahres hab` gesperrt); bei `spell(w2Low)` nur reine Imperativ-Homographen (`Platz`).
     - `w1` ist `isHybridCompoundHead` oder ein Nomen ohne `MEASURE_CONTAINER_NOUNS` (**21**: `glas, stück, block, kiste, eimer, art, sorte, shulker` …), kein flektiertes `-e`-Adjektiv (`werte herr`), kein `spell(w1+"em")`; bei Nicht-Hybrid-Komposita gilt zusätzlich ein Frequenz-/Tail-Gate (`rank < 60.000`) sowie Schutz lokativer Phrasen (`im chat bescheid`, `am spawn tinte`).
   - **2-Stufen-Kontext:**
     - *Stufe 1 (`hasDeterminerAnchor`):* `COMPOUND_DETERMINERS_PREPS` (**48** Artikel/Possessive/Präpositionen) an `i-1` oder vor Adjektiv an `i-2` (`ein großes baum haus`).
     - *Stufe 2 (ohne Anker):* sperrt `TIME_ADVERB_NOUNS` (**14**), Listen (`und`/`oder` an `i+2`), `ich/wir/du` vor Verb-Homograph, satzinitiales `bau` und verlangt `validHybridOrAllow || rank < 50.000 || tokens.size() == 2 || (hasPrev && Upper(w1) && Lower(w2))`.
3. **Satz-Kontext & 17 Verwechslungs-/Verb-Regeln (`tryContextualWordFix` → `ContextFix(replacement, ruleId, ruleHint)`, gefiltert via `LearnerProfile.isRuleEnabled(ruleId, effLevel)`):**
   - Großgeschriebene Nomen-Ziele (`Tod`, `Meer`, `Mann`, `Sachen`) behalten ihre Großschreibung; kleingeschriebene Ziele übernehmen nur Satzanfangs-Großschreibung. Jede Regel liefert `ruleId` + kurzen `ruleHint` für die himmelblaue Kopfzeile in `BeeChatBar` & den direkten `[?]`-Sprung in `BienenHeftScreen`.
   - **Verb-Kongruenz (`du_verb`, `wir_verb`, `ihr_verb`):**
     - `du + -st`: 12 unregelmäßige + morphologische `-t`-Verben (schließt `seit`, Adjektive/Partizipien via `spell(w+"em")`, `stimmt du`, Partizip+`hat du` & `-e`-Adjektiv+`ist du` aus; W-Frage-Guard für `bis du`/Stämme).
     - `wir + -en`: satzinitiales/klauselinitiales `wir` ohne vorheriges Hilfsverb + unregelmäßige/reguläre `-t`-Verben (`wir hat → haben`, `wir spielt → spielen`; schützt `haben wir gespielt`, `wir jetzt`, `haben wir Zeit`).
     - `ihr + -t`: 18 starke Vokalwechsel-Verben (`hilft→helft`, `gibt→gebt`, `nimmt→nehmt`, `stirbt→sterbt`, `fährt→fahrt`, `läuft→lauft`, …) nach Subjekt `ihr` sowie im koordinierten satzinitialen 2.-Pl.-Imperativ (`kommt her und hilft mir → helft`, strikt geschützt gegen 3.-Sg.-Subjekte wie `er/mama/tim/wer kommt her und hilft mir` und Dativ `er hilft ihr`).
   - **`seid_seit` (`seid ↔ seit`):** `wo seit ihr`, klauselinitiales `seit ihr` (ohne späteres finites Verb), Subjekt-`ihr seit` (schützt Dativ `helfe ihr seit`), sichere Imperative `seit leise/nett/vorsichtig/... → seid`; `seid → seit` (Master-Guard gegen `ihr`) bei Ziffern (`seid 2 stunden`), `SEIT_UNAMBIGUOUS_FOLLOWERS`, `TIME_UNITS_DATIVE_PL`, `CALENDAR_WORDS` (inkl. Jahreszeiten & Feiertage), `TIME_QUANTIFIERS` + Einheit, `seid (über|fast|ca|knapp|rund) <Zahl>`, `seid (ner|nem) <Einheit>`, `seid ich/er/sie/es/wir/man`, sowie nicht-initiales `seid heute/morgen`.
   - **Weitere 12 Verwechslungs-Paare (jeweils mit strengen False-Positive-Guards):**
     - **`tot_tod`:** Kopula/Gradpartikel/`mach ihn` + `tod → tot`; Possessiv/`nach/vor dem` + `tot → Tod`.
     - **`wieder_wider`:** Alleinstehendes `wider → wieder` (schützt `wider erwarten/willen/besseres/natur/recht/vernunft`, `für und wider`).
     - **`viel_fiel`:** `zu/so/wie/… fiel` & Komparativ/Mengennomen → `viel`; Subjekt + `viel` + Fallrichtung (`runter/ins wasser/in die lava/vom baum`) → `fiel`.
     - **`war_wahr`:** Subjekt/W-Wort + `wahr → war`; `(das|es) ist (nicht|echt|…) war` am Satzende / `nicht war sein` → `wahr`.
     - **`mehr_meer`:** Ortspräposition (`im/ins/am/…`) + `mehr → Meer`; `nicht/noch/immer/… meer` & `meer als` → `mehr` (schützt `kein/viel meer`).
     - **`man_mann`:** Konjunktion/Modalverb + `mann → man` (schützt Satzende-Ausruf `komm schon mann!` & `mann kann ich…`); Artikel/Adjektiv + `man → Mann` (schützt Infinitiv `sein man kann…` & Relativpronomen `den man`).
     - **`den_denn`:** Präposition + `denn → den`; gesättigte W-Fragen (`warum/was machst du den?`, `warum den schon wieder`) → `denn` (schützt Ja/Nein-Fragen `kennst du den?` & Relativsätze).
     - **`wen_wenn`:** `für/gegen/durch` + `wenn` (ohne folgendes Nominativpronomen) & `wenn` + Verb+Subjekt → `wen`; satz-/klauselinitiales `wen` + Nominativpronomen → `wenn` (schützt indirekte Fragen `sag mir wen du meinst`).
     - **`im_ihm` & `in_ihn`:** Präpositions- & Verb-Anker mit strengem Folge-Guard (`mit im sortiment` & `lass in /ch l` geschützt) + Orts-/Bewegungsverb-Anker (`ihn meinem haus → in`).
     - **`das_dass` (eng) & `ist_isst` (eng):** `dass` + direktes V2-Verb / W-Frage / Präposition → `das`; `danke/schade/sorry/ohne das <Pronomen>` → `dass`; `was isst los` / `isst` + (Adverb +) Zustand → `ist`; `er/sie/man ist` + (Adverb +) MC-Essen → `isst`.
     - **`sahen_sachen`:** Possessiv (`meine/deine/seine/unsere/eure/ihre`, auch nach aufgelöstem `maine`) + `sahen → Sachen` (schützt `wir/sie/alle sahen`).
4. **Kontext-Klitikon & 1–2-Wort-Kurzrufe:**
   - `isContextualVerbClitic` (nicht in `STRICT`): akzeptiert `hols` nach `ich`, vor `mir/dir/uns/euch` oder nach `HOL_CLITIC_LEADERS` (7) / vor `HOL_CLITIC_FOLLOWERS` (18); sonst Vorschlag `Holz`.
   - `isHighConfidenceShortMsgTypo` (`tokens.size() <= 2`): meldet bei kurzen 1–2-Wort-Nachrichten nur bei `[force_flag]`/Override, Getrennt-Vorschlag (`" "`), `samePKey` mit `rank < 8.000` (oder `dist <= 0.40 && rank < 40.000`), `dist <= 0.85` bei `rank < 5.000` / `len >= 8`, oder `len >= 5` mit `dist <= 1.0` auf Top-3.000 (`10 Stunen → Stunden`).

---

## 4. Stufe 3: Automatische Nomen-Großschreibung (`isDenominalNounHomograph`)

Erkennt beim Laden (`rank < 30.000`), im Hunspell-Fallback (`nounRank = 40.000`) und in `restoreNaturalCasing` (`nounRank = 50.000`) Nomen, die in `de_DE.dic` kleingeschrieben als seltener Verb-Imperativ stehen (`Holz`, `Fackel`, `Schule`, `Vögel`):
1. **O(1)-Vorfilter:** `len >= 3`, kein `-en`-Ende, kein `!spell(lower+"em")` und Vorab-Rangprobe `quick3sgRank`.
2. **Wurzel-Check (`deHunspell.getRoots`):** `!lowRoots.contains(lower)`, alle Wurzeln von `lower` sind Verben auf `-en/-eln/-ern`, und `capitalize(lower)` besitzt eine großgeschriebene Nomenwurzel.
3. **3.-Person-Frequenzprobe (`best3sgRank` / `estimateTrueVerbRank`):** Misst bei Nomenplural-Kollisionen (`die Fackeln`) die echte Verbhäufigkeit über die 3. Person Singular inkl. starker Vokalwechsel (`au→äu+t`, `a→ä(+t)`, `e→i/ie+(s)t`). Promotion zur Großschreibung nur, wenn `verbRank > Math.max(16_000, nounRank * 1.4)`.

---

## 5. Stufe 4: Phonetik, Distanz-Matrix, Splitter & Scoring (`GermanPhonetics.java` & `SpellEngine.java`)

<p align="center">
  <img src="screenshots/flowchart_phonetik.svg" alt="Klang-Faltung, alle 7 Kostenstufen und Score" width="840"/>
</p>
<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Struktur-Regeln und gezielte Wort-Generatoren" width="840"/>
</p>

### 5.1 Klang-Faltung (`grundschulKey`) & 4-stufiger Phonetik-Index (`suggestPhonetic`)
- **`grundschulKey`:** faltet `schp→sp`, `scht`(+Vokal/`r`)`→st` (global), `-tion→-sion`, `-ig`(+Flexion)`→iX`, `-er` (`>= 4`) / `-ern`/`-ers` (`>= 5`) → `-a`/`-an`/`-as`, postvokalisches `h?r→a`, Schwa-`e` vor `-n`/`-l` (`>= 4`, nach Konsonant/`u`), `chs`/`ks→x`, `tsch/sch/ch/sh→X`, `th/dt→t`, `ck→k`, `tz/ts/ß/z→s`, `pf/ph/v/w→f`, `qu→kf`, `äu/eu/oi→O`, `ei/ai→A`, `ie/y→i`, `ou→u`, `ä→e`, `ö→o`, `ü→u`, `b→p`, `d→t`, `g/c→k`, entfernt stummes `h` nach Vokal/Diphthong und kollabiert Doppelzeichen.
- **`suggestPhonetic`-Buckets & Penalties:** (1) exakter `grundschulKey` (`+0.00`), (2) `c↔ch`-Nachbarn (`+0.05`), (3) `cologneCode` (`+0.25`), (4) 1-Delete-SymSpell-Index der Top 30.000 (`pKey >= 4`, `+0.45` bzw. `+0.50` für 1-Del-Query). Bucket-Cutoff: `|lenDiff| <= 4`, `d <= 2.6`, `freqPenalty = log10(rank + 10) * 0.18`. (5) Linear-Scan Top 16.000 nur bei `scored.size() < limit || bestBucketScore > 1.25` (`|lenDiff| <= 2`, `d <= 1.8`).

### 5.2 Vollständige Kostentabelle von `GermanPhonetics.weightedDistance(typed, candidate)`

| Kategorie | Übergang (`typed` → `candidate`) | Kosten | Richtung |
| :--- | :--- | :---: | :---: |
| **Basis** | Substitution / Einfügen / Löschen | `1,00` | beidseitig |
| **Basis** | Benachbarte Transposition (`keien → keine`) · Anlaut `tsch-` Del/Ins | `0,50` · `0,25` | beidseitig |
| **Einzel-Sub** | `ä↔e` · `f↔v` · `s↔ß` · `-tion↔-zion/-sion` (`0,20`) | `0,20–0,25` | beidseitig |
| **Einzel-Sub** | `ä↔a` · `ö↔o` · `ü↔u` · `b↔p` · `d↔t` | `0,30` | beidseitig |
| **Einzel-Sub** | `w↔v` · `g↔k` · `s↔z` · `m↔n` (`0,45`) · `i↔e` (`0,55`) | `0,35–0,55` | beidseitig |
| **Einzel-Sub** | **QWERTZ-Nachbartaste** (`isQwertzNeighbor`, inkl. `ä/ö/ü`) | `0,72` | beidseitig |
| **Einzel-Sub** | Postvokalisches `a → r` (`tuam → Turm`) vs. rückwärts `r → a` | `0,25` / `0,65` | **gerichtet** |
| **Kontext Del/Ins** | Verdopplung (`0,20`) · `t` vor `sc/sh` (`0,25`) · `e` zw. `h` & `r/t` (`0,18`) · stummes `h`/`Vh-r`/`ie`-`e` ohne `eie` (`0,30`) | `0,18–0,30` | beidseitig |
| **Kontext Ins** | `isClusterDroppedTd` (`t` nach `s/z/h/f`, `d` nach `n` am Ende/vor Konsonant) | `0,35` | **nur vorwärts** |
| **2↔1 Multigraph** | `ss↔ß` (`0,15`) · `ck↔k`, `tz↔z`, `ie↔i` *(nicht nach `e/a`)*, `Vh↔V` (`0,20`) · `ou↔u`, `ts/ds↔z`, `pf/ph↔f`, `th/dt↔t`, `ch↔c` (`0,25`) · `ch↔g` (`0,25` nach `i`, sonst `0,40`) · `er↔a`, `ch↔h`, `ks/gs↔x` (`0,30`) · `th↔d` (`0,35`) | `0,15–0,40` | beidseitig |
| **2↔1 Gerichtet** | `el → l` (`0,30` vs. `0,35`) · `en → n` (`0,28` vs. gesperrt) · `ng → n` (`0,30` vs. gesperrt) · `Vr → V` (`0,35` vs. gesperrt) | `0,28–0,35` | **gerichtet** |
| **2↔2 Multigraph** | `eu↔äu`, `ai↔ei` (`0,15`) · `eu/äu↔oi`, `ts↔tz`, `sh↔ch`, `qu↔kw/kf` (`0,25`) | `0,15–0,25` | beidseitig |
| **3↔2 & 3↔1** | `sch↔sh` (`0,20`) · `sch↔ch` (`0,30`) · `chs↔x` (`0,30`) · `sch(p\|t+Vokal/r)↔s` (`0,20` am Silbenanlaut nach 23 `SCHP_PREFIXES`, sonst `0,25`) | `0,20–0,30` | beidseitig |

### 5.3 Kandidaten-Generatoren in `SpellEngine.suggest`
1. **Curated Overrides (`kids_overrides.txt`):** Höchste Priorität; direkte Rückgabe ohne Rauschen.
2. **Grammatischer Splitter & Kontraktionen (`trySplitMergedWords` & `addColloquialContractionSplits`):**
   - 2- & 3-Wort-Phrasen (`garnicht`, `aufjedenfall`, `ausversehen`, `zu Ende`, `SHORT_RIGHT_SPLIT_WORDS` [`du, es, da, so`], geschützt gegen Nomen+Nomen, trennbare Verben, unflektierte Adjektive & `MAL_NOUN_MODIFIERS` [8], `NON_VERB_ST_STEMS` [16], `NON_VERB_EN_WORDS` [13]).
   - **Präposition+Artikel:** 14 `PREP_ARTICLE_CONTRACTIONS` (`mitm → mit dem`, `fürn → für einen`).
   - **`-s`-Klitika:** Pronomen (`dus/obs/wirs/wenns/weils/dasss`) + Verben (`habs → habe es`, `gehts → geht es`; `rank < 3.000` bzw. `< 1.000` bei `inputTitleCase`, plus Nomen-Homograph-Guard).
   - **`-ma` / `-mal`:** Sonderstämme `kuck/kuk/guk/kok → guck mal`, `kom → komm mal`, `wart → warte mal` + allgemeine Stämme (`rank < 35.000` bzw. `< 1.500` bei `inputTitleCase`).
   - **`-ste`/`-ßte` → `<verb> du` & `-stn`/`-ßtn` → `<verb> du denn`:** `rank < 35.000` bzw. `< 3.000` bei `inputTitleCase`.
3. **Anlaut-, Plural- & Kurzform-Kandidaten:**
   - **`trySchOnsetCandidates`:** `s- → sch-` vor `l/m/n/r/w` (`rank < 25.000`, `dist = 0.55`; plus Doppelfehler-Pass ab `withSch >= 6`, `d <= 0.75`, `rank < 15.000`) sowie vor Vokal (`rank < 15.000`, bei `inputTitleCase && lower(canon)` `< 3.000`, `dist = 0.82`).
   - **`addColloquialSingleWordCandidates`:** (a) 6 `IRGEND_SHORTFORMS` (`iwann/iwas/iwer/iwi/iwie/iwo`, `dist = 0.12`), (b) **morphologischer Plural `-e → -en`** (`len >= 5`, endet auf `-e`, nicht `-ee`, nicht `-ie` außer `-eie` → `Papageie → Papageien`, `Diamante → Diamanten`, `dist = 0.45`, wenn Singular & `-en`-Plural in `de_DE.dic`), (c) verschliffene Verb-Infinitive auf `-[huiäöür]n → -en` (`gehn → gehen`, `baun → bauen`, `dist = 0.30`, `rank < 8.000` bzw. `< 1.500` bei `inputTitleCase`).
4. **Teilwort-Reparatur (`trySplitCompoundCorrection`, `7..24` Zeichen, `k = 3 .. len - 3`):** Nur bei `!hasStrongFastMatch`; repariert die fehlerhafte Hälfte über `suggestPhonetic(..., allowLinearScan = false)` (`dist <= 1.35`), inkl. `-n → -en`-Infinitiv auf rechts (`zusammenbaun`) und `-z`/`-s`-Fugen-Reparatur auf links (`geburztag → Geburtstag`), mit Vorrang für `joinedLow` (Verben/Adjektive) und `joinedS`.
5. **Allgemeiner Wörterbuch-Stamm-Check (`isDirectDictionaryRoot`):** Erkennt echte `de_DE.dic`-Stämme außerhalb der Top-80k-Frequenzliste *(z. B. `Raclette`, `Croissant`, `Tiramisu`, `Baguette`)* bei 1-Zeichen-Löschung (`Racelette → Raclette`), fehlendem End-`e` (`Raclett → Raclette`) und `k↔c` (`Raklette → Raclette`). Da Hunspell-Kompositum-Halluzinationen (`getRoots().isEmpty()`) weiter geblockt bleiben, entstehen **0 Regressionen** auf den 300 Fantasienamen (**91,0 %** Ruhequote).
6. **Fast-Path & Hunspell-Fallback (`withSuggestibleEntryCache()`):** Bei starkem Fast-Match (`samePKey && dist <= 0.90`, `dist <= 0.80 && rank < 25.000`, `dist <= 1.00 && rank < 15.000` oder Split/SchOnset/Compound) sowie bei großgeschriebenen Fantasienamen-Endungen (`hasFantasyNameEnding`) wird Hunspell komplett übersprungen (`< 2 ms`, ~97 %). Sonst greift `new Suggester(dict).withSuggestibleEntryCache()` mit engem `20 / 15 ms`-Timeout *(inkl. Übernahme von `SuggestionTimeoutException.getPartialResult()`)*; Ergebnis landet unter Cache-Key `T:<lower>` / `L:<lower>` (max. `10.000` Einträge) im `suggestionCache` und wird über `applyInputCase` flackerfrei angezeigt.

### 5.4 Einheitliches Scoring, Secondary-Pruning & 6-stufige Abstention (`isConfidentSuggestion`)

<p align="center">
  <img src="screenshots/flowchart_cutoff.svg" alt="Cutoff-Limits, Namenschutz und Auswahl von 0, 1 oder 2-3 Vorschlägen" width="840"/>
</p>

- **Gesamtwert:** `score = dist + phoneticBonus + freqPen`
  - `phoneticBonus`: `-0.25` (`samePKey`), `-0.10` (`cologneCode`), `-0.15` (`isVowellessSingleVowelDrop` bei `dist <= 0.68`), `-0.10` (`schOnset`/`singleColloquial`), **`-0.30`** für exaktes `ss → ß` (außer Schweiz).
  - `freqPen`: `log10(rank + 10) * 0.16` (bei `rank >= 100.000`: `1.15`).
- **6-stufiger Namenschutz (`isConfidentSuggestion`, 92,7 % Ruhequote):**

| Stufe | Bedingung | Schwellenwert |
| :---: | :--- | :--- |
| **0** | Mehrwort-Vorschlag (`contains(" ")`) | immer zulässig |
| **1** | `inputTitleCase && hasFantasyNameEnding` (`-ia/-ir/-ax/-ix/-ox/-ex/-or/-ar/-an`, `-is` ohne `-nis/-eis/-ais`, `-us` ohne `-aus/-eus/-uss`, `-os` ohne `-los`, `-on` ohne `-tion/-sion/-zion`) | erfordert `isPhoneticOnsetPair`; `samePKey`: `< 15k, dist <= 0.85, ratio <= 0.18`; `< 10k`: `0.95 / 0.18`; `< 50k`: `0.75 / 0.14`; sonst `sameFirst && 0.65 / 0.12` |
| **2** | `inputTitleCase && !candCapitalized` | `samePKey`: `< 15k, dist <= 1.15` (`<= 0.85` bei `len <= 5`, sonst `ratio <= 0.24`); sonst `isPhoneticOnsetPair` + `< 10k: 1.25 / 0.22`, `< 50k: 0.90 / 0.16` |
| **3** | `samePKey` (normal) | `< 15k`: `dist <= 0.90` (`len <= 5`) / `1.25` (`len == 6`) / `1.50` (`len >= 7`, `ratio <= 0.24`); `< 50k`: `0.95 / 0.18` |
| **4** | Kurzes Top-1.000-Wort (`len <= 4`) | `dist <= 1.00` (`ws→was`, `ds→das`, `ic→ich`) |
| **5** | `inputTitleCase && !samePhoneticOnset` | `< 10k`: `dist <= 1.05 && ratio <= 0.20` |
| **6** | Standard-Fallback | `< 10k`: `1.85 / 0.31`; `< 50k`: `1.35 / 0.22`; `>= 50k`: `sameFirst` + (`len >= 9, |Δlen| == 1, 1.0 / 0.12` oder `samePKey: 0.65 / 0.12` oder `0.72 / 0.12`) |

- **Secondary-Pruning (Vorschlag #2 & #3):** Verwirft ferne Kurzwort-Trittbrettfahrer (`!samePKey && len <= 4 && dist > 1.05`, z. B. `tst → zu`). `maxRank`: `20.000` (#2) / `8.000` (#3), bei `len >= 6 && dist <= 1.05` bis `50.000` (`abgehot → abgeholt`). **5 `allowedGap`-Stufen:** `0.45` (`samePKey`-Homophone), `0.25` (sicheres #1 `dist <= 0.25 && samePKey && bestRank < 50k`), `0.60` (seltenes #1 `bestRank >= 50k`), `0.45` (`best.dist > 0.60`), sonst `0.42`.

---

## 6. Stufe 5: Freundlichkeits-Filter (`FamilyFriendlyFilter.java`)

- **Modi:** `ALL` (Stufe 1 `INSULT` + Stufe 2 `SWEAR`), `INSULTS_ONLY` (nur Stufe 1), `OFF`.
- **Stufe A (Orthografie & Phrasen):** `canonicalize` (`ß→ss, ä→ae, ö→oe, ü→ue`), `expandOrthographicVariants` (`collapseRuns` ab `len >= 4` auf 1- und 2-Zeichen-Ziele + gemischtes Buchstaben-Zahlen-Leetspeak `0→o/u, 1→i, 3→e, 4→a/u, 5→s, 7→t`), `normalizePhraseBody` (normalisiert Token in Phrasen inkl. `fik/figg→fick`, `fck/fuk→fuck`, `verpis→verpiss`, `frese→fresse`, `kil→kill`).
- **Stufe B (Lautskelett `swearSkeleton`, nur ab `raw.length() >= 4` und `!benignWordVeto.test(raw)`):** `HURENSOHN_VARIANT`-Regex, `FICK_SKELETON_VERB`, `FUK_SKELETON_ENG`, Groß-`S` für `sch/sh` (trennt `sit` vs. `shit`), `chs/xx→x`, `ck/gg→k`, `tz/dz→z`, `ai/ay→ei`, `mb→mp`, Anlaut `v→f` vor `o/e` (`len >= 5`), `aSloc/arsloc→arSloch`, `-rd→-rt` (`len >= 7`), `keepShortTt` für `len <= 5` (schützt `Nuten`), Ausschluss von `titten` aus `INSULT_SKELETON_EXACT`, `foz`-Onset-Guard (`fotz/fodz/votz/vodz`, schützt `fozil`) und `cand.length() >= 5` für 3-Zeichen-Präfixe (`foz`, `wix`).

---

## 7. Stufe 6: Tipp-Timing, UI-Helfer & Eingabefelder (`ui/`)

### 7.1 Asynchrones Tipp-Timing (`AsyncSpellTracker.java`)
- Ein gemeinsamer Daemon-Thread (`DEBOUNCE_MS = 35 ms`, 0 ms Render-Thread-Lag) versorgt Chat, Schilder, Bücher und Amboss mit einem gemeinsamen gleitenden Tipptempo (`avgKeystrokeMs = avgKeystrokeMs * 0.8 + dt * 0.2` für `40..1.500 ms`, Start `450 ms`).
- `currentTypingPauseMs() = Math.min(1_000L, Math.round(avgKeystrokeMs * 1.5))`: Popups, Unterstreichungen (`isActivelyTyping`) und Freundlichkeits-Hinweise (`visibleWarning`) erscheinen erst nach Leer-/Satzzeichen oder Ablauf dieser Pause.

### 7.2 Chat-Helfer (`BeeChatBar.java`, `BeeShortcutKeys.java` & `ChatComponentMixin.java`)
- **Spalten-Layout, Regel-Hinweise & Tastenkürzel (100 % ohne Maus, 0 `Tab`- & `Enter`-Konflikte):** `buildWordColumns` (max. 3 Spalten, Kosten `cursorDistance * 0.8 + overlap * 2.5`, 1D Pool-Adjacent-Violators, `computeAvailableBounds` für Mod-Kompatibilität; angepinnte Fokus-Spalte wird niemals verdrängt). **`Tab`** gehört vollständig Minecrafts eigener Spieler-/Befehls-Vervollständigung; **`Strg + Enter`** bleibt bewusst unbelegt *(kein versehentliches Absenden)*. **Einheitliche Tastatursteuerung über `BeeShortcutKeys.java`:**
  - **Primärer Einzel-Fix (`Strg + Tab` plattformübergreifend · `Strg + Leertaste` Win/Linux · `Strg + .`):** Prüft zuerst sichtbare Caps-Lock- (`[Klein machen]`) und Zeichenflut-Banner (`[Kürzen]`), sonst das cursor-nächste sichtbare Wort *(1 Vorschlag → sofort ersetzen bei voller Cursor-Erhaltung; 2–3 Vorschläge → ruhiger **Tastatur-Fokus** auf genau dieser Spalte mit `▸`-Markierung und Einzeilen-Legende `↑↓ / 1–3 · Enter · Entf · Esc`, `↑`/`↓` geklemmt ohne verwirrendes Umklappen, `←`/`→` wechselt Spalte, `Entf` überspringt das Wort für diese Nachricht, `Esc` schließt nur den Fokus; `ChatScreenMixin.charTyped` schluckt die nachlaufende Ziffer nach `1/2/3`, kein Auto-Trap zum nächsten Wort)*. `Strg + Tab` wird stets konsumiert, damit `Screen.keyPressed` nie den Fokus vom `EditBox` wegspringt.
  - **Expliziter Batch-Fix (`Strg + Shift + Tab` / `Strg + Shift + Leertaste`):** Korrigiert alle sichtbaren, nicht übersprungenen 1-Vorschlag-Wörter in einem atomaren Undo-Schritt.
  - **Direktwahl & ruhiges `Strg`-Live-Peek:** Im Kinder-Alltag stehen **keine** dauerhaften Ziffern auf den Chips; erst beim gedrückten **`Strg`** (`BeeShortcutKeys.isControlPeekHeld`, `!AltGr`) oder im Tastatur-Fokus erscheinen `1 / 2 / 3` exklusiv in der einen aktiven Spalte (`Strg + 1 / 2 / 3`).
  - **Lokales Undo (`Strg + Z` / macOS `Cmd + Z`, bis 8 Schritte):** Stellt Text + Cursor exakt wieder her, setzt rückgängig gemachte Wörter auf `ignoredIssuesInCurrentMessage` *(damit der nächste Quick-Fix sie sauber überspringt)* und entfernt versehentlich per Schnell-Merken gespeicherte Wörter direkt wieder aus `woerter.txt`.
  - **Kindersicheres Opt-in „Schnell-Merken“ (`ModConfig.quickRememberInChat = false`):** Kein sichtbarer `+`-Button im Chat! Erst nach bewusstem Aktivieren in den Einstellungen (`Schnell-Merken: AN`) erlauben **Rechtsklick auf eine Spalte**, **`Strg + +`** *(DE `KEY_RBRACKET` / US `KEY_EQUALS` / Numpad `+`)* oder **`Shift + Entf`** im Fokus das Speichern in `woerter.txt` — streng abgesichert durch `SpellEngine.canQuickRememberIssue(issue)` *(sperrt nahe Laut-Tippfehler wie `heuser`/`spilen`/`fil`, Overrides, `[force_flag]`, Kontextregeln, Komposita, Space-Shifts & `FamilyFriendlyFilter`)*.
  - Bei Kontext-Regeln (`issue.ruleId() != null`) erscheint `ruleHint` in ruhigem Himmelblau (`0xFF7DD3FC`) im `11px`-Kopfbereich plus **`[?]`** (Hover = Merkregel aus `ClozeTrainer`, Klick = direkter Sprung in `BienenHeftScreen(parent, ruleId)`). Biene-Icon: Links = Heft, **Mitte = `WordListScreen`**, Rechts = Einstellungen.
- **Render-Ebenen (`ChatScreenMixin` & `GuiMixin`):** `ChatScreenMixin` rendert `BeeChatBar` gezielt vor `CommandSuggestions.extractRenderState` (und lässt `CommandSuggestions.mouseClicked` Vorrang), damit Tab-Vorschläge immer über der Biene liegen. `GuiMixin` (`priority = 2500`, `@At("TAIL")` von `Gui.extractRenderState`) rendert `BeePraiseToast` im obersten Stratum (`g.nextStratum()`) sichtbar vor F3 & MiniHUD.
- **2×-Enter-Pause (`Category.INSULT`) & `[?]`-Info-Karten:** Bei direkten Beleidigungen (Stufe 1) und aktivem Filter (`ALL`/`INSULTS_ONLY`) fängt das 1. `Enter` die Nachricht 10 s lang ab (*„Wirklich so senden?“*, aktiv sowohl im Normal- als auch im `selfTypeMode`); das 2. `Enter` auf demselben Text sendet normal. Alle Chat-Helfer-Banner (Spam, Ungeduld, Zeichenflut, Freundlichkeit `INSULT`/`SWEAR`) tragen rechts ein kleines **`[?]`** mit empathischer Perspektivwechsel-Info-Karte.
- **Caps-Lock-Helfer & Zeichenflut-Kürzer (`ChatTextHelpers.java` + `BeeChatBar.java`):** Alle reinen String-Helfer (`isAccidentalCapsLock`, `isCharacterFlood`, `shortenCharacterFlood`, `collapseFallbackLetterRuns`) liegen UI-frei in `core/ChatTextHelpers.java` und sind direkt in JUnit getestet.
  - **Caps-Lock (`isAccidentalCapsLock`):** Ab `>= 8` Buchstaben und `>= 75 %` Großbuchstaben — zieht bekannte MC-/Chat-Akronyme (`GG, WP, AFK, BRB, CU, GLHF, PVP, TNT, XP, …`) und Online-Spielernamen (`Hi ALEXCRAFT`) vorab aus der Zählung ab (`0,0 % FPR`). `[Klein machen]` nutzt `restoreNaturalCasing` (**99,2 %** Wort-Genauigkeit inkl. Schweizer `ss`).
  - **Zeichenflut (`isCharacterFlood` & `shortenCharacterFlood`):** Maskiert URLs/Waypoints/MiniMessage vorab (`#000000` bleibt intakt), ignoriert Ziffern (`1000000 Taler`, `x 1000 z 2000`) und normale 3-Punkt-Ellipsen (`...`) und zählt `excessOverTwo >= 4` pro Wort statt satzweit (`0,0 % FPR`, `100,0 %` exakte Wiederherstellung auf 100 Blind-Wörtern).
- **Spam- & Gedulds-Hinweis (`detectMultiMessageSpamHint` + `ChatComponentMixin`):** Wiederholung (`>= 8` Zeichen innerhalb von 3 min, auch über `???`), Schnellfeuer (`>= 3` Nachrichten in 10 s) sowie ungeduldige `?`/`???`-Pings innerhalb von 90 s nach eigener unbeantworteter Nachricht *(zurückgesetzt, sobald ein anderer Spieler schreibt; ein vergessenes `?` nach einer Frage ohne `?` bleibt ruhig)*.

### 7.3 Schilder, Bücher & Amboss (`cfg.enableSigns`)

Alle drei Eingabefelder nutzen dieselben konflikt- und `AltGr`-freien Tastaturkürzel über `BeeShortcutKeys` (**`Strg + Tab` / `Strg + Leertaste` / `Strg + .`** übernimmt Vorschlag #1, **`Strg + 1 / 2 / 3`** wählt gezielt, **`Strg`** gedrückt blendet per Live-Peek `1/2/3` ein, **`Strg + Z` / `Cmd + Z`** macht die letzte Ersetzung rückgängig — am Amboss inkl. sofortigem Ausblenden für absichtlich beibehaltene Fantasienamen):

| Komponente | Besonderheiten |
| :--- | :--- |
| **`BeeSignBar`** | 4 Tracker (alle 4 Schildzeilen), aktive Zeile zuerst + Fallback mit `"Zeile N: "`, gelbe/korallrote Wellenlinien direkt auf dem Schild (`renderUnderlines`), Tastatur-Support über `AbstractSignEditScreenMixin`. |
| **`BeeBookBar`** | 1 Tracker pro Buchseite, `resetPause = true` beim Umblättern, zeigt jüngsten Fehler der aktuellen Seite, Tastatur-Support über `BookEditScreenMixin`. |
| **`BeeAnvilBar`** | Zentriert über `AnvilScreen`, still bei leerem Slot oder unverändertem `defaultItemName`, erzwingt **`MAX_ANVIL_NAME_LENGTH = 50`**, 1-Klick-Ausblenden (`×`) für eigene Item-/Haustiernamen, Tastatur-Support über `AbstractContainerScreenMixin` *(nur wenn `nameBox.isFocused()`)*. |

---

## 8. Stufe 7: Dynamisches Lernen, Wortverwaltung & Bienen-Heft

- **`NicknameMemory.java` & `NicknameStore.java`:** Lernt Spitznamen persistent ab 2 Gruß-Beobachtungen (`18` strong / `19` live Cues inkl. `du`; Veto: `samePKey && rank < 15k`, `rank < 3k → dist > 1.05`, sonst `dist >= 0.95`; live `dist >= 0.75`; Cap `64` Session-Nicks) + Direkt-Lernen verifizierter Chat-Absender (`observeIncomingChat`), inkl. Live-Entfernen & manuellem Hinzufügen in `namen.json`.
- **`ServerVocabMemory.java` & `ServerVocabStore.java`:** Zweistufig mit strikter Datenschutz-Trennung:
  - **100 % RAM-only (nie auf Disk, sofort geleert bei Server-Wechsel):** `sessionSenderAccuracy`, `sessionServerWordVotes`, `sessionServerWordCapitalized`, `sessionBlockedTerms`.
  - **Anonym persistiert (`config/buchstabierbiene/server_vocab.json`):** pro SHA-256-gehashtem Server (`srv_<16 hex>`, max. `16` Server LRU, `MAX_TERMS = 128`) nur die bestätigten Begriffe (`SERVER_UI = 1.5`, `CHAT_CONSENSUS = 1.0`, Cap `3.0`, Refresh `+0.5` auch bei Kleinschreibung für bereits gelernte Wörter) + `activeDays` & `observedMessages`.
  - **Aktivitäts-Zerfall & Schwellen:** `effectiveSteps = min(ΔactiveDays / 20, ΔobservedMessages / 1200)`, `w = weight * 0.5^effectiveSteps` (+ Langzeit-Aufräumen ab `180` inaktiven Tagen). `w >= 0.50` = direkt akzeptiert; `0.25..0.50` = weicher Namenschutz (`isSoftProtectedServerTerm` in `isConfidentSuggestion`); `< 0.25` = automatisch gepruned. `isSafeCandidate` schützt gegen 2-Wort-Splits, deutsche Alltagswörter und MC-/Allowlist-Tippfehler (`Villager`, `Creative`, `Amboss`, `Reparatur`).
  - **Stiller Server-Plugin-Filter & isolierte ALL-CAPS-Kürzel (`sessionPluginTerms`):** `ServerContextScanner` sammelt beim Command-Tree-Scan Plugin-Namespaces (`<plugin>:<cmd>`, `3..24` Z.) und lange Root-Befehle (`5..22` Z.) in ein rein flüchtiges Accept-Only-Set (`sessionPluginTerms`, Alltagswort-Guard `rank < 5k && dist <= 0.85`, wird **niemals** als Vorschlag generiert!). Isolierte 5–6-Buchstaben-ALL-CAPS-Kürzel (`CNAST`, `HTTPS`, `MYSQL`) im normalen Satz werden ebenfalls still übersprungen (`looksLikeAcronym`).
- **`WordListScreen.java` („Wörter & Namen“):** 3 Honig-Tabs (`Eigene Wörter` → `woerter.txt` live inkl. `FamilyFriendlyFilter`-Check, `Server-Begriffe` mit Herkunft/Status/`[★ Dauerhaft]`/`[×]`-Sitzungssperre, `Spitznamen` inkl. Session-Promote & Entfernen); erreichbar über Mittelklick auf Biene, `ModConfigScreen` & `BienenHeftScreen`.
- **`BienenHeft.java`, `ClozeTrainer.java` & `BienenHeftScreen.java`:**
  - **Faires, anfängerfreundliches Sterne-System (`★`) & Langzeit-Spaced-Repetition:** `recordImproved` = `0 ★ / 0 Waben` *(ab **2 Bienenstreifen** filtert `GermanPhonetics.isPureKeyboardSlip` einmalige reine Tastatur-Flüchtigkeitsfehler — 1-Zeichen-Leerzeichen-Verschieber wie `da sist → das ist`, 1 Dreher ohne `ei↔ie`/`eu↔ue`, 1 lautlich fremde QWERTZ-Nachbartaste `cost == 0.72` oder 1 Fat-Finger-Nachbartaste ohne Doppelbuchstaben/`h`/`ck`/`tz` — über einen RAM-Puffer, sodass sie erst beim 2. Mal ins Heft gelangen bzw. ein gemeistertes Wort zurückstufen)*. **5 fehlerfreie Chat-Nachrichten sammeln** (`>= 3` Wörter, **kein Reset bei einem Tippfehler**, Duplikat-Schutz, dauerhaft gespeichert, max. `3×/Tag = 6 ★/Tag`) → **`+2 ★`**; **Tages-Start-Stern (`+1 ★`, 1×/Tag)** für die erste abgeschlossene Übung des Tages (unfarmbar); **Übungswort frei im Chat** = `+1 Wabe, +1 ★` (`max. 5 ★/Tag`, Langzeit-Cooldown `0 s / 15 min / 12 Std.`); **Wort-Üben im Heft** (`Schau – Merk – Tipp!`) füllt Waben `1..3` mit denselben Langzeit-Intervallen (`0 s / 15 min / 12 Std.`) und vergibt **`+1 ★` Fleiß-Stern je 3 geübte Waben** (`max. 2×/Tag`) sowie **`+2 ★` beim Meistern (`3/3`)** (`max. 3×/Tag`).
  - **`ClozeTrainer.java` & Tab `Training`:** **27 Regeln** (`17` Verwechslungspaare + `10` Grundschul-Laut-/Merkregeln) mit **190 Minecraft-Lückensätzen** *(CH-bewusst, `ss_sz` im Schweiz-Modus ausgeblendet, Breite-zuerst-Sortierung mit Chat-Regeln vorne, 2-Spalten-Kartenraster + Filter `Alle / Wort-Paare / Lautregeln`, neutrales goldenes `?` statt `____`)*; **5-Satz-Honigrunde** belohnt immer das Dranbleiben (`4–5/5 → +2 ★`, `0–3/5 → +1 ★`) & Einzel-Regel-Übung mit dynamischer Satz-Anzahl (**3 → 4 → 5 → 6 Sätze**, Schwelle `n-1`, kein Waben-Abzug bei Nicht-Bestehen), Langzeit-Spaced-Repetition (`0 s / 15 min / 12 Std.` bis Wabe `3/3`) sowie unbegrenzt hochlevelbarer Funkel-**Meisterwabe** (**`✦1 → ✦2 → ✦3 …`**, Cooldown `3 / 7 / 14 Tage`; `+1 ★` für Stufe `1–2`, **`+2 ★`** ab `✦1+`; gemeinsames Tagescap `6` belohnte Trainingsrunden/Tag; erneute Chat-Treffer setzen sanftes `needsReview`/`Nochmal?` ohne Waben-Verlust).
  - **Schulhalbjahres-Rang-Leiter (`0 → 450 ★` + Prestige):** **12 Bienenstock-Ränge** — `Kleine Biene (0)` → `Nektarsucher (6)` → `Honigsammler (16)` → `Wort-Entdecker (30)` → `Blütenflieger (50)` → `Satz-Baumeister (75)` → `Super-Biene (110)` → `Honig-Profi (155)` → `Waben-Meister (210)` → `Silberbiene (280)` → `Schreib-Champion (360)` → `Goldene Biene (450 ★, ~1 Schulhalbjahr)` — danach endlos **`Goldene Biene II, III …`** alle `+100 ★`. `.txt`-Export inkl. Regel-/Trainingsbilanz, Fortschritts-Übersicht & Eltern-Lob-Ideen.

### 8.1 3 Bienenstreifen — Mitwachsende Tipp-Stufen (`LearnerProfile.java` & `LearnerProfileStore.java`)

Reine Java-Komponente ohne Minecraft-Abhängigkeiten, die die Tipp-Tiefe automatisch an die beobachtete Basis-Rechtschreibsicherheit des Kindes anpasst — **ohne Noten, ohne Fehlerprozente in der UI und ohne Speicherung von Chat-Texten**. Im Spiel sind die vier Begriffswelten sauber getrennt: **Honigwaben** (`⬡⬡⬡` → Funkel-Meisterwabe `✦1, ✦2 …`) stehen einheitlich für den Fortschritt pro Wort & Sprachregel, **Sterne (`★`)** als Sammelpunkte für den Rang, **3 Bienenstreifen** *(eigenes gold-schwarzes 3-Streifen-Symbol via `BeeSprite.drawBeeStripes`)* für die mitwachsende Tipp-Tiefe und **12 Bienenstock-Ränge** (`0 → 450 ★` + `Goldene Biene II, III …`) als Langzeit-Titel.

- **Wortgewichtete, bias-korrigierte EWMA (rein aktivitätsbasiert → 100 % ferieninvariant):**
  - Beobachtet nur eigene gesendete Nachrichten ab `MIN_QUALIFIED_WORDS = 2` Wörtern.
  - **Anti-Bias-Erfassung (`BeeChatBar`):** `basicErrors = assistedBasic + unresolvedBasic` — 1-Klick-Korrekturen während des Tippens werden mitgezählt, sodass sie die Basisfehlerquote nicht künstlich drücken und die Stufe nicht verzerren.
  - Gewicht pro Nachricht: `w = min(wordCount, MAX_EWMA_WORDS_PER_MSG = 20)`, `decay = WORD_DECAY^w` mit **`WORD_DECAY = 0.990`**.
  - Update: `ewmaRawSum = decay * ewmaRawSum + (basicErrors / wordCount) * w`; `ewmaWeightSum = decay * ewmaWeightSum + w` *(Cap `MAX_EWMA_WEIGHT = 120.0`)*; `ewmaBasicErrorRate = ewmaRawSum / ewmaWeightSum` *(Startwert `0.10`)*. Da kein Wanduhr-Zerfall stattfindet, ändern selbst 21 Tage Sommerferien die Stufe nicht.
- **Hysterese, Mindest-Volumen, 2-Tages-Demote-Schutz & Same-Day-Lock:**

| Übergang | EWMA-Schwelle | Min. Nachrichten / Wörter | Streak | Cooldown | Zusatzschutz |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **`1 → 2 Bienenstreifen`** | `<= 5,5 %` (`0.055`) | `12` Msgs / `40` Wörter | `6` | `12` Msgs | `Same-Day-Demotion-Lock` |
| **`2 → 1 Bienenstreifen`** | `>= 9,5 %` (`0.095`) | — | `18` | `20` Msgs | `msgRate >= 9,5 %` + **`>= 2` Kalendertage** (`DEMOTE_MIN_EVIDENCE_DAYS = 2`) |
| **`2 → 3 Bienenstreifen`** | `<= 1,8 %` (`0.018`) | `35` Msgs / `160` Wörter | `10` | `20` Msgs | `Same-Day-Demotion-Lock` |
| **`3 → 2 Bienenstreifen`** | `>= 5,0 %` (`0.050`) | — | `18` | `20` Msgs | `msgRate >= 5,0 %` + **`>= 2` Kalendertage** (`DEMOTE_MIN_EVIDENCE_DAYS = 2`) |

  - **Schutz gegen „müde Abende“:** Nur Nachrichten mit echter Basisfehlerrate `msgRate >= demoteRate` zählen als Demote-Evidenz (eine fehlerfreie Erholungsnachricht am Folgetag kann niemals eine Rückstufung auslösen!), und erst ab `>= 2` verschiedenen Kalendertagen darf abgestuft werden.
  - **Same-Day-Lock:** Nach einer Rückstufung (`lastTransitionWasDemotion && dateStr.equals(lastTransitionDate)`) ist ein sofortiges Zurückspringen am selben Tag gesperrt (verhindert Ping-Pong).
  - **Pädagogisches UX:** Erstmaliges Erreichen eines neuen Bienenstreifens (`promoted && firstTimeReached`) zeigt einen einmaligen, warmen `BeePraiseToast.forLevelUp(level)` mit leiser Melodie; Rückstufungen erfolgen **komplett still**.
- **17-Regel-Tier-Mapping & Zusammenspiel mit `Strictness`:**
  - **`1 Bienenstreifen · Basis-Entdecker` (`DISCOVERER`):** Nur Basis-Phonetik/Tippfehler & `tryJoinCompound` (getrennte Komposita mit Tippfehler); `tryContextualWordFix` & `tryJoinValidCompound` bleiben still.
  - **`2 Bienenstreifen · Sicherer Schreiber` (`PRACTICED`):** + **8** zentrale Regeln: `sahen_sachen`, `du_verb`, `seid_seit`, `tot_tod`, `wieder_wider`, `viel_fiel`, `war_wahr`, `mehr_meer`.
  - **`3 Bienenstreifen · Sprach-Profi` (`LANGUAGE_PRO`):** + **9** feinere Satzregeln (`wir_verb`, `ihr_verb`, `man_mann`, `den_denn`, `wen_wenn`, `im_ihm`, `in_ihn`, `das_dass`, `ist_isst` — gesamt **17**) sowie `tryJoinValidCompound` (`isValidCompoundJoinEnabled(effLevel) := effLevel >= 3`). Unbekannte nicht-leere `ruleId`s fallen sicher auf 3 Bienenstreifen zurück.
  - **Effektive Stufe (`LearnerProfile.effectiveLevel`):** `STRICT` → immer **3 Bienenstreifen** (`3`); `!adaptiveScaffolding` → `RELAXED ? 2 : 3`; `adaptiveScaffolding` → `RELAXED ? min(2, profileLevel) : profileLevel`. In `ModConfigScreen` jederzeit umschaltbar (`Mitwachsende Tipps: AN/AUS`) und per 2-Klick-Bestätigung zurücksetzbar (`Zurücksetzen → Wirklich?`).
- **Migration & Datenschutz-Persistenz (`config/buchstabierbiene/learner_profile.json`):**
  - Bestehende Bienen-Heft-Nutzer mit `>= 5` gemeisterten Wörtern oder `>= 2` gemeisterten Regeln starten sanft auf **2 Bienenstreifen** (`PRACTICED`), neue Nutzer auf **1 Bienenstreifen** (`DISCOVERER`).
  - Atomares Speichern (`tmp` + `REPLACE_EXISTING`) über `LearnerProfile.Snapshot` (`schemaVersion = 1`): enthält **ausschließlich** numerische Zähler, 5 whitelisted `ErrorCategory`-Enums (`BASIC_PHONETIC`, `COMPOUND_JOIN`, `CASE_SPLIT`, `CONFUSION_PAIR`, `VERB_CONJUGATION`) und ISO-8601-Daten — **niemals** Chat-Texte, Einzelwörter, Spielernamen oder Server-IDs. Beim Laden werden korrupte Werte, `NaN`/`Infinity` oder unbekannte Keys defensiv geklemmt/verworfen.

### 8.2 Fortschritts-Aggregation, Schreib-Sicherheit & Eltern-Lob-Export (`ProgressStats.java`, `BienenHeft.java`, `BienenHeftScreen.java`)

- **Tages-Speicherung (`DailyProgress` in `heft.json`, Rolling 366 Tage):** Pro ISO-8601-Datum (`YYYY-MM-DD`) speichert `heft.json` ausschließlich numerische Fortschrittszähler *(inkl. geschriebener Wörter & bias-bereinigter Basis-Sicherheit sowie `cleanMessages`, `improvedWords`, `masteredWords`, `clozeRounds`, `wordPractices`, `beesEarned`, `activeLevel` — ohne Chat-Texte)*. `ProgressStats.pruneOlderThan(map, today)` bereinigt Einträge älter als `today.minusDays(365)` (inklusives 366-Tage-Fenster) sowie ungültige Keys.
- **Responsives Bienen-Heft (`BienenHeftScreen`):** Skaliert auf großen Desktop-Bildschirmen automatisch auf **`404 × 296 px`** *(mehr sichtbare Zeilen/Karten und ein doppelt so hoher Graph mit `~111 px`)* und bleibt auf kompakten Auflösungen bis **`480 × 270 px`** weiterhin zu **100 % scrollfrei**.
- **4. Tab `Fortschritt` in `BienenHeftScreen`:**
  - **Klickbare Bienenstreifen-Karte (`Info ›`) → Erklärseite „Deine 3 Bienenstreifen“:** Gold-schwarzes 3-Streifen-Emblem (`BeeSprite.drawBeeStripes`, `24×10 px` — visuell klar getrennt von den Sechseck-Honigwaben für Wörter/Regeln) + Stufen-Label (`1 / 2 / 3 Bienenstreifen`) + Modus-Pill (`Automatisch` / `Fest gewählt`). Ein Klick auf die Karte öffnet eine eigene kindgerechte Übersicht, die alle 3 Bienenstreifen klar erklärt (`Du bist hier!`, ganz ohne Noten).
  - **Primärer Graph „Schreib-Sicherheit“ (`X von 100 Wörtern auf Anhieb richtig`):** Visualisiert die inverse Basis-Fehlerrate inkl. 1-Klick-Anti-Bias bewusst **positiv herum** (*steigend = besser*, niemals Rotstift, Schulnoten oder rote Nullen).
    - **Feinere Zeitauflösung (`ProgressStats.Range`):** **`7 Tage`** (`7` Tagespunkte), **`30 Tage`** (**`15 × 2`-Tages-Punkte**), **`1 Jahr`** (**`26 × 14`-Tages-Punkte** für eine seidenweiche Schuljahres-Kurve), **`Gesamt`** (2×2-Meilenstein-Übersicht inkl. **geschriebener Wörter** & **fehlerfreier Nachrichten**).
    - **Kurven-Schutz & Meilensteine:** **Adaptive Y-Achse** (`yMin..100 %`), **Mindestwortzahl pro Kurvenpunkt** (`8 / 10 / 15` Wörter gegen Ausreißer), **gestrichelte Ferien-/Ruhebrücke** *(kein Abfall auf `0` an Ruhe- oder Ferientagen)* sowie **goldene Diamant-Markierungen** bei Bienenstreifen-Aufstiegen.
  - **4 klickbare Stat-Kacheln (1-Klick-Graph-Wechsel):** Klick auf **`Sicherheit`** *(grüne Kurve)*, **`Sterne ★`** *(Honig-Balken)*, **`Gemeistert`** *(Lavendel-Balken)* oder **`Geübt`** *(Himmelblau-Balken)* wechselt den Graphen direkt mit 1 Klick; Ruhetage in den Balkenansichten erscheinen als sanfte Creme-Punkte (`0xFFE5D5B5`, Tooltip *„Ruhetag — Pausen gehören zum Lernen!“*) mit immer ermutigendem Fußsatz (`encouragingFooter`).
- **Erweiterter `.txt`-Export (`bienen-heft-uebersicht.txt`):** `ProgressStats.buildExportProgressSection` ergänzt eine kompakte Fortschritts-Tabelle (`7 Tage / 30 T. / 12 Mon. / Gesamt`), die 7-Tage-ASCII-Honig-Woche (`[#####     ]`, Ruhetage als `· (Ruhetag)`) sowie 2–4 konkrete **Lob-Ideen für Eltern** (`buildParentPraiseIdeas`, abgeleitet aus gemeisterten Wörtern, fehlerfreien Nachrichten, freiwilligen Übungen & Tipp-Stufe).
