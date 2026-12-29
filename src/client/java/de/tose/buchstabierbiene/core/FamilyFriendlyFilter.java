package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gentle, zero-false-positive family-friendly language detector for German/English Minecraft chat.
 * Loads all filter rules from {@code assets/buchstabierbiene/lists/unfriendly_filter.txt} and uses
 * Unicode word boundaries to prevent Scunthorpe false positives (e.g. allows "Kaktus", "Kakao",
 * "wahrscheinlich", "Mist", "dick", "töten", "gestorben").
 */
public final class FamilyFriendlyFilter {
    public record Warning(int start, int end, String matchedWord, String message) {}

    private static final String WB_START = "(?<![\\p{L}\\p{N}])";
    private static final String WB_END = "(?![\\p{L}\\p{N}])";
    private static final Pattern WORD_TOKEN = Pattern.compile("[\\p{L}\\p{N}]+", Pattern.UNICODE_CHARACTER_CLASS);

    private static final Set<String> EXACT_WORDS;
    private static final Pattern PREFIX_STEMS;
    private static final Pattern CONTEXT_PHRASES;

    static {
        Map<String, List<String>> sections = WordLists.loadSectionedLines(
            rel -> FamilyFriendlyFilter.class.getResourceAsStream("/assets/buchstabierbiene/" + rel),
            "lists/unfriendly_filter.txt"
        );
        Set<String> exact = new HashSet<>();
        for (String w : sections.getOrDefault("exact", List.of())) {
            exact.add(normalize(w));
        }
        EXACT_WORDS = Collections.unmodifiableSet(exact);
        PREFIX_STEMS = compileAlternation(sections.getOrDefault("prefixes", List.of()));
        CONTEXT_PHRASES = compileAlternation(sections.getOrDefault("phrases", List.of()));
    }

    private static Pattern compileAlternation(List<String> patterns) {
        if (patterns.isEmpty()) return null;
        String joined = String.join("|", patterns);
        return Pattern.compile(
            WB_START + "(?:" + joined + ")" + WB_END,
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS
        );
    }

    private FamilyFriendlyFilter() {}

    /**
     * Checks a chat message for unfriendly / non-family-friendly words or phrases.
     * Returns the first gentle warning found, or empty if the message is friendly.
     */
    public static Optional<Warning> check(String text) {
        int startOffset = TextTokenizer.extractChatBodyStart(text);
        if (startOffset < 0) {
            return Optional.empty();
        }
        String body = (startOffset == 0) ? text : text.substring(startOffset);

        // 1. Check multi-word insulting phrases first (e.g. "halt die fresse", "du opfer")
        if (CONTEXT_PHRASES != null) {
            Matcher pm = CONTEXT_PHRASES.matcher(body);
            if (pm.find()) {
                return Optional.of(new Warning(
                    startOffset + pm.start(), startOffset + pm.end(), pm.group(),
                    "Das klingt nicht so nett — sag es lieber freundlich!"
                ));
            }
        }

        // 2. Check individual words with Unicode boundaries + gentle normalization (ß->ss, stretched chars to 1 or 2)
        Matcher wm = WORD_TOKEN.matcher(body);
        while (wm.find()) {
            String raw = wm.group();
            String norm = normalize(raw);
            String collapsed1 = collapseRuns(norm, false);
            String collapsed2 = collapseRuns(norm, true);

            boolean hit = EXACT_WORDS.contains(norm) || EXACT_WORDS.contains(collapsed1) || EXACT_WORDS.contains(collapsed2)
                || (PREFIX_STEMS != null && (PREFIX_STEMS.matcher(norm).matches()
                    || PREFIX_STEMS.matcher(collapsed1).matches()
                    || PREFIX_STEMS.matcher(collapsed2).matches()));
            if (hit) {
                return Optional.of(new Warning(
                    startOffset + wm.start(), startOffset + wm.end(), raw,
                    "Psst — sag es lieber freundlich!"
                ));
            }
        }
        return Optional.empty();
    }

    private static String normalize(String word) {
        return word.toLowerCase(Locale.GERMAN).replace("ß", "ss");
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
