package de.tose.buchstabierbiene;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Optional local word list (config/buchstabierbiene/woerter.txt) where parents or server admins
 * can add custom world names, event names, or nicknames — one word per line.
 */
public final class CustomWordsStore {
    private static final Path FILE_PATH = FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("woerter.txt");
    private static final String DEFAULT_HEADER =
        "# Eigene Wörter für die Buchstabierbiene (ein Wort pro Zeile)\n" +
        "# Beispiel: Weltennamen, Event-Namen oder Spitznamen (z. B. Plotwelt)\n";

    private CustomWordsStore() {}

    public static List<String> load() {
        try {
            if (!Files.exists(FILE_PATH)) {
                Files.createDirectories(FILE_PATH.getParent());
                Files.writeString(FILE_PATH, DEFAULT_HEADER, StandardCharsets.UTF_8);
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (String raw : Files.readAllLines(FILE_PATH, StandardCharsets.UTF_8)) {
                int hash = raw.indexOf('#');
                String line = (hash >= 0 ? raw.substring(0, hash) : raw).trim();
                if (!line.isEmpty()) {
                    out.add(line);
                }
            }
            return out;
        } catch (IOException e) {
            BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/woerter.txt nicht laden.", e);
            return List.of();
        }
    }
}
