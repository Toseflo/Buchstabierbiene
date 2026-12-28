package de.tose.buchstabierbiene.core;

import org.apache.lucene.analysis.hunspell.Dictionary;
import org.apache.lucene.analysis.hunspell.Hunspell;
import org.apache.lucene.analysis.hunspell.Suggester;
import org.apache.lucene.store.ByteBuffersDirectory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/**
 * Core spellchecking and learning engine for Buchstabierbiene.
 * Combines Apache Lucene Hunspell (de_DE + optional en_US), German elementary-school
 * phonetics, 2-word compound joining ("fer schlafen" -> "verschlafen"), and kid-friendly tips.
 */
public final class SpellEngine {
    public record Suggestion(String word, List<WordDiff.Segment> diff, String tip) {}
    public record Issue(int start, int end, String typed, boolean joinedCompound, List<Suggestion> suggestions) {}

    /** Archaic/dialectal forms & English false friends that are almost always German kid typos in chat. */
    private static final Set<String> FORCE_FLAG = Set.of(
        "platziren", "vielire", "fil", "ni", "wi", "hir", "dan", "kan", "wan",
        "ain", "aine", "ish", "auh", "aur", "sain", "nain", "gipt", "disen",
        "jetst", "mahe", "braure", "potal", "mackiren",
        "must", "felt", "said", "sits", "gets"
    );

    private volatile Hunspell deHunspell;
    private volatile Suggester deSuggester;
    private volatile Hunspell enHunspell;
    private volatile boolean ready = false;
    private volatile boolean enableEnglish = true;

    private final GermanPhonetics phonetics = new GermanPhonetics();
    private final Set<String> allowlist = ConcurrentHashMap.newKeySet();
    private final Set<String> domainTerms = ConcurrentHashMap.newKeySet();
    private final Map<String, Boolean> correctCache = new ConcurrentHashMap<>();
    private final Map<String, List<Suggestion>> suggestionCache = new ConcurrentHashMap<>();

