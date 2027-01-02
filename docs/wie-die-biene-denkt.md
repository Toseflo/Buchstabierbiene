<div align="center">

<h1><img src="screenshots/bee_flying.gif" alt="Buchstabierbiene" width="38" valign="middle"/> Wie die Biene denkt</h1>

**Klangraum, Sprachregeln & Wortlisten im kompakten Überblick**  
*Wie Buchstabierbiene Kinder-Tippfehler im Minecraft-Chat, auf Schildern, in Büchern und am Amboss lokal in unter 5 ms erkennt und verbessert.*

</div>

---

> [!NOTE]
> Kompakter Überblick ohne Code-Ballast — alles zu **Bienen-Heft, Sternen (`★`), 12 Rängen, Langzeit-Üben & 3 Bienenstreifen** steht in **[lernen-und-leveln.md](lernen-und-leveln.md)** · Technische Details & Schwellenwerte in **[sprachregeln.md](sprachregeln.md)** · Zurück zur **[Hauptseite (README)](../README.md)**.

---

## 1. Wann greift die Biene überhaupt ein?

<p align="center">
  <img src="screenshots/flowchart_pruefung.svg" alt="Echter Minecraft-Chat-Satz im Röntgenblick" width="840"/>
</p>

Jedes Wort landet sofort in einer von drei Kategorien: **Grün** *(gültig im Wörterbuch aus über 300.000 Wortstämmen, in Listen oder als Name)*, **Creme** *(bewusst übersprungen oder still)* oder **Gelb** *(hier greift die Direkt-Liste, der Klangraum aus Bild 2 oder eine Satz-Regel aus Bild 3)*. Parallel wachen die **3 Chat-Helfer** über die ganze Nachricht.

- 💬 **Chat, Schilder, Bücher & Amboss — auch 100 % ohne Maus:** Normale Spielbefehle (`/tp`, `/plot`) werden ignoriert; bei Chat-Kanälen (`/g`, `/msg`, `/s` …) wird der Nachrichtentext dahinter geprüft. **Schilder, Bücher & Amboss** nutzen exakt dieselbe Wort-Prüfung *(ohne Chat-Befehle/Spam)*. Geübte Schreiber können in allen vier Eingabefeldern komplett ohne Maus korrigieren: **`Strg + Tab`** *(oder `Strg + Leertaste` / `Strg + .`)* übernimmt oder öffnet die Auswahl, **`Strg`** gedrückt blendet per Live-Peek `1/2/3` ein, **`Strg + Shift + Tab`** bessert alle eindeutigen Fehler im Satz auf einmal aus und **`Strg + Z`** macht jeden Schritt sofort rückgängig — **`Tab`** bleibt dabei zu 100 % bei Minecraft!
- ⏱️ **Geduldig & flackerfrei:** Mitten im Wort erscheint nichts — erst nach Leer-/Satzzeichen oder kurzer Tipp-Pause (**1,5×** eigenes Tempo, max. **1 s**). Die Suche läuft einmalig im Hintergrund (~95 % in `< 1 ms`) und bleibt danach stabil.
- 🧩 **Automatisches deutsches Minecraft- & Mod-Vokabular:** Beim Start — und jedes Mal, wenn Sprache oder Ressourcenpakete neu geladen werden — liest Buchstabierbiene automatisch alle lokalisierten **Block-, Item- und Kreaturnamen** direkt aus Minecrafts aktivem Sprachsystem (`de_de` + installierte Mods) ein. Neue Vanilla-Updates und Mod-Blöcke werden dadurch sofort erkannt, ganz ohne manuelle Listenpflege!
- 🏷️ **Namen & Server-Begriffe automatisch lernen:** Online-Spielernamen (`AlexCraft99` → auch `Alex`, `Alexs`; `Archerymaister` → auch `Archy`), begrüßte Spitznamen (`Hi Mila`) und Server-/Weltennamen aus Scoreboard oder Befehlen lernt die Biene lokal dazu. Unbekannte Server-Begriffe aus dem Chat übernimmt sie nur auf **Vertrauensbasis**: mindestens **2 verschiedene Spieler** mit sehr sicherer Rechtschreibung *(≥ 15 Wörter, ≥ 92 % korrekt)* müssen das großgeschriebene Wort nutzen und es darf kein naher Tippfehler sein. Die **Spieler-Trefferquoten bleiben 100 % im Arbeitsspeicher** *(sofort gelöscht bei Server-Wechsel, nie gespeichert)*; nur die **anonym bestätigten Server-Begriffe** werden pro gehashtem Server gemerkt und verblassen fair nach echter Aktivität *(Halbwertszeit **20 Spieltage & 1.200 Chat-Nachrichten** → 0 % Verlust im Urlaub, abgelaufene Event-Wörter verschwinden automatisch)*. Über **„Wörter & Namen“** *(Mittelklick auf die Biene, Einstellungen oder Bienen-Heft)* lassen sich alle Begriffe einsehen, mit **`★ Dauerhaft`** festpinnen oder mit **`×`** entfernen. Für erfahrene Nutzer gibt es zudem in den Einstellungen die standardmäßig deaktivierte Option **„Schnell-Merken“** *(Rechtsklick / `Strg + +` im Chat — mit strengem Tippfehler-Schutz, damit Kinder keine Schreibfehler abspeichern)*.
- 🇬🇧 **Englisch ohne „False Friends“:** Englische Wörter ab 5 Buchstaben sind erlaubt; kurze 3–4-Buchstaben-Wörter (`dine`, `bite`, `ale`) sind im Deutschen meist Tippfehler (`deine`, `bitte`, `alle`) und gehen nur als Gaming-Begriff (`nice`, `mace`, `raid`) oder in einem englischen Satz (`"Sea of Thieves"`) durch.
- 🔡 **Kleinschreibung & 3 Strenge-Stufen:** Normale Kleinschreibung (`haus`) bleibt immer in Ruhe — Großschreibung kommt nur bei ohnehin korrigierten Tippfehlern mit (`heuser → Häuser`). Optional gibt es zudem **Schweizer Deutsch** (`ss` statt `ß`):

