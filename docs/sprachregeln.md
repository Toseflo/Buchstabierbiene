# Sprachregeln & Phonetik-Architektur im Detail

Technische Entwickler-Referenz: **welche Sprach-, Phonetik-, Kontext- und UI-Regeln an welcher Stelle im Code greifen**, welche exakten Kosten und Schwellenwerte gelten und wie Fehlkorrekturen (*False Positives*) verhindert werden.

*(Für einen kompakten, code-freien Überblick siehe **[wie-die-biene-denkt.md](wie-die-biene-denkt.md)** · Zurück zur **[README](../README.md)**.)*

> **Reproduzierbare Benchmarks:**
> 1. **3.945 ungesehene Blind-Wörter** über **16 Fehlerkategorien** (`Random(42)` aus den Top 15.000 Alltagswörtern, `4–14` Buchstaben, je bis zu 250 Mutationen ohne feste Direkt-Korrekturen): **91,8 % Top-1 / 96,5 % Top-3**, `ß → ss` **99,5 %**, `schp/scht/-a` **98,8 %**, Hyperkorrektur **99,2 %**, Doppelfehler **85,2 %**, `s- → sch-` **75,6 %**, Antwortrate **99,5 %**.
> 2. **600 Minecraft- & Chat-Begriffe** (440 Blöcke/Items/Mobs aus `1.0–26.4` + 160 Chat-Wörter): **100,0 %** akzeptiert *(abgeglichen gegen offizielle `de_de.json` bis `26.4.1` „Deep Freeze“)*.
> 3. **300 Phantasie-, RPG- & Server-Weltennamen:** **92,7 %** (`278/300`) Ruhequote ohne Rate-Popup.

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
| `allowlist_chat.txt` | **307** | Chat-Grüße, Kürzel, Kosenamen & Jugendsprache (`1` suggestable). |
| `allowlist_minecraft.txt` | **529** | Minecraft `1.0–26.4` („Deep Freeze“), Verzauberungen, PvP, Denglisch-Verben & Modi (`350` suggestable). |
| `allowlist_kids_world.txt` | **52** | Kinder-Lebenswelt, Spiele & Hobbys (`42` suggestable). |
| `allowlist_english_short.txt` | **95** | Erlaubte kurze 3–4-Buchstaben-Englischwörter (`nice`, `cool`, `game`, `mace`, `raid`; `0` suggestable). |
| **Allowlist gesamt** | **983** | **393** großgeschriebene Nomen `>= 5` Zeichen landen zusätzlich in `suggestableAllowlistTerms` (via `addOrBoostWord` mind. Rang `14.000` im Phonetik-Index + Erstglied für Hybrid-Komposita). |
| `kids_overrides.txt` | **79** | Feste Direkt-Korrekturen (`falsch = richtig`) in **4 Blöcken**: (1) ultrakurze 2–4-Buchstaben- & Dialektformen (`is→ist`, `wat→was`, `dat→das`, `tüs→Tschüss`), (2) extreme Verzerrungen (`insoldi→Entschuldigung`), (3) kurze *False Friends* (`kuken→gucken, Küken`, `hols→Holz, hol's`), (4) Umgangssprache-Kürzungen für `Streng` (`aso`, `bissel`, `eigl`, `funst`, `garnix`, `hamwa`, `isser/isses/isso`, `naja`, `simma`, `trz/trzd/tzd`). |
| `colloquial_modes.txt` | **154** | `[relaxed_only]` (**21**), `[strict_disallowed]` (**73**), `[force_flag]` (**43**, z. B. `halo`, `gros`, `heist`, `spas`, `letzen`), `[prefer_capitalized]` (**17**, u. a. `Zeit`, `Angst`, `Wand`, `Schaufel`, `Vögeln`-Schutz). |
| `blocked_suggestions.txt` | **487** | `[contains]` (**28**, `len >= 5`), `[prefixes]` (**183**, `len >= 3`), `[exact]` (**276**). `GermanPhonetics.isBlockedSuggestion` prüft bei Mehrwort-Vorschlägen jedes Teilwort einzeln, delegiert zusätzlich an `FamilyFriendlyFilter.check` und sperrt durchgehend in `addWord`, `addOrBoostWord`, `suggest`, `trySchOnsetCandidates`, `tryJoinCompound`, `tryJoinValidCompound`, `trySplitMergedWords`, `addColloquialSingleWordCandidates` & `addColloquialContractionSplits`. |
| `unfriendly_filter.txt` | **136** | **Stufe 1 (`INSULT`, 110):** 79 `[insult_exact]`, 17 `[insult_prefixes]`, 14 `[insult_phrases]`. **Stufe 2 (`SWEAR`, 26):** 18 `[swear_exact]`, 8 `[swear_prefixes]`. |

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
   - Überspringt Inline-Befehle (`"nutz /plot"`), Einzelbuchstaben, Ziffern/Spielernamen mit Ziffern (`Alex99`), Nicht-Standard-Latein (`isStandardLatinLetter`: ASCII + `U+00C0..U+00FF` ohne `×`/`÷` + `ẞ`; filtert Small-Caps `ɪᴄʜ` & punktloses `ı`), Fragmente direkt neben dekorativen Unicode-Symbolen (`isDecorativeSymbol`: `OTHER_SYMBOL`, `MATH_SYMBOL`, `PRIVATE_USE`, Surrogates `> 0x024F`, z. B. `k☠mmt`), kurze Großbuchstaben-Kürzel `<= 4` Zeichen (`AFK`, `PVP`, `TNT`) sowie Lacher (`LAUGH_PATTERN`: `haha`, `hehe`, `jajaja`, `lolll`, `xDDD`). Binnen-Apostrophe (`'`/`’`) vor Buchstaben bleiben im Token (`geht's`).
