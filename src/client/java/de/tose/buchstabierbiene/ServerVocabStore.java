package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.tose.buchstabierbiene.core.ServerVocabMemory;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Local-only per-server persistence for anonymous learned server vocabulary
 * ({@code config/buchstabierbiene/server_vocab.json}, max 16 servers with LRU pruning).
 *
 * Privacy guarantees:
 * - Server addresses / world IDs are hashed to short anonymous SHA-256 keys (no plaintext IPs or names).
 * - Only anonymous vocabulary terms and server-level activity counters are stored — never player names
 *   or player accuracy statistics.
 * - Writes happen atomically ({@code .tmp} + {@code REPLACE_EXISTING}) off the render thread.
 */
public final class ServerVocabStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_SERVERS = 16;
    private static final String HASH_SALT = "buchstabierbiene-server-v1:";
    private static final Pattern ALREADY_NORMALIZED = Pattern.compile("^srv_[0-9a-f]{16}$");

    private static StoreFile cache;

    private static final class StoreFile {
        int version = 1;
        Map<String, ServerEntry> servers = new LinkedHashMap<>();
    }

    private static final class ServerEntry {
        long lastAccessedEpochMillis;
        ServerVocabMemory.PersistedServerState state;

        ServerEntry() {}

        ServerEntry(long lastAccessedEpochMillis, ServerVocabMemory.PersistedServerState state) {
            this.lastAccessedEpochMillis = lastAccessedEpochMillis;
            this.state = state;
        }
    }

    private ServerVocabStore() {}

    /**
     * Converts any raw server address (e.g. {@code play.example.de:25565}) or world identifier into a
     * deterministic, anonymous short SHA-256 key ({@code srv_<16 hex chars>}).
     * Never returns plaintext IPs, hostnames, or world names. Idempotent for already-normalized keys.
     */
    public static String normalizeServerKey(String rawAddressOrWorld) {
        if (rawAddressOrWorld == null) return "";
        String cleaned = rawAddressOrWorld.trim().toLowerCase(Locale.ROOT);
        if (cleaned.isEmpty()) return "";
        if (ALREADY_NORMALIZED.matcher(cleaned).matches()) {
            return cleaned;
        }
        // Normalize default Minecraft port and trailing DNS root dot so equivalent addresses share one key
        if (cleaned.endsWith(":25565")) {
            cleaned = cleaned.substring(0, cleaned.length() - 6);
        }
        while (cleaned.endsWith(".")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (cleaned.isEmpty()) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((HASH_SALT + cleaned).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(20);
            sb.append("srv_");
            for (int i = 0; i < 8; i++) {
                sb.append(Character.forDigit((digest[i] >>> 4) & 0xF, 16));
                sb.append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Loads persisted vocabulary state for the given server key (raw or pre-normalized), or {@code null}
     * if no vocabulary has been saved for this server yet.
     */
    public static synchronized ServerVocabMemory.PersistedServerState loadForServer(String serverKey) {
        String key = normalizeServerKey(serverKey);
        if (key.isEmpty()) return null;
        StoreFile store = ensureLoaded(defaultStorePath());
        ServerEntry entry = store.servers.get(key);
        if (entry == null || entry.state == null) {
            return null;
        }
        entry.lastAccessedEpochMillis = System.currentTimeMillis();
        return entry.state.copy();
    }

    /**
     * Persists anonymous vocabulary state for the given server key (raw or pre-normalized), enforcing
     * the 16-server LRU cap and writing atomically on {@link BuchstabierbieneClient#runAsyncIo(Runnable)}.
     */
    public static synchronized void saveForServer(String serverKey, ServerVocabMemory.PersistedServerState state) {
        String key = normalizeServerKey(serverKey);
        if (key.isEmpty()) return;
        Path path = defaultStorePath();
        StoreFile store = ensureLoaded(path);

        boolean hasTerms = state != null && state.terms != null && !state.terms.isEmpty();
        if (!hasTerms) {
            if (store.servers.remove(key) == null) {
                return;
            }
        } else {
            store.servers.put(key, new ServerEntry(System.currentTimeMillis(), state.copy()));
            pruneLruServers(store);
        }

        String snapshot = GSON.toJson(store);
        BuchstabierbieneClient.runAsyncIo(() -> writeAtomically(path, snapshot));
    }

    private static Path defaultStorePath() {
        return FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("server_vocab.json");
    }

    private static StoreFile ensureLoaded(Path path) {
        if (cache != null) return cache;
        StoreFile loaded = new StoreFile();
        if (Files.exists(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                StoreFile parsed = GSON.fromJson(json, StoreFile.class);
                if (parsed != null && parsed.servers != null) {
                    for (Map.Entry<String, ServerEntry> e : parsed.servers.entrySet()) {
                        String normKey = normalizeServerKey(e.getKey());
                        if (!normKey.isEmpty() && e.getValue() != null && e.getValue().state != null) {
                            loaded.servers.put(normKey, e.getValue());
                        }
                    }
                    pruneLruServers(loaded);
                }
            } catch (Exception e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/server_vocab.json nicht laden.", e);
            }
        }
        cache = loaded;
        return cache;
    }

    private static void pruneLruServers(StoreFile store) {
        while (store.servers.size() > MAX_SERVERS) {
            String oldestKey = null;
            long oldestTs = Long.MAX_VALUE;
            for (Map.Entry<String, ServerEntry> e : store.servers.entrySet()) {
                long ts = e.getValue() != null ? e.getValue().lastAccessedEpochMillis : 0L;
                if (oldestKey == null || ts < oldestTs) {
                    oldestTs = ts;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey != null) {
                store.servers.remove(oldestKey);
            } else {
                break;
            }
        }
    }

    private static void writeAtomically(Path path, String snapshot) {
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            BuchstabierbieneClient.LOGGER.warn("Konnte buchstabierbiene/server_vocab.json nicht speichern.", e);
        }
    }
}
