package de.tose.buchstabierbiene.core;

import org.apache.lucene.analysis.hunspell.Dictionary;
import org.apache.lucene.analysis.hunspell.Hunspell;
import org.apache.lucene.analysis.hunspell.Suggester;
import org.apache.lucene.analysis.hunspell.SuggestionTimeoutException;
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
    public record Issue(
        int start, int end, String typed, boolean joinedCompound,
        List<Suggestion> suggestions, String ruleId, String ruleHint
    ) {
        public Issue(int start, int end, String typed, boolean joinedCompound, List<Suggestion> suggestions) {
            this(start, end, typed, joinedCompound, suggestions, null, null);
        }
    }
    private record ContextFix(String replacement, String ruleId, String ruleHint) {}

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
        "her", "hin", "los", "mit", "nach", "um", "vor", "weg", "weiter", "zurück", "zusammen",
        "hoch", "zu", "voll", "leer", "durch", "vorbei", "dazu", "kaputt"
    );
    private static final Set<String> NON_VERB_EN_WORDS = Set.of(
        "allen", "besten", "meisten", "wenigsten", "unten", "oben", "innen", "außen", "aussen",
        "drinnen", "draußen", "draussen", "morgen", "gestern", "zusammen"
    );
    private static final Set<String> SHORT_MC_COMPOUND_HEADS = Set.of(
        "dia", "pvp", "pve", "tnt", "mob", "mobs", "plot", "plots",
        "spawn", "warp", "farm", "shop", "clan", "team", "boss", "loot", "raid", "void", "mace", "wirr", "moos",
        "deko", "item", "items", "biom", "skin", "holo", "mini", "mega", "auto",
        "slime", "end", "piston"
    );
    private static final Set<String> UPPERCASE_ACRONYMS = Set.of(
        "tnt", "pvp", "pve", "afk", "fps", "npc", "smp", "vip", "mlg",
        "xp", "pc", "tv", "op", "id", "ip", "mc", "wc", "wlan"
    );
    private static final String[] ACRONYM_PREFIXES = {
        "CN", "CM", "CT", "CZ", "CP", "CS", "CV", "CW", "MC", "SQ",
        "HT", "XP", "HD", "TV", "LP", "YT",
        "PVP", "PVE", "API", "URL", "SSH", "FTP", "NPC", "RPG", "FPS", "TNT"
    };
    private static final Set<String> SHORT_RIGHT_SPLIT_WORDS = Set.of("du", "es", "da", "so");
    private static final Set<String> TITLECASE_FIXED_NOUN_SPLITS = Set.of(
        "glück", "beispiel", "ernst", "voraus", "nacht", "dank", "ahnung", "ruhe", "versehen", "fall", "mal", "ende"
    );
    private static final Set<String> HOL_CLITIC_LEADERS = Set.of(
        "bitte", "komm", "ja", "mal", "los", "ok", "okay", "und", "dann", "aber", "geh", "lauf", "hier", "da"
    );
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
    private volatile boolean adaptiveScaffolding = true;
    private volatile int scaffoldingLevel = 3;

    private final GermanPhonetics phonetics = new GermanPhonetics();
    private final NicknameMemory nicknameMemory = new NicknameMemory();
    private final ServerVocabMemory serverVocabMemory = new ServerVocabMemory();
    private final Set<String> allowlist = ConcurrentHashMap.newKeySet();
    private final Set<String> suggestableHeadSet = ConcurrentHashMap.newKeySet();
    private final Set<String> customWords = ConcurrentHashMap.newKeySet();
    private final Set<String> resourcePackWords = ConcurrentHashMap.newKeySet();
    private final Set<String> sessionPluginTerms = ConcurrentHashMap.newKeySet();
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
            this.deSuggester = new Suggester(dict).withSuggestibleEntryCache();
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

    private String adaptSwiss(String s) {
        return (swissGerman && s != null) ? s.replace("ß", "ss") : s;
    }

    private boolean isBenignDictionaryOrAllowlistWord(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        String lower = raw.toLowerCase(Locale.GERMAN);
        if (allowlist.contains(lower) || domainTerms.contains(lower) || nicknameMemory.contains(lower)) return true;
        String cap = capitalize(lower);
        if (spellDe(raw) || spellDe(lower) || spellDe(cap)) return true;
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
        if (this.ready) {
            FamilyFriendlyFilter.setBenignWordVeto(this::isBenignDictionaryOrAllowlistWord);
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

    public void setAdaptiveScaffolding(boolean adaptiveScaffolding) {
        this.adaptiveScaffolding = adaptiveScaffolding;
    }

    public boolean isAdaptiveScaffolding() {
        return adaptiveScaffolding;
    }

    public void setScaffoldingLevel(int level) {
        this.scaffoldingLevel = Math.max(1, Math.min(3, level));
    }

    public int getScaffoldingLevel() {
        return scaffoldingLevel;
    }

    public int effectiveScaffoldingLevel() {
        return LearnerProfile.effectiveLevel(this.scaffoldingLevel, this.strictness, this.adaptiveScaffolding);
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

    public boolean removeCustomWord(String word) {
        if (word == null || word.isBlank()) return false;
        boolean removed = customWords.remove(word.trim().toLowerCase(Locale.GERMAN));
        if (removed) {
            correctCache.clear();
        }
        return removed;
    }

    public List<String> listCustomWordsSnapshot() {
        List<String> out = new ArrayList<>(customWords);
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(out);
    }

    public List<ServerVocabMemory.TermView> listServerTermsSnapshot() {
        return serverVocabMemory.listTermsSnapshot();
    }

    public boolean removeServerTermForSession(String lower) {
        boolean removed = serverVocabMemory.removeAndBlockForSession(lower);
        correctCache.clear();
        suggestionCache.clear();
        return removed;
    }

    public ServerVocabMemory.PersistedServerState exportServerVocabState() {
        return serverVocabMemory.exportPersistedState();
    }

    public void importServerVocabState(ServerVocabMemory.PersistedServerState state) {
        serverVocabMemory.importPersistedState(state, this::isSafePersistedServerTerm);
        correctCache.clear();
        suggestionCache.clear();
    }

    private boolean isSafePersistedServerTerm(String lower) {
        if (lower == null || lower.isBlank()) return false;
        String key = lower.trim().toLowerCase(Locale.GERMAN);
        if (isForceFlagged(key)) return false;
        if (!phonetics.overrideSuggestions(key).isEmpty()) return false;
        return FamilyFriendlyFilter.check(key).isEmpty();
    }

    public void recordServerActivity(long epochDay) {
        serverVocabMemory.recordActivityOnEpochDay(epochDay);
    }

    public boolean hasDirtyServerVocab() {
        return serverVocabMemory.hasDirtyState();
    }

    public void markServerVocabClean() {
        serverVocabMemory.markClean();
    }

    public boolean isSoftProtectedServerTerm(String lower) {
        return learnServerWords && serverVocabMemory.isSoftProtected(lower);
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

    /**
     * Replaces the RAM-only set of server plugin terms discovered from the Brigadier command tree
     * (namespace prefixes like {@code <plugin>:<cmd>} and long alphabetic root commands).
     * Plugin terms are ONLY consulted in {@link #isAccepted} and NEVER indexed into phonetics or
     * suggestion lists so they are never proposed as spelling corrections.
     */
    public void replaceSessionPluginTerms(Collection<String> rawTerms) {
        if (!ready) return;
        Set<String> next = new HashSet<>();
        if (rawTerms != null) {
            for (String raw : rawTerms) {
                if (raw == null) continue;
                String trimmed = raw.trim();
                int len = trimmed.length();
                if (len < 3 || len > 24 || !isPureAlphabetic(trimmed)) continue;
                String low = trimmed.toLowerCase(Locale.GERMAN);
                if (isForceFlagged(low)) continue;
                if (!phonetics.overrideSuggestions(low).isEmpty()) continue;
                if (FamilyFriendlyFilter.check(low).isPresent()) continue;

                boolean alreadyKnown = allowlist.contains(low)
                    || domainTerms.contains(low)
                    || isCorrectInDictionaries(low, low);
                if (!alreadyKnown) {
                    List<Suggestion> sugs = suggest(low);
                    if (!sugs.isEmpty()) {
                        String topSug = sugs.get(0).word().toLowerCase(Locale.GERMAN);
                        double dist = GermanPhonetics.weightedDistance(low, topSug);
                        if (phonetics.frequencyRank(topSug) < 5_000 && dist <= 0.85) {
                            continue;
                        }
                    }
                }
                next.add(low);
            }
        }
        if (next.equals(sessionPluginTerms)) {
            return;
        }
        sessionPluginTerms.retainAll(next);
        sessionPluginTerms.addAll(next);
        correctCache.clear();
    }

    /** Clears all RAM-only session state (nicknames, server terms, plugin terms, sender accuracy) on disconnect/server change. */
    public void clearSessionState() {
        nicknameMemory.clearSession();
        serverVocabMemory.clear();
        sessionPluginTerms.clear();
        correctCache.clear();
        suggestionCache.clear();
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

    /**
     * Child-safe guardrail for the opt-in chat quick-remember action ({@code ModConfig.quickRememberInChat}):
     * returns true ONLY for standalone unknown words/nicknames (e.g. "Archy", "Valheim", "Zorgul") and
     * strictly blocks context rules ("seid/seit"), compound joins, space shifts, family-friendly violations,
     * curated overrides, and close elementary-school phonetic typos ("heuser", "spilen", "fil", "gipt").
     */
    public boolean canQuickRememberIssue(Issue issue) {
        if (!ready || issue == null || issue.typed() == null) return false;
        if (issue.joinedCompound()) return false;
        if (issue.ruleId() != null && !issue.ruleId().isBlank()) return false;
        String typed = issue.typed().trim();
        if (typed.length() < 3 || typed.length() > 24 || typed.contains(" ")) return false;
        if (!isPureAlphabetic(typed)) return false;
        if (FamilyFriendlyFilter.check(typed, FamilyFriendlyFilter.FilterMode.ALL).isPresent()) return false;
        String low = typed.toLowerCase(Locale.GERMAN);
        if (isForceFlagged(low) || !phonetics.overrideSuggestions(low).isEmpty()) return false;
        if (!issue.suggestions().isEmpty()) {
            String topSug = issue.suggestions().get(0).word();
            if (!topSug.contains(" ")) {
                String topLow = topSug.toLowerCase(Locale.GERMAN);
                double dist = GermanPhonetics.weightedDistance(low, topLow);
                boolean samePKey = GermanPhonetics.grundschulKey(low).equals(GermanPhonetics.grundschulKey(topLow));
                int rank = phonetics.frequencyRank(topSug);
                if (samePKey && dist <= 0.70) return false;
                if (dist <= 0.60 && rank < 10_000) return false;
            }
        }
        return true;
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

        // Pre-pass: measure general spelling cleanliness of the sentence so subtle grammar/confusion-pair
        // rules only fire on clean (or nearly clean) sentences — preventing false grammar hints on heavily
        // garbled sentences and letting kids fix basic typos first!
        boolean[] acceptedTokens = new boolean[tokens.size()];
        int realTypoCount = 0;
        for (int k = 0; k < tokens.size(); k++) {
            String w = tokens.get(k).text();
            boolean ok = isAccepted(w, playerNames);
            acceptedTokens[k] = ok;
            if (!ok
                    && !isContextualVerbClitic(tokens, k)
                    && !isContextualColloquialPhrase(tokens, k, text)
                    && !isIsolatedAllCapsAcronym(tokens, k)
                    && !isEnglishWordInEnglishContext(tokens, k, text)
                    && FamilyFriendlyFilter.check(w).isEmpty()
                    && phonetics.overrideSuggestions(w.toLowerCase(Locale.GERMAN)).isEmpty()) {
                realTypoCount++;
            }
        }
        boolean sentenceCleanForContextRules = (realTypoCount == 0)
            || (realTypoCount == 1 && tokens.size() >= 4)
            || (realTypoCount == 2 && tokens.size() >= 8);
        int effLevel = effectiveScaffoldingLevel();

        List<Issue> issues = new ArrayList<>();
        int i = 0;
        while (i < tokens.size()) {
            TextTokenizer.Token tok = tokens.get(i);
            boolean tokOk = acceptedTokens[i];

            // Check 2-word mistakenly split compound (e.g. "fer schlafen" -> "verschlafen", "feuer seug" -> "Feuerzeug")
            if (i + 1 < tokens.size()) {
                TextTokenizer.Token next = tokens.get(i + 1);
                boolean nextOk = acceptedTokens[i + 1];
                boolean tokNeedsFix = !tokOk && !isContextualColloquialPhrase(tokens, i, text)
                    && !isEnglishWordInEnglishContext(tokens, i, text) && !isIsolatedAllCapsAcronym(tokens, i);
                boolean nextNeedsFix = !nextOk && !isContextualColloquialPhrase(tokens, i + 1, text)
                    && !isEnglishWordInEnglishContext(tokens, i + 1, text) && !isIsolatedAllCapsAcronym(tokens, i + 1);
                // Only consider joining or space-boundary shift if separated by a single space and at least one token is genuinely misspelled
                if ((tokNeedsFix || nextNeedsFix) && next.start() - tok.end() == 1 && text.charAt(tok.end()) == ' ') {
                    Optional<String> joined = tryJoinCompound(tok.text(), next.text());
                    boolean exactJoin = joined.isPresent()
                        && joined.get().equalsIgnoreCase(tok.text() + next.text());
                    Optional<String> shifted = exactJoin
                        ? Optional.empty()
                        : tryShiftSpaceBoundary(tok.text(), next.text(), tokNeedsFix, nextNeedsFix);
                    if (shifted.isPresent()) {
                        String corr = adaptSwiss(shifted.get());
                        String typedPair = text.substring(tok.start(), next.end());
                        if (!corr.equals(typedPair)) {
                            Suggestion sug = new Suggestion(
                                corr,
                                WordDiff.diff(typedPair, corr)
                            );
                            issues.add(new Issue(tok.start(), next.end(), typedPair, false, List.of(sug)));
                            i += 2;
                            continue;
                        }
                    }
                    if (joined.isPresent()) {
                        String corr = adaptSwiss(joined.get());
                        String typedPair = text.substring(tok.start(), next.end());
                        Suggestion sug = new Suggestion(
                            corr,
                            WordDiff.diff(typedPair, corr)
                        );
                        issues.add(new Issue(tok.start(), next.end(), typedPair, true, List.of(sug)));
                        i += 2;
                        continue;
                    }
                } else if (tokOk && nextOk && strictness != Strictness.RELAXED
                        && LearnerProfile.isValidCompoundJoinEnabled(effLevel)
                        && next.start() - tok.end() == 1 && text.charAt(tok.end()) == ' ') {
                    Optional<String> joinedValid = tryJoinValidCompound(tokens, i, text, playerNames);
                    if (joinedValid.isPresent()) {
                        String corr = adaptSwiss(joinedValid.get());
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

            if (tokOk) {
                boolean allowCtxHere = sentenceCleanForContextRules
                    || (realTypoCount == 1 && tok.text().equalsIgnoreCase("sahen"));
                Optional<ContextFix> ctxFix = (allowCtxHere && effLevel >= 2)
                    ? tryContextualWordFix(tokens, i, text)
                        .filter(fix -> LearnerProfile.isRuleEnabled(fix.ruleId(), effLevel))
                    : Optional.empty();
                if (ctxFix.isPresent()) {
                    ContextFix fix = ctxFix.get();
                    String corr = adaptSwiss(fix.replacement());
                    List<Suggestion> cased;
                    if (!corr.isEmpty() && Character.isUpperCase(corr.charAt(0))) {
                        cased = List.of(new Suggestion(corr, WordDiff.diff(tok.text(), corr)));
                    } else if (!hasAdjPrev(tokens, i, text)) {
                        Suggestion baseSug = new Suggestion(corr, WordDiff.diff(tok.text().toLowerCase(Locale.GERMAN), corr));
                        cased = applyInputCase(tok.text(), List.of(baseSug));
                    } else {
                        cased = List.of(new Suggestion(corr, WordDiff.diff(tok.text(), corr)));
                    }
                    if (!cased.isEmpty() && !cased.get(0).word().equals(tok.text())) {
                        issues.add(new Issue(tok.start(), tok.end(), tok.text(), false, cased, fix.ruleId(), fix.ruleHint()));
                    }
                }
            } else {
                // Context-aware colloquial verb+clitic acceptance ("ich hols", "hols mir", "hols kurz" = "hole es",
                // whereas "kein hols" / "gib mir hols" flags "hols" -> "Holz") and fixed chat phrases ("bis denne")
                if (isContextualVerbClitic(tokens, i) || isContextualColloquialPhrase(tokens, i, text)) {
                    i++;
                    continue;
                }
                // Don't offer absurd spelling suggestions ("kake" -> "Gage", "schit" -> "schied") for words already handled by FamilyFriendlyFilter
                if (FamilyFriendlyFilter.check(tok.text()).isPresent()) {
                    i++;
                    continue;
                }
                // Silently skip isolated 5-6 letter ALL-CAPS acronyms/plugin abbreviations inside normal sentences (never caps-lock shouting!)
                if (isIsolatedAllCapsAcronym(tokens, i)) {
                    i++;
                    continue;
                }
                // Allow 2-letter English words ("of", "is", "be") and English FORCE_FLAG words ("get", "must", "said")
                // when directly adjacent to a clearly English word ("Sea of Thieves", "how did you get here?")
                if (isEnglishWordInEnglishContext(tokens, i, text)) {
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
                // Count actual words in the message body so 3+ word ALL-CAPS sentences ("DU BIST HESLIG", where <=4-char
                // ALL-CAPS tokens were skipped by TextTokenizer) are not misclassified as 1-word greetings.
                if (tokens.size() <= 2 && countBodyWords(text) <= 2 && !isHighConfidenceShortMsgTypo(tok.text(), sugs)) {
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

    public List<String> listPersistentNicknames() {
        return nicknameMemory.listPersistentSnapshot();
    }

    public List<String> listSessionNicknames() {
        return nicknameMemory.listSessionSnapshot();
    }

    public boolean removeNickname(String lower) {
        boolean removed = nicknameMemory.removeEverywhere(lower);
        if (removed) {
            correctCache.clear();
        }
        return removed;
    }

    public boolean promoteSessionNickname(String lower) {
        boolean promoted = nicknameMemory.promoteSessionToPersistent(lower);
        if (promoted) {
            correctCache.clear();
        }
        return promoted;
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
        if (learnServerWords && (serverVocabMemory.contains(lower) || sessionPluginTerms.contains(lower))) return true;
        if (strictness == Strictness.RELAXED && wordLists.relaxedOnlyColloquial.contains(lower)) return true;
        if (strictness == Strictness.STRICT && (wordLists.strictDisallowedColloquial.contains(lower) || PREP_ARTICLE_CONTRACTIONS.containsKey(lower))) return false;
        if (isForceFlagged(lower)) return false;
        if (strictness != Strictness.STRICT && wordLists.strictDisallowedColloquial.contains(lower)) return true;
        if (allowlist.contains(lower) || domainTerms.contains(lower) || isInflectedAllowlistVerb(lower)) return true;

        String cacheKey = (Character.isUpperCase(word.charAt(0)) ? "U:" : "L:") + lower;
        Boolean cached = correctCache.get(cacheKey);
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
                correctCache.put(cacheKey, ok);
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
        boolean inputTitleCase = Character.isUpperCase(word.charAt(0))
            && (word.length() < 3 || !word.equals(word.toUpperCase(Locale.GERMAN)));
        String cacheKey = (inputTitleCase ? "T:" : "L:") + lower;
        List<Suggestion> cached = suggestionCache.get(cacheKey);
        if (cached != null) return applyInputCase(word, cached);

        // 1. Curated Grundschul overrides (highest priority — if unambiguous, return ONLY the clear override(s)!)
        List<String> overrides = phonetics.overrideSuggestions(lower);
        if (!overrides.isEmpty()) {
            List<Suggestion> direct = overrides.stream()
                .map(this::adaptSwiss)
                .filter(w -> !w.equalsIgnoreCase(lower))
                .distinct()
                .limit(3)
                .map(w -> new Suggestion(w, WordDiff.diff(lower, w)))
                .toList();
            if (suggestionCache.size() < 10_000) {
                suggestionCache.put(cacheKey, direct);
            }
            return applyInputCase(word, direct);
        }

        // 2. Gather deduplicated candidates from German phonetic index, merged-word splitter, compound splitter, and (only if needed!) Hunspell
        LinkedHashSet<String> candidatePool = new LinkedHashSet<>();
        Map<String, SplitCandidate> splitCandidates = trySplitMergedWords(lower, inputTitleCase);
        candidatePool.addAll(splitCandidates.keySet());

        // Elementary-school "s-" for "sch-" onset reduction ("sule"->"Schule", "slafen"->"schlafen", "snell"->"schnell", "swert"->"Schwert")
        // plus spoken "i-" -> "irgend-" ("iwann", "iwas", "iwer", "iwi", "iwie", "iwo") and dropped-e verb infinitives ("gehn", "baun", "schaun")
        Map<String, Double> schOnsetCandidates = new LinkedHashMap<>(trySchOnsetCandidates(lower, inputTitleCase));
        addColloquialSingleWordCandidates(lower, inputTitleCase, schOnsetCandidates);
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
                    if ((samePK && d <= 0.90)
                            || (d <= 0.80 && phonetics.frequencyRank(cand) < 25_000)
                            || (d <= 1.00 && phonetics.frequencyRank(cand) < 15_000)) {
                        hasStrongFastMatch = true;
                    }
                }
            }
        }
        if (lower.length() >= 6 && !hasStrongFastMatch) {
            boolean foundRepair = false;
            for (String comp : trySplitCompoundCorrection(lower)) {
                if (!phonetics.isBlockedSuggestion(comp)) {
                    candidatePool.add(comp);
                    foundRepair = true;
                }
            }
            for (String edit : trySingleEditHunspellCandidates(lower)) {
                if (!phonetics.isBlockedSuggestion(edit)
                        && (!inputTitleCase || phonetics.frequencyRank(edit) < 50_000 || isDirectDictionaryRoot(edit))) {
                    candidatePool.add(edit);
                    foundRepair = true;
                }
            }
            if (foundRepair) {
                hasStrongFastMatch = true;
            }
        }

        // Only invoke slow Hunspell FST traversal when our <1 ms phonetic/compound engine found no confident match
        // (and skip slow FST on capitalized fantasy-ending names like "Faldorix"/"Valoria" which abstain anyway).
        boolean skipSlowHunspell = inputTitleCase && hasFantasyNameEnding(lower);
        if (!hasStrongFastMatch && !skipSlowHunspell) {
            List<String> hunspellSugs = new ArrayList<>();
            try {
                hunspellSugs.addAll(deSuggester.suggestWithTimeout(lower, 20, () -> {}));
            } catch (SuggestionTimeoutException e) {
                hunspellSugs.addAll(e.getPartialResult());
            } catch (Exception ignored) {}
            long singleWordCount = hunspellSugs.stream()
                .filter(s -> !s.contains(" ") && (!s.contains("-") || lower.contains("-")))
                .count();
            if (singleWordCount < 4 && lower.length() <= 14) {
                String cap = capitalize(lower);
                List<String> capSugs = List.of();
                try {
                    capSugs = deSuggester.suggestWithTimeout(cap, 15, () -> {});
                } catch (SuggestionTimeoutException e) {
                    capSugs = e.getPartialResult();
                } catch (Exception ignored) {}
                for (String s : capSugs) {
                    if (!hunspellSugs.contains(s)) hunspellSugs.add(s);
                }
            }

            for (int i = 0; i < Math.min(10, hunspellSugs.size()); i++) {
                String cand = hunspellSugs.get(i);
                if (phonetics.isBlockedSuggestion(cand)) continue;
                if (cand.contains(" ")) continue; // Only grammatical splitCandidates may propose spaces (prevents "Holz hausen")
                if (cand.contains("-") && !lower.contains("-")) continue;
                String cLow = cand.toLowerCase(Locale.GERMAN);
                String pretty = phonetics.canonicalCasing(cLow).orElseGet(() ->
                    isDenominalNounHomograph(cLow, 40_000, key -> phonetics.frequencyRank(key)) ? capitalize(cLow) : cand
                );
                // Never let slow Hunspell FST suggest unlisted (rank >= 50k) compound hallucinations for capitalized fantasy/world names,
                // while still allowing genuine dictionary base stems (e.g. "Raclette", "Croissant", "Tiramisu").
                if (inputTitleCase && phonetics.frequencyRank(pretty) >= 50_000 && !isDirectDictionaryRoot(pretty)) continue;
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
            if (isConfidentSuggestion(lower, inputTitleCase, best.word, best.dist, best.samePKey)) {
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
            .map(this::adaptSwiss)
            .filter(w -> !w.equalsIgnoreCase(lower))
            .distinct()
            .map(w -> new Suggestion(w, WordDiff.diff(lower, w)))
            .toList();

        if (suggestionCache.size() < 10_000) {
            suggestionCache.put(cacheKey, result);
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
    private boolean isConfidentSuggestion(String lower, boolean inputTitleCase, String candidate, double dist, boolean samePKey) {
        if (candidate.contains(" ")) {
            return true;
        }
        int rank = phonetics.frequencyRank(candidate);
        int len = Math.max(1, lower.length());
        double ratio = dist / len;
        boolean candCapitalized = !candidate.isEmpty() && Character.isUpperCase(candidate.charAt(0));
        boolean sameFirst = !lower.isEmpty() && !candidate.isEmpty()
            && lower.charAt(0) == Character.toLowerCase(candidate.charAt(0));
        boolean samePhoneticOnset = !lower.isEmpty() && !candidate.isEmpty()
            && isPhoneticOnsetPair(lower.charAt(0), Character.toLowerCase(candidate.charAt(0)));

        // 0. Soft-protected (fading) server vocabulary terms: protect like fantasy names against wild guesses
        if (isSoftProtectedServerTerm(lower)) {
            if (!samePhoneticOnset) return false;
            return rank < 15_000 && dist <= 0.85 && ratio <= 0.16;
        }

        // 1. TitleCase input with non-German / fantasy-name morphology (-ia, -is, -us, -os, -on, -or, -ar, -an, -ir, -ax/ix/ox/ex)
        if (inputTitleCase && hasFantasyNameEnding(lower)) {
            if (!samePhoneticOnset) return false;
            if (samePKey) {
                return rank < 15_000 && dist <= 0.85 && ratio <= 0.18;
            }
            if (rank < 10_000) return dist <= 0.95 && ratio <= 0.18;
            if (rank < 50_000) return dist <= 0.75 && ratio <= 0.14;
            return sameFirst && dist <= 0.65 && ratio <= 0.12;
        }

        // 2. TitleCase input matching a lowercase German word (sentence-start typo vs. fantasy name colliding with verb/adj/adv)
        if (inputTitleCase && !candCapitalized) {
            if (samePKey) {
                return rank < 15_000 && dist <= 1.15 && (len <= 5 ? dist <= 0.85 : ratio <= 0.24);
            }
            if (!samePhoneticOnset) return false;
            if (rank < 10_000) return dist <= 1.25 && ratio <= 0.22;
            if (rank < 50_000) return dist <= 0.90 && ratio <= 0.16;
            return false;
        }

        // 3. Same Grundschul phonetic key (with length/ratio guard so reverse-direction collapses like Targ->Tag, Soren->Zorn fail)
        if (samePKey) {
            double maxSamePKeyDist = (len >= 7) ? 1.50 : (len <= 5 ? 0.90 : 1.25);
            if (rank < 15_000 && dist <= maxSamePKeyDist && (len <= 5 || ratio <= 0.24)) {
                return true;
            }
            if (rank < 50_000 && dist <= 0.95 && ratio <= 0.18) {
                return true;
            }
        }

        // 4. Very short typos of top-1000 everyday words ("ws"->"was", "ds"->"das", "ic"->"ich")
        if (rank < 1_000 && len <= 4 && dist <= 1.0) {
            return true;
        }

        // 5. TitleCase input with unrelated onset & !samePKey (blocks 2-error wrong-onset guesses on proper names)
        if (inputTitleCase && !samePhoneticOnset) {
            return rank < 10_000 && dist <= 1.05 && ratio <= 0.20;
        }

        if (rank < 10_000) {
            return dist <= 1.85 && ratio <= 0.31;
        }
        if (rank < 50_000) {
            return dist <= 1.35 && ratio <= 0.22;
        }
        if (!sameFirst) {
            return false;
        }
        if (len >= 9 && Math.abs(len - candidate.length()) == 1 && dist <= 1.0 && ratio <= 0.12) {
            return true;
        }
        if (len >= 7 && isDirectDictionaryRoot(candidate) && Math.abs(len - candidate.length()) <= 1 && dist <= 1.0 && ratio <= 0.15) {
            return true;
        }
        if (samePKey) {
            return dist <= 0.65 && ratio <= 0.12;
        }
        return dist <= 0.72 && ratio <= 0.12;
    }

    private static boolean isPhoneticOnsetPair(char a, char b) {
        if (a == b) return true;
        return switch (a) {
            case 'f', 'v', 'w' -> b == 'f' || b == 'v' || b == 'w';
            case 'b', 'p' -> b == 'b' || b == 'p';
            case 'd', 't' -> b == 'd' || b == 't';
            case 'g', 'k' -> b == 'g' || b == 'k' || b == 'c';
            case 'c' -> b == 'k' || b == 'g' || b == 'z' || b == 's';
            case 's', 'z' -> b == 's' || b == 'z';
            case 'a' -> b == 'ä';
            case 'ä' -> b == 'a' || b == 'e';
            case 'e' -> b == 'ä';
            case 'o', 'ö' -> b == 'o' || b == 'ö';
            case 'u', 'ü' -> b == 'u' || b == 'ü';
            case 'i', 'y' -> b == 'i' || b == 'y';
            case 'j' -> b == 'y' || b == 'g';
            default -> false;
        };
    }

    private static boolean hasFantasyNameEnding(String lower) {
        int len = lower.length();
        if (len < 5) return false;
        if (lower.endsWith("ia") || lower.endsWith("ir") || lower.endsWith("ax")
                || lower.endsWith("ix") || lower.endsWith("ox") || lower.endsWith("ex")) {
            return true;
        }
        if (lower.endsWith("is") && !lower.endsWith("nis") && !lower.endsWith("eis") && !lower.endsWith("ais")) {
            return true;
        }
        if (lower.endsWith("us") && !lower.endsWith("aus") && !lower.endsWith("eus") && !lower.endsWith("uss")) {
            return true;
        }
        if (lower.endsWith("os") && !lower.endsWith("los")) {
            return true;
        }
        if (lower.endsWith("on") && !lower.endsWith("tion") && !lower.endsWith("sion") && !lower.endsWith("zion")) {
            return true;
        }
        return lower.endsWith("or") || lower.endsWith("ar") || lower.endsWith("an");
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
    private Map<String, Double> trySchOnsetCandidates(String lower, boolean inputTitleCase) {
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
            if (schConsonant && rank < 25_000) {
                out.put(canon, 0.55);
            } else if (vowel) {
                int maxRank = (inputTitleCase && Character.isLowerCase(canon.charAt(0))) ? 3_000 : 15_000;
                if (rank < maxRank) {
                    out.put(canon, 0.82);
                }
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

    private static final Set<String> SPACE_SHIFT_CONTRACTED_PREPS = Set.of(
        "ins", "aufs", "beim", "ans", "ums", "durchs", "fürs", "übers", "unters", "vors",
        "zum", "zur", "vom", "am", "im"
    );
    private static final Set<String> SPACE_SHIFT_NOUN_ONLY_PREPS = Set.of(
        "ins", "aufs", "ans", "ums", "durchs", "fürs", "übers", "unters", "vors"
    );
    private static final Set<String> SPACE_SHIFT_ARTICLES_PRONOUNS = Set.of(
        "der", "die", "das", "den", "dem", "des",
        "ein", "eine", "einen", "einem", "einer",
        "mein", "meine", "meinen", "meinem", "dein", "deine", "deinen", "deinem",
        "sein", "seine", "unser", "euer",
        "uns", "mir", "dir", "ihm", "ihr", "mich", "dich"
    );
    private static final Set<String> SPACE_SHIFT_MODALS = Set.of(
        "kann", "muss", "will", "darf", "soll", "wird", "mag"
    );
    private static final Set<String> SPACE_SHIFT_FINITE_AUX = Set.of(
        "ist", "bist", "sind", "seid", "war", "hat", "hast", "habt"
    );
    private static final Set<String> SPACE_SHIFT_INDEF_ARTICLES = Set.of(
        "ein", "eine", "einen", "einem"
    );
    private static final Set<String> SPACE_SHIFT_FIRST_PERSON_VERBS = Set.of(
        "komme", "gehe", "mache", "habe", "bin", "will", "kann", "muss", "war", "sag"
    );

    /**
     * Detects a single-character space-boundary shift between two adjacent words caused by fast typing
     * (space pressed 1 character too early, e.g. {@code "da sist" -> "das ist"}, {@code "ic hbin" -> "ich bin"},
     * {@code "ich hab edas" -> "habe das"}; or 1 character too late, e.g. {@code "dasi st" -> "das ist"},
     * {@code "wollenw ir" -> "wollen wir"}, {@code "wirs ind" -> "wir sind"}).
     *
     * Empirically calibrated on 134,220 real player chat messages (~98.5% precision):
     * <ul>
     *   <li>Requires the second token to be misspelled or ultra-rare (never mutates an already valid common
     *       second word like {@code "istn ein"}, {@code "jab und"}, {@code "dasm ich"}, {@code "haber ein"}).</li>
     *   <li>Blocks doubled-key typos ({@code ddas}, {@code sso}), QWERTZ fat-finger prefixes ({@code ich baue nhaus}),
     *       strong phonetic single-word typos ({@code heuser}, {@code fil}), 2-letter chemical symbols ({@code He}),
     *       pedagogical homophone traps ({@code das sist -> dass ist}, {@code wide rda -> wider da}), and
     *       ungrammatical bigrams ({@code beim uns}, {@code aufs der}, {@code kann ist}, {@code ins tagen}).</li>
     * </ul>
     */
    private Optional<String> tryShiftSpaceBoundary(String a, String b, boolean aNeedsFix, boolean bNeedsFix) {
        if (!aNeedsFix && !bNeedsFix) return Optional.empty();
        if (a == null || b == null || a.length() + b.length() < 4) return Optional.empty();
        if (!isPureAlphabetic(a) || !isPureAlphabetic(b)) return Optional.empty();
        if (isAllCapsWord(a) || isAllCapsWord(b)) return Optional.empty();
        if (FamilyFriendlyFilter.check(a).isPresent() || FamilyFriendlyFilter.check(b).isPresent()) {
            return Optional.empty();
        }

        String aLow = a.toLowerCase(Locale.GERMAN);
        String bLow = b.toLowerCase(Locale.GERMAN);
        // Catch cases like "das is tein haus" where the second token ("tein" -> rare noun "Tein")
        // is accidentally in de_DE.dic despite not being in the top 50,000 German words.
        boolean bUltraRare = !bNeedsFix
            && spaceShiftRank(bLow) >= 50_000
            && !allowlist.contains(bLow)
            && !domainTerms.contains(bLow);
        // Never steal a valid English word behind a 2-letter fragment (e.g. Korean "gam sa ham/him da" -> "sah am/im")
        if (aLow.length() <= 2 && enHunspell != null && enHunspell.spell(bLow)) {
            return Optional.empty();
        }
        // Empirically, mutating an already-valid common second token causes ~88% false positives
        // ("istn ein", "nochn ein", "jab und", "dasm ich", "haber ein", "sa ham"), whereas real
        // space shifts virtually always corrupt the start of token b.
        if (!bNeedsFix && !bUltraRare) return Optional.empty();

        boolean bothInvalid = aNeedsFix && (bNeedsFix || bUltraRare);

        if (!bothInvalid) {
            if (!phonetics.overrideSuggestions(bLow).isEmpty()) return Optional.empty();
            // Do not steal strong phonetic elementary-school typos (e.g. "heuser", "fil", "gipt")
            if (bestSingleWordDistance(bLow) <= 0.55) return Optional.empty();
        }

        String bestResult = null;
        int bestRankSum = Integer.MAX_VALUE;

        // Direction 1: Space typed 1 char too EARLY -> pull first char of b onto end of a
        // (e.g. "da sist" -> "das ist", "ic hbin" -> "ich bin", "kom mmit" -> "komm mit")
        if (b.length() >= 3 && Character.isLowerCase(b.charAt(0))) {
            char moved = bLow.charAt(0);
            boolean blockedByKeyTypo = false;
            if (!bothInvalid && bNeedsFix) {
                // Doubled first key ("er hat ddas", "ich bin sso") is a key-repeat typo, not a space shift
                if (moved == bLow.charAt(1)) {
                    blockedByKeyTypo = true;
                }
            }
            if (!blockedByKeyTypo) {
                String candA = aLow + moved;
                String candB = bLow.substring(1);
                String formatted = validateSpaceShiftPair(candA, candB, a, aLow, bLow, bothInvalid,
                    !bothInvalid && bNeedsFix && GermanPhonetics.isQwertzNeighbor(moved, bLow.charAt(1)));
                if (formatted != null) {
                    int sum = spaceShiftRank(candA) + spaceShiftRank(candB);
                    if (sum < bestRankSum) {
                        bestRankSum = sum;
                        bestResult = formatted;
                    }
                }
            }
        }

        // Direction 2: Space typed 1 char too LATE -> push last char of a onto front of b
        // (e.g. "dasi st" -> "das ist", "wollenw ir" -> "wollen wir", "wirs ind" -> "wir sind")
        if (a.length() >= 3 && Character.isLowerCase(a.charAt(a.length() - 1))) {
            char moved = aLow.charAt(aLow.length() - 1);
            String candA = aLow.substring(0, aLow.length() - 1);
            String candB = moved + bLow;
            String formatted = validateSpaceShiftPair(candA, candB, a, aLow, bLow, bothInvalid, false);
            if (formatted != null) {
                int sum = spaceShiftRank(candA) + spaceShiftRank(candB);
                if (sum < bestRankSum) {
                    bestRankSum = sum;
                    bestResult = formatted;
                }
            }
        }

        return Optional.ofNullable(bestResult);
    }

    private String validateSpaceShiftPair(String candA, String candB, String origA, String origALow, String origBLow,
            boolean bothInvalid, boolean qwertzFatFingerRisk) {
        if (candA.length() < 2 || candB.length() < 2) return null;
        if (isForceFlagged(candA) || isForceFlagged(candB)) return null;
        if (phonetics.isBlockedSuggestion(candA) || phonetics.isBlockedSuggestion(candB)) return null;
        if (FamilyFriendlyFilter.check(candA).isPresent() || FamilyFriendlyFilter.check(candB).isPresent()) return null;

        // Pedagogical homophone guards: never teach wrong "dass" ("das sist" -> "dass ist"),
        // "denn" ("den nserver"), "seit" ("sei tcool"), "Tod" ("to dmüde"), or "wider" ("wide rda")
        if (origALow.equals("das") && candA.equals("dass")) return null;
        if (origALow.equals("den") && candA.equals("denn")) return null;
        if (origALow.equals("sei") && candA.equals("seit")) return null;
        if (origALow.equals("to") && candA.equals("tod")) return null;
        if (candA.equals("wider") || candB.equals("wider")) return null;
        // "dan nich" / "dan nist" in real chat is almost always "dann nicht", not V2-violating "dann ich" / "dann ist" ("kan nich" -> "kann ich" stays!)
        if (candA.equals("dann") && candB.equals("ich") && origBLow.equals("nich")) return null;
        if (candA.equals("dann") && candB.equals("ist") && origBLow.equals("nist")) return null;

        String resolvedA = resolveSpaceShiftWord(candA);
        if (resolvedA == null) return null;
        String resolvedB = resolveSpaceShiftWord(candB);
        if (resolvedB == null) return null;

        if (isImplausibleSpaceShiftBigram(candA, candB, resolvedB)) return null;

        int rankA = spaceShiftRank(candA);
        int rankB = spaceShiftRank(candB);
        if (qwertzFatFingerRisk) {
            // When the moved char is QWERTZ-adjacent to its neighbor in the typo token (e.g. "nhaus" vs "edas"),
            // require one of the resulting words to be an ultra-common top-120 word (like "das", "ist", "ich", "zum")
            // and the other a common everyday word (< 4,000) — blocks "ich baue nhaus" -> "bauen Haus" while
            // catching "ich mach edas" -> "mache das"!
            if (Math.min(rankA, rankB) >= 120 || Math.max(rankA, rankB) >= 4_000) {
                return null;
            }
        } else if (bothInvalid) {
            // Require at least one top-1,000 everyday word so two unrelated typos ("dan kach", "dan kast") never collide
            if (Math.min(rankA, rankB) >= 1_000 || Math.max(rankA, rankB) >= 25_000 || (long) rankA + rankB >= 26_000) {
                return null;
            }
        } else {
            if (rankA >= 4_000 || rankB >= 4_000 || (long) rankA + rankB >= 6_000) {
                return null;
            }
        }

        // Preserve initial capitalization of first token (e.g. "Da sist" -> "Das ist", "Un ddu" -> "Und du")
        String outA = (!origA.isEmpty() && Character.isUpperCase(origA.charAt(0)))
            ? capitalize(resolvedA)
            : resolvedA;
        return outA + " " + resolvedB;
    }

    private static boolean isImplausibleSpaceShiftBigram(String candA, String candB, String resolvedB) {
        if (SPACE_SHIFT_CONTRACTED_PREPS.contains(candA)) {
            if (SPACE_SHIFT_ARTICLES_PRONOUNS.contains(candB)) return true;
            if (SPACE_SHIFT_NOUN_ONLY_PREPS.contains(candA) && !Character.isUpperCase(resolvedB.charAt(0))) {
                return true;
            }
        }
        if (SPACE_SHIFT_MODALS.contains(candA) && SPACE_SHIFT_FINITE_AUX.contains(candB)) {
            return true;
        }
        if (SPACE_SHIFT_INDEF_ARTICLES.contains(candA) && SPACE_SHIFT_FIRST_PERSON_VERBS.contains(candB)) {
            return true;
        }
        return false;
    }

    private String resolveSpaceShiftWord(String lower) {
        if (deHunspell == null || lower.length() < 2) return null;
        if (deHunspell.spell(lower)) {
            return lower;
        }
        // Reject 2-letter capitalized-only entries (chemical symbols like "He", "Au", "Fe" in de_DE.dic)
        if (lower.length() >= 3) {
            String cap = capitalize(lower);
            if (deHunspell.spell(cap)) {
                return cap;
            }
        }
        if (allowlist.contains(lower) && phonetics.frequencyRank(lower) < 10_000) {
            return lower;
        }
        return null;
    }

    private int spaceShiftRank(String lower) {
        int rLow = phonetics.frequencyRank(lower);
        int rCap = phonetics.frequencyRank(capitalize(lower));
        return Math.min(rLow, rCap);
    }

    private static boolean isAllCapsWord(String s) {
        if (s == null || s.length() < 2) return false;
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
                if (!Character.isUpperCase(c)) return false;
            }
        }
        return hasLetter;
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
        // Never merge dropped-e colloquial infinitives with a following verb ("stehn bleiben", "schaun gehen")
        if (deHunspell != null && aLow.length() >= 4 && aLow.endsWith("n") && !aLow.endsWith("en")
                && !deHunspell.spell(aLow) && deHunspell.spell(aLow.substring(0, aLow.length() - 1) + "en")) {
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
            if (vCanon != null && !phonetics.isBlockedSuggestion(vCanon) && phonetics.frequencyRank(vCanon) < 60_000) return Optional.of(vCanon);
        }
        if (aLow.equals("for")) {
            String vor = "vor" + bLow;
            String vCanon = phonetics.canonicalCasing(vor).orElseGet(() -> resolveCanonicalGerman(vor));
            if (vCanon != null && !phonetics.isBlockedSuggestion(vCanon) && phonetics.frequencyRank(vCanon) < 35_000) return Optional.of(vCanon);
        }

        // Phonetic match on concatenated pair (e.g. "feuer" + "seug" -> "Feuerzeug")
        boolean bIsValidLowerOnlyVerb = deHunspell != null && deHunspell.spell(bLow) && !hasUppercaseNounRoot(capitalize(bLow));
        List<String> ph = phonetics.suggestPhonetic(direct, 3, false);
        for (String cand : ph) {
            if (phonetics.isBlockedSuggestion(cand)) continue;
            String candLow = cand.toLowerCase(Locale.GERMAN);
            if (!isPhoneticOnsetPair(direct.charAt(0), candLow.charAt(0))) continue;
            // Do not merge an unrelated misspelled token with a valid lowercase verb into a ver-/vor- verb ("weer fährt" != "verfährt")
            if (bIsValidLowerOnlyVerb && !aLow.equals("fer") && !aLow.equals("for")
                    && (candLow.startsWith("ver") || candLow.startsWith("vor"))
                    && deHunspell != null && !deHunspell.spell(aLow)) {
                continue;
            }
            double dist = GermanPhonetics.weightedDistance(direct, candLow);
            boolean samePKey = GermanPhonetics.grundschulKey(direct).equals(GermanPhonetics.grundschulKey(candLow));
            int rank = phonetics.frequencyRank(cand);
            if ((dist <= 1.25 && rank < 20_000) || (samePKey && dist <= 0.65 && rank < 35_000)) {
                if (dist > 0.70) {
                    double distA = bestSingleWordDistance(aLow);
                    double distB = bestSingleWordDistance(bLow);
                    if (distA + distB < dist - 0.15) {
                        continue;
                    }
                }
                return Optional.of(cand);
            }
        }

        // Step 4: Fast, strictly guarded Hunspell compound-noun part repair
        // (e.g. "feuer seug" -> "Feuerzeug", "klasen spreser" -> "Klassensprecher", "lebens gefa" -> "Lebensgefahr")
        if (deHunspell != null) {
            Map<String, Double> leftCands = collectCompoundPartCandidates(aLow, true);
            if (leftCands.isEmpty()) return Optional.empty();
            Map<String, Double> rightCands = collectCompoundPartCandidates(bLow, false);
            if (rightCands.isEmpty()) return Optional.empty();
            for (var le : leftCands.entrySet()) {
                for (var re : rightCands.entrySet()) {
                    String lc = le.getKey();
                    String rc = re.getKey();
                    if (lc.equals(rc) || COMPOUND_BLOCKED_TAILS.contains(rc)) continue;
                    if (le.getValue() + re.getValue() > 1.50) continue;
                    String joined = lc + rc;
                    String joinedCap = capitalize(joined);
                    if (phonetics.isBlockedSuggestion(joinedCap)) continue;
                    boolean validHunspellNoun = deHunspell.spell(joinedCap) && !deHunspell.spell(joined);
                    boolean validHybridOrAllow = allowlist.contains(joined) || isValidHybridCompound(joined);
                    if (!validHunspellNoun && !validHybridOrAllow) continue;
                    if (phonetics.frequencyRank(joinedCap) < 50_000
                            || validHybridOrAllow
                            || isDirectDictionaryRoot(joinedCap)
                            || STEP4_KNOWN_COMPOUND_TAILS.contains(rc)
                            || (le.getValue() + re.getValue() <= 0.50
                                && phonetics.frequencyRank(capitalize(lc)) < 15_000
                                && phonetics.frequencyRank(capitalize(rc)) < 15_000)) {
                        return Optional.of(joinedCap);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private Map<String, Double> collectCompoundPartCandidates(String lower, boolean isLeft) {
        if (lower.length() < 3 || deHunspell == null) return Map.of();
        // If already a valid lowercase German word: accept ONLY if it is canonically a German noun (e.g. "Feuer"),
        // NEVER rewrite valid lowercase non-nouns ("wir", "mal", "nach", "bin", "hat", "wie", "bis", "kein", "gute", "alten", "warte")!
        if (deHunspell.spell(lower)) {
            if (isStrictStep4NounPart(lower, isLeft)) {
                return Map.of(lower, 0.0);
            }
            return Map.of();
        }
        if (isStrictStep4NounPart(lower, isLeft)) {
            return Map.of(lower, 0.0);
        }
        // Misspelled word: abort Step 4 if it is an Eszett word ("spass"->"Spaß") or dropped-e infinitive ("schaun", "stehn")
        if (hasGermanEszettCounterpart(lower)) {
            return Map.of();
        }
        if (lower.length() >= 4 && lower.endsWith("n") && !lower.endsWith("en")
                && deHunspell.spell(lower.substring(0, lower.length() - 1) + "en")) {
            return Map.of();
        }
        List<String> phCands = phonetics.suggestPhonetic(lower, 4, false);
        if (!phCands.isEmpty()) {
            String top1 = phCands.get(0);
            String top1Low = top1.toLowerCase(Locale.GERMAN);
            // If Top-1 is already a strong everyday non-noun ("dan"->"dann", "kurtz"->"kurz", "komt"->"kommt", "mussen"->"müssen", "binn"->"bin"),
            // abort UNLESS right-hand part also has an exact phonetic-key strict noun match (e.g. "weer" -> "Wehr" in "feuer weer" -> "Feuerwehr").
            if (!isStrictStep4NounPart(top1Low, isLeft)
                    && phonetics.frequencyRank(top1) < 10_000
                    && GermanPhonetics.weightedDistance(lower, top1Low) <= 0.85) {
                boolean hasSamePKeyNoun = false;
                if (!isLeft) {
                    String lowPKey = GermanPhonetics.grundschulKey(lower);
                    for (String cand : phCands) {
                        String cLow = cand.toLowerCase(Locale.GERMAN);
                        if (isStrictStep4NounPart(cLow, false)
                                && lowPKey.equals(GermanPhonetics.grundschulKey(cLow))
                                && GermanPhonetics.weightedDistance(lower, cLow) <= 0.35) {
                            hasSamePKeyNoun = true;
                            break;
                        }
                    }
                }
                if (!hasSamePKeyNoun) {
                    return Map.of();
                }
            }
        }
        Map<String, Double> out = new LinkedHashMap<>(3);
        for (String cand : phCands) {
            if (phonetics.isBlockedSuggestion(cand)) continue;
            String cLow = cand.toLowerCase(Locale.GERMAN);
            if (!isPhoneticOnsetPair(lower.charAt(0), cLow.charAt(0))) continue;
            double d = GermanPhonetics.weightedDistance(lower, cLow);
            if (d > 1.25) continue;
            if (isStrictStep4NounPart(cLow, isLeft)) {
                out.putIfAbsent(cLow, d);
                if (out.size() >= 2) break;
            }
        }
        // Kids frequently write 's' for post-vocalic 'ch' (e.g. "spreser" -> "Sprecher")
        if (out.isEmpty() && lower.length() >= 4) {
            for (int k = 1; k < lower.length(); k++) {
                if (lower.charAt(k) == 's' && "aeiouäöü".indexOf(lower.charAt(k - 1)) >= 0) {
                    String withCh = lower.substring(0, k) + "ch" + lower.substring(k + 1);
                    if (isStrictStep4NounPart(withCh, isLeft)) {
                        out.putIfAbsent(withCh, 0.65);
                    }
                }
            }
        }
        return out;
    }

    private boolean isStrictStep4NounPart(String low, boolean isLeft) {
        if (low.length() < 3 || deHunspell == null || phonetics.isBlockedSuggestion(low)) return false;
        if (MEASURE_CONTAINER_NOUNS.contains(low)) return false;
        if (!isLeft && COMPOUND_BLOCKED_TAILS.contains(low)) return false;
        if (isLeft && isHybridCompoundHead(low) && !deHunspell.spell(low)) return true;
        if (isLeft && low.endsWith("e") && low.length() >= 4
                && deHunspell.spell(low.substring(0, low.length() - 1) + "em")) {
            return false;
        }
        String cap = capitalize(low);
        if (deHunspell.spell(cap) && hasUppercaseNounRoot(cap) && !deHunspell.spell(low + "em")) {
            if (!deHunspell.spell(low)) {
                return true;
            }
            // Lowercase also exists in de_DE.dic (e.g. imperative "feuer", "zeug"): accept ONLY if canonical casing is capitalized noun
            // or an explicit high-frequency elementary-school compound tail (like "zeug" in "Feuerzeug")!
            if (!deHunspell.getRoots(low).contains(low)
                    && (phonetics.canonicalCasing(low).map(c -> Character.isUpperCase(c.charAt(0))).orElse(false)
                        || (!isLeft && STEP4_KNOWN_COMPOUND_TAILS.contains(low)))) {
                return true;
            }
        }
        if (isLeft && low.length() >= 5 && (low.endsWith("s") || low.endsWith("n"))) {
            String stem = low.substring(0, low.length() - 1);
            String capStem = capitalize(stem);
            if (deHunspell.spell(capStem) && hasUppercaseNounRoot(capStem) && !deHunspell.spell(stem + "em")) {
                return true;
            }
        }
        return false;
    }

    private double bestSingleWordDistance(String lower) {
        if (deHunspell != null && (deHunspell.spell(lower) || deHunspell.spell(capitalize(lower)))) {
            return 0.0;
        }
        List<String> top = phonetics.suggestPhonetic(lower, 1, false);
        if (!top.isEmpty()) {
            String cand = top.get(0);
            if (!phonetics.isBlockedSuggestion(cand) && phonetics.frequencyRank(cand) < 5_000) {
                return GermanPhonetics.weightedDistance(lower, cand.toLowerCase(Locale.GERMAN));
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /**
     * Systematically repairs long German compound words (e.g. "eisenshwert" -> "Eisenschwert",
     * "shatztruhe" -> "Schatztruhe", "hausaufkabe" -> "Hausaufgabe", "fichtenhols" -> "Fichtenholz",
     * "geburtstak" -> "Geburtstag") in < 1 ms by fixing one half phonetically and verifying via Hunspell.
     */
    private List<String> trySplitCompoundCorrection(String lower) {
        if (deHunspell == null || lower.length() < 6 || lower.length() > 24) return List.of();
        List<String> found = new ArrayList<>(3);
        int len = lower.length();

        for (int k = 3; k <= len - 3; k++) {
            String left = lower.substring(0, k);
            String right = lower.substring(k);

            // Compound-seam double-letter collapse (e.g. "leuchturm" -> "Leuchtturm", "bettuch" -> "Betttuch")
            String seamDoubled = resolveHunspellCandidateCasing(left + right.charAt(0) + right);
            if (seamDoubled != null && !found.contains(seamDoubled)) {
                found.add(seamDoubled);
            }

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

        // Strict two-half elementary-school repair when both parts drop a double letter / ß / umlaut
        // (e.g. "fusbal" -> "Fußball", "schnebal" -> "Schneeball", "schneman" -> "Schneemann")
        if (found.isEmpty() && len <= 20) {
            for (int k = 3; k <= len - 3; k++) {
                String left = lower.substring(0, k);
                String right = lower.substring(k);
                if (isCompoundPartValid(left, true) || isCompoundPartValid(right, false)) continue;

                List<String> lCands = phonetics.suggestPhonetic(left, 3, false);
                if (lCands.isEmpty()) continue;
                List<String> rCands = phonetics.suggestPhonetic(right, 3, false);
                if (rCands.isEmpty()) continue;

                for (String lSug : lCands) {
                    if (phonetics.frequencyRank(lSug) >= 25_000) continue;
                    String lLow = lSug.toLowerCase(Locale.GERMAN);
                    if (!isPhoneticOnsetPair(left.charAt(0), lLow.charAt(0))) continue;
                    double lDist = GermanPhonetics.weightedDistance(left, lLow);
                    if (lDist > 0.55) continue;
                    for (String rSug : rCands) {
                        if (phonetics.frequencyRank(rSug) >= 25_000) continue;
                        String rLow = rSug.toLowerCase(Locale.GERMAN);
                        if (!isPhoneticOnsetPair(right.charAt(0), rLow.charAt(0))) continue;
                        double rDist = GermanPhonetics.weightedDistance(right, rLow);
                        if (rDist > 0.55 || lDist + rDist > 0.85) continue;
                        String joinedLow = lLow + rLow;
                        String resolved = resolveHunspellCandidateCasing(joinedLow);
                        if (resolved == null && isValidHybridCompound(joinedLow)) {
                            String joinedCap = capitalize(joinedLow);
                            if (!phonetics.isBlockedSuggestion(joinedCap)) {
                                resolved = joinedCap;
                            }
                        }
                        if (resolved != null && !found.contains(resolved)) {
                            found.add(resolved);
                            if (found.size() >= 3) return found;
                        }
                    }
                }
            }
        }
        return found;
    }

    /**
     * Fast (< 0.1 ms) deterministic single-edit Hunspell probe for long words & German compounds that are
     * absent from or late in the frequency list: catches missing double letters ("leuchturm" -> "Leuchtturm"),
     * 1-key QWERTZ slips ("diamabten" -> "Diamanten", "lieblingsfarbr" -> "Lieblingsfarbe"), and transpositions
     * without suffering Lucene Suggester FST timeouts.
     */
    private List<String> trySingleEditHunspellCandidates(String lower) {
        if (deHunspell == null || lower.length() < 6 || lower.length() > 24) return List.of();
        LinkedHashSet<String> found = new LinkedHashSet<>(4);
        int len = lower.length();

        // 1. Single-character doubling (e.g. "leuchturm" -> "Leuchtturm")
        for (int p = 0; p < len && found.size() < 4; p++) {
            char c = lower.charAt(p);
            if (p > 0 && lower.charAt(p - 1) == c) continue;
            String cand = lower.substring(0, p) + c + lower.substring(p);
            String resolved = resolveHunspellCandidateCasing(cand);
            if (resolved != null) found.add(resolved);
        }

        if (len >= 7) {
            // 2. Single-key QWERTZ-neighbor substitution (e.g. "diamabten" -> "Diamanten", "lieblingsfarbr" -> "Lieblingsfarbe")
            for (int p = 0; p < len && found.size() < 4; p++) {
                String neighbors = qwertzNeighbors(lower.charAt(p));
                for (int n = 0; n < neighbors.length() && found.size() < 4; n++) {
                    String cand = lower.substring(0, p) + neighbors.charAt(n) + lower.substring(p + 1);
                    String resolved = resolveHunspellCandidateCasing(cand);
                    if (resolved != null) found.add(resolved);
                }
            }
            // 3. Adjacent transposition
            for (int p = 0; p < len - 1 && found.size() < 4; p++) {
                char a = lower.charAt(p);
                char b = lower.charAt(p + 1);
                if (a == b) continue;
                String cand = lower.substring(0, p) + b + a + lower.substring(p + 2);
                String resolved = resolveHunspellCandidateCasing(cand);
                if (resolved != null) found.add(resolved);
            }
            // 4. Single-character deletion (e.g. "Racelette" -> "Raclette", "Croissaint" -> "Croissant")
            for (int p = 1; p < len && found.size() < 4; p++) {
                String cand = lower.substring(0, p) + lower.substring(p + 1);
                String resolved = resolveHunspellCandidateCasing(cand);
                if (resolved != null && isDirectDictionaryRoot(resolved)) found.add(resolved);
            }
        }
        // 5. Missing trailing 'e' or k<->c loanword spelling on genuine dictionary roots ("Raclett"/"Raklette" -> "Raclette")
        if (found.size() < 4 && !lower.endsWith("e")) {
            String resolved = resolveHunspellCandidateCasing(lower + "e");
            if (resolved != null && isDirectDictionaryRoot(resolved)) found.add(resolved);
        }
        for (int p = 0; p < len && found.size() < 4; p++) {
            char ch = lower.charAt(p);
            if (ch == 'k' || ch == 'c') {
                String cand = lower.substring(0, p) + (ch == 'k' ? 'c' : 'k') + lower.substring(p + 1);
                String resolved = resolveHunspellCandidateCasing(cand);
                if (resolved != null && isDirectDictionaryRoot(resolved)) found.add(resolved);
            }
        }
        return List.copyOf(found);
    }

    /** True if {@code word} is a genuine base dictionary root in de_DE (not a Hunspell-synthesized compound glue). */
    private boolean isDirectDictionaryRoot(String word) {
        if (deHunspell == null || word == null || word.isEmpty()) return false;
        return !deHunspell.getRoots(word).isEmpty();
    }

    private String resolveHunspellCandidateCasing(String candLow) {
        if (deHunspell == null || candLow.length() < 3) return null;
        Optional<String> canon = phonetics.canonicalCasing(candLow);
        if (canon.isPresent()) {
            String c = canon.get();
            return !phonetics.isBlockedSuggestion(c) ? c : null;
        }
        String cap = capitalize(candLow);
        if (wordLists.preferCapitalized.contains(candLow) && deHunspell.spell(cap)) {
            return !phonetics.isBlockedSuggestion(cap) ? cap : null;
        }
        if (deHunspell.spell(candLow)) {
            String pretty = isDenominalNounHomograph(candLow, 40_000, phonetics::frequencyRank) ? cap : candLow;
            return !phonetics.isBlockedSuggestion(pretty) ? pretty : null;
        }
        if (deHunspell.spell(cap)) {
            return !phonetics.isBlockedSuggestion(cap) ? cap : null;
        }
        return null;
    }

    private static String qwertzNeighbors(char a) {
        return switch (a) {
            case 'a' -> "sqwy"; case 'b' -> "vgn"; case 'c' -> "xdfv"; case 'd' -> "sfec";
            case 'e' -> "wrds"; case 'f' -> "dgrc"; case 'g' -> "fhtv"; case 'h' -> "gjzb";
            case 'i' -> "uokj"; case 'j' -> "hkun"; case 'k' -> "jlim"; case 'l' -> "köop";
            case 'm' -> "njk";  case 'n' -> "bhjm"; case 'o' -> "iplk"; case 'p' -> "oüöl";
            case 'q' -> "wa";   case 'r' -> "etdf"; case 's' -> "adwx"; case 't' -> "rzfg";
            case 'u' -> "zihj"; case 'v' -> "cfgb"; case 'w' -> "qesa"; case 'x' -> "ysdc";
            case 'y' -> "xsa";  case 'z' -> "tugh"; case 'ä' -> "öü";   case 'ö' -> "läüp";
            case 'ü' -> "pöä";
            default -> "";
        };
    }

    /**
     * General grammatical splitter for merged German phrases ("garnicht" -> "gar nicht",
     * "ausversehen" -> "aus Versehen", "zumglück" -> "zum Glück", "aufjedenfall" -> "auf jeden Fall",
     * "bescheidsagen" -> "Bescheid sagen"). Strictly prevents Noun+Noun "Deppenleerzeichen" and
     * separable-verb splits.
     */
    private Map<String, SplitCandidate> trySplitMergedWords(String lower, boolean inputTitleCase) {
        if (deHunspell == null || lower.length() < 3 || lower.length() > 22) return Map.of();
        Map<String, SplitCandidate> out = new LinkedHashMap<>();
        int len = lower.length();

        if (len < 5) {
            addColloquialContractionSplits(lower, inputTitleCase, out);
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
            boolean separableParticiple = !leftIsNoun
                && (SEPARABLE_VERB_PREFIXES.contains(left) || left.equals("zu"))
                && right.startsWith("ge") && right.length() >= 4
                && deHunspell.spell(right);
            if (separableParticiple) {
                continue; // Never split separable-verb participles ("hingebaut", "mitgebaut", "eingebaut")!
            }
            if (!leftIsNoun && CONTRACTED_ART_PREPS.contains(left)) {
                if (inputTitleCase && !TITLECASE_FIXED_NOUN_SPLITS.contains(right)) continue;
                String capRight = capitalize(right);
                if (!deHunspell.spell(capRight) || rightRank >= 12_000) continue;
                rightWord = capRight;
            } else if (!leftIsNoun && left.equals("zu") && right.equals("ende")) {
                rightWord = "Ende";
            } else if (!leftIsNoun && MAL_NOUN_MODIFIERS.contains(left) && right.equals("mal")) {
                rightWord = "Mal";
            } else if (!leftIsNoun && NOMINALIZING_PREPS.contains(left) && right.endsWith("en") && deHunspell.spell(capitalize(right))) {
                if (inputTitleCase && !TITLECASE_FIXED_NOUN_SPLITS.contains(right)) continue;
                if (rightRank >= 12_000) continue;
                rightWord = capitalize(right);
            } else {
                String rightCanon = phonetics.canonicalCasing(right).orElse(null);
                if (rightCanon == null || !deHunspell.spell(rightCanon)) continue;
                boolean rightIsNoun = Character.isUpperCase(rightCanon.charAt(0));
                if (leftIsNoun && rightIsNoun) continue;
                if (rightIsNoun) {
                    if (inputTitleCase && !TITLECASE_FIXED_NOUN_SPLITS.contains(right)) continue;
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
            // Slightly prefer grammatical <det/adj/prep + Capitalized Noun> splits ("gute Nacht", "keine Ahnung")
            // over coincidental lowercase+lowercase splits ("guten acht")!
            double splitDist = (!leftIsNoun && !rightWord.isEmpty() && Character.isUpperCase(rightWord.charAt(0)))
                ? 0.46 : 0.52;
            out.put(phrase, new SplitCandidate(phrase, Math.max(leftRank, rightRank), 1, splitDist));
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
        addColloquialContractionSplits(lower, inputTitleCase, out);
        return out;
    }

    // ==================== Rule-based 2-Word Context & Valid-Compound Joining ====================

    private static final Map<String, String> IRREGULAR_3SG_TO_2SG = Map.ofEntries(
        Map.entry("ist", "bist"),
        Map.entry("hat", "hast"),
        Map.entry("wird", "wirst"),
        Map.entry("war", "warst"),
        Map.entry("kann", "kannst"),
        Map.entry("will", "willst"),
        Map.entry("muss", "musst"),
        Map.entry("darf", "darfst"),
        Map.entry("soll", "sollst"),
        Map.entry("mag", "magst"),
        Map.entry("weiß", "weißt"),
        Map.entry("weiss", "weißt"),
        Map.entry("tut", "tust")
    );

    private static final Set<String> W_QUESTION_WORDS = Set.of(
        "was", "wo", "wie", "wann", "warum", "wieso", "weshalb", "wohin", "woher", "wer", "wen", "wem"
    );

    private static final Set<String> THIRD_SG_SUBJECTS = Set.of(
        "er", "sie", "es", "man", "das", "dies", "alles", "nichts", "etwas", "jemand", "niemand"
    );

    private static final Set<String> AUXILIARY_2SG_OR_INF = Set.of(
        "hast", "bist", "wirst", "warst", "hattest", "wurdest", "hättest", "wärst", "wärest", "würdest",
        "sein", "haben", "werden"
    );

    private static final String[] INSEPARABLE_VERB_PREFIXES = {
        "be", "emp", "ent", "er", "ge", "miss", "ver", "zer", "über", "unter", "durch", "um"
    };

    private static final Set<String> BIS_PREPOSITION_FOLLOWERS = Set.of(
        "morgen", "später", "gleich", "bald", "dann", "nachher", "dahin", "jetzt", "heute",
        "zum", "zur", "nach", "in", "zu", "auf", "an", "vor", "über", "unter",
        "montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag",
        "oben", "unten", "hinten", "vorne", "drinnen", "draußen", "draussen", "hier", "dort", "zurück",
        "ende", "ins", "ans", "aufs"
    );

    private static final Set<String> DU_GREETING_LEADERS = Set.of(
        "hi", "hey", "hallo", "moin", "ey", "jo", "yo"
    );

    private static final Set<String> FINITE_2PL_VERBS = Set.of(
        "seid", "habt", "werdet", "könnt", "wollt", "müsst", "müßt", "dürft", "sollt", "wisst", "wißt",
        "helft", "gebt", "seht", "nehmt", "esst", "eßt", "lest", "lasst", "laßt", "sitzt", "nutzt",
        "besitzt", "setzt", "wart", "hattet", "wurdet"
    );

    private static final Set<String> SEID_IMPERATIVE_MARKERS = Set.of(
        "leise", "still", "ruhig", "nett", "freundlich", "vorsichtig", "lieb", "brav",
        "euch", "bereit", "froh", "pünktlich", "ehrlich", "fair", "dankbar", "tapfer", "mutig", "wert"
    );

    private static final Set<String> CLAUSE_OPENERS = Set.of(
        "hi", "hey", "hallo", "moin", "leute", "und", "aber", "oder", "weil", "wenn", "dass", "ob", "denn"
    );

    private static final Set<String> SEIT_UNAMBIGUOUS_FOLLOWERS = Set.of(
        "wann", "gestern", "vorgestern", "damals", "langem", "kurzem", "längerem", "jeher", "ewigkeiten",
        "anfang", "beginn", "dem", "einem", "einer", "diesem", "dieser", "letztem", "letzter", "letzten",
        "vorigem", "voriger"
    );

    private static final Set<String> TIME_UNITS_DATIVE_PL = Set.of(
        "sekunden", "minuten", "stunden", "tagen", "wochen", "monaten", "jahren"
    );

    private static final Set<String> CALENDAR_WORDS = Set.of(
        "montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag",
        "januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember",
        "sommer", "winter", "herbst", "frühling", "weihnachten", "ostern", "ferien", "silvester"
    );

    private static final Set<String> TIME_QUANTIFIERS = Set.of(
        "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn",
        "vielen", "einigen", "mehreren", "wenigen", "paar", "etlichen", "halben"
    );

    private static final Set<String> SEIT_APPROX_MODIFIERS = Set.of(
        "über", "fast", "ca", "knapp", "ungefähr", "rund"
    );

    private static final Set<String> SEIT_COLLOQUIAL_ARTICLES = Set.of("ner", "nem");

    private static final Set<String> TIME_UNITS_SINGULAR = Set.of(
        "sekunde", "minute", "stunde", "tag", "woche", "monat", "jahr", "weile", "ewigkeit"
    );

    private static final Set<String> SEIT_SUBJECT_PRONOUNS = Set.of(
        "ich", "er", "sie", "es", "wir", "man"
    );

    private static final Set<String> SEID_IMPERATIVE_LEADERS = Set.of(
        "bitte", "leute", "und", "aber", "hi", "hey", "hallo", "moin"
    );

    private static final Set<String> SEID_IMPERATIVE_ADJS = Set.of(
        "leise", "nett", "lieb", "ruhig", "vorsichtig", "pünktlich", "ehrlich", "fair", "freundlich"
    );

    private static final Set<String> POSSESSIVE_PL_FOR_SACHEN = Set.of(
        "meine", "deine", "seine", "unsere", "eure", "ihre"
    );

    private static final Set<String> POSSESSIVE_PL_COMMON_TYPOS = Set.of(
        "maine", "daine", "saine"
    );

    private static final Map<String, String> IRREGULAR_WIR_TO_1PL = Map.ofEntries(
        Map.entry("bin", "sind"),
        Map.entry("bist", "sind"),
        Map.entry("ist", "sind"),
        Map.entry("seid", "sind"),
        Map.entry("hat", "haben"),
        Map.entry("hast", "haben"),
        Map.entry("habt", "haben"),
        Map.entry("kann", "können"),
        Map.entry("kannst", "können"),
        Map.entry("könnt", "können"),
        Map.entry("will", "wollen"),
        Map.entry("willst", "wollen"),
        Map.entry("wollt", "wollen"),
        Map.entry("muss", "müssen"),
        Map.entry("musst", "müssen"),
        Map.entry("müsst", "müssen"),
        Map.entry("darf", "dürfen"),
        Map.entry("darfst", "dürfen"),
        Map.entry("dürft", "dürfen"),
        Map.entry("wird", "werden"),
        Map.entry("wirst", "werden"),
        Map.entry("war", "waren"),
        Map.entry("warst", "waren")
    );

    private static final Set<String> AUXILIARY_CLAUSE_ALL = Set.of(
        "hast", "bist", "wirst", "warst", "hattest", "wurdest", "hättest", "wärst", "wärest", "würdest",
        "sein", "haben", "werden", "sind", "waren", "wurden", "hatten"
    );

    private static final Map<String, String> VOWEL_CHANGE_3SG_TO_2PL = Map.ofEntries(
        Map.entry("hilft", "helft"),
        Map.entry("gibt", "gebt"),
        Map.entry("nimmt", "nehmt"),
        Map.entry("isst", "esst"),
        Map.entry("sieht", "seht"),
        Map.entry("liest", "lest"),
        Map.entry("wirft", "werft"),
        Map.entry("spricht", "sprecht"),
        Map.entry("trifft", "trefft"),
        Map.entry("vergisst", "vergesst"),
        Map.entry("stirbt", "sterbt"),
        Map.entry("fährt", "fahrt"),
        Map.entry("läuft", "lauft"),
        Map.entry("schläft", "schlaft"),
        Map.entry("trägt", "tragt"),
        Map.entry("bricht", "brecht"),
        Map.entry("fällt", "fallt"),
        Map.entry("schlägt", "schlagt")
    );

    private static final Set<String> IMPERATIVE_2PL_VERBS = Set.of(
        "kommt", "geht", "baut", "schaut", "guckt", "wartet", "bleibt", "spielt",
        "helft", "gebt", "nehmt", "macht", "lasst", "hört"
    );

    private static final Set<String> IMPERATIVE_2PL_LEADERS = Set.of(
        "hey", "hi", "hallo", "moin", "leute", "bitte", "los", "schnell"
    );

    private static final Set<String> IMPERATIVE_INVERSION_SUBJECTS = Set.of(
        "er", "sie", "es", "man", "der", "die", "das", "ein", "eine", "mein", "dein", "sein",
        "jemand", "niemand", "keiner", "jeder", "mama", "papa", "wer"
    );

    private static final Set<String> IHR_DATIVE_COMPATIBLE_VERBS = Set.of(
        "hilft", "gibt", "fällt", "läuft", "schläft", "bricht", "schlägt"
    );

    private static final Set<String> IHR_UNAMBIGUOUS_NOM_SUBJECTS = Set.of(
        "er", "man", "niemand", "jemand", "der", "bestimmt"
    );

    private static final Set<String> IHR_DATIVE_SUBJECT_FOLLOWERS = Set.of(
        "das", "es", "er", "sie", "man", "niemand", "nichts", "etwas", "alles",
        "ein", "eine", "mein", "dein", "der", "die", "viel", "bestimmt"
    );

    private static final Set<String> COPULA_VERBS = Set.of(
        "bin", "bist", "ist", "sind", "seid", "war", "warst", "waren", "wird", "werde", "wirst", "werden"
    );

    private static final Set<String> TOT_DEGREE_PARTICLES = Set.of(
        "fast", "gleich", "bald", "schon", "wieder", "nicht", "noch", "ganz", "komplett", "echt", "wirklich", "jetzt", "auch"
    );

    private static final Set<String> TOT_DIRECT_MODIFIERS = Set.of("fast", "gleich", "komplett", "halb");

    private static final Set<String> TOT_ACTION_VERBS = Set.of(
        "mach", "mache", "machst", "macht", "hau", "haust", "haut", "schlag", "schlage", "schlägst", "schlägt"
    );

    private static final Set<String> TOT_ACC_PRONOUNS = Set.of("mich", "dich", "ihn", "sie", "es", "uns", "euch");

    private static final Set<String> TOD_POSS_DETS = Set.of("mein", "dein", "sein", "unser", "euer");

    private static final Set<String> TOT_VERB_FOLLOWERS = Set.of("ist", "war", "machen", "schlagen");

    private static final Set<String> WIDER_IDIOM_FOLLOWERS = Set.of(
        "erwarten", "willen", "besseres", "natur", "recht", "vernunft"
    );

    private static final Set<String> WIDER_IDIOM_DETS = Set.of(
        "die", "das", "den", "alle", "alles", "jedes", "jegliches", "jegliche",
        "mein", "meinen", "meine", "dein", "deinen", "deine", "sein", "seinen", "seine",
        "ihr", "ihren", "ihre", "unser", "unseren", "unsere", "euer", "euren", "eure"
    );

    private static final Set<String> VIEL_PREV_MODIFIERS = Set.of(
        "zu", "so", "wie", "sehr", "ganz", "echt", "voll", "total", "richtig", "mega", "nicht"
    );

    private static final Set<String> VIEL_COMPARATIVES = Set.of(
        "besser", "größer", "grösser", "kleiner", "schneller", "mehr", "weniger", "lieber",
        "schwerer", "leichter", "cooler", "höher", "stärker", "schlimmer", "länger"
    );

    private static final Set<String> VIEL_FOLLOW_NOUNS = Set.of(
        "spaß", "spass", "glück", "erfolg", "zeit", "geld", "holz", "eisen", "gold", "essen", "schaden", "arbeit", "zu"
    );

    private static final Set<String> FIEL_SUBJ_FOLLOWERS = Set.of(
        "er", "sie", "es", "der", "die", "das", "ein", "eine", "mein", "meine", "dein", "deine",
        "sein", "seine", "unser", "euer", "dieser", "diese", "dieses", "man", "jemand", "niemand"
    );

    private static final Set<String> FIEL_SUBJECTS = Set.of("ich", "er", "sie", "es");
    private static final Set<String> FIEL_DIRECT_DIRS = Set.of("runter", "herunter", "hinunter");
    private static final Set<String> FIEL_VOM_TARGETS = Set.of("baum", "dach", "turm");

    private static final Set<String> WAHR_TO_WAR_PREV = Set.of(
        "ich", "er", "sie", "es", "man", "wer", "was", "wo", "wann", "wie", "warum", "wieso"
    );

    private static final Set<String> WAHR_INIT_FOLLOWERS = Set.of("ich", "er", "sie", "es", "das");
    private static final Set<String> WAHR_COPULA_GUARD = Set.of("ist", "war", "bleibt", "wird", "sein");
    private static final Set<String> WAHRNEHMEN_FORMS = Set.of(
        "nehme", "nimmst", "nimmt", "nehmen", "nehmt", "nahm", "nahmst", "nahmen", "nahmt"
    );

    private static final Set<String> MEER_CONTRACTED_PREPS = Set.of(
        "im", "ins", "am", "ans", "zum", "vom", "übers", "durchs"
    );
    private static final Set<String> MEER_TWO_WORD_PREPS = Set.of("auf", "in", "an", "über", "durch");
    private static final Set<String> MEHR_PREV_TRIGGERS = Set.of(
        "nicht", "nie", "nichts", "noch", "immer", "bisschen", "etwas", "desto", "umso"
    );

    private static final Set<String> MAN_SUBORD_CONJS = Set.of("wenn", "weil", "dass", "ob");
    private static final Set<String> MAN_INVERTED_VERBS = Set.of(
        "kann", "darf", "muss", "soll", "macht", "kriegt", "bekommt", "findet", "braucht", "craftet", "baut"
    );
    private static final Set<String> MAN_MODALS = Set.of(
        "kann", "darf", "muss", "soll", "will", "könnte", "müsste", "sollte"
    );
    private static final Set<String> MANN_PREV_DETS = Set.of(
        "ein", "kein", "mein", "dein", "sein", "unser", "euer", "einen", "einem",
        "dieser", "alter", "junger", "böser", "netter", "komischer"
    );

    private static final Set<String> DEN_PREPS = Set.of(
        "in", "an", "für", "über", "unter", "durch", "gegen", "ohne", "um",
        "mit", "von", "bei", "zu", "aus", "vor", "nach", "hinter", "neben", "zwischen"
    );
    private static final Set<String> DENN_SEPARABLE_PREFIXES = Set.of(
        "auf", "zu", "mit", "aus", "an", "ab", "vor", "weg", "hin", "her"
    );
    private static final Set<String> DENN_CLAUSE_SUBJECTS = Set.of(
        "ich", "du", "er", "sie", "es", "wir", "ihr", "man", "da", "draußen", "draussen"
    );
    private static final Set<String> DENN_W_WORDS = Set.of(
        "warum", "wieso", "weshalb", "wozu", "was", "wo", "wie", "wann"
    );
    private static final Set<String> DENN_Q_FOLLOWERS = Set.of(
        "so", "noch", "alles", "überhaupt", "eigentlich", "schon"
    );
    private static final Set<String> DENN_WAS_DU_VERBS = Set.of("machst", "willst", "suchst", "meinst");
    private static final Set<String> DENN_W_SUBJ_W = Set.of("warum", "wieso", "wo", "wie", "wann");
    private static final Set<String> DENN_W_SUBJ_VERBS = Set.of(
        "bist", "seid", "warst", "gehst", "kommst", "heißt", "heisst", "lachst"
    );

    private static final Set<String> WEN_PREPS = Set.of("für", "gegen", "durch");
    private static final Set<String> WEN_FINITE_VERBS = Set.of(
        "meinst", "hast", "suchst", "willst", "kennst", "magst", "fragst", "siehst", "triffst", "killst",
        "meint", "hat", "sucht"
    );
    private static final Set<String> WEN_AFTER_VERB_SUBJECTS = Set.of(
        "du", "er", "sie", "es", "wir", "ihr", "man"
    );
    private static final Set<String> WENN_LEADERS = Set.of(
        "immer", "nur", "auch", "selbst", "und", "aber", "oder", "also", "ok", "ja", "nein"
    );
    private static final Set<String> NOM_PRONOUNS = Set.of(
        "ich", "du", "er", "sie", "es", "wir", "ihr", "man"
    );

    private static final Set<String> IHM_STRICT_PREPS = Set.of("bei", "von", "neben", "hinter");
    private static final Set<String> IHM_GUARDED_PREPS = Set.of("mit", "vor", "nach", "zu");
    private static final Set<String> IHM_DATIVE_VERBS = Set.of(
        "gib", "gebe", "gibst", "gibt", "hilf", "helfe", "hilfst", "hilft",
        "sag", "sage", "sagst", "sagt", "zeig", "zeige", "zeigst", "zeigt",
        "glaub", "glaube", "glaubst", "glaubt", "vertrau", "vertraue", "vertraut",
        "folg", "folge", "folgst", "folgt", "dank", "danke", "dankst", "dankt",
        "schenk", "schenke", "schenkst", "schenkt", "schreib", "schreibe", "schreibst", "schreibt",
        "gehört",
        "bringe", "bringst", "bringt", "bringen", "gebracht",
        "hole", "holst", "holt", "holen", "geholt",
        "werfe", "wirfst", "wirft", "werfen",
        "droppe", "droppst", "droppt", "droppen",
        "kaufe", "kaufst", "kauft", "kaufen",
        "habe", "hast", "hat", "haben",
        "kannst", "kann", "will", "muss"
    );
    private static final Set<String> IHN_PREPS = Set.of("für", "ohne", "gegen", "durch", "um");
    private static final Set<String> IHN_ACC_VERBS = Set.of(
        "töte", "tötet", "kill", "kille", "killt", "hau", "haut", "schlag", "schlägt",
        "seh", "sehe", "sieht", "kenn", "kenne", "kennt", "mag",
        "such", "suche", "sucht", "find", "finde", "findet", "frag", "frage", "fragt",
        "ruf", "rufe", "ruft", "hol", "hole", "holt", "lass", "lasse", "lässt",
        "bann", "banne", "bannt", "kick", "kicke", "kickt"
    );
    private static final Set<String> IHM_IHN_SAFE_FOLLOWERS = Set.of(
        "das", "es", "nicht", "mal", "bitte", "doch", "schon", "noch", "jetzt", "gleich",
        "weg", "tot", "alles", "nichts", "bescheid"
    );
    private static final Set<String> IM_STATE_VERBS = Set.of(
        "bin", "bist", "ist", "sind", "seid", "war", "warst", "waren",
        "bleib", "bleibe", "bleibt", "steh", "stehe", "steht", "sitz", "sitze", "sitzt",
        "lieg", "liege", "liegt", "steckt", "spawnt"
    );
    private static final Set<String> IM_FIXED_LOCATIONS = Set.of(
        "nether", "end", "chat", "inventar", "inv", "haus", "keller", "wald", "wasser", "meer",
        "dorf", "bett", "boot", "spiel", "team", "clan", "shop", "spawn", "sommer", "winter", "moment", "ernst"
    );
    private static final Set<String> IN_MOTION_VERBS = Set.of(
        "bin", "bist", "ist", "sind", "seid", "war", "warst", "waren",
        "geh", "gehe", "geht", "komm", "komme", "kommt", "lauf", "laufe", "läuft",
        "spring", "springe", "springt", "fall", "falle", "fällt", "flieg", "fliege", "fliegt",
        "schwimm", "schwimme", "schwimmt", "sitz", "sitze", "sitzt", "steh", "stehe", "steht",
        "lieg", "liege", "liegt", "wohn", "wohne", "wohnt", "bleib", "bleibe", "bleibt", "steckt"
    );
    private static final Set<String> IN_ARTICLES_POSS = Set.of(
        "der", "die", "das", "den", "dem", "ein", "eine", "einem", "einer",
        "mein", "dein", "sein", "unser", "euer",
        "meine", "deine", "seine", "unsere", "eure",
        "meinem", "deinem", "seinem", "unserem", "eurem",
        "meiner", "deiner", "seiner", "unserer", "eurer",
        "meinen", "deinen", "seinen", "unseren", "euren"
    );

    private static final Set<String> DASS_V2_VERBS = Set.of(
        "ist", "war", "wird", "hat", "kann", "darf", "muss", "soll", "will", "geht", "macht",
        "stimmt", "nervt", "laggt", "klappt", "reicht", "zählt", "kostet", "dauert", "hilft", "funktioniert"
    );
    private static final Set<String> DASS_Q_WORDS = Set.of("was", "wer", "wie");
    private static final Set<String> DASS_Q_VERBS = Set.of("ist", "war", "geht", "heißt", "heisst");
    private static final Set<String> DASS_PREPS = Set.of("für", "über", "durch", "gegen", "in", "an");
    private static final Set<String> DAS_TO_DASS_ANCHORS = Set.of("danke", "schade", "sorry", "ohne");

    private static final Set<String> ISST_NON_EDIBLE_STATES = Set.of(
        "afk", "online", "offline", "kaputt", "egal", "tot", "vorbei", "schuld",
        "gegangen", "gekommen", "gestorben", "passiert", "gespawnt", "abgestürzt", "gebannt", "verboten"
    );
    private static final Set<String> ISST_MIDDLE_ADVERBS = Set.of(
        "schon", "hier", "gerade", "noch", "immer", "oft", "gern", "gerne", "kurz"
    );
    private static final Set<String> ISST_SUBJECTS = Set.of("er", "sie", "man");
    private static final Set<String> ISST_FOOD_DETS = Set.of("einen", "mein", "dein");
    private static final Set<String> MC_FOOD_WORDS = Set.of(
        "apfel", "goldapfel", "brot", "steak", "fleisch", "kuchen", "keks",
        "karotte", "kartoffel", "melone", "suppe", "fisch", "pizza", "pommes", "essen"
    );

    private static final Set<String> MEASURE_CONTAINER_NOUNS = Set.of(
        "glas", "gläser", "stück", "stücke", "stücken", "eimer", "tasse", "flasche", "flaschen",
        "kiste", "kisten", "truhe", "truhen", "stack", "stacks", "block", "blöcke",
        "paar", "menge", "haufen", "sack", "korb", "liter", "kilo", "meter", "art", "sorte",
        "shulker", "shulkerbox", "shulkerkiste", "doppelkiste", "fass", "kessel", "reihe", "reihen",
        "tasche", "stapel", "topf", "töpfe", "box", "boxen", "ladung", "ladungen", "bündel", "kasten", "kästen"
    );

    private static final Set<String> COMPOUND_BLOCKED_HEADS = Set.of(
        "dias", "tschüss", "tschüs", "hallo", "hey", "hi", "hilfe", "jute", "guts", "gute", "guten",
        "bock", "beispiel", "hals", "juden", "moment", "creative", "youtube", "warp", "mobs",
        "bruder", "schwester", "mama", "papa"
    );

    private static final Set<String> COMPOUND_RESTRICTED_HEADS = Set.of(
        "server", "spawn", "minecraft", "enderchest"
    );

    private static final Set<String> COMPOUND_BLOCKED_TAILS = Set.of(
        "bescheid", "rum", "main", "leute", "ding", "dinger", "dinge", "schein", "sachen",
        "grad", "put", "mus", "fall", "zutun", "minen", "pixeln", "beschwerden", "moment",
        "werder", "maschen", "böcke", "beschiss", "maul", "richtung", "drache", "birne",
        "peter", "steve", "java", "upgrade", "west", "ost", "nord", "süd", "hunger", "brand",
        "inspiration", "besuch", "tür", "werbung", "tag", "mutter", "kind", "namen", "axt", "level"
    );

    private static final Set<String> STEP4_KNOWN_COMPOUND_TAILS = Set.of(
        "zeug", "sprecher", "gefahr", "haus", "platz", "schwert", "portal",
        "aufgabe", "tag", "baum", "wehr", "zimmer", "schule"
    );

    private static final Set<String> PRODUCTIVE_COMPOUND_TAILS = Set.of(
        "haus", "platz", "schwert", "portal", "zeug", "gefahr", "sprecher",
        "zimmer", "schule", "garten", "baum", "turm", "brücke", "tor",
        "kiste", "truhe", "farm", "welt", "stadt", "dorf", "spiel", "buch", "bücher",
        "tisch", "ofen", "rüstung", "rüstungen", "hacke", "spitzhacke", "schaufel", "bogen",
        "helm", "hose", "schuhe", "stiefel", "brustplatte", "erz", "barren", "kristall",
        "spawner", "insel", "weg", "straße", "strasse", "kraft", "stein", "holz", "wasser",
        "feuer", "meister", "lehrer", "freund", "zeit", "aufgabe", "wehr",
        "shop", "arena", "kopf", "köpfe", "biom", "block", "blöcke", "halle", "raum"
    );

    private static final Set<String> QUOTED_SPEECH_VERBS = Set.of(
        "gesagt", "geschrieben", "gemeint", "getippt", "gerufen", "gefragt"
    );

    private static final Set<String> DU_ELLIPTICAL_TAG_FOLLOWERS = Set.of(
        "auch", "nicht", "noch", "doch", "schon", "etwa"
    );

    private static final Set<String> EARLIER_3SG_SUBJECT_MARKERS = Set.of(
        "der", "die", "das", "er", "sie", "es", "jemand", "niemand",
        "mein", "meine", "dein", "deine", "sein", "seine", "unser", "unsere", "euer", "eure", "wer"
    );

    private static final Set<String> DATIVE_EXPERIENCER_PREDICATES = Set.of(
        "warm", "kalt", "heiß", "heiss", "schlecht", "übel", "schwindelig",
        "langweilig", "egal", "bewusst", "klar", "aufgefallen", "passiert", "eingefallen"
    );

    private static final Set<String> WEN_INDIRECT_Q_EXACT = Set.of(
        "weiß", "weiss", "weißt", "weisst", "vergessen", "vergisst", "vergaß", "vergass", "rät", "rätst",
        "ahnung", "egal"
    );

    private static final String[] WEN_INDIRECT_Q_PREFIXES = {
        "frag", "sag", "zeig", "wusst", "erzähl", "überleg", "rat", "schau", "guck", "merk", "erkenn",
        "versteh", "sieh", "sehe", "heraus", "ahne", "entscheid", "verrat", "nenn", "such", "find"
    };

    private static final Set<String> WEN_DATIVE_OWNERSHIP_VERBS = Set.of(
        "gehört", "gehören", "gehörst", "passt", "passen", "gefällt", "gefallen", "hilft", "helfen", "dankt", "danken"
    );

    private static final Set<String> CHAT_CHANNEL_SLASH_COMMANDS = Set.of(
        "/g", "/l", "/s", "/sc", "/tc", "/pc", "/ac", "/staff", "/tm", "/teammsg",
        "/say", "/msg", "/tell", "/w", "/whisper", "/r", "/reply", "/me"
    );

    private static final Set<String> LOCATIVE_PREPS = Set.of(
        "im", "am", "in", "auf", "an", "bei", "beim", "vor", "hinter", "neben"
    );

    private static final Set<String> STANDALONE_PP_PLACE_NOUNS = Set.of(
        "chat", "spawn", "server", "eingang", "ruhe", "shop", "plot", "hub", "lobby",
        "keller", "dorf", "wald", "welt", "markt", "lager", "base", "inventar",
        "garten", "haus", "fluss", "tisch", "boden", "dach", "zimmer", "berg", "feld", "stadt", "turm", "raum", "laden"
    );

    private static final Set<String> SUBORDINATING_CONJUNCTIONS = Set.of(
        "weil", "wenn", "dass", "ob", "als", "bevor", "nachdem", "obwohl", "damit", "während", "falls", "sobald"
    );

    private static final Set<String> DATIVE_ARTICLES = Set.of(
        "dem", "einem", "meinem", "deinem", "seinem", "unserem", "ihrem", "eurem", "keinem", "diesem"
    );

    private static final Set<String> DATIVE_PREPS = Set.of(
        "in", "an", "auf", "über", "unter", "vor", "hinter", "neben", "zwischen",
        "mit", "nach", "bei", "seit", "von", "zu", "aus", "gegenüber"
    );

    private static final Set<String> BASIC_ENUM_ITEMS = Set.of(
        "brot", "wasser", "milch", "fleisch", "fisch", "apfel", "äpfel", "kuchen", "keks", "kekse",
        "suppe", "kartoffel", "karotte", "melone", "zucker", "käse", "butter",
        "holz", "stein", "eisen", "gold", "diamant", "diamanten", "smaragd", "kohle", "kupfer",
        "sand", "glas", "erde", "kies", "wolle", "leder", "papier", "ton", "schnee", "eis", "lava", "redstone"
    );

    private static final Set<String> COMPOUND_DETERMINERS_PREPS = Set.of(
        "der", "die", "das", "den", "dem", "des",
        "ein", "eine", "einen", "einem", "einer", "eines",
        "kein", "keine", "keinen", "keinem", "keiner", "keines",
        "mein", "meine", "meinen", "meinem", "meiner", "meines",
        "dein", "deine", "deinen", "deinem", "deiner", "deines",
        "sein", "seine", "seinen", "seinem", "seiner", "seines",
        "unser", "unsere", "unseren", "unserem", "unserer",
        "euer", "eure", "euren", "eurem", "eurer",
        "dieser", "diese", "dieses", "diesen", "diesem",
        "im", "am", "zum", "zur", "beim", "vom", "ans", "ins", "ums", "fürs",
        "auf", "in", "an", "mit", "für", "von", "bei", "aus", "vor", "nach", "über", "unter"
    );

    private static final Set<String> TIME_ADVERB_NOUNS = Set.of(
        "montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag",
        "morgen", "abend", "nacht", "tag", "mittag", "vormittag", "nachmittag",
        "woche", "monat", "jahr", "sommer", "winter", "frühling", "herbst"
    );

    private static boolean isPureWhitespaceGap(String text, int start, int end) {
        if (end <= start) return false;
        for (int k = start; k < end; k++) {
            if (!Character.isWhitespace(text.charAt(k))) return false;
        }
        return true;
    }

    private static boolean hasAdjPrev(List<TextTokenizer.Token> tokens, int idx, String text) {
        return idx > 0 && isPureWhitespaceGap(text, tokens.get(idx - 1).end(), tokens.get(idx).start());
    }

    private static boolean hasAdjNext(List<TextTokenizer.Token> tokens, int idx, String text) {
        return idx + 1 < tokens.size() && isPureWhitespaceGap(text, tokens.get(idx).end(), tokens.get(idx + 1).start());
    }

    private static String prevLower(List<TextTokenizer.Token> tokens, int idx, String text) {
        return hasAdjPrev(tokens, idx, text) ? tokens.get(idx - 1).text().toLowerCase(Locale.GERMAN) : null;
    }

    private static String nextLower(List<TextTokenizer.Token> tokens, int idx, String text) {
        return hasAdjNext(tokens, idx, text) ? tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN) : null;
    }

    private static boolean isFollowedByDigit(String text, TextTokenizer.Token tok, boolean allowTrailingDot) {
        int p = tok.end();
        if (allowTrailingDot && p < text.length() && text.charAt(p) == '.') {
            p++;
        }
        int spaces = 0;
        while (p < text.length() && Character.isWhitespace(text.charAt(p))) {
            p++;
            spaces++;
        }
        return spaces > 0 && p < text.length() && Character.isDigit(text.charAt(p));
    }

    private static boolean isFollowedByDigitWithSuffixX(String text, TextTokenizer.Token tok) {
        int p = tok.end();
        int spaces = 0;
        while (p < text.length() && Character.isWhitespace(text.charAt(p))) {
            p++;
            spaces++;
        }
        if (spaces == 0 || p >= text.length() || !Character.isDigit(text.charAt(p))) {
            return false;
        }
        while (p < text.length() && Character.isDigit(text.charAt(p))) {
            p++;
        }
        if (p < text.length() && (text.charAt(p) == 'x' || text.charAt(p) == 'X')) {
            return p + 1 == text.length() || !Character.isLetterOrDigit(text.charAt(p + 1));
        }
        return false;
    }

    private static boolean isFollowedByExclamationInClause(String text, int start) {
        for (int k = start; k < text.length(); k++) {
            char c = text.charAt(k);
            if (c == '!') return true;
            if (c == '.' || c == '?') return false;
        }
        return false;
    }

    private static boolean isFollowedBySlash(String text, TextTokenizer.Token tok) {
        int p = tok.end();
        while (p < text.length() && Character.isWhitespace(text.charAt(p))) {
            p++;
        }
        return p < text.length() && text.charAt(p) == '/';
    }

    private static boolean isPrecededBySingleLetter(String text, TextTokenizer.Token tok, char letter) {
        int p = tok.start() - 1;
        while (p >= 0 && Character.isWhitespace(text.charAt(p))) {
            p--;
        }
        if (p < 0 || Character.toLowerCase(text.charAt(p)) != letter) {
            return false;
        }
        return p == 0 || !Character.isLetterOrDigit(text.charAt(p - 1));
    }

    private static boolean hasSentenceBoundaryBetween(String text, int start, int end) {
        for (int k = start; k < end; k++) {
            char c = text.charAt(k);
            if (c == '.' || c == '!' || c == '?') return true;
        }
        return false;
    }

    private static boolean hasClauseBoundaryBetween(String text, int start, int end) {
        for (int k = start; k < end; k++) {
            char c = text.charAt(k);
            if (c == '.' || c == '!' || c == '?' || c == ',' || c == ';' || c == ':') return true;
        }
        return false;
    }

    private static boolean isIndirectQuestionMatrixVerb(String lower) {
        if (WEN_INDIRECT_Q_EXACT.contains(lower)) return true;
        for (String pref : WEN_INDIRECT_Q_PREFIXES) {
            if (lower.startsWith(pref)) return true;
        }
        return false;
    }

    private static boolean hasIndirectQuestionMatrixVerbBefore(List<TextTokenizer.Token> tokens, int idx, String text) {
        int limit = Math.max(0, idx - 6);
        for (int k = idx - 1; k >= limit; k--) {
            if (hasSentenceBoundaryBetween(text, tokens.get(k).end(), tokens.get(k + 1).start())) break;
            if (isIndirectQuestionMatrixVerb(tokens.get(k).text().toLowerCase(Locale.GERMAN))) return true;
        }
        return false;
    }

    private static boolean hasTopicalizedIndirectMatrixAfter(List<TextTokenizer.Token> tokens, int idx, String text) {
        boolean sawComma = false;
        for (int k = idx + 1; k < tokens.size(); k++) {
            int gapStart = tokens.get(k - 1).end();
            int gapEnd = tokens.get(k).start();
            if (hasSentenceBoundaryBetween(text, gapStart, gapEnd)) break;
            if (!sawComma && text.substring(gapStart, gapEnd).indexOf(',') >= 0) {
                sawComma = true;
            }
            if (sawComma && isIndirectQuestionMatrixVerb(tokens.get(k).text().toLowerCase(Locale.GERMAN))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasDativeOwnershipVerbAfter(List<TextTokenizer.Token> tokens, int idx, String text) {
        int limit = Math.min(tokens.size() - 1, idx + 3);
        for (int k = idx + 1; k <= limit; k++) {
            if (hasClauseBoundaryBetween(text, tokens.get(k - 1).end(), tokens.get(k).start())) break;
            if (WEN_DATIVE_OWNERSHIP_VERBS.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) return true;
        }
        return false;
    }

    private static boolean hasEarlier3SgSubjectInClause(List<TextTokenizer.Token> tokens, int idx, String text) {
        int limit = Math.max(0, idx - 10);
        for (int k = idx - 1; k >= limit; k--) {
            if (hasClauseBoundaryBetween(text, tokens.get(k).end(), tokens.get(k + 1).start())) break;
            if (EARLIER_3SG_SUBJECT_MARKERS.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) return true;
        }
        return false;
    }

    private static boolean hasDativeExperiencerAfter(List<TextTokenizer.Token> tokens, int idx, String text) {
        int limit = Math.min(tokens.size() - 1, idx + 3);
        for (int k = idx + 1; k <= limit; k++) {
            if (!isPureWhitespaceGap(text, tokens.get(k - 1).end(), tokens.get(k).start())) break;
            if (DATIVE_EXPERIENCER_PREDICATES.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) return true;
        }
        return false;
    }

    /** Returns true if token at tokenStart follows a non-chat /command parameter prefix (e.g. "/ai warp ..."). */
    private static boolean isAfterSlashCommandToken(String text, int tokenStart) {
        int p = tokenStart - 1;
        int checkedWords = 0;
        while (p >= 0 && checkedWords < 2) {
            while (p >= 0 && Character.isWhitespace(text.charAt(p))) p--;
            if (p < 0) break;
            char endChar = text.charAt(p);
            if (endChar == '.' || endChar == '!' || endChar == '?' || endChar == ',') break;
            int wordEnd = p + 1;
            while (p >= 0 && !Character.isWhitespace(text.charAt(p))) p--;
            int wordStart = p + 1;
            if (text.charAt(wordStart) == '/' && wordEnd - wordStart >= 2) {
                String cmd = text.substring(wordStart, wordEnd).toLowerCase(Locale.ROOT);
                if (wordStart == 0 && CHAT_CHANNEL_SLASH_COMMANDS.contains(cmd)) {
                    return false;
                }
                return true;
            }
            checkedWords++;
        }
        return false;
    }

    private static boolean isPastParticipleForm(String lower) {
        if (lower == null || lower.length() < 5) return false;
        if (!lower.endsWith("t") && !lower.endsWith("en")) return false;
        return lower.startsWith("ge") || lower.startsWith("ver") || lower.startsWith("be") || lower.startsWith("er");
    }

    private boolean isInflectedEAdjective(String lower) {
        return lower != null && lower.length() >= 4 && lower.endsWith("e")
            && deHunspell.spell(lower.substring(0, lower.length() - 1) + "em");
    }

    private boolean isLikely2sgVerb(String lower) {
        if (AUXILIARY_2SG_OR_INF.contains(lower)) return true;
        return lower.length() >= 4
            && (lower.endsWith("st") || lower.endsWith("ßt") || lower.endsWith("zt") || lower.endsWith("xt"))
            && spellDe(lower);
    }

    private boolean isLikelyListNoun(String lower) {
        if (lower == null || lower.length() < 3) return false;
        String cap = capitalize(lower);
        return (deHunspell.spell(cap) && hasUppercaseNounRoot(cap)) || allowlist.contains(lower);
    }

    private boolean isLikelyClauseVerb(String lower) {
        if (lower == null || lower.length() < 3) return false;
        if (IRREGULAR_3SG_TO_2SG.containsKey(lower) || isInflectedAllowlistVerb(lower)) return true;
        if (!deHunspell.spell(lower)) return false;
        if (to2ndPersonSingular(lower).isPresent()) return true;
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

    private boolean hasSharedLowercaseRoot(String w1, String w2) {
        try {
            List<String> r1 = deHunspell.getRoots(w1);
            List<String> r2 = deHunspell.getRoots(w2);
            for (String a : r1) {
                if (!a.isEmpty() && Character.isLowerCase(a.charAt(0)) && r2.contains(a)) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    /**
     * Purely morphological check: converts a German 3rd-person singular verb ("macht", "spielt", "ist", "hat")
     * into its 2nd-person singular counterpart ("machst", "spielst", "bist", "hast") using Hunspell roots
     * and adjective/participle filtering ("w + em").
     */
    private Optional<String> to2ndPersonSingular(String wLow) {
        if (wLow.equals("seit")) return Optional.empty();
        String irr = IRREGULAR_3SG_TO_2SG.get(wLow);
        if (irr != null) return Optional.of(irr);
        if (wLow.length() < 4 || !wLow.endsWith("t")) return Optional.empty();
        if (wLow.endsWith("st") || wLow.endsWith("ßt") || wLow.endsWith("zt") || wLow.endsWith("xt")) {
            return Optional.empty();
        }
        // Reject all declinable adjectives ("gut", "echt", "nett", "kalt") & transitive past participles ("bestellt", "verwirrt")
        if (deHunspell.spell(wLow + "em")) {
            return Optional.empty();
        }
        String stem = wLow.substring(0, wLow.length() - 1);
        String cand2sg = stem + "st";
        if (!deHunspell.spell(cand2sg)) return Optional.empty();
        if (!hasSharedLowercaseRoot(wLow, cand2sg)) return Optional.empty();
        if (bestWordOrRootRank(cand2sg) >= 50_000) return Optional.empty();
        return Optional.of(cand2sg);
    }

    private Optional<String> to1stPersonPlural(String wLow) {
        String irr = IRREGULAR_WIR_TO_1PL.get(wLow);
        if (irr != null) return Optional.of(irr);
        if (wLow.length() < 4 || !wLow.endsWith("t")) return Optional.empty();
        if (to2ndPersonSingular(wLow).isEmpty()) return Optional.empty();
        try {
            for (String root : deHunspell.getRoots(wLow)) {
                if (!root.isEmpty() && Character.isLowerCase(root.charAt(0))
                        && (root.endsWith("en") || root.endsWith("eln") || root.endsWith("ern"))
                        && deHunspell.spell(root) && bestWordOrRootRank(root) < 50_000) {
                    return Optional.of(root);
                }
            }
        } catch (Exception ignored) {}
        return Optional.empty();
    }

    private boolean isStrictLocationNoun(String lower) {
        if (lower == null || lower.length() < 3) return false;
        if (deHunspell.spell(lower) || deHunspell.spell(lower + "em")) return false;
        String cap = capitalize(lower);
        return deHunspell.spell(cap) && hasUppercaseNounRoot(cap);
    }

    private boolean isParticipleLikeVerb(String wLow) {
        if (wLow.endsWith("iert")) return true;
        for (String p : INSEPARABLE_VERB_PREFIXES) {
            if (wLow.startsWith(p) && wLow.length() >= p.length() + 3) return true;
        }
        return false;
    }

    private boolean hasAuxInSameClause(List<TextTokenizer.Token> tokens, int idx, String text, Set<String> auxSet) {
        for (int k = idx - 1; k >= 0; k--) {
            if (!isPureWhitespaceGap(text, tokens.get(k).end(), tokens.get(k + 1).start())) break;
            if (auxSet.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) return true;
        }
        for (int k = idx + 1; k < tokens.size(); k++) {
            if (!isPureWhitespaceGap(text, tokens.get(k - 1).end(), tokens.get(k).start())) break;
            if (auxSet.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) return true;
        }
        return false;
    }

    /**
     * Rule-based contextual checker for individually valid words that are wrong in context
     * (homophones, verb congruence, and high-precision confusable pairs with kid-friendly rule hints).
     */
    private Optional<ContextFix> tryContextualWordFix(List<TextTokenizer.Token> tokens, int i, String text) {
        if (deHunspell == null) return Optional.empty();
        TextTokenizer.Token tok = tokens.get(i);
        String w = tok.text();
        String wLow = w.toLowerCase(Locale.GERMAN);
        if (isEnglishWordInEnglishContext(tokens, i, text)) return Optional.empty();

        boolean hasPrev = hasAdjPrev(tokens, i, text);
        boolean hasNext = hasAdjNext(tokens, i, text);
        String prevLow = hasPrev ? tokens.get(i - 1).text().toLowerCase(Locale.GERMAN) : null;
        String nextLow = hasNext ? tokens.get(i + 1).text().toLowerCase(Locale.GERMAN) : null;
        String prev2Low = hasPrev ? prevLower(tokens, i - 1, text) : null;
        String prev3Low = (prev2Low != null) ? prevLower(tokens, i - 2, text) : null;
        String prev4Low = (prev3Low != null) ? prevLower(tokens, i - 3, text) : null;
        String next2Low = hasNext ? nextLower(tokens, i + 1, text) : null;
        String next3Low = (next2Low != null) ? nextLower(tokens, i + 2, text) : null;

        // --- 0. "meine/maine sahen" -> "Sachen" ---
        if (wLow.equals("sahen") && hasPrev) {
            String prevTok = tokens.get(i - 1).text();
            boolean possPrev = POSSESSIVE_PL_FOR_SACHEN.contains(prevLow)
                || POSSESSIVE_PL_COMMON_TYPOS.contains(prevLow);
            if (!possPrev && !isCorrectInDictionaries(prevTok, prevLow) && !allowlist.contains(prevLow)) {
                List<Suggestion> prevSugs = suggest(prevTok);
                if (!prevSugs.isEmpty()
                        && POSSESSIVE_PL_FOR_SACHEN.contains(prevSugs.get(0).word().toLowerCase(Locale.GERMAN))) {
                    possPrev = true;
                }
            }
            boolean ichMeine = "ich".equals(prev2Low);
            boolean pronounSubjectSahenAus = false;
            if (prev2Low == null && nextLow != null) {
                boolean followedByAus = "aus".equals(nextLow) || "aus".equals(next2Low) || "aus".equals(next3Low);
                boolean nextIsVerb = "sind".equals(nextLow) || "waren".equals(nextLow) || "wurden".equals(nextLow)
                    || "haben".equals(nextLow) || "hatten".equals(nextLow) || isLikelyClauseVerb(nextLow);
                boolean nextIsNoun = !deHunspell.spell(nextLow) && deHunspell.spell(capitalize(nextLow))
                    && hasUppercaseNounRoot(capitalize(nextLow));
                boolean nextIsAdjOrComp = !nextIsVerb && !nextIsNoun
                    && (VIEL_COMPARATIVES.contains(nextLow)
                        || deHunspell.spell(nextLow + "em")
                        || "cool".equals(nextLow) || "super".equals(nextLow) || "mega".equals(nextLow)
                        || "gut".equals(nextLow) || "echt".equals(nextLow) || "sehr".equals(nextLow)
                        || "voll".equals(nextLow) || "viel".equals(nextLow) || "ganz".equals(nextLow) || "so".equals(nextLow));
                if (followedByAus || nextIsAdjOrComp) {
                    pronounSubjectSahenAus = true;
                }
            }
            if (possPrev && !ichMeine && !pronounSubjectSahenAus) {
                return Optional.of(new ContextFix("Sachen", "sahen_sachen", "Sachen (mit ch)"));
            }
        }

        // --- 1. "seit" <-> "seid" ---
        if (wLow.equals("seit")) {
            // Rule 1: "<W-word> seit ihr" -> "seid"
            if (prevLow != null && "ihr".equals(nextLow) && W_QUESTION_WORDS.contains(prevLow)) {
                return Optional.of(new ContextFix("seid", "seid_seit", "von „sein“"));
            }
            // Rule 2: clause-initial "seit ihr" without a later finite 2nd-pl verb or "seid"
            if ("ihr".equals(nextLow) && (!hasPrev || CLAUSE_OPENERS.contains(prevLow))) {
                boolean hasLaterFinite2Pl = false;
                for (int k = i + 2; k < tokens.size(); k++) {
                    if (hasClauseBoundaryBetween(text, tokens.get(k - 1).end(), tokens.get(k).start())) break;
                    String tLow = tokens.get(k).text().toLowerCase(Locale.GERMAN);
                    if (FINITE_2PL_VERBS.contains(tLow)
                            || (tLow.endsWith("t") && to2ndPersonSingular(tLow).isPresent())
                            || (tLow.endsWith("t") && isInflectedAllowlistVerb(tLow))) {
                        hasLaterFinite2Pl = true;
                        break;
                    }
                }
                if (!hasLaterFinite2Pl) {
                    return Optional.of(new ContextFix("seid", "seid_seit", "von „sein“"));
                }
            }
            // Rule 3: "ihr seit" (only when "ihr" is subject, not dative singular after a finite verb)
            if ("ihr".equals(prevLow) && !isTemporalFollowerAfterSeitSeid(tokens, i, text)) {
                if (prev2Low == null || CLAUSE_OPENERS.contains(prev2Low) || W_QUESTION_WORDS.contains(prev2Low)) {
                    return Optional.of(new ContextFix("seid", "seid_seit", "von „sein“"));
                }
            }
            // Rule 4: safe imperatives ("seit leise", "bitte seit nett", "leute seit vorsichtig")
            if ((!hasPrev || SEID_IMPERATIVE_LEADERS.contains(prevLow))
                    && nextLow != null && SEID_IMPERATIVE_ADJS.contains(nextLow)) {
                return Optional.of(new ContextFix("seid", "seid_seit", "von „sein“"));
            }
        }

        if (wLow.equals("seid")) {
            // Master guard: never rewrite "ihr seid ..." or "seid ihr ..."
            if (!"ihr".equals(prevLow) && !"ihr".equals(nextLow)) {
                // Protect 2.Pl. imperatives ("Seid 5 Minuten bitte leise!", "Kinder seid heute mal nett!", "Seid es euch wert!")
                boolean atImperativePos = !hasPrev || SEID_IMPERATIVE_LEADERS.contains(prevLow)
                    || (prev2Low == null && prevLow != null
                        && Character.isUpperCase(tokens.get(i - 1).text().charAt(0))
                        && deHunspell.spell(capitalize(prevLow)) && hasUppercaseNounRoot(capitalize(prevLow)));
                boolean imperativeClause = false;
                if (atImperativePos) {
                    if (isFollowedByExclamationInClause(text, tok.end())) {
                        imperativeClause = true;
                    } else {
                        for (int k = i + 1; k < tokens.size(); k++) {
                            if (hasClauseBoundaryBetween(text, tokens.get(k - 1).end(), tokens.get(k).start())) break;
                            if (SEID_IMPERATIVE_MARKERS.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) {
                                imperativeClause = true;
                                break;
                            }
                        }
                    }
                }
                if (!imperativeClause) {
                    if (isTemporalFollowerAfterSeitSeid(tokens, i, text)) {
                        return Optional.of(new ContextFix("seit", "seid_seit", "bei Zeit"));
                    }
                    if (nextLow != null && SEIT_SUBJECT_PRONOUNS.contains(nextLow)) {
                        return Optional.of(new ContextFix("seit", "seid_seit", "bei Zeit"));
                    }
                    // Non-initial "seid heute" / "seid morgen" (protects imperative "Seid heute pünktlich!")
                    if (("heute".equals(nextLow) || "morgen".equals(nextLow))
                            && hasPrev && !prevLow.equals("bitte") && !CLAUSE_OPENERS.contains(prevLow)) {
                        return Optional.of(new ContextFix("seit", "seid_seit", "bei Zeit"));
                    }
                }
            }
        }

        // --- 2. "du" + Verb congruence ---
        // Case A: "du <w>" (e.g. "du macht" -> "machst", "du ist" -> "bist", "du bis" -> "bist")
        if ("du".equals(prevLow) && Character.isLowerCase(w.charAt(0))) {
            boolean prev2Is2Sg = prev2Low != null && isLikely2sgVerb(prev2Low);
            boolean quotedSpeech = nextLow != null && QUOTED_SPEECH_VERBS.contains(nextLow);
            boolean greetingVocative = prev2Low != null && DU_GREETING_LEADERS.contains(prev2Low)
                && ("ist".equals(wLow) || "war".equals(wLow) || "gibt".equals(wLow)
                    || "hat".equals(wLow) || "geht".equals(wLow) || "kommt".equals(wLow));
            if (!prev2Is2Sg && !quotedSpeech && !greetingVocative) {
                if (wLow.equals("bis")) {
                    if (nextLow != null && !BIS_PREPOSITION_FOLLOWERS.contains(nextLow)) {
                        return Optional.of(new ContextFix("bist", "du_verb", "du → -st"));
                    }
                } else {
                    Optional<String> fixed = to2ndPersonSingular(wLow);
                    if (fixed.isPresent() && (!isParticipleLikeVerb(wLow) || !hasAuxInSameClause(tokens, i, text, AUXILIARY_2SG_OR_INF))) {
                        return Optional.of(new ContextFix(fixed.get(), "du_verb", "du → -st"));
                    }
                }
            }
        }

        // Case B: "<w> du" (e.g. "macht du" -> "machst", "hat du" -> "hast", "wo bis du" -> "bist", "was spiel du" -> "spielst")
        if ("du".equals(nextLow) && !wLow.equals("stimmt")) {
            boolean allowedCap = !Character.isUpperCase(w.charAt(0)) || !hasPrev;
            boolean left3Sg = prevLow != null && THIRD_SG_SUBJECTS.contains(prevLow);
            boolean right2Sg = next2Low != null && isLikely2sgVerb(next2Low);
            boolean hatAfterParticiple = "hat".equals(wLow) && isPastParticipleForm(prevLow);
            boolean istAfterEAdj = "ist".equals(wLow) && isInflectedEAdjective(prevLow);
            boolean wasIstDu = "ist".equals(wLow) && "was".equals(prevLow);
            boolean splitBist = "ist".equals(wLow) && ("b".equals(prevLow) || isPrecededBySingleLetter(text, tok, 'b'));
            boolean ellipticalDuTag = next2Low != null && DU_ELLIPTICAL_TAG_FOLLOWERS.contains(next2Low)
                && prevLow != null && !W_QUESTION_WORDS.contains(prevLow) && !CLAUSE_OPENERS.contains(prevLow)
                && hasEarlier3SgSubjectInClause(tokens, i, text);
            boolean imperativeAfterDu = next2Low != null
                && Set.of("hilf", "komm", "mach", "geh", "sag", "gib", "nimm", "bleib", "lauf",
                    "schau", "guck", "pass", "warte", "hör", "hol", "bring", "lass", "sieh", "ruf").contains(next2Low)
                && prevLow != null && !W_QUESTION_WORDS.contains(prevLow) && !CLAUSE_OPENERS.contains(prevLow)
                && hasEarlier3SgSubjectInClause(tokens, i, text);
            boolean alternativeDuOder = "oder".equals(next2Low)
                && ((next3Low != null && (NOM_PRONOUNS.contains(next3Low) || Character.isUpperCase(tokens.get(i + 3).text().charAt(0))))
                    || "wer".equals(prevLow)
                    || hasEarlier3SgSubjectInClause(tokens, i, text));
            if (allowedCap && !left3Sg && !right2Sg && !hatAfterParticiple && !istAfterEAdj
                    && !wasIstDu && !splitBist && !ellipticalDuTag && !imperativeAfterDu && !alternativeDuOder) {
                if (wLow.equals("bis")) {
                    if (prevLow != null && W_QUESTION_WORDS.contains(prevLow)) {
                        return Optional.of(new ContextFix("bist", "du_verb", "du → -st"));
                    }
                } else {
                    Optional<String> fixed = to2ndPersonSingular(wLow);
                    if (fixed.isPresent()) {
                        return Optional.of(new ContextFix(fixed.get(), "du_verb", "du → -st"));
                    }
                    // Bare verb stem only after W-question word ("was spiel du" -> "spielst", protects imperative "Mach du das!")
                    if (prevLow != null && W_QUESTION_WORDS.contains(prevLow) && Character.isLowerCase(w.charAt(0))
                            && wLow.length() >= 3 && !isLikely2sgVerb(wLow)
                            && !wLow.endsWith("s") && !wLow.endsWith("ß") && !wLow.endsWith("z") && !wLow.endsWith("x")
                            && !deHunspell.spell(wLow + "em") && deHunspell.spell(wLow + "en")) {
                        String cand = (wLow.endsWith("t") || wLow.endsWith("d")) ? (wLow + "est") : (wLow + "st");
                        if (deHunspell.spell(cand) && hasSharedLowercaseRoot(wLow + "en", cand)) {
                            return Optional.of(new ContextFix(cand, "du_verb", "du → -st"));
                        }
                    }
                }
            }
        }

        // --- 3. "wir" + Verb (-en) ---
        if ("wir".equals(prevLow) && Character.isLowerCase(w.charAt(0))
                && (prev2Low == null || CLAUSE_OPENERS.contains(prev2Low))
                && !("ist".equals(wLow) && hasDativeExperiencerAfter(tokens, i, text))) {
            Optional<String> fixed = to1stPersonPlural(wLow);
            if (fixed.isPresent() && (!isParticipleLikeVerb(wLow) || !hasAuxInSameClause(tokens, i, text, AUXILIARY_CLAUSE_ALL))) {
                return Optional.of(new ContextFix(fixed.get(), "wir_verb", "wir → -en"));
            }
        }

        // --- 3b. 2nd-person plural vowel-change ("ihr hilft" -> "helft", "kommt her und hilft mir" -> "helft") ---
        String ihrPlural = VOWEL_CHANGE_3SG_TO_2PL.get(wLow);
        if (ihrPlural != null && Character.isLowerCase(w.charAt(0))) {
            // Direct subject "ihr <3sg>" (protects dative "er hilft ihr", "Ihr hilft das", "Ihr fällt bestimmt ...", "Aber ihr gibt er ...")
            if ("ihr".equals(prevLow) && (prev2Low == null || CLAUSE_OPENERS.contains(prev2Low) || W_QUESTION_WORDS.contains(prev2Low))) {
                boolean dativeIhrVorfeld = nextLow != null
                    && (IHR_UNAMBIGUOUS_NOM_SUBJECTS.contains(nextLow)
                        || (IHR_DATIVE_COMPATIBLE_VERBS.contains(wLow) && IHR_DATIVE_SUBJECT_FOLLOWERS.contains(nextLow)));
                if (!dativeIhrVorfeld) {
                    return Optional.of(new ContextFix(ihrPlural, "ihr_verb", "ihr → Plural"));
                }
            }
            // Coordinated 2pl imperative: "[hey/leute/bitte] kommt ... und hilft" (protects "er/tim/wer kommt und hilft", "Kommt Alex her und hilft?", "Kommt da jemand vorbei und hilft?")
            if ("und".equals(prevLow)) {
                int clauseStart = i - 1;
                while (clauseStart > 0 && hasAdjPrev(tokens, clauseStart, text)) {
                    clauseStart--;
                }
                int impIdx = clauseStart;
                int skippedLeaders = 0;
                while (impIdx < i - 1 && skippedLeaders < 2
                        && IMPERATIVE_2PL_LEADERS.contains(tokens.get(impIdx).text().toLowerCase(Locale.GERMAN))) {
                    impIdx++;
                    skippedLeaders++;
                }
                int gapToUnd = (i - 1) - impIdx;
                if (gapToUnd >= 1 && gapToUnd <= 5
                        && IMPERATIVE_2PL_VERBS.contains(tokens.get(impIdx).text().toLowerCase(Locale.GERMAN))) {
                    boolean inverted3SgSubject = false;
                    if (impIdx + 1 < i - 1) {
                        String afterImp = tokens.get(impIdx + 1).text();
                        String afterImpLow = afterImp.toLowerCase(Locale.GERMAN);
                        if (Character.isUpperCase(afterImp.charAt(0)) || IMPERATIVE_INVERSION_SUBJECTS.contains(afterImpLow)) {
                            inverted3SgSubject = true;
                        } else if (("da".equals(afterImpLow) || "hier".equals(afterImpLow) || "gleich".equals(afterImpLow)
                                || "mal".equals(afterImpLow) || "noch".equals(afterImpLow) || "bald".equals(afterImpLow))
                                && impIdx + 2 < i - 1) {
                            String after2 = tokens.get(impIdx + 2).text();
                            String after2Low = after2.toLowerCase(Locale.GERMAN);
                            if (Character.isUpperCase(after2.charAt(0)) || IMPERATIVE_INVERSION_SUBJECTS.contains(after2Low)) {
                                inverted3SgSubject = true;
                            }
                        }
                    }
                    if (!inverted3SgSubject) {
                        return Optional.of(new ContextFix(ihrPlural, "ihr_verb", "ihr → Plural"));
                    }
                }
            }
        }

        // --- 4. "tot" <-> "Tod" ---
        if (wLow.equals("tod")) {
            boolean afterCopula = prevLow != null && COPULA_VERBS.contains(prevLow);
            boolean afterCopulaAndParticle = prevLow != null && TOT_DEGREE_PARTICLES.contains(prevLow)
                && prev2Low != null && COPULA_VERBS.contains(prev2Low);
            boolean afterDirectMod = prevLow != null && TOT_DIRECT_MODIFIERS.contains(prevLow)
                && (prev2Low == null || !COMPOUND_DETERMINERS_PREPS.contains(prev2Low));
            boolean afterActionPron = prevLow != null && TOT_ACC_PRONOUNS.contains(prevLow)
                && prev2Low != null && TOT_ACTION_VERBS.contains(prev2Low);
            if (afterCopula || afterCopulaAndParticle || afterDirectMod || afterActionPron) {
                return Optional.of(new ContextFix("tot", "tot_tod", "Wie? (tote)"));
            }
        }
        if (wLow.equals("tot")) {
            boolean beforeTotParticiple = nextLow != null
                && (nextLow.startsWith("geglaubt") || nextLow.startsWith("gesagt")
                    || nextLow.startsWith("geschwiegen") || nextLow.startsWith("geschrieben"));
            boolean afterPoss = prevLow != null && TOD_POSS_DETS.contains(prevLow);
            boolean afterNachVorDem = "dem".equals(prevLow) && ("nach".equals(prev2Low) || "vor".equals(prev2Low))
                && (nextLow == null || !TOT_VERB_FOLLOWERS.contains(nextLow));
            if (!beforeTotParticiple && (afterPoss || afterNachVorDem)) {
                return Optional.of(new ContextFix("Tod", "tot_tod", "der Tod"));
            }
        }

        // --- 5. "wieder" <-> "wider" ---
        if (wLow.equals("wider")) {
            boolean idiomFollower = nextLow != null && WIDER_IDIOM_FOLLOWERS.contains(nextLow);
            boolean idiomArtFollower = nextLow != null && WIDER_IDIOM_DETS.contains(nextLow)
                && next2Low != null && WIDER_IDIOM_FOLLOWERS.contains(next2Low);
            boolean fuerUndWider = ("und".equals(prevLow) && "für".equals(prev2Low))
                || (("ein".equals(prevLow) || "das".equals(prevLow)) && "und".equals(prev2Low) && "für".equals(prev3Low));
            boolean separableWiderVerb = false;
            for (int k = Math.max(0, i - 8); k < i; k++) {
                String p = tokens.get(k).text().toLowerCase(Locale.GERMAN);
                if (p.startsWith("spiegel") || p.startsWith("hall") || p.startsWith("kling")
                        || p.startsWith("klang") || p.startsWith("schall") || p.startsWith("strahl")) {
                    separableWiderVerb = true;
                    break;
                }
            }
            if (!idiomFollower && !idiomArtFollower && !fuerUndWider && !separableWiderVerb) {
                return Optional.of(new ContextFix("wieder", "wieder_wider", "noch mal (ie)"));
            }
        }

        // --- 6. "viel" <-> "fiel" ---
        if (wLow.equals("fiel")) {
            boolean prevMod = prevLow != null && VIEL_PREV_MODIFIERS.contains(prevLow)
                && !(("wie".equals(prevLow) || "so".equals(prevLow))
                    && nextLow != null && FIEL_SUBJ_FOLLOWERS.contains(nextLow));
            boolean nextComp = nextLow != null && VIEL_COMPARATIVES.contains(nextLow)
                && !"aus".equals(next2Low) && !"als".equals(next2Low);
            boolean validVielZu = "zu".equals(nextLow) && next2Low != null
                && !"boden".equals(next2Low)
                && !"und".equals(next2Low) && !"oder".equals(next2Low) && !"aber".equals(next2Low)
                && !SUBORDINATING_CONJUNCTIONS.contains(next2Low)
                && (deHunspell.spell(next2Low + "em")
                    || "viel".equals(next2Low) || "wenig".equals(next2Low) || "oft".equals(next2Low)
                    || "sehr".equals(next2Low) || "hoch".equals(next2Low) || "teuer".equals(next2Low)
                    || "dunkel".equals(next2Low) || "übel".equals(next2Low) || "leise".equals(next2Low)
                    || "müde".equals(next2Low) || "böse".equals(next2Low) || "voll".equals(next2Low)
                    || "leer".equals(next2Low) || "knapp".equals(next2Low) || "weit".equals(next2Low)
                    || "nah".equals(next2Low) || "nahe".equals(next2Low));
            boolean afterPrepNoun = prevLow != null && isLikelyListNoun(prevLow)
                && ((prev2Low != null && (DEN_PREPS.contains(prev2Low) || CONTRACTED_ART_PREPS.contains(prev2Low)
                        || "vom".equals(prev2Low) || "am".equals(prev2Low)))
                    || (prev3Low != null && DEN_PREPS.contains(prev3Low)));
            boolean nextNoun = nextLow != null && VIEL_FOLLOW_NOUNS.contains(nextLow)
                && (!"zu".equals(nextLow) || validVielZu)
                && !afterPrepNoun;
            if (prevMod || nextComp || nextNoun) {
                return Optional.of(new ContextFix("viel", "viel_fiel", "Menge (v)"));
            }
        }
        if (wLow.equals("viel") && prevLow != null && FIEL_SUBJECTS.contains(prevLow)
                && !(prev2Low != null && isLikelyClauseVerb(prev2Low))) {
            boolean directDir = nextLow != null && FIEL_DIRECT_DIRS.contains(nextLow);
            boolean insWasser = "ins".equals(nextLow) && "wasser".equals(next2Low);
            boolean inDieLava = "in".equals(nextLow) && "die".equals(next2Low) && "lava".equals(next3Low);
            boolean vomTarget = "vom".equals(nextLow) && next2Low != null && FIEL_VOM_TARGETS.contains(next2Low);
            boolean aufDenBoden = "auf".equals(nextLow) && "den".equals(next2Low) && "boden".equals(next3Low);
            if (directDir || insWasser || inDieLava || vomTarget || aufDenBoden) {
                return Optional.of(new ContextFix("fiel", "viel_fiel", "von „fallen“"));
            }
        }

        // --- 7. "war" <-> "wahr" ---
        if (wLow.equals("wahr")) {
            boolean copulaFollows = nextLow != null && WAHR_COPULA_GUARD.contains(nextLow);
            boolean wieWahrExcl = "wie".equals(prevLow) && !hasNext;
            boolean separableWahrnehmen = false;
            for (int k = i - 1; k >= Math.max(0, i - 8); k--) {
                if (hasClauseBoundaryBetween(text, tokens.get(k).end(), tokens.get(k + 1).start())) break;
                if (WAHRNEHMEN_FORMS.contains(tokens.get(k).text().toLowerCase(Locale.GERMAN))) {
                    separableWahrnehmen = true;
                    break;
                }
            }
            if (!copulaFollows && !wieWahrExcl && !separableWahrnehmen) {
                boolean afterSubjOrQ = prevLow != null && WAHR_TO_WAR_PREV.contains(prevLow);
                boolean dasWahrMore = "das".equals(prevLow) && hasNext;
                boolean initWahrSubj = !hasPrev && nextLow != null && WAHR_INIT_FOLLOWERS.contains(nextLow);
                if (afterSubjOrQ || dasWahrMore || initWahrSubj) {
                    return Optional.of(new ContextFix("war", "war_wahr", "von „sein“"));
                }
            }
        }
        if (wLow.equals("war")) {
            if ("nicht".equals(prevLow) && "sein".equals(nextLow)) {
                return Optional.of(new ContextFix("wahr", "war_wahr", "Wahrheit (h)"));
            }
            if (!hasNext) {
                boolean dasEsIst = "ist".equals(prevLow) && ("das".equals(prev2Low) || "es".equals(prev2Low));
                boolean dasEsIstMod = prevLow != null && ("nicht".equals(prevLow) || "echt".equals(prevLow) || "wirklich".equals(prevLow) || "doch".equals(prevLow))
                    && "ist".equals(prev2Low) && ("das".equals(prev3Low) || "es".equals(prev3Low));
                boolean dasEsIstGarNicht = "nicht".equals(prevLow) && "gar".equals(prev2Low)
                    && "ist".equals(prev3Low) && ("das".equals(prev4Low) || "es".equals(prev4Low));
                boolean istDasEs = ("das".equals(prevLow) || "es".equals(prevLow)) && "ist".equals(prev2Low);
                boolean istDasEsMod = prevLow != null && ("nicht".equals(prevLow) || "echt".equals(prevLow) || "wirklich".equals(prevLow))
                    && ("das".equals(prev2Low) || "es".equals(prev2Low)) && "ist".equals(prev3Low);
                if (dasEsIst || dasEsIstMod || dasEsIstGarNicht || istDasEs || istDasEsMod) {
                    return Optional.of(new ContextFix("wahr", "war_wahr", "Wahrheit (h)"));
                }
            }
        }

        // --- 8. "mehr" <-> "Meer" ---
        if (wLow.equals("mehr")) {
            boolean afterContracted = prevLow != null && MEER_CONTRACTED_PREPS.contains(prevLow);
            boolean afterPrepArt = ("dem".equals(prevLow) || "das".equals(prevLow))
                && prev2Low != null && MEER_TWO_WORD_PREPS.contains(prev2Low);
            if (afterContracted || afterPrepArt) {
                return Optional.of(new ContextFix("Meer", "mehr_meer", "Wasser (ee)"));
            }
        }
        if (wLow.equals("meer")) {
            boolean explicitCapMeer = Character.isUpperCase(w.charAt(0));
            boolean afterNoch = "noch".equals(prevLow);
            boolean beforeAls = "als".equals(nextLow);
            boolean afterOtherTrigger = prevLow != null && !afterNoch && MEHR_PREV_TRIGGERS.contains(prevLow);
            if (afterOtherTrigger || (!explicitCapMeer && (afterNoch || beforeAls))) {
                return Optional.of(new ContextFix("mehr", "mehr_meer", "Menge (h)"));
            }
        }

        // --- 9. "man" <-> "Mann" ---
        if (wLow.equals("mann") && hasNext && !"ist".equals(nextLow) && !"war".equals(nextLow) && !"hat".equals(nextLow)) {
            boolean afterSubord = prevLow != null && MAN_SUBORD_CONJS.contains(prevLow);
            boolean afterInvVerb = prevLow != null && MAN_INVERTED_VERBS.contains(prevLow);
            boolean exclQuestion = !hasPrev && next2Low != null
                && ("ich".equals(next2Low) || "du".equals(next2Low) || "wir".equals(next2Low) || "ihr".equals(next2Low)
                    || ("muss".equals(nextLow) && ("der".equals(next2Low) || "die".equals(next2Low) || "das".equals(next2Low))));
            boolean initOrConjModal = (!hasPrev || CLAUSE_OPENERS.contains(prevLow))
                && nextLow != null && MAN_MODALS.contains(nextLow) && !exclQuestion;
            if (afterSubord || afterInvVerb || initOrConjModal) {
                return Optional.of(new ContextFix("man", "man_mann", "allgemein (n)"));
            }
        }
        if (wLow.equals("man") && prevLow != null && MANN_PREV_DETS.contains(prevLow)) {
            boolean finiteVerbFollows = nextLow != null
                && (MAN_MODALS.contains(nextLow) || IRREGULAR_3SG_TO_2SG.containsKey(nextLow) || to2ndPersonSingular(nextLow).isPresent());
            boolean einOrSeinClauseBreak = finiteVerbFollows
                && ("sein".equals(prevLow) || ("ein".equals(prevLow) && prev2Low != null));
            boolean sentenceInitAlterMan = "alter".equals(prevLow) && prev2Low == null;
            if (!einOrSeinClauseBreak && !sentenceInitAlterMan) {
                return Optional.of(new ContextFix("Mann", "man_mann", "der Mann (nn)"));
            }
        }

        // --- 10. "den" <-> "denn" ---
        if (wLow.equals("denn")) {
            boolean separablePrefixBeforeDennClause = prevLow != null && DENN_SEPARABLE_PREFIXES.contains(prevLow)
                && nextLow != null && DENN_CLAUSE_SUBJECTS.contains(nextLow);
            boolean afterPrep = prevLow != null && DEN_PREPS.contains(prevLow);
            boolean afterNonInitAuf = "auf".equals(prevLow) && prev2Low != null;
            if (!separablePrefixBeforeDennClause && (afterPrep || afterNonInitAuf)) {
                return Optional.of(new ContextFix("den", "den_denn", "Artikel (n)"));
            }
        }
        if (wLow.equals("den")) {
            boolean commaBeforeWas = i >= 2
                && text.substring(tokens.get(i - 2).end(), tokens.get(i - 1).start()).indexOf(',') >= 0;
            boolean indirectWasDenObj = "was".equals(prevLow) && hasNext
                && (hasIndirectQuestionMatrixVerbBefore(tokens, i - 1, text) || commaBeforeWas);
            boolean wQuestion = prevLow != null && DENN_W_WORDS.contains(prevLow)
                && (!hasNext || DENN_Q_FOLLOWERS.contains(nextLow))
                && !indirectWasDenObj;
            boolean wasIstWarDas = !hasNext && "das".equals(prevLow)
                && ("ist".equals(prev2Low) || "war".equals(prev2Low)) && "was".equals(prev3Low);
            boolean wasVerbDu = !hasNext && "du".equals(prevLow)
                && prev2Low != null && DENN_WAS_DU_VERBS.contains(prev2Low) && "was".equals(prev3Low);
            boolean wVerbSubj = !hasNext && ("du".equals(prevLow) || "ihr".equals(prevLow))
                && prev2Low != null && DENN_W_SUBJ_VERBS.contains(prev2Low)
                && prev3Low != null && DENN_W_SUBJ_W.contains(prev3Low);
            if (wQuestion || wasIstWarDas || wasVerbDu || wVerbSubj) {
                return Optional.of(new ContextFix("denn", "den_denn", "Frage / Grund"));
            }
        }

        // --- 11. "wen" <-> "wenn" ---
        if (wLow.equals("wenn")) {
            boolean nomFollows = nextLow != null && NOM_PRONOUNS.contains(nextLow);
            boolean separableDurchWenn = "durch".equals(prevLow) && nextLow != null
                && (NOM_PRONOUNS.contains(nextLow) || "alle".equals(nextLow) || "jemand".equals(nextLow)
                    || "niemand".equals(nextLow) || "keiner".equals(nextLow) || "jeder".equals(nextLow)
                    || "das".equals(nextLow) || "die".equals(nextLow) || "der".equals(nextLow));
            boolean afterPrep = !nomFollows && !separableDurchWenn && prevLow != null && WEN_PREPS.contains(prevLow);
            boolean afterOhne = !nomFollows && "ohne".equals(prevLow) && !("und".equals(nextLow) && "aber".equals(next2Low));
            boolean beforeFinite = nextLow != null && WEN_FINITE_VERBS.contains(nextLow)
                && ((next2Low != null && WEN_AFTER_VERB_SUBJECTS.contains(next2Low))
                    || (!hasPrev && text.indexOf('?', tok.end()) >= 0));
            if (afterPrep || afterOhne || beforeFinite) {
                return Optional.of(new ContextFix("wen", "wen_wenn", "wen? (Person)"));
            }
        }
        if (wLow.equals("wen")
                && (!hasPrev || WENN_LEADERS.contains(prevLow))
                && nextLow != null && NOM_PRONOUNS.contains(nextLow)
                && !hasIndirectQuestionMatrixVerbBefore(tokens, i, text)
                && !hasTopicalizedIndirectMatrixAfter(tokens, i, text)
                && !hasDativeOwnershipVerbAfter(tokens, i, text)) {
            return Optional.of(new ContextFix("wenn", "wen_wenn", "falls (nn)"));
        }

        // --- 12. "im" <-> "ihm" & "in" <-> "ihn" ---
        if (wLow.equals("im")) {
            boolean afterStrictPrep = prevLow != null && IHM_STRICT_PREPS.contains(prevLow);
            boolean afterGuardedPrep = prevLow != null && IHM_GUARDED_PREPS.contains(prevLow)
                && (!hasNext || IHM_IHN_SAFE_FOLLOWERS.contains(nextLow));
            boolean afterDatVerb = prevLow != null && IHM_DATIVE_VERBS.contains(prevLow)
                && (!hasNext || IHM_IHN_SAFE_FOLLOWERS.contains(nextLow));
            if (afterStrictPrep || afterGuardedPrep || afterDatVerb) {
                return Optional.of(new ContextFix("ihm", "im_ihm", "Person (h)"));
            }
        }
        if (wLow.equals("ihm")) {
            boolean beforeFixedLoc = nextLow != null && IM_FIXED_LOCATIONS.contains(nextLow)
                && (prevLow == null || !IHM_DATIVE_VERBS.contains(prevLow));
            boolean initYesNoQuestion = prev2Low == null
                && ("ist".equals(prevLow) || "war".equals(prevLow) || "bleibt".equals(prevLow)
                    || "blieb".equals(prevLow) || "wird".equals(prevLow));
            boolean stateVerbNoun = prevLow != null && IM_STATE_VERBS.contains(prevLow)
                && !initYesNoQuestion
                && isStrictLocationNoun(nextLow);
            if (beforeFixedLoc || stateVerbNoun) {
                return Optional.of(new ContextFix("im", "im_ihm", "Ort"));
            }
        }
        if (wLow.equals("in") && !isFollowedBySlash(text, tok)
                && !(hasNext && Character.isUpperCase(tokens.get(i + 1).text().charAt(0)))
                && !(nextLow != null && ("die".equals(nextLow) || "das".equals(nextLow) || "den".equals(nextLow)
                    || "der".equals(nextLow) || "dem".equals(nextLow)))) {
            boolean afterPrep = prevLow != null && IHN_PREPS.contains(prevLow)
                && !("um".equals(prevLow) && nextLow != null
                    && (IN_ARTICLES_POSS.contains(nextLow) || IM_FIXED_LOCATIONS.contains(nextLow)
                        || "ruhe".equals(nextLow) || "minecraft".equals(nextLow)));
            boolean afterAccVerb = prevLow != null && IHN_ACC_VERBS.contains(prevLow)
                && (!hasNext || IHM_IHN_SAFE_FOLLOWERS.contains(nextLow));
            if (afterPrep || afterAccVerb) {
                return Optional.of(new ContextFix("ihn", "in_ihn", "Person (h)"));
            }
        }
        if (wLow.equals("ihn")) {
            boolean motionArt = prevLow != null && IN_MOTION_VERBS.contains(prevLow)
                && nextLow != null && IN_ARTICLES_POSS.contains(nextLow);
            boolean digitFollowedByX = isFollowedByDigitWithSuffixX(text, tok);
            boolean afterIhnDurationOrParticiple = false;
            if (i + 1 < tokens.size()) {
                String t1Low = tokens.get(i + 1).text().toLowerCase(Locale.GERMAN);
                if ("mal".equals(t1Low) || "tage".equals(t1Low) || "monate".equals(t1Low) || "jahre".equals(t1Low)
                        || isPastParticipleForm(t1Low)) {
                    afterIhnDurationOrParticiple = true;
                }
                if (i + 2 < tokens.size() && !hasClauseBoundaryBetween(text, tokens.get(i + 1).end(), tokens.get(i + 2).start())) {
                    String t2Low = tokens.get(i + 2).text().toLowerCase(Locale.GERMAN);
                    if ("später".equals(t2Low) || "früher".equals(t2Low) || "vorher".equals(t2Low)
                            || "danach".equals(t2Low) || "lang".equals(t2Low) || "zuvor".equals(t2Low)
                            || isPastParticipleForm(t2Low)) {
                        afterIhnDurationOrParticiple = true;
                    }
                }
            }
            boolean afterAccOrAux = prevLow != null && (IHN_ACC_VERBS.contains(prevLow)
                || "habe".equals(prevLow) || "hab".equals(prevLow) || "hast".equals(prevLow)
                || "hat".equals(prevLow) || "haben".equals(prevLow) || "hatte".equals(prevLow) || "hatten".equals(prevLow));
            boolean beforeDigitTime = isFollowedByDigit(text, tok, false)
                && !digitFollowedByX
                && !afterIhnDurationOrParticiple
                && !afterAccOrAux;
            boolean beforeTimeOrMc = nextLow != null
                && ("minecraft".equals(nextLow)
                    || (TIME_UNITS_DATIVE_PL.contains(nextLow) && !afterIhnDurationOrParticiple && !afterAccOrAux));
            if (motionArt || beforeDigitTime || beforeTimeOrMc) {
                return Optional.of(new ContextFix("in", "in_ihn", "Ort"));
            }
        }

        // --- 13a. "dass" <-> "das" ---
        if (wLow.equals("dass")) {
            boolean beforeV2 = nextLow != null && DASS_V2_VERBS.contains(nextLow);
            boolean afterQVerb = prevLow != null && DASS_Q_VERBS.contains(prevLow)
                && prev2Low != null && DASS_Q_WORDS.contains(prev2Low);
            boolean separableAnDass = "an".equals(prevLow) && nextLow != null && NOM_PRONOUNS.contains(nextLow);
            boolean afterPrep = prevLow != null && DASS_PREPS.contains(prevLow) && !separableAnDass;
            if (beforeV2 || afterQVerb || afterPrep) {
                return Optional.of(new ContextFix("das", "das_dass", "Artikel / dieses"));
            }
        }
        if (wLow.equals("das")) {
            boolean commaBeforePrev = i >= 2
                && text.substring(tokens.get(i - 2).end(), tokens.get(i - 1).start()).indexOf(',') >= 0;
            boolean afterAnchor = prevLow != null && DAS_TO_DASS_ANCHORS.contains(prevLow)
                && !("ohne".equals(prevLow) && commaBeforePrev)
                && nextLow != null && NOM_PRONOUNS.contains(nextLow);
            boolean tutMirLeid = "leid".equals(prevLow) && "mir".equals(prev2Low) && "tut".equals(prev3Low)
                && ("ich".equals(nextLow) || "wir".equals(nextLow));
            if (afterAnchor || tutMirLeid) {
                return Optional.of(new ContextFix("dass", "das_dass", "Verbinder (ss)"));
            }
        }

        // --- 13b. "ist" <-> "isst" ---
        if (wLow.equals("isst")) {
            boolean wasIsst = "was".equals(prevLow) && ("los".equals(nextLow) || "das".equals(nextLow) || "passiert".equals(nextLow));
            boolean wieSpaet = "spät".equals(prevLow) && "wie".equals(prev2Low) && "es".equals(nextLow);
            boolean nonEdible = (nextLow != null && ISST_NON_EDIBLE_STATES.contains(nextLow))
                || (nextLow != null && ISST_MIDDLE_ADVERBS.contains(nextLow)
                    && next2Low != null && ISST_NON_EDIBLE_STATES.contains(next2Low));
            if (wasIsst || wieSpaet || nonEdible) {
                return Optional.of(new ContextFix("ist", "ist_isst", "von „sein“"));
            }
        }
        if (wLow.equals("ist") && prevLow != null && ISST_SUBJECTS.contains(prevLow)) {
            boolean hasMidAdv = nextLow != null && ISST_MIDDLE_ADVERBS.contains(nextLow);
            String f1 = hasMidAdv ? next2Low : nextLow;
            String f2 = hasMidAdv ? next3Low : next2Low;
            int f1Idx = hasMidAdv ? i + 2 : i + 1;
            // Absentiv guard: "Er ist gerade essen" (directFood != "essen") and "Er ist Brot kaufen" (infinitive after food)
            boolean directFood = f1 != null && !"essen".equals(f1) && MC_FOOD_WORDS.contains(f1);
            boolean detFood = f1 != null && ISST_FOOD_DETS.contains(f1)
                && f2 != null && MC_FOOD_WORDS.contains(f2);
            if (directFood || detFood) {
                int foodIdx = directFood ? f1Idx : (f1Idx + 1);
                boolean absentivInfinitive = false;
                if (foodIdx < tokens.size() && hasAdjNext(tokens, foodIdx, text)) {
                    TextTokenizer.Token afterFoodTok = tokens.get(foodIdx + 1);
                    String afterFoodLow = afterFoodTok.text().toLowerCase(Locale.GERMAN);
                    if (Character.isLowerCase(afterFoodTok.text().charAt(0))
                            && !NON_VERB_EN_WORDS.contains(afterFoodLow)
                            && (afterFoodLow.endsWith("en") || afterFoodLow.endsWith("eln") || afterFoodLow.endsWith("ern"))
                            && (allowlist.contains(afterFoodLow) || isLikelyClauseVerb(afterFoodLow))) {
                        absentivInfinitive = true;
                    }
                }
                if (!absentivInfinitive) {
                    return Optional.of(new ContextFix("isst", "ist_isst", "von „essen“"));
                }
            }
        }

        return Optional.empty();
    }

    private boolean isTemporalFollowerAfterSeitSeid(List<TextTokenizer.Token> tokens, int i, String text) {
        TextTokenizer.Token tok = tokens.get(i);
        // Raw-text digit after "seid"/"seit" (TextTokenizer skips numbers, e.g. "seid 2 stunden", "seid 2024")
        if (isFollowedByDigit(text, tok, false)) {
            return true;
        }
        if (!hasAdjNext(tokens, i, text)) {
            return false;
        }
        TextTokenizer.Token nextTok = tokens.get(i + 1);
        String nextLow = nextTok.text().toLowerCase(Locale.GERMAN);
        if (SEIT_UNAMBIGUOUS_FOLLOWERS.contains(nextLow)
                || TIME_UNITS_DATIVE_PL.contains(nextLow)
                || CALENDAR_WORDS.contains(nextLow)) {
            return true;
        }
        // "seid über/fast/ca./knapp/ungefähr/rund <Zahl>" (e.g. "seid über 2 stunden", "seid ca. 5 minuten")
        if (SEIT_APPROX_MODIFIERS.contains(nextLow) && isFollowedByDigit(text, nextTok, true)) {
            return true;
        }
        // "seid ner stunde" / "seid nem tag"
        if (SEIT_COLLOQUIAL_ARTICLES.contains(nextLow) && hasAdjNext(tokens, i + 1, text)) {
            String next2Low = tokens.get(i + 2).text().toLowerCase(Locale.GERMAN);
            if (TIME_UNITS_SINGULAR.contains(next2Low)) {
                return true;
            }
        }
        if (TIME_QUANTIFIERS.contains(nextLow) && hasAdjNext(tokens, i + 1, text)) {
            String next2Low = tokens.get(i + 2).text().toLowerCase(Locale.GERMAN);
            return TIME_UNITS_DATIVE_PL.contains(next2Low);
        }
        return false;
    }

    /**
     * Rule-based joining of two individually valid German nouns mistakenly split by a space
     * ("ein baum haus" -> "Baumhaus", "auf dem spiel platz" -> "Spielplatz", "mein diamant schwert" -> "Diamantschwert").
     * Strictly filters out verb infinitives, adjectives, measure nouns, and comma-less item lists.
     */
    private Optional<String> tryJoinValidCompound(List<TextTokenizer.Token> tokens, int i, String text, Set<String> playerNames) {
        if (deHunspell == null || i + 1 >= tokens.size()) return Optional.empty();
        TextTokenizer.Token t1 = tokens.get(i);
        TextTokenizer.Token t2 = tokens.get(i + 1);
        String w1 = t1.text();
        String w2 = t2.text();
        String w1Low = w1.toLowerCase(Locale.GERMAN);
        String w2Low = w2.toLowerCase(Locale.GERMAN);
        if (w1Low.equals(w2Low)) return Optional.empty();
        if (w1Low.length() < 3 || w2Low.length() < 3 || w1Low.length() + w2Low.length() < 7) return Optional.empty();
        if (COMPOUND_BLOCKED_HEADS.contains(w1Low) || COMPOUND_BLOCKED_TAILS.contains(w2Low)) return Optional.empty();
        if (FamilyFriendlyFilter.check(w1).isPresent() || FamilyFriendlyFilter.check(w2).isPresent()) return Optional.empty();
        if (isAfterSlashCommandToken(text, t1.start())) return Optional.empty();
        if (w1Low.endsWith("e") && w1Low.length() >= 4
                && deHunspell.spell(w1Low.substring(0, w1Low.length() - 1) + "em")) {
            return Optional.empty();
        }
        if (playerNames.contains(w1Low) || playerNames.contains(w2Low)
                || nicknameMemory.contains(w1Low) || nicknameMemory.contains(w2Low)) {
            return Optional.empty();
        }
        // Two-tier context guard (compute determiner anchor early so "auf dem spiel platz" & "das nether portal" work cleanly)
        boolean hasPrev = i > 0 && isPureWhitespaceGap(text, tokens.get(i - 1).end(), t1.start());
        String prevLow = hasPrev ? tokens.get(i - 1).text().toLowerCase(Locale.GERMAN) : null;
        String prev2Low = hasPrev ? prevLower(tokens, i - 1, text) : null;
        boolean hasDeterminerAnchor = prevLow != null && COMPOUND_DETERMINERS_PREPS.contains(prevLow);
        if (!hasDeterminerAnchor && prev2Low != null
                && COMPOUND_DETERMINERS_PREPS.contains(prev2Low)
                && deHunspell.spell(prevLow) && !hasUppercaseNounRoot(capitalize(prevLow))) {
            hasDeterminerAnchor = true;
        }
        // Protect standalone locative prepositional phrases followed by a separate noun object
        // (e.g. "am spawn tinte", "auf dem server schärfe", "am eingang eimer", "in ruhe farm", "im chat bescheid")
        boolean afterLocativePrep = (prevLow != null && LOCATIVE_PREPS.contains(prevLow))
            || (prev2Low != null && LOCATIVE_PREPS.contains(prev2Low));
        if (afterLocativePrep && STANDALONE_PP_PLACE_NOUNS.contains(w1Low)) {
            return Optional.empty();
        }

        boolean hybridHead = isHybridCompoundHead(w1Low);
        if (!(hybridHead && hasDeterminerAnchor)
                && (isEnglishWordInEnglishContext(tokens, i, text) || isEnglishWordInEnglishContext(tokens, i + 1, text))) {
            return Optional.empty();
        }

        // Strict noun check on w2: must be a pure Hunspell noun, or a noun whose lowercase form is NOT a lowercase lemma
        // (allows "Platz" [root "platzen"], while blocking adverbs/particles "weg/mal/links/bitte/dank" and verbs "macht/essen/farmen")
        String w2Cap = capitalize(w2Low);
        if (!deHunspell.spell(w2Cap) || !hasUppercaseNounRoot(w2Cap)) return Optional.empty();
        if (deHunspell.spell(w2Low)) {
            boolean rareImperativeOnly = !w2Low.endsWith("en") && !w2Low.endsWith("eln") && !w2Low.endsWith("ern")
                && !wordLists.strictDisallowedColloquial.contains(w2Low)
                && to2ndPersonSingular(w2Low).isEmpty()
                && !deHunspell.getRoots(w2Low).contains(w2Low)
                && phonetics.canonicalCasing(w2Low).map(c -> Character.isUpperCase(c.charAt(0))).orElse(false);
            if (!rareImperativeOnly) return Optional.empty();
        }
        if (wordLists.strictDisallowedColloquial.contains(w2Low)) return Optional.empty();
        if (allowlist.contains(w2Low) && w2Low.endsWith("en")) return Optional.empty();
        if (deHunspell.spell(w2Low + "em")) return Optional.empty();

        // Strict noun or hybrid-MC-head check on w1 (blocks numerals "zwei", invariable prefixes "extra/mini/top", verbs "macht", measure/container nouns including "shulker")
        if (MEASURE_CONTAINER_NOUNS.contains(w1Low)) return Optional.empty();
        if (!hybridHead) {
            String w1Cap = capitalize(w1Low);
            if (!deHunspell.spell(w1Cap) || !hasUppercaseNounRoot(w1Cap)) return Optional.empty();
            if (deHunspell.spell(w1Low + "em")) return Optional.empty();
            if (deHunspell.spell(w1Low)) {
                boolean rareImperativeWithDet = hasDeterminerAnchor
                    && !w1Low.endsWith("en") && !w1Low.endsWith("eln") && !w1Low.endsWith("ern")
                    && to2ndPersonSingular(w1Low).isEmpty()
                    && !deHunspell.getRoots(w1Low).contains(w1Low);
                if (!rareImperativeWithDet) return Optional.empty();
            }
        }

        // Validate joined compound
        String direct = w1Low + w2Low;
        String joinedCap = capitalize(direct);
        if (phonetics.isBlockedSuggestion(joinedCap) || FamilyFriendlyFilter.check(joinedCap).isPresent()) {
            return Optional.empty();
        }
        boolean inAllowlist = allowlist.contains(direct);
        if (w1Low.equals("pvp") || w1Low.equals("tnt")) {
            if (!inAllowlist) return Optional.empty();
            Optional<String> canon = phonetics.canonicalCasing(direct);
            if (canon.isEmpty()) return Optional.empty();
            joinedCap = canon.get();
        }
        if (COMPOUND_RESTRICTED_HEADS.contains(w1Low)
                && !inAllowlist && phonetics.frequencyRank(joinedCap) >= 35_000) {
            return Optional.empty();
        }
        boolean validHunspellNoun = deHunspell.spell(joinedCap) && !deHunspell.spell(direct);
        boolean validHybrid = isValidHybridCompound(direct);
        boolean validHybridOrAllow = inAllowlist || validHybrid;
        if (!validHunspellNoun && !validHybridOrAllow) return Optional.empty();
        if (validHybrid && !inAllowlist
                && !(validHunspellNoun && phonetics.frequencyRank(joinedCap) < 50_000)
                && !PRODUCTIVE_COMPOUND_TAILS.contains(w2Low)) {
            return Optional.empty();
        }

        // Check time-adverb nouns & enumeration contexts BEFORE determiner anchor
        // (catches "Mit Holz Stein und Eisen", "Sand Stein Glas und Holz", "dieses Jahr Urlaub", etc.)
        if (TIME_ADVERB_NOUNS.contains(w1Low)) return Optional.empty();
        if (i + 2 < tokens.size() && isPureWhitespaceGap(text, t2.end(), tokens.get(i + 2).start())) {
            String afterLow = tokens.get(i + 2).text().toLowerCase(Locale.GERMAN);
            if (afterLow.equals("und") || afterLow.equals("oder")) return Optional.empty();
            if (i + 3 < tokens.size() && isPureWhitespaceGap(text, tokens.get(i + 2).end(), tokens.get(i + 3).start())) {
                String after2Low = tokens.get(i + 3).text().toLowerCase(Locale.GERMAN);
                if ((after2Low.equals("und") || after2Low.equals("oder")) && isLikelyListNoun(afterLow)) {
                    return Optional.empty();
                }
            }
        }

        // Protect subordinate-clause Subject + Object ("weil der Spieler Holz farmt", "wenn mein Freund Zeit hat", "ob das Haus Feuer fängt")
        if (prev2Low != null && SUBORDINATING_CONJUNCTIONS.contains(prev2Low)
                && prevLow != null && COMPOUND_DETERMINERS_PREPS.contains(prevLow)) {
            int scanEnd = Math.min(tokens.size() - 1, i + 4);
            for (int k = i + 2; k <= scanEnd; k++) {
                if (hasClauseBoundaryBetween(text, tokens.get(k - 1).end(), tokens.get(k).start())) break;
                if (isLikelyClauseVerb(tokens.get(k).text().toLowerCase(Locale.GERMAN))) {
                    return Optional.empty();
                }
            }
        }

        int joinedRank = phonetics.frequencyRank(joinedCap);
        if (hasDeterminerAnchor) {
            // Protect bare dative-object + accusative-object ("dem Lehrer Bücher", "dem Dorf Wasser")
            boolean bareDativeObj = prevLow != null && DATIVE_ARTICLES.contains(prevLow)
                && (prev2Low == null || !DATIVE_PREPS.contains(prev2Low));
            if (bareDativeObj) {
                return (validHybridOrAllow || joinedRank < 12_000) ? Optional.of(joinedCap) : Optional.empty();
            }
            if (validHybridOrAllow
                    || joinedRank < 60_000
                    || PRODUCTIVE_COMPOUND_TAILS.contains(w2Low)) {
                return Optional.of(joinedCap);
            }
            return Optional.empty();
        }

        // Tier 2 (no determiner before pair)
        if (prevLow != null && !deHunspell.spell(prevLow) && deHunspell.spell(capitalize(prevLow))) {
            return Optional.empty(); // Preceded by another pure noun ("eisen holz stein")
        }
        if (deHunspell.spell(w1Low)) {
            if (prevLow != null && (prevLow.equals("ich") || prevLow.equals("wir") || prevLow.equals("du"))) {
                return Optional.empty();
            }
            if (!hasPrev && w1Low.equals("bau")) return Optional.empty(); // Imperative "bau haus"
        }

        boolean tier2Qualified;
        if (tokens.size() == 2) {
            tier2Qualified = (validHybridOrAllow || joinedRank < 25_000)
                && !(BASIC_ENUM_ITEMS.contains(w1Low) && BASIC_ENUM_ITEMS.contains(w2Low));
        } else {
            tier2Qualified = validHybridOrAllow
                || joinedRank < 50_000
                || (hasPrev && Character.isUpperCase(w1.charAt(0)) && Character.isLowerCase(w2.charAt(0)));
        }
        return tier2Qualified ? Optional.of(joinedCap) : Optional.empty();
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

    private void addColloquialSingleWordCandidates(String lower, boolean inputTitleCase, Map<String, Double> out) {
        String irgend = IRGEND_SHORTFORMS.get(lower);
        if (irgend != null) {
            out.put(irgend, 0.12);
            return;
        }
        int len = lower.length();
        // Morphological German plural "-e" -> "-en" ("Papageie"->"Papageien", "Diamante"->"Diamanten", "Elefante"->"Elefanten", "Pirate"->"Piraten")
        if (len >= 5 && lower.endsWith("e") && !lower.endsWith("ee") && (!lower.endsWith("ie") || lower.endsWith("eie"))) {
            String singularCap = capitalize(lower.substring(0, len - 1));
            String pluralCap = capitalize(lower + "n");
            if (deHunspell.spell(singularCap) && hasUppercaseNounRoot(singularCap)
                    && deHunspell.spell(pluralCap) && !phonetics.isBlockedSuggestion(pluralCap)) {
                out.put(pluralCap, 0.45);
            }
        }
        // Spoken dropped 'e' before final -n in verbs ("gehn"->"gehen", "baun"->"bauen", "schaun"->"schauen", "wärn"->"wären")
        if (len >= 4 && lower.endsWith("n") && !lower.endsWith("en")) {
            char beforeN = lower.charAt(len - 2);
            if ("huiäöür".indexOf(beforeN) >= 0) {
                String expanded = lower.substring(0, len - 1) + "en";
                if (deHunspell.spell(expanded) && !phonetics.isBlockedSuggestion(expanded)) {
                    String canon = phonetics.canonicalCasing(expanded).orElse(expanded);
                    int maxRank = inputTitleCase ? 1_500 : 8_000;
                    if (Character.isLowerCase(canon.charAt(0)) && bestWordOrRootRank(expanded) < maxRank) {
                        out.put(expanded, 0.30);
                    }
                }
            }
        }
    }

    private void addColloquialContractionSplits(String lower, boolean inputTitleCase, Map<String, SplitCandidate> out) {
        int len = lower.length();
        if (len < 3) return;

        // 3e. Preposition + fused article ("mitm"->"mit dem", "ausm"->"aus dem", "aufm"->"auf dem", "fürn"->"für einen")
        String prepPhrase = PREP_ARTICLE_CONTRACTIONS.get(lower);
        if (prepPhrase != null) {
            out.put(prepPhrase, new SplitCandidate(prepPhrase, 300, 1, 0.12));
        }

        // 3d. Spoken -s clitics ("habs"->"habe es", "gehts"->"geht es", "gibts"->"gibt es", "machs"->"mache es", "dus"->"du es")
        // Protect capitalized proper nouns ("Baus", "Tims", etc.) from being split into "<verb> es"
        if (!inputTitleCase && lower.endsWith("s") && !isForceFlagged(lower) && !lower.endsWith("ss")) {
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
                int maxCliticRank = inputTitleCase ? 1_000 : 3_000;
                if (isBare1Sg) {
                    String full = stem + "e";
                    String canon = phonetics.canonicalCasing(full).orElse(full);
                    int rank = bestWordOrRootRank(full);
                    boolean commonNounHomograph = deHunspell.spell(capitalize(stem))
                        && phonetics.frequencyRank(capitalize(stem)) < rank;
                    if (!commonNounHomograph && Character.isLowerCase(canon.charAt(0)) && rank < maxCliticRank) {
                        String phrase = full + " es";
                        if (!phonetics.isBlockedSuggestion(phrase)) {
                            out.put(phrase, new SplitCandidate(phrase, Math.min(rank, 500), 1, 0.15));
                        }
                    }
                } else if (isVerb3Sg || (isVerbRoot && deHunspell.spell(stem))) {
                    String canon = phonetics.canonicalCasing(stem).orElse(stem);
                    int rank = bestWordOrRootRank(stem);
                    if (Character.isLowerCase(canon.charAt(0)) && rank < maxCliticRank) {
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
        // Protect capitalized proper nouns ("Warma", "Dorma", etc.) from "-ma" splitting
        boolean endsMal = lower.endsWith("mal") && len >= 6;
        if (endsMal || (!inputTitleCase && lower.endsWith("ma"))) {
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
                    int maxMalRank = inputTitleCase ? 1_500 : 35_000;
                    if ((lowerWord || deHunspell.spell(stem + "en")) && rank < maxMalRank) {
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
                int maxSteRank = inputTitleCase ? 3_000 : 35_000;
                if (Character.isLowerCase(canon.charAt(0)) && rank < maxSteRank) {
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
        "of", "is", "am", "be", "to", "it", "me", "my", "as", "at", "we", "no", "go", "do", "up", "by", "on", "or", "if", "us"
    );
    private static final Set<String> CORE_ENGLISH_MARKERS = Set.of(
        "the", "you", "your", "are", "this", "that", "with", "from", "have", "what", "when", "where",
        "they", "their", "would", "could", "should", "there", "here", "today", "play"
    );
    private static final Set<String> EN_LANGUAGE_COUNTRY_NAMES = Set.of(
        "english", "german", "germany", "french", "spanish", "italian", "polish", "russian", "turkish",
        "dutch", "british", "american", "austria", "switzerland", "europe"
    );
    private static final Set<String> EN_FUNCTION_NEIGHBORS = Set.of(
        "not", "no", "dont", "don't", "cant", "can't", "just", "only", "very", "too", "im", "i'm", "please", "sorry", "speak"
    );

    private static boolean hasPrecedingStandaloneCapitalI(String text, TextTokenizer.Token tok) {
        if (text == null || tok == null) return false;
        int p = tok.start() - 1;
        int spaces = 0;
        while (p >= 0 && Character.isWhitespace(text.charAt(p))) {
            p--;
            spaces++;
        }
        if (spaces == 0 || p < 0 || text.charAt(p) != 'I') {
            return false;
        }
        return p == 0 || !Character.isLetterOrDigit(text.charAt(p - 1));
    }

    private boolean isEnglishWordInEnglishContext(List<TextTokenizer.Token> tokens, int idx, String text) {
        if (!enableEnglish || enHunspell == null) return false;
        TextTokenizer.Token curTok = tokens.get(idx);
        String word = curTok.text();
        String lower = word.toLowerCase(Locale.GERMAN);
        boolean isEnglishCand = EN_SHORT_2.contains(lower)
            || (lower.length() >= 3 && (enHunspell.spell(word) || enHunspell.spell(lower) || enHunspell.spell(capitalize(lower))));
        if (!isEnglishCand) return false;

        // Standalone uppercase English pronoun "I" before this token or an English token in the same sentence
        // (TextTokenizer skips 1-char tokens, so inspect raw text for "I am here", "I am fine", "I am dead", "I go now")
        if (hasPrecedingStandaloneCapitalI(text, curTok)) {
            return true;
        }
        boolean hasSentenceI = false;
        for (int k = 0; k < tokens.size(); k++) {
            TextTokenizer.Token tk = tokens.get(k);
            if (!hasPrecedingStandaloneCapitalI(text, tk)) continue;
            int lo = Math.min(k, idx), hi = Math.max(k, idx);
            if (lo < hi && hasSentenceBoundaryBetween(text, tokens.get(lo).end(), tokens.get(hi).start())) continue;
            String tkLow = tk.text().toLowerCase(Locale.GERMAN);
            if (EN_SHORT_2.contains(tkLow) || enHunspell.spell(tkLow) || enHunspell.spell(tk.text())) {
                hasSentenceI = true;
                break;
            }
        }
        if (hasSentenceI && idx > 0 && hasPrecedingStandaloneCapitalI(text, tokens.get(idx - 1))
                && !hasSentenceBoundaryBetween(text, tokens.get(idx - 1).end(), curTok.start())) {
            return true;
        }

        if (idx > 0 && isPurelyEnglishWord(tokens.get(idx - 1).text())) return true;
        if (idx + 1 < tokens.size() && isPurelyEnglishWord(tokens.get(idx + 1).text())) return true;
        // Accept English language/country names next to English function words ("not english", "no german", "only english")
        if (EN_LANGUAGE_COUNTRY_NAMES.contains(lower)) {
            if (idx > 0 && EN_FUNCTION_NEIGHBORS.contains(tokens.get(idx - 1).text().toLowerCase(Locale.GERMAN))) return true;
            if (idx + 1 < tokens.size() && EN_FUNCTION_NEIGHBORS.contains(tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN))) return true;
        }
        // Look past a 2-letter English connector ("Sea of Thieves", "I want to dine with you")
        if (idx > 1 && EN_SHORT_2.contains(tokens.get(idx - 1).text().toLowerCase(Locale.GERMAN))
            && isPurelyEnglishWord(tokens.get(idx - 2).text())) return true;
        if (idx + 2 < tokens.size() && EN_SHORT_2.contains(tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN))
            && isPurelyEnglishWord(tokens.get(idx + 2).text())) return true;

        // Multi-word English sentence detection (e.g. "that is so gross", "play the bank heist today"):
        int pureEn3 = hasSentenceI ? 1 : 0;
        int nonDeEnTotal = hasSentenceI ? 1 : 0;
        boolean allValidEn = (tokens.size() + (hasSentenceI ? 1 : 0)) >= 3;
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
    private static final Set<String> HOL_CLITIC_STRICT_LEAD_ONLY_FOLLOWERS = Set.of(
        "bitte", "doch", "jetzt"
    );
    private static final Set<String> HOL_CLITIC_BLOCKED_PREVS = Set.of(
        "viel", "mehr", "wenig", "etwas", "bisschen", "genug", "alles", "ohne",
        "mir", "dir", "uns", "euch", "ihm", "ihr", "brauche", "brauch", "suche", "such",
        "habe", "hab", "hat", "hast", "haben", "gib", "gebe", "gibt", "farme", "farmen", "kaufe", "verkaufe"
    );

    private boolean isContextualVerbClitic(List<TextTokenizer.Token> tokens, int idx) {
        if (strictness == Strictness.STRICT) return false;
        String lower = tokens.get(idx).text().toLowerCase(Locale.GERMAN);
        if (!lower.equals("hols")) return false;
        String prevLow = (idx > 0) ? tokens.get(idx - 1).text().toLowerCase(Locale.GERMAN) : null;
        if ("ich".equals(prevLow)) {
            return true; // "ich hols", "ich hols mir"
        }
        if (idx + 1 < tokens.size()) {
            String nextLow = tokens.get(idx + 1).text().toLowerCase(Locale.GERMAN);
            // "hols mir", "hols dir", or mid-sentence verb clitic ("Ich gehe schnell und hols kurz ab")
            if (nextLow.equals("mir") || nextLow.equals("dir") || nextLow.equals("uns") || nextLow.equals("euch")) {
                return true;
            }
            if (HOL_CLITIC_FOLLOWERS.contains(nextLow)) {
                boolean blockedNounContext = prevLow != null
                    && (COMPOUND_DETERMINERS_PREPS.contains(prevLow) || HOL_CLITIC_BLOCKED_PREVS.contains(prevLow));
                if (blockedNounContext) {
                    return false;
                }
                if (HOL_CLITIC_STRICT_LEAD_ONLY_FOLLOWERS.contains(nextLow)) {
                    return idx == 0 || (prevLow != null && HOL_CLITIC_LEADERS.contains(prevLow));
                }
                return true;
            }
        }
        return false;
    }

    private boolean isContextualColloquialPhrase(List<TextTokenizer.Token> tokens, int idx, String text) {
        if (strictness == Strictness.STRICT) return false;
        String lower = tokens.get(idx).text().toLowerCase(Locale.GERMAN);
        return lower.equals("denne") && "bis".equals(prevLower(tokens, idx, text));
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
            // 2b2. Productive German separable-prefix + ge- past participles ("hingebaut", "mitgebaut", "weggebaut", "zugebaut")
            if (lower.length() >= 7 && !isForceFlagged(lower) && phonetics.overrideSuggestions(lower).isEmpty()) {
                for (int k = 2; k <= Math.min(8, lower.length() - 5); k++) {
                    String pref = lower.substring(0, k);
                    if (!SEPARABLE_VERB_PREFIXES.contains(pref) && !pref.equals("zu")) continue;
                    String rest = lower.substring(k);
                    if (rest.startsWith("ge") && (rest.endsWith("t") || rest.endsWith("en"))
                            && !rest.equals("gesamt") && !rest.equals("geheim")
                            && (spellDe(rest) || isInflectedAllowlistVerb(rest))) {
                        return true;
                    }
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
            if (enHunspell.spell(normEnLow)
                    || (!normEn.isEmpty() && Character.isUpperCase(normEn.charAt(0)) && enHunspell.spell(normEn))) {
                return true;
            }
        }
        return false;
    }

    private boolean isValidHybridCompound(String lower) {
        if (lower.length() < 6 || lower.length() > 28) return false;
        // Productive Minecraft "-biom" / "-biome" compounds ("Eisbiom", "Wüstenbiom", "Pilzbiom", "Dschungelbiom", "Sumpfbiom")
        if (lower.endsWith("biom") || lower.endsWith("biome")) {
            int tailLen = lower.endsWith("biome") ? 5 : 4;
            String head = lower.substring(0, lower.length() - tailLen);
            if (head.length() >= 3 && !isForceFlagged(head)) {
                if (isHybridCompoundHead(head)) return true;
                String capHead = capitalize(head);
                if (spellDe(capHead) && hasUppercaseNounRoot(capHead)) return true;
                if (head.length() >= 5 && (head.endsWith("s") || head.endsWith("n"))) {
                    String stemCap = capitalize(head.substring(0, head.length() - 1));
                    if (spellDe(stemCap) && hasUppercaseNounRoot(stemCap)) return true;
                }
            }
        }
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
        if (!ready) return adaptSwiss(lower);
        if (nicknameMemory.contains(lower) && !isCorrectInDictionaries(lower, lower)) {
            return capitalize(lower);
        }
        if (UPPERCASE_ACRONYMS.contains(lower)) {
            return lower.toUpperCase(Locale.ROOT);
        }
        if (wordLists.preferCapitalized.contains(lower)) {
            return adaptSwiss(capitalize(lower));
        }
        Optional<String> canon = phonetics.canonicalCasing(lower);
        if (canon.isPresent()) {
            return adaptSwiss(canon.get());
        }
        String cap = capitalize(lower);
        boolean lowOk = spellDe(lower);
        boolean capOk = spellDe(cap);
        if (!lowOk && capOk) {
            return adaptSwiss(cap);
        }
        if (!lowOk && !capOk && isValidHybridCompound(lower)) {
            return adaptSwiss(cap);
        }
        if (lowOk && capOk && isDenominalNounHomograph(lower, 50_000, phonetics::frequencyRank)) {
            return adaptSwiss(cap);
        }
        return adaptSwiss(lower);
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
        return swissGerman && word.contains("ss") && hasExactCaseEszettCounterpart(word);
    }

    private boolean hasExactCaseEszettCounterpart(String word) {
        if (deHunspell == null || !word.contains("ss")) return false;
        if (deHunspell.spell(word.replace("ss", "ß"))) return true;
        int idx = word.indexOf("ss");
        while (idx >= 0) {
            String withEszett = word.substring(0, idx) + "ß" + word.substring(idx + 2);
            if (deHunspell.spell(withEszett)) return true;
            idx = word.indexOf("ss", idx + 1);
        }
        return false;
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

    private static int countBodyWords(String text) {
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || start >= text.length()) return 0;
        int count = 0;
        boolean inWord = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                if (!inWord) {
                    count++;
                    inWord = true;
                }
            } else {
                inWord = false;
            }
        }
        return count;
    }

    private static boolean isPureAlphabetic(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isLetter(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAllUpperToken(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || c == 'Ä' || c == 'Ö' || c == 'Ü')) {
                return false;
            }
        }
        return true;
    }

    private static boolean looksLikeAcronym(String upper) {
        for (String pref : ACRONYM_PREFIXES) {
            if (upper.startsWith(pref)) {
                return true;
            }
        }
        if (upper.length() == 5 && !upper.contains("SCH")) {
            int vowels = 0;
            for (int i = 0; i < upper.length(); i++) {
                if ("AEIOUÄÖÜ".indexOf(upper.charAt(i)) >= 0) {
                    vowels++;
                }
            }
            if (vowels <= 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean isIsolatedAllCapsAcronym(List<TextTokenizer.Token> tokens, int idx) {
        if (tokens.size() < 2) return false;
        String w = tokens.get(idx).text();
        int len = w.length();
        if ((len != 5 && len != 6) || !isAllUpperToken(w)) return false;
        boolean hasNormalOther = false;
        for (int j = 0; j < tokens.size(); j++) {
            if (j != idx && !isAllUpperToken(tokens.get(j).text())) {
                hasNormalOther = true;
                break;
            }
        }
        if (!hasNormalOther) return false;
        return FamilyFriendlyFilter.check(w).isEmpty() && looksLikeAcronym(w);
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