3. **Asymmetrische Buchstabendehnung (`isStretchedRun` & `unstretchCandidates`):**
   - **Vokale:** `run >= 3` immer Dehnung; `run == 2` nur **am Wortende** (`dankee`, `helloo`, `jaa`) oder im Wortinneren für `i, u, ä, ö, ü` (`neiin`, `guute`). Doppeltes `aa`, `ee`, `oo` im Wortinneren gilt erst ab **`run >= 3`** als Dehnung, damit echte Rechtschreibfehler (`Schaaf`, `geehn`) nicht entdehnt werden.
   - **Konsonanten:** Am Wortende ab **`run >= 3`** (`neinnn`, `mannn`), im Wortinneren erst ab **`run >= 4`** (`immmer`).
   - `unstretchCandidates` liefert bis zu 3 Kandidaten (`smart`, `one`, `two`); in `isAccepted` sind `[force_flag]` (`haloo ≠ halo`) und im Modus `Streng` `[strict_disallowed]` (`achsooo`) vom Entdehnungs-Bypass ausgeschlossen.
4. **Spielernamen-Extraktion (`expandPlayerNicknames` & `getOnlinePlayerNames`):**
   - Strippt `[0-9_]+$` sowie 13 Gaming-Suffixe (`pvp|mc|yt|tv|hd|lp|xd|queen|king|hero|flo|boy|girl`) ab 3 Zeichen + ersten alphabetischen Chunk `>= 3` Zeichen; `ServerContextScanner` übernimmt zusätzlich TabList-Display-Tokens `>= 3` Zeichen.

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
   - **Hybrid-Komposita (`isValidHybridCompound`, `6..28` Zeichen, `k = 3 .. len - 3`):** Prüft `isHybridCompoundHead(left)` (`suggestableAllowlistTerms`, 23 `SHORT_MC_COMPOUND_HEADS` [`dia, dias, pvp, pve, tnt, mob, mobs, plot, plots, spawn, warp, farm, shop, clan, team, boss, loot, raid, void, mace, wirr, moos`] oder `domainTerms >= 4`, ohne `[force_flag]`/`kids_overrides`) + deutsches Nomen `right` (`>= 4` Zeichen oder 3-buchstabiges reines Nomen mit `!spellDe(right)` wie `Diaaxt`, `Diaerz`, `Mobtür`) mit `hasUppercaseNounRoot`.
   - **Produktive `mit-` + Simplex-Verben (`>= 7` Zeichen):** `mit-` + `isProductiveSimplexVerb` (schließt 8 untrennbare Präfixe `ver, be, ent, emp, er, zer, miss, ge` aus) oder Verb aus `allowlist` (`mitsammeln`, `mitfarmen`).
   - **Umgangssprachliche Kurzpräfixe (`HER_PREFIXES`, nicht in `Streng`, `>= 6` Zeichen):** `raus-`, `rein-`, `runter-`, `rauf-`, `rüber-`, `rum-` → `heraus-`/… oder `rest >= 4` in `spellDe`/`allowlist` (`rausgenommen`, `rausfarmen`).
   - **Verb ohne `-e` (nicht in `Streng`):** `freu`, `bekomm`, `vergess` + `SHORT_ELIDED_VERBS` (`ess`, `geb`, `les`, `seh`).
   - **Verb-Klitika:** `-s` (`machs` — `Locker` & `Normal`, Override-Guard) sowie `-ste` (`willste` — nur `Locker`).
   - **Englisch (`en_US.dic`):** Alleinstehend nur ab **`>= 5` Buchstaben** oder mit Apostroph (`I'm`). Kurze 2–4-Buchstaben-Wörter außerhalb `allowlist_english_short.txt` sind nur zulässig, wenn `isEnglishWordInEnglishContext` einen englischen Satzkontext nachweist (`EN_SHORT_2`: 19 Zwei-Buchstaben-Wörter, `CORE_ENGLISH_MARKERS`: 21 Marker, `isPurelyEnglishWord` ignoriert seltene `de_DE`-Großschreib-Homographen ab `rank >= 35.000` wie `Today`/`Play`/`Time`, 1–2-Token-Nachbarschaft oder Mehrwort-Satz `pureEn3 >= 1 && (nonDeEnTotal >= 2 || (tokens.size() >= 3 && allValidEn))`).
   - **Kurz-Collapse-Fallback:** `collapseRepeats` (`3..10` → `<= 3` Zeichen) gegen `allowlist` / `playerNames`.

