package de.tose.buchstabierbiene.core;

import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java chat text analysis and cleanup helpers shared by the chat UI and unit tests
 * (zero Minecraft dependencies): accidental Caps-Lock detection and character-flood detection/shortening.
 */
public final class ChatTextHelpers {
    private static final Pattern MASK_PATTERN = Pattern.compile(
        "https?://\\S+|www\\.\\S+|xaero-waypoint:.*$|<(?:click|hover|color|gradient|rainbow|font|insertion|key|lang|score|selector|nbt):[^>]+>",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PAIR_FLOOD_PATTERN = Pattern.compile(
        "(?iu)([\\p{L}]{2})\\1{4,}"
    );

    private static final Pattern WORD_OR_NAME_TOKEN = Pattern.compile(
        "[\\p{L}\\p{N}_]+",
        Pattern.UNICODE_CHARACTER_CLASS
    );

    private static final Set<String> CAPS_ACRONYMS = Set.of(
        "gg", "wp", "afk", "brb", "cu", "glhf", "omg", "ez",
        "pvp", "pve", "tnt", "xp", "npc", "smp", "vip", "mlg",
        "fps", "pc", "tv", "op", "id", "ip", "mc", "wc", "wlan",
        "lol", "rofl", "xd", "rip", "btw", "imo", "ok", "hi"
    );

    private ChatTextHelpers() {}

    /**
     * Detects likely accidental Caps-Lock without online-player context.
     */
    public static boolean isAccidentalCapsLock(String text) {
        return isAccidentalCapsLock(text, null);
    }

    /**
     * Detects likely accidental Caps-Lock (&gt;= 8 counted letters, &gt;= 75% uppercase) while
     * excluding masked URLs/waypoints/MiniMessage tags, common Minecraft/chat acronyms
     * ({@code GG, WP, AFK, BRB, ...}), and ALL-CAPS mentions of online player names/nicknames.
     */
    public static boolean isAccidentalCapsLock(String text, Collection<String> onlinePlayers) {
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || start >= text.length()) return false;
        String body = text.substring(start);
        boolean[] masked = computeMask(body);
        Set<String> ignoredPlayers = (onlinePlayers != null && !onlinePlayers.isEmpty())
            ? TextTokenizer.expandPlayerNicknames(onlinePlayers)
            : Set.of();

        int letters = 0;
        int upper = 0;
        Matcher tm = WORD_OR_NAME_TOKEN.matcher(body);
        while (tm.find()) {
            if (hasMaskedChar(masked, tm.start(), tm.end())) continue;
            String tok = tm.group();
            int tokLetters = 0;
            int tokUpper = 0;
            for (int i = 0; i < tok.length(); i++) {
                char c = tok.charAt(i);
                if (Character.isLetter(c)) {
                    tokLetters++;
                    if (Character.isUpperCase(c)) tokUpper++;
                }
            }
            if (tokLetters == 0) continue;
            if (tokUpper == tokLetters) {
                String low = tok.toLowerCase(Locale.GERMAN);
                if (CAPS_ACRONYMS.contains(low) || ignoredPlayers.contains(low)) {
                    continue;
                }
            }
            letters += tokLetters;
            upper += tokUpper;
        }
        return letters >= 8 && upper * 100 >= letters * 75;
    }

    /**
     * Detects character-flood spam while ignoring URLs/waypoints/MiniMessage tags, digits
     * ({@code 1000000}), normal ellipses ({@code ...}), and mild expressive stretches spread
     * across separate words ({@code "Soooo cool und jaaa mega!!!"}):
     * <ol>
     *   <li>Any single unmasked non-digit run of &gt;= 6 identical characters ({@code aaaaaa}, {@code ??????}, {@code ......}), OR</li>
     *   <li>&gt;= 4 excess repeated characters (run &gt;= 3, excluding exact 3-dot {@code ...}) within a single token
     *       ({@code hhhhhaaaaaaallllllooooooo}, {@code hhhaaalllooo}, {@code neeeeeeiiiiiiinnnnn}), OR</li>
     *   <li>&gt;= 5 consecutive repeats of a 2-letter pair ({@code hahahahahaha}, {@code xdxdxdxdxd}) outside masked regions.</li>
     * </ol>
     */
    public static boolean isCharacterFlood(String text) {
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || text.length() - start < 6) return false;
        String body = text.substring(start);
        boolean[] masked = computeMask(body);

        int tokenExcessOverTwo = 0;
        int i = 0;
        while (i < body.length()) {
            if (masked[i]) {
                tokenExcessOverTwo = 0;
                i++;
                continue;
            }
            char raw = body.charAt(i);
            if (Character.isWhitespace(raw)) {
                tokenExcessOverTwo = 0;
                i++;
                continue;
            }
            if (Character.isDigit(raw)) {
                i++;
                continue;
            }
            char c = Character.toLowerCase(raw);
            int j = i + 1;
            while (j < body.length() && !masked[j] && Character.toLowerCase(body.charAt(j)) == c) {
                j++;
            }
            int run = j - i;
            if (run >= 6) return true;
            if (run >= 3 && !(c == '.' && run == 3)) {
                tokenExcessOverTwo += (run - 2);
                if (tokenExcessOverTwo >= 4) return true;
            }
            i = j;
        }

