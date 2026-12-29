# Mithelfen an Buchstabierbiene 🐝

Vielen Dank für dein Interesse an **Buchstabierbiene**! Besonders hilfreich sind Meldungen aus dem echten Minecraft-Alltag (Kinder-Tippfehler, fehlende Minecraft-/Chat-Wörter oder Fehlalarme).

## 1. Fehlende Wörter oder Fehlalarme melden
Du musst keinen Code schreiben, um zu helfen! Erstelle einfach ein kurzes Issue über die Vorlage **„Wortwunsch / Fehlalarm melden“** und nenne:
- das Wort (gerne mit dem kurzen Beispielsatz),
- was die Biene getan hat und was du stattdessen erwartet hättest.

## 2. Wortlisten per Pull Request ergänzen
Alle handgepflegten Listen liegen alphabetisch sortiert unter `src/client/resources/assets/buchstabierbiene/lists/`:
- `allowlist_chat.txt` — Chat-Grüße, Kürzel, Kosenamen & familienfreundliche Jugendsprache
- `allowlist_minecraft.txt` — Minecraft-Begriffe (großgeschriebene Nomen `>= 5` Zeichen werden automatisch auch als Tippfehler-Ziel indexiert)
- `allowlist_kids_world.txt` — Kinder-Lebenswelt, Spiele & Hobbys (7–11 Jahre)
- `allowlist_english_short.txt` — Erlaubte kurze Englischwörter (3–4 Buchstaben)
- `colloquial_modes.txt` — Umgangssprache nach Strenge (`[relaxed_only]`, `[strict_disallowed]`, `[force_flag]`, `[prefer_capitalized]`)
- `kids_overrides.txt` — Feste Direkt-Korrekturen (`falsch = richtig`) — bitte nur für echte Sonderfälle nutzen, die sich nicht allgemein über Regeln lösen lassen
- `blocked_suggestions.txt` — Wörter/Stämme, die niemals als Korrektur vorgeschlagen werden dürfen
- `unfriendly_filter.txt` — Zweistufige Grundmuster für Beleidigungen (`[insult_*]`) und Flüche (`[swear_*]`)

## 3. Lokal bauen & testen
- **Voraussetzungen:** Java `25`, Minecraft `26.3` (Fabric Loom)
- **Build:**
  ```bash
  ./gradlew build        # macOS / Linux
  .\gradlew.bat build    # Windows (PowerShell)
  ```
- **Ingame-Screenshots (Fabric Client GameTest):**
  ```bash
  ./gradlew runClientGameTest
  ```
- **Architektur-Doku:** Siehe [`docs/wie-die-biene-denkt.md`](docs/wie-die-biene-denkt.md) und [`docs/sprachregeln.md`](docs/sprachregeln.md).
