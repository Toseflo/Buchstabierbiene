package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Tokenizes Minecraft chat input while gracefully skipping commands, numbers,
 * emoticons, stretched words, laughs, short acronyms, and player nicknames.
 */
public final class TextTokenizer {
    public record Token(int start, int end, String text) {}

    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+|www\\.\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern LAUGH_PATTERN = Pattern.compile("^(?:[hjm]?[aeo]{1,2}){2,}h?$|^l+o+l+$|^x+d+$|^h+e+h+e+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MESSAGE_CMD = Pattern.compile("^/(?:g|msg|tell|w|r|reply|me)\\s+", Pattern.CASE_INSENSITIVE);

    private TextTokenizer() {}

    public static List<Token> tokenize(String input) {
        if (input == null || input.isBlank()) {
            return List.of();
        }
        int scanStart = 0;
        if (input.startsWith("/")) {
            var m = MESSAGE_CMD.matcher(input);
            if (!m.find()) {
                return List.of(); // Regular command like /plot home
            }
            scanStart = m.end();
            // For /msg <player> <text> or /tell <player> <text>, skip recipient name too
            String cmd = m.group().trim().toLowerCase(Locale.ROOT);
            if (cmd.equals("/msg") || cmd.equals("/tell") || cmd.equals("/w")) {
                while (scanStart < input.length() && !Character.isWhitespace(input.charAt(scanStart))) {
                    scanStart++;
                }
            }
        }

        // Mask URLs so their segments are not tokenized
        boolean[] masked = new boolean[input.length()];
        var urlMatcher = URL_PATTERN.matcher(input);
        while (urlMatcher.find()) {
            Arrays.fill(masked, urlMatcher.start(), urlMatcher.end(), true);
        }

        List<Token> tokens = new ArrayList<>();
        int i = scanStart;
        int len = input.length();
        while (i < len) {
            if (masked[i] || !isWordChar(input.charAt(i))) {
                i++;
                continue;
            }
            int start = i;
            boolean hasDigit = false;
            boolean hasNonLatin = false;
            while (i < len && !masked[i] && isWordChar(input.charAt(i))) {
                char c = input.charAt(i);
                if (Character.isDigit(c)) {
                    hasDigit = true;
                } else if (Character.isLetter(c) && Character.UnicodeScript.of(c) != Character.UnicodeScript.LATIN) {
                    hasNonLatin = true;
                }
                i++;
            }
            int end = i;
            String word = input.substring(start, end);

            // Skip single letters, pure numbers, alphanumeric tokens (usernames/coords), non-Latin scripts
            if (word.length() < 2 || hasDigit || hasNonLatin) {
                continue;
            }
            // Skip short ALL-CAPS acronyms (AFK, PVP, TNT, OMG, WTF), but still check longer shouted words (HESLIG, GESBERT)
            if (word.length() <= 4 && isAllUpper(word)) {
                continue;
            }
            // Skip laughs like jajaja, haha, lolll, xDDDD
            if (LAUGH_PATTERN.matcher(word).matches()) {
                continue;
            }

            tokens.add(new Token(start, end, word));
        }
        return tokens;
    }

    /**
     * Generates candidate unstretched forms for chat words like "sooooo" -> ["so", "soo"],
     * "Hiiiiiiii" -> ["Hi", "Hii"], "HILFEEEE" -> ["HILFE"].
     */
    public static List<String> unstretchCandidates(String word) {
        if (!hasLongRun(word)) {
            return List.of();
        }
        StringBuilder one = new StringBuilder();
        StringBuilder two = new StringBuilder();
        int i = 0;
        while (i < word.length()) {
            char c = word.charAt(i);
            int run = 1;
            while (i + run < word.length() && Character.toLowerCase(word.charAt(i + run)) == Character.toLowerCase(c)) {
                run++;
            }
            one.append(c);
            two.append(c);
            if (run >= 2) {
                two.append(word.charAt(i + 1));
            }
            i += run;
        }
        List<String> out = new ArrayList<>(2);
        String s1 = one.toString();
        String s2 = two.toString();
        if (!s1.equalsIgnoreCase(word)) out.add(s1);
        if (!s2.equalsIgnoreCase(word) && !s2.equalsIgnoreCase(s1)) out.add(s2);
        return out;
    }

    /**
     * Derives natural short nicknames from online player names (e.g. "Toseflo96" -> "tose",
     * "Chaosqueen007" -> "chaos", "DREAM565652" -> "dream", "ClementPVP" -> "clement").
     */
    public static Set<String> expandPlayerNicknames(Collection<String> playerNames) {
        Set<String> allowed = new HashSet<>();
        for (String raw : playerNames) {
            if (raw == null || raw.isBlank()) continue;
            String lower = raw.toLowerCase(Locale.GERMAN);
            allowed.add(lower);

            // Strip trailing digits and common gaming suffixes
            String base = lower.replaceAll("[0-9_]+$", "")
                .replaceAll("(pvp|mc|yt|tv|hd|lp|xd|queen|king|hero|flo|boy|girl)$", "");
            if (base.length() >= 3) {
                allowed.add(base);
            }
            // Also strip leading digits/symbols and take first alphabetic chunk
            String alpha = lower.replaceAll("^[^a-zäöüß]+", "").replaceAll("[^a-zäöüß].*$", "");
            if (alpha.length() >= 3) {
                allowed.add(alpha);
            }
        }
        return allowed;
    }

    private static boolean hasLongRun(String word) {
        int run = 1;
        for (int i = 1; i < word.length(); i++) {
            char cur = Character.toLowerCase(word.charAt(i));
            if (cur == Character.toLowerCase(word.charAt(i - 1))) {
                run++;
                boolean isVowel = "aeiouäöü".indexOf(cur) >= 0;
                // Vowels stretched 3+ times ("sooo", "jaaa") are chat emphasis; consonants only at 4+ so "immmer"/"schwimmm" are still caught!
                if ((isVowel && run >= 3) || (!isVowel && run >= 4)) return true;
            } else {
                run = 1;
            }
        }
        return false;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c);
    }

    private static boolean isAllUpper(String s) {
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
}
