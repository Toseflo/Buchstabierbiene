package de.tose.buchstabierbiene.core;

import java.util.*;

/**
 * Computes character-level visual diffs and generates pedagogically accurate,
 * short German elementary-school spelling tips (Klasse 1-4) using real character alignment.
 */
public final class WordDiff {
    public record Segment(String text, boolean changed) {}

    private record EditOp(char type, char from, char to, int targetPos) {} // 'M' match, 'S' sub, 'I' ins, 'D' del

    /** Concrete, child-friendly German Eselsbrücken (2-4 words, zero grammar jargon!). */
    private static final Map<String, String> KID_ESELSBRUECKEN = Map.ofEntries(
        Map.entry("häusern", "wie Haus!"),
        Map.entry("häuser", "wie Haus!"),
        Map.entry("bettwäsche", "wie waschen!"),
        Map.entry("wäsche", "wie waschen!"),
        Map.entry("gibt", "wie geben!"),
        Map.entry("hund", "wie Hunde!"),
        Map.entry("hand", "wie Hände!"),
        Map.entry("kind", "wie Kinder!"),
        Map.entry("freund", "wie Freunde!"),
        Map.entry("fällt", "wie fallen!"),
        Map.entry("hält", "wie halten!"),
        Map.entry("unterwegs", "wie Weg!"),
        Map.entry("eingesperrt", "wie sperren!"),
        Map.entry("gesperrt", "wie sperren!"),
        Map.entry("bewohner", "mit leisem h!"),
        Map.entry("wohnen", "mit leisem h!"),
        Map.entry("kohle", "mit leisem h!"),
        Map.entry("fahren", "mit leisem h!"),
        Map.entry("viel", "mit v und ie!"),
        Map.entry("vielleicht", "mit v und ie!"),
        Map.entry("bevor", "mit v statt f!")
    );

    private WordDiff() {}

    /**
     * Computes visual diff segments of {@code target} compared to {@code source}.
     * Characters that were changed or inserted in {@code target} are marked {@code changed = true}.
     */
    public static List<Segment> diff(String source, String target) {
        if (source == null || source.isEmpty() || target == null || target.isEmpty()) {
            return target == null || target.isEmpty() ? List.of() : List.of(new Segment(target, true));
        }
        String sLow = source.toLowerCase(Locale.GERMAN);
        String tLow = target.toLowerCase(Locale.GERMAN);

        // Pure capitalization difference (e.g. "schule" -> "Schule"): highlight the differing case letters!
        if (sLow.equals(tLow) && source.length() == target.length()) {
            List<Segment> segs = new ArrayList<>();
            int idx = 0;
            while (idx < target.length()) {
                boolean ch = source.charAt(idx) != target.charAt(idx);
                int start = idx;
                while (idx < target.length() && (source.charAt(idx) != target.charAt(idx)) == ch) {
                    idx++;
                }
                segs.add(new Segment(target.substring(start, idx), ch));
            }
            return segs;
        }

        int m = sLow.length();
        int n = tLow.length();
        int[][] dp = new int[m + 1][n + 1];
        for (int i = 1; i <= m; i++) {
            for (int j = 1; j <= n; j++) {
                if (sLow.charAt(i - 1) == tLow.charAt(j - 1)) {
                    dp[i][j] = dp[i - 1][j - 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i - 1][j], dp[i][j - 1]);
                }
            }
        }

        boolean[] matched = new boolean[n];
        int i = m, j = n;
        while (i > 0 && j > 0) {
            if (sLow.charAt(i - 1) == tLow.charAt(j - 1)) {
                matched[j - 1] = true;
                i--;
                j--;
            } else if (dp[i - 1][j] >= dp[i][j - 1]) {
                i--;
            } else {
                j--;
            }
        }

