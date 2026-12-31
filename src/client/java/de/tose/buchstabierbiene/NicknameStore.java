package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.tose.buchstabierbiene.core.TextTokenizer;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Local-only persistent memory of known player names and verified nicknames
 * (config/buchstabierbiene/namen.json, max 200 entries).
 * Keeps offline friends from being underlined while never persisting accidental typos!
 */
public final class NicknameStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_NAMES = 200;
    private static final Pattern VALID_NICKNAME = Pattern.compile(
        "^[\\p{L}\\p{N}_\\-]{3,20}$",
        Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern HAS_LETTER = Pattern.compile("\\p{L}", Pattern.UNICODE_CHARACTER_CLASS);

    private static final LinkedHashSet<String> KNOWN_NAMES = new LinkedHashSet<>();

    private NicknameStore() {}

    private static Path namesPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("namen.json");
    }

    public static synchronized void load() {
        KNOWN_NAMES.clear();
        Path path = namesPath();
        if (Files.exists(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                String[] loaded = GSON.fromJson(json, String[].class);
                if (loaded != null) {
                    for (String n : loaded) {
                        if (n != null && n.length() >= 3 && n.length() <= 20) {
                            KNOWN_NAMES.add(n.toLowerCase(Locale.GERMAN));
                        }
                    }
                }
            } catch (Exception e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/namen.json nicht laden.", e);
            }
        }
    }

    public static synchronized Set<String> getAll() {
        return Set.copyOf(KNOWN_NAMES);
    }

    /** Persists verified online player names / TabList nicknames immediately (0% typo risk!). */
    public static synchronized boolean rememberOnlineNames(Collection<String> rawNames) {
        if (rawNames == null || rawNames.isEmpty()) return false;
        Set<String> expanded = TextTokenizer.expandPlayerNicknames(rawNames);
        boolean changed = false;
        for (String name : expanded) {
            if (name.length() >= 3 && name.length() <= 20 && !KNOWN_NAMES.contains(name)) {
                addBounded(name);
                changed = true;
            }
        }
        if (changed) save();
        return changed;
    }

    /** Persists a greeting-verified nickname (called only after >= 2 verified greetings!). */
    public static synchronized void rememberVerifiedNickname(String lowerName) {
        if (lowerName == null || lowerName.length() < 3 || lowerName.length() > 16) return;
        if (KNOWN_NAMES.contains(lowerName)) return;
        addBounded(lowerName);
        save();
    }

    /**
     * Validates and adds a user-entered nickname from the "Wörter & Namen" UI and saves atomically.
     *
     * @return {@code true} if the nickname was valid and newly added.
     */
    public static synchronized boolean addManualNickname(String name) {
        if (name == null) return false;
        String trimmed = name.trim();
        if (!VALID_NICKNAME.matcher(trimmed).matches() || !HAS_LETTER.matcher(trimmed).find()) {
            return false;
        }
        String lower = trimmed.toLowerCase(Locale.GERMAN);
        if (KNOWN_NAMES.contains(lower)) {
            return false;
        }
        addBounded(lower);
        save();
        return true;
    }

    /**
     * Removes a nickname from {@code KNOWN_NAMES} and saves {@code namen.json} atomically.
     *
     * @return {@code true} if the nickname existed and was removed.
     */
    public static synchronized boolean removeNickname(String lowerName) {
        if (lowerName == null || lowerName.isBlank()) return false;
        String key = lowerName.trim().toLowerCase(Locale.GERMAN);
        if (!KNOWN_NAMES.remove(key)) {
            return false;
        }
        save();
        return true;
    }

    private static void addBounded(String lower) {
        if (KNOWN_NAMES.size() >= MAX_NAMES) {
            Iterator<String> it = KNOWN_NAMES.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        KNOWN_NAMES.add(lower);
    }

    private static void save() {
        Path path = namesPath();
        String snapshot = GSON.toJson(KNOWN_NAMES);
        BuchstabierbieneClient.runAsyncIo(() -> {
            try {
                Files.createDirectories(path.getParent());
                Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
                Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/namen.json nicht speichern.", e);
            }
        });
    }
}
