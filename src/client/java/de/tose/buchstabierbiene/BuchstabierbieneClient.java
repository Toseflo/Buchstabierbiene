package de.tose.buchstabierbiene;

import de.tose.buchstabierbiene.core.SpellEngine;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client entrypoint for Buchstabierbiene.
 */
public final class BuchstabierbieneClient implements ClientModInitializer {
    public static final String MOD_ID = "buchstabierbiene";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final SpellEngine ENGINE = new SpellEngine();
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Buchstabierbiene-IO");
        t.setDaemon(true);
        return t;
    });

    public static SpellEngine engine() {
        return ENGINE;
    }

    /** Runs non-blocking background I/O or incoming-chat observation off the render thread. */
    public static void runAsyncIo(Runnable task) {
        IO_EXECUTOR.execute(task);
    }

    @Override
    public void onInitializeClient() {
        ModConfig.load();
        BienenHeft.load();
        NicknameStore.load();
        ENGINE.setEnableEnglish(ModConfig.get().enableEnglish);
        ENGINE.setSwissGerman(ModConfig.get().swissGerman);
        ENGINE.setLearnServerWords(ModConfig.get().learnServerWords);
        ENGINE.setStrictness(ModConfig.get().safeStrictness());
        ENGINE.addPersistentNicknames(NicknameStore.getAll());
        ENGINE.addCustomWords(CustomWordsStore.load());

        // Snapshot registry IDs on the main client thread (<0.5 ms), then load dictionaries asynchronously
        List<String> registryTerms = collectMinecraftRegistryTerms();
        Thread loader = new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                ENGINE.addDomainTerms(registryTerms);
                ENGINE.load(rel -> BuchstabierbieneClient.class.getResourceAsStream("/assets/" + MOD_ID + "/" + rel));
                LOGGER.info("Buchstabierbiene bereit in {} ms.", System.currentTimeMillis() - t0);
            } catch (Exception e) {
                LOGGER.error("Fehler beim Laden der Buchstabierbiene-Wörterbücher", e);
            }
        }, "Buchstabierbiene-Loader");
        loader.setDaemon(true);
        loader.start();
    }

    private static List<String> collectMinecraftRegistryTerms() {
        List<String> terms = new ArrayList<>();
        addRegistryIds(BuiltInRegistries.ITEM.keySet(), terms);
        addRegistryIds(BuiltInRegistries.BLOCK.keySet(), terms);
        addRegistryIds(BuiltInRegistries.ENTITY_TYPE.keySet(), terms);
        return terms;
    }

    private static void addRegistryIds(Iterable<Identifier> ids, List<String> out) {
        for (Identifier id : ids) {
            for (String part : id.getPath().split("_")) {
                if (part.length() >= 3) {
                    out.add(part);
                }
            }
        }
    }
}