        Matcher pairMatcher = PAIR_FLOOD_PATTERN.matcher(body);
        while (pairMatcher.find()) {
            if (!hasMaskedChar(masked, pairMatcher.start(), pairMatcher.end())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gently shortens flooded chat text while keeping URLs/waypoints/MiniMessage tags,
     * numbers/digits, and standard {@code ...} ellipses completely intact.
     */
    public static String shortenCharacterFlood(String text, SpellEngine engine) {
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || start >= text.length()) return text;
        String prefix = text.substring(0, start);
        String body = text.substring(start);

        StringBuilder out = new StringBuilder(body.length());
        Matcher maskMatcher = MASK_PATTERN.matcher(body);
        int last = 0;
        while (maskMatcher.find()) {
            if (maskMatcher.start() > last) {
                shortenUnmaskedChunk(body.substring(last, maskMatcher.start()), engine, out);
            }
            out.append(body, maskMatcher.start(), maskMatcher.end());
            last = maskMatcher.end();
        }
        if (last < body.length()) {
            shortenUnmaskedChunk(body.substring(last), engine, out);
        }
        return prefix + out;
    }

    private static void shortenUnmaskedChunk(String rawChunk, SpellEngine engine, StringBuilder out) {
        String chunk = PAIR_FLOOD_PATTERN.matcher(rawChunk).replaceAll("$1$1$1");
        int idx = 0;
        while (idx < chunk.length()) {
            char ch = chunk.charAt(idx);
            if (Character.isLetter(ch)) {
                int end = idx + 1;
                while (end < chunk.length() && Character.isLetter(chunk.charAt(end))) {
                    end++;
                }
                String wordTok = chunk.substring(idx, end);
                Optional<String> dictFixed = (engine != null) ? engine.unstretchFloodedWord(wordTok) : Optional.empty();
                if (dictFixed.isPresent()) {
                    out.append(dictFixed.get());
                } else {
                    out.append(collapseFallbackLetterRuns(wordTok));
                }
                idx = end;
            } else if (Character.isWhitespace(ch) || Character.isDigit(ch)) {
                out.append(ch);
                idx++;
            } else {
                int end = idx + 1;
                while (end < chunk.length() && chunk.charAt(end) == ch) {
                    end++;
                }
                int runLen = end - idx;
                int maxKeep = (ch == '.') ? 3 : 2;
                out.append(chunk, idx, idx + Math.min(runLen, maxKeep));
                idx = end;
            }
        }
    }

    /**
     * Fallback letter-run collapser when a flooded word is not resolved by the dictionary.
     */
    public static String collapseFallbackLetterRuns(String word) {
        if (word == null || word.isEmpty()) return word == null ? "" : word;
        int stretchedRuns = 0;
        for (int i = 0; i < word.length(); ) {
            char low = Character.toLowerCase(word.charAt(i));
            int j = i + 1;
            while (j < word.length() && Character.toLowerCase(word.charAt(j)) == low) j++;
            if (j - i >= 3) stretchedRuns++;
            i = j;
        }
        StringBuilder sb = new StringBuilder(word.length());
        boolean prevWasStretchedVowel = false;
        for (int i = 0; i < word.length(); ) {
            char c = word.charAt(i);
            char cLow = Character.toLowerCase(c);
            int j = i + 1;
            while (j < word.length() && Character.toLowerCase(word.charAt(j)) == cLow) j++;
            int runLen = j - i;
            if (runLen <= 2) {
                sb.append(word, i, j);
                prevWasStretchedVowel = false;
            } else {
                boolean vowel = "aeiouäöü".indexOf(cLow) >= 0;
                int keep;
                if (stretchedRuns >= 2) {
                    keep = 1; // Multi-run gibberish ("asdfggggghhhhh") -> collapse cleanly to 1
                } else if (cLow == 'h' && prevWasStretchedVowel) {
                    keep = 1;
                } else {
                    keep = vowel ? 3 : 2;
                }
                sb.append(word, i, i + Math.min(runLen, keep));
                prevWasStretchedVowel = vowel;
            }
            i = j;
        }
        return sb.toString();
    }

    private static boolean[] computeMask(String body) {
        boolean[] masked = new boolean[body.length()];
        Matcher m = MASK_PATTERN.matcher(body);
        while (m.find()) {
            Arrays.fill(masked, m.start(), m.end(), true);
        }
        return masked;
    }

    private static boolean hasMaskedChar(boolean[] masked, int start, int end) {
        for (int i = start; i < end; i++) {
            if (masked[i]) return true;
        }
        return false;
    }
}
