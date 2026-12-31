package de.tose.buchstabierbiene;

import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Client entrypoint for Buchstabierbiene.
 */
public final class BuchstabierbieneClient implements ClientModInitializer {
    public static final String MOD_ID = "buchstabierbiene";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final Pattern NON_LETTER_SPLIT = Pattern.compile("[^\\p{L}]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final SpellEngine ENGINE = new SpellEngine();
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Buchstabierbiene-IO");
        t.setDaemon(true);
        return t;
    });
    private static volatile Language lastSyncedLanguage = null;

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
        LearnerProfileStore.load();
        NicknameStore.load();
        ENGINE.setEnableEnglish(ModConfig.get().enableEnglish);
        ENGINE.setSwissGerman(ModConfig.get().swissGerman);
        ENGINE.setLearnServerWords(ModConfig.get().learnServerWords);
        ENGINE.setStrictness(ModConfig.get().safeStrictness());
        ENGINE.setAdaptiveScaffolding(ModConfig.get().adaptiveScaffolding);
        ENGINE.setScaffoldingLevel(LearnerProfileStore.levelNumber());
        ENGINE.addPersistentNicknames(NicknameStore.getAll());
        ENGINE.addCustomWords(CustomWordsStore.load());

        // Automatically re-sync localized Item/Block/EntityType names after resource/language reload (e.g. de_de & modded items)
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getResourceManager() instanceof ReloadableResourceManager rrm) {
                rrm.registerReloadListener((ResourceManagerReloadListener) rm -> syncLocalizedMinecraftTermsIfNeeded());
            }
        } catch (Exception e) {
            LOGGER.debug("Konnte Sprach-Reload-Listener nicht registrieren, nutze Lazy-Sync.", e);
        }

        // Snapshot registry IDs & initial localized names on the main client thread, then load dictionaries asynchronously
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

    /**
     * Ultra-cheap reference check (~1 ns): whenever Minecraft finishes loading its active language
     * (e.g. de_de) or the player switches languages, extracts all localized vanilla &amp; modded
     * Item/Block/EntityType words into {@link #ENGINE} asynchronously.
     */
    public static void syncLocalizedMinecraftTermsIfNeeded() {
        Language current = Language.getInstance();
        if (current == null || current == lastSyncedLanguage) return;
        lastSyncedLanguage = current;
        runAsyncIo(() -> {
            List<String> localized = collectLocalizedMinecraftTerms(current);
            if (!localized.isEmpty()) {
                ENGINE.addDomainTerms(localized);
                LOGGER.debug("Buchstabierbiene: {} lokalisierte Minecraft-Begriffe synchronisiert.", localized.size());
            }
        });
    }

    private static List<String> collectMinecraftRegistryTerms() {
        List<String> terms = new ArrayList<>();
        addRegistryIds(BuiltInRegistries.ITEM.keySet(), terms);
        addRegistryIds(BuiltInRegistries.BLOCK.keySet(), terms);
        addRegistryIds(BuiltInRegistries.ENTITY_TYPE.keySet(), terms);
        Language lang = Language.getInstance();
        if (lang != null) {
            lastSyncedLanguage = lang;
            terms.addAll(collectLocalizedMinecraftTerms(lang));
        }
        return terms;
    }

    private static List<String> collectLocalizedMinecraftTerms(Language lang) {
        if (lang == null) return List.of();
        Set<String> seen = new HashSet<>(2048);
        List<String> out = new ArrayList<>(1024);
        for (Item item : BuiltInRegistries.ITEM) {
            addLocalizedName(lang, item.getDescriptionId(), seen, out);
        }
        for (Block block : BuiltInRegistries.BLOCK) {
            addLocalizedName(lang, block.getDescriptionId(), seen, out);
        }
        for (EntityType<?> entityType : BuiltInRegistries.ENTITY_TYPE) {
            addLocalizedName(lang, entityType.getDescriptionId(), seen, out);
        }
        return out;
    }

    private static void addLocalizedName(Language lang, String descriptionId, Set<String> seen, List<String> out) {
        if (descriptionId == null || descriptionId.isEmpty() || !lang.has(descriptionId)) return;
        String translated = lang.getOrDefault(descriptionId, "");
        if (translated == null || translated.isEmpty()) return;
        for (String part : NON_LETTER_SPLIT.split(translated)) {
            if (part.length() < 4 || !isPureAlphabetic(part)) continue;
            String lower = part.toLowerCase(Locale.GERMAN);
            if (!seen.add(lower)) continue;
            if (FamilyFriendlyFilter.check(lower, FamilyFriendlyFilter.FilterMode.ALL).isPresent()) continue;
            out.add(lower);
        }
    }

    private static boolean isPureAlphabetic(String word) {
        for (int i = 0; i < word.length(); i++) {
            if (!Character.isLetter(word.charAt(i))) return false;
        }
        return true;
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
