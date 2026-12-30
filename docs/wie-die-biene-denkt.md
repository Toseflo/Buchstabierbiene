<div align="center">

<h1><img src="screenshots/bee_flying.gif" alt="Buchstabierbiene" width="38" valign="middle"/> Wie die Biene denkt</h1>

**Sprachregeln, Phonetik & Wortlisten im kompakten Überblick**  
*Wie Buchstabierbiene Kinder-Tippfehler im Minecraft-Chat, auf Schildern, in Büchern und am Amboss lokal in unter 5 ms erkennt und verbessert.*

</div>

---

> [!NOTE]
> Dieses Dokument gibt einen schnellen, anschaulichen Überblick ohne Code-Ballast.  
> Alle technischen Schwellenwerte, Methoden und Sonderfälle stehen in **[sprachregeln.md](sprachregeln.md)** · Zurück zur **[Hauptseite (README)](../README.md)**.

---

## 1. Wann greift die Biene überhaupt ein?

<p align="center">
  <img src="screenshots/flowchart_pruefung.svg" alt="5-stufiger Vorfilter der Buchstabierbiene" width="840"/>
</p>

Auf Basis von **über 300.000 Wortstämmen** (Deutsch & Englisch, durch Beugungen mehrere Millionen Wortformen) winkt die Biene zuerst alles durch, was im Minecraft-Alltag völlig normal ist:

| Situation im Spiel | Wie die Biene reagiert |
| :--- | :--- |
| 💬 **Befehle vs. echter Chat** | Gameplay-Befehle (`/tp`, `/plot`) werden ignoriert; echte Server-Chatkanäle (`/msg`, `/g`, `/s` usw.) erkennt sie automatisch und prüft den Nachrichtentext mit. |
| ⏱️ **Geduldig & flackerfrei** | Mitten im Wort wird nichts vorschnell unterstrichen. Vorschläge (und der Freundlichkeits-Hinweis) erscheinen erst **sobald ein Leer- oder Satzzeichen folgt** oder beim Innehalten nach dem **1,5-Fachen der eigenen Tippgeschwindigkeit** (gedeckelt auf **max. 1 Sekunde**). Die Suche läuft **einmalig im Hintergrund** (~95 % in < 1 ms über den Phonetik-Index, nur seltene Härtefälle nutzen das 80/50-ms-Hunspell-Fallback) und wird danach gecacht — einmal angezeigt, springt kein Vorschlag nachträglich um. |
| 🪶 **Kurze 1–2-Wort-Rufe** | Nachrichten mit nur **1 oder 2 Wörtern** sind im Spiel oft Rufe, Insider oder Kosenamen (*„Yeet“*, *„Stüß“*). Damit die Biene dort nicht dazwischenfunkt, greift ein bewusst lascherer Filter: Ein Vorschlag erscheint nur, wenn das Wort sehr eindeutig nach einem häufigen deutschen Alltagswort klingt (z. B. `10 Stunen` → **Stunden**). Ab 3 Wörtern gilt die volle Satzprüfung. |
| 🏷️ **Mitlernende Namen** | Online-Spielernamen (`AlexCraft99` → `Alex`, `Alexs`), begrüßte Spitznamen (`Hi Mila`) und Weltennamen aus Scoreboard oder Server-Befehlen lernt sie lokal während der Sitzung. |
| 🧩 **Lange Komposita in Teilen** | Lange zusammengesetzte Wörter (`7–24` Buchstaben) prüft die Biene in ihren Einzelteilen: Neben echten deutschen Komposita erkennt sie auch `[Minecraft-/Gaming-Begriff] + [deutsches Nomen]` (`Nether` + `Portal` → `Netherportal`, `Dia` + `Schwert` → `Diaschwert`, `Creeper` + `Farm` → `Creeperfarm`) sowie Verb-Verbindungen (`mitsammeln`, `rausgenommen`). |
| 🎚️ **Drei Strenge-Stufen & Satzkontext** | **Locker** & **Normal** *(Standard)* erlauben Chat-Umgangssprache (`hab`, `geht's`, `kannste`, gedehntes `bittee`) und erkennen sogar den Satzkontext bei Kurzformen (*„ich hols kurz“* = *hole es* bleibt frei, *„gib mir hols“* → **Holz**). **Streng** weist auch auf Umgangssprache hin. |
| 🇬🇧 **Englisch ohne „False Friends“** | Englische Wörter ab 5 Buchstaben sind erlaubt. Kurze 3–4-Buchstaben-Wörter wie `dine`, `bite` oder `ale` sind in deutschen Sätzen fast immer Tippfehler (`deine`, `bitte`, `alle`) und gehen nur in echten englischen Sätzen (`"Sea of Thieves"`) oder als Gaming-Begriffe (`nice`, `mace`, `raid`) durch. |
| 🤝 **2-Stufen-Filter „Freundliche Sprache“** | In den Einstellungen wählbar zwischen **`STRENG`** *(Standard: Beleidigungen & Flüche wie `fuck`/`kacke`)*, **`LOCKER`** *(nur direkte Beleidigungen, Abwertungen & „fuck you“/„fick dich“ — harmlose Frust-Flüche bleiben frei)* oder **`AUS`**. Läuft parallel zu den Wörterbüchern; bei **direkten Beleidigungen** hält das 1. `Enter` kurz zum Durchatmen an (ein 2. `Enter` sendet trotzdem). |
| 🔠 **Feststelltasten-Hilfe (*Caps Lock*)** | Versehentliches `CAPS LOCK` (ab 8 Buchstaben, ≥ 75 % groß) bietet neben der Tastatur-Erklärkarte (`[Ausschalten?]`) direkt **`[Klein machen]`** mit intelligenter Groß-/Kleinschreibung (Satzanfänge, Nomen, Spielernamen) inkl. Live-**Hover-Vorschau**. |
| 🛟 **Zeichenflut-, Gedulds- & Spam-Helfer** | Zeichenfluten (**ab 6 gleichen Zeichen** am Stück oder mehrfach gedehnte Wörter wie `hhhhhaaaaaaallllllooooooo`) bekommen **`[Kürzen]`** mit Wörterbuch-Entdehnung (`hallo`, `bitte!!`, `aaah`, inkl. **Hover-Vorschau**), während kurze Gefühls-Dehnungen (`soooo`, `neiiin`) frei bleiben. Auch wiederholte Nachrichten innerhalb von 3 Minuten (selbst über `???` hinweg), 3+ Schnellfeuer-Nachrichten in 10 s sowie ungeduldige `?`/`???`-Nachfragen innerhalb von 90 s (nur wenn noch niemand geantwortet hat; ein vergessenes `?` nachreichen bleibt frei!) lösen einen ruhigen Hinweis aus. |

