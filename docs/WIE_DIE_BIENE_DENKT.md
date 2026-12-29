# Wie die Biene denkt — Sprachregeln im Kurzüberblick

Ein kompakter 90-Sekunden-Überblick, wie **Buchstabierbiene** typische Grundschul-Tippfehler **im Minecraft-Chat und auf Schildern** erkennt und korrigiert — komplett lokal ohne Cloud, ohne erhobenen Zeigefinger und fast vollständig über Sprachregeln statt starrer Wortlisten.

*(Alle technischen Schwellenwerte, Algorithmen und Sonderfälle stehen in **[SPRACHREGELN.md](SPRACHREGELN.md)**.)*

---

## 1. Wann greift die Biene überhaupt ein?

<p align="center">
  <img src="screenshots/flowchart_pruefung.svg" alt="5-stufiger Vorfilter der Buchstabierbiene" width="840"/>
</p>

Auf Basis eines deutschen Standard-Wörterbuchs (Hunspell) lässt die Biene zuerst alles durch, was im Spielalltag völlig normal ist — damit Kinder nicht von unnötigen roten Linien genervt werden:

- **Befehle vs. echter Chat:** Gameplay-Befehle (`/tp`, `/plot`) werden ignoriert, echte Server-Chatkanäle (`/msg`, `/g` usw.) aber automatisch erkannt und mitgeprüft.
- **Mitlernende Server-Namen:** Online-Spielernamen (`AlexCraft99` → `Alex`, `Alexs`), begrüßte Spitznamen (`Hi Mila`) und Weltennamen aus Scoreboard oder Server-Befehlen merkt sich die Biene lokal während der Sitzung.
- **Drei Strenge-Stufen:** *Locker* und *Normal* (Standard) erlauben typische Chat-Umgangssprache (`hab`, `geht's`, `rausgenommen`, gedehntes `bittee`), erkennen aber echte Fehler (`Schaaf`, `haloo`). Der Schul-Modus *Streng* weist auch auf Umgangssprache hin.
- **Englisch-Schutz gegen „False Friends“:** Englische Wörter ab 5 Buchstaben sind erlaubt. Kurze 3–4-Buchstaben-Wörter wie `dine`, `bite` oder `ale` sind in deutschen Sätzen aber fast immer Tippfehler (`deine`, `bitte`, `alle`) — sie gehen nur in echten englischen Sätzen (`"Sea of Thieves"`) oder als bekannte Gaming-Wörter (`nice`, `mace`, `raid`) durch.

---

## 2. Wie entsteht ein Vorschlag?

<p align="center">
  <img src="screenshots/flowchart_vorschlaege.svg" alt="Vorschlags-Suche der Buchstabierbiene" width="840"/>
</p>

Standard-Rechtschreibprüfungen scheitern oft, wenn Kinder **nach Gehör** schreiben (`heuser`, `geshänk`, `bwoner`, `fertich`). Buchstabierbiene kombiniert deshalb 4 Bausteine in unter 5 Millisekunden:

1. **Grundschul-Phonetik:** Faltet typische Lautverwechslungen (`äu/eu`, `ei/ai`, `v/f/w`, `sch/sh/ch`, `-ig/-ich`, stummes `h` u. a.) auf denselben Lautschlüssel. So landet `heuser` sofort bei `Häuser`, `neder` bei `Nether` und `packur` bei `Parkour`.
2. **Smarte Großschreibung bei Vorschlägen:** Viele Nomen sehen kleingeschrieben aus wie eine Ich-Verbform (*ich holze / das Holz*, *ich falle / die Falle*). Anhand der Häufigkeit echter gebeugter Verbformen (`fällt`, `bittet` = häufig → Verb; `holzt`, `fackelt` = fast nie → Nomen) erkennt die Biene für ihre Vorschläge automatisch, dass `Holz`, `Fackel` und `Schule` großgeschrieben werden, `falle`, `bitte` und `danke` aber klein bleiben.
3. **Getrennt- & Zusammenschreibung:**
   - Zieht versehentlich getrennt getippte Wörter zusammen (`fer schlafen` → **`verschlafen`**).
   - Trennt zusammengeschriebene Phrasen nach Grammatikregeln (`garnicht` → **`gar nicht`**, `aufjedenfall` → **`auf jeden Fall`**), lässt aber echte Doppelwörter (`Kohleblock`, `mitsammeln`) zusammen.
   - Repariert lange zusammengesetzte Wörter Teil für Teil — auch Deutsch-Minecraft-Mixe (`diamantspizhacke` → **`Diamantspitzhacke`**, `netherpotal` → **`Netherportal`**).