### 3.2 Satzebene: Getrennte Komposita, 2-Wort-Kontext & Kurz-Nachrichten (`checkMessage`)
Vor der Einzelwort-Vorschlagsgenerierung laufen in `checkMessage` vier kontextsensitive Prüfungen (alle 2-Wort-Regeln verlangen `isPureWhitespaceGap` zwischen den Tokens):

1. **Getrennte Komposita mit Tippfehler (`tryJoinCompound`, `a.len >= 3`, `b.len >= 3`, Summe `>= 7`, keine Overrides):**
   - Stufe 1: direkter Treffer `a + b` (`rank < 30.000`),
   - Stufe 2: Präfix-Reparatur `fer→ver` (`rank < 30.000`) & `for→vor` (`rank < 20.000`),
   - Stufe 3: Phonetik-Treffer auf `a + b` (`dist <= 1.25`, `rank < 20.000`, z. B. `klasen spreser → Klassensprecher`, `lebens gefa → Lebensgefahr`).
2. **Getrennte Komposita aus zwei gültigen Einzelwörtern (`tryJoinValidCompound`, aktiv in `Normal` & `Streng`):**
   - `w1/w2 >= 3`, Summe `>= 7`, genau 1 Leerzeichen, kein Spieler-/Nickname, kein Englischkontext *(außer `hybridHead && hasDeterminerAnchor` wie `das nether portal`)*.
   - **Strenge Wortart-Guards:**
     - `w2` muss ein Nomen (`spell(Cap)` & `hasUppercaseNounRoot`) sein, kein Adjektiv (`!spell(w2+"em")`), kein Allowlist-Verb auf `-en` (`dias farmen` gesperrt), kein `strictDisallowedColloquial` (`jahres hab` gesperrt); existiert `spell(w2Low)`, sind nur reine Imperativ-Homographen ohne kleingeschriebenes Lemma erlaubt (`!getRoots(w2Low).contains(w2Low) && to2ndPersonSingular(w2Low).isEmpty() && canonicalCasing(w2Low)` groß, z. B. `Platz`, während `bitte`, `weg`, `mal`, `links`, `dank`, `macht` abgewiesen werden).
     - `w1` ist `isHybridCompoundHead` oder ein Nomen ohne `MEASURE_CONTAINER_NOUNS` (**18**: `glas`, `stück`, `block`, `kiste`, `eimer` …), ohne `spell(w1+"em")`, und bei `spell(w1Low)` nur mit `hasDeterminerAnchor` und `!getRoots(w1Low).contains(w1Low)` (erlaubt `auf dem spiel platz`, sperrt `zwei`, `extra`, `mini`, `top`, `macht`).
   - **2-Stufen-Kontext:**
     - *Stufe 1 (`hasDeterminerAnchor`):* `COMPOUND_DETERMINERS_PREPS` (**48** Artikel/Possessive/Präpositionen) an `i-1` oder vor Adjektiv an `i-2` (`ein großes baum haus`) → sofort zusammenführen.
     - *Stufe 2 (ohne Anker):* sperrt `TIME_ADVERB_NOUNS` (**14**), Listen (`und`/`oder` an `i+2`, reines Nomen an `i-1`), `ich/wir/du` vor Verb-Homograph, satzinitiales `bau` und verlangt `validHybridOrAllow || rank < 50.000 || tokens.size() == 2 || (hasPrev && Upper(w1) && Lower(w2))`.
