<div align="center">

<h1><img src="screenshots/bee_flying.gif" alt="Buchstabierbiene" width="38" valign="middle"/> Wie die Biene denkt</h1>

**Sprachregeln, Phonetik & Wortlisten im 90-Sekunden-Überblick**  
*Wie Buchstabierbiene Kinder-Tippfehler im Minecraft-Chat und auf Schildern lokal in unter 5 ms erkennt und verbessert.*

</div>

---

> [!NOTE]
> Dieses Dokument gibt einen schnellen, anschaulichen Überblick ohne Code-Ballast.  
> Alle technischen Schwellenwerte, Methoden und Sonderfälle stehen in **[SPRACHREGELN.md](SPRACHREGELN.md)** · Zurück zur **[Hauptseite (README)](../README.md)**.

---

## 1. Wann greift die Biene überhaupt ein?

<p align="center">
  <img src="screenshots/flowchart_pruefung.svg" alt="5-stufiger Vorfilter der Buchstabierbiene" width="840"/>
</p>

Auf Basis von **über 300.000 Wortstämmen** (Deutsch & Englisch, durch Beugungen mehrere Millionen Wortformen) winkt die Biene zuerst alles durch, was im Minecraft-Alltag völlig normal ist:

| Situation im Spiel | Wie die Biene reagiert |
| :--- | :--- |
| 💬 **Befehle vs. echter Chat** | Gameplay-Befehle (`/tp`, `/plot`) werden ignoriert; echte Server-Chatkanäle (`/msg`, `/g`, `/s` usw.) erkennt sie automatisch und prüft den Nachrichtentext mit. |
| 🏷️ **Mitlernende Namen** | Online-Spielernamen (`AlexCraft99` → `Alex`, `Alexs`), begrüßte Spitznamen (`Hi Mila`) und Weltennamen aus Scoreboard oder Server-Befehlen lernt sie lokal während der Sitzung. |
| 🎚️ **Drei Strenge-Stufen** | **Locker** & **Normal** *(Standard)* erlauben Chat-Umgangssprache (`hab`, `geht's`, `rausgenommen`, gedehntes `bittee`), fangen aber echte Fehler (`Schaaf`, `haloo`) ab. **Streng** weist auch auf Umgangssprache hin. |
| 🇬🇧 **Englisch ohne „False Friends“** | Englische Wörter ab 5 Buchstaben sind erlaubt. Kurze 3–4-Buchstaben-Wörter wie `dine`, `bite` oder `ale` sind in deutschen Sätzen fast immer Tippfehler (`deine`, `bitte`, `alle`) und gehen nur in echten englischen Sätzen (`"Sea of Thieves"`) oder als Gaming-Begriffe (`nice`, `mace`, `raid`) durch. |

---

## 2. Wie entsteht ein Vorschlag?

<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Vorschlags-Suche der Buchstabierbiene" width="840"/>
</p>

Standard-Spellchecker scheitern oft, wenn Grundschulkinder **nach Gehör** schreiben. Buchstabierbiene kombiniert deshalb vier Bausteine in unter 5 Millisekunden:

| Baustein | Was dahintersteckt | Beispiele |
| :--- | :--- | :--- |
| 🔊 **Grundschul-Phonetik** | Faltet typische Hör-Verwechslungen (`äu/eu`, `ei/ai`, `v/f/w`, `sch/sh/ch`, `-ig/-ich`, stummes `h` u. a.) auf denselben Lautschlüssel. | `heuser` → **Häuser**<br/>`neder` → **Nether**<br/>`packur` → **Parkour** |
| 🔠 **Smarte Großschreibung** | Viele Nomen sehen klein aus wie eine Ich-Verbform (*ich holze / das Holz*, *ich falle / die Falle*). Über die Häufigkeit gebeugter Verbformen (`fällt` = häufig → Verb; `holzt`, `fackelt` = fast nie → Nomen) wählt die Biene automatisch die richtige Schreibung. | `hols` → **Holz**<br/>`fackl` → **Fackel**<br/>`fale` → **falle** |
| 🔗 **Getrennt & Zusammen** | Zieht getrennt getippte Wörter zusammen, trennt verschmolzene Phrasen nach Grammatikregeln (ohne *Deppenleerzeichen* bei `Kohleblock` oder `mitsammeln`) und repariert lange Wörter Teil für Teil. | `fer schlafen` → **verschlafen**<br/>`aufjedenfall` → **auf jeden Fall**<br/>`netherpotal` → **Netherportal** |
| 🤫 **Im Zweifel ruhig** | Klingt ein unbekanntes Wort nach keinem klaren Alltagswort (*Abstention*), zeigt die Biene **gar kein Popup**, statt Unsinn zu raten. | `Valoria` → *(kein Popup)*<br/>`Sternenpfad` → *(kein Popup)* |

