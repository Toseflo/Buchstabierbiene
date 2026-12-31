package de.tose.buchstabierbiene;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.arguments.MessageArgument;
import de.tose.buchstabierbiene.core.ServerVocabMemory;
import de.tose.buchstabierbiene.core.SpellEngine;
import de.tose.buchstabierbiene.core.TextTokenizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

/**
 * Lightweight, throttled scanner that reads trusted Tier-1 server vocabulary directly from
 * Minecraft client state:
 * 1) Custom dimensions (levels)
 * 2) Scoreboard sidebar title & entries (e.g. "Welt: Bauwelt")
 * 3) Server command tree literals under /warp, /server, /welt, /world, /mv, /event
 *    plus silent plugin namespace prefixes (<plugin>:<cmd>) and long root commands
 * 4) Optional server resource-pack word list: assets/buchstabierbiene/server_words.txt
 */
public final class ServerContextScanner {
    private static final Set<String> VANILLA_DIMS = Set.of("overworld", "the_nether", "the_end");
    private static final Set<String> WORLD_COMMANDS = Set.of("warp", "warps", "server", "welt", "welten", "world", "mv", "event");
    private static final Set<String> GENERIC_COMMAND_NAMESPACES = Set.of("minecraft", "bukkit", "spigot", "paper", "vanilla");
    private static final Identifier RESOURCE_PACK_WORDS = Identifier.fromNamespaceAndPath(BuchstabierbieneClient.MOD_ID, "server_words.txt");

    private static ClientPacketListener lastConnection = null;
    private static volatile String activeServerKey = "";
    private static long lastScanMs = 0L;
    private static long lastPackScanMs = 0L;
    private static long lastVocabSaveMs = 0L;

    private ServerContextScanner() {}