3. **2-Wort-Kontext-Grammatik (`tryContextualWordFix`):**
   - **`du` + Verb-Kongruenz (`to2ndPersonSingular`):** 12 `IRREGULAR_3SG_TO_2SG` (`ist→bist`, `hat→hast`, `kann→kannst` …) + rein morphologischer Check für `-t`-Verben (`>= 4`, nicht `-st/-ßt/-zt/-xt`, `!spell(w+"em")` filtert Adjektive & transitive Partizipien II, `spell(stem+"st")`, `hasSharedLowercaseRoot`, `bestWordOrRootRank < 50.000`).
     - *Fall A (`du <w>`):* `<w>` klein, `tok[i-2]` kein 2.Sg.-Verb (`hast du bestellt`), bei `INSEPARABLE_VERB_PREFIXES` (12) / `-iert` kein Hilfsverb aus `AUXILIARY_2SG_OR_INF` (13) im selben Teilsatz; `du bis` nur wenn danach kein Wort aus `BIS_PREPOSITION_FOLLOWERS` (20) steht.
     - *Fall B (`<w> du`):* Großschreibung nur satzinitial, `tok[i-1]` ∉ `THIRD_SG_SUBJECTS` (11), `tok[i+2]` kein 2.Sg.-Verb (`das stimmt du hast recht`); `bis du` und nackter Verbstamm (`was spiel du`, `!isLikely2sgVerb(wLow)`, `+est` nach `t/d`) **nur** nach `W_QUESTION_WORDS` (12).
   - **`seid` ↔ `seit`:**
     - `seit → seid`: (1) `<W-Wort> seit ihr`, (2) satz-/klauselinitiales `seit ihr` (inkl. `CLAUSE_OPENERS`, 13) ohne späteres `seid`/`habt`/2.-Pl.-Verb, (3) `ihr seit` nach Satzanfang/`CLAUSE_OPENERS`/`W_QUESTION_WORDS` und ohne Temporal-Follower (schützt Dativ *„ich helfe ihr seit gestern“*).
     - `seid → seit` *(Master-Guard: weder vor noch nach `ihr`)*: `SEIT_UNAMBIGUOUS_FOLLOWERS` (21), `TIME_UNITS_DATIVE_PL` (7), `CALENDAR_WORDS` (19), `TIME_QUANTIFIERS` (16) + Zeiteinheit, Roh-Text-Ziffer `\s+\d+` direkt nach `seid` (`seid 2 stunden`), oder nicht-initiales `seid heute/morgen` (ohne `bitte`/`CLAUSE_OPENERS`).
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
5. **Fast-Path & Hunspell-Fallback:** Bei starkem Fast-Match (`samePKey && dist <= 0.90` oder `dist <= 0.80 && rank < 25.000` oder Split/SchOnset/Compound) wird Hunspell komplett übersprungen (`< 1 ms`, ~95 %). Sonst einmaliges `80 / 50 ms`-Timeout; Ergebnis landet unter Cache-Key `T:<lower>` / `L:<lower>` (max. `10.000` Einträge) im `suggestionCache` und wird über `applyInputCase` flackerfrei angezeigt.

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

