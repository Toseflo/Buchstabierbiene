package de.tose.buchstabierbiene.core;

import java.util.*;

/**
 * Computes character-level visual diffs and generates pedagogically sound, calm German
 * elementary-school spelling strategy tips (FRESCH method, Klasse 1-4):
 * - Ableiten ("kommt von Haus", "kommt von waschen", "kommt von fallen", "kommt von sperren")
 * - Verlängern ("Verlängere: Hunde", "Verlängere: Berge", "Verlängere: Wälder", "Verlängere: geben")
 * - Merkstellen ("Merkwort mit v", "mit stummem h", "langes i = ie", "mit Doppel-l", "mit ck/tz/ß", "Endung -ig")
 *
 * 100% general rule-driven via {@link WordLookup} (no hardcoded word-tip maps!), with 5 morphological
 * guards against false derivations and zero filler noise on pure typos.
 */
public final class WordDiff {
    public record Segment(String text, boolean changed) {}

    /** Dictionary & frequency bridge for automatic FRESCH morphological derivation and extension. */
    public interface WordLookup {
        boolean exists(String word);
        Optional<String> canonical(String lower);
        int frequencyRank(String word);
        default List<String> roots(String word) { return List.of(); }
    }

    private record EditOp(char type, char from, char to, int targetPos) {} // 'M' match, 'S' sub, 'I' ins, 'D' del

    private static final String[] UMLAUT_SUFFIXES = {
        "ern", "chen", "lein", "lich", "isch", "er", "en", "es", "em", "ig", "st", "e", "t"
    };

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

    public static String explainTip(String typed, String correction, boolean joinedCompound) {
        return explainTip(typed, correction, joinedCompound, null);
    }

    /**
     * Generates a calm, pedagogically accurate FRESCH strategy tip, or {@code ""} for pure typos
     * where the yellow diff highlight already speaks for itself.
     */
    public static String explainTip(String typed, String correction, boolean joinedCompound, WordLookup lookup) {
        if (typed == null || correction == null) return "";
        String s = typed.toLowerCase(Locale.GERMAN).trim();
        String t = correction.toLowerCase(Locale.GERMAN).trim();

        // 1. Pure capitalization difference
        if (s.equals(t)) {
            if (!typed.equals(correction) && !correction.isEmpty()) {
                return Character.isUpperCase(correction.charAt(0)) ? "Groß schreiben" : "Klein schreiben";
            }
            return "";
        }

        // 2. Compound joining / splitting
        if (joinedCompound) {
            return "Zusammen schreiben";
        }
        if (t.contains(" ") && !s.contains(" ")) {
            return "Getrennt schreiben";
        }

        boolean targetIsCapitalized = !correction.isEmpty() && Character.isUpperCase(correction.charAt(0));
        List<EditOp> ops = align(s, t);
        boolean[] targetChanged = new boolean[t.length()];
        Set<String> subs = new HashSet<>();

        for (EditOp op : ops) {
            if (op.type == 'S') {
                if (op.targetPos >= 0 && op.targetPos < t.length()) targetChanged[op.targetPos] = true;
                subs.add(op.from + "->" + op.to);
            } else if (op.type == 'I') {
                if (op.targetPos >= 0 && op.targetPos < t.length()) targetChanged[op.targetPos] = true;
            }
        }

        // 3. Automatic FRESCH morphological strategies (Verlängern & Ableiten) when lookup is available
        if (lookup != null) {
            String extended = tryDeriveAuslautExtension(t, correction, targetIsCapitalized, ops, lookup);
            if (extended != null) {
                return "Verlängere: " + extended;
            }
            String derived = tryDeriveUmlautOrRoot(s, t, correction, ops, targetChanged, subs, lookup);
            if (derived != null) {
                return "kommt von " + derived;
            }
        }

        // 4. Genuine FRESCH Merkstellen & orthographic rules (positive phrasing, no filler!)
        List<String> hints = new ArrayList<>(2);

        if (s.endsWith("ich") && t.endsWith("ig")) {
            hints.add("Endung -ig");
        }
        if (hasChangedPattern(t, targetChanged, "äu") && s.contains("eu")) {
            hints.add("mit äu (Ableiten)");
        }
        if (subs.contains("f->v") || subs.contains("w->v")) {
            hints.add("Merkwort mit v");
        }
        if (hasChangedPattern(t, targetChanged, "ie") && isInsertedOrChangedEAfterI(ops, t)) {
            hints.add("langes i = ie");
        }
        if (hasTrueSilentH(ops, t)) {
            hints.add("mit stummem h");
        }
        if (hasChangedPattern(t, targetChanged, "ck")) {
            hints.add("mit ck");
        }
        if (hasChangedPattern(t, targetChanged, "tz")) {
            hints.add("mit tz");
        }
        if (subs.contains("s->ß") || hasChangedPattern(t, targetChanged, "ß")) {
            hints.add("mit ß");
        }
        if (hints.isEmpty()) {
            char dbl = findInsertedDouble(ops, t);
            if (dbl != 0) {
                hints.add("mit Doppel-" + dbl);
            }
        }

        if (hints.isEmpty()) {
            return "";
        }
        if (hints.size() == 1) {
            return hints.get(0);
        }
        return hints.get(0) + " · " + hints.get(1);
    }