| Stufe | Was bleibt frei? | Was wird verbessert? |
| :--- | :--- | :--- |
| **Locker** | Auch starke Umgangssprache (`is`, `nich`, `net`, `willste`) | Nur echte Rechtschreib- & Tippfehler *(max. Tipp-Paket **`+ Wort-Paare`**)* |
| **Normal** *(Standard)* | Gängige Chat-Kurzformen (`hab`, `geht's`, `kannste`, `bittee`) | Echte Tippfehler + `is`, `nich`, `wat`, `dat` *(**3 mitwachsende Tipp-Pakete**)* |
| **Streng** | Nur sauberes Hochdeutsch & Minecraft-/Chat-Allowlists | Zusätzlich Kurzformen (`hab → habe`, `gibts → gibt's`, `aufm → auf dem`) + immer alle **3 Tipp-Pakete** |

### 🌱 3 mitwachsende Tipp-Pakete — die Biene passt sich dem Kind an *(kein zweiter Rang!)*

Nicht jedes Kind braucht am ersten Tag alle 17 Grammatik- und Verwechslungsregeln auf einmal. Deshalb beobachtet die Biene **100 % lokal** *(völlig ohne Noten, ohne Fehlerprozente im Heft und ohne Chat-Texte zu speichern)*, wie sicher das Kind bereits schreibt, und schaltet Regeln sanft über **3 Tipp-Pakete** frei — bewusst **entkoppelt** vom einzigen Rang-Baum des Kindes (**Sterne `★` → 12 Bienenstock-Ränge** + **Honigwaben `⬡⬡⬡ → ✦`** je Wort & Regel):

| Tipp-Paket | Fokus der Biene | Was aktiv ist |
| :--- | :--- | :--- |
| **`1/3 · Alltagswörter`** | In Ruhe Sicherheit bei wichtigen Alltagswörtern gewinnen — **keine Grammatik-Flut** | Alle Phonetik-, Tippfehler- & Lautregeln + getrennte Wörter mit Tippfehler (`fer gessen`) |
| **`2/3 · + Wort-Paare`** | Alltagswörter sitzen — jetzt kommen die **8 wichtigsten Verwechslungs- & Verb-Regeln** + Flüchtigkeits-Schutz dazu | + `seid/seit`, `tot/Tod`, `wieder/wider`, `viel/fiel`, `war/wahr`, `mehr/Meer`, `du + -st`, `sahen/Sachen` |
| **`3/3 · + Profi-Tipps`** | Feinschliff für sichere Schreiber | Alle **17 Satzregeln** (+ `das/dass`, `den/denn`, `wen/wenn`, `im/ihm`, `in/ihn`, `man/Mann`, `ist/isst`, `wir + -en`, `ihr + -t`) + Zusammenschreibung getrennter Nomen (`ein baum haus → Baumhaus`) |

- 💛 **Sanfte Pädagogik ohne Stress:** Ein neu freigeschaltetes Tipp-Paket wird beim ersten Mal mit einem einmaligen kleinen Lob-Toast gefeiert; sollte die Biene einmal sanft ein Paket pausieren, geschieht das **komplett still** ohne jede negative Meldung.
- 🛡️ **Stabil gegen müde Abende & Sommerferien:** Die Biene glättet wortgewichtet über längere Zeit und verlangt vor einer Rückschaltung mindestens **2 verschiedene Kalendertage** — ein müder Abend oder **21 Tage Sommerferien** verändern die aktiven Tipp-Pakete nicht! Auch 1-Klick-Korrekturen verzerren nichts.
- ⚙️ **Volle Kontrolle & Fortschritt:** In den Einstellungen lassen sich die *Mitwachsenden Tipps* jederzeit ein-/ausschalten oder zurücksetzen. Alle Details zu den **3 Tipp-Paketen**, den **fairen Sternen (`★`)**, den **12 Bienenstock-Rängen**, den **Langzeit-Timern** und dem **`Fortschritt`-Tab samt Eltern-Lob-Export** stehen übersichtlich in **[lernen-und-leveln.md](lernen-und-leveln.md)**.

