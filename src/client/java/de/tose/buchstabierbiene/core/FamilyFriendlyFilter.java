package de.tose.buchstabierbiene.core;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gentle, zero-false-positive family-friendly language detector for German/English Minecraft chat.
 * Uses Unicode word boundaries and context phrases to avoid Scunthorpe false positives
 * (e.g. allows "töten", "gestorben", "Mist", "dick", "Kaktus", "Kakao", "wahrscheinlich", "kok", "sik").
 */
public final class FamilyFriendlyFilter {
    public record Warning(int start, int end, String matchedWord, String message) {}

    private static final String WB_START = "(?<![\\p{L}\\p{N}])";
    private static final String WB_END = "(?![\\p{L}\\p{N}])";

    private static final Set<String> EXACT_WORDS = Set.of(
        // DE: harte Fäkal-/Vulgärsprache & eindeutige Beleidigungen (nach ß -> ss)
        "arsch", "arschloch", "arschloecher", "arschlöcher", "arschgeige", "arschgesicht", "arschkrampe",
        "bastard", "bastarde",
        "drecksack", "drecksau", "dreckssau", "dreckschwein",
        "fotze", "fotzen",
        "hure", "huren", "hurensohn", "hurensöhne", "hurensoehne",
        "missgeburt", "missgeburten",
        "miststück", "miststueck",
        "nutte", "nutten",
        "pisser", "pisse", "pissen",
        "schlampe", "schlampen",
        "spast", "spasti", "spastis", "spasten",
        "vollidiot", "vollidioten",
        "wixer", "wixxer",
        "nazi", "nazis", "hitler",
        // DE: milde Fäkalstufe (nur exakte Wörter, niemals Substring wegen Kaktus/Kakao!)
        "kack", "kacke", "kacken", "kake", "kak",
        // EN: eindeutige Profanity & Abkürzungen
        "wtf", "stfu", "kys",
        "fck", "fuk", "fkn",
        "shit", "shits", "shitty", "bullshit", "schit",
        "bitch", "bitches", "bitchy",
        "cunt", "cunts",
        "asshole", "assholes", "dumbass", "jackass",
        "whore", "whores", "slut", "sluts", "wanker",
        "motherfucker", "motherfuckers", "mofo"
    );

    private static final Pattern PREFIX_STEMS = Pattern.compile(
        WB_START + "(?:"
            + "scheiss\\p{L}*"
            + "|beschissen\\p{L}*"
            + "|fick\\p{L}*"
            + "|gefickt\\p{L}*"
            + "|verfickt\\p{L}*"
            + "|wichs\\p{L}*"
            + "|wixx\\p{L}*"
            + "|hurensohn\\p{L}*"
            + "|kack(?:noob|spiel|kopf|bratze|lappen|haufen)\\p{L}*"
            + "|fuck\\p{L}*"
            + ")" + WB_END,
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS
    );

    private static final Pattern CONTEXT_PHRASES = Pattern.compile(
        WB_START + "(?:"
            + "halt(?:\\s+mal)?\\s+(?:deine|die)\\s+(?:fresse|schnauze)"
            + "|(?:auf|in)\\s+die\\s+fresse"
            + "|fresse\\s+halten"
            + "|verpiss\\s+dich"
            + "|leck\\s+mich(?:\\s+am\\s+arsch)?"
            + "|du\\s+(?:bist\\s+(?:ein\\s+)?)?(?:opfer|idiot|depp|trottel|blödmann|bloedmann|dummkopf|penner|hurensohn|arschloch|spast|spasti|missgeburt|bastard)"
            + "|(?:bring\\s+dich\\s+um|töte\\s+dich|toete\\s+dich)"
            + ")" + WB_END,
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS
    );

    private static final Pattern WORD_TOKEN = Pattern.compile("[\\p{L}\\p{N}]+", Pattern.UNICODE_CHARACTER_CLASS);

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
        Matcher pm = CONTEXT_PHRASES.matcher(body);
        if (pm.find()) {
            return Optional.of(new Warning(
                startOffset + pm.start(), startOffset + pm.end(), pm.group(),
                "Das klingt nicht so nett — sag es lieber freundlich!"
            ));
        }

        // 2. Check individual words with Unicode boundaries + gentle normalization (ß->ss, stretched chars)
        Matcher wm = WORD_TOKEN.matcher(body);
        while (wm.find()) {
            String raw = wm.group();
            String norm = normalize(raw);
            String unstretched = collapseRuns(norm);

            if (EXACT_WORDS.contains(norm) || EXACT_WORDS.contains(unstretched)
                || PREFIX_STEMS.matcher(norm).matches() || PREFIX_STEMS.matcher(unstretched).matches()) {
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

    /** Reduces runs of 3+ identical characters to 1 or 2 (e.g. "fuuuuck" -> "fuck"). */
    private static String collapseRuns(String word) {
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
            if (run == 2) {
                sb.append(c);
            }
            i += run;
        }
        return sb.toString();
    }
}