### 7.2 Chat-Helfer (`BeeChatBar.java` & `ChatComponentMixin.java`)
- **Spalten-Layout & Tastenkürzel:** `buildWordColumns` (max. 3 Spalten, Kosten `cursorDistance * 0.8 + overlap * 2.5`, 1D Pool-Adjacent-Violators, `computeAvailableBounds` für Mod-Kompatibilität); Übernahme per Klick, `Tab` (bei geöffnetem Popup) oder `Strg + .`.
- **2×-Enter-Pause (`Category.INSULT`):** Nur bei direkten Beleidigungen (Stufe 1), aktivem Filter (`ALL`/`INSULTS_ONLY`) und außerhalb von `selfTypeMode` fängt das 1. `Enter` die Nachricht 10 s lang ab (*„Wirklich so senden?“*); das 2. `Enter` auf demselben Text sendet normal. Flüche (`SWEAR`), Caps Lock, Spam und Rechtschreibfehler senden immer sofort.
- **Caps-Lock-Helfer (`isAccidentalCapsLock` & `restoreNaturalCasing`):** Läuft unabhängig vom Freundlichkeits-Filter ab `>= 8` Buchstaben und `>= 75 %` Großbuchstaben (sobald `cfg.enabled` und keine `visibleWarn`). `[Ausschalten?]` öffnet `CapsLockHelpScreen`; `[Klein machen]` (+ Hover-Vorschau) nutzt `restoreNaturalCasing` (Satzanfänge mit `isSentenceBoundaryGap` für Smileys/Uhrzeiten, Spielernamen/Nicknames, **18 `UPPERCASE_ACRONYMS`** [`TNT, PVP, PVE, AFK, FPS, NPC, SMP, VIP, MLG, XP, PC, TV, OP, ID, IP, MC, WC, WLAN`], `[prefer_capitalized]`, `de_DE.dic`-Nomen, Hybrid-Komposita & `isDenominalNounHomograph` bis Rang `50.000`).
- **Zeichenflut-Kürzer (`isCharacterFlood` & `shortenCharacterFlood`):** Ab `>= 6` identischen Nicht-Leerzeichen, mehrfach gedehnten Wörtern (`>= 4` Überschusszeichen in Läufen `run >= 3`) oder `PAIR_FLOOD_PATTERN` (`>= 5` Buchstabenpaar-Wiederholungen → auf 3 gekürzt). `SpellEngine.unstretchFloodedWord` sucht per `2^k`-Kombi (`k <= 7`) das echte Wörterbuchwort (`hhhhhaaaaaaallllllooooooo → hallo`), kürzt 2-Laut-Interjektionen (`VVVh`) und nutzt `collapseFallbackLetterRuns`.
- **Spam- & Gedulds-Hinweis (`detectMultiMessageSpamHint` + `ChatComponentMixin`):** Wiederholung (`>= 8` Zeichen innerhalb von 3 min, auch über `???`), Schnellfeuer (`>= 3` Nachrichten in 10 s) sowie ungeduldige `?`/`???`-Pings innerhalb von 90 s nach eigener unbeantworteter Nachricht *(zurückgesetzt, sobald ein anderer Spieler schreibt; ein vergessenes `?` nach einer Frage ohne `?` bleibt ruhig)*.

### 7.3 Schilder, Bücher & Amboss (`cfg.enableSigns`)

| Komponente | Besonderheiten |
| :--- | :--- |
| **`BeeSignBar`** | 4 Tracker (alle 4 Schildzeilen), aktive Zeile zuerst + Fallback mit `"Zeile N: "`, gelbe/korallrote Wellenlinien direkt auf dem Schild (`renderUnderlines`). |
| **`BeeBookBar`** | 1 Tracker pro Buchseite, `resetPause = true` beim Umblättern, zeigt jüngsten Fehler der aktuellen Seite. |
| **`BeeAnvilBar`** | Zentriert über `AnvilScreen`, still bei leerem Slot oder unverändertem `defaultItemName`, erzwingt **`MAX_ANVIL_NAME_LENGTH = 50`**, 1-Klick-Ausblenden (`×`) für eigene Item-/Haustiernamen. |

---

## 8. Stufe 7: Dynamisches Lernen & Bienen-Heft

- **`NicknameMemory.java`:** Lernt Spitznamen persistent ab 2 Gruß-Beobachtungen (`18` strong / `19` live Cues inkl. `du`; Veto: `samePKey && rank < 15k`, `rank < 3k → dist > 1.05`, sonst `dist >= 0.95`; live `dist >= 0.75`; Cap `64` Session-Nicks) + Direkt-Lernen verifizierter Chat-Absender (`observeIncomingChat`).
- **`ServerVocabMemory.java`:** Rein im RAM (`250` Sender / `512` Votes / `256` Terms). Tier 1 aus Scoreboard, 8 `WORLD_COMMANDS` (5 s Scan) & Resource-Pack-Scan (30 s, Veto `rank < 5k && dist <= 0.90`); Tier 2 aus Chat ab `>= 15` Wörtern, `>= 92 %` Genauigkeit, `>= 2` Sendern, `>= 1×` Großschreibung (2-Wort-Split-Guard `< 3k`, Phonetik-Guard `rank < 20k && dist < 0.95` / `sameKey && rank < 25k`).
- **`BienenHeft.java` & `BienenHeftScreen.java`:** Cooldowns (`0 s / 30 s / 3 min`), `MASTERY_GOAL = 3`, Fehlerfrei-Serie (`5` Nachrichten `>= 3` Wörter, 5 min Cooldown), Bienchen (+2 Chat / +1 Üben / +1 Serie / 0 bei 1-Klick), **8 Ränge** (`0..1.000`), wertschätzender `.txt`-Export (`config/buchstabierbiene/bienen-heft-uebersicht.txt`), LCS-Diff (`WordDiff.diff` + `heftCaseAwareDiff`), sowie `peekUntilMs = 0L` nur beim **Vorwärts-Tippen** (`len > lastLen[0]`) im *„Schau – Merk – Tipp!“*-Übungsfeld.