---

## 2. Wie die Biene im Klangraum rechnet

### 2.1 Klang-Faltung, 7 Kostenstufen & Score

Wenn ein Wort durch den Vorfilter fällt, rät die Biene nicht blind im Wörterbuch herum — sie arbeitet im **Laut- und Tastaturraum** in drei klaren Phasen *(in unter 5 ms)*:

<p align="center">
  <img src="screenshots/flowchart_phonetik.svg" alt="Klang-Faltung, alle 7 Kostenstufen und Score" width="840"/>
</p>

- **A · Klang-Faltung *(„gleicher Laut-Topf“)*:** Alle Top-80.000-Alltagswörter sind vorab nach Aussprache in Laut-Töpfe gefaltet (`heuser` & `Häuser` → `/hɔɪsa/`), sodass hörgleiche Wörter sofort in `< 1 ms` gefunden werden *(Bonus `−0,25`)*.
- **B · Gewichteter Abstand:** Jede Buchstaben-Änderung zählt nach Grundschul-Ähnlichkeit (`0,15` bis `1,00`) — und **verschluckte Laute** (`tuam → Turm`, `habn → haben`) sind bewusst nur vorwärts günstig.
- **C · Score *(Reihenfolge)*:** `Score = + Abstand − Bonus + Rang-Aufschlag` *(kleiner = besser ↓)*. Der Score entscheidet, welcher Kandidat auf Platz 1 landet — ob überhaupt etwas angezeigt wird, prüft danach direkt das Cutoff in Bild 2b.

<details>
<summary><strong>📊 Alle 7 Kostenstufen, 3 Rechenbeispiele &amp; Kurz-Glossar (zu Bild 2a)</strong></summary>

<br/>

### 🎚️ Alle 7 Kostenstufen *(kleiner = ähnlicher ↓)*

| Kostenstufe & Bedeutung | Kosten | Beispiele |
| :--- | :---: | :--- |
| **1 · Klingt genau gleich** — unterschiedliche Schreibung für denselben Laut | `0,15` | `heuser → Häuser` · `gross → groß` · `ain → ein` |
| **2 · Dehnung, Schärfung & `sch`** — klassische Grundschul-Fallen bei langem/kurzem Laut | `0,20–0,25` | `spilen → spielen` · `zuker → Zucker` · `shule → Schule` · `fogel → Vogel` |
| **3 · Ähnliche Laute & Umlaute** — weiche/harte Konsonanten & vergessene Umlaut-Punkte | `0,30–0,35` | `gipt → gibt` · `Hunt → Hund` · `uber → über` |
| **4 · Verschluckte Laute *(nur vorwärts)*** — Kind lässt beim Sprechen gehörte Buchstaben weg oder ersetzt `r` durch `a` | `0,25–0,35` | `tuam → Turm` · `habn → haben` · `vielleich → vielleicht` · `finer → Finger` |
| **5 · Dreher & nahe Laute** — vertauschte Nachbarbuchstaben oder ähnliche Nachbarlaute | `0,45–0,55` | `keien → keine` · `inmer → immer` |
| **6 · Nachbartaste (QWERTZ)** — beim schnellen Tippen eine Taste daneben erwischt | `0,72` | `frnster → Fenster` · `kommeb → kommen` |
| **7 · Anderer / überzähliger Buchstabe** — normale Standardkosten für fremde, fehlende oder überzählige Buchstaben | `1,00` | `b ↔ l` · extra `r` in `Mordor ≠ Motor` |

### 🔎 Drei Rechenbeispiele aus der Praxis

- **Klang-Treffer (`heuser` → `Häuser`):** Beide falten in denselben Laut-Topf **`/hɔɪsa/`** *(intern `hOsa`, Bonus `−0,25`)*. Einziger Unterschied ist `eu ↔ äu` (`+0,15`), plus Rang-Aufschlag für das häufige Wort (`+0,55`) = **Score `0,45`** → sofort Platz 1.
- **Langes Wort mit Doppelfehler (`fershlafen` → `verschlafen`):** `f → v` (`+0,25`) + `sh → sch` (`+0,20`) ergeben nur **Abstand `0,45`** *(ein normaler Prüfer zählt hier 2 volle Fehler!)*. Gleicher Laut-Topf (`−0,25`) + Rang-Aufschlag (`+0,74` für Rang 42.777) = **Score `0,94`** → sicherer Platz 1.
- **Gerichtet vs. Namenschutz (`tuam` → `Turm`, aber `Mordor` ≠ `Motor`):**
  - *Vorwärts:* `tuam` und `Turm` falten in denselben Topf (`/tuam/`, Bonus `−0,25`), `a → r` kostet `+0,25` (+ Rang `+0,65`) = **Score `0,65`** → **Turm**.
  - *Rückwärts:* Das extra `r` in `Mordor` zu streichen kostet normale Standardkosten `+1,00` (+ `d → t` `+0,30` = **Abstand `1,30`**). Weil `Mordor` großgeschrieben ist und auf `-or` endet, erlaubt das Cutoff höchstens `0,95` → **die Biene bleibt komplett still**.

