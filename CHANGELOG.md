# Changelog

Alle nennenswerten Änderungen an **Buchstabierbiene** werden hier dokumentiert.

## [1.0.0] — 2026-12-29

### Hinzugefügt
- **Grundschul-Phonetik & 100 % Offline-Rechtschreibhilfe** über Apache Lucene Hunspell (`de_DE` + `en_US`) mit gelber Diff-Markierung (`WordDiff`), dynamischer Tipp-Pause und 3 Strenge-Stufen (*Locker*, *Normal*, *Streng*) sowie optionalem **Schweizer Deutsch (`ss` statt `ß`)**.
- **Schreibhilfe im Chat & auf allen 4 Schild-Zeilen** (`BeeChatBar`, `BeeSignBar`) inkl. optionalem *„Selbst abtippen“*-Modus.
- **Mein Bienen-Heft** (`BienenHeftScreen`) mit ruhigem Linienpapier, gelbem Textmarker, freiwilligem *„Schau – Merk – Tipp!“*-Übungsmodus, 3-Waben-Fortschritt und 8 Bienenstock-Rängen.
- **Zweistufiger Freundlichkeits-Filter** (`STRENG` / `LOCKER` / `AUS`) mit algorithmischer Umlaut-, Dehnungs-, Leetspeak- & Lautskelett-Normalisierung und Wörterbuch-Veto gegen Fehlalarme.
- **Sanfte Chat-Helfer:** Feststelltasten-Erkennung (*Caps Lock*) mit **`[Klein machen]`** (intelligente Groß-/Kleinschreibung + Hover-Vorschau) und visueller Tastatur-Erklärkarte (`[Ausschalten?]`), Zeichenflut-**`[Kürzen]`** mit Wörterbuch-Entdehnung sowie Mehrfach-Nachrichten-Spam-Hinweis.
- **Modulare Wortlisten** (`assets/buchstabierbiene/lists/`) inkl. Minecraft-Vokabular bis `26.4` („Deep Freeze“), automatischer Spielernamen-/Server-Wort-Erkennung und optionaler `woerter.txt` / `server_words.txt`.
- **Dokumentation & Eltern-Handouts:** `README.md`, `docs/wie-die-biene-denkt.md`, `docs/sprachregeln.md`, 3 druckfertige PDFs und vollständige Lizenzhinweise (`THIRD_PARTY_NOTICES.md`, `LICENSES/GPL-3.0.txt`).
