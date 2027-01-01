package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gentle, zero-false-positive family-friendly language detector for German/English Minecraft chat.
 *
 * <p>Supports two active filter tiers ({@link FilterMode#INSULTS_ONLY} for direct personal insults,
 * slurs, harassment &amp; targeted "fick dich"/"fuck you", and {@link FilterMode#ALL} additionally
 * covering non-targeted expletives like "fuck", "wtf", "scheiße", "kacke") plus {@link FilterMode#OFF}.
 *
 * <p>Eliminates variant sprawl in {@code lists/unfriendly_filter.txt} algorithmically via:
 * <ol>
 *   <li>Canonical umlaut/eszett folding ({@code ä→ae, ö→oe, ü→ue, ß→ss}) on rules and input,</li>
 *   <li>3+-character run collapsing (1-char and 2-char targets) and mixed-letter-digit leetspeak
 *       de-obfuscation ({@code f4ck, sh1t, arschl0ch, f0tze, w1xer, h0re}),</li>
 *   <li>Conservative elementary-school phonetic skeleton matching ({@code scheise/schaise, fiken/figgen,
 *       fodze, arschloc/ashloch, hurenzon/hurrensohn, misgeburt/missgeburd, schlambe, folidiot,
 *       wixer/wixxer, kanacke, kake, schit}) strictly guarded against benign dictionary words.</li>
 * </ol>
 */
public final class FamilyFriendlyFilter {
    public enum FilterMode {
        /** Warn on both direct insults/slurs and general expletives/swearing (default for kids). */
        ALL,
        /** Warn only on direct personal insults, slurs, harassment, and targeted swearing ("fuck you"). */
        INSULTS_ONLY,
        /** Disable friendly-language chat reminders. */
        OFF
    }

    public enum Category {
        INSULT,
        SWEAR
    }

    public record Warning(int start, int end, String matchedWord, Category category, String message) {}

    private static final String WB_START = "(?<![\\p{L}\\p{N}])";
    private static final String WB_END = "(?![\\p{L}\\p{N}])";
    private static final Pattern WORD_TOKEN = Pattern.compile("[\\p{L}\\p{N}]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern HURENSOHN_VARIANT = Pattern.compile("^hu(?:r+|er|en)e?n?(?:s|z|sh|sch)oh?n(.*)$");
    private static final Pattern FICK_SKELETON_VERB = Pattern.compile("^(?:ge|fer)?fik(?:en|e|st|t|te|ten)?$");
    private static final Pattern FUK_SKELETON_ENG = Pattern.compile("^fuk(?:ing|in|er|ers|ed)?$");

    private static final Set<String> INSULT_EXACT;
    private static final Pattern INSULT_PREFIXES;
    private static final Pattern INSULT_PHRASES;
    private static final Set<String> INSULT_SKELETON_EXACT;
    private static final List<String> INSULT_SKELETON_PREFIXES;

    private static final Set<String> SWEAR_EXACT;
    private static final Pattern SWEAR_PREFIXES;
    private static final Set<String> SWEAR_SKELETON_EXACT;
    private static final List<String> SWEAR_SKELETON_PREFIXES;

    /**
     * Optional veto predicate supplied by {@link SpellEngine} once dictionaries are loaded:
     * any token accepted as a valid benign dictionary/allowlist word will never be fuzzy-matched
     * via {@link #swearSkeleton(String)} (exact &amp; prefix rules still run first for dictionary swear words).
     */
    private static volatile Predicate<String> benignWordVeto = w -> false;

    static {
        Map<String, List<String>> sections = WordLists.loadSectionedLines(
            rel -> FamilyFriendlyFilter.class.getResourceAsStream("/assets/buchstabierbiene/" + rel),
            "lists/unfriendly_filter.txt"
        );

        // Support both two-tier sections ([insult_*] / [swear_*]) and legacy single-tier sections
        List<String> insultExactRaw = new ArrayList<>(sections.getOrDefault("insult_exact", List.of()));
        insultExactRaw.addAll(sections.getOrDefault("exact", List.of()));
        List<String> insultPrefRaw = new ArrayList<>(sections.getOrDefault("insult_prefixes", List.of()));
        insultPrefRaw.addAll(sections.getOrDefault("prefixes", List.of()));
        List<String> insultPhraseRaw = new ArrayList<>(sections.getOrDefault("insult_phrases", List.of()));
        insultPhraseRaw.addAll(sections.getOrDefault("phrases", List.of()));

        List<String> swearExactRaw = sections.getOrDefault("swear_exact", List.of());
        List<String> swearPrefRaw = sections.getOrDefault("swear_prefixes", List.of());

        INSULT_EXACT = buildCanonicalSet(insultExactRaw);
        INSULT_PREFIXES = compileCanonicalAlternation(insultPrefRaw);
        INSULT_PHRASES = compileCanonicalAlternation(insultPhraseRaw);

        SWEAR_EXACT = buildCanonicalSet(swearExactRaw);
        SWEAR_PREFIXES = compileCanonicalAlternation(swearPrefRaw);

        // Derive safe phonetic skeletons automatically from >= 5-char exact words and simple alpha\p{L}* prefixes
        Set<String> insSkelExact = new HashSet<>();
        for (String w : INSULT_EXACT) {
            // Skip "titten" from skeleton ("titen" risks colliding with kid typo for "Tinten"/"Titeln")
            if (w.equals("titten")) continue;
            if (w.length() >= 5 && isAllAsciiLetters(w)) {
                String sk = swearSkeleton(w);
                if (sk.length() >= 5) insSkelExact.add(sk);
            }
        }
        INSULT_SKELETON_EXACT = Collections.unmodifiableSet(insSkelExact);
        INSULT_SKELETON_PREFIXES = buildSkeletonPrefixes(insultPrefRaw);

        Set<String> swSkelExact = new HashSet<>();
        for (String w : SWEAR_EXACT) {
            if (w.length() >= 4 && isAllAsciiLetters(w)) {
                String sk = swearSkeleton(w);
                // Allow >= 5-char skeletons plus high-precision "kake"/"Sit" ("shit"/"schit", distinct from lowercase 's' in "sit")
                if (sk.length() >= 5 || sk.equals("kake") || sk.equals("Sit") || sk.equals("Sits") || sk.equals("Sitty")) {
                    swSkelExact.add(sk);
                    if (sk.equals("Sitty")) swSkelExact.add("Sity");
                }
            }
        }
        SWEAR_SKELETON_EXACT = Collections.unmodifiableSet(swSkelExact);
        SWEAR_SKELETON_PREFIXES = buildSkeletonPrefixes(swearPrefRaw);
    }

    private FamilyFriendlyFilter() {}

    public static void setBenignWordVeto(Predicate<String> veto) {
        benignWordVeto = (veto != null) ? veto : (w -> false);
    }

    private static Set<String> buildCanonicalSet(List<String> rawList) {
        Set<String> out = new HashSet<>();
        for (String w : rawList) {
            out.add(canonicalize(w));
        }
        return Collections.unmodifiableSet(out);
    }

    private static Pattern compileCanonicalAlternation(List<String> rawPatterns) {
        if (rawPatterns.isEmpty()) return null;
        List<String> canon = new ArrayList<>(rawPatterns.size());
        for (String p : rawPatterns) {
            canon.add(canonicalizeRegex(p));
        }
        String joined = String.join("|", canon);
        return Pattern.compile(
            WB_START + "(?:" + joined + ")" + WB_END,
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS
        );
    }

    private static List<String> buildSkeletonPrefixes(List<String> rawPatterns) {
        Set<String> prefixes = new LinkedHashSet<>();
        for (String p : rawPatterns) {
            if (p.endsWith("\\p{L}*")) {
                String stem = canonicalize(p.substring(0, p.length() - 6));
                if (isAllAsciiLetters(stem) && stem.length() >= 4 && !stem.equals("fick")) {
                    String sk = swearSkeleton(stem);
                    // Require skeleton length >= 4 (or "foz"/"wix" which only match tokens of raw length >= 5)
                    if (sk.length() >= 4 || sk.equals("foz") || sk.equals("wix")) {
                        prefixes.add(sk);
                    }
                }
            }
        }
        return List.copyOf(prefixes);
    }

    /**
     * Checks a chat message against all tiers ({@link FilterMode#ALL}).
     */
    public static Optional<Warning> check(String text) {
        return check(text, FilterMode.ALL);
    }

    /**
     * Checks a chat message for unfriendly / non-family-friendly words or phrases under the chosen {@link FilterMode}.
     */
    public static Optional<Warning> check(String text, FilterMode mode) {
        if (mode == null || mode == FilterMode.OFF || text == null || text.isEmpty()) {
            return Optional.empty();
        }
        int startOffset = TextTokenizer.extractChatBodyStart(text);
        if (startOffset < 0) {
            return Optional.empty();
        }
        String body = (startOffset == 0) ? text : text.substring(startOffset);
        String canonBody = canonicalize(body);
        boolean checkSwears = (mode == FilterMode.ALL);

        // 1. Check multi-word insulting phrases first (e.g. "halt die fresse", "du opfer", "fuck you", "fick dich").
        // Since canonicalize replaces single chars with 1- or 2-char ASCII equivalents, match on canonBody and map span via token/regex on body:
        if (INSULT_PHRASES != null) {
            Optional<Warning> phraseHit = matchCanonicalPhrase(body, canonBody, startOffset);
            if (phraseHit.isPresent()) {
                return phraseHit;
            }
        }

        // 2. Check individual tokens (Pass 1: direct INSULTs, Pass 2: general SWEARs if mode == ALL)
        List<TokenSpan> tokens = new ArrayList<>();
        Matcher wm = WORD_TOKEN.matcher(body);
        while (wm.find()) {
            tokens.add(new TokenSpan(wm.start(), wm.end(), wm.group()));
        }

        for (TokenSpan tok : tokens) {
            if (matchesTier(tok.raw, true)) {
                return Optional.of(new Warning(
                    startOffset + tok.start, startOffset + tok.end, tok.raw, Category.INSULT,
                    "Psst — bleib bitte nett zu anderen!"
                ));
            }
        }

        if (checkSwears) {
            for (TokenSpan tok : tokens) {
                if (matchesTier(tok.raw, false)) {
                    return Optional.of(new Warning(
                        startOffset + tok.start, startOffset + tok.end, tok.raw, Category.SWEAR,
                        "Psst — drück das lieber ohne Schimpfwort aus!"
                    ));
                }
            }
        }
        return Optional.empty();
    }

    private record TokenSpan(int start, int end, String raw) {}

    private static Optional<Warning> matchCanonicalPhrase(String body, String canonBody, int startOffset) {
        Matcher pm = INSULT_PHRASES.matcher(canonBody);
        if (pm.find()) {
            int origStart = mapCanonIndexToOrig(body, pm.start(), false);
            int origEnd = mapCanonIndexToOrig(body, pm.end(), true);
            origStart = Math.max(0, Math.min(origStart, body.length()));
            origEnd = Math.max(origStart, Math.min(origEnd, body.length()));
            return Optional.of(new Warning(
                startOffset + origStart,
                startOffset + origEnd,
                body.substring(origStart, origEnd),
                Category.INSULT,
                "Das klingt nicht so nett — sag es lieber freundlich!"
            ));
        }

        // Also match phrases after normalizing stretched chars, mixed-digit leetspeak, and kid swear spellings
        // (catches "f1ck dich", "fik dich", "figg dich", "f4ck you", "fck you", "du idioooot", "verpiiiss dich", "k1ll yourself")!
        String normBody = normalizePhraseBody(body);
        if (!normBody.equals(canonBody)) {
            Matcher nm = INSULT_PHRASES.matcher(normBody);
            if (nm.find()) {
                return Optional.of(new Warning(
                    startOffset,
                    startOffset + body.length(),
                    body.trim(),
                    Category.INSULT,
                    "Das klingt nicht so nett — sag es lieber freundlich!"
                ));
            }
        }
        return Optional.empty();
    }

    /** Normalizes individual tokens inside a phrase for robust bypass-resistant phrase matching. */
    private static String normalizePhraseBody(String body) {
        Matcher wm = WORD_TOKEN.matcher(body);
        StringBuilder sb = new StringBuilder(body.length() + 8);
        int last = 0;
        while (wm.find()) {
            sb.append(canonicalize(body.substring(last, wm.start())));
            String tok = canonicalize(wm.group());
            if (hasLetterAndDigit(tok)) {
                tok = tok.replace('0', 'o').replace('1', 'i').replace('3', 'e')
                    .replace('5', 's').replace('7', 't');
                if (tok.indexOf('4') >= 0) {
                    tok = tok.startsWith("f4c") ? tok.replace('4', 'u') : tok.replace('4', 'a');
                }
            }
            if (tok.length() >= 4) {
                tok = collapseRuns(tok, false);
            }
            // Targeted kid spellings inside insulting phrases ("fik/figg dich", "fck you", "fuk you")
            if (tok.equals("fik") || tok.equals("figg") || tok.equals("fikt") || tok.equals("figgt")) {
                tok = tok.endsWith("t") ? "fickt" : "fick";
            } else if (tok.equals("fck") || tok.equals("fuk")) {
                tok = "fuck";
            } else if (tok.equals("verpis")) {
                tok = "verpiss";
            } else if (tok.equals("verpist")) {
                tok = "verpisst";
            } else if (tok.equals("frese")) {
                tok = "fresse";
            } else if (tok.equals("kil")) {
                tok = "kill";
            }
            sb.append(tok);
            last = wm.end();
        }
        sb.append(canonicalize(body.substring(last)));
        return sb.toString();
    }

    private static int mapCanonIndexToOrig(String orig, int targetCanonIdx, boolean isEnd) {
        int cIdx = 0;
        for (int i = 0; i < orig.length(); i++) {
            if (!isEnd && cIdx >= targetCanonIdx) return i;
            int step = expandedCharLen(orig.charAt(i));
            cIdx += step;
            if (isEnd && cIdx >= targetCanonIdx) return i + 1;
        }
        return orig.length();
    }

    private static int expandedCharLen(char ch) {
        return switch (Character.toLowerCase(ch)) {
            case 'ß', 'ä', 'ö', 'ü' -> 2;
            default -> 1;
        };
    }

    private static boolean matchesTier(String raw, boolean insultTier) {
        Set<String> exactSet = insultTier ? INSULT_EXACT : SWEAR_EXACT;
        Pattern prefixPat = insultTier ? INSULT_PREFIXES : SWEAR_PREFIXES;
        Set<String> skelExact = insultTier ? INSULT_SKELETON_EXACT : SWEAR_SKELETON_EXACT;
        List<String> skelPrefixes = insultTier ? INSULT_SKELETON_PREFIXES : SWEAR_SKELETON_PREFIXES;

        String norm = canonicalize(raw);
        List<String> candidates = expandOrthographicVariants(norm);

        // Stage A: Exact & regex-prefix check on canonical, run-collapsed, and mixed-digit-deobfuscated forms
        for (String cand : candidates) {
            if (exactSet.contains(cand) || (prefixPat != null && prefixPat.matcher(cand).matches())) {
                return true;
            }
        }

        // Stage B: Conservative phonetic skeleton check for kid misspellings ("scheise", "fiken", "fodze", "hurenzon"...).
        // Never phonetic-flag a token that is a valid benign dictionary/allowlist word!
        if (raw.length() < 4 || benignWordVeto.test(raw)) {
            return false;
        }

        for (String cand : candidates) {
            if (cand.length() < 4 || !isAllAsciiLetters(cand)) continue;
            String sk = swearSkeleton(cand);
            if (skelExact.contains(sk)) {
                return true;
            }
            if (!insultTier && (FICK_SKELETON_VERB.matcher(sk).matches() || FUK_SKELETON_ENG.matcher(sk).matches())) {
                return true;
            }
            for (String pref : skelPrefixes) {
                // Short 3-char skeleton prefixes ("foz", "wix") require raw candidate length >= 5;
                // additionally guard "foz" against kid typo "fozil" (Fossil) by requiring tz/dz/votz/fotz onset,
                // guard "Seis" against non-German names like "Shaista", and guard "wix" against benign "Wixsite"!
                if (pref.length() <= 3 && cand.length() < 5) continue;
                if (pref.equals("foz") && !(cand.startsWith("fotz") || cand.startsWith("fodz") || cand.startsWith("votz") || cand.startsWith("vodz"))) {
                    continue;
                }
                if (pref.equals("Seis")
                        && !cand.startsWith("sch")
                        && !cand.startsWith("sheis")
                        && !cand.startsWith("shaiss")
                        && !sk.equals("Seis")
                        && !sk.equals("Seise")) {
                    continue;
                }
                if (pref.equals("wix")
                        && !(sk.startsWith("wixe") || sk.startsWith("wixa")
                            || sk.startsWith("wixt") || sk.startsWith("wixst"))) {
                    continue;
                }
                if (sk.startsWith(pref)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> expandOrthographicVariants(String norm) {
        LinkedHashSet<String> forms = new LinkedHashSet<>(6);
        addCollapsedForms(forms, norm);

        // Mixed letter + digit leetspeak de-obfuscation (e.g. "f4ck", "sh1t", "arschl0ch", "f0tze", "w1xer", "h0re")
        if (hasLetterAndDigit(norm)) {
            String leetBase = norm
                .replace('0', 'o')
                .replace('1', 'i')
                .replace('3', 'e')
                .replace('5', 's')
                .replace('7', 't');
            addCollapsedForms(forms, leetBase.replace('4', 'a'));
            if (norm.indexOf('4') >= 0) {
                addCollapsedForms(forms, leetBase.replace('4', 'u'));
            }
            if (norm.indexOf('0') >= 0) {
                String zeroToU = norm
                    .replace('0', 'u')
                    .replace('1', 'i')
                    .replace('3', 'e')
                    .replace('4', 'a')
                    .replace('5', 's')
                    .replace('7', 't');
                addCollapsedForms(forms, zeroToU);
            }
        }
        return new ArrayList<>(forms);
    }

    private static void addCollapsedForms(Set<String> out, String s) {
        out.add(s);
        if (s.length() >= 4) {
            out.add(collapseRuns(s, false));
            out.add(collapseRuns(s, true));
        }
    }

    private static boolean hasLetterAndDigit(String s) {
        boolean hasL = false, hasD = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) hasL = true;
            else if (Character.isDigit(c)) hasD = true;
            if (hasL && hasD) return true;
        }
        return false;
    }

    private static boolean isAllAsciiLetters(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < 'a' || c > 'z') && (c < 'A' || c > 'Z')) return false;
        }
        return true;
    }

    static String canonicalize(String word) {
        String low = word.replace('ẞ', 'ß').toLowerCase(Locale.GERMAN);
        StringBuilder sb = new StringBuilder(low.length() + 4);
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            switch (c) {
                case 'ß' -> sb.append("ss");
                case 'ä' -> sb.append("ae");
                case 'ö' -> sb.append("oe");
                case 'ü' -> sb.append("ue");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Canonicalizes literal umlauts/eszett inside regex patterns without altering regex escapes like \p{L}*. */
    private static String canonicalizeRegex(String pattern) {
        StringBuilder sb = new StringBuilder(pattern.length() + 4);
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\' && i + 1 < pattern.length()) {
                sb.append(c).append(pattern.charAt(++i));
                continue;
            }
            switch (c) {
                case 'ß', 'ẞ' -> sb.append("ss");
                case 'ä', 'Ä' -> sb.append("ae");
                case 'ö', 'Ö' -> sb.append("oe");
                case 'ü', 'Ü' -> sb.append("ue");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * High-precision orthographic/phonetic swear skeleton for canonicalized lowercase ASCII tokens.
     * Deliberately keeps voiced/voiceless stops (d/t, b/p) and 's' vs 'sch/sh' ('S') distinct so
     * harmless words like "sit", "Schied", or "Nuten" never collide with swear stems!
     */
    public static String swearSkeleton(String canon) {
        if (canon == null || canon.isEmpty()) return "";
        String w = canon;

        // Normalize hurensohn phonetic family ("hurenzon", "hurenshon", "hurrenson", "huensohn", "hurnsohn")
        Matcher hm = HURENSOHN_VARIANT.matcher(w);
        if (hm.matches()) {
            w = "hurensohn" + hm.group(1);
        }

        // Targeted multi-grapheme folds (preserving 'S' uppercase for sch/sh so English "sit" != "shit"/"schit"!)
        w = w.replace("sch", "S")
             .replace("sh", "S")
             .replace("chs", "x")
             .replace("xx", "x")
             .replace("ck", "k")
             .replace("gg", "k")
             .replace("tz", "z")
             .replace("dz", "z")
             .replace("ai", "ei")
             .replace("ay", "ei")
             .replace("mb", "mp");

        // Initial v -> f before o/e ("vollidiot" <-> "folidiot", "verfickt" <-> "ferfikt", "votze" <-> "fotze"; keeps "Viktor"/"Video" untouched!)
        if (w.length() >= 5 && w.charAt(0) == 'v' && (w.charAt(1) == 'o' || w.charAt(1) == 'e')) {
            w = "f" + w.substring(1);
        }
        // Compound-onset variants of arschloch ("ashloch", "ashloc", "arsloch", "arschloc")
        if (w.startsWith("aSloc") || w.startsWith("arsloc")) {
            int locIdx = w.indexOf("loc");
            String rest = w.substring(locIdx + 3);
            w = "arSloch" + (rest.startsWith("h") ? rest.substring(1) : rest);
        } else if (w.endsWith("arSloc")) {
            w = w + "h";
        }
        // Word-final -rd -> -rt on >= 7-char words ("missgeburd" -> "missgeburt")
        if (w.length() >= 7 && w.endsWith("rd")) {
            w = w.substring(0, w.length() - 2) + "rt";
        }

        // Collapse consecutive duplicate letters (keep "tt" on <= 6-char words so "nuten" != "nutten"!)
        boolean keepShortTt = w.length() <= 6;
        StringBuilder sb = new StringBuilder(w.length());
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (i > 0 && w.charAt(i - 1) == c) {
                if (keepShortTt && c == 't' && (i < 2 || w.charAt(i - 2) != 't')) {
                    sb.append(c);
                }
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /** Reduces runs of 3+ identical characters to 1 (keepDoubleFor3Plus=false) or 2 (keepDoubleFor3Plus=true, e.g. "scheisssse" -> "scheisse"). */
    private static String collapseRuns(String word, boolean keepDoubleFor3Plus) {
        if (word.length() < 4) return word;
        StringBuilder sb = new StringBuilder(word.length());
        int i = 0;
        while (i < word.length()) {
            char c = word.charAt(i);
            int run = 1;
            while (i + run < word.length() && word.charAt(i + run) == c) {
                run++;
            }
            sb.append(c);
            if (run == 2 || (keepDoubleFor3Plus && run >= 3)) {
                sb.append(c);
            }
            i += run;
        }
        return sb.toString();
    }
}