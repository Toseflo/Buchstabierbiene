# Changelog

Alle nennenswerten Änderungen an **Buchstabierbiene** werden hier dokumentiert.

## [1.0.0-beta.2+mc26.3] — 2026-12-29

### Hinzugefügt
- **Amboss-Schreibhilfe** (`BeeAnvilBar`, `AbstractContainerScreenMixin`, `AnvilScreenAccessor`): Sanfte Vorschlagleiste über dem Amboss beim Umbenennen von Items/Namensschildern — bleibt beim unveränderten Standardnamen still, respektiert das 50-Zeichen-Limit und erlaubt 1-Klick-Ausblenden (`×`) für eigene Haustier-/Fantasienamen.
- **Bienen-Heft-Export (`Übersicht .txt`)**: Speichert eine wertschätzende lokale Lernübersicht (`config/buchstabierbiene/bienen-heft-uebersicht.txt`) für Eltern & Lehrkräfte (mit `Shift+Klick` zum Ordner-Öffnen).
- **Wortlisten-Lint-Test (`WordListsLintTest`)**: Automatische JUnit-5-Prüfung aller 8 Wortlisten auf UTF-8-Hygiene, Duplikatfreiheit, alphabetische Sortierung, gültige Regex und Sektionskonsistenz.
- **Neue Ingame-Screenshots**: `09_book_helper.png`, `10_chat_capslock_banner.png` sowie aktualisierte `04_bienen_heft.png` und `05_settings.png`.

### Behoben & Geändert
- **Wichtiger Mixin-Fix** für `BookEditScreenMixin` und `AbstractSignEditScreenMixin` (`mouseClicked` korrekt via `@Override` statt `@Inject`, da beide Screens `mouseClicked` von `Screen` erben — entdeckt durch den erweiterten Client-GameTest).
- **`fabric.mod.json` auf `minecraft: ~26.3` präzisiert**, da Minecraft `26.4` brechende UI-API-Änderungen (`extractRenderState(GuiGraphicsExtractor)`, `AbstractSignEditScreen`-Umbau) eingeführt hat.
- **Wortlisten bereinigt**: Doppeltes `ma` aus `colloquial_modes.txt [strict_disallowed]` entfernt; `fkn` / `fkng` in `unfriendly_filter.txt` sortiert.
- **GitHub Actions** (`ci.yml`, `release.yml`) auf `checkout@v5`, `setup-java@v5` und `setup-gradle@v5` (Node 24) aktualisiert.

## [1.0.0-beta.1+mc26.3] — 2026-12-29

### Hinzugefügt
- **Grundschul-Phonetik & 100 % Offline-Rechtschreibhilfe** über Apache Lucene Hunspell (`de_DE` + `en_US`) mit gelber Diff-Markierung (`WordDiff`), dynamischer Tipp-Pause und 3 Strenge-Stufen (*Locker*, *Normal*, *Streng*) sowie optionalem **Schweizer Deutsch (`ss` statt `ß`)**.
- **Schreibhilfe im Chat, auf allen 4 Schild-Zeilen & in Büchern** (`BeeChatBar`, `BeeSignBar`, `BeeBookBar`) inkl. optionalem *„Selbst abtippen“*-Modus.
- **Mein Bienen-Heft** (`BienenHeftScreen`) mit ruhigem Linienpapier, gelbem Textmarker, freiwilligem *„Schau – Merk – Tipp!“*-Übungsmodus (inkl. *„Nächstes Wort ›“*-Fluss & *„Heute: X“*), 3-Waben-Fortschritt und 8 Bienenstock-Rängen.
- **Zweistufiger Freundlichkeits-Filter** (`STRENG` / `LOCKER` / `AUS`) mit algorithmischer Umlaut-, Dehnungs-, Leetspeak- & Lautskelett-Normalisierung und Wörterbuch-Veto gegen Fehlalarme (**0 Beleidigungs-Fehlalarme auf 134.220 Jahres-Nachrichten**).
- **Sanfte Chat-Helfer:** Feststelltasten-Erkennung (*Caps Lock*) mit **`[Klein machen]`** (intelligente Groß-/Kleinschreibung + Hover-Vorschau) und visueller Tastatur-Erklärkarte (`[Ausschalten?]`), Zeichenflut-**`[Kürzen]`** mit Wörterbuch-Entdehnung sowie Mehrfach-Nachrichten-Spam-Hinweis.
- **Modulare Wortlisten** (`assets/buchstabierbiene/lists/`) inkl. Minecraft-Vokabular bis `26.4` („Deep Freeze“), allgemeiner Denglisch-Verb-Flexion, automatischer Spielernamen-/Server-Wort-Erkennung und optionaler `woerter.txt` / `server_words.txt`.
- **Qualität, CI & Dokumentation:** JUnit-5-Testsuite (`./gradlew test`), GitHub Actions CI & automatisches Tag-Release (`v*`), `README.md`, `docs/wie-die-biene-denkt.md`, `docs/sprachregeln.md`, 3 druckfertige PDFs und vollständige Lizenzhinweise im `.jar` (`THIRD_PARTY_NOTICES.md`, `LICENSES/GPL-3.0.txt`).