### 💡 Kurz-Glossar: Rang-Aufschlag, Kölner Phonetik & 1-Lösch-Index

- **Rang-Aufschlag *(Alltagshäufigkeit)*:** Alle 80.000 Wörter sind nach Häufigkeit sortiert *(Rang 1 = „der“, Rang 2.770 = „Häuser“, Rang 42.777 = „verschlafen“)*. Der Aufschlag wächst sanft logarithmisch (`0,16 × log₁₀(Rang + 10)`): Top-100-Wort ≈ **`+0,30`**, häufiges Wort (Rang ~3.000) ≈ **`+0,55`**, selteneres Wort (Rang ~40.000) ≈ **`+0,74`**, seltener Lexikon-Exot = **`+1,15`**. So gewinnt bei gleichem Klang immer das normale Alltagswort.
- **Kölner Phonetik:** Klassisches deutsches Klang-Verfahren, das ähnlich klingende Wörter auf Ziffern-Codes abbildet *(z. B. `Meier`, `Maier`, `Meyer` → `67`)*. Greift als Fallback mit Bonus `−0,10`, wenn ein Wort knapp am Laut-Topf vorbeifällt.
- **1-Buchstaben-Lösch-Index *(SymSpell)*:** Speichert jedes Wort vorab zusätzlich mit je 1 fehlendem Buchstaben — so werden Auslassungen (`potal → Portal`) in einem Schritt gefunden.

</details>

### 2.2 Cutoff & Namenschutz: 0, 1 oder 2–3 Vorschläge?

<p align="center">
  <img src="screenshots/flowchart_cutoff.svg" alt="Cutoff-Limits, Namenschutz und Auswahl von 0, 1 oder 2-3 Vorschlägen" width="840"/>
</p>

- **Zwei getrennte Bremsen:** Das **Cutoff** prüft bewusst nur den **reinen Abstand** *(und seinen Anteil an der Wortlänge)* — niemals den Rang-Bonus. So kann kein noch so häufiges Alltagswort einen Fantasienamen kapern (`Phantasia ≠ Phantasie`, `Mordor ≠ Motor`).
- **Kinderfreundlich knapp:** Ist Platz 1 eindeutig, erscheint genau **1 klarer Vorschlag** (`heuser → Häuser`). Nur bei echten Gleichklang- oder Tipp-Alternativen (`wi → wie / wir`, `fellt → fällt / fehlt / Feld`) blendet die Biene bis zu **3 Vorschläge** ein.
- **Schutz bei 1–2-Wort-Nachrichten:** Besteht die ganze Nachricht nur aus 1–2 Wörtern *(oft ein Name, Ausruf oder Insider wie `Yeet` oder `Stüß` ohne Satzkontext)*, zieht die Biene das Limit enger *(Abstand `≤ 0,85`, gleicher Laut-Topf bei häufigen Wörtern oder 1 fehlender/vertauschter Buchstabe bei Top-3.000-Wörtern ab 5 Zeichen wie `10 Stunen → Stunden`)* — entfernte oder seltene Rate-Treffer bleiben aus.

---

## 3. Alle automatischen Regeln auf einen Blick

<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Struktur-Regeln und gezielte Wort-Generatoren" width="840"/>
</p>

Während Bild 2 reine Klang- und Tippfehler abfängt, deckt Bild 3 die **Struktur-Regeln (A–D)** und **gezielten Wort-Generatoren (E)** darüber ab:

<details>
<summary><strong>🛡️ Schutzregeln hinter A–E: Wann die Biene bewusst NICHT eingreift (zu Bild 3)</strong></summary>

<br/>

- **A · Halbieren:** Zerlegt nur Wörter mit `7–24` Buchstaben, bei denen genau eine Hälfte bereits ein gültiges Wort (oder Minecraft-Erstglied) ist — Fantasienamen bleiben unangetastet.
- **B · Zusammenziehen:** Zieht Mengenangaben & Behälter (`ein Glas Wasser`, `ein Block Holz`), Verben (`heute Abend essen`, `dias farmen`), kurze Füllwörter (`bitte`, `weg`, `mal`) sowie Aufzählungen ohne Komma (`holz stein und eisen`) bewusst **nicht** zusammen.
- **C · Trennen:** Trennt niemals echte Nomen-Komposita (*kein „Kohle block“*) und niemals trennbare Verben (`mitsammeln`, `hinbauen`).
- **D · Satz-Kontext & Verwechslungen (17 Regeln, gestuft über 2 & 3 Bienenstreifen):** Feuern nur auf weitgehend sauberen Sätzen *(damit Basisfehler zuerst gelöst werden)* und schützen Adjektive & Partizipien (`du gut`, `hast du bestellt`), Befehlsformen (`Mach du das!`), kommalose Nebensätze (`er kommt du auch`, `ich weiß das du nicht`), Relativsätze (`der bogen den ich habe`), Ausrufe (`komm schon mann!`), Dativ-`ihr` (`ich helfe ihr seit gestern`) sowie 3.-Person-Sätze (`er kommt her und hilft mir`).
- **E · Wort-Generatoren:** `s- → sch-` vor Vokal greift nur auf häufige Alltagswörter *(damit `sone → Sonne` gewinnt, nicht `schone`)*; der Plural `-e → -en` greift nur, wenn Singular **und** `-en`-Plural im Wörterbuch existieren.

