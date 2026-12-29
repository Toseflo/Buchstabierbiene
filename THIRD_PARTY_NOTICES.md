# Drittanbieter-Quellen & Lizenzen (Third-Party Notices)

Buchstabierbiene arbeitet zu 100 % offline. Der eigene Mod-Quellcode steht unter der **MIT-Lizenz** ([`LICENSE`](LICENSE)); die gebündelten Sprachdaten liegen unter `src/client/resources/assets/buchstabierbiene/` und stehen unter folgenden Open-Source-Lizenzen:

---

## 1. Deutsche Worthäufigkeitsliste (`frequency/de_word_frequency.txt`)
- **Quelle:** Abgeleitet aus [`de-100k.txt`](https://github.com/wolfgarbe/SymSpell/tree/master/SymSpell.FrequencyDictionary) aus dem Projekt **SymSpell** von **Wolf Garbe**.
- **Datengrundlage:** Kombination aus den **Google Books Ngram**-Häufigkeitszählungen (Deutsch) und deutschen Hunspell-Wortlisten; die Häufigkeitswerte sind als `round(10 * log10(count))` skaliert.
- **Lizenzen:**
  - SymSpell Frequency Dictionary: **MIT License** (Copyright © Wolf Garbe)
  - Google Books Ngram Dataset: **Creative Commons Attribution 3.0 Unported ([CC BY 3.0](https://creativecommons.org/licenses/by/3.0/))** — Quelle: [Google Books Ngram Viewer Exports](https://storage.googleapis.com/books/ngrams/books/datasetsv2.html)

---

## 2. Deutsches Hunspell-Wörterbuch (`dictionaries/de_DE.dic`, `dictionaries/de_DE.aff`)
- **Quelle:** **igerman98** ([https://www.j3e.de/ispell/igerman98/](https://www.j3e.de/ispell/igerman98/)) mit der Erweiterung **`de_DE_frami`** (wie in LibreOffice / Mozilla verbreitet).
- **Autoren:**
  - Grundwörterbuch (`igerman98`): **Björn Jacke** (`bjoern@j3e.de`)
  - Erweiterung (`frami`): **Franz Michael Baumann** (`fm.baumann@uni-muenster.de`)
- **Lizenz:** **GNU General Public License, Version 3 (GPLv3)** (wahlweise GPLv2/v3; vollständiger Lizenztext in [`LICENSES/GPL-3.0.txt`](LICENSES/GPL-3.0.txt) und Urheberhinweise in [`de_DE-de_CH-README.txt`](src/client/resources/assets/buchstabierbiene/dictionaries/de_DE-de_CH-README.txt))

---

## 3. Englisches Hunspell-Wörterbuch (`dictionaries/en_US.dic`, `dictionaries/en_US.aff`)
- **Quelle:** **SCOWL (Spell Checker Oriented Word Lists)** / Aspell Wordlists ([https://wordlist.aspell.net/](https://wordlist.aspell.net/)), Version `2026.02.25`.
- **Autor:** **Kevin Atkinson** und Mitwirkende
- **Lizenz:** Freizügige BSD/MIT-ähnliche SCOWL-Lizenz

---

## 4. Apache Lucene Hunspell-Engine (`lucene-core`, `lucene-analysis-common`)
- **Quelle:** [Apache Lucene](https://lucene.apache.org/)
- **Lizenz:** **Apache License, Version 2.0**