4. **Im Zweifel ruhig bleiben (*Abstention*):** Klingt ein unbekanntes Wort wie `Valoria` oder `Sternenpfad` nach keinem klaren Alltagswort, zeigt die Biene **gar kein Popup**, statt Unsinn zu raten.

---

## 3. Mit echten Daten getestet (statt am Reißbrett geraten)

Alle Regeln und Gewichte wurden an realen Daten kalibriert:
- **70.628 echte Minecraft-Chatnachrichten (3 Monate):** Reale Kinder-Tippfehler, Umgangssprache, Befehle und der Freundlichkeits-Filter (**0 Fehlalarme** auf allen 70.628 Nachrichten).
- **2.445 ungesehene deutsche Alltagswörter (ohne Ausnahmeliste getestet):** **95,8 %** landen direkt auf **Platz 1**, **98,2 %** unter den **bis zu 3 Vorschlägen** (selbst bei zwei Fehlern im selben Wort noch **86,4 %** auf Platz 1).
- **223 Minecraft- & Chat-Begriffe:** **100 %** ohne falsche Warnung akzeptiert.
- **100 erfundene Phantasie- & Weltennamen:** Bei **83 %** hält sich die Biene komplett zurück (kein falsches Raten).

---

## 4. Welche Wörterbücher & Wortlisten gibt es?

Buchstabierbiene kombiniert große Standard-Wörterbücher mit fünf kleinen, handgepflegten Listen (unter `assets/buchstabierbiene/lists/`):

- **Basis-Wörterbücher (`dictionaries/` & `frequency/`):**
  - **Deutsch (`de_DE`, Hunspell)** für den gesamten deutschen Wortschatz samt Beugungen, plus eine **Häufigkeitsliste der 80.000 häufigsten Wörter**, damit Alltagswörter immer vor seltenen Lexikon-Exoten vorgeschlagen werden.
  - **Englisch (`en_US`, Hunspell)** für englisches Gaming-Vokabular und ganze englische Sätze.
- **`allowlist.txt` (~590 Wörter — Chat-, Jugend- & Minecraft-Sprache):** Alles, was in keinem Schulwörterbuch steht, im Minecraft-Chat aber völlig normal ist — Grüße & Kürzel (`gg`, `afk`, `wb`, `idk`), Jugendsprache (`cringe`, `sus`, `wyld`), Minecraft-Begriffe (`Creeper`, `Nether`, `Redstone`, `Elytra`, `spawnen`, `craften`) sowie erlaubte kurze Englischwörter (`nice`, `cool`, `mace`, `raid`).
- **`colloquial_modes.txt` (72 Wörter — Umgangssprache je Strenge-Stufe):** Legt fest, welche Kurzformen nur im Modus *Locker* erlaubt sind (`is`, `nich`, `net`), welche im Alltag (*Normal*) durchgehen, aber im Schul-Modus *Streng* markiert werden (`hab`, `gibts`, `kannste`, `naja`, `nix`), und welche seltenen Wörterbuch-Treffer im Kinder-Chat trotzdem als Tippfehler gelten (`halo`, `file`, `stelen`).
- **`kids_overrides.txt` (39 Einträge — Kurz- & Spezialfälle):** Nur die wenigen Wörter, bei denen allgemeine Lautregeln nicht eindeutig genug wären — vor allem ultrakurze Wörter (`is → ist`, `nd → nicht / und`, `fil → viel`) und extrem verzerrte Hör-Schreibungen (`insoldi → Entschuldigung`).
- **`unfriendly_filter.txt` (92 Muster — Freundlichkeits-Hinweis):** Schimpfwörter und unfreundliche Phrasen, bei denen die Biene keinen Korrekturvorschlag zeigt, sondern ruhig an einen netten Umgangston erinnert.
- **`blocked_suggestions.txt` (61 Wörter — Jugendschutz für Vorschläge):** Begriffe aus dem Standard-Wörterbuch (z. B. Alkohol-, Drogen- oder Erwachsenenwörter), die Kindern niemals als Vorschlag angezeigt werden.
- **Eigene Ergänzungen (`woerter.txt` & `server_words.txt`):** Spieler können lokal in `config/buchstabierbiene/woerter.txt` eigene Wörter eintragen; Server-Teams können Welten- oder Event-Namen außerdem automatisch über `assets/buchstabierbiene/server_words.txt` im Server-Resource-Pack mitliefern.