---

## 2. Wie entsteht ein Vorschlag?

<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Vorschlags-Suche der Buchstabierbiene" width="840"/>
</p>

Standard-Spellchecker scheitern oft, wenn Grundschulkinder **nach Gehör** schreiben oder in einem langen Wort nur eine Hälfte vertippt ist. Buchstabierbiene kombiniert deshalb fünf Bausteine in unter 5 Millisekunden:

| Baustein | Was dahintersteckt | Beispiele |
| :--- | :--- | :--- |
| 🔊 **Grundschul-Phonetik** | Faltet typische Hör-Verwechslungen (`äu/eu/oi`, `ei/ai`, `v/f/w`, `schp/sp` & `scht/st` auch in Komposita, `tsch/sch/sh/ch`, `s- → sch-`, vokalisiertes `r → a`, Schwa-`e` vor `-n`/`-l`, `-tion/-zion`, Cluster-`t`/`d`, stummes `h`) und erkennt auch vokallose Konsonantenskelette. | `heuser` → **Häuser** · `tuam` → **Turm**<br/>`sule` → **Schule** · `shüs` → **Tschüss**<br/>`tst` → **Test** · `Bauschtein` → **Baustein** |
| 🧩 **Teilwort-Reparatur** | Ist in einem langen Wort (`7–24` Buchstaben) nur ein Teil vertippt, erkennt die Biene die intakte Hälfte (inkl. Fugen-`-s`/`-n`) und repariert gezielt **nur die fehlerhafte Hälfte** nach Gehör. | `Diamant` + `spizhacke` → **Diamantspitzhacke**<br/>`geburz` + `tag` → **Geburtstag**<br/>`fus` + `ball` → **Fußball** |
| 🔠 **Smarte Großschreibung** | Viele Nomen sehen klein aus wie eine Ich-Verbform (*ich holze / das Holz*, *ich falle / die Falle*). Über die Häufigkeit gebeugter Verbformen (`fällt` = häufig → Verb; `holzt`, `fackelt` = fast nie → Nomen) wählt die Biene automatisch die richtige Schreibung. | `hols` → **Holz**<br/>`fackl` → **Fackel**<br/>`fale` → **falle** |
| 🔗 **Getrennt, Zusammen & Kontraktionen** | Zieht getrennt getippte Wörter zusammen, trennt verschmolzene Phrasen nach Grammatikregeln und löst gesprochene Kinder-Kontraktionen (`-ma`, `-ste`, `-stn`, `-s`, `aufm`/`mitm`/`fürn`) allgemein auf — ohne *Deppenleerzeichen* bei `Kohleblock` oder `mitsammeln`. | `fer schlafen` → **verschlafen**<br/>`aufjedenfall` → **auf jeden Fall**<br/>`machma` → **mach mal** · `willstn` → **willst du denn** |
| 🤫 **Im Zweifel ruhig** | Klingt ein unbekanntes Wort nach keinem klaren Alltagswort (*Abstention*), zeigt die Biene **gar kein Popup**, statt Unsinn zu raten. | `Valoria` → *(kein Popup)*<br/>`Sternenpfad` → *(kein Popup)* |

