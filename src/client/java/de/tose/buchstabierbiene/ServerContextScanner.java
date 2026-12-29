package de.tose.buchstabierbiene;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.arguments.MessageArgument;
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
import java.util.*;

/**
 * Lightweight, throttled scanner that reads trusted Tier-1 server vocabulary directly from
 * Minecraft client state:
 * 1) Custom dimensions (levels)
 * 2) Scoreboard sidebar title & entries (e.g. "Welt: Bauwelt")
 * 3) Server command tree literals under /warp, /server, /welt, /world, /mv, /event
 * 4) Optional server resource-pack word list: assets/buchstabierbiene/server_words.txt
 */
public final class ServerContextScanner {
    private static final Set<String> VANILLA_DIMS = Set.of("overworld", "the_nether", "the_end");
    private static final Set<String> WORLD_COMMANDS = Set.of("warp", "warps", "server", "welt", "welten", "world", "mv", "event");
    private static final Identifier RESOURCE_PACK_WORDS = Identifier.fromNamespaceAndPath(BuchstabierbieneClient.MOD_ID, "server_words.txt");

    private static ClientPacketListener lastConnection = null;
    private static long lastScanMs = 0L;
    private static long lastPackScanMs = 0L;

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
     * Ultra-cheap reference check so disconnecting or switching servers immediately wipes RAM-only
     * session state (even before the player opens the chat bar).
     */
    public static void ensureSessionCurrent() {
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;
        ClientPacketListener conn = Minecraft.getInstance().getConnection();
        if (conn != lastConnection) {
            lastConnection = conn;
            lastScanMs = 0L;
            lastPackScanMs = 0L;
            // Sequence session reset on the IO executor so previously queued chat/UI tasks from the old server
            // finish before clearing, preventing stale server vocabulary from leaking into the new server!
            BuchstabierbieneClient.runAsyncIo(() -> {
                engine.clearSessionState();
                TextTokenizer.clearDynamicChatCommands();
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

        // Snapshot command-tree literals & chat commands on the main thread (prevents ConcurrentModificationException)
        Set<String> chatCmdsSnapshot = null;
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
                for (CommandNode<?> node : cmdRoot.getChildren()) {
                    if (!(node instanceof LiteralCommandNode<?> lit)) continue;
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
                        chatCmds.add(lit.getLiteral().toLowerCase(Locale.ROOT));
                    }
                }
                chatCmdsSnapshot = chatCmds;
            } catch (Exception ignored) {}
        }

        boolean scanPack = (now - lastPackScanMs >= 30_000L);
        if (scanPack) {
            lastPackScanMs = now;
        }
        final Set<String> finalChatCmds = chatCmdsSnapshot;

        BuchstabierbieneClient.runAsyncIo(() -> {
            for (String txt : uiTexts) {
                engine.observeServerUiText(txt);
            }
            if (finalChatCmds != null) {
                TextTokenizer.setDynamicChatCommands(finalChatCmds);
            }
            if (scanPack) {
                loadResourcePackWords(mc, engine);
            }
        });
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