---

## 3. Mit echten Daten getestet (statt am Reißbrett geraten)

Alle Regeln, Lautgewichte und Häufigkeitsschwellen wurden iterativ an realen Daten kalibriert:

| Datensatz / Benchmark | Umfang | Ergebnis |
| :--- | :---: | :--- |
| 💬 **Echte Server-Chatlogs** | **70.628** Nachrichten *(3 Monate)* | Reale Kinder-Lautfehler, Slang & Befehle geprüft · **0 Fehlalarme** beim Freundlichkeits-Filter |
| 🎯 **Blind-Benchmark** *(ohne Ausnahmeliste)* | **2.445** ungesehene Alltagswörter *(10 Kategorien)* | **95,8 %** direkt auf Platz 1 · **98,2 %** in den Top 3 · selbst bei **Doppelfehlern 86,4 %** auf Platz 1 |
| ⛏️ **Minecraft- & Chat-Vokabular** | **223** Blöcke, Mobs & Kürzel | **100,0 %** ohne falsche Warnung akzeptiert |
| 🛡️ **Phantasie- & Weltennamen** | **100** erfundene Eigennamen | **83,0 %** bleiben komplett ohne Raten ruhig |

---

## 4. Welche Wörterbücher & Wortlisten stecken drin?

### 📚 Große Basis-Wörterbücher (über 300.000 Wortstämme)

| Wörterbuch | Umfang | Aufgabe |
| :--- | :---: | :--- |
| **Deutsch (`de_DE`, Hunspell)** | **~258.000** Stämme *(Millionen Wortformen)* | Kompletter deutscher Standardwortschatz inkl. Beugungen und zusammengesetzter Wörter |
| **Worthäufigkeiten (`de_word_frequency.txt`)** | **Top 80.000** Alltagswörter | Sortiert Vorschläge so, dass gebräuchliche Wörter immer vor seltenen Lexikon-Exoten stehen |
| **Englisch (`en_US`, Hunspell)** | **~48.000** Stämme | Erlaubt englisches Gaming-Vokabular (ab 5 Buchstaben) sowie ganze englische Sätze |

### 🗂️ Handgepflegte Spezial- & Server-Listen (`assets/buchstabierbiene/lists/`)

| Liste *(klickbar)* | Umfang | Was steht drin? | Beispiele |
| :--- | :---: | :--- | :--- |
| **[`allowlist.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist.txt)** | ~590 Wörter | Chat-Kürzel, Jugendsprache, Minecraft-Begriffe & erlaubte kurze Englischwörter | `gg`, `afk`, `cringe`, `sus`, `Creeper`, `Elytra`, `spawnen`, `mace`, `nice` |
| **[`colloquial_modes.txt`](../src/client/resources/assets/buchstabierbiene/lists/colloquial_modes.txt)** | 72 Wörter | Umgangssprache je Strenge (*Locker* / *Normal* / *Streng*) sowie seltene Wörterbuch-Fallen | *Locker:* `is`, `nich`, `net` · *Normal ok:* `hab`, `gibts`, `kannste` · *Immer Fehler:* `halo`, `file` |
| **[`kids_overrides.txt`](../src/client/resources/assets/buchstabierbiene/lists/kids_overrides.txt)** | 39 Einträge | Mini-Ausnahmen für ultrakurze Wörter & extrem verzerrte Hör-Schreibungen | `is → ist`, `nd → nicht / und`, `fil → viel`, `insoldi → Entschuldigung` |
| **[`unfriendly_filter.txt`](../src/client/resources/assets/buchstabierbiene/lists/unfriendly_filter.txt)** | 92 Muster | Schimpfwörter & Beleidigungs-Phrasen → ruhige Bienen-Erinnerung statt Korrekturbox | Einzelwörter & Phrasen mit Wortgrenzen-Schutz (*Kakao* & *Kaktus* bleiben frei) |
| **[`blocked_suggestions.txt`](../src/client/resources/assets/buchstabierbiene/lists/blocked_suggestions.txt)** | 61 Wörter | Jugendschutz-Sperrliste für Wörter aus dem großen Lexikon, die nie vorgeschlagen werden | Alkohol-, Drogen- & Erwachsenenbegriffe |
| **`woerter.txt` / `server_words.txt`** | *frei* | Optionale Zusatzwörter lokal im Config-Ordner oder automatisch per Server-Resource-Pack | Eigene Server-Welten, Ränge, Events oder Spitznamen |