---

## 3. Mit echten Daten getestet (statt am Reißbrett geraten)

Alle Regeln, Lautgewichte und Häufigkeitsschwellen wurden iterativ an realen Daten kalibriert:

| Datensatz / Benchmark | Umfang | Herkunft & Ergebnis |
| :--- | :---: | :--- |
| 💬 **Echte Server-Chatlogs** | **134.220** Nachrichten *(1 komplettes Jahr, 466k Wörter)* | Reale Kinder-Lautfehler, Denglisch-Verben, Slang & Deko-Symbole geprüft · **0 Fehlalarme** beim Beleidigungs-Filter |
| 🎯 **Blind-Benchmark** *(ohne feste Direkt-Korrekturen)* | **2.445** *(10 Kern-Kat.)* · **3.945** *(16 Kat.)* | Reproduzierbar (`Seed 42`) aus den Top 15.000 Alltagswörtern: **95,6 %** Top-1 / **98,1 %** Top-3 (10 Kern-Kat.) · inkl. `s-→sch-`, Komposita/Partizipien, Vokalauslassung, Umlaut/ae-oe-ue, Hyperkorrektur (**99,2 %**) & `schp/scht/-a` (**99,2 %**): **91,7 %** Top-1 / **96,1 %** Top-3 |
| ⛏️ **Minecraft- & Chat-Vokabular** | **600** Begriffe *(440 MC 1.0–26.4 + 160 Chat)* | **100,0 %** ohne falsche Warnung akzeptiert *(Konkurrenz-Mods: 62,8 % bzw. 21,8 %)* |
| 🛡️ **Phantasie- & Weltennamen** | **300** erfundene Welten-, RPG- & Städtenamen | **85,3 %** (`256/300`) bleiben komplett ohne Raten ruhig |

---

## 4. Welche Wörterbücher & Wortlisten stecken drin?

### 📚 Große Basis-Wörterbücher (über 300.000 Wortstämme, 100 % offline)

| Wörterbuch | Umfang | Quelle & Lizenz | Aufgabe |
| :--- | :---: | :--- | :--- |
| **Deutsch (`de_DE`, Hunspell)** | **~258.000** Stämme *(Millionen Wortformen)* | **igerman98** (Björn Jacke) mit **`de_DE_frami`**-Erweiterung (Franz Michael Baumann), GPLv2/v3 | Kompletter deutscher Standardwortschatz inkl. Beugungen und zusammengesetzter Wörter |
| **Worthäufigkeiten (`de_word_frequency.txt`)** | **Top 80.000** Alltagswörter | Abgeleitet aus **SymSpell `de-100k.txt`** (Wolf Garbe, MIT), kombiniert Häufigkeiten aus **Google Books Ngrams** (CC BY 3.0) mit deutschen Hunspell-Wortlisten (`round(10 * log10(count))`) | Sortiert Vorschläge so, dass gebräuchliche Wörter immer vor seltenen Lexikon-Exoten stehen |
| **Englisch (`en_US`, Hunspell)** | **~48.000** Stämme | **SCOWL / Aspell Wordlists** (`wordlist.aspell.net`, Kevin Atkinson) | Erlaubt englisches Gaming-Vokabular (ab 5 Buchstaben) sowie ganze englische Sätze |

