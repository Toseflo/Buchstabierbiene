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

    /** Three-level strictness setting for parents & players. */
    public enum Strictness {
        RELAXED, NORMAL, STRICT;

        public Strictness next() {
            return switch (this) {
                case RELAXED -> NORMAL;
                case NORMAL -> STRICT;
                case STRICT -> RELAXED;
            };
        }
    }

    /** Extra colloquial / dialectal words accepted only in RELAXED mode (gently corrected in NORMAL & STRICT). */
    private static final Set<String> RELAXED_COLLOQUIAL = Set.of(
        "is", "nich", "net", "ned", "nd", "schaun", "gesehn", "stehn", "iwi", "iwas", "ih", "ma"
    );

    /** Colloquial words (from allowlist.txt or de_DE.dic like "hab") that STRICT (school standard German) mode flags. */
    private static final Set<String> STRICT_DISALLOWED_COLLOQUIAL = Set.of(
        "gibts", "gehts", "habs", "hab", "obs", "wirs", "isses", "isser", "bistn", "hastn",
        "kannste", "machste", "bekommste", "siehste", "drinne", "wech", "ebend", "dat",
        "bissel", "bissl", "gehn", "nagut", "achso", "naja", "sowas", "fürn", "ner", "nem",
        "dus", "wär", "wa", "nh", "bidde", "funst", "leude", "iwie", "iwann", "iwo", "iwer"
    );

    /**
     * Archaic/dialectal de_DE.dic words, -s clitic collisions, and short non-override kid typos
     * that must always be flagged even in 1-2 word messages or after greetings.
     */
    private static final Set<String> FORCE_FLAG = Set.of(
        // Valid in de_DE.dic or -s clitic rule, yet almost always a German kid typo in chat
        "platziren", "vielire", "halo", "file", "stelen", "stak", "weiss", "hols",
        // Short non-override kid typos protected against short-message/nickname skipping
        "kom", "wiso", "fer", "get", "bet", "sat", "sin"
    );

    /** Subset of FORCE_FLAG that are valid Swiss German spellings (ss instead of ß). */
    private static final Set<String> SWISS_SS_WORDS = Set.of("weiss");

    private volatile Hunspell deHunspell;
    private volatile Suggester deSuggester;
    private volatile Hunspell enHunspell;
    private volatile boolean ready = false;
    private volatile boolean enableEnglish = true;
    private volatile boolean swissGerman = false;
    private volatile boolean learnServerWords = true;
    private volatile Strictness strictness = Strictness.NORMAL;

    private final GermanPhonetics phonetics = new GermanPhonetics();
    private final NicknameMemory nicknameMemory = new NicknameMemory();
    private final ServerVocabMemory serverVocabMemory = new ServerVocabMemory();
    private final Set<String> allowlist = ConcurrentHashMap.newKeySet();
    private final Set<String> customWords = ConcurrentHashMap.newKeySet();
    private final Set<String> resourcePackWords = ConcurrentHashMap.newKeySet();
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

        // 4. Load German word frequency list & build phonetic index (top 50k everyday German words)
        try (InputStream is = resourceLoader.apply("frequency/de_word_frequency.txt")) {
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    int rank = 0;
                    while ((line = br.readLine()) != null && rank < 80_000) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        int sep = line.indexOf(' ');
                        if (sep < 0) sep = line.indexOf('\t');
                        String raw = (sep > 0 ? line.substring(0, sep) : line).trim();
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

    public void setSwissGerman(boolean swissGerman) {
        if (this.swissGerman != swissGerman) {
            this.swissGerman = swissGerman;
            this.correctCache.clear();
        }
    }

    public void setLearnServerWords(boolean learnServerWords) {
        this.learnServerWords = learnServerWords;
    }

    public void setStrictness(Strictness strictness) {
        Strictness next = (strictness != null) ? strictness : Strictness.NORMAL;
        if (this.strictness != next) {
            this.strictness = next;
            this.correctCache.clear();
        }
    }

    public Strictness getStrictness() {
        return strictness;
    }

    public void addCustomWords(Collection<String> words) {
        if (words == null) return;
        for (String w : words) {
            if (w != null && w.length() >= 2) {
                customWords.add(w.toLowerCase(Locale.GERMAN));
            }
        }
        correctCache.clear();
    }

    public void replaceResourcePackWords(Collection<String> words) {
        resourcePackWords.clear();
        if (words != null) {
            for (String w : words) {
                if (w != null && w.length() >= 2) {
                    resourcePackWords.add(w.toLowerCase(Locale.GERMAN));
                }
            }
        }
        correctCache.clear();
    }

    /** Clears all RAM-only session state (nicknames, server terms, sender accuracy) on disconnect/server change. */
    public void clearSessionState() {
        nicknameMemory.clearSession();
        serverVocabMemory.clear();
    }

    /**
     * Tier-1 server vocabulary learning from trusted server UI sources
     * (scoreboard sidebar, tab header/footer, custom dimensions, warp/server commands, system chat).
     */
    public void observeServerUiText(String text) {
        if (!ready || !learnServerWords) return;
        serverVocabMemory.observeServerUiText(
            text,
            phonetics,
            lower -> allowlist.contains(lower) || domainTerms.contains(lower),
            this::isForceFlagged,
            this::isCorrectInDictionaries,
            this::suggest
        );
    }

    private boolean isForceFlagged(String lower) {
        if (!FORCE_FLAG.contains(lower)) return false;
        return !(swissGerman && SWISS_SS_WORDS.contains(lower));
    }

    public void addDomainTerms(Collection<String> terms) {
        for (String t : terms) {
            if (t != null && t.length() >= 2) {
                domainTerms.add(t.toLowerCase(Locale.GERMAN));
            }
        }
        correctCache.clear();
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
                // Don't offer absurd spelling suggestions ("kake" -> "Gage", "schit" -> "schied") for words already handled by FamilyFriendlyFilter
                if (FamilyFriendlyFilter.check(tok.text()).isPresent()) {
                    i++;
                    continue;
                }
                // Allow 2-letter English words ("of", "is", "be") and English FORCE_FLAG words ("get", "must", "said")
                // when directly adjacent to a clearly English word ("Sea of Thieves", "how did you get here?")
                if (isEnglishWordInEnglishContext(tokens, i)) {
                    i++;
                    continue;
                }
                // Avoid flagging likely player nicknames right after a greeting or "du" (e.g. "Hi Alex", "Wo bist du Mila")
                if (nicknameMemory.isLikelyAddressedNickname(tokens, i, phonetics, this::isForceFlagged, this::suggest)) {
                    i++;
                    continue;
                }
                List<Suggestion> sugs = suggest(tok.text());
                // Short 1-2 word chat messages are often playful greetings, pet names, or insider words ("Yeet", "Stüß", "Beeber").
                // Only flag them if the match is a high-confidence real everyday German typo!
                if (tokens.size() <= 2 && !isHighConfidenceShortMsgTypo(tok.text(), sugs)) {
                    i++;
                    continue;
                }
                issues.add(new Issue(tok.start(), tok.end(), tok.text(), false, sugs));
            }
            i++;
        }
        return issues;
    }

    public void addPersistentNicknames(Collection<String> names) {
        nicknameMemory.addPersistent(names);
    }

    public void clearSessionNicknames() {
        nicknameMemory.clearSession();
    }

    public List<String> observeSentMessage(String message, Collection<String> onlinePlayers) {
        if (!ready) return List.of();
        Set<String> playerNames = onlinePlayers == null || onlinePlayers.isEmpty()
            ? Set.of()
            : TextTokenizer.expandPlayerNicknames(onlinePlayers);
        return nicknameMemory.observeSentMessage(
            message, playerNames, phonetics, this::isForceFlagged, this::isAccepted, this::suggest
        );
    }

    /**
     * Checks whether a single word is acceptable in casual German (+ optional English) Minecraft chat.
     * Uses loose capitalization (lowercase nouns are allowed).
     * Dynamic playerNames checks are kept strictly outside correctCache to prevent cross-server cache poisoning!
     */
    public boolean isAccepted(String word, Set<String> playerNames) {
        if (word == null || word.length() < 2) return true;
        String lower = word.toLowerCase(Locale.GERMAN);

        if (playerNames.contains(lower) || nicknameMemory.contains(lower)) return true;
        // Genitive -s on player names & nicknames ("Alexs" -> Alex, "Milas" -> Mila, "Leos" -> Leo)
        if (lower.length() >= 4 && lower.endsWith("s")) {
            String base = lower.substring(0, lower.length() - 1);
            if (playerNames.contains(base) || nicknameMemory.contains(base)) return true;
        }
        if (customWords.contains(lower) || resourcePackWords.contains(lower)) return true;
        if (learnServerWords && serverVocabMemory.contains(lower)) return true;
        if (strictness == Strictness.RELAXED && RELAXED_COLLOQUIAL.contains(lower)) return true;
        if (strictness == Strictness.STRICT && STRICT_DISALLOWED_COLLOQUIAL.contains(lower)) return false;
        if (isForceFlagged(lower)) return false;
        if (allowlist.contains(lower) || domainTerms.contains(lower)) return true;

        Boolean cached = correctCache.get(lower);
        boolean ok;
        if (cached != null) {
            ok = cached;
        } else {
            ok = isCorrectInDictionaries(word, lower);
            if (!ok) {
                for (String unstretched : TextTokenizer.unstretchCandidates(word)) {
                    String uLow = unstretched.toLowerCase(Locale.GERMAN);
                    if (allowlist.contains(uLow) || isCorrectInDictionaries(unstretched, uLow)) {
                        ok = true;
                        break;
                    }
                }
                if (!ok && lower.length() >= 3 && lower.length() <= 10) {
                    String collapsed = collapseRepeats(lower);
                    if (!collapsed.equals(lower) && collapsed.length() <= 3 && allowlist.contains(collapsed)) {
                        ok = true;
                    }
                }
            }
            if (correctCache.size() < 20_000) {
                correctCache.put(lower, ok);
            }
        }

        // Dynamic online-player unstretch/collapse checks (NEVER cached in correctCache!)
        if (!ok && !playerNames.isEmpty()) {
            for (String unstretched : TextTokenizer.unstretchCandidates(word)) {
                if (playerNames.contains(unstretched.toLowerCase(Locale.GERMAN))) {
                    return true;
                }
            }
            if (lower.length() >= 3 && lower.length() <= 10) {
                String collapsed = collapseRepeats(lower);
                if (!collapsed.equals(lower) && collapsed.length() <= 3 && playerNames.contains(collapsed)) {
                    return true;
                }
            }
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
        if (cached != null) return applyInputCase(word, cached);

        // 1. Curated Grundschul overrides (highest priority — if unambiguous, return ONLY the clear override(s)!)
        List<String> overrides = phonetics.overrideSuggestions(lower);
        if (!overrides.isEmpty()) {
            List<Suggestion> direct = overrides.stream()
                .filter(w -> !w.equalsIgnoreCase(lower))
                .limit(3)
                .map(w -> new Suggestion(w, WordDiff.diff(lower, w), WordDiff.explainTip(lower, w, false)))
                .toList();
            if (suggestionCache.size() < 10_000) {
                suggestionCache.put(lower, direct);
            }
            return applyInputCase(word, direct);
        }

        // 2. Gather deduplicated candidates from German phonetic index, compound splitter, and Hunspell
        LinkedHashSet<String> candidatePool = new LinkedHashSet<>();
        for (String cand : phonetics.suggestPhonetic(lower, 8)) {
            if (!phonetics.isBlockedSuggestion(cand)) {
                candidatePool.add(cand);
            }
        }
        if (lower.length() >= 8) {
            for (String comp : trySplitCompoundCorrection(lower)) {
                if (!phonetics.isBlockedSuggestion(comp)) {
                    candidatePool.add(comp);
                }
            }
        }

        List<String> hunspellSugs = new ArrayList<>();
        try {
            hunspellSugs.addAll(deSuggester.suggestWithTimeout(lower, 90, () -> {}));
            // Skip slow second capitalized Hunspell pass if our fast phonetic index already found >= 3 candidates
            if (hunspellSugs.size() < 4 && candidatePool.size() < 3) {
                String cap = capitalize(lower);
                for (String s : deSuggester.suggestWithTimeout(cap, 45, () -> {})) {
                    if (!hunspellSugs.contains(s)) hunspellSugs.add(s);
                }
            }
        } catch (Exception ignored) {}

        for (int i = 0; i < Math.min(10, hunspellSugs.size()); i++) {
            String cand = hunspellSugs.get(i);
            if (phonetics.isBlockedSuggestion(cand)) continue;
            if (cand.contains("-") && !lower.contains("-")) continue;
            String cLow = cand.toLowerCase(Locale.GERMAN);
            String pretty = phonetics.canonicalCasing(cLow).orElse(cand);
            candidatePool.add(pretty);
        }

        // 3. Score EVERY candidate with one unified phonetic + frequency formula (no blind Hunspell #0 bias!)
        String pKeyInput = GermanPhonetics.grundschulKey(lower);
        String cKeyInput = GermanPhonetics.cologneCode(lower);
        record ScoredCand(String word, String lower, double dist, double score, boolean samePKey) {}
        Map<String, ScoredCand> dedup = new LinkedHashMap<>();

        for (String cand : candidatePool) {
            if (cand.equalsIgnoreCase(word)) continue;
            String cLow = cand.toLowerCase(Locale.GERMAN);
            double dist = GermanPhonetics.weightedDistance(lower, cLow);
            boolean samePKey = !pKeyInput.isEmpty() && pKeyInput.equals(GermanPhonetics.grundschulKey(cLow));
            double phoneticBonus = samePKey ? -0.25
                : (!cKeyInput.isEmpty() && cKeyInput.equals(GermanPhonetics.cologneCode(cLow)) ? -0.10 : 0.0);
            int rank = phonetics.frequencyRank(cand);
            double freqPen = (rank < 100_000) ? Math.log10(rank + 10.0) * 0.16 : 1.15;
            double score = dist + phoneticBonus + freqPen;

            ScoredCand sc = new ScoredCand(cand, cLow, dist, score, samePKey);
            ScoredCand existing = dedup.get(cLow);
            if (existing == null || score < existing.score) {
                dedup.put(cLow, sc);
            }
        }

        // 4. Smart confidence-based pruning (1 clear suggestion when unambiguous, 2-3 for genuine homophones/alternatives)
        List<ScoredCand> sorted = dedup.values().stream()
            .sorted(Comparator.comparingDouble(ScoredCand::score))
            .toList();

        List<String> chosen = new ArrayList<>();
        if (!sorted.isEmpty()) {
            ScoredCand best = sorted.get(0);
            if (isConfidentSuggestion(lower, best.word, best.dist, best.samePKey)) {
                chosen.add(best.word);
                for (int i = 1; i < sorted.size() && chosen.size() < 3; i++) {
                    ScoredCand sc = sorted.get(i);
                    int rank = phonetics.frequencyRank(sc.word);
                    int maxRank = (chosen.size() == 1) ? 20_000 : 8_000;
                    if (rank >= maxRank) continue;

                    double allowedGap;
                    if (best.samePKey && sc.samePKey) {
                        allowedGap = 0.45; // Genuine Grundschul homophones (seid/seit, fällt/fehlt, war/wahr)
                    } else if (best.dist <= 0.25 && best.samePKey) {
                        allowedGap = 0.25; // Very confident #1
                    } else if (best.dist > 0.60) {
                        allowedGap = 0.45; // Uncertain heavy typo: offer helpful alternatives
                    } else {
                        allowedGap = 0.42;
                    }
                    if (sc.score - best.score <= allowedGap) {
                        chosen.add(sc.word);
                    }
                }
            }
        }

        List<Suggestion> result = chosen.stream()
            .map(w -> new Suggestion(w, WordDiff.diff(lower, w), WordDiff.explainTip(lower, w, false)))
            .toList();

        if (suggestionCache.size() < 10_000) {
            suggestionCache.put(lower, result);
        }
        return applyInputCase(word, result);
    }

    /**
     * Preserves the user's leading capital letter (e.g. "Stunen" -> "Stunden", "Wilkommen" -> "Willkommen")
     * without uppercasing ALL-CAPS shouts, and keeps diff highlighting accurate for the typed casing.
     */
    private static List<Suggestion> applyInputCase(String typed, List<Suggestion> base) {
        if (base.isEmpty() || typed == null || typed.isEmpty()) return base;
        boolean titleCase = Character.isUpperCase(typed.charAt(0))
            && (typed.length() < 3 || !typed.equals(typed.toUpperCase(Locale.GERMAN)));
        if (!titleCase) return base;
        List<Suggestion> out = new ArrayList<>(base.size());
        for (Suggestion s : base) {
            String w = s.word();
            String cased = (!w.isEmpty() && Character.isLowerCase(w.charAt(0)))
                ? Character.toUpperCase(w.charAt(0)) + w.substring(1)
                : w;
            out.add(new Suggestion(cased, WordDiff.diff(typed, cased), s.tip()));
        }
        return out;
    }

    /**
     * Abstention guard: prevents suggesting absurd or obscure dictionary words for fantasy names,
     * server worlds, or unknown proper nouns (e.g. "Minera" -> "meiner", "Craftopia" -> "Topograf",
     * "Klickbude" -> "Blickbude"). Better to stay quiet than suggest nonsense!
     */
    private boolean isConfidentSuggestion(String lower, String candidate, double dist, boolean samePKey) {
        int rank = phonetics.frequencyRank(candidate);
        int len = Math.max(1, lower.length());
        double ratio = dist / len;
        if (samePKey && dist <= 1.60 && rank < 50_000) {
            return true;
        }
        // Very short typos of top-1000 everyday words ("ws"->"was", "ds"->"das", "ic"->"ich"):
        // 1-char edit has high ratio (1.0/2 = 0.50), so allow dist <= 1.0 directly for short words!
        if (rank < 1_000 && len <= 4 && dist <= 1.0) {
            return true;
        }
        if (rank < 10_000) {
            return dist <= 1.85 && ratio <= 0.31;
        }
        if (rank < 50_000) {
            return dist <= 1.35 && ratio <= 0.22;
        }
        // Rare / non-top-50k word (e.g. "Blickbude", "Obstdia", "Diakonik"):
        // allow tiny phonetic slips OR single missing/extra letter on long compounds with matching first letter ("lagerfeur"->"Lagerfeuer")
        boolean sameFirst = !lower.isEmpty() && !candidate.isEmpty()
            && lower.charAt(0) == Character.toLowerCase(candidate.charAt(0));
        if (sameFirst && len >= 9 && Math.abs(len - candidate.length()) == 1 && dist <= 1.0 && ratio <= 0.12) {
            return true;
        }
        return dist <= 0.75 && ratio <= 0.14;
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

    /**
     * Systematically repairs long German compound words (e.g. "eisenshwert" -> "Eisenschwert",
     * "shatztruhe" -> "Schatztruhe", "hausaufkabe" -> "Hausaufgabe", "fichtenhols" -> "Fichtenholz",
     * "geburtstak" -> "Geburtstag") in < 1 ms by fixing one half phonetically and verifying via Hunspell.
     */
    private List<String> trySplitCompoundCorrection(String lower) {
        if (deHunspell == null || lower.length() < 8 || lower.length() > 24) return List.of();
        List<String> found = new ArrayList<>(3);
        int len = lower.length();

        for (int k = 3; k <= len - 3; k++) {
            String left = lower.substring(0, k);
            String right = lower.substring(k);

            boolean leftValid = isCompoundPartValid(left);
            boolean rightValid = isCompoundPartValid(right);

            if (leftValid && !rightValid && right.length() >= 3) {
                for (String rSug : phonetics.suggestPhonetic(right, 3)) {
                    String rLow = rSug.toLowerCase(Locale.GERMAN);
                    if (GermanPhonetics.weightedDistance(right, rLow) > 1.35) continue;
                    String joined = capitalize(left) + rLow;
                    if (deHunspell.spell(joined) && !found.contains(joined)) {
                        found.add(joined);
                    } else if (deHunspell.spell(left + rLow) && !found.contains(left + rLow)) {
                        found.add(left + rLow);
                    }
                }
            } else if (rightValid && !leftValid && left.length() >= 3) {
                for (String lSug : phonetics.suggestPhonetic(left, 3)) {
                    String lLow = lSug.toLowerCase(Locale.GERMAN);
                    if (GermanPhonetics.weightedDistance(left, lLow) > 1.35) continue;
                    String joined = capitalize(lLow) + right;
                    if (deHunspell.spell(joined) && !found.contains(joined)) {
                        found.add(joined);
                    } else if (deHunspell.spell(lLow + right) && !found.contains(lLow + right)) {
                        found.add(lLow + right);
                    }
                }
            }
            if (found.size() >= 3) break;
        }
        return found;
    }

    private boolean isCompoundPartValid(String part) {
        if (part.length() < 3) return false;
        if (deHunspell.spell(part) || deHunspell.spell(capitalize(part))) return true;
        // Allow German Fugen-s / Fugen-n on left half (e.g. "geburts" from "Geburt", "fichten" from "Fichte")
        if (part.length() >= 5 && (part.endsWith("s") || part.endsWith("n"))) {
            String stem = part.substring(0, part.length() - 1);
            if (deHunspell.spell(stem) || deHunspell.spell(capitalize(stem))) return true;
        }
        return false;
    }

    /**
     * Observes an incoming server chat line to safely learn:
     * 1) The sender's display/nick name (100% verified, zero typo risk)
     * 2) Greeting-addressed nicknames used by other players (same strict rules as observeSentMessage).
     */
    public List<String> observeIncomingChat(String rawLine, Collection<String> onlinePlayers) {
        if (!ready || rawLine == null || rawLine.isBlank()) return List.of();
        List<String> toPersist = new ArrayList<>();

        String body = rawLine;
        String sender = null;
        boolean angleFormat = false;
        // Format 1: "<Sender> message"
        int lt = rawLine.indexOf('<');
        int gt = (lt >= 0) ? rawLine.indexOf('>', lt + 1) : -1;
        if (lt >= 0 && gt > lt + 2 && gt < 36) {
            sender = rawLine.substring(lt + 1, gt).trim();
            body = rawLine.substring(gt + 1).trim();
            angleFormat = true;
        } else {
            // Format 2: "[Prefix] Sender: message" or "Sender: message"
            int colon = rawLine.indexOf(':');
            if (colon > 2 && colon < 48) {
                String before = rawLine.substring(0, colon).trim();
                String[] parts = before.split("\\s+");
                if (parts.length > 0) {
                    sender = parts[parts.length - 1];
                    body = rawLine.substring(colon + 1).trim();
                }
            }
        }

        Set<String> playerNames = onlinePlayers == null || onlinePlayers.isEmpty()
            ? Set.of()
            : TextTokenizer.expandPlayerNicknames(onlinePlayers);

        if (sender != null) {
            String clean = sender.replaceAll("[^\\p{L}\\p{N}_]", "");
            String cleanLow = clean.toLowerCase(Locale.GERMAN);
            // Only treat colon-format sender as a real player if verified in onlinePlayers (prevents persisting "Plotwelt:", "Adminshop:")
            boolean verifiedPlayer = angleFormat || playerNames.isEmpty() || playerNames.contains(cleanLow);
            if (verifiedPlayer) {
                if (clean.length() >= 3 && clean.length() <= 20) {
                    for (String derived : TextTokenizer.expandPlayerNicknames(List.of(clean))) {
                        if (derived.length() >= 3 && !nicknameMemory.containsPersistent(derived) && !isCorrectInDictionaries(derived, derived)) {
                            nicknameMemory.addPersistentSingle(derived);
                            toPersist.add(derived);
                        }
                    }
                }
                if (!body.isBlank()) {
                    toPersist.addAll(observeSentMessage(body, onlinePlayers));
                    if (learnServerWords && clean.length() >= 2) {
                        serverVocabMemory.observePlayerChat(
                            cleanLow, body, playerNames, phonetics, this::isForceFlagged, this::isAccepted, this::suggest
                        );
                    }
                }
            } else if (learnServerWords) {
                // Unverified colon prefix (e.g. "Plotwelt: ...", "Serverinfo: ...") -> treat as Tier-1 server message!
                observeServerUiText(rawLine);
            }
        } else if (learnServerWords) {
            // System / plugin broadcast message without player prefix (e.g. "Willkommen in der Bauwelt!")
            observeServerUiText(rawLine);
        }
        return toPersist;
    }

    private boolean isHighConfidenceShortMsgTypo(String typed, List<Suggestion> sugs) {
        String lower = typed.toLowerCase(Locale.GERMAN);
        if (isForceFlagged(lower) || !phonetics.overrideSuggestions(lower).isEmpty()) {
            return true;
        }
        if (sugs == null || sugs.isEmpty()) {
            return false;
        }
        String topLow = sugs.get(0).word().toLowerCase(Locale.GERMAN);
        int rank = phonetics.frequencyRank(topLow);
        double dist = GermanPhonetics.weightedDistance(lower, topLow);
        boolean sameKey = GermanPhonetics.grundschulKey(lower).equals(GermanPhonetics.grundschulKey(topLow));
        if ((sameKey && (rank < 8_000 || (dist <= 0.40 && rank < 40_000)))
            || (dist <= 0.85 && rank < 5_000)
            || (lower.length() >= 8 && dist <= 0.85)) {
            return true;
        }
        // Single missing/swapped letter on a common top-3000 German word >= 5 chars (e.g. "10 Stunen" -> Stunden)
        if (lower.length() >= 5) {
            for (Suggestion s : sugs) {
                String sLow = s.word().toLowerCase(Locale.GERMAN);
                if (phonetics.frequencyRank(sLow) < 3_000 && GermanPhonetics.weightedDistance(lower, sLow) <= 1.0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Short 3-letter spoken German 1st-person/imperative verb forms not already in de_DE.dic. */
    private static final Set<String> SHORT_ELIDED_VERBS = Set.of(
        "ess", "geb", "les", "seh"
    );

    /** German colloquial short prefixes ("raus-" -> "heraus-", "rum-" -> "herum-", etc.). */
    private static final String[] HER_PREFIXES = {"raus", "rein", "runter", "rauf", "rüber", "rum"};

    /** 2-letter English words accepted only when directly adjacent to a clearly English word. */
    private static final Set<String> EN_SHORT_2 = Set.of(
        "of", "is", "be", "to", "it", "me", "my", "as", "at", "we", "no", "go", "do", "up", "by", "on", "or", "if", "us"
    );

    private boolean isEnglishWordInEnglishContext(List<TextTokenizer.Token> tokens, int idx) {
        if (!enableEnglish || enHunspell == null) return false;
        String word = tokens.get(idx).text();
        String lower = word.toLowerCase(Locale.GERMAN);
        boolean isEnglishCand = EN_SHORT_2.contains(lower)
            || (lower.length() >= 3 && (enHunspell.spell(word) || enHunspell.spell(lower) || enHunspell.spell(capitalize(lower))));
        if (!isEnglishCand) return false;
        if (idx > 0 && isPurelyEnglishWord(tokens.get(idx - 1).text())) return true;
        if (idx + 1 < tokens.size() && isPurelyEnglishWord(tokens.get(idx + 1).text())) return true;
        // Look past a 2-letter English connector ("Sea of Thieves", "I want to dine with you")
        if (idx > 1 && EN_SHORT_2.contains(tokens.get(idx - 1).text().toLowerCase(Locale.GERMAN))
            && isPurelyEnglishWord(tokens.get(idx - 2).text())) return true;
        return idx + 2 < tokens.size() && EN_SHORT_2.contains(tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN))
            && isPurelyEnglishWord(tokens.get(idx + 2).text());
    }

    private boolean isPurelyEnglishWord(String word) {
        if (word == null || word.length() < 3 || enHunspell == null) return false;
        String lower = word.toLowerCase(Locale.GERMAN);
        String cap = capitalize(lower);
        boolean inEn = enHunspell.spell(word) || enHunspell.spell(lower) || enHunspell.spell(cap);
        if (!inEn) return false;
        boolean inDe = deHunspell != null && (deHunspell.spell(word) || deHunspell.spell(lower) || deHunspell.spell(cap));
        return !inDe;
    }

    private boolean isCorrectInDictionaries(String original, String lower) {
        if (deHunspell != null) {
            if (deHunspell.spell(original) || deHunspell.spell(lower) || deHunspell.spell(capitalize(lower))) {
                return true;
            }
            // 1. German apostrophe contractions ("geht's", "hab's", "wie's", "mach's")
            int apos = Math.max(lower.indexOf('\''), lower.indexOf('’'));
            if (apos > 1 && apos == lower.length() - 2 && lower.charAt(apos + 1) == 's') {
                String stem = lower.substring(0, apos);
                if (deHunspell.spell(stem) || deHunspell.spell(stem + "e")) {
                    return true;
                }
            }
            // 2. Colloquial German short prefixes: "rausgenommen" -> "herausgenommen" (disabled in STRICT mode)
            if (strictness != Strictness.STRICT && lower.length() >= 6) {
                for (String pref : HER_PREFIXES) {
                    if (lower.startsWith(pref)) {
                        String full = "he" + lower;
                        String rest = lower.substring(pref.length());
                        if (deHunspell.spell(full) || deHunspell.spell(capitalize(full))
                                || (rest.length() >= 4 && (deHunspell.spell(rest) || allowlist.contains(rest)))) {
                            return true;
                        }
                        break;
                    }
                }
            }
            // 3. Spoken German 1st-person / imperative without trailing -e ("freu", "vergess", "bekomm") — disabled in STRICT mode!
            if (strictness != Strictness.STRICT
                    && (lower.length() >= 4 || SHORT_ELIDED_VERBS.contains(lower))
                    && !isForceFlagged(lower) && phonetics.overrideSuggestions(lower).isEmpty()
                    && deHunspell.spell(lower + "e")) {
                return true;
            }
            // 4. Colloquial -s clitics ("hoffs", "sehs", "verstehs", "machs") — disabled in STRICT mode!
            if (strictness != Strictness.STRICT && lower.length() >= 4 && lower.endsWith("s") && !isForceFlagged(lower)) {
                String stem = lower.substring(0, lower.length() - 1);
                if (stem.length() >= 3 && (deHunspell.spell(stem) || deHunspell.spell(stem + "e"))) {
                    return true;
                }
            }
            // 4b. Colloquial -ste verb+du contractions ("willste", "brauchste", "denkste", "kriegste") — RELAXED mode only!
            if (strictness == Strictness.RELAXED && lower.length() >= 5 && lower.endsWith("ste")) {
                String stem = lower.substring(0, lower.length() - 1); // e.g. "willste" -> "willst"
                if (deHunspell.spell(stem)) {
                    return true;
                }
            }
            // 5. Optional Swiss German support: accept "ss" wherever standard German uses "ß" (single & multiple ß)
            if (swissGerman && lower.contains("ss")) {
                String allEszett = lower.replace("ss", "ß");
                if (deHunspell.spell(allEszett) || deHunspell.spell(capitalize(allEszett))) {
                    return true;
                }
                int idx = lower.indexOf("ss");
                while (idx >= 0) {
                    String withEszett = lower.substring(0, idx) + "ß" + lower.substring(idx + 2);
                    if (deHunspell.spell(withEszett) || deHunspell.spell(capitalize(withEszett))) {
                        return true;
                    }
                    idx = lower.indexOf("ss", idx + 1);
                }
            }
        }
        // Allow English dictionary words >= 5 chars (plus contractions like "I'm");
        // shorter 2-4 letter English words are allowed via allowlist/domainTerms (e.g. nice, mace, raid)
        // or via isEnglishWordInEnglishContext() when writing an actual English phrase/sentence,
        // preventing rare English 3-4 letter false friends (dine, bite, heir, ale, ween, jab) from masking German kid typos!
        if (enableEnglish && enHunspell != null
                && ((lower.length() >= 5 && !isForceFlagged(lower) && phonetics.overrideSuggestions(lower).isEmpty())
                    || lower.indexOf('\'') > 0 || lower.indexOf('’') > 0)) {
            String normEn = original.replace('’', '\'');
            String normEnLow = lower.replace('’', '\'');
            if (enHunspell.spell(normEn) || enHunspell.spell(normEnLow) || enHunspell.spell(capitalize(normEnLow))) {
                return true;
            }
        }
        return false;
    }

    private String resolveCanonicalGerman(String word) {
        if (deHunspell == null) return null;
        String lower = word.toLowerCase(Locale.GERMAN);
        String cap = capitalize(lower);
        // Prefer capitalized noun form for common everyday/Minecraft nouns whose lowercase form is a rare imperative!
        if (GermanPhonetics.preferCapitalizedNoun(lower) && deHunspell.spell(cap)) {
            return cap;
        }
        if (deHunspell.spell(word)) return word;
        if (deHunspell.spell(cap)) return cap;
        if (deHunspell.spell(lower)) return lower;
        return null;
    }

    static String collapseRepeats(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        char prev = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != prev) {
                sb.append(c);
                prev = c;
            }
        }
        return sb.toString();
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