    /**
     * Collects all online player usernames plus TabList /nick display tokens.
     * Shared across BeeChatBar, BeeSignBar, and ChatComponentMixin.
     */
    public static Collection<String> getOnlinePlayerNames() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return List.of();
        List<String> names = new ArrayList<>();
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            if (info.getProfile() != null && info.getProfile().name() != null) {
                names.add(info.getProfile().name());
            }
            if (info.getTabListDisplayName() != null) {
                String tabText = info.getTabListDisplayName().getString();
                for (TextTokenizer.Token tok : TextTokenizer.tokenize(tabText)) {
                    if (tok.text().length() >= 3) {
                        names.add(tok.text());
                    }
                }
            }
        }
        return names;
    }

    /**
     * Computes the anonymous, normalized server/world key for the active connection.
     */
    private static String currentServerKey(Minecraft mc) {
        if (mc == null) return "";
        String raw;
        if (mc.getCurrentServer() != null && mc.getCurrentServer().ip != null && !mc.getCurrentServer().ip.isBlank()) {
            raw = mc.getCurrentServer().ip;
        } else if (mc.isLocalServer() && mc.getSingleplayerServer() != null) {
            raw = "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        } else {
            raw = "unknown";
        }
        return ServerVocabStore.normalizeServerKey(raw);
    }

    /**
     * Immediately persists the active server's vocabulary state (e.g. after manual removal in WordListScreen).
     */
    public static void flushActiveServerVocabNow() {
        final String key = activeServerKey;
        if (key == null || key.isEmpty()) return;
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;
        lastVocabSaveMs = System.currentTimeMillis();
        BuchstabierbieneClient.runAsyncIo(() -> {
            ServerVocabStore.saveForServer(key, engine.exportServerVocabState());
            engine.markServerVocabClean();
        });
    }

    /**
     * Ultra-cheap reference check so disconnecting or switching servers immediately saves dirty
     * anonymous server vocabulary for the previous server, wipes RAM-only session state, and loads
     * persisted server vocabulary for the new server.
     */
    public static void ensureSessionCurrent() {
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        if (conn != lastConnection) {
            final String prevKey = activeServerKey;
            final String nextKey = (conn != null) ? currentServerKey(mc) : "";
            lastConnection = conn;
            activeServerKey = nextKey;
            lastScanMs = 0L;
            lastPackScanMs = 0L;
            lastVocabSaveMs = System.currentTimeMillis();
            final long todayEpochDay = LocalDate.now().toEpochDay();

            // Sequence session save + reset + load on the single-threaded IO executor so previously queued
            // chat/UI tasks from the old server finish before clearing, preventing stale server vocab leakage!
            BuchstabierbieneClient.runAsyncIo(() -> {
                if (prevKey != null && !prevKey.isEmpty() && engine.hasDirtyServerVocab()) {
                    ServerVocabStore.saveForServer(prevKey, engine.exportServerVocabState());
                    engine.markServerVocabClean();
                }
                engine.clearSessionState();
                TextTokenizer.clearDynamicChatCommands();
                if (!nextKey.isEmpty()) {
                    ServerVocabMemory.PersistedServerState loaded = ServerVocabStore.loadForServer(nextKey);
                    if (loaded != null) {
                        engine.importServerVocabState(loaded);
                    }
                    engine.recordServerActivity(todayEpochDay);
                }
            });
        }
    }

    /**
     * Refreshes Tier-1 server vocabulary (throttled to once every 5 seconds, zero tick overhead).
     * Automatically resets RAM-only session state on disconnect or server switch.
     */
    public static void refreshIfNeeded() {
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;

        ensureSessionCurrent();
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        if (conn == null || !ModConfig.get().learnServerWords) return;

        long now = System.currentTimeMillis();
        if (now - lastScanMs < 5_000L) return;
        lastScanMs = now;

        // Snapshot lightweight UI strings on the render thread (<0.05 ms), then run all
        // command-tree scanning, Hunspell vocabulary processing, and resource-pack I/O asynchronously!
        List<String> uiTexts = new ArrayList<>();
        try {
            for (ResourceKey<Level> key : conn.levels()) {
                String path = key.identifier().getPath();
                if (!VANILLA_DIMS.contains(path)) {
                    uiTexts.add(path.replace('_', ' '));
                }
            }
        } catch (Exception ignored) {}

        try {
            if (mc.level != null) {
                Scoreboard sb = mc.level.getScoreboard();
                Objective sidebar = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
                if (sidebar != null) {
                    uiTexts.add(sidebar.getDisplayName().getString());
                    for (PlayerScoreEntry entry : sb.listPlayerScores(sidebar)) {
                        if (entry.display() != null) {
                            uiTexts.add(entry.display().getString());
                        } else if (entry.owner() != null) {
                            uiTexts.add(entry.owner());
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        // Snapshot command-tree literals, plugin terms & chat commands on the main thread (prevents ConcurrentModificationException)
        Set<String> chatCmdsSnapshot = null;
        Set<String> pluginTermsSnapshot = null;
        var cmdRoot = conn.getCommands() != null ? conn.getCommands().getRoot() : null;
        if (cmdRoot != null) {
            try {
                for (String cmd : WORLD_COMMANDS) {
                    CommandNode<?> node = cmdRoot.getChild(cmd);
                    if (node == null) continue;
                    for (CommandNode<?> child : node.getChildren()) {
                        if (child instanceof LiteralCommandNode<?> lit) {
                            uiTexts.add(lit.getLiteral().replace('_', ' '));
                        }
                    }
                }
                Set<String> chatCmds = new HashSet<>();
                Set<String> pluginTerms = new HashSet<>();
                for (CommandNode<?> node : cmdRoot.getChildren()) {
                    if (!(node instanceof LiteralCommandNode<?> lit)) continue;
                    String literal = lit.getLiteral();
                    int colon = literal.indexOf(':');
                    if (colon > 0) {
                        String ns = literal.substring(0, colon);
                        if (ns.length() >= 3 && ns.length() <= 24 && isAsciiLettersOnly(ns)) {
                            String nsLow = ns.toLowerCase(Locale.ROOT);
                            if (!GENERIC_COMMAND_NAMESPACES.contains(nsLow)) {
                                pluginTerms.add(nsLow);
                            }
                        }
                    } else if (colon < 0 && literal.length() >= 5 && literal.length() <= 22 && isAsciiLettersOnly(literal)) {
                        pluginTerms.add(literal.toLowerCase(Locale.ROOT));
                    }
                    boolean hasLiteralSub = false;
                    boolean hasMessageArg = false;
                    for (CommandNode<?> child : node.getChildren()) {
                        if (child instanceof LiteralCommandNode<?>) {
                            hasLiteralSub = true;
                        } else if (child instanceof ArgumentCommandNode<?, ?> arg) {
                            if (arg.getType() instanceof MessageArgument) {
                                hasMessageArg = true;
                            } else if (arg.getType() instanceof StringArgumentType sat
                                    && sat.getType() == StringArgumentType.StringType.GREEDY_PHRASE) {
                                String name = arg.getName().toLowerCase(Locale.ROOT);
                                if (name.contains("msg") || name.contains("message") || name.contains("chat") || name.contains("nachricht")) {
                                    hasMessageArg = true;
                                }
                            }
                        }
                    }
                    if (hasMessageArg && !hasLiteralSub) {
                        chatCmds.add(literal.toLowerCase(Locale.ROOT));
                    }
                }
                chatCmdsSnapshot = chatCmds;
                pluginTermsSnapshot = pluginTerms;
            } catch (Exception ignored) {}
        }

        boolean scanPack = (now - lastPackScanMs >= 30_000L);
        if (scanPack) {
            lastPackScanMs = now;
        }
        boolean saveVocab = (now - lastVocabSaveMs >= 30_000L) && !activeServerKey.isEmpty();
        if (saveVocab) {
            lastVocabSaveMs = now;
        }
        final String currentKey = activeServerKey;
        final Set<String> finalChatCmds = chatCmdsSnapshot;
        final Set<String> finalPluginTerms = pluginTermsSnapshot;

        BuchstabierbieneClient.runAsyncIo(() -> {
            for (String txt : uiTexts) {
                engine.observeServerUiText(txt);
            }
            if (finalChatCmds != null) {
                TextTokenizer.setDynamicChatCommands(finalChatCmds);
            }
            if (finalPluginTerms != null) {
                engine.replaceSessionPluginTerms(finalPluginTerms);
            }
            if (scanPack) {
                loadResourcePackWords(mc, engine);
            }
            if (saveVocab && !currentKey.isEmpty() && engine.hasDirtyServerVocab()) {
                ServerVocabStore.saveForServer(currentKey, engine.exportServerVocabState());
                engine.markServerVocabClean();
            }
        });
    }

    private static boolean isAsciiLettersOnly(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) {
                return false;
            }
        }
        return true;
    }

    private static void loadResourcePackWords(Minecraft mc, SpellEngine engine) {
        try {
            List<Resource> resources = mc.getResourceManager().getResourceStack(RESOURCE_PACK_WORDS);
            if (resources.isEmpty()) return;
            List<String> words = new ArrayList<>();
            for (Resource res : resources) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(res.open(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        int hash = line.indexOf('#');
                        if (hash >= 0) line = line.substring(0, hash);
                        line = line.trim();
                        if (!line.isEmpty()) {
                            words.add(line);
                        }
                    }
                }
            }
            engine.replaceResourcePackWords(words);
        } catch (Exception ignored) {}
    }
}