*(Vollständige Urheber- und Lizenzangaben aller gebündelten Wörterbücher & Bibliotheken stehen in **[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md)**.)*

### 🗂️ Handgepflegte, modulare Spezial- & Server-Listen (`assets/buchstabierbiene/lists/`)

| Liste *(klickbar)* | Umfang | Was steht drin? | Beispiele |
| :--- | :---: | :--- | :--- |
| **[`allowlist_chat.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_chat.txt)** | 307 Wörter | Chat-Grüße, Kürzel, Kinder-Kosenamen & familienfreundliche Jugendsprache | `gg`, `wc`, `bzw`, `öm`, `cringe`, `slay`, `hundi`, `pferdi` |
| **[`allowlist_minecraft.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_minecraft.txt)** | 529 Wörter | Minecraft-Vokabular (**1.0 bis 26.4 „Deep Freeze“**), Verzauberungen, PvP, Denglisch-Verben (inkl. automatischer Flexion) & Server-Modi | `Creeper`, `Netherit`, `Brucheis`, `Seelenfels`, `Frostbite`, `Enderchest`, `Villagern` |
| **[`allowlist_kids_world.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_kids_world.txt)** | 52 Wörter | Kinder-Lebenswelt, Spiele & Hobbys (7–11 Jahre) | `Roblox`, `Pokémon`, `Ninjago`, `Toniebox`, `Hytale`, `Capybara` |
| **[`allowlist_english_short.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_english_short.txt)** | 95 Wörter | Erlaubte kurze 3–4-Buchstaben-Englisch- & Gaming-Wörter | `nice`, `cool`, `game`, `jump`, `mace`, `raid`, `void`, `shop`, `farm` |
| **[`colloquial_modes.txt`](../src/client/resources/assets/buchstabierbiene/lists/colloquial_modes.txt)** | 154 Einträge | Umgangssprache je Strenge (*Locker* / *Normal* / *Streng*), Lexikon-Fallen & Nomen-Großschreibung | *Locker:* `is`, `nich`, `jetz` · *Normal ok:* `hab`, `ma`, `kannste` · *Immer Fehler:* `gros`, `heist`, `letzen` |
| **[`kids_overrides.txt`](../src/client/resources/assets/buchstabierbiene/lists/kids_overrides.txt)** | 79 Einträge | **Feste Direkt-Korrekturen** (`falsch = richtig`) für ultrakurze Wörter, Dialekte & Homophon-Fallen *(Kontraktionen wie `-ma`, `-ste`, `-stn`, `-s`, `i-` und verschliffenes `-e` laufen allgemein im Code)* | `is → ist`, `wat → was`, `dat → das`, `eigl → eigentlich`, `tüs → Tschüss`, `kuken → gucken` |
| **[`unfriendly_filter.txt`](../src/client/resources/assets/buchstabierbiene/lists/unfriendly_filter.txt)** | 136 Grundmuster | Zweistufiger Freundlichkeits-Filter (**Stufe 1: Beleidigungen**, **Stufe 2: Flüche/Kraftausdrücke**); Umlaute, Leetspeak (`f4ck`, `f1ck dich`, `arschl0ch`) & Laut-Schreibungen (`scheise`, `fiken`, `fodze`) laufen algorithmisch im Code — mit Wörterbuch-Veto gegen Fehlalarme | *Stufe 1:* Beleidigungen, „du opfer“, „fuck you“ · *Stufe 2:* `fuck`, `wtf`, `scheiße` · *Frei:* `Kakao`, `Maulwurf`, `Fiktion`, `Viktor` |
| **[`blocked_suggestions.txt`](../src/client/resources/assets/buchstabierbiene/lists/blocked_suggestions.txt)** | 487 Stämme & Wörter | Jugendschutz- & Rausch-Sperrliste (`[contains]`, `[prefixes]`, `[exact]`, sperrt über 1.500 Wortformen als Vorschlag) | Drogen-, Gewalt- & Erwachsenenbegriffe sowie Nachnamen/Archaismen (*Schmied* statt *Schmidt*) |
| **`woerter.txt` / `server_words.txt`** | *frei* | Optionale Zusatzwörter lokal im Config-Ordner oder automatisch per Server-Resource-Pack | Eigene Server-Welten, Ränge, Events oder Spitznamen |