</details>

### 🔊 Hör- & Tippfehler *(Stellschrauben 1 & 2)*

| Automatische Regel | Beispiele |
| :--- | :--- |
| **Langes `i` (`ie ↔ i`)** — fehlendes/überzähliges `e` nach `i` *(schützt `eie` wie `Papageie`)* | `spilen` → **spielen** · `fil` → **viel** |
| **Stummes Dehnungs-`h`** — fehlendes `h` nach Vokal vor `l / m / n / r` | `faren` → **fahren** · `gefa` → **Gefahr** |
| **Auslaut (`b/d/g`) & `-ig`** — verhärtete Endlaute (`p/t/k`) & `-ig` als `-ich` | `gipt` → **gibt** · `Hunt` → **Hund** · `fertich` → **fertig** |
| **`v / f / w`, `pf / ph`, `qu`** — typische Hör-Schreibungen im An- und Inlaut | `fogel` → **Vogel** · `ferd` → **Pferd** · `kwelle` → **Quelle** |
| **Umlaute & Doppellaute** — `ä/e`, `äu/eu/oi`, `ei/ai`, `ae/oe/ue` & fehlende Punkte | `heuser` → **Häuser** · `baeume` → **Bäume** · `uber` → **über** |
| **`ck / tz` & Doppelkonsonant** — vereinfachte Schärfung & Überkorrektur (`nck`/`rtz`) | `zuker` → **Zucker** · `sizen` → **sitzen** · `dancke` → **danke** |
| **`ß ↔ ss` *(+ Schweiz)*** — fehlendes `ß` erkannt *(Schweizer-Deutsch-Modus erlaubt `ss`)* | `gross` → **groß** · `weisst` → **weißt** · `Strasse` → **Straße** |
| **`sch`-Varianten & `sp / st`** — `sch/sh/ch`, `s- → sch-` *(Anlaut-Generator)*, `tsch/sh`, `schp/scht` *(auch in Komposita)* | `sule` → **Schule** · `shüs` → **Tschüss** · `Bauschtein` → **Baustein** |
| **Verschliffene Laute** — wie „a“ gesprochenes `r` (`-er→-a`), verschlucktes `e`/`t`/`d`, `-tion/-zion`, `ng→n` | `tuam` → **Turm** · `habn` → **haben** · `vielleich` → **vielleicht** · `finer` → **Finger** |
| **QWERTZ-Verklicker & Dreher** — Nachbartaste, Buchstabendreher oder 1 vergessener Buchstabe | `frnster` → **Fenster** · `kommeb` → **kommen** · `keien` → **keine** |
| **Leerzeichen-Verschieber** — beim schnellen Tippen die Leertaste 1 Zeichen zu früh oder zu spät gedrückt *(landet nie als Übungswort im Bienen-Heft)* | `da sist` → **das ist** · `wiede rda` → **wieder da** · `wollenw ir` → **wollen wir** |
| **Fehlender Vokal** — kurze Wörter komplett ohne Vokale (`3–5` Buchstaben) | `tst` → **Test** · `btt` → **Bett** · `brg` → **Berg** |
| **Dehnung vs. Doppelvokal** — Chat-Betonung frei, echte Doppelvokal-Fehler (`aa`/`ee`/`oo`) markiert | `soooo` ✓ · `Schaaf` → **Schaf** · `geehn` → **gehen** |

### 🧩 Wortbildung, Grammatik & Umgangssprache *(Stellschrauben 3 & 4)*

