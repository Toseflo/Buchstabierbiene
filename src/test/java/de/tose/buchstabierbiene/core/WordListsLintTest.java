package de.tose.buchstabierbiene.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.*;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Automated linter for all curated word lists in assets/buchstabierbiene/lists/.
 * Protects PR contributions against duplicates, broken regexes, encoding BOMs,
 * unsorted blocks, and cross-list contradictions.
 */
class WordListsLintTest {
    private static final String BASE = "/assets/buchstabierbiene/lists/";
    private static final List<String> ALLOWLIST_FILES = List.of(
        "allowlist_chat.txt",
        "allowlist_minecraft.txt",
        "allowlist_kids_world.txt",
        "allowlist_english_short.txt"
    );
    private static final List<String> ALL_LIST_FILES = List.of(
        "allowlist_chat.txt",
        "allowlist_minecraft.txt",
        "allowlist_kids_world.txt",
        "allowlist_english_short.txt",
        "blocked_suggestions.txt",
        "colloquial_modes.txt",
        "kids_overrides.txt",
        "unfriendly_filter.txt"
    );

    private static byte[] readRawBytes(String filename) throws IOException {
        try (InputStream in = WordListsLintTest.class.getResourceAsStream(BASE + filename)) {
            assertNotNull(in, "Missing word list resource: " + BASE + filename);
            return in.readAllBytes();
        }
    }

    private static List<String> readLines(String filename) throws IOException {
        String text = new String(readRawBytes(filename), StandardCharsets.UTF_8);
        return Arrays.asList(text.split("\\r?\\n", -1));
    }

    private static Collator germanCollator() {
        Collator c = Collator.getInstance(Locale.GERMAN);
        c.setStrength(Collator.TERTIARY);
        return c;
    }

    @Test
    void encodingAndLineHygieneAcrossAllLists() throws IOException {
        for (String file : ALL_LIST_FILES) {
            byte[] bytes = readRawBytes(file);
            if (bytes.length >= 3) {
                boolean hasBom = (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF;
                assertFalse(hasBom, file + " must not contain a UTF-8 BOM");
            }
            List<String> lines = readLines(file);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                int lineNo = i + 1;
                assertFalse(line.endsWith(" ") || line.endsWith("\t"),
                    () -> file + ":" + lineNo + " has trailing whitespace");
                for (int j = 0; j < line.length(); j++) {
                    char ch = line.charAt(j);
                    boolean badCtrl = (ch < 0x20 && ch != '\t') || ch == 0x7F || ch == '\uFEFF';
                    assertFalse(badCtrl, () -> file + ":" + lineNo + " contains illegal control char U+" + Integer.toHexString(ch));
                }
            }
        }
    }

