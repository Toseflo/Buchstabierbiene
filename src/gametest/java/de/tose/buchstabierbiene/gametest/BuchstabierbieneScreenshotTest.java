package de.tose.buchstabierbiene.gametest;

import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ModConfigScreen;
import de.tose.buchstabierbiene.ui.BienenHeftScreen;
import de.tose.buchstabierbiene.ui.CapsLockHelpScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import java.util.List;

public final class BuchstabierbieneScreenshotTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(mc -> BuchstabierbieneClient.engine().isReady(), 20 * 60);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getServer().runCommand("gamerule send_command_feedback false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            context.waitFor(mc -> mc.player != null);
            context.waitTicks(15);

            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.getWindow().setWindowed(960, 540);
            });
            context.waitTicks(5);

            // Seed sample practice words with realistic FRESCH strategy tips & varying honeycomb progress
            context.runOnClient(mc -> {
                BienenHeft.recordImproved("heuser", "Häuser", "kommt von Haus", true);
                BienenHeft.recordImproved("fil", "viel", "Merkwort mit v · langes i = ie", true);
                BienenHeft.recordImproved("hunt", "Hund", "Verlängere: Hunde", false);
                BienenHeft.recordImproved("bwoner", "Bewohner", "mit stummem h", false);
                // Give two entries 1 and 2 filled honeycomb cells so we can visually inspect filled + empty cells
                for (var e : BienenHeft.getPracticeWords()) {
                    if (e.word.equals("viel")) e.timesMastered = 2;
                    else if (e.word.equals("Häuser")) e.timesMastered = 1;
                }
            });

            // 1. Chat with 3 errors (wait 24 ticks so 1.0s typing pause elapses cleanly!)
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                mc.gui.setScreen(new ChatScreen("ich baue heuser und wi fil", false));
            });
            context.waitTicks(24);
            context.takeScreenshot(TestScreenshotOptions.of("01_chat_suggestions").disableCounterPrefix());

            // 2. Chat in "Selbst abtippen" mode
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = true;
                mc.gui.setScreen(new ChatScreen("ich habe heuser bekomen", false));
            });
            context.waitTicks(24);
            context.takeScreenshot(TestScreenshotOptions.of("02_chat_selftype").disableCounterPrefix());

            // 3. Chat with gentle family-friendly hint
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                mc.gui.setScreen(new ChatScreen("ja das ist kake", false));
            });
            context.waitTicks(24);
            context.takeScreenshot(TestScreenshotOptions.of("03_chat_friendly_hint").disableCounterPrefix());

            // 4. Full custom illustrated "Mein Bienen-Heft" screen
            context.runOnClient(mc -> mc.gui.setScreen(new BienenHeftScreen(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("04_bienen_heft").disableCounterPrefix());

            // 5. Self-explanatory Honey Card Settings screen
            context.runOnClient(mc -> mc.gui.setScreen(new ModConfigScreen(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("05_settings").disableCounterPrefix());

            // 6. Edge-case check: First word misspelled + existing chat messages behind the suggestion UI
            world.getServer().runCommand("say Hallo zusammen! Kommt wer mit in die Mine?");
            world.getServer().runCommand("say Ich baue gerade ein grosses Baumhaus am Fluss!");
            world.getServer().runCommand("say Wer hat noch ein paar Fackeln oder Holz uebrig?");
            context.waitTicks(6);
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                mc.gui.setScreen(new ChatScreen("fil spass beim bauen", false));
            });
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("06_chat_firstword_history").disableCounterPrefix());

            // 7. Visual Caps-Lock keyboard-sketch help popup
            context.runOnClient(mc -> mc.gui.setScreen(new CapsLockHelpScreen(null)));
            context.waitTicks(4);
            context.takeScreenshot(TestScreenshotOptions.of("07_capslock_help").disableCounterPrefix());

            // 8. Sign editor with wavy underlines across lines + suggestion bar (close pause screen first so server places sign!)
            context.runOnClient(mc -> mc.gui.setScreen(null));
            context.waitTicks(2);
            world.getServer().runCommand("execute at @p run setblock ~ ~ ~2 oak_sign");
            context.waitTicks(6);
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                BlockPos signPos = mc.player.blockPosition().offset(0, 0, 2);
                if (mc.level.getBlockEntity(signPos) instanceof SignBlockEntity realSign) {
                    List<Component> lines = List.of(
                        Component.literal("Wilkommen"),
                        Component.literal("im heuser dorf"),
                        Component.literal("fil spass!"),
                        Component.literal("")
                    );
                    SignText text = new SignText(lines, lines, DyeColor.BLACK, false);
                    realSign.setText(text, SignTextSlot.FRONT);
                    mc.gui.setScreen(new SignEditScreen(realSign, SignTextSlot.FRONT, false));
                }
            });
            context.waitTicks(24);
            context.takeScreenshot(TestScreenshotOptions.of("08_sign_helper").disableCounterPrefix());

            context.runOnClient(mc -> mc.gui.setScreen(null));
        }
    }
}
