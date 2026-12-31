package de.tose.buchstabierbiene.gametest;

import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.CustomWordsStore;
import de.tose.buchstabierbiene.LearnerProfileStore;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ModConfigScreen;
import de.tose.buchstabierbiene.NicknameStore;
import de.tose.buchstabierbiene.core.ClozeTrainer;
import de.tose.buchstabierbiene.core.LearnerProfile;
import de.tose.buchstabierbiene.core.ProgressStats;
import de.tose.buchstabierbiene.ui.BienenHeftScreen;
import de.tose.buchstabierbiene.ui.CapsLockHelpScreen;
import de.tose.buchstabierbiene.ui.WordListScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

            // Seed rich, 100% synthetic elementary-school learner state (2 Bienenstreifen, 124 Sterne = Super-Biene)
            context.runOnClient(mc -> seedShowcaseState());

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

            // 5. Self-explanatory Honey Card Settings screen (with 2 Bienenstreifen badge!)
            context.runOnClient(mc -> mc.gui.setScreen(new ModConfigScreen(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("05_settings").disableCounterPrefix());

            // 7. Visual Caps-Lock keyboard-sketch help popup
            context.runOnClient(mc -> mc.gui.setScreen(new CapsLockHelpScreen(null)));
            context.waitTicks(4);
            context.takeScreenshot(TestScreenshotOptions.of("07_capslock_help").disableCounterPrefix());

            // 8. Sign editor with wavy underlines across lines + suggestion bar (clean background before chat spam!)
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

            // 9. Writable Book editor with BeeBookBar honey suggestion strip
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
                WritableBookContent content = new WritableBookContent(List.of(
                    Filterable.passThrough("Heute baue ich ein Baumhaus im walt und finde fil Holz!")
                ));
                mc.gui.setScreen(new BookEditScreen(mc.player, book, InteractionHand.MAIN_HAND, content));
            });
            context.waitTicks(24);
            context.takeScreenshot(TestScreenshotOptions.of("09_book_helper").disableCounterPrefix());

            // 10. Inline Caps-Lock banner with "Klein machen" & "Ausschalten?" buttons
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                mc.gui.setScreen(new ChatScreen("ICH BAUE EIN BAUMHAUS MIT HOLZ", false));
            });
            context.waitTicks(8);
            context.takeScreenshot(TestScreenshotOptions.of("10_chat_capslock_banner").disableCounterPrefix());

            // 14. "Wörter & Namen" management screen (custom words, server terms, nicknames)
            context.runOnClient(mc -> mc.gui.setScreen(new WordListScreen(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("14_word_list").disableCounterPrefix());

            // Switch to desktop height (1040x680 @ guiScale 2 = 520x340 scaled) so the taller responsive
            // Bienen-Heft (404x296) showcases all 7 rows, 2-column Training cards, and the ~111px curve!
            context.runOnClient(mc -> mc.getWindow().setWindowed(1040, 680));
            context.waitTicks(5);

            // 4. Full custom illustrated "Mein Bienen-Heft" — Wörter tab (with Zum Üben / Kann ich filter pills)
            context.runOnClient(mc -> mc.gui.setScreen(BienenHeftScreen.openWordsTab(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("04_bienen_heft").disableCounterPrefix());

            // 11. "Mein Bienen-Heft" — Training tab (default left-most tab! Bunter 5-Satz-Mix + 2-column rules + Meisterwabe ✦)
            context.runOnClient(mc -> mc.gui.setScreen(new BienenHeftScreen(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("11_bienen_heft_training").disableCounterPrefix());

            // 12. "Mein Bienen-Heft" — Fortschritt tab (1 Jahr, Schreib-Sicherheit curve + vacation bridge + level-up diamond)
            context.runOnClient(mc -> mc.gui.setScreen(
                BienenHeftScreen.openProgressTab(null, ProgressStats.Range.YEAR_12M, ProgressStats.ChartMetric.ACCURACY)
            ));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("12_bienen_heft_fortschritt").disableCounterPrefix());

            // 13. "Mein Bienen-Heft" — "Deine 3 Bienenstreifen" kid-friendly info page
            context.runOnClient(mc -> mc.gui.setScreen(BienenHeftScreen.openStripesInfo(null)));
            context.waitTicks(6);
            context.takeScreenshot(TestScreenshotOptions.of("13_bienen_heft_stripes").disableCounterPrefix());

            // 6. Edge-case check: First word misspelled + existing chat messages behind the suggestion UI (last so chat stays clean above!)
            context.runOnClient(mc -> {
                mc.gui.setScreen(null);
                mc.getWindow().setWindowed(960, 540);
            });
            context.waitTicks(4);
            world.getServer().runCommand("say Hallo zusammen! Kommt wer mit in die Mine?");
            world.getServer().runCommand("say Ich baue gerade ein grosses Baumhaus am Fluss!");
            world.getServer().runCommand("say Wer hat noch ein paar Fackeln oder Holz uebrig?");
            context.waitTicks(6);
            context.runOnClient(mc -> {
                ModConfig.get().selfTypeMode = false;
                mc.gui.setScreen(new ChatScreen("fil spass beim bauen", false));
            });
            context.waitTicks(24);
            context.takeScreenshot(TestScreenshotOptions.of("06_chat_firstword_history").disableCounterPrefix());

            context.runOnClient(mc -> mc.gui.setScreen(null));
        }
    }

    private static void seedShowcaseState() {
        // Level 2 ("2 Bienenstreifen · Sicherer Schreiber") — relatable mid-journey state!
        ModConfig.get().adaptiveScaffolding = true;
        LearnerProfileStore.profile().initializeLevel(LearnerProfile.Level.PRACTICED);
        BuchstabierbieneClient.engine().setScaffoldingLevel(2);

        // Practice words (tab "Wörter") + mastered words (tab "Kann ich")
        BienenHeft.recordImproved("heuser", "Häuser", true);
        BienenHeft.recordImproved("fil", "viel", true);
        BienenHeft.recordImproved("spilen", "spielen", false);
        BienenHeft.recordImproved("bwoner", "Bewohner", false);
        BienenHeft.recordImproved("hunt", "Hund", false);
        BienenHeft.recordImproved("geshänk", "Geschenk", false);
        BienenHeft.recordImproved("fileicht", "vielleicht", false);
        BienenHeft.recordImproved("baumhauss", "Baumhaus", false);
        BienenHeft.recordImproved("froinde", "Freunde", false);
        BienenHeft.recordImproved("plözlich", "plötzlich", false);

        for (var e : BienenHeft.getPracticeWords()) {
            switch (e.word) {
                case "viel", "spielen" -> e.timesMastered = 2;
                case "Häuser", "Bewohner" -> e.timesMastered = 1;
                case "Geschenk", "vielleicht", "Baumhaus", "Freunde", "plötzlich" -> e.timesMastered = 3;
                default -> {}
            }
        }

        // Training rules: show breadth-first progression across all states on page 1
        // (2 fresh 0/3 with Chat-dot, 4 at 1/3, 4 at 2/3, plus Funkel-Meisterwabe ✦1/✦2 right below!)
        Map<String, BienenHeft.RuleProgress> rules = new LinkedHashMap<>();
        long oldTs = System.currentTimeMillis() - 48L * 3_600_000L;
        List<ClozeTrainer.RuleInfo> allRules = ClozeTrainer.getAllRules(false);
        for (int i = 0; i < allRules.size(); i++) {
            String id = allRules.get(i).id();
            if (id.equals("seid_seit")) {
                rules.put(id, makeRule(0, 2, 0L, false));
            } else if (id.equals("wieder_wider")) {
                rules.put(id, makeRule(0, 0, 0L, false));
            } else if (id.equals("das_dass") || id.equals("war_wahr") || id.equals("mehr_meer") || id.equals("den_denn")) {
                rules.put(id, makeRule(1, id.equals("das_dass") ? 1 : 0, oldTs, false));
            } else if (id.equals("viel_fiel") || id.equals("tot_tod") || id.equals("wen_wenn") || id.equals("ie_langes_i")) {
                rules.put(id, makeRule(2, id.equals("viel_fiel") ? 1 : 0, oldTs, false));
            } else if (i % 3 == 0) {
                rules.put(id, makeRule(4, 0, oldTs - 5L * 86_400_000L, false)); // ✦2 Meisterwabe!
            } else {
                rules.put(id, makeRule(3, 0, oldTs - 4L * 86_400_000L, false)); // ✦1 Meisterwabe!
            }
        }

        // 1-year realistic writing-confidence progression (26 x 14-day buckets):
        // Starts around 75/100 on 1 Bienenstreifen, climbs steadily, reaches 2 Bienenstreifen ~5 months ago,
        // includes a 3-week vacation pause (~3 months ago) -> renders the calm dashed vacation bridge,
        // and finishes around 92/100!
        LocalDate today = LocalDate.now();
        int[] pctPerTwoWeeks = {
            75, 76, 77, 76, 79, 80, 79, 81, 83, 82,
            84, 85, 86, 85, 87, 86, -1, -1, 86, 88,
            89, 88, 90, 91, 90, 92
        };
        Map<LocalDate, ProgressStats.DailyProgress> daily = new LinkedHashMap<>();
        int activeDays = 0;
        int totalClean = 0;
        int totalYearStars = 0;
        for (int b = 0; b < pctPerTwoWeeks.length; b++) {
            int pct = pctPerTwoWeeks[b];
            if (pct < 0) continue; // realistic summer-vacation pause!
            int daysAgoStart = (25 - b) * 14 + 10;
            int level = b >= 11 ? 2 : 1; // Bienenstreifen 1 -> 2 milestone at bucket 11!
            int[] offsets = {0, 4, 8};
            for (int j = 0; j < offsets.length; j++) {
                LocalDate d = today.minusDays(Math.max(0, daysAgoStart - offsets[j]));
                if (d.isAfter(today)) continue;
                int words = 28 + ((b * 7 + j * 5) % 18);
                int dayPct = Math.max(60, Math.min(98, pct + (j - 1)));
                int correct = (int) Math.round(words * (dayPct / 100.0));
                ProgressStats.DailyProgress dp = new ProgressStats.DailyProgress();
                dp.totalWordsChecked = words;
                dp.correctWordsChecked = correct;
                dp.beesEarned = 2 + ((b + j) % 4);
                dp.cleanMessages = 3 + ((b + j) % 5);
                dp.masteredWords = (j == 2 && b % 3 == 0) ? 1 : 0;
                dp.clozeRounds = (j == 1) ? 1 : 0;
                dp.activeLevel = level;
                daily.put(d, dp);
                activeDays++;
                totalClean += dp.cleanMessages;
                totalYearStars += dp.beesEarned;
            }
        }
        BienenHeft.seedDemoProgress(totalYearStars, activeDays, totalClean, 19, daily, rules);

        // Seed clean, synthetic custom words & nicknames for WordListScreen screenshot
        List<String> demoWords = List.of("Baumhausdorf", "Dekoobjekte", "Drachenfels", "Plotwelt");
        for (String w : demoWords) {
            CustomWordsStore.addWord(w);
        }
        BuchstabierbieneClient.engine().addCustomWords(demoWords);
        List<String> demoNicks = List.of("Froschi", "Baumeister", "Sternchen");
        for (String n : demoNicks) {
            NicknameStore.addManualNickname(n);
        }
        BuchstabierbieneClient.engine().addPersistentNicknames(demoNicks);
    }

    private static BienenHeft.RuleProgress makeRule(int honeycombs, int triggeredInChat, long lastPracticedMs, boolean needsReview) {
        BienenHeft.RuleProgress rp = new BienenHeft.RuleProgress();
        rp.honeycombs = honeycombs;
        rp.timesTriggeredInChat = triggeredInChat;
        rp.lastPracticedMs = lastPracticedMs;
        rp.needsReview = needsReview;
        return rp;
    }
}