    /**
     * FRESCH Strategie "Verlängern": automatically finds the extended plural/inflected form
     * for German Auslautverhärtung (t->d, p->b, k->g) at word end or before verb -t/-st,
     * protected by all 5 anti-false-derivation guards.
     */
    private static String tryDeriveAuslautExtension(String t, String origCorrection, boolean isNoun, List<EditOp> ops, WordLookup lookup) {
        // Guard 2: Minimum length >= 4 (3-letter exception ONLY for capitalized nouns like Tag, Weg, Rad, Zug)
        if (t.length() < 3 || (t.length() == 3 && !isNoun)) return null;

        // Case A: Word-final devoicing (Hund -> Hunde, Kind -> Kinder, Hand -> Hände, Wald -> Wälder, Rad -> Räder, Berg -> Berge)
        int endPos = t.length() - 1;
        boolean finalAuslaut = false;
        for (EditOp op : ops) {
            if (op.type == 'S' && op.targetPos == endPos && isAuslautSub(op.from, op.to)) {
                finalAuslaut = true;
                break;
            }
        }
        if (finalAuslaut) {
            // Prefer modern umlauted or "-er" plurals (Gründe, Züge, Wälder, Felder, Bilder, Kinder) over archaic dative-singular "-e" (Grunde, Zuge, Walde, Felde)!
            List<String> primaryPlurals = new ArrayList<>();
            primaryPlurals.add(t + "er");
            String umlauted = umlautLastStemVowel(t);
            if (umlauted != null) {
                primaryPlurals.add(umlauted + "e");
                primaryPlurals.add(umlauted + "er");
            }
            if (isNoun) {
                String modernPlural = pickBestConsistentCandidate(primaryPlurals, true, true, false, t, origCorrection, lookup);
                if (modernPlural != null) {
                    return modernPlural;
                }
            }
            List<String> regularExtensions = List.of(t + "e", t + "en");
            return pickBestConsistentCandidate(regularExtensions, isNoun, true, false, t, origCorrection, lookup);
        }

        // Case B: Verb medial devoicing right before -t / -st / -s (bleibt -> bleiben, sagt -> sagen, gibt -> geben, unterwegs -> Weg)
        for (EditOp op : ops) {
            if (op.type == 'S' && isAuslautSub(op.from, op.to)) {
                String tail = t.substring(op.targetPos + 1);
                if (tail.equals("t") || tail.equals("st")) {
                    String stem = t.substring(0, op.targetPos + 1);
                    if (stem.length() >= 3) {
                        List<String> verbCands = new ArrayList<>();
                        verbCands.add(stem + "en");
                        // Strong i/e alternation (gibt -> geben)
                        int lastI = stem.lastIndexOf('i');
                        if (lastI > 0 && !(lastI + 1 < stem.length() && stem.charAt(lastI + 1) == 'e')) {
                            verbCands.add(stem.substring(0, lastI) + "e" + stem.substring(lastI + 1) + "en");
                        }
                        String bestVerb = pickBestConsistentCandidate(verbCands, false, true, true, t, origCorrection, lookup);
                        if (bestVerb != null) return bestVerb;
                    }
                } else if (tail.equals("s") && t.length() >= 6) {
                    // Adverbial genitive -s on noun stem (e.g. "unterwegs" -> "Weg", treated via Ableiten below)
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * FRESCH Strategie "Ableiten": automatically derives base word for Umlaut errors (eu->äu, e->ä, a->ä),
     * adverbial compounds ("unterwegs" -> "Weg"), and regular participles ("gesperrt" -> "sperren").
     */
    private static String tryDeriveUmlautOrRoot(
        String s, String t, String origCorrection,
        List<EditOp> ops, boolean[] targetChanged, Set<String> subs, WordLookup lookup
    ) {
        if (t.length() < 4) return null;

        // 1. Adverbial -s with Auslaut error (e.g. "unterweks" -> "unterwegs" -> "Weg")
        for (EditOp op : ops) {
            if (op.type == 'S' && isAuslautSub(op.from, op.to) && op.targetPos == t.length() - 2 && t.endsWith("s")) {
                String withoutS = t.substring(0, t.length() - 1);
                for (int split = Math.max(3, withoutS.length() - 5); split <= withoutS.length() - 3; split++) {
                    String right = withoutS.substring(split);
                    if (lookup.frequencyRank(right) >= 5_000) continue;
                    Optional<String> canon = lookup.canonical(right);
                    if (canon.isPresent() && Character.isUpperCase(canon.get().charAt(0))) {
                        return canon.get();
                    }
                    String capRight = Character.toUpperCase(right.charAt(0)) + right.substring(1);
                    if (lookup.exists(capRight) && lookup.roots(capRight).contains(capRight)) {
                        return capRight;
                    }
                }
            }
        }

        // 2. Participle / prefixed verb derivation via Hunspell getRoots + regular ge-...-t morphology
        //    (e.g. "gesbert" -> "gesperrt" -> "sperren", "eingesbert" -> "eingesperrt" -> "sperren")
        boolean targetIsCap = !origCorrection.isEmpty() && Character.isUpperCase(origCorrection.charAt(0));
        if (!targetIsCap
                && (subs.contains("b->p") || subs.contains("d->t") || subs.contains("g->k") || findInsertedDouble(ops, t) != 0)
                && (t.startsWith("ge") || t.contains("ge"))) {
            for (String root : lookup.roots(origCorrection)) {
                String rLow = root.toLowerCase(Locale.GERMAN);
                if (!rLow.equals(t) && rLow.endsWith("en") && rLow.length() >= 5
                        && lookup.frequencyRank(rLow) < 25_000 && lookup.roots(rLow).contains(rLow)) {
                    return rLow;
                }
            }
            if (t.endsWith("t")) {
                int geIdx = t.startsWith("ge") ? 0 : t.indexOf("ge", 2);
                if (geIdx >= 0 && geIdx <= 8) {
                    String prefix = t.substring(0, geIdx);
                    if (prefix.isEmpty() || isSeparableVerbPrefix(prefix)) {
                        String stem = t.substring(geIdx + 2, t.length() - 1);
                        if (stem.endsWith("e") && stem.length() >= 5) {
                            stem = stem.substring(0, stem.length() - 1);
                        }
                        if (stem.length() >= 4) {
                            String inf = stem + "en";
                            if (!inf.equals(t) && lookup.exists(inf)
                                    && lookup.frequencyRank(inf) < 25_000 && lookup.roots(inf).contains(inf)) {
                                return inf;
                            }
                        }
                    }
                }
            }
        }

        // 2b. Irregular German superlative "nächst..." -> "nah" (prevents false derivation "nach")
        if ((subs.contains("e->ä") || subs.contains("a->ä")) && t.contains("nächst")) {
            return "nah";
        }

        // 2c. If the word already has a strictly shorter singular/lemma that ITSELF keeps ä/äu
        //     (e.g. "Bären" -> "Bär", "Geräte" -> "Gerät"), derive that true singular instead of stripping umlaut!
        if (hasChangedPattern(t, targetChanged, "äu") || subs.contains("e->ä") || subs.contains("a->ä")) {
            for (String root : lookup.roots(origCorrection)) {
                if (root.length() >= 3 && root.length() < origCorrection.length()
                        && (root.indexOf('ä') >= 0 || root.indexOf('Ä') >= 0)
                        && lookup.frequencyRank(root) < 45_000) {
                    return root;
                }
            }
            if (targetIsCap) {
                for (String plSuf : new String[]{"en", "e", "er"}) {
                    if (origCorrection.endsWith(plSuf) && origCorrection.length() - plSuf.length() >= 3) {
                        String umlSing = origCorrection.substring(0, origCorrection.length() - plSuf.length());
                        if ((umlSing.indexOf('ä') >= 0 || umlSing.indexOf('Ä') >= 0)
                                && lookup.exists(umlSing)
                                && lookup.frequencyRank(umlSing) < 45_000
                                && lookup.roots(umlSing).stream().anyMatch(r -> !r.isEmpty() && Character.isUpperCase(r.charAt(0)))) {
                            return umlSing;
                        }
                    }
                }
            }
        }

        // 3. eu -> äu derivation (Häuser -> Haus, Bäume -> Baum, läuft -> laufen, Käufer -> kaufen, Baumhäuser -> Haus)
        if (hasChangedPattern(t, targetChanged, "äu") && s.contains("eu")) {
            String found = deriveFromUmlautSegment(t, "äu", "au", targetIsCap, lookup);
            if (found != null) return found;
            if (t.length() >= 7) {
                int aeu = t.lastIndexOf("äu");
                for (int k = 3; k <= aeu; k++) {
                    String left = t.substring(0, k);
                    String right = t.substring(k);
                    if (right.length() >= 4 && isValidCompoundLeft(left, lookup)) {
                        String sub = deriveFromUmlautSegment(right, "äu", "au", targetIsCap, lookup);
                        if (sub != null) return sub;
                    }
                }
            }
        }

        // 4. e -> ä / a -> ä derivation (Wäsche/Bettwäsche -> waschen, fällt -> fallen, hält -> halten, Kälte -> kalt, Äpfel -> Apfel)
        if (subs.contains("e->ä") || subs.contains("a->ä")) {
            int changedAe = -1;
            for (EditOp op : ops) {
                if (op.type == 'S' && op.to == 'ä' && (op.from == 'e' || op.from == 'a')) {
                    changedAe = op.targetPos;
                    break;
                }
            }
            if (changedAe >= 0) {
                String base = t.substring(0, changedAe) + 'a' + t.substring(changedAe + 1);
                String found = findValidUmlautBase(t, base, targetIsCap, lookup);
                if (found != null) return found;

                if (t.length() >= 7 && changedAe >= 3) {
                    for (int k = 3; k <= changedAe; k++) {
                        String left = t.substring(0, k);
                        String rightT = t.substring(k);
                        String rightBase = base.substring(k);
                        if (rightT.length() >= 4 && isValidCompoundLeft(left, lookup)) {
                            String sub = findValidUmlautBase(rightT, rightBase, targetIsCap, lookup);
                            if (sub != null) return sub;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static String deriveFromUmlautSegment(String segment, String uml, String plain, boolean targetIsCap, WordLookup lookup) {
        String base = segment.replace(uml, plain);
        return findValidUmlautBase(segment, base, targetIsCap, lookup);
    }

    private static String findValidUmlautBase(String originalLow, String baseLow, boolean targetIsCap, WordLookup lookup) {
        if (originalLow.startsWith("täusch") || originalLow.startsWith("enttäusch")) {
            return null;
        }
        List<String> candidates = new ArrayList<>();
        Set<String> mustBeVerbLemma = new HashSet<>();

        // Guard 3c: Unstripped base only allowed for capitalized plural nouns ending in -el / -er / -en
        // (Äpfel -> Apfel, Gärten -> Garten, Väter -> Vater; blocks Bär -> Bar, spät -> Spat, sägen -> sagen, bewähren -> bewahren!)
        if (targetIsCap && (originalLow.endsWith("el") || originalLow.endsWith("er") || originalLow.endsWith("en"))) {
            candidates.add(baseLow);
        }

        for (String suf : UMLAUT_SUFFIXES) {
            if (baseLow.endsWith(suf) && baseLow.length() - suf.length() >= 3) {
                String stem = baseLow.substring(0, baseLow.length() - suf.length());
                boolean diminutive = suf.equals("chen") || suf.equals("lein");
                candidates.add(stem);
                // Guard 2b: +en / +e extensions require stem.length() >= 4 and NOT diminutive (blocks Mädchen -> mad+e = Made, Säge -> sag+en!)
                if (!diminutive && stem.length() >= 4) {
                    String inf = stem + "en";
                    candidates.add(inf);
                    mustBeVerbLemma.add(inf);
                    candidates.add(stem + "e");
                }
                // Merged stem-final 't' before verb -t ending ("hält" -> base "halt", suf "t" -> baseLow + "en" = "halten"!)
                if (suf.equals("t") && baseLow.length() >= 4) {
                    String inf = baseLow + "en";
                    candidates.add(inf);
                    mustBeVerbLemma.add(inf);
                }
            }
        }

        boolean preferVerbInfinitive = !targetIsCap && (originalLow.endsWith("t") || originalLow.endsWith("st"));
        String best = null;
        int bestRank = 18_000; // Guard 4: frequency ceiling < 18,000 blocks obscure words (Spat, Rade, Golde)
        String bestVerb = null;
        int bestVerbRank = 12_000;
        for (String cand : candidates) {
            if (cand.equals(originalLow)) continue;
            if (!targetIsCap && cand.equals(baseLow)) {
                continue; // Blocks "-en" verb umlaut flip ("sägen" -> "sagen", "bewähren" -> "bewahren")!
            }
            if (mustBeVerbLemma.contains(cand) && !lookup.roots(cand).contains(cand)) {
                continue; // Blocks preterite forms like "sägt" -> "sagten"!
            }
            int rank = lookup.frequencyRank(cand);
            if (preferVerbInfinitive && cand.endsWith("en") && rank < bestVerbRank && lookup.exists(cand)
                    && lookup.roots(cand).contains(cand)) {
                bestVerbRank = rank;
                bestVerb = cand;
            }
            if (rank >= bestRank) continue;
            Optional<String> canon = lookup.canonical(cand);
            if (canon.isPresent() && lookup.exists(canon.get())) {
                bestRank = rank;
                best = canon.get();
            }
        }
        return (bestVerb != null) ? bestVerb : best;
    }

    private static String pickBestConsistentCandidate(
        List<String> candidates, boolean mustmatchNounCase, boolean enforceCase, boolean isVerbAlternation,
        String origLow, String origCorrection, WordLookup lookup
    ) {
        Set<String> origRoots = new HashSet<>(lookup.roots(origCorrection));
        origRoots.add(origCorrection);

        String best = null;
        int bestRank = 18_000;

        for (String cand : candidates) {
            if (cand.equals(origLow)) continue;
            int rank = lookup.frequencyRank(cand);
            if (rank >= bestRank) continue;

            String resolved;
            if (enforceCase) {
                resolved = mustmatchNounCase
                    ? (Character.toUpperCase(cand.charAt(0)) + cand.substring(1))
                    : cand;
                if (!lookup.exists(resolved)) continue;
                // Guard 3: Part-of-speech / case consistency (blocks Tag -> tagen, Weg -> wegen, seid -> Seide, mag -> Magen!)
                List<String> candRoots = lookup.roots(resolved);
                if (mustmatchNounCase) {
                    boolean hasUpperNounRoot = false;
                    for (String r : candRoots) {
                        if (!r.isEmpty() && Character.isUpperCase(r.charAt(0))) {
                            hasUpperNounRoot = true;
                            break;
                        }
                    }
                    if (!hasUpperNounRoot) continue;
                }
                boolean sharesRoot = false;
                for (String r : candRoots) {
                    if (origRoots.contains(r)) {
                        sharesRoot = true;
                        break;
                    }
                }
                // Reject standalone homograph lemmas on un-umlauted "+er" / "+en" noun extensions ("Berg" -> "Berger", "Bild" -> "Bilden")
                if (mustmatchNounCase && !sharesRoot
                        && (cand.equals(origLow + "er") || cand.equals(origLow + "en"))
                        && candRoots.contains(resolved)) {
                    continue;
                }
                // Reject unrelated umlauted/inflected words on word-final non-nouns ("genug" -> "genüge"),
                // while allowing verb infinitive lemmas for medial verb devoicing ("gibt" -> "geben")!
                if (!mustmatchNounCase) {
                    if (isVerbAlternation) {
                        if (!candRoots.contains(resolved)) continue;
                    } else if (!sharesRoot) {
                        continue;
                    }
                }
            } else {
                resolved = lookup.canonical(cand).orElse(cand);
                if (!lookup.exists(resolved)) continue;
            }

            bestRank = rank;
            best = resolved;
        }
        return best;
    }

    private static boolean isValidCompoundLeft(String left, WordLookup lookup) {
        if (left.length() < 3) return false;
        String cap = Character.toUpperCase(left.charAt(0)) + left.substring(1);
        return lookup.exists(left) || lookup.exists(cap);
    }

    private static boolean isAuslautSub(char from, char to) {
        return (from == 't' && to == 'd') || (from == 'p' && to == 'b') || (from == 'k' && to == 'g');
    }

    private static String umlautLastStemVowel(String word) {
        int au = word.lastIndexOf("au");
        if (au >= 0) {
            return word.substring(0, au) + "äu" + word.substring(au + 2);
        }
        for (int i = word.length() - 1; i >= 0; i--) {
            char c = word.charAt(i);
            char repl = switch (c) {
                case 'a' -> 'ä';
                case 'o' -> 'ö';
                case 'u' -> 'ü';
                default -> 0;
            };
            if (repl != 0) {
                return word.substring(0, i) + repl + word.substring(i + 1);
            }
        }
        return null;
    }

    private static boolean isPhoneticPair(char a, char b) {
        return (a == 'e' && b == 'ä') || (a == 'ä' && b == 'e')
            || (a == 'a' && b == 'ä') || (a == 'ä' && b == 'a')
            || (a == 'o' && b == 'ö') || (a == 'ö' && b == 'o')
            || (a == 'u' && b == 'ü') || (a == 'ü' && b == 'u')
            || (a == 'f' && b == 'v') || (a == 'v' && b == 'f')
            || (a == 'p' && b == 'b') || (a == 'b' && b == 'p')
            || (a == 't' && b == 'd') || (a == 'd' && b == 't')
            || (a == 'k' && b == 'g') || (a == 'g' && b == 'k')
            || (a == 's' && b == 'ß') || (a == 'ß' && b == 's')
            || (a == 's' && b == 'z') || (a == 'z' && b == 's');
    }

    private static List<EditOp> align(String s, String t) {
        int m = s.length();
        int n = t.length();
        int[][] dp = new int[m + 1][n + 1];
        for (int i = 1; i <= m; i++) dp[i][0] = i * 3;
        for (int j = 1; j <= n; j++) dp[0][j] = j * 3;

        for (int i = 1; i <= m; i++) {
            char ca = s.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                char cb = t.charAt(j - 1);
                int subCost = (ca == cb) ? 0 : (isPhoneticPair(ca, cb) ? 2 : 4);
                dp[i][j] = Math.min(dp[i - 1][j - 1] + subCost, Math.min(dp[i - 1][j] + 3, dp[i][j - 1] + 3));
            }
        }

        List<EditOp> ops = new ArrayList<>();
        int i = m, j = n;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && s.charAt(i - 1) == t.charAt(j - 1) && dp[i][j] == dp[i - 1][j - 1]) {
                ops.add(new EditOp('M', s.charAt(i - 1), t.charAt(j - 1), j - 1));
                i--;
                j--;
            } else if (i > 0 && j > 0) {
                int subCost = isPhoneticPair(s.charAt(i - 1), t.charAt(j - 1)) ? 2 : 4;
                if (dp[i][j] == dp[i - 1][j - 1] + subCost) {
                    ops.add(new EditOp('S', s.charAt(i - 1), t.charAt(j - 1), j - 1));
                    i--;
                    j--;
                    continue;
                }
                if (dp[i][j] == dp[i][j - 1] + 3) {
                    ops.add(new EditOp('I', '\0', t.charAt(j - 1), j - 1));
                    j--;
                } else {
                    ops.add(new EditOp('D', s.charAt(i - 1), '\0', -1));
                    i--;
                }
            } else if (j > 0) {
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
                if (p <= 0) continue;
                char prev = t.charAt(p - 1);
                if (!isVowel(prev)) continue;
                if (p + 1 == t.length()) {
                    return true; // Word-final silent h ("froh", "früh", "Schuh", "Kuh")
                }
                char next = t.charAt(p + 1);
                if ("lmnrstaeiouäöü".indexOf(next) >= 0) {
                    return true; // Medial silent h ("wohnen", "fahren", "geht", "steht", "sieht")
                }
            }
        }
        return false;
    }

    private static boolean isSeparableVerbPrefix(String p) {
        return switch (p) {
            case "ab", "an", "auf", "aus", "bei", "ein", "fest", "fort", "frei",
                 "her", "hin", "los", "mit", "nach", "um", "vor", "weg", "weiter",
                 "zu", "zurück", "zusammen" -> true;
            default -> false;
        };
    }

    private static boolean isVowel(char c) {
        return "aeiouäöü".indexOf(c) >= 0;
    }
}