| Automatische Regel | Beispiele |
| :--- | :--- |
| **Teilwort-Reparatur** — repariert in langen zusammengesetzten Wörtern (*Komposita*, `7–24` Zeichen) nur die vertippte Hälfte *(inkl. Bindungs-`s`/`n`)* | `Diamantspizhacke` → **Diamantspitzhacke** · `geburztag` → **Geburtstag** |
| **Getrennte Komposita** — zieht getrennt getippte Nomen zusammen *(mit Tippfehler ab 1 Bienenstreifen; zwei gültige Nomen ab 3 Bienenstreifen)* | `fer gessen` → **vergessen** · `ein baum haus` → **Baumhaus** |
| **Verschmolzene Phrasen** — trennt zusammengetippte Phrasen *(schützt Nomen-Komposita & trennbare Verben)* | `garnicht` → **gar nicht** · `aufjedenfall` → **auf jeden Fall** |
| **Plural `-e → -en`** — ergänzt fehlendes Plural-`-n` bei regulär gebildeten `-e`-Pluralen | `Papageie` → **Papageien** · `Diamante` → **Diamanten** |
| **Smarte Großschreibung** — erkennt Nomen vs. Verb automatisch über die Häufigkeit der 3. Person | `hols` → **Holz** · `fackl` → **Fackel** · `fale` → **falle** |
| **Gaming- & Verb-Bildung** — akzeptiert Mix-Komposita, `mit-`-Verben & gebeugte Denglisch-Verben | `Netherportal` ✓ · `Diaschwert` ✓ · `mitsammeln` ✓ · `gefarmt` ✓ |
| **Verb-Kongruenz (`du`, `wir`, `ihr`)** — erkennt falsche Verb-Endungen & Vokalwechsel im Satz *(`du` ab 2 Bienenstreifen; `wir`/`ihr` ab 3 Bienenstreifen — mit strengen Guards für Adjektive, Partizipien & 3.-Person-Sätze wie „er kommt her und hilft mir“)* | `du spielt` → **spielst** · `wir hat` → **haben** · `ihr hilft` / `kommt her und hilft mir` → **helft** · `dass ihr stirbt` → **sterbt** |
| **Verwechslungs-Paare im Satz *(14 Paare + `[?]`-Merkregel)*** — **2 Bienenstreifen** (`seid/seit`, `tot/Tod`, `wieder/wider`, `viel/fiel`, `war/wahr`, `mehr/Meer`, `sahen/Sachen`) & **3 Bienenstreifen** (`man/Mann`, `den/denn`, `wen/wenn`, `im/ihm`, `in/ihn`, `das/dass`, `ist/isst`) · zeigt himmelblauen Mini-Hinweis + **`[?]`** direkt zum **Lückentext-Training im Bienen-Heft** *(27 Regeln, 190 Sätze)* | `wo seit ihr` → **seid** · `seid 2 h` → **seit** · `ich bin tod` → **tot** · `zu fiel` → **viel** · `im mehr` → **Meer** · `warum den` → **denn** |
| **Gesprochene Kurzformen** — löst `-ma`/`-mal`, `-ste`/`-stn`, `-s`, `aufm`/`mitm`, `i- → irgend-`, `-n → -en` auf | `kokmal` → **guck mal** · `willstn` → **willst du denn** · `aufm` → **auf dem** · `gehn` → **gehen** |
| **Kontext-Kurzform *(Locker/Normal)*** — unterscheidet `hole es` von `Holz` anhand der Nachbarwörter | `ich hols kurz` ✓ · `gib mir hols` → **Holz** |

### 🛡️ Chat-Schutz & Helfer *(parallel über die ganze Nachricht)*

| Automatische Regel | Beispiele |
| :--- | :--- |
| **2-Stufen-Freundlichkeitsfilter** — **`STRENG`** *(Beleidigungen & Flüche)*, **`LOCKER`** *(nur Beleidigungen)* oder **`AUS`** inkl. Zahlenschreibweise, Dehnung & Schutz harmloser Wörter · **2×-Enter-Pause** bei Beleidigungen | `f1ck dich`, `scheisssse` → Hinweis · normale Wörter ✓ |
| **Caps-Lock-Helfer** — bei versehentlicher Großschrift (`≥ 8` Buchstaben, `≥ 75 %` groß): `[Ausschalten?]`-Skizze + **`[Klein machen]`** mit natürlicher Groß-/Kleinschreibung & Hover-Vorschau | `HALLO MAX ICH BRAUCHE HOLZ` → **Hallo Max ich brauche Holz** |
| **Zeichenflut-Kürzer** — ab `6` gleichen Zeichen oder überdehnten Wörtern: **`[Kürzen]`** per Wörterbuch & Hover-Vorschau *(kurze Gefühls-Dehnungen wie `soooo` bleiben frei)* | `hhhhhaaaaaaallllllooooooo` → **hallo** · `??????????` → **??** |
| **Spam- & Gedulds-Hinweis + `[?]`-Erklärkarten** — erinnert ruhig bei Wiederholung (`< 3 min`), Schnellfeuer (`≥ 3` in `10 s`) & ungeduldigen `?`/`???` (`< 90 s` ohne Antwort; vergessenes `?` frei); an jedem Chat-Banner erklärt ein kleines **`[?]`** kindgerecht die Wirkung im gemeinsamen Chat | `???` nach unbeantworteter Frage → *„Hab kurz Geduld!“* |
| **Namens- & 1–2-Wort-Schutz** — schützt Fantasienamen (Großschreibung/Endung) & zieht bei 1–2-Wort-Nachrichten ohne Satzkontext das Limit enger (`≤ 0,85` bzw. Top-3.000-Wörter ab 5 Zeichen wie `10 Stunen → Stunden`) | `Valoria`, `Mordor`, `Yeet`, `Stüß` → *(bleibt still)* |

<br/>