    public void load(Function<String, InputStream> resourceLoader) throws Exception {
        // 1. Load German Hunspell
        try (InputStream aff = Objects.requireNonNull(resourceLoader.apply("dictionaries/de_DE.aff"), "de_DE.aff");
             InputStream dic = Objects.requireNonNull(resourceLoader.apply("dictionaries/de_DE.dic"), "de_DE.dic")) {
            Dictionary dict = new Dictionary(new ByteBuffersDirectory(), "de_DE", aff, dic);
            this.deHunspell = new Hunspell(dict);
            this.deSuggester = new Suggester(dict);
        }

        // 2. Load English Hunspell (optional, for Denglisch in MC chat)
        try (InputStream aff = resourceLoader.apply("dictionaries/en_US.aff");
             InputStream dic = resourceLoader.apply("dictionaries/en_US.dic")) {
            if (aff != null && dic != null) {
                Dictionary dict = new Dictionary(new ByteBuffersDirectory(), "en_US", aff, dic);
                this.enHunspell = new Hunspell(dict);
            }
        }

        // 3. Load allowlist
        try (InputStream is = resourceLoader.apply("allowlist.txt")) {
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (!line.isEmpty() && !line.startsWith("#")) {
                            allowlist.add(line.toLowerCase(Locale.GERMAN));
                        }
                    }
                }
            }
        }

        // 4. Load German word frequency list & build phonetic index (top 22k everyday German words, fast!)
        try (InputStream is = resourceLoader.apply("frequency/de_word_frequency.txt")) {
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    int rank = 0;
                    while ((line = br.readLine()) != null && rank < 22_000) {
                        int tab = line.indexOf('\t');
                        String raw = (tab > 0 ? line.substring(0, tab) : line).trim();
                        if (raw.length() < 2) continue;
                        // Fast check: only validate words <= 18 chars
                        if (raw.length() <= 18) {
                            String canonical = resolveCanonicalGerman(raw);
                            if (canonical != null) {
                                phonetics.addWord(canonical, rank++);
                            }
                        }
                    }
                }
            }
        }

        this.ready = true;
    }

    public boolean isReady() {
        return ready;
    }

    public void setEnableEnglish(boolean enableEnglish) {
        if (this.enableEnglish != enableEnglish) {
            this.enableEnglish = enableEnglish;
            this.correctCache.clear();
        }
    }

    public void addDomainTerms(Collection<String> terms) {
        for (String t : terms) {
            if (t != null && t.length() >= 2) {
                domainTerms.add(t.toLowerCase(Locale.GERMAN));
            }
        }
    }

    /**
     * Checks a full chat message and returns all spelling issues (including 2-word joined compounds
     * like "fer schlafen" -> "verschlafen").
     */
    public List<Issue> checkMessage(String text, Collection<String> onlinePlayers) {
        if (!ready || text == null || text.isBlank()) {
            return List.of();
        }
        List<TextTokenizer.Token> tokens = TextTokenizer.tokenize(text);
        if (tokens.isEmpty()) {
            return List.of();
        }

        Set<String> playerNames = onlinePlayers == null || onlinePlayers.isEmpty()
            ? Set.of()
            : TextTokenizer.expandPlayerNicknames(onlinePlayers);

        List<Issue> issues = new ArrayList<>();
        int i = 0;
        while (i < tokens.size()) {
            TextTokenizer.Token tok = tokens.get(i);
            boolean tokOk = isAccepted(tok.text(), playerNames);

            // Check 2-word mistakenly split compound (e.g. "fer schlafen" -> "verschlafen", "feuer seug" -> "Feuerzeug")
            if (i + 1 < tokens.size()) {
                TextTokenizer.Token next = tokens.get(i + 1);
                boolean nextOk = isAccepted(next.text(), playerNames);
                // Only consider joining if separated by a single space and at least one token is misspelled
                if ((!tokOk || !nextOk) && next.start() - tok.end() == 1) {
                    Optional<String> joined = tryJoinCompound(tok.text(), next.text());
                    if (joined.isPresent()) {
                        String corr = joined.get();
                        String typedPair = text.substring(tok.start(), next.end());
                        Suggestion sug = new Suggestion(
                            corr,
                            WordDiff.diff(typedPair, corr),
                            WordDiff.explainTip(typedPair, corr, true)
                        );
                        issues.add(new Issue(tok.start(), next.end(), typedPair, true, List.of(sug)));
                        i += 2;
                        continue;
                    }
                }
            }

            if (!tokOk) {
                List<Suggestion> sugs = suggest(tok.text());
                issues.add(new Issue(tok.start(), tok.end(), tok.text(), false, sugs));
            }
            i++;
        }
        return issues;
    }

    /**
     * Checks whether a single word is acceptable in casual German (+ optional English) Minecraft chat.
     * Uses loose capitalization (lowercase nouns are allowed).
     */
    public boolean isAccepted(String word, Set<String> playerNames) {
        if (word == null || word.length() < 2) return true;
        String lower = word.toLowerCase(Locale.GERMAN);

        if (playerNames.contains(lower)) return true;
        if (FORCE_FLAG.contains(lower)) return false;
        if (allowlist.contains(lower) || domainTerms.contains(lower)) return true;

        Boolean cached = correctCache.get(lower);
        if (cached != null) return cached;

        boolean ok = isCorrectInDictionaries(word, lower);
        if (!ok) {
            // Check unstretched chat forms like "sooooo" -> "so", "HILFEEEE" -> "Hilfe"
            for (String unstretched : TextTokenizer.unstretchCandidates(word)) {
                String uLow = unstretched.toLowerCase(Locale.GERMAN);
                if (allowlist.contains(uLow) || isCorrectInDictionaries(unstretched, uLow)) {
                    ok = true;
                    break;
                }
            }
        }
        if (correctCache.size() < 20_000) {
            correctCache.put(lower, ok);
        }
        return ok;
    }

    /**
     * Generates up to 3 kid-friendly German spelling suggestions with diff highlighting and tips.
     */
    public List<Suggestion> suggest(String word) {
        if (!ready || word == null || word.isBlank()) return List.of();
        String lower = word.toLowerCase(Locale.GERMAN);
        List<Suggestion> cached = suggestionCache.get(lower);
        if (cached != null) return cached;

        LinkedHashMap<String, Double> ranked = new LinkedHashMap<>();

        // 1. Curated Grundschul overrides (highest priority — if unambiguous, return ONLY the clear override(s)!)
        List<String> overrides = phonetics.overrideSuggestions(lower);
        if (!overrides.isEmpty()) {
            List<Suggestion> direct = overrides.stream()
                .filter(w -> !w.equalsIgnoreCase(word))
                .limit(3)
                .map(w -> new Suggestion(w, WordDiff.diff(word, w), WordDiff.explainTip(word, w, false)))
                .toList();
            if (suggestionCache.size() < 10_000) {
                suggestionCache.put(lower, direct);
            }
            return direct;
        }

        // 2. German phonetic suggestions (excels at "Schreiben nach Gehör")
        List<String> phoneticSugs = phonetics.suggestPhonetic(lower, 6);
        for (String cand : phoneticSugs) {
            if (phonetics.isBlockedSuggestion(cand)) continue;
            double d = GermanPhonetics.weightedDistance(lower, cand.toLowerCase(Locale.GERMAN));
            double freq = Math.log10(phonetics.frequencyRank(cand) + 10.0) * 0.18;
            ranked.merge(cand, d + freq, Math::min);
        }

        // 3. Hunspell suggestions (excels at split words, inflections, compounds)
        List<String> hunspellSugs = new ArrayList<>();
        try {
            hunspellSugs.addAll(deSuggester.suggestNoTimeout(lower, () -> {}));
            if (hunspellSugs.size() < 3) {
                String cap = capitalize(lower);
                for (String s : deSuggester.suggestNoTimeout(cap, () -> {})) {
                    if (!hunspellSugs.contains(s)) hunspellSugs.add(s);
                }
            }
        } catch (Exception ignored) {}

        for (int i = 0; i < Math.min(8, hunspellSugs.size()); i++) {
            String cand = hunspellSugs.get(i);
            if (phonetics.isBlockedSuggestion(cand)) continue;
            if (cand.contains("-") && !lower.contains("-")) continue;
            String cLow = cand.toLowerCase(Locale.GERMAN);
            String pretty = phonetics.canonicalCasing(cLow).orElse(cand);
            double d = GermanPhonetics.weightedDistance(lower, cLow);
            double freq = Math.log10(phonetics.frequencyRank(pretty) + 10.0) * 0.22;
            double bonus = (i == 0) ? -0.15 : 0.0;
            ranked.merge(pretty, d + freq + bonus, Math::min);
        }

        // Deduplicate case-insensitively, keeping best-scored form
        Map<String, Map.Entry<String, Double>> dedup = new LinkedHashMap<>();
        ranked.entrySet().stream()
            .sorted(Comparator.comparingDouble(Map.Entry::getValue))
            .forEach(e -> {
                if (!e.getKey().equalsIgnoreCase(word)) {
                    dedup.putIfAbsent(e.getKey().toLowerCase(Locale.GERMAN), e);
                }
            });

        // Confidence-based pruning: show ONLY #1 when it is clearly the best everyday word;
        // show #2 (or #3) ONLY when genuinely close in score AND a common everyday word kids know!
        List<Map.Entry<String, Double>> sorted = new ArrayList<>(dedup.values());
        List<String> chosen = new ArrayList<>();
        if (!sorted.isEmpty()) {
            double bestScore = sorted.get(0).getValue();
            chosen.add(sorted.get(0).getKey());
            for (int i = 1; i < sorted.size() && chosen.size() < 3; i++) {
                String cand = sorted.get(i).getKey();
                double score = sorted.get(i).getValue();
                if (score - bestScore <= 0.35 && phonetics.frequencyRank(cand) < 4000) {
                    chosen.add(cand);
                }
            }
        }

        List<Suggestion> result = chosen.stream()
            .map(w -> new Suggestion(w, WordDiff.diff(word, w), WordDiff.explainTip(word, w, false)))
            .toList();

        if (suggestionCache.size() < 10_000) {
            suggestionCache.put(lower, result);
        }
        return result;
    }

    /**
     * Checks whether two adjacent tokens form a valid German compound word
     * (either directly or after applying Grundschul phonetic normalization, e.g. "fer"+"schlafen" -> "verschlafen",
     * "feuer"+"seug" -> "Feuerzeug").
     */
    private Optional<String> tryJoinCompound(String a, String b) {
        String aLow = a.toLowerCase(Locale.GERMAN);
        String bLow = b.toLowerCase(Locale.GERMAN);
        // Never merge short single-word kid typos ("er wa" -> "etwa", "zu fil" -> "Zufall")!
        if (aLow.length() < 3 || bLow.length() < 3) {
            return Optional.empty();
        }
        if (!phonetics.overrideSuggestions(aLow).isEmpty() || !phonetics.overrideSuggestions(bLow).isEmpty()) {
            return Optional.empty();
        }
        String direct = aLow + bLow;
        if (direct.length() < 7) {
            return Optional.empty();
        }

        // Direct valid compound
        String canon = resolveCanonicalGerman(direct);
        if (canon != null && phonetics.frequencyRank(canon) < 30_000) {
            return Optional.of(canon);
        }

        // Common prefix fixes for German kids: "fer" + verb -> "ver...", "for" + verb -> "vor..."
        if (aLow.equals("fer")) {
            String ver = "ver" + bLow;
            String vCanon = resolveCanonicalGerman(ver);
            if (vCanon != null && phonetics.frequencyRank(vCanon) < 30_000) return Optional.of(vCanon);
        }
        if (aLow.equals("for")) {
            String vor = "vor" + bLow;
            String vCanon = resolveCanonicalGerman(vor);
            if (vCanon != null && phonetics.frequencyRank(vCanon) < 20_000) return Optional.of(vCanon);
        }

        // Phonetic match on concatenated pair (e.g. "feuer" + "seug" -> "Feuerzeug")
        List<String> ph = phonetics.suggestPhonetic(direct, 3);
        for (String cand : ph) {
            double dist = GermanPhonetics.weightedDistance(direct, cand.toLowerCase(Locale.GERMAN));
            if (dist <= 1.25 && phonetics.frequencyRank(cand) < 20_000) {
                return Optional.of(cand);
            }
        }
        return Optional.empty();
    }

    private boolean isCorrectInDictionaries(String original, String lower) {
        if (deHunspell != null) {
            if (deHunspell.spell(original) || deHunspell.spell(lower) || deHunspell.spell(capitalize(lower))) {
                return true;
            }
        }
        // Only check English dictionary for words >= 4 chars so short German kid typos
        // ("for" -> vor, "get" -> geht, "bet" -> Bett, "sat" -> satt, "sin" -> Sinn, "nit" -> nicht) are still caught!
        if (enableEnglish && enHunspell != null && lower.length() >= 4) {
            if (enHunspell.spell(original) || enHunspell.spell(lower) || enHunspell.spell(capitalize(lower))) {
                return true;
            }
        }
        return false;
    }

    private String resolveCanonicalGerman(String word) {
        if (deHunspell == null) return null;
        // Preserve original frequency-list casing first (keeps nouns like "Regen", "Angst", "Platz", "Essen" capitalized!)
        if (deHunspell.spell(word)) return word;
        String cap = capitalize(word.toLowerCase(Locale.GERMAN));
        if (deHunspell.spell(cap)) return cap;
        String lower = word.toLowerCase(Locale.GERMAN);
        if (deHunspell.spell(lower)) return lower;
        return null;
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
