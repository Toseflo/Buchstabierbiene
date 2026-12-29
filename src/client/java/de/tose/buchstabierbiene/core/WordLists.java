package de.tose.buchstabierbiene.core;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

/**
 * Central loader for all human-curated word lists under {@code assets/buchstabierbiene/lists/}.
 * Keeps algorithmic classes ({@link SpellEngine}, {@link GermanPhonetics}, {@link FamilyFriendlyFilter})
 * completely free of hardcoded word walls and makes every list easy to inspect and maintain.
 */
public final class WordLists {
    public final Set<String> allowlist;
    public final List<String> suggestableAllowlistTerms;
    public final Map<String, List<String>> kidsOverrides;
    public final Set<String> blockedSuggestions;
    public final List<String> blockedSuggestionPrefixes;
    public final List<String> blockedSuggestionContains;
    public final Set<String> relaxedOnlyColloquial;
    public final Set<String> strictDisallowedColloquial;
    public final Set<String> forceFlag;
    public final Set<String> preferCapitalized;

    private WordLists(
        Set<String> allowlist,
        List<String> suggestableAllowlistTerms,
        Map<String, List<String>> kidsOverrides,
        Set<String> blockedSuggestions,
        List<String> blockedSuggestionPrefixes,
        List<String> blockedSuggestionContains,
        Set<String> relaxedOnlyColloquial,
        Set<String> strictDisallowedColloquial,
        Set<String> forceFlag,
        Set<String> preferCapitalized
    ) {
        this.allowlist = Collections.unmodifiableSet(allowlist);
        this.suggestableAllowlistTerms = Collections.unmodifiableList(suggestableAllowlistTerms);
        this.kidsOverrides = Collections.unmodifiableMap(kidsOverrides);
        this.blockedSuggestions = Collections.unmodifiableSet(blockedSuggestions);
        this.blockedSuggestionPrefixes = Collections.unmodifiableList(blockedSuggestionPrefixes);
        this.blockedSuggestionContains = Collections.unmodifiableList(blockedSuggestionContains);
        this.relaxedOnlyColloquial = Collections.unmodifiableSet(relaxedOnlyColloquial);
        this.strictDisallowedColloquial = Collections.unmodifiableSet(strictDisallowedColloquial);
        this.forceFlag = Collections.unmodifiableSet(forceFlag);
        this.preferCapitalized = Collections.unmodifiableSet(preferCapitalized);
    }

    public static final List<String> MODULAR_ALLOWLIST_FILES = List.of(
        "lists/allowlist_chat.txt",
        "lists/allowlist_minecraft.txt",
        "lists/allowlist_kids_world.txt",
        "lists/allowlist_english_short.txt"
    );

    public static WordLists load(Function<String, InputStream> resourceLoader) {
        List<String> suggestable = new ArrayList<>();
        Set<String> allow = new LinkedHashSet<>();
        for (String path : MODULAR_ALLOWLIST_FILES) {
            allow.addAll(loadAllowlist(resourceLoader, path, suggestable));
        }
        // Also merge monolithic lists/allowlist.txt (or legacy allowlist.txt) if present
        if (allow.isEmpty()) {
            allow.addAll(loadAllowlist(resourceLoader, "lists/allowlist.txt", suggestable));
        }
        if (allow.isEmpty()) {
            allow.addAll(loadAllowlist(resourceLoader, "allowlist.txt", suggestable));
        }
        Map<String, List<String>> overrides = loadOverrides(resourceLoader, "lists/kids_overrides.txt");
        Map<String, List<String>> blockedSections = loadSectionedLines(resourceLoader, "lists/blocked_suggestions.txt");
        Set<String> blocked = new LinkedHashSet<>();
        for (String sec : List.of("default", "exact")) {
            for (String w : blockedSections.getOrDefault(sec, List.of())) {
                blocked.add(w.toLowerCase(Locale.GERMAN));
            }
        }
        List<String> blockedPrefixes = new ArrayList<>();
        for (String p : blockedSections.getOrDefault("prefixes", List.of())) {
            String low = p.toLowerCase(Locale.GERMAN);
            if (low.length() >= 3) {
                blockedPrefixes.add(low);
            }
        }
        List<String> blockedContains = new ArrayList<>();
        for (String c : blockedSections.getOrDefault("contains", List.of())) {
            String low = c.toLowerCase(Locale.GERMAN);
            if (low.length() >= 5) {
                blockedContains.add(low);
            }
        }

        Map<String, Set<String>> modes = loadSectionedSets(resourceLoader, "lists/colloquial_modes.txt");
        return new WordLists(
            allow,
            suggestable,
            overrides,
            blocked,
            blockedPrefixes,
            blockedContains,
            modes.getOrDefault("relaxed_only", Set.of()),
            modes.getOrDefault("strict_disallowed", Set.of()),
            modes.getOrDefault("force_flag", Set.of()),
            modes.getOrDefault("prefer_capitalized", Set.of())
        );
    }