    @Test
    void allowlistsAreUniqueSortedAndClean() throws IOException {
        Collator collator = germanCollator();
        Map<String, String> globalSeen = new HashMap<>();

        for (String file : ALLOWLIST_FILES) {
            List<String> lines = readLines(file);
            String prevInBlock = null;
            for (int i = 0; i < lines.size(); i++) {
                String trimmed = lines.get(i).trim();
                int lineNo = i + 1;
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    prevInBlock = null;
                    continue;
                }
                assertFalse(trimmed.contains(" "), () -> file + ":" + lineNo + " allowlist entry must be a single token: '" + trimmed + "'");
                String key = trimmed.toLowerCase(Locale.GERMAN);
                String existing = globalSeen.putIfAbsent(key, file + ":" + lineNo);
                assertNull(existing, () -> "Duplicate allowlist word '" + trimmed + "' at " + file + ":" + lineNo + " (already in " + existing + ")");
                if (prevInBlock != null) {
                    String prev = prevInBlock;
                    assertTrue(collator.compare(prev, trimmed) <= 0,
                        () -> file + ":" + lineNo + " is not alphabetically sorted ('" + prev + "' before '" + trimmed + "')");
                }
                prevInBlock = trimmed;
            }
        }
    }

    @Test
    void blockedSuggestionsStructureAndLengths() throws IOException {
        Collator collator = germanCollator();
        Set<String> allowedSections = Set.of("contains", "prefixes", "exact");
        Map<String, Set<String>> bySection = new HashMap<>();
        String section = null;
        String prevInBlock = null;

        List<String> lines = readLines("blocked_suggestions.txt");
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            int lineNo = i + 1;
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                prevInBlock = null;
                continue;
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length() - 1).trim();
                assertTrue(allowedSections.contains(section), "Unknown section [" + section + "] in blocked_suggestions.txt:" + lineNo);
                prevInBlock = null;
                continue;
            }
            assertNotNull(section, "blocked_suggestions.txt:" + lineNo + " entry outside section");
            assertFalse(trimmed.contains(" "), "blocked_suggestions.txt:" + lineNo + " contains space: '" + trimmed + "'");
            String low = trimmed.toLowerCase(Locale.GERMAN);
            if ("prefixes".equals(section)) {
                assertTrue(low.length() >= 3, "blocked_suggestions.txt:" + lineNo + " prefix too short (<3): '" + low + "'");
            } else if ("contains".equals(section)) {
                assertTrue(low.length() >= 5, "blocked_suggestions.txt:" + lineNo + " contains-fragment too short (<5): '" + low + "'");
            }
            assertTrue(bySection.computeIfAbsent(section, k -> new HashSet<>()).add(low),
                "Duplicate entry '" + low + "' in blocked_suggestions.txt [" + section + "] at line " + lineNo);
            if (prevInBlock != null) {
                String prev = prevInBlock;
                assertTrue(collator.compare(prev, trimmed) <= 0,
                    () -> "blocked_suggestions.txt:" + lineNo + " not sorted ('" + prev + "' before '" + trimmed + "')");
            }
            prevInBlock = trimmed;
        }
    }

    @Test
    void colloquialModesAreDisjointAndSorted() throws IOException {
        Collator collator = germanCollator();
        Set<String> allowedSections = Set.of("relaxed_only", "strict_disallowed", "force_flag", "prefer_capitalized");
        Map<String, Set<String>> sections = new HashMap<>();
        String section = null;
        String prevInBlock = null;

        List<String> lines = readLines("colloquial_modes.txt");
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            int lineNo = i + 1;
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                prevInBlock = null;
                continue;
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length() - 1).trim();
                assertTrue(allowedSections.contains(section), "Unknown section [" + section + "] in colloquial_modes.txt:" + lineNo);
                prevInBlock = null;
                continue;
            }
            assertNotNull(section, "colloquial_modes.txt:" + lineNo + " entry outside section");
            String low = trimmed.toLowerCase(Locale.GERMAN);
            assertTrue(sections.computeIfAbsent(section, k -> new HashSet<>()).add(low),
                "Duplicate '" + low + "' in colloquial_modes.txt [" + section + "] at line " + lineNo);
            if (prevInBlock != null) {
                String prev = prevInBlock;
                assertTrue(collator.compare(prev, trimmed) <= 0,
                    () -> "colloquial_modes.txt:" + lineNo + " not sorted ('" + prev + "' before '" + trimmed + "')");
            }
            prevInBlock = trimmed;
        }

        Set<String> relaxed = sections.getOrDefault("relaxed_only", Set.of());
        Set<String> strictDis = sections.getOrDefault("strict_disallowed", Set.of());
        Set<String> forceFlag = sections.getOrDefault("force_flag", Set.of());
        for (String w : relaxed) {
            assertFalse(strictDis.contains(w), "colloquial_modes.txt: '" + w + "' is in both [relaxed_only] and [strict_disallowed]");
            assertFalse(forceFlag.contains(w), "colloquial_modes.txt: '" + w + "' is in both [relaxed_only] and [force_flag]");
        }
        for (String w : strictDis) {
            assertFalse(forceFlag.contains(w), "colloquial_modes.txt: '" + w + "' is in both [strict_disallowed] and [force_flag]");
        }
    }

    @Test
    void kidsOverridesFormatSafetyAndSorting() throws IOException {
        Collator collator = germanCollator();
        Set<String> seenKeys = new HashSet<>();
        String prevKey = null;

        List<String> lines = readLines("kids_overrides.txt");
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            int lineNo = i + 1;
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                prevKey = null;
                continue;
            }
            int eq = trimmed.indexOf('=');
            assertTrue(eq > 0 && eq == trimmed.lastIndexOf('='),
                "kids_overrides.txt:" + lineNo + " must have exactly one '=': '" + trimmed + "'");
            String key = trimmed.substring(0, eq).trim();
            String rhs = trimmed.substring(eq + 1).trim();
            assertEquals(key.toLowerCase(Locale.GERMAN), key, "kids_overrides.txt:" + lineNo + " key must be lowercase: '" + key + "'");
            assertTrue(seenKeys.add(key), "Duplicate key '" + key + "' in kids_overrides.txt:" + lineNo);
            assertFalse(rhs.isEmpty(), "kids_overrides.txt:" + lineNo + " has empty target list");
            for (String target : rhs.split(",")) {
                String t = target.trim();
                assertFalse(t.isEmpty(), "kids_overrides.txt:" + lineNo + " has empty target entry");
                assertNotEquals(key, t.toLowerCase(Locale.GERMAN), "kids_overrides.txt:" + lineNo + " self-override: '" + key + "'");
            }
            if (prevKey != null) {
                String prev = prevKey;
                assertTrue(collator.compare(prev, key) <= 0,
                    () -> "kids_overrides.txt:" + lineNo + " not sorted ('" + prev + "' before '" + key + "')");
            }
            prevKey = key;
        }
    }

    @Test
    void unfriendlyFilterSectionsRegexesAndSorting() throws IOException {
        Collator collator = germanCollator();
        Set<String> allowedSections = Set.of("insult_exact", "insult_prefixes", "insult_phrases", "swear_exact", "swear_prefixes");
        Set<String> allExact = new HashSet<>();
        String section = null;
        String prevInBlock = null;

        List<String> lines = readLines("unfriendly_filter.txt");
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            int lineNo = i + 1;
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                prevInBlock = null;
                continue;
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length() - 1).trim();
                assertTrue(allowedSections.contains(section), "Unknown section [" + section + "] in unfriendly_filter.txt:" + lineNo);
                prevInBlock = null;
                continue;
            }
            assertNotNull(section, "unfriendly_filter.txt:" + lineNo + " entry outside section");
            if (section.endsWith("_exact")) {
                String low = trimmed.toLowerCase(Locale.GERMAN);
                assertTrue(allExact.add(low), "Duplicate exact pattern '" + low + "' in unfriendly_filter.txt:" + lineNo);
            } else {
                assertDoesNotThrow(
                    () -> Pattern.compile(trimmed, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS),
                    "Invalid regex in unfriendly_filter.txt:" + lineNo + ": '" + trimmed + "'"
                );
            }
            if (prevInBlock != null) {
                String prev = prevInBlock;
                assertTrue(collator.compare(prev, trimmed) <= 0,
                    () -> "unfriendly_filter.txt:" + lineNo + " not sorted ('" + prev + "' before '" + trimmed + "')");
            }
            prevInBlock = trimmed;
        }
    }
}
