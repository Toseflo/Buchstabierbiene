package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Tokenizes Minecraft chat input while gracefully skipping commands, numbers,
 * emoticons, stretched words, laughs, short acronyms, and player nicknames.
 */
public final class TextTokenizer {
    public record Token(int start, int end, String text) {}

    private static final Pattern MASK_PATTERN = Pattern.compile(
        "https?://\\S+|www\\.\\S+|xaero-waypoint:.*$|<(?:click|hover|color|gradient|rainbow|font|insertion|key|lang|score|selector|nbt):[^>]+>",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern LAUGH_PATTERN = Pattern.compile("^(?:[hj]?[aeo]{1,2}){2,}h?$|^m+u+a*h+a+(?:h+a+)*$|^l+o+l+$|^x+d+$|^h+e+h+e+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MESSAGE_CMD = Pattern.compile("^/(?:g|l|s|sc|tc|pc|ac|staff|tm|teammsg|say|msg|tell|w|whisper|r|reply|me)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Set<String> DYNAMIC_CHAT_COMMANDS = ConcurrentHashMap.newKeySet();

    private TextTokenizer() {}

    /** Registers server-advertised chat commands discovered from Minecraft's Brigadier command tree. */
    public static void setDynamicChatCommands(Collection<String> commands) {
        DYNAMIC_CHAT_COMMANDS.clear();
        if (commands != null) {
            for (String c : commands) {
                if (c != null && !c.isBlank()) {
                    DYNAMIC_CHAT_COMMANDS.add(c.toLowerCase(Locale.ROOT));
                }
            }
        }
    }

    public static void clearDynamicChatCommands() {
        DYNAMIC_CHAT_COMMANDS.clear();
    }

    /**
     * Returns the character index where the actual chat message body starts, or -1 if the input
     * is a non-chat slash command (e.g. "/plot home").
     * Supports built-in chat channels (/g, /l, /s, /sc, /tc, /pc, /ac, /staff, /tm, /teammsg, /say,
     * /msg, /tell, /w, /whisper, /r, /reply, /me) plus any server-advertised Brigadier message commands.
     */
    public static int extractChatBodyStart(String input) {
        if (input == null || input.isBlank()) return -1;
        if (!input.startsWith("/")) return 0;
        var m = MESSAGE_CMD.matcher(input);
        if (m.find()) {
            int scanStart = m.end();
            String cmd = m.group().trim().toLowerCase(Locale.ROOT);
            if (cmd.equals("/msg") || cmd.equals("/tell") || cmd.equals("/w") || cmd.equals("/whisper")) {
                while (scanStart < input.length() && !Character.isWhitespace(input.charAt(scanStart))) {
                    scanStart++;
                }
                while (scanStart < input.length() && Character.isWhitespace(input.charAt(scanStart))) {
                    scanStart++;
                }
            }
            return scanStart < input.length() ? scanStart : -1;
        }
        // Check dynamically discovered Brigadier message commands (e.g. custom server chat channels)
        if (!DYNAMIC_CHAT_COMMANDS.isEmpty()) {
            int sp = input.indexOf(' ');
            if (sp > 1) {
                String cmd = input.substring(1, sp).toLowerCase(Locale.ROOT);
                if (DYNAMIC_CHAT_COMMANDS.contains(cmd)) {
                    int scanStart = sp + 1;
                    while (scanStart < input.length() && Character.isWhitespace(input.charAt(scanStart))) {
                        scanStart++;
                    }
                    return scanStart < input.length() ? scanStart : -1;
                }
            }
        }
        return -1;
    }

    public static List<Token> tokenize(String input) {
        int scanStart = extractChatBodyStart(input);
        if (scanStart < 0) {
            return List.of();
        }

        // Mask URLs, Xaero waypoints, and MiniMessage tags so their technical segments are not tokenized
        boolean[] masked = new boolean[input.length()];
        var maskMatcher = MASK_PATTERN.matcher(input);
        while (maskMatcher.find()) {
            Arrays.fill(masked, maskMatcher.start(), maskMatcher.end(), true);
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
            while (i < len && !masked[i] && (isWordChar(input.charAt(i))
                    || ((input.charAt(i) == '\'' || input.charAt(i) == '’')
                        && i > start && i + 1 < len && Character.isLetter(input.charAt(i + 1))))) {
                char c = input.charAt(i);
                if (Character.isDigit(c)) {
                    hasDigit = true;
                } else if (Character.isLetter(c) && !isStandardLatinLetter(c)) {
                    hasNonLatin = true;
                }
                i++;
            }
            int end = i;
            String word = input.substring(start, end);

            // Skip inline slash-commands mentioned in chat (e.g. "/hsphere", "/plot", "/ai")
            if (start > 0 && input.charAt(start - 1) == '/') {
                continue;
            }
            // Skip fragments split by decorative Unicode symbols/emojis (e.g. "k☠mmt", "t☠ten", "Cha☠squeen007")
            if ((start > 0 && isDecorativeSymbol(input.charAt(start - 1)))
                    || (end < len && isDecorativeSymbol(input.charAt(end)))) {
                continue;
            }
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
     * Generates candidate unstretched forms for chat emphasis words like "sooooo" -> ["so", "soo"],
     * "Hiiiiiiii" -> ["Hi", "Hii"], "helloo" -> ["hello"], "bittee" -> ["bitte"], "neiin" -> ["nein"].
     * Keeps double consonants intact in a third candidate while leaving mid-word "aa"/"ee"/"oo" untouched
     * so real German spelling errors ("Schaaf", "geehn", "immmer") are still caught!
     */
    public static List<String> unstretchCandidates(String word) {
        if (!hasLongRun(word)) {
            return List.of();
        }
        StringBuilder one = new StringBuilder();
        StringBuilder two = new StringBuilder();
        StringBuilder smart = new StringBuilder();
        int i = 0;
        int len = word.length();
        while (i < len) {
            char c = word.charAt(i);
            char low = Character.toLowerCase(c);
            int run = 1;
            while (i + run < len && Character.toLowerCase(word.charAt(i + run)) == low) {
                run++;
            }
            boolean atEnd = (i + run == len);
            one.append(c);
            two.append(c);
            if (run >= 2) {
                two.append(word.charAt(i + 1));
            }
            smart.append(c);
            if (run >= 2 && !isStretchedRun(low, run, atEnd)) {
                smart.append(word.charAt(i + 1));
            }
            i += run;
        }
        List<String> out = new ArrayList<>(3);
        String sSmart = smart.toString();
        String s1 = one.toString();
        String s2 = two.toString();
        if (!sSmart.equalsIgnoreCase(word)) out.add(sSmart);
        if (!s1.equalsIgnoreCase(word) && !out.contains(s1)) out.add(s1);
        if (!s2.equalsIgnoreCase(word) && !out.contains(s2)) out.add(s2);
        return out;
    }

    /**
     * Derives natural short nicknames from online player names (e.g. "AlexCraft99" -> "alex",
     * "MilaQueen07" -> "mila", "LeoPVP" -> "leo", "Archerymaister" -> "archy"/"archi").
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
                addDiminutiveNicknames(base, allowed);
            }
            // Also strip leading digits/symbols and take first alphabetic chunk
            String alpha = lower.replaceAll("^[^a-zäöüß]+", "").replaceAll("[^a-zäöüß].*$", "");
            if (alpha.length() >= 3) {
                allowed.add(alpha);
                addDiminutiveNicknames(alpha, allowed);
            }
        }
        return allowed;
    }

    /**
     * Adds common German/English pet-name diminutives ("-y", "-i", "-ie") derived from the first
     * 4 letters of a longer online player name (e.g. "Archerymaister" -> "archy", "archi", "archie";
     * "Toseflo" -> "tosi", "tosy"). Strictly requires a consonant-ending stem so ordinary short German
     * typos are never accidentally shadowed.
     */
    private static void addDiminutiveNicknames(String stem, Set<String> out) {
        if (stem == null || stem.length() < 6) return;
        String p4 = stem.substring(0, 4);
        if (!p4.matches("[a-zäöü]{4}")) return;
        char c3 = p4.charAt(3);
        boolean c3Vowel = "aeiouäöüy".indexOf(c3) >= 0;
        if (!c3Vowel) {
            out.add(p4 + "y");
            out.add(p4 + "i");
            out.add(p4 + "ie");
        } else if (c3 == 'e' && "aeiouäöüy".indexOf(p4.charAt(2)) < 0) {
            String p3 = p4.substring(0, 3);
            out.add(p3 + "y");
            out.add(p3 + "i");
        }
    }

    private static boolean isStretchedRun(char low, int run, boolean atEnd) {
        boolean isVowel = "aeiouäöü".indexOf(low) >= 0;
        if (!isVowel) {
            // Consonants stretched 3+ times at word end ("neinnn", "mannn") are chat emphasis;
            // mid-word stays at 4+ so real German typos like "immmer" are still caught!
            return run >= 4 || (atEnd && run >= 3);
        }
        if (run >= 3) return true;
        // 2-vowel emphasis: ii, uu, ää, öö, üü anywhere ("neiin", "guute", "suuper", "nachtüü")
        // or any doubled vowel at word end ("dankee", "bittee", "helloo", "achsoo", "jaa", "soo").
        // Mid-word "aa", "ee", "oo" stay at run >= 3 so "Schaaf", "geehn", "Spieelr" are still caught!
        return run == 2 && (atEnd || "iuäöü".indexOf(low) >= 0);
    }

    private static boolean hasLongRun(String word) {
        int i = 0;
        int len = word.length();
        while (i < len) {
            char low = Character.toLowerCase(word.charAt(i));
            int run = 1;
            while (i + run < len && Character.toLowerCase(word.charAt(i + run)) == low) {
                run++;
            }
            if (isStretchedRun(low, run, i + run == len)) {
                return true;
            }
            i += run;
        }
        return false;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c);
    }

    /** Accepts standard ASCII + Western European/German Latin letters, skipping Small-Caps (ɪᴄʜ, ᴏᴋ) and dotless ı bars (ılıılı). */
    private static boolean isStandardLatinLetter(char c) {
        return (c >= 'A' && c <= 'Z')
            || (c >= 'a' && c <= 'z')
            || (c >= '\u00C0' && c <= '\u00FF' && c != '\u00D7' && c != '\u00F7')
            || c == '\u1E9E'; // Capital ẞ
    }

    /** True for non-ASCII decorative symbols/emojis (☠, ★, ❤, ✿...) that split stylized Minecraft chat words. */
    private static boolean isDecorativeSymbol(char c) {
        if (c <= 0x024F || Character.isWhitespace(c)) return false;
        int type = Character.getType(c);
        return type == Character.OTHER_SYMBOL || type == Character.MATH_SYMBOL || type == Character.PRIVATE_USE
            || Character.isSurrogate(c);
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