    private static Set<String> loadAllowlist(Function<String, InputStream> loader, String path, List<String> suggestableOut) {
        Set<String> out = new LinkedHashSet<>();
        try (InputStream is = loader.apply(path)) {
            if (is == null) return out;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String clean = stripInlineComment(line).trim();
                    if (clean.isEmpty()) continue;
                    out.add(clean.toLowerCase(Locale.GERMAN));
                    if (clean.length() >= 5
                            && Character.isUpperCase(clean.charAt(0))
                            && clean.chars().allMatch(Character::isLetter)) {
                        suggestableOut.add(clean);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static Set<String> loadPlainSet(Function<String, InputStream> loader, String path) {
        Set<String> out = new LinkedHashSet<>();
        try (InputStream is = loader.apply(path)) {
            if (is == null) return out;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    line = stripInlineComment(line).trim();
                    if (!line.isEmpty()) {
                        out.add(line.toLowerCase(Locale.GERMAN));
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static Map<String, List<String>> loadOverrides(Function<String, InputStream> loader, String path) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        try (InputStream is = loader.apply(path)) {
            if (is == null) return out;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    line = stripInlineComment(line).trim();
                    if (line.isEmpty()) continue;
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    String key = line.substring(0, eq).trim().toLowerCase(Locale.GERMAN);
                    String rhs = line.substring(eq + 1).trim();
                    if (key.isEmpty() || rhs.isEmpty()) continue;
                    List<String> targets = new ArrayList<>();
                    for (String part : rhs.split(",")) {
                        String t = part.trim();
                        if (!t.isEmpty()) targets.add(t);
                    }
                    if (!targets.isEmpty()) {
                        out.put(key, Collections.unmodifiableList(targets));
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static Map<String, List<String>> loadSectionedLines(Function<String, InputStream> loader, String path) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        try (InputStream is = loader.apply(path)) {
            if (is == null) return out;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String section = "default";
                String line;
                while ((line = br.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                    if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                        section = trimmed.substring(1, trimmed.length() - 1).trim().toLowerCase(Locale.ROOT);
                        continue;
                    }
                    String clean = stripInlineComment(trimmed).trim();
                    if (!clean.isEmpty()) {
                        out.computeIfAbsent(section, k -> new ArrayList<>()).add(clean);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static Map<String, Set<String>> loadSectionedSets(Function<String, InputStream> loader, String path) {
        Map<String, List<String>> raw = loadSectionedLines(loader, path);
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (var e : raw.entrySet()) {
            Set<String> s = new LinkedHashSet<>();
            for (String item : e.getValue()) {
                s.add(item.toLowerCase(Locale.GERMAN));
            }
            out.put(e.getKey(), Collections.unmodifiableSet(s));
        }
        return out;
    }

    private static String stripInlineComment(String line) {
        int hash = line.indexOf('#');
        return hash >= 0 ? line.substring(0, hash) : line;
    }
}
