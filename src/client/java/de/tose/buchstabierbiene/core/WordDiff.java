package de.tose.buchstabierbiene.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Computes character-level visual diffs between a typed misspelling and a target correction
 * so tricky or changed letters light up with a gentle yellow highlighter in chat and in the Bienen-Heft.
 */
public final class WordDiff {
    public record Segment(String text, boolean changed) {}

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
        if (n != target.length()) {
            // Fallback for rare Unicode characters whose lowercase expands in UTF-16 length (e.g. U+0130)
            return List.of(new Segment(target, true));
        }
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
}