> [!TIP]
> **Idee für eine neue Grundschul-Regel? An diesen 4 Stellschrauben setzt sie an:**
>
> | Stellschraube | Leitfrage für neue Regeln | Beispiele |
> | :--- | :--- | :--- |
> | **1. Klang-Faltung** | Welche Buchstabenfolgen hören Kinder praktisch gleich und gehören in denselben Laut-Topf? | `schp → sp` · `-er → -a` · `äu/eu/oi` |
> | **2. Laut-/Tasten-Kosten** | Wie „billig“ ist eine Verwechslung — und gilt sie **beidseitig** oder **nur vorwärts** (Kind lässt etwas weg)? | `eu ↔ äu` (beide) vs. `tuam → Turm`, `habn → haben` (nur vorwärts) |
> | **3. Wortbildung & Generatoren** | Welches Muster gilt systematisch an Wortanfang, -ende oder -grenze für hunderte Wörter? | `s- → sch-` (`sule`) · `-e → -en` (`Papageie`) · `-ma → mal` · Kompositum halbieren |
> | **4. 2-Wort-Kontext** | Welcher Kinderfehler ergibt ein *anderes gültiges Wort*, das sich aber am Nachbarwort entlarven lässt? | `du spielt → spielst` · `wo seit ihr → seid` · `gib mir hols → Holz` |
>
> **Kurze Gegenprobe für jede Idee:** *Könnte die Regel harmlose Spielernamen, Fantasiewörter (`Valoria`, `Mordor`) oder echte andere Wörter kaputt-korrigieren?* Für echte Einzel-Ausnahmen (`tüs → Tschüss`, `insoldi → Entschuldigung`) reicht statt einer Regel ein kurzer Eintrag in der Direkt-Liste.

---

## 4. Benchmarks — Grundschul-Fokus vs. klassische Spellchecker

Allgemeine Rechtschreibprüfer rechnen fast nur mit **Buchstabenabstand** — für typische Grundschul-Lautfehler (`Bauschtein`, `sule`, `tuam`, `fershlafen`) reicht das nicht. Getestet an **3.945 ungesehenen Blind-Wörtern** *(16 Fehlerkategorien, 0 Direkt-Korrekturen)* und **600 echten Minecraft- & Chat-Begriffen** *(höher = besser ↑)*:

| Mod | **Top-1** *(3.945 Blind)* | **Top-3** *(3.945 Blind)* | **Doppelfehler** *(Top-1)* | **`schp/scht/-a`** *(Top-1)* | **`s- → sch-`** *(Top-1)* | **MC & Chat** *(600 akzeptiert)* |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **🐝 Buchstabierbiene** | **91,8 %** | **96,5 %** | **85,2 %** | **98,8 %** | **75,6 %** | **100,0 %** |
| Spell Checker *(Mrbysco 16.0)* | 65,2 % | 70,8 % | 21,2 % | 2,0 % | 0,0 % | 21,8 % |
| Chat Spellcheck *(2.0.1)* | 50,2 % | 56,0 % | 29,6 % | 8,8 % | 17,2 % | 62,8 % |

- 🛡️ **Phantasienamen-Schutz *(300 erfundene Welten-, Städte- & RPG-Namen)*:** **94,0 %** (`282/300`) bleiben bei Buchstabierbiene komplett still ohne unsinniges Rate-Popup *(Details & Diagramme in der [README](../README.md))*.
- 🧠 **Satz-, Wortgrenzen- & Fehlalarm-Benchmarks *(reproduzierbar per `./gradlew test`, > 28.000 Prüffälle)*:**
  - **6-Dimensionen Satz- & Wortgrenzen-Benchmark *(368 Held-Out-Sätze)*:** **100,0 % Precision · 96,3 % Recall · 0,00 % FPR** *(Einzelwort-Mods strukturell 0,0 %)*.
  - **1-Zeichen-Leerzeichen-Verschieber *(375 Blind-Shifts + 175 FP-Fallen)*:** **100,0 % Precision · 80,0 % Recall · 0,00 % FPR** — zusätzlich auf **134.220 echten Chat-Nachrichten** eines ganzen Jahres geprüft (**90 Treffer, 97,8 %–98,9 % Precision, < 0,001 % FPR**).
  - **Adversarial-False-Positive-Schild *(168 Red-Team-Fallen + 282 gültige Sätze)*:** **0 / 450 = 0,00 % Fehlalarme** auf höchster Tipp-Stufe.
  - **Schweizer Deutsch *(alle 272 Top-20k-`ß`-Wörter + 200 Blind-Mutationen)*:** **100,0 % akzeptiert (`0/1.088` FPR)**, **0 `ß`-Vorschläge**, **85,0 % Top-1 / 91,5 % Top-3**.
  - **Flüchtigkeits-Filter & Freundlichkeits-Scunthorpe-Schild:** **0,00 % FPR** auf **1.300** echten Rechtschreibfehlern (`isPureKeyboardSlip`) und **0,00 % FPR** auf **26.021** harmlosen deutschen/Allowlist-Wörtern (`FamilyFriendlyFilter`), bei **~2,0–2,4 ms Median-Latenz** pro Chat-Nachricht.

