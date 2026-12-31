package de.tose.buchstabierbiene;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Optional local word list (config/buchstabierbiene/woerter.txt) where parents or server admins
 * can add custom world names, event names, or nicknames — one word per line.
 */
public final class CustomWordsStore {
    private static final String DEFAULT_HEADER =
        "# Eigene Wörter für die Buchstabierbiene (ein Wort pro Zeile)\n" +
        "# Beispiel: Weltennamen, Event-Namen oder Spitznamen (z. B. Plotwelt)\n";
    private static final Pattern VALID_WORD = Pattern.compile(
        "^[\\p{L}\\p{N}][\\p{L}\\p{N}'’\\-]{1,31}$",
        Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern HAS_LETTER = Pattern.compile("\\p{L}", Pattern.UNICODE_CHARACTER_CLASS);

    private static final LinkedHashMap<String, String> WORDS = new LinkedHashMap<>();
    private static final List<String> RAW_LINES = new ArrayList<>();
    private static boolean loaded = false;

    private CustomWordsStore() {}

    private static Path filePath() {
        return FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("woerter.txt");
    }

    public static synchronized List<String> load() {
        WORDS.clear();
        RAW_LINES.clear();
        Path path = filePath();
        try {
            if (!Files.exists(path)) {
                Files.createDirectories(path.getParent());
                Files.writeString(path, DEFAULT_HEADER, StandardCharsets.UTF_8);
                Collections.addAll(RAW_LINES, DEFAULT_HEADER.split("\n"));
                loaded = true;
                return List.of();
            }
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            RAW_LINES.addAll(lines);
            for (String raw : lines) {
                String word = extractWord(raw);
                if (!word.isEmpty()) {
                    WORDS.putIfAbsent(word.toLowerCase(Locale.GERMAN), word);
                }
            }
            loaded = true;
            return List.copyOf(WORDS.values());
        } catch (IOException e) {
            BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/woerter.txt nicht laden.", e);
            loaded = true;
            return List.of();
        }
    }

    public static synchronized List<String> getAll() {
        if (!loaded) {
            load();
        }
        return List.copyOf(WORDS.values());
    }

    /**
     * Validates a custom word, appends it cleanly to {@code woerter.txt}, and writes atomically.
     *
     * @return {@code true} if the word was valid and newly added, {@code false} if invalid or already present.
     */
    public static synchronized boolean addWord(String word) {
        if (!loaded) {
            load();
        }
        if (word == null) return false;
        String trimmed = word.trim();
        if (!isValidWord(trimmed)) return false;
        String lower = trimmed.toLowerCase(Locale.GERMAN);
        if (WORDS.containsKey(lower)) return false;

        WORDS.put(lower, trimmed);
        if (RAW_LINES.isEmpty()) {
            Collections.addAll(RAW_LINES, DEFAULT_HEADER.split("\n"));
        }
        RAW_LINES.add(trimmed);
        saveAsync();
        return true;
    }

    /**
     * Removes a word line-by-line (case-insensitive) while preserving all comment headers in {@code woerter.txt}.
     *
     * @return {@code true} if the word existed and was removed.
     */
    public static synchronized boolean removeWord(String word) {
        if (!loaded) {
            load();
        }
        if (word == null || word.isBlank()) return false;
        String targetLower = word.trim().toLowerCase(Locale.GERMAN);
        if (WORDS.remove(targetLower) == null) {
            return false;
        }
        RAW_LINES.removeIf(raw -> {
            String extracted = extractWord(raw);
            return !extracted.isEmpty() && extracted.toLowerCase(Locale.GERMAN).equals(targetLower);
        });
        saveAsync();
        return true;
    }

    private static boolean isValidWord(String word) {
        if (word == null || word.length() < 2 || word.length() > 32) return false;
        return VALID_WORD.matcher(word).matches() && HAS_LETTER.matcher(word).find();
    }

    private static String extractWord(String rawLine) {
        if (rawLine == null) return "";
        int hash = rawLine.indexOf('#');
        return (hash >= 0 ? rawLine.substring(0, hash) : rawLine).trim();
    }

    private static void saveAsync() {
        Path path = filePath();
        StringBuilder sb = new StringBuilder();
        for (String line : RAW_LINES) {
            sb.append(line).append('\n');
        }
        String snapshot = sb.toString();
        BuchstabierbieneClient.runAsyncIo(() -> {
            try {
                Files.createDirectories(path.getParent());
                Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
                Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/woerter.txt nicht speichern.", e);
            }
        });
    }
}
