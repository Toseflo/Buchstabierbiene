package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.tose.buchstabierbiene.core.LearnerProfile;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Local-only atomic JSON persistence for {@link LearnerProfile}
 * ({@code config/buchstabierbiene/learner_profile.json}).
 *
 * Privacy guarantee: persists exclusively {@link LearnerProfile.Snapshot} (numeric counters,
 * whitelisted enum categories, and ISO dates — never chat text, words, player names, or server IDs).
 */
public final class LearnerProfileStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final LearnerProfile PROFILE = new LearnerProfile();

    private LearnerProfileStore() {}

    private static Path profilePath() {
        return FabricLoader.getInstance()
            .getConfigDir()
            .resolve("buchstabierbiene")
            .resolve("learner_profile.json");
    }

    /**
     * Loads the learner profile from disk, migrating existing experienced Bienen-Heft users to
     * {@link LearnerProfile.Level#PRACTICED} on first launch and recovering gracefully from
     * corrupt JSON without crashing.
     */
    public static synchronized void load() {
        Path path = profilePath();
        if (Files.exists(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                LearnerProfile.Snapshot loaded = GSON.fromJson(json, LearnerProfile.Snapshot.class);
                if (loaded != null) {
                    PROFILE.importSnapshot(loaded);
                } else {
                    PROFILE.reset();
                }
            } catch (Exception e) {
                BuchstabierbieneClient.LOGGER.warn(
                    "Konnte buchstabierbiene/learner_profile.json nicht laden, starte frisch auf Stufe 1.", e
                );
                PROFILE.reset();
            }
        } else {
            // Existing-user migration from BienenHeft: experienced writers start gently on Level 2
            if (BienenHeft.getMasteredWords().size() >= 5 || BienenHeft.getMasteredRuleCount() >= 2) {
                PROFILE.initializeLevel(LearnerProfile.Level.PRACTICED);
            } else {
                PROFILE.initializeLevel(LearnerProfile.Level.DISCOVERER);
            }
            save();
        }
        BuchstabierbieneClient.engine().setScaffoldingLevel(PROFILE.levelNumber());
    }

    /** Atomically saves the current {@link LearnerProfile.Snapshot} off the render thread. */
    public static synchronized void save() {
        String snapshot = GSON.toJson(PROFILE.exportSnapshot());
        Path path = profilePath();
        BuchstabierbieneClient.runAsyncIo(() -> {
            try {
                Files.createDirectories(path.getParent());
                Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
                Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/learner_profile.json nicht speichern.", e);
            }
        });
    }

    public static LearnerProfile profile() {
        return PROFILE;
    }

    public static LearnerProfile.Level level() {
        return PROFILE.level();
    }

    public static int levelNumber() {
        return PROFILE.levelNumber();
    }

    /**
     * Records an observed chat message, updates the active engine scaffolding level on transition,
     * and persists asynchronously on every qualified observation.
     */
    public static synchronized LearnerProfile.TransitionEvent observe(LearnerProfile.Observation obs) {
        if (obs == null || obs.wordCount() < LearnerProfile.MIN_QUALIFIED_WORDS) {
            return null;
        }
        LearnerProfile.TransitionEvent event = PROFILE.observe(obs);
        if (event != null) {
            BuchstabierbieneClient.engine().setScaffoldingLevel(PROFILE.levelNumber());
        }
        save();
        return event;
    }

    /** Resets the profile back to Level 1 ({@link LearnerProfile.Level#DISCOVERER}), syncs engine, and saves atomically. */
    public static synchronized void reset() {
        PROFILE.reset();
        BuchstabierbieneClient.engine().setScaffoldingLevel(1);
        save();
    }
}