        List<Segment> segments = new ArrayList<>();
        int idx = 0;
        while (idx < n) {
            boolean ch = !matched[idx];
            int start = idx;
            while (idx < n && (!matched[idx]) == ch) {
                idx++;
            }
            segments.add(new Segment(target.substring(start, idx), ch));
        }
        return segments;
    }

    /**
     * Generates a pedagogically sound, child-friendly German spelling tip based on the
     * actual aligned character edits between {@code typed} and {@code correction}.
     */
    public static String explainTip(String typed, String correction, boolean joinedCompound) {
        if (typed == null || correction == null) return "";
        String s = typed.toLowerCase(Locale.GERMAN).trim();
        String t = correction.toLowerCase(Locale.GERMAN).trim();

        // Pure capitalization difference
        if (s.equals(t)) {
            if (!typed.equals(correction) && !correction.isEmpty()) {
                return Character.isUpperCase(correction.charAt(0)) ? "Groß schreiben!" : "Klein schreiben!";
            }
            return "";
        }

        List<String> hints = new ArrayList<>();

        if (joinedCompound) {
            hints.add("Zusammen schreiben");
        } else if (t.contains(" ") && !s.contains(" ")) {
            return "Getrennt schreiben!";
        } else if (KID_ESELSBRUECKEN.containsKey(t)) {
            return capitalizeFirst(KID_ESELSBRUECKEN.get(t));
        }

        // Compute true Levenshtein alignment so every rule checks REAL local edits, never unrelated letters!
        List<EditOp> ops = align(s, t);
        boolean[] targetChanged = new boolean[t.length()];
        int insertions = 0;
        int deletions = 0;
        Set<String> subs = new HashSet<>();

        for (EditOp op : ops) {
            if (op.type == 'S') {
                if (op.targetPos >= 0 && op.targetPos < t.length()) targetChanged[op.targetPos] = true;
                subs.add(op.from + "->" + op.to);
            } else if (op.type == 'I') {
                if (op.targetPos >= 0 && op.targetPos < t.length()) targetChanged[op.targetPos] = true;
                insertions++;
            } else if (op.type == 'D') {
                deletions++;
            }
        }

        // 1. Plain, everyday child-friendly tips (zero grammar jargon!)
        if (hasChangedPattern(t, targetChanged, "äu") && s.contains("eu")) {
            hints.add("mit äu statt eu");
        } else if (subs.contains("e->ä")) {
            hints.add("mit ä statt e");
        } else if (subs.contains("a->ä")) {
            hints.add("mit ä statt a");
        } else if (subs.contains("o->ö")) {
            hints.add("mit ö statt o");
        } else if (subs.contains("u->ü")) {
            hints.add("mit ü statt u");
        }

        if (subs.contains("f->v")) {
            hints.add("mit v statt f");
        } else if (subs.contains("w->v")) {
            hints.add("mit v statt w");
        }

        // Check "sch" BEFORE "ch" so "shule -> Schule" NEVER says "mit ch"!
        if (hasChangedPattern(t, targetChanged, "sch")) {
            hints.add("mit sch");
        } else if (hasChangedPatternNotInSch(t, targetChanged, "ch")) {
            hints.add("mit ch");
        }

        if (hasChangedPattern(t, targetChanged, "ie") && isInsertedOrChangedEAfterI(ops, t)) {
            hints.add("mit ie");
        }
        if (hasChangedPattern(t, targetChanged, "ck")) {
            hints.add("mit ck");
        }
        if (hasChangedPattern(t, targetChanged, "tz")) {
            hints.add("mit tz");
        } else if (subs.contains("s->z")) {
            hints.add("mit z statt s");
        }
        if (subs.contains("s->ß") || hasChangedPattern(t, targetChanged, "ß")) {
            hints.add("mit ß");
        }
        if (subs.contains("p->b")) {
            hints.add("mit b statt p");
        }
        if (subs.contains("t->d")) {
            hints.add("mit d statt t");
        } else if (subs.contains("d->t")) {
            hints.add("mit t statt d");
        }
        if (subs.contains("k->g")) {
            hints.add("mit g statt k");
        }
        if (hasChangedPattern(t, targetChanged, "ei") && subs.contains("a->e")) {
            hints.add("mit ei statt ai");
        }
        if (subs.contains("n->m")) {
            hints.add("mit m statt n");
        }

        // 2. True doubled consonant inserted (e.g. bekomen -> bekommen, kaput -> kaputt)
        if (hints.isEmpty()) {
            char dbl = findInsertedDouble(ops, t);
            if (dbl != 0) {
                hints.add("mit Doppel-" + dbl + "!");
            }
        }

        // 3. True silent h: plain child-friendly "Mit leisem h!"
        if (hints.isEmpty() && hasTrueSilentH(ops, t)) {
            hints.add("mit leisem h");
        }

        // 4. Clean singular/plural fallback (leave empty rather than generic "Schau genau hin!")
        if (hints.isEmpty()) {
            if (deletions == 1 && insertions == 0 && subs.isEmpty()) {
                hints.add("Ein Buchstabe zu viel");
            } else if (insertions == 1 && deletions == 0 && subs.isEmpty()) {
                hints.add("Da fehlt ein Buchstabe");
            } else {
                return "";
            }
        }

        if (hints.size() == 1) {
            String h = hints.get(0);
            return capitalizeFirst(h) + (h.endsWith("!") ? "" : "!");
        }
        return capitalizeFirst(hints.get(0)) + " & " + hints.get(1) + "!";
    }

    private static String capitalizeFirst(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static List<EditOp> align(String s, String t) {
        int m = s.length();
        int n = t.length();
        int[][] dp = new int[m + 1][n + 1];
        for (int i = 0; i <= m; i++) dp[i][0] = i;
        for (int j = 0; j <= n; j++) dp[0][j] = j;

        for (int i = 1; i <= m; i++) {
            for (int j = 1; j <= n; j++) {
                int cost = (s.charAt(i - 1) == t.charAt(j - 1)) ? 0 : 1;
                dp[i][j] = Math.min(dp[i - 1][j - 1] + cost, Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1));
            }
        }

        List<EditOp> ops = new ArrayList<>();
        int i = m, j = n;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && s.charAt(i - 1) == t.charAt(j - 1) && dp[i][j] == dp[i - 1][j - 1]) {
                ops.add(new EditOp('M', s.charAt(i - 1), t.charAt(j - 1), j - 1));
                i--;
                j--;
            } else if (i > 0 && j > 0 && dp[i][j] == dp[i - 1][j - 1] + 1) {
                ops.add(new EditOp('S', s.charAt(i - 1), t.charAt(j - 1), j - 1));
                i--;
                j--;
            } else if (j > 0 && dp[i][j] == dp[i][j - 1] + 1) {
                ops.add(new EditOp('I', '\0', t.charAt(j - 1), j - 1));
                j--;
            } else {
                ops.add(new EditOp('D', s.charAt(i - 1), '\0', -1));
                i--;
            }
        }
        Collections.reverse(ops);
        return ops;
    }

    private static boolean hasChangedPattern(String t, boolean[] changed, String pattern) {
        int idx = t.indexOf(pattern);
        while (idx >= 0) {
            for (int k = idx; k < idx + pattern.length(); k++) {
                if (changed[k]) return true;
            }
            idx = t.indexOf(pattern, idx + 1);
        }
        return false;
    }

    private static boolean hasChangedPatternNotInSch(String t, boolean[] changed, String pattern) {
        int idx = t.indexOf(pattern);
        while (idx >= 0) {
            boolean isSch = (idx > 0 && t.charAt(idx - 1) == 's');
            if (!isSch) {
                for (int k = idx; k < idx + pattern.length(); k++) {
                    if (changed[k]) return true;
                }
            }
            idx = t.indexOf(pattern, idx + 1);
        }
        return false;
    }

    private static boolean isInsertedOrChangedEAfterI(List<EditOp> ops, String t) {
        for (EditOp op : ops) {
            if ((op.type == 'I' || op.type == 'S') && op.to == 'e' && op.targetPos > 0 && t.charAt(op.targetPos - 1) == 'i') {
                return true;
            }
        }
        return false;
    }

    private static char findInsertedDouble(List<EditOp> ops, String t) {
        for (EditOp op : ops) {
            if (op.type == 'I' && Character.isLetter(op.to)) {
                int p = op.targetPos;
                boolean samePrev = p > 0 && t.charAt(p - 1) == op.to;
                boolean sameNext = p + 1 < t.length() && t.charAt(p + 1) == op.to;
                if (samePrev || sameNext) {
                    return op.to;
                }
            }
        }
        return 0;
    }

    private static boolean hasTrueSilentH(List<EditOp> ops, String t) {
        for (EditOp op : ops) {
            if (op.type == 'I' && op.to == 'h') {
                int p = op.targetPos;
                if (p <= 0) continue; // Word-initial h is NEVER a Dehnungs-h ("Haus", "hallo")!
                char prev = t.charAt(p - 1);
                if (!isVowel(prev)) continue; // Must follow a vowel (excludes ch, sch, ph, th)!
                if (p + 1 < t.length()) {
                    char next = t.charAt(p + 1);
                    if ("lmnraeiouäöü".indexOf(next) >= 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isVowel(char c) {
        return "aeiouäöü".indexOf(c) >= 0;
    }
}