---

## 5. Wörterbücher & Wortlisten *(100 % offline)*

| Basis-Wörterbuch | Umfang | Quelle & Aufgabe |
| :--- | :---: | :--- |
| **Deutsch (`de_DE`)** | ~258.200 Stämme | **[igerman98](https://www.j3e.de/ispell/igerman98/) / `de_DE_frami`** (GPLv2/v3) — deutscher Wortschatz inkl. Beugungen & Komposita |
| **Worthäufigkeiten** | Top 80.000 *(aus 99.918)* | **[SymSpell](https://github.com/wolfgarbe/SymSpell) / [Google Books Ngrams](https://storage.googleapis.com/books/ngrams/books/datasetsv2.html)** (MIT / CC BY 3.0) — sortiert Alltagswörter vor seltene Exoten |
| **Englisch (`en_US`)** | ~47.550 Stämme | **[SCOWL / Aspell](https://wordlist.aspell.net/)** — englisches Gaming-Vokabular (ab 5 Buchstaben) & englische Sätze |
| **Live-Minecraft & Mods (`de_de`)** | *automatisch* | Liest beim Start & nach Sprach-/Ressourcenpaket-Wechsel alle lokalisierten **Block-, Item- & Kreaturnamen** direkt aus Minecrafts Sprachsystem ein |

*(Die lokale Wörterbuch-Engine basiert auf **[Apache Lucene](https://lucene.apache.org/)** Hunspell; vollständige Lizenz- & Urheberangaben siehe **[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md)**.)*

### 🗂️ Alle 9 handgepflegten Spezial- & Server-Wortlisten

| Liste (`assets/buchstabierbiene/lists/`) | Umfang | Inhalt & Beispiele |
| :--- | :---: | :--- |
| **[`allowlist_chat.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_chat.txt)** | 309 | Chat-Grüße, Kürzel & Kosenamen (`gg`, `wc`, `bzw`, `jop`, `mid`, `cringe`, `slay`, `hundi`) |
| **[`allowlist_minecraft.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_minecraft.txt)** | 529 | Minecraft **1.0–26.4 („Deep Freeze“)**, Verzauberungen, PvP, Denglisch-Verben & Modi (`Netherit`, `Brucheis`, `Frostbite`, `Enderchest`) |
| **[`allowlist_kids_world.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_kids_world.txt)** | 52 | Kinder-Lebenswelt & Hobbys (`Roblox`, `Pokémon`, `Ninjago`, `Toniebox`, `Hytale`, `Capybara`) |
| **[`allowlist_english_short.txt`](../src/client/resources/assets/buchstabierbiene/lists/allowlist_english_short.txt)** | 99 | Erlaubte kurze 3–4-Buchstaben-Gaming-Wörter (`nice`, `cool`, `game`, `mace`, `raid`, `trap`, `heal`, `rush`) |
| **[`colloquial_modes.txt`](../src/client/resources/assets/buchstabierbiene/lists/colloquial_modes.txt)** | 154 | Umgangssprache je Strenge (`is`, `nich`, `hab`, `kannste`), Lexikon-Fallen (`gros`, `heist`, `letzen`) & Nomen-Großschreibung |
| **[`kids_overrides.txt`](../src/client/resources/assets/buchstabierbiene/lists/kids_overrides.txt)** | 79 | Feste Direkt-Korrekturen für ultrakurze Wörter, Dialekte & Streng-Kürzungen (`is → ist`, `wat → was`, `dat → das`, `eigl → eigentlich`, `tüs → Tschüss`) |
| **[`unfriendly_filter.txt`](../src/client/resources/assets/buchstabierbiene/lists/unfriendly_filter.txt)** | 136 | Grundmuster für **Stufe 1 (Beleidigungen: 110)** & **Stufe 2 (Flüche: 26)** — Varianten & Wörterbuch-Schutz laufen im Code |
| **[`blocked_suggestions.txt`](../src/client/resources/assets/buchstabierbiene/lists/blocked_suggestions.txt)** | 488 | Jugendschutz- & Rausch-Sperrliste (sperrt > 1.500 unpassende Wörter & Nachnamen wie *Schmidt* statt *Schmied*) |
| **`woerter.txt` / `server_words.txt` / `server_vocab.json`** | *frei* | Eigene Wörter (auch live im Spiel über **„Wörter & Namen“**), Server-Resource-Pack & anonym gelernte Server-Begriffe pro Server |

---

> 📒 **Weiterlesen:** Wie das Bienen-Heft, die **Sterne (`★`)**, die **12 Bienenstock-Ränge**, die **Langzeit-Timer** und der **Eltern-Lob-Export** funktionieren, zeigt **[lernen-und-leveln.md](lernen-und-leveln.md)** · Technische Entwickler-Referenz: **[sprachregeln.md](sprachregeln.md)** · Zurück zur **[README](../README.md)**.
