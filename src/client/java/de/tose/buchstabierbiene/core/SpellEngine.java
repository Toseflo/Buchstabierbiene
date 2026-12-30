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
    public record Suggestion(String word, List<WordDiff.Segment> diff) {}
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

    /** Closed-class German grammar sets for general merged-word splitting ("garnicht" -> "gar nicht", "zumglück" -> "zum Glück"). */
    private static final Set<String> CONTRACTED_ART_PREPS = Set.of(
        "zum", "zur", "im", "beim", "vom", "fürs", "ans", "ins", "ums"
    );
    private static final Set<String> NOMINALIZING_PREPS = Set.of(
        "aus", "in", "mit", "ohne"
    );
    private static final Set<String> NOUN_TAKING_PREPS_DETS = Set.of(
        "aus", "in", "im", "zu", "zum", "zur", "am", "ans", "ins", "ums",
        "auf", "für", "fürs", "mit", "von", "vom", "vor", "unter", "über",
        "ohne", "nach", "bei", "beim", "seit", "durch", "um", "ab", "pro",
        "ein", "kein", "mein", "dein", "sein", "viel", "mehr", "wenig"
    );
    private static final Set<String> THREE_WORD_PREPS = Set.of(
        "auf", "in", "zu", "mit", "von", "für", "unter", "vor", "über", "nach", "ohne"
    );
    private static final Set<String> SEPARABLE_VERB_PREFIXES = Set.of(
        "ab", "an", "auf", "aus", "bei", "ein", "fest", "fort", "frei",
        "her", "hin", "los", "mit", "nach", "um", "vor", "weg", "weiter", "zurück", "zusammen"
    );
    private static final Set<String> NON_VERB_EN_WORDS = Set.of(
        "allen", "besten", "meisten", "wenigsten", "unten", "oben", "innen", "außen",
        "drinnen", "draußen", "morgen", "gestern", "zusammen"
    );
    private static final Set<String> SHORT_MC_COMPOUND_HEADS = Set.of(
        "dia", "dias", "pvp", "pve", "tnt", "mob", "mobs", "plot", "plots",
        "spawn", "warp", "farm", "shop", "clan", "team", "boss", "loot", "raid", "void", "mace", "wirr", "moos"
    );
    private static final Set<String> UPPERCASE_ACRONYMS = Set.of(
        "tnt", "pvp", "pve", "afk", "fps", "npc", "smp", "vip", "mlg",
        "xp", "pc", "tv", "op", "id", "ip", "mc", "wc", "wlan"
    );
    private static final Set<String> SHORT_RIGHT_SPLIT_WORDS = Set.of("du", "es", "da", "so");
    private static final Set<String> HOL_CLITIC_LEADERS = Set.of("bitte", "komm", "ja", "mal", "los", "ok", "okay");
    private static final Set<String> MAL_NOUN_MODIFIERS = Set.of("erste", "jedes", "nächste", "letzte", "dieses", "einige", "zweite", "dritte");
    private static final java.util.regex.Pattern CASING_WORD_PATTERN = java.util.regex.Pattern.compile(
        "[\\p{L}\\p{N}'’]+", java.util.regex.Pattern.UNICODE_CHARACTER_CLASS
    );

    private static final Set<String> NON_VERB_ST_STEMS = Set.of(
        "erst", "letzt", "meist", "nächst", "fest", "fast", "rest", "test", "gast", "kost", "lust", "mist", "post", "rost", "west", "ost"
    );

    private record SplitCandidate(String phrase, int worstRank, int spaces, double dist) {}

    private volatile Hunspell deHunspell;
    private volatile Suggester deSuggester;
    private volatile Hunspell enHunspell;
    private volatile WordLists wordLists = WordLists.load(s -> null);
    private volatile boolean ready = false;
    private volatile boolean enableEnglish = true;
    private volatile boolean swissGerman = false;
    private volatile boolean learnServerWords = true;
    private volatile Strictness strictness = Strictness.NORMAL;

    private final GermanPhonetics phonetics = new GermanPhonetics();
    private final NicknameMemory nicknameMemory = new NicknameMemory();
    private final ServerVocabMemory serverVocabMemory = new ServerVocabMemory();
    private final Set<String> allowlist = ConcurrentHashMap.newKeySet();
    private final Set<String> suggestableHeadSet = ConcurrentHashMap.newKeySet();
    private final Set<String> customWords = ConcurrentHashMap.newKeySet();
    private final Set<String> resourcePackWords = ConcurrentHashMap.newKeySet();
    private final Set<String> domainTerms = ConcurrentHashMap.newKeySet();
    private final Map<String, Boolean> correctCache = new ConcurrentHashMap<>();
    private final Map<String, List<Suggestion>> suggestionCache = new ConcurrentHashMap<>();

    public void load(Function<String, InputStream> resourceLoader) throws Exception {
        // 1. Load German Hunspell (buffered for fast disk/jar reads)
        try (InputStream rawAff = Objects.requireNonNull(resourceLoader.apply("dictionaries/de_DE.aff"), "de_DE.aff");
             InputStream rawDic = Objects.requireNonNull(resourceLoader.apply("dictionaries/de_DE.dic"), "de_DE.dic");
             InputStream aff = new BufferedInputStream(rawAff, 65536);
             InputStream dic = new BufferedInputStream(rawDic, 65536)) {
            Dictionary dict = new Dictionary(new ByteBuffersDirectory(), "de_DE", aff, dic);
            this.deHunspell = new Hunspell(dict);
            this.deSuggester = new Suggester(dict);
        }

        // 2. Load English Hunspell (optional, for Denglisch in MC chat)
        try (InputStream rawAff = resourceLoader.apply("dictionaries/en_US.aff");
             InputStream rawDic = resourceLoader.apply("dictionaries/en_US.dic")) {
            if (rawAff != null && rawDic != null) {
                Dictionary dict = new Dictionary(
                    new ByteBuffersDirectory(), "en_US",
                    new BufferedInputStream(rawAff, 65536),
                    new BufferedInputStream(rawDic, 65536)
                );
                this.enHunspell = new Hunspell(dict);
            }
        }

        // 3. Load centralized curated word lists under assets/buchstabierbiene/lists/
        this.wordLists = WordLists.load(resourceLoader);
        this.phonetics.configureLists(this.wordLists);
        this.allowlist.clear();
        this.allowlist.addAll(this.wordLists.allowlist);

        // 4. Load German word frequency list & build phonetic index (with automatic denominal noun disambiguation)
        List<String> rawFreqWords = new ArrayList<>(80_000);
        Map<String, Integer> rawRanks = new HashMap<>(110_000);
        try (InputStream is = resourceLoader.apply("frequency/de_word_frequency.txt")) {
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null && rawFreqWords.size() < 80_000) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        int sep = line.indexOf(' ');
                        if (sep < 0) sep = line.indexOf('\t');
                        String raw = (sep > 0 ? line.substring(0, sep) : line).trim();
                        if (raw.length() < 2 || raw.length() > 18) continue;
                        rawRanks.putIfAbsent(raw.toLowerCase(Locale.GERMAN), rawFreqWords.size());
                        rawFreqWords.add(raw);
                    }
                }
            }
        }

        int rank = 0;
        for (int i = 0; i < rawFreqWords.size(); i++) {
            String canonical = resolveCanonicalGerman(rawFreqWords.get(i), i, rawRanks);
            if (canonical != null) {
                phonetics.addWord(canonical, rank++);
            }
        }

        // 5. Index curated capitalized Minecraft/gaming/chat nouns (boost book-rare everyday words like Tschüss, Parkour, Axolotl)
        this.suggestableHeadSet.clear();
        for (String term : this.wordLists.suggestableAllowlistTerms) {
            phonetics.addOrBoostWord(term, 14_000);
            this.suggestableHeadSet.add(term.toLowerCase(Locale.GERMAN));
        }

        // 6. Wire benign-word veto into FamilyFriendlyFilter so valid dictionary/allowlist words are never fuzzy-flagged
        FamilyFriendlyFilter.setBenignWordVeto(this::isBenignDictionaryOrAllowlistWord);

        this.ready = true;
    }

    private boolean isBenignDictionaryOrAllowlistWord(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String lower = raw.toLowerCase(Locale.GERMAN);
        if (allowlist.contains(lower) || domainTerms.contains(lower) || nicknameMemory.contains(lower)) return true;
        String cap = capitalize(lower);
        if (deHunspell != null && (deHunspell.spell(raw) || deHunspell.spell(lower) || deHunspell.spell(cap))) return true;
        if (enHunspell != null && (enHunspell.spell(raw) || enHunspell.spell(lower) || enHunspell.spell(cap))) return true;
        return false;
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
            this.suggestionCache.clear();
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
        Set<String> next = new HashSet<>();
        if (words != null) {
            for (String w : words) {
                if (w != null && w.length() >= 2) {
                    next.add(w.toLowerCase(Locale.GERMAN));
                }
            }
        }
        if (next.equals(resourcePackWords)) {
            return;
        }
        resourcePackWords.retainAll(next);
        resourcePackWords.addAll(next);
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
        return wordLists.forceFlag.contains(lower);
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
                boolean tokNeedsFix = !tokOk && !isEnglishWordInEnglishContext(tokens, i);
                boolean nextNeedsFix = !nextOk && !isEnglishWordInEnglishContext(tokens, i + 1);
                // Only consider joining if separated by a single space and at least one token is genuinely misspelled
                if ((tokNeedsFix || nextNeedsFix) && next.start() - tok.end() == 1) {
                    Optional<String> joined = tryJoinCompound(tok.text(), next.text());
                    if (joined.isPresent()) {
                        String corr = joined.get();
                        String typedPair = text.substring(tok.start(), next.end());
                        Suggestion sug = new Suggestion(
                            corr,
                            WordDiff.diff(typedPair, corr)
                        );
                        issues.add(new Issue(tok.start(), next.end(), typedPair, true, List.of(sug)));
                        i += 2;
                        continue;
                    }
                }
            }

            if (!tokOk) {
                // Context-aware colloquial verb+clitic acceptance ("ich hols", "hols mir", "hols kurz" = "hole es",
                // whereas "kein hols" / "gib mir hols" flags "hols" -> "Holz")
                if (isContextualVerbClitic(tokens, i)) {
                    i++;
                    continue;
                }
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
        if (strictness == Strictness.RELAXED && wordLists.relaxedOnlyColloquial.contains(lower)) return true;
        if (strictness == Strictness.STRICT && (wordLists.strictDisallowedColloquial.contains(lower) || PREP_ARTICLE_CONTRACTIONS.containsKey(lower))) return false;
        if (isForceFlagged(lower)) return false;
        if (strictness != Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(lower)) return true;
        if (allowlist.contains(lower) || domainTerms.contains(lower) || isInflectedAllowlistVerb(lower)) return true;

        Boolean cached = correctCache.get(lower);
        boolean ok;
        if (cached != null) {
            ok = cached;
        } else {
            ok = isCorrectInDictionaries(word, lower);
            if (!ok) {
                for (String unstretched : TextTokenizer.unstretchCandidates(word)) {
                    String uLow = unstretched.toLowerCase(Locale.GERMAN);
                    if (isForceFlagged(uLow)
                            || (strictness == Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(uLow))) {
                        continue;
                    }
                    if (allowlist.contains(uLow)
                            || (strictness != Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(uLow))
                            || isCorrectInDictionaries(unstretched, uLow)) {
                        ok = true;
                        break;
                    }
                }
                if (!ok && lower.length() >= 3 && lower.length() <= 10) {
                    String collapsed = collapseRepeats(lower);
                    if (!collapsed.equals(lower) && collapsed.length() <= 3
                            && !isForceFlagged(collapsed)
                            && !(strictness == Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(collapsed))
                            && allowlist.contains(collapsed)) {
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
                .map(w -> swissGerman ? w.replace("ß", "ss") : w)
                .filter(w -> !w.equalsIgnoreCase(lower))
                .distinct()
                .limit(3)
                .map(w -> new Suggestion(w, WordDiff.diff(lower, w)))
                .toList();
            if (suggestionCache.size() < 10_000) {
                suggestionCache.put(lower, direct);
            }
            return applyInputCase(word, direct);
        }

        // 2. Gather deduplicated candidates from German phonetic index, merged-word splitter, compound splitter, and (only if needed!) Hunspell
        LinkedHashSet<String> candidatePool = new LinkedHashSet<>();
        Map<String, SplitCandidate> splitCandidates = trySplitMergedWords(lower);
        candidatePool.addAll(splitCandidates.keySet());

        // Elementary-school "s-" for "sch-" onset reduction ("sule"->"Schule", "slafen"->"schlafen", "snell"->"schnell", "swert"->"Schwert")
        // plus spoken "i-" -> "irgend-" ("iwann", "iwas", "iwer", "iwi", "iwie", "iwo") and dropped-e verb infinitives ("gehn", "baun", "schaun")
        Map<String, Double> schOnsetCandidates = new LinkedHashMap<>(trySchOnsetCandidates(lower));
        addColloquialSingleWordCandidates(lower, schOnsetCandidates);
        candidatePool.addAll(schOnsetCandidates.keySet());

        String pKeyInput = GermanPhonetics.grundschulKey(lower);
        boolean hasStrongFastMatch = !splitCandidates.isEmpty() || !schOnsetCandidates.isEmpty();
        for (String cand : phonetics.suggestPhonetic(lower, 8)) {
            if (!phonetics.isBlockedSuggestion(cand)) {
                candidatePool.add(cand);
                if (!hasStrongFastMatch) {
                    String cLow = cand.toLowerCase(Locale.GERMAN);
                    double d = GermanPhonetics.weightedDistance(lower, cLow);
                    boolean samePK = !pKeyInput.isEmpty() && pKeyInput.equals(GermanPhonetics.grundschulKey(cLow));
                    if ((samePK && d <= 0.90) || (d <= 0.80 && phonetics.frequencyRank(cand) < 25_000)) {
                        hasStrongFastMatch = true;
                    }
                }
            }
        }
        if (lower.length() >= 7 && !hasStrongFastMatch) {
            for (String comp : trySplitCompoundCorrection(lower)) {
                if (!phonetics.isBlockedSuggestion(comp)) {
                    candidatePool.add(comp);
                    hasStrongFastMatch = true;
                }
            }
        }

        // Only invoke slow Hunspell FST traversal when our <1 ms phonetic/compound engine found no confident match!
        if (!hasStrongFastMatch) {
            List<String> hunspellSugs = new ArrayList<>();
            try {
                hunspellSugs.addAll(deSuggester.suggestWithTimeout(lower, 80, () -> {}));
                if (hunspellSugs.size() < 4) {
                    String cap = capitalize(lower);
                    for (String s : deSuggester.suggestWithTimeout(cap, 50, () -> {})) {
                        if (!hunspellSugs.contains(s)) hunspellSugs.add(s);
                    }
                }
            } catch (Exception ignored) {}

            for (int i = 0; i < Math.min(10, hunspellSugs.size()); i++) {
                String cand = hunspellSugs.get(i);
                if (phonetics.isBlockedSuggestion(cand)) continue;
                if (cand.contains(" ")) continue; // Only grammatical splitCandidates may propose spaces (prevents "Holz hausen")
                if (cand.contains("-") && !lower.contains("-")) continue;
                String cLow = cand.toLowerCase(Locale.GERMAN);
                String pretty = phonetics.canonicalCasing(cLow).orElseGet(() ->
                    isDenominalNounHomograph(cLow, 40_000, key -> phonetics.frequencyRank(key)) ? capitalize(cLow) : cand
                );
                candidatePool.add(pretty);
            }
        }

        // 3. Score EVERY candidate with one unified phonetic + frequency formula (no blind Hunspell #0 bias!)
        String cKeyInput = GermanPhonetics.cologneCode(lower);
        record ScoredCand(String word, String lower, double dist, double score, boolean samePKey) {}
        Map<String, ScoredCand> dedup = new LinkedHashMap<>();

        for (String cand : candidatePool) {
            if (cand.equalsIgnoreCase(word)) continue;
            String cLow = cand.toLowerCase(Locale.GERMAN);
            SplitCandidate split = splitCandidates.get(cand);
            double dist;
            boolean samePKey;
            double phoneticBonus;
            int rank;
            if (split != null) {
                dist = split.dist();
                samePKey = false;
                phoneticBonus = 0.0;
                rank = split.worstRank();
            } else {
                dist = GermanPhonetics.weightedDistance(lower, cLow);
                samePKey = !pKeyInput.isEmpty() && pKeyInput.equals(GermanPhonetics.grundschulKey(cLow));
                phoneticBonus = samePKey ? -0.25
                    : (!cKeyInput.isEmpty() && cKeyInput.equals(GermanPhonetics.cologneCode(cLow)) ? -0.10 : 0.0);
                // Consonant-skeleton vowel drop (e.g. "tst" -> "Test", "btt" -> "Bett", "brg" -> "Berg"):
                // kids & fast typists frequently drop a single vowel while keeping every consonant intact.
                if (isVowellessSingleVowelDrop(lower, cLow)) {
                    dist = Math.min(dist, 0.68);
                    phoneticBonus = Math.min(phoneticBonus, -0.15);
                }
                Double schDist = schOnsetCandidates.get(cand);
                if (schDist != null) {
                    dist = Math.min(dist, schDist);
                    phoneticBonus = Math.min(phoneticBonus, -0.10);
                }
                // Strongly prefer exact ss->ß counterparts ("weisst" -> "weißt" over "weist", "gross" -> "groß")
                if (!swissGerman && lower.contains("ss") && cLow.contains("ß") && cLow.replace("ß", "ss").equals(lower)) {
                    phoneticBonus -= 0.30;
                }
                rank = phonetics.frequencyRank(cand);
            }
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
                    // Reject distant short-word high-frequency hitchhikers (e.g. "tst" -> "zu", len 3, dist 1.25)
                    if (!sc.samePKey && !sc.word.contains(" ") && lower.length() <= 4 && sc.dist > 1.05) continue;
                    int rank = sc.word.contains(" ") ? 1_000 : phonetics.frequencyRank(sc.word);
                    int maxRank = (chosen.size() == 1) ? 20_000 : 8_000;
                    // Allow 1-edit inflected/compound words (e.g. "abgehot" -> "abgeholt", rank ~24k) up to top 50k on >= 6-char inputs
                    if (lower.length() >= 6 && sc.dist <= 1.05) {
                        maxRank = Math.max(maxRank, 50_000);
                    }
                    if (rank >= maxRank) continue;

                    double allowedGap;
                    int bestRank = best.word.contains(" ") ? 1_000 : phonetics.frequencyRank(best.word);
                    if (best.samePKey && sc.samePKey) {
                        allowedGap = 0.45; // Genuine Grundschul homophones (seid/seit, fällt/fehlt, war/wahr)
                    } else if (best.dist <= 0.25 && best.samePKey && bestRank < 50_000) {
                        allowedGap = 0.25; // Very confident #1 (only for everyday words, not obscure Hunspell compounds like "Packkur")
                    } else if (bestRank >= 50_000) {
                        allowedGap = 0.60; // Obscure #1: keep common everyday / Minecraft alternatives visible!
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
            .map(w -> swissGerman ? w.replace("ß", "ss") : w)
            .filter(w -> !w.equalsIgnoreCase(lower))
            .distinct()
            .map(w -> new Suggestion(w, WordDiff.diff(lower, w)))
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
            out.add(new Suggestion(cased, WordDiff.diff(typed, cased)));
        }
        return out;
    }

    /**
     * Abstention guard: prevents suggesting absurd or obscure dictionary words for fantasy names,
     * server worlds, or unknown proper nouns (e.g. "Minera" -> "meiner", "Craftopia" -> "Topograf",
     * "Klickbude" -> "Blickbude"). Better to stay quiet than suggest nonsense!
     */
    private boolean isConfidentSuggestion(String lower, String candidate, double dist, boolean samePKey) {
        if (candidate.contains(" ")) {
            return true;
        }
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
        // Rare / non-top-50k word (e.g. "Blickbude", "Westeier", "Hebelreich", "Frostgrad"):
        // require matching initial letter so fantasy names with different onset ("Nebelreich"->"Hebelreich") stay quiet!
        boolean sameFirst = !lower.isEmpty() && !candidate.isEmpty()
            && lower.charAt(0) == Character.toLowerCase(candidate.charAt(0));
        if (!sameFirst) {
            return false;
        }
        if (len >= 9 && Math.abs(len - candidate.length()) == 1 && dist <= 1.0 && ratio <= 0.12) {
            return true;
        }
        if (samePKey) {
            return dist <= 0.65 && ratio <= 0.12;
        }
        return dist <= 0.72 && ratio <= 0.12;
    }

    /**
     * Returns true when a short vowelless input (3..5 letters, e.g. "tst", "btt", "brg", "hnd")
     * matches a candidate formed by inserting exactly one vowel without changing any consonant.
     */
    private static boolean isVowellessSingleVowelDrop(String lower, String candLower) {
        int len = lower.length();
        if (len < 3 || len > 5 || candLower.length() != len + 1) return false;
        for (int i = 0; i < len; i++) {
            if ("aeiouäöüy".indexOf(lower.charAt(i)) >= 0) return false;
        }
        int i = 0, j = 0;
        boolean insertedVowel = false;
        while (i < len && j < candLower.length()) {
            if (lower.charAt(i) == candLower.charAt(j)) {
                i++;
                j++;
            } else if (!insertedVowel && "aeiouäöü".indexOf(candLower.charAt(j)) >= 0) {
                insertedVowel = true;
                j++;
            } else {
                return false;
            }
        }
        if (i != len) return false;
        if (!insertedVowel) {
            return j == candLower.length() - 1 && "aeiouäöü".indexOf(candLower.charAt(j)) >= 0;
        }
        return j == candLower.length();
    }

    /**
     * Elementary-school German "s-" for "sch-" onset reduction:
     * - Before German sch-consonants (l, m, n, r, w): native German words almost never start with sl-/sm-/sn-/sr-/sw-,
     *   so "slafen" -> "schlafen", "snell" -> "schnell", "sreiben" -> "schreiben", "swert" -> "Schwert", "snee" -> "Schnee".
     * - Before vowels (a, e, i, o, u, ä, ö, ü): only accept high-frequency everyday words (top 5,000),
     *   e.g. "sule" -> "Schule", "sön" -> "schön", without hijacking ordinary 1-char s-typos ("sone" -> "Sonne").
     */
    private Map<String, Double> trySchOnsetCandidates(String lower) {
        if (lower.length() < 3 || !lower.startsWith("s") || lower.startsWith("sch") || lower.startsWith("sh")) {
            return Map.of();
        }
        char second = lower.charAt(1);
        boolean schConsonant = "lmnrw".indexOf(second) >= 0;
        boolean vowel = "aeiouäöü".indexOf(second) >= 0;
        if (!schConsonant && !vowel) {
            return Map.of();
        }
        String withSch = "sch" + lower.substring(1);
        Map<String, Double> out = new LinkedHashMap<>();
        String canon = phonetics.canonicalCasing(withSch).orElseGet(() -> resolveCanonicalGerman(withSch));
        if (canon != null && !phonetics.isBlockedSuggestion(canon)) {
            int rank = phonetics.frequencyRank(canon);
            if (schConsonant && rank < 40_000) {
                out.put(canon, 0.55);
            } else if (vowel && rank < 20_000) {
                out.put(canon, 0.82);
            }
        }
        // Also catch a minor second typo after sl-/sm-/sn-/sr-/sw- (e.g. "sraiben" -> "schreiben", "slafn" -> "schlafen")
        if (out.isEmpty() && schConsonant && withSch.length() >= 6) {
            for (String cand : phonetics.suggestPhonetic(withSch, 2, false)) {
                if (phonetics.isBlockedSuggestion(cand)) continue;
                String cLow = cand.toLowerCase(Locale.GERMAN);
                if (!cLow.startsWith("sch")) continue;
                double d = GermanPhonetics.weightedDistance(withSch, cLow);
                if (d <= 0.75 && phonetics.frequencyRank(cand) < 15_000) {
                    out.put(cand, 0.65 + d * 0.5);
                }
            }
        }
        return out;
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
        String canon = phonetics.canonicalCasing(direct).orElseGet(() -> resolveCanonicalGerman(direct));
        if (canon != null && !phonetics.isBlockedSuggestion(canon) && phonetics.frequencyRank(canon) < 30_000) {
            return Optional.of(canon);
        }

        // Common prefix fixes for German kids: "fer" + verb -> "ver...", "for" + verb -> "vor..."
        if (aLow.equals("fer")) {
            String ver = "ver" + bLow;
            String vCanon = phonetics.canonicalCasing(ver).orElseGet(() -> resolveCanonicalGerman(ver));
            if (vCanon != null && !phonetics.isBlockedSuggestion(vCanon) && phonetics.frequencyRank(vCanon) < 30_000) return Optional.of(vCanon);
        }
        if (aLow.equals("for")) {
            String vor = "vor" + bLow;
            String vCanon = phonetics.canonicalCasing(vor).orElseGet(() -> resolveCanonicalGerman(vor));
            if (vCanon != null && !phonetics.isBlockedSuggestion(vCanon) && phonetics.frequencyRank(vCanon) < 20_000) return Optional.of(vCanon);
        }

        // Phonetic match on concatenated pair (e.g. "feuer" + "seug" -> "Feuerzeug")
        List<String> ph = phonetics.suggestPhonetic(direct, 3);
        for (String cand : ph) {
            if (phonetics.isBlockedSuggestion(cand)) continue;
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
        if (deHunspell == null || lower.length() < 7 || lower.length() > 24) return List.of();
        List<String> found = new ArrayList<>(3);
        int len = lower.length();

        for (int k = 3; k <= len - 3; k++) {
            String left = lower.substring(0, k);
            String right = lower.substring(k);

            boolean leftValid = isCompoundPartValid(left, true);
            boolean rightValid = isCompoundPartValid(right, false);

            if (leftValid && !rightValid && right.length() >= 3) {
                boolean hybridLeft = isHybridCompoundHead(left);
                LinkedHashSet<String> rightCands = new LinkedHashSet<>(phonetics.suggestPhonetic(right, 6, false));
                // Kids often drop 'e' in infinitives ("zusammenbaun" -> "zusammenbauen", "rausgehn" -> "rausgehen")
                if (right.length() >= 4 && right.endsWith("n") && !right.endsWith("en")) {
                    String withEn = right.substring(0, right.length() - 1) + "en";
                    String joinedInf = left + withEn;
                    if (!hybridLeft && deHunspell.spell(joinedInf)) {
                        return List.of(joinedInf);
                    }
                }
                for (String rSug : rightCands) {
                    String rLow = rSug.toLowerCase(Locale.GERMAN);
                    if (GermanPhonetics.weightedDistance(right, rLow) > 1.35) continue;
                    String joinedCap = capitalize(left) + rLow;
                    String joinedLow = left + rLow;
                    // Check lowercase compound FIRST for verbs/adjectives ("zusammenbauen", "kaputtmachen") so they aren't mis-capitalized as nouns!
                    if (!hybridLeft && deHunspell.spell(joinedLow) && !found.contains(joinedLow)) {
                        found.add(0, joinedLow);
                    } else if (deHunspell.spell(joinedCap) && !found.contains(joinedCap)) {
                        found.add(joinedCap);
                    } else if (hybridLeft && rLow.length() >= 4
                            && deHunspell.spell(capitalize(rLow)) && hasUppercaseNounRoot(capitalize(rLow))
                            && !found.contains(joinedCap)) {
                        found.add(joinedCap);
                    }
                }
            } else if (rightValid && !leftValid && left.length() >= 3) {
                LinkedHashSet<String> leftCands = new LinkedHashSet<>(phonetics.suggestPhonetic(left, 6, false));
                // If left ends with 'z' (= 't' + Fugen-'s', e.g. "geburztag" -> "geburt"+"s"+"tag") or Fugen-'s' ("lieblinksfarbe")
                if (left.length() >= 5 && left.endsWith("z")) {
                    String stemT = left.substring(0, left.length() - 1) + "t";
                    if (isCompoundPartValid(stemT, true)) leftCands.add(capitalize(stemT));
                    leftCands.addAll(phonetics.suggestPhonetic(stemT, 4, false));
                } else if (left.length() >= 5 && left.endsWith("s")) {
                    String stemNoS = left.substring(0, left.length() - 1);
                    leftCands.addAll(phonetics.suggestPhonetic(stemNoS, 4, false));
                }
                for (String lSug : leftCands) {
                    String lLow = lSug.toLowerCase(Locale.GERMAN);
                    if (GermanPhonetics.weightedDistance(left, lLow) <= 1.35) {
                        String joinedCap = capitalize(lLow) + right;
                        String joinedLow = lLow + right;
                        if (deHunspell.spell(joinedLow) && !found.contains(joinedLow)) {
                            found.add(joinedLow);
                        } else if (deHunspell.spell(joinedCap) && !found.contains(joinedCap)) {
                            found.add(joinedCap);
                        }
                    }
                    // German Fugen-s repair on first compound half ("geburztag" -> "Geburtstag", "weihnachzbaum" -> "Weihnachtsbaum")
                    if (lLow.length() >= 4 && GermanPhonetics.weightedDistance(left, lLow + "s") <= 1.35) {
                        String joinedS = capitalize(lLow) + "s" + right;
                        if (deHunspell.spell(joinedS) && !found.contains(joinedS)) {
                            found.add(0, joinedS); // Prefer closer Fugen-s match when input carried -z/-s!
                        }
                    }
                }
            }
            if (found.size() >= 3) break;
        }
        return found;
    }

    /**
     * General grammatical splitter for merged German phrases ("garnicht" -> "gar nicht",
     * "ausversehen" -> "aus Versehen", "zumglück" -> "zum Glück", "aufjedenfall" -> "auf jeden Fall",
     * "bescheidsagen" -> "Bescheid sagen"). Strictly prevents Noun+Noun "Deppenleerzeichen" and
     * separable-verb splits.
     */
    private Map<String, SplitCandidate> trySplitMergedWords(String lower) {
        if (deHunspell == null || lower.length() < 3 || lower.length() > 22) return Map.of();
        Map<String, SplitCandidate> out = new LinkedHashMap<>();
        int len = lower.length();

        if (len < 5) {
            addColloquialContractionSplits(lower, out);
            return out;
        }

        // 1. Two-word grammatical phrases (including ultra-common kid merges like "hastdu" -> "hast du", "istes" -> "ist es")
        for (int k = 2; k <= len - 2; k++) {
            String left = lower.substring(0, k);
            String right = lower.substring(k);
            if (right.length() == 2 && !SHORT_RIGHT_SPLIT_WORDS.contains(right)) continue;

            String leftCanon = phonetics.canonicalCasing(left).orElse(null);
            if (leftCanon == null || !deHunspell.spell(leftCanon)) continue;
            boolean leftIsNoun = Character.isUpperCase(leftCanon.charAt(0));
            int leftRank = phonetics.frequencyRank(left);

            if (leftIsNoun) {
                // Only Noun + common infinitive verb ("Bescheid sagen", "Bescheid geben"), NEVER Noun + Noun!
                if (left.length() < 5 || leftRank >= 16_000 || !right.endsWith("en")) continue;
            } else {
                int maxLeft = (left.length() == 2) ? 250 : (SHORT_RIGHT_SPLIT_WORDS.contains(right) ? 15_000 : 2_500);
                if (leftRank >= maxLeft) continue;
            }

            String rightWord;
            int rightRank = phonetics.frequencyRank(right);
            boolean separableVerb = !leftIsNoun
                && SEPARABLE_VERB_PREFIXES.contains(left)
                && (right.endsWith("en") || right.endsWith("eln") || right.endsWith("ern"))
                && !NON_VERB_EN_WORDS.contains(right)
                && isProductiveSimplexVerb(right);
            if (separableVerb) {
                continue; // Never split productive separable verbs ("mitsuchen", "mitgraben", "hinbauen")!
            }
            if (!leftIsNoun && CONTRACTED_ART_PREPS.contains(left)) {
                String capRight = capitalize(right);
                if (!deHunspell.spell(capRight) || rightRank >= 12_000) continue;
                rightWord = capRight;
            } else if (!leftIsNoun && left.equals("zu") && right.equals("ende")) {
                rightWord = "Ende";
            } else if (!leftIsNoun && MAL_NOUN_MODIFIERS.contains(left) && right.equals("mal")) {
                rightWord = "Mal";
            } else if (!leftIsNoun && NOMINALIZING_PREPS.contains(left) && right.endsWith("en") && deHunspell.spell(capitalize(right))) {
                if (rightRank >= 12_000) continue;
                rightWord = capitalize(right);
            } else {
                String rightCanon = phonetics.canonicalCasing(right).orElse(null);
                if (rightCanon == null || !deHunspell.spell(rightCanon)) continue;
                boolean rightIsNoun = Character.isUpperCase(rightCanon.charAt(0));
                if (leftIsNoun && rightIsNoun) continue;
                if (rightIsNoun) {
                    boolean validBeforeNoun = NOUN_TAKING_PREPS_DETS.contains(left)
                        || left.endsWith("e") || left.endsWith("en") || left.endsWith("er")
                        || left.endsWith("es") || left.endsWith("em");
                    if (!validBeforeNoun || rightRank >= 8_000) continue;
                } else if (leftIsNoun) {
                    if (rightRank >= 1_500 || !deHunspell.spell(right)) continue;
                } else {
                    int maxLeftOther = SHORT_RIGHT_SPLIT_WORDS.contains(right) ? 15_000 : 900;
                    if (rightRank >= 4_500 || leftRank >= maxLeftOther) continue;
                }
                rightWord = rightCanon;
            }

            String phrase = leftCanon + " " + rightWord;
            if (phonetics.isBlockedSuggestion(phrase)) continue;
            out.put(phrase, new SplitCandidate(phrase, Math.max(leftRank, rightRank), 1, 0.52));
        }

        // 2. Three-word prepositional phrases ("aufjedenfall" -> "auf jeden Fall", "aufkeinenfall" -> "auf keinen Fall")
        if (len >= 8) {
            for (String prep : THREE_WORD_PREPS) {
                if (!lower.startsWith(prep) || len - prep.length() < 6) continue;
                String rem = lower.substring(prep.length());
                if (deHunspell.spell(rem) || deHunspell.spell(capitalize(rem))) continue;
                int prepRank = phonetics.frequencyRank(prep);
                for (int m = 3; m <= rem.length() - 3; m++) {
                    String mid = rem.substring(0, m);
                    String end = rem.substring(m);
                    int midRank = phonetics.frequencyRank(mid);
                    if (midRank >= 2_000 || !deHunspell.spell(mid)) continue;
                    boolean validMid = mid.endsWith("e") || mid.endsWith("en") || mid.endsWith("er")
                        || mid.endsWith("es") || mid.endsWith("em")
                        || NOUN_TAKING_PREPS_DETS.contains(mid);
                    if (!validMid) continue;
                    String capEnd = capitalize(end);
                    int endRank = phonetics.frequencyRank(end);
                    if (endRank >= 6_000 || !deHunspell.spell(capEnd)) continue;
                    String phrase = prep + " " + mid + " " + capEnd;
                    if (phonetics.isBlockedSuggestion(phrase)) continue;
                    out.put(phrase, new SplitCandidate(phrase, Math.max(prepRank, Math.max(midRank, endRank)), 2, 0.72));
                }
            }
        }

        // 3. Spoken German colloquial contractions:
        //    a) "-ma" -> "<imperative/adverb> mal" ("guckma" -> "guck mal", "machma" -> "mach mal", "schonma" -> "schon mal")
        //    b) "-ste" / "-ßte" -> "<2nd-sg-verb> du" ("biste" -> "bist du", "haste" -> "hast du", "gehste" -> "gehst du", "weisste" -> "weißt du")
        addColloquialContractionSplits(lower, out);
        return out;
    }

    private static final Map<String, String> PREP_ARTICLE_CONTRACTIONS = Map.ofEntries(
        Map.entry("mitm", "mit dem"),
        Map.entry("ausm", "aus dem"),
        Map.entry("aufm", "auf dem"),
        Map.entry("nachm", "nach dem"),
        Map.entry("vorm", "vor dem"),
        Map.entry("unterm", "unter dem"),
        Map.entry("überm", "über dem"),
        Map.entry("hinterm", "hinter dem"),
        Map.entry("fürn", "für einen"),
        Map.entry("aufn", "auf den"),
        Map.entry("durchn", "durch den"),
        Map.entry("übern", "über den"),
        Map.entry("untern", "unter den"),
        Map.entry("vorn", "vor den")
    );

    private static final Map<String, String> IRGEND_SHORTFORMS = Map.of(
        "iwann", "irgendwann",
        "iwas", "irgendwas",
        "iwer", "irgendwer",
        "iwi", "irgendwie",
        "iwie", "irgendwie",
        "iwo", "irgendwo"
    );

    private void addColloquialSingleWordCandidates(String lower, Map<String, Double> out) {
        String irgend = IRGEND_SHORTFORMS.get(lower);
        if (irgend != null) {
            out.put(irgend, 0.12);
            return;
        }
        // Spoken dropped 'e' before final -n in verbs ("gehn"->"gehen", "baun"->"bauen", "schaun"->"schauen", "wärn"->"wären")
        int len = lower.length();
        if (len >= 4 && lower.endsWith("n") && !lower.endsWith("en")) {
            char beforeN = lower.charAt(len - 2);
            if ("aeiouäöühr".indexOf(beforeN) >= 0) {
                String expanded = lower.substring(0, len - 1) + "en";
                if (deHunspell.spell(expanded) && !phonetics.isBlockedSuggestion(expanded)) {
                    String canon = phonetics.canonicalCasing(expanded).orElse(expanded);
                    if (Character.isLowerCase(canon.charAt(0)) && bestWordOrRootRank(expanded) < 35_000) {
                        out.put(expanded, 0.18);
                    }
                }
            }
        }
    }

    private void addColloquialContractionSplits(String lower, Map<String, SplitCandidate> out) {
        int len = lower.length();
        if (len < 3) return;

        // 3e. Preposition + fused article ("mitm"->"mit dem", "ausm"->"aus dem", "aufm"->"auf dem", "fürn"->"für einen")
        String prepPhrase = PREP_ARTICLE_CONTRACTIONS.get(lower);
        if (prepPhrase != null) {
            out.put(prepPhrase, new SplitCandidate(prepPhrase, 300, 1, 0.12));
        }

        // 3d. Spoken -s clitics ("habs"->"habe es", "gehts"->"geht es", "gibts"->"gibt es", "machs"->"mache es", "dus"->"du es")
        if (lower.endsWith("s") && !isForceFlagged(lower) && !lower.endsWith("ss")) {
            String stem = lower.substring(0, len - 1);
            if (stem.equals("du") || stem.equals("ob") || stem.equals("wir") || stem.equals("wenn") || stem.equals("weil") || stem.equals("dass")) {
                String phrase = stem + " es";
                out.put(phrase, new SplitCandidate(phrase, 300, 1, 0.12));
            } else if (stem.length() >= 3) {
                boolean isVerbRoot = deHunspell.spell(stem + "en") || stem.equals("ist") || stem.equals("war")
                    || stem.equals("gibt") || stem.equals("nimmt") || stem.equals("hat") || stem.equals("kann")
                    || stem.equals("will") || stem.equals("mag") || stem.equals("muss") || stem.equals("weiß");
                boolean isVerb3Sg = stem.endsWith("t") && deHunspell.spell(stem) && !stem.equals("herb")
                    && (deHunspell.spell(stem.substring(0, stem.length() - 1) + "en") || isVerbRoot);
                boolean isBare1Sg = !isVerb3Sg && isVerbRoot && deHunspell.spell(stem + "e")
                    && !stem.equals("war") && !stem.equals("kann") && !stem.equals("will") && !stem.equals("mag") && !stem.equals("muss");
                if (isBare1Sg) {
                    String full = stem + "e";
                    String canon = phonetics.canonicalCasing(full).orElse(full);
                    int rank = bestWordOrRootRank(full);
                    if (Character.isLowerCase(canon.charAt(0)) && rank < 20_000) {
                        String phrase = full + " es";
                        if (!phonetics.isBlockedSuggestion(phrase)) {
                            out.put(phrase, new SplitCandidate(phrase, Math.min(rank, 500), 1, 0.15));
                        }
                    }
                } else if (isVerb3Sg || (isVerbRoot && deHunspell.spell(stem))) {
                    String canon = phonetics.canonicalCasing(stem).orElse(stem);
                    int rank = bestWordOrRootRank(stem);
                    if (Character.isLowerCase(canon.charAt(0)) && rank < 20_000) {
                        String phrase = stem + " es";
                        if (!phonetics.isBlockedSuggestion(phrase)) {
                            out.put(phrase, new SplitCandidate(phrase, Math.min(rank, 500), 1, 0.15));
                        }
                    }
                }
            }
        }

        if (len < 5) return;

        // 3a. "-ma" / "-mal" -> "<stem> mal" ("guckma"/"kuckmal"/"kukmal"/"kokmal" -> "guck mal", "sagmal" -> "sag mal", "kommal" -> "komm mal")
        boolean endsMal = lower.endsWith("mal") && len >= 6;
        if (endsMal || lower.endsWith("ma")) {
            String stem = lower.substring(0, len - (endsMal ? 3 : 2));
            if (endsMal && MAL_NOUN_MODIFIERS.contains(stem)) {
                // Keep capitalized "erste Mal", "jedes Mal", "letzte Mal" from step 1
            } else if (stem.equals("kuck") || stem.equals("kuk") || stem.equals("guk") || stem.equals("kok")) {
                out.put("guck mal", new SplitCandidate("guck mal", 400, 1, 0.12));
            } else if (stem.equals("kom")) {
                out.put("komm mal", new SplitCandidate("komm mal", 400, 1, 0.12));
            } else if (stem.equals("wart")) {
                out.put("warte mal", new SplitCandidate("warte mal", 400, 1, 0.12));
            } else if (stem.length() >= 3) {
                boolean stemOk = deHunspell.spell(stem);
                boolean stemEOk = !stemOk && deHunspell.spell(stem + "e");
                if (stemOk || stemEOk) {
                    String lookup = stemOk ? stem : (stem + "e");
                    String canon = phonetics.canonicalCasing(lookup).orElse(lookup);
                    boolean lowerWord = Character.isLowerCase(canon.charAt(0));
                    int rank = Math.min(bestWordOrRootRank(lookup), phonetics.frequencyRank(stem + "en"));
                    if ((lowerWord || deHunspell.spell(stem + "en")) && rank < 35_000) {
                        String phrase = stem + " mal";
                        if (!phonetics.isBlockedSuggestion(phrase)) {
                            out.put(phrase, new SplitCandidate(phrase, Math.min(rank, 500), 1, 0.12));
                        }
                    }
                }
            }
        }

        // 3b. "-ste" / "-ßte" -> "<verb> du"  AND  3c. "-stn" / "-ßtn" -> "<verb> du denn"
        boolean isSte = lower.endsWith("ste") || lower.endsWith("ßte");
        boolean isStn = !isSte && (lower.endsWith("stn") || lower.endsWith("ßtn"));
        if (isSte || isStn) {
            String verb = null;
            String v1 = lower.substring(0, len - 1);
            if (deHunspell.spell(v1)) {
                verb = v1;
            } else if (v1.contains("ss")) {
                String withEszett = v1.replace("ss", "ß");
                if (deHunspell.spell(withEszett)) {
                    verb = withEszett;
                }
            }
            if (verb == null && (lower.endsWith("ste") || lower.endsWith("stn"))) {
                String v2 = lower.substring(0, len - 3) + "est";
                if (deHunspell.spell(v2)) {
                    verb = v2;
                }
            }
            if (verb != null && !NON_VERB_ST_STEMS.contains(verb)) {
                String canon = phonetics.canonicalCasing(verb).orElse(verb);
                int rank = bestWordOrRootRank(verb);
                if (Character.isLowerCase(canon.charAt(0)) && rank < 35_000) {
                    String phrase = verb + (isStn ? " du denn" : " du");
                    if (!phonetics.isBlockedSuggestion(phrase)) {
                        out.put(phrase, new SplitCandidate(phrase, Math.min(rank, 500), isStn ? 2 : 1, 0.12));
                    }
                }
            }
        }
    }

    private int bestWordOrRootRank(String lowerWord) {
        int best = phonetics.frequencyRank(lowerWord);
        try {
            for (String root : deHunspell.getRoots(lowerWord)) {
                if (!root.isEmpty() && Character.isLowerCase(root.charAt(0))) {
                    best = Math.min(best, phonetics.frequencyRank(root));
                }
            }
        } catch (Exception ignored) {}
        return best;
    }

    /**
     * Automatically accepts regular German present/past/participle inflections of Denglisch gaming verbs
     * listed in allowlist (e.g. "farmen" -> "farme", "farmst", "farmt", "gefarmt"; "craften" -> "crafte", "craftet";
     * "sneaken" -> "sneake", "sneakt"; "traden" -> "trade", "tradet"; "looten" -> "loote", "lootet").
     */
    private boolean isInflectedAllowlistVerb(String lower) {
        if (lower.length() < 4 || isForceFlagged(lower)) return false;
        String base = lower;
        boolean hasGe = base.startsWith("ge") && base.length() >= 6;
        if (hasGe) {
            String noGe = base.substring(2);
            if (noGe.endsWith("et") && allowlist.contains(noGe.substring(0, noGe.length() - 2) + "en")) return true;
            if (noGe.endsWith("t") && allowlist.contains(noGe.substring(0, noGe.length() - 1) + "en")) return true;
        }
        if (base.endsWith("est") && base.length() >= 6 && allowlist.contains(base.substring(0, base.length() - 3) + "en")) return true;
        if (base.endsWith("st") && base.length() >= 5 && allowlist.contains(base.substring(0, base.length() - 2) + "en")) return true;
        if (base.endsWith("et") && base.length() >= 5 && allowlist.contains(base.substring(0, base.length() - 2) + "en")) return true;
        if (base.endsWith("te") && base.length() >= 5 && allowlist.contains(base.substring(0, base.length() - 2) + "en")) return true;
        if (base.endsWith("ten") && base.length() >= 6 && allowlist.contains(base.substring(0, base.length() - 3) + "en")) return true;
        if (base.endsWith("t") && base.length() >= 4 && allowlist.contains(base.substring(0, base.length() - 1) + "en")) return true;
        if (base.endsWith("e") && base.length() >= 4 && allowlist.contains(base.substring(0, base.length() - 1) + "en")) return true;
        return false;
    }

    private boolean isCompoundPartValid(String part, boolean isLeft) {
        if (part.length() < 3 || phonetics.isBlockedSuggestion(part)) return false;
        if (deHunspell.spell(part) || deHunspell.spell(capitalize(part))) return true;
        if (isLeft && isHybridCompoundHead(part)) return true;
        // Allow German Fugen-s / Fugen-n ONLY on the left half (e.g. "geburts" from "Geburt", "fichten" from "Fichte")
        if (isLeft && part.length() >= 5 && (part.endsWith("s") || part.endsWith("n"))) {
            String stem = part.substring(0, part.length() - 1);
            if (deHunspell.spell(stem) || deHunspell.spell(capitalize(stem))) return true;
        }
        return false;
    }

    private boolean isHybridCompoundHead(String left) {
        if (left.length() < 3) return false;
        if (isForceFlagged(left) || !phonetics.overrideSuggestions(left).isEmpty()) return false;
        if (suggestableHeadSet.contains(left) || SHORT_MC_COMPOUND_HEADS.contains(left)) return true;
        return left.length() >= 4 && domainTerms.contains(left);
    }

    private boolean isProductiveSimplexVerb(String lower) {
        if (deHunspell == null || lower.length() < 4 || !deHunspell.spell(lower)) return false;
        if (lower.startsWith("ver") || lower.startsWith("be") || lower.startsWith("ent")
                || lower.startsWith("emp") || lower.startsWith("er") || lower.startsWith("zer")
                || lower.startsWith("miss") || lower.startsWith("ge")) {
            return false;
        }
        try {
            for (String r : deHunspell.getRoots(lower)) {
                if (!r.isEmpty() && Character.isLowerCase(r.charAt(0))
                        && (r.endsWith("en") || r.endsWith("eln") || r.endsWith("ern"))) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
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
        if (sugs.get(0).word().contains(" ")) {
            return true;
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
    private static final Set<String> CORE_ENGLISH_MARKERS = Set.of(
        "the", "you", "your", "are", "this", "that", "with", "from", "have", "what", "when", "where",
        "they", "their", "would", "could", "should", "there", "here", "today", "play"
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
        if (idx + 2 < tokens.size() && EN_SHORT_2.contains(tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN))
            && isPurelyEnglishWord(tokens.get(idx + 2).text())) return true;

        // Multi-word English sentence detection (e.g. "that is so gross", "play the bank heist today"):
        int pureEn3 = 0;
        int nonDeEnTotal = 0;
        boolean allValidEn = tokens.size() >= 3;
        for (int k = 0; k < tokens.size(); k++) {
            String t = tokens.get(k).text();
            String tLow = t.toLowerCase(Locale.GERMAN);
            boolean tokEn = EN_SHORT_2.contains(tLow)
                || enHunspell.spell(t) || enHunspell.spell(tLow) || enHunspell.spell(capitalize(tLow));
            if (!tokEn) allValidEn = false;
            if (k == idx) continue;
            if (isPurelyEnglishWord(t)) {
                pureEn3++;
                nonDeEnTotal++;
            } else if (EN_SHORT_2.contains(tLow) && deHunspell != null && !deHunspell.spell(tLow) && !deHunspell.spell(capitalize(tLow))) {
                nonDeEnTotal++;
            }
        }
        return pureEn3 >= 1 && (nonDeEnTotal >= 2 || allValidEn);
    }

    private static final Set<String> HOL_CLITIC_FOLLOWERS = Set.of(
        "mir", "dir", "uns", "euch", "ihm", "ihr", "mal", "ma", "kurz", "eben", "gleich", "schnell",
        "jetzt", "bitte", "doch", "ab", "raus", "einfach"
    );

    private boolean isContextualVerbClitic(List<TextTokenizer.Token> tokens, int idx) {
        if (strictness == Strictness.STRICT) return false;
        String lower = tokens.get(idx).text().toLowerCase(Locale.GERMAN);
        if (!lower.equals("hols")) return false;
        if (idx > 0 && tokens.get(idx - 1).text().equalsIgnoreCase("ich")) {
            return true; // "ich hols", "ich hols mir"
        }
        if (idx + 1 < tokens.size()) {
            String nextLow = tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN);
            // "hols mir", "hols dir", or imperative at clause start / after leader ("hols kurz", "bitte hols mal", "komm hols ab")
            if (nextLow.equals("mir") || nextLow.equals("dir") || nextLow.equals("uns") || nextLow.equals("euch")) {
                return true;
            }
            boolean clauseStartOrLeader = (idx == 0)
                || (idx == 1 && HOL_CLITIC_LEADERS.contains(tokens.get(0).text().toLowerCase(Locale.GERMAN)));
            if (clauseStartOrLeader && HOL_CLITIC_FOLLOWERS.contains(nextLow)) {
                return true;
            }
        }
        return false;
    }

    private boolean isPurelyEnglishWord(String word) {
        if (word == null || word.length() < 3 || enHunspell == null) return false;
        String lower = word.toLowerCase(Locale.GERMAN);
        if (CORE_ENGLISH_MARKERS.contains(lower)) return true;
        String cap = capitalize(lower);
        boolean inEn = enHunspell.spell(word) || enHunspell.spell(lower) || enHunspell.spell(cap);
        if (!inEn) return false;
        if (deHunspell == null) return true;
        if (deHunspell.spell(word) || deHunspell.spell(lower)) return false;
        // Only treat lowercase input as a German noun homograph if that noun is actually common in German (< 35k),
        // preventing obscure proper-name entries in de_DE_frami ("Today", "Play", "Time") from breaking English context!
        return !(deHunspell.spell(cap) && phonetics.frequencyRank(lower) < 35_000);
    }

    private boolean isCorrectInDictionaries(String original, String lower) {
        if (deHunspell != null) {
            if (deHunspell.spell(original) || deHunspell.spell(lower) || deHunspell.spell(capitalize(lower))) {
                return true;
            }
            // General ss <-> ß rule:
            // - In Swiss German mode, accept any "ss" spelling that corresponds to a valid standard German "ß" word.
            // - In standard German mode, immediately reject it so clitic (-s on "weiss") or English ("gross", "grosses")
            //   rules never mask a missing German "ß"!
            if (lower.contains("ss") && hasGermanEszettCounterpart(lower)) {
                return swissGerman;
            }
            // 1. German apostrophe contractions ("geht's", "hab's", "wie's", "mach's", Swiss "heisst's")
            int apos = Math.max(lower.indexOf('\''), lower.indexOf('’'));
            if (apos > 1 && apos == lower.length() - 2 && lower.charAt(apos + 1) == 's') {
                String stem = lower.substring(0, apos);
                if (spellDe(stem) || spellDe(stem + "e")) {
                    return true;
                }
            }
            // 2. Colloquial German short prefixes: "rausgenommen" -> "herausgenommen" (disabled in STRICT mode)
            if (strictness != Strictness.STRICT && lower.length() >= 6) {
                for (String pref : HER_PREFIXES) {
                    if (lower.startsWith(pref)) {
                        String full = "he" + lower;
                        String rest = lower.substring(pref.length());
                        if (spellDe(full) || spellDe(capitalize(full))
                                || (rest.length() >= 4 && (spellDe(rest) || allowlist.contains(rest)))) {
                            return true;
                        }
                        break;
                    }
                }
            }
            // 2b. Productive German "mit-" + simplex verb compounds ("mitsuchen", "mitgraben", "mitsammeln", "mitfarmen")
            if (lower.length() >= 7 && lower.startsWith("mit")) {
                String rest = lower.substring(3);
                if (rest.length() >= 4 && (isProductiveSimplexVerb(rest)
                        || (allowlist.contains(rest) && (rest.endsWith("en") || rest.endsWith("eln") || rest.endsWith("ern"))))) {
                    return true;
                }
            }
            // 2c. Hybrid Minecraft/Denglisch + German Noun compounds ("Netherportal", "Enderdrache", "Diaschwert", "Creeperfarm")
            if (isValidHybridCompound(lower)) {
                return true;
            }
            // 3. Spoken German 1st-person / imperative without trailing -e ("freu", "vergess", "bekomm") — disabled in STRICT mode!
            if (strictness != Strictness.STRICT
                    && (lower.length() >= 4 || SHORT_ELIDED_VERBS.contains(lower))
                    && !isForceFlagged(lower) && phonetics.overrideSuggestions(lower).isEmpty()
                    && spellDe(lower + "e")) {
                return true;
            }
            // 4. Colloquial -s clitics ("hoffs", "sehs", "verstehs", "machs") — disabled in STRICT mode!
            if (strictness != Strictness.STRICT && lower.length() >= 4 && lower.endsWith("s")
                    && !isForceFlagged(lower) && phonetics.overrideSuggestions(lower).isEmpty()) {
                String stem = lower.substring(0, lower.length() - 1);
                if (stem.length() >= 3 && (spellDe(stem) || spellDe(stem + "e"))) {
                    return true;
                }
            }
            // 4b. Colloquial -ste verb+du contractions ("willste", "brauchste", "denkste", "kriegste") — RELAXED mode only!
            if (strictness == Strictness.RELAXED && lower.length() >= 5 && lower.endsWith("ste")) {
                String stem = lower.substring(0, lower.length() - 1); // e.g. "willste" -> "willst"
                if (spellDe(stem)) {
                    return true;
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

    private boolean isValidHybridCompound(String lower) {
        if (lower.length() < 6 || lower.length() > 28) return false;
        for (int k = 3; k <= lower.length() - 3; k++) {
            String left = lower.substring(0, k);
            if (!isHybridCompoundHead(left)) continue;
            String right = lower.substring(k);
            String capRight = capitalize(right);
            if (right.length() == 3 && spellDe(right)) continue; // 3-char tail must be strictly a capitalized noun ("Tür", "Erz", "Axt")
            if (spellDe(capRight) && hasUppercaseNounRoot(capRight)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Converts accidental ALL-CAPS input into natural German & Minecraft capitalization:
     * capitalizes sentence beginnings, German nouns & compounds ("Baumhaus", "Großbuchstaben", "Holz"),
     * Minecraft nouns ("Nether", "Creeper", "Netherportal"), gaming acronyms ("TNT", "PVP"), and online player names.
     */
    public String restoreNaturalCasing(String text, Collection<String> onlinePlayers) {
        if (text == null || text.isEmpty()) return text;
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || start >= text.length()) return text;

        String prefix = text.substring(0, start);
        String body = text.substring(start);

        Map<String, String> knownPlayers = new HashMap<>();
        if (onlinePlayers != null) {
            for (String p : onlinePlayers) {
                if (p == null || p.isBlank()) continue;
                knownPlayers.put(p.toLowerCase(Locale.GERMAN), p);
                for (String derived : TextTokenizer.expandPlayerNicknames(List.of(p))) {
                    if (derived.length() >= 3) {
                        knownPlayers.putIfAbsent(derived, capitalize(derived));
                        knownPlayers.putIfAbsent(derived + "s", capitalize(derived) + "s");
                    }
                }
            }
        }

        StringBuilder sb = new StringBuilder(text.length());
        sb.append(prefix);

        java.util.regex.Matcher m = CASING_WORD_PATTERN.matcher(body);
        int lastEnd = 0;
        boolean sentenceStart = true;

        while (m.find()) {
            String gap = body.substring(lastEnd, m.start());
            sb.append(gap);
            if (lastEnd > 0 && isSentenceBoundaryGap(gap)) {
                sentenceStart = true;
            }

            String raw = m.group();
            String lower = raw.replace('ẞ', 'ß').toLowerCase(Locale.GERMAN);
            String resolved = resolveWordNaturalCasing(lower, knownPlayers);
            if (sentenceStart && !resolved.isEmpty() && Character.isLowerCase(resolved.charAt(0))) {
                resolved = capitalize(resolved);
            }
            sb.append(resolved);
            sentenceStart = false;
            lastEnd = m.end();
        }
        sb.append(body.substring(lastEnd));
        return sb.toString();
    }

    private String resolveWordNaturalCasing(String lower, Map<String, String> knownPlayers) {
        String playerExact = knownPlayers.get(lower);
        if (playerExact != null) return playerExact;
        if (!ready) return lower;
        if (nicknameMemory.contains(lower) && !isCorrectInDictionaries(lower, lower)) {
            return capitalize(lower);
        }
        if (UPPERCASE_ACRONYMS.contains(lower)) {
            return lower.toUpperCase(Locale.ROOT);
        }
        if (wordLists.preferCapitalized.contains(lower)) {
            return capitalize(lower);
        }
        Optional<String> canon = phonetics.canonicalCasing(lower);
        if (canon.isPresent()) {
            String c = canon.get();
            if (swissGerman && c.contains("ß")) c = c.replace("ß", "ss");
            return c;
        }
        String cap = capitalize(lower);
        boolean lowOk = spellDe(lower);
        boolean capOk = spellDe(cap);
        if (!lowOk && capOk) {
            return cap;
        }
        if (!lowOk && !capOk && isValidHybridCompound(lower)) {
            return cap;
        }
        if (lowOk && capOk && isDenominalNounHomograph(lower, 50_000, phonetics::frequencyRank)) {
            return cap;
        }
        return lower;
    }

    /** Avoids false sentence-starts on smileys (":) und") or times ("14:30 bin") by requiring whitespace after . ! ? : */
    private static boolean isSentenceBoundaryGap(String gap) {
        for (int i = 0; i < gap.length(); i++) {
            char c = gap.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == ':') {
                if (i + 1 < gap.length() && Character.isWhitespace(gap.charAt(i + 1))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Unstretches a character-flooded word token (e.g. "hhhhhaaaaaaallllllooooooo" -> "hallo",
     * "biiiiitttteeeee" -> "bitte", "kooooommmmm" -> "komm") by testing 1- vs 2-letter combinations
     * of stretched runs against the German dictionary and allowlist (skipping forceFlag traps like "halo").
     */
    public Optional<String> unstretchFloodedWord(String token) {
        if (!ready || token == null || token.length() < 4) return Optional.empty();
        record CharRun(char origFirst, char lower, int len) {}
        List<CharRun> runs = new ArrayList<>();
        int idx = 0;
        int stretchedCount = 0;
        while (idx < token.length()) {
            char first = token.charAt(idx);
            char low = Character.toLowerCase(first);
            int end = idx + 1;
            while (end < token.length() && Character.toLowerCase(token.charAt(end)) == low) {
                end++;
            }
            int len = end - idx;
            if (len >= 3) stretchedCount++;
            runs.add(new CharRun(first, low, len));
            idx = end;
        }
        if (stretchedCount == 0 || stretchedCount > 7) return Optional.empty();

        // Pure 2-sound interjections like "aaaaaaaaaaaaahhhhhhhhhhh" keep a natural gentle "aaah" (or "AAAH" if ALL-CAPS)
        if (runs.size() == 2 && runs.get(1).lower == 'h' && "aeiouäöü".indexOf(runs.get(0).lower) >= 0
                && (runs.get(0).len >= 5 || runs.get(1).len >= 5)) {
            char v = runs.get(0).origFirst;
            char vLow = runs.get(0).lower;
            boolean bothUpper = Character.isUpperCase(v) && Character.isUpperCase(runs.get(1).origFirst);
            char vMid = bothUpper ? v : vLow;
            char hChar = bothUpper ? 'H' : 'h';
            String interj = "" + v + vMid + vMid + hChar;
            return Optional.of(interj);
        }

        boolean allUpper = token.length() >= 3 && token.equals(token.toUpperCase(Locale.GERMAN));
        boolean leadUpper = !allUpper && Character.isUpperCase(token.charAt(0));

        int combos = 1 << stretchedCount;
        String bestWord = null;
        int bestRank = Integer.MAX_VALUE;

        for (int mask = 0; mask < combos; mask++) {
            StringBuilder sb = new StringBuilder(runs.size() * 2);
            int bit = 0;
            for (CharRun r : runs) {
                int keep = (r.len < 3) ? r.len : (((mask & (1 << bit++)) != 0) ? 2 : 1);
                for (int k = 0; k < keep; k++) {
                    sb.append(r.lower);
                }
            }
            String candLow = sb.toString();
            if (candLow.length() < 2 || isForceFlagged(candLow)) continue;
            if (strictness == Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(candLow)) continue;

            String cap = capitalize(candLow);
            boolean validDe = spellDe(candLow) || spellDe(cap);
            boolean validAllow = allowlist.contains(candLow)
                || nicknameMemory.contains(candLow)
                || (strictness == Strictness.RELAXED && wordLists.relaxedOnlyColloquial.contains(candLow))
                || (strictness != Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(candLow));
            boolean validEn = enableEnglish && enHunspell != null && candLow.length() >= 4
                && (enHunspell.spell(candLow) || enHunspell.spell(cap));
            if (!validDe && !validAllow && !validEn) continue;

            int rank = phonetics.frequencyRank(candLow);
            if (bestWord == null || rank < bestRank
                    || (rank == bestRank && candLow.length() > bestWord.length())) {
                bestRank = rank;
                if (allUpper) {
                    bestWord = candLow.toUpperCase(Locale.GERMAN);
                } else {
                    String natural = resolveWordNaturalCasing(candLow, Map.of());
                    if (leadUpper && !natural.isEmpty() && Character.isLowerCase(natural.charAt(0))) {
                        natural = capitalize(natural);
                    }
                    bestWord = natural;
                }
            }
        }
        return Optional.ofNullable(bestWord);
    }

    private boolean spellDe(String word) {
        if (deHunspell == null || word == null || word.isEmpty()) return false;
        if (deHunspell.spell(word)) return true;
        return swissGerman && word.contains("ss") && hasGermanEszettCounterpart(word.toLowerCase(Locale.GERMAN));
    }

    private boolean hasUppercaseNounRoot(String capWord) {
        if (deHunspell == null) return false;
        try {
            for (String r : deHunspell.getRoots(capWord)) {
                if (!r.isEmpty() && Character.isUpperCase(r.charAt(0))) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean hasGermanEszettCounterpart(String lower) {
        if (deHunspell == null || !lower.contains("ss")) return false;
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
        return false;
    }

    private String resolveCanonicalGerman(String word) {
        return resolveCanonicalGerman(word, 50_000, Map.of());
    }

    /**
     * Resolves canonical German casing from lowercase frequency data, automatically promoting
     * everyday nouns whose lowercase spelling only exists in {@code de_DE.dic} as an obscure
     * denominal verb imperative (e.g. "holz" from "holzen" -> "Holz", "platz" from "platzen" -> "Platz",
     * "feuer" from "feuern" -> "Feuer", "block" from "blocken" -> "Block").
     */
    private String resolveCanonicalGerman(String word, int rank, Map<String, Integer> rawRanks) {
        if (deHunspell == null) return null;
        String lower = word.toLowerCase(Locale.GERMAN);
        String cap = capitalize(lower);
        if (wordLists.preferCapitalized.contains(lower) && deHunspell.spell(cap)) {
            return cap;
        }
        boolean lowOk = deHunspell.spell(lower);
        if (lowOk && rank >= 30_000) {
            return lower; // Skip second Hunspell FST check + root disambiguation on rare tail words!
        }
        boolean capOk = deHunspell.spell(cap);
        if (lowOk && capOk && rank < 30_000 && !rawRanks.isEmpty()
                && isDenominalNounHomograph(lower, rank, k -> rawRanks.getOrDefault(k, 100_000))) {
            return cap;
        }
        if (!word.equals(lower) && !word.equals(cap) && deHunspell.spell(word)) return word;
        if (lowOk) return lower;
        if (capOk) return cap;
        return null;
    }

    /**
     * Fast O(1)-prefiltered linguistic check detecting German nouns whose lowercase form only exists
     * in {@code de_DE.dic} as an inflected/imperative form of a rarer denominal verb
     * (e.g. "holz"/"holzen" -> "Holz", "fackel"/"fackeln" -> "Fackel", "schule"/"schulen" -> "Schule").
     * Uses the 3rd-person singular "-t" form ("fackelt", "schult", "holzt") to avoid false frequency
     * inflation from plural feminine/dative nouns ("die Fackeln", "die Schulen") in lowercase corpora!
     */
    private boolean isDenominalNounHomograph(String lower, int nounRank, java.util.function.ToIntFunction<String> rankLookup) {
        if (deHunspell == null || lower.length() < 3 || lower.endsWith("en")) return false;
        String stem3 = lower.endsWith("e") ? lower.substring(0, lower.length() - 1) : lower;
        int quick3sgRank = best3sgRank(stem3, rankLookup);
        long minVerbRank = Math.max(16_000L, Math.round(nounRank * 1.4));
        if (quick3sgRank <= minVerbRank) return false;
        if (deHunspell.spell(lower + "em")) return false;
        try {
            List<String> lowRoots = deHunspell.getRoots(lower);
            if (lowRoots.isEmpty() || lowRoots.contains(lower)) return false;
            int bestVerbRank = 100_000;
            for (String r : lowRoots) {
                if (r.isEmpty() || !Character.isLowerCase(r.charAt(0))
                        || !(r.endsWith("en") || r.endsWith("eln") || r.endsWith("ern"))) {
                    return false;
                }
                String rLow = r.toLowerCase(Locale.GERMAN);
                int rRank = estimateTrueVerbRank(rLow, rankLookup);
                if (rRank < bestVerbRank) bestVerbRank = rRank;
            }
            if (bestVerbRank <= minVerbRank) return false;
            return hasUppercaseNounRoot(capitalize(lower));
        } catch (Exception ignored) {}
        return false;
    }

    private int estimateTrueVerbRank(String verbInf, java.util.function.ToIntFunction<String> rankLookup) {
        int infRank = rankLookup.applyAsInt(verbInf);
        String capInf = capitalize(verbInf);
        boolean collidesWithNoun = deHunspell.spell(capInf) && hasUppercaseNounRoot(capInf);
        String vStem = verbInf.endsWith("en")
            ? verbInf.substring(0, verbInf.length() - 2)
            : verbInf.substring(0, verbInf.length() - 1);
        int sg3Rank = best3sgRank(vStem, rankLookup);
        return collidesWithNoun ? sg3Rank : Math.min(infRank, sg3Rank);
    }

    /**
     * Checks 3rd-person singular verb frequency across both weak ("fackelt", "arbeitet") and strong
     * German stem-vowel alternations ("fällt", "hält", "läuft", "gibt", "liest", "sieht", "hilft"),
     * preventing strong verb forms like "falle", "halte", "lese" from ever being misclassified as nouns!
     */
    private static int best3sgRank(String stem, java.util.function.ToIntFunction<String> rankLookup) {
        int best = Math.min(rankLookup.applyAsInt(stem + "t"), rankLookup.applyAsInt(stem + "et"));
        int au = stem.lastIndexOf("au");
        if (au >= 0) {
            String uml = stem.substring(0, au) + "äu" + stem.substring(au + 2);
            best = Math.min(best, rankLookup.applyAsInt(uml + "t"));
        }
        int lastA = stem.lastIndexOf('a');
        if (lastA >= 0 && !(au >= 0 && lastA == au)) {
            String uml = stem.substring(0, lastA) + "ä" + stem.substring(lastA + 1);
            best = Math.min(best, rankLookup.applyAsInt(uml + "t"));
            if (uml.endsWith("t") || uml.endsWith("d")) {
                best = Math.min(best, rankLookup.applyAsInt(uml)); // "halt" -> "hält", "rat" -> "rät"
            }
        }
        int lastE = stem.lastIndexOf('e');
        if (lastE >= 0 && !(lastE > 0 && stem.charAt(lastE - 1) == 'i')) {
            String iStem = stem.substring(0, lastE) + "i" + stem.substring(lastE + 1);
            String ieStem = stem.substring(0, lastE) + "ie" + stem.substring(lastE + 1);
            best = Math.min(best, rankLookup.applyAsInt(iStem + "t"));
            best = Math.min(best, rankLookup.applyAsInt(ieStem + "t"));
            if (iStem.endsWith("s") || iStem.endsWith("ß")) {
                best = Math.min(best, rankLookup.applyAsInt(iStem + "st"));
            }
            if (ieStem.endsWith("s") || ieStem.endsWith("ß")) {
                best = Math.min(best, rankLookup.applyAsInt(ieStem + "st"));
            }
        }
        return best;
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
