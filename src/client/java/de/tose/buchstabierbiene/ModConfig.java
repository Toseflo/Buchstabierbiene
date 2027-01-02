package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Persistent client configuration for Buchstabierbiene.
 */
public final class ModConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("config.json");
    private static volatile ModConfig instance = new ModConfig();

    /** Master switch for Buchstabierbiene. */
    public boolean enabled = true;
    /** Also show spelling suggestions when editing Minecraft signs. */
    public boolean enableSigns = true;
    /** Allow English words alongside German (helpful for Minecraft/Denglisch). */
    public boolean enableEnglish = true;
    /** Accept Swiss German spelling ("ss" instead of "ß", e.g. weiss, gross, Strasse). */
    public boolean swissGerman = false;
    /** Automatically learn server-specific terms (world names, events, currencies) from scoreboard/chat. */
    public boolean learnServerWords = true;
    /** Self-type mode: show suggestions, but let the child type the correction themselves instead of 1-click replacing. */
    public boolean selfTypeMode = false;
    /** Play a soft cheerful chime when a word is improved or mastered. */
    public boolean playSounds = true;
    /** Show the animated bee mascot next to the suggestion bar. */
    public boolean showBee = true;
    /** Show soft wavy underlines beneath misspelled words in the chat box. */
    public boolean showUnderline = true;
    /** Spelling strictness mode: RELAXED (casual chat), NORMAL (balanced for kids), STRICT (school standard German). */
    public SpellEngine.Strictness strictness = SpellEngine.Strictness.NORMAL;
    /** Gently remind the child when a non-family-friendly word or insult is typed (legacy boolean synced with familyFriendlyMode). */
    public boolean familyFriendlyHint = true;
    /** Two-tier family-friendly filter mode: ALL (insults & expletives), INSULTS_ONLY (direct insults only), OFF. */
    public FamilyFriendlyFilter.FilterMode familyFriendlyMode = FamilyFriendlyFilter.FilterMode.ALL;
    /** Mitwachsende Tipps: automatically adapts language/grammar tip depth to the child's writing fluency. */
    public boolean adaptiveScaffolding = true;
    /** Opt-in power-user shortcut (default OFF for kids): allow right-click / Ctrl++ on non-phonetic words/names in chat to add to woerter.txt. */
    public boolean quickRememberInChat = false;

    public SpellEngine.Strictness safeStrictness() {
        return strictness != null ? strictness : SpellEngine.Strictness.NORMAL;
    }

    public FamilyFriendlyFilter.FilterMode safeFamilyFriendlyMode() {
        if (familyFriendlyMode != null) return familyFriendlyMode;
        return familyFriendlyHint ? FamilyFriendlyFilter.FilterMode.ALL : FamilyFriendlyFilter.FilterMode.OFF;
    }

    public void setFamilyFriendlyMode(FamilyFriendlyFilter.FilterMode mode) {
        this.familyFriendlyMode = (mode != null) ? mode : FamilyFriendlyFilter.FilterMode.ALL;
        this.familyFriendlyHint = (this.familyFriendlyMode != FamilyFriendlyFilter.FilterMode.OFF);
    }

    public static ModConfig get() {
        return instance;
    }

    public static void load() {
        if (Files.exists(CONFIG_PATH)) {
            try {
                String json = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
                ModConfig loaded = GSON.fromJson(json, ModConfig.class);
                if (loaded != null) {
                    if (!json.contains("\"familyFriendlyMode\"")) {
                        loaded.familyFriendlyMode = loaded.familyFriendlyHint
                            ? FamilyFriendlyFilter.FilterMode.ALL
                            : FamilyFriendlyFilter.FilterMode.OFF;
                    } else {
                        loaded.familyFriendlyHint = (loaded.safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF);
                    }
                    if (!json.contains("\"adaptiveScaffolding\"")) {
                        loaded.adaptiveScaffolding = true;
                    }
                    instance = loaded;
                }
            } catch (Exception e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/config.json nicht laden, nutze Standardwerte.", e);
            }
        }
        save();
    }

    public static void save() {
        String snapshot = GSON.toJson(instance);
        BuchstabierbieneClient.runAsyncIo(() -> {
            try {
                Files.createDirectories(CONFIG_PATH.getParent());
                Path tmp = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");
                Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
                Files.move(tmp, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/config.json nicht speichern.", e);
            }
        });
    }
}
