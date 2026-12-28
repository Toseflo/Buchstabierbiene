package de.tose.buchstabierbiene;

import de.tose.buchstabierbiene.ui.BeeSprite;
import de.tose.buchstabierbiene.ui.BienenHeftScreen;
import de.tose.buchstabierbiene.ui.HoneyUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Self-explanatory, warm honey-themed settings screen for Buchstabierbiene:
 * Balanced 2x5 grid (10 self-explanatory options, zero scrolling even at 480x270).
 */
public final class ModConfigScreen extends Screen {
    private final Screen parent;
    private int leftX, colW, gapX, fullW, topY;

    public ModConfigScreen(Screen parent) {
        super(Component.literal("Buchstabierbiene — Einstellungen"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig cfg = ModConfig.get();
        gapX = 10;
        colW = Math.min(230, (this.width - 32 - gapX) / 2);
        fullW = colW * 2 + gapX;
        leftX = this.width / 2 - colW - gapX / 2;
        int rightX = this.width / 2 + gapX / 2;
        boolean roomy = this.height >= 295;
        int strictH = roomy ? 22 : 20;
        int cardH = roomy ? 34 : 29;
        int stepY = roomy ? 38 : 32;
        int totalH = 34 + strictH + 6 + stepY * 5 + 6 + 22;
        topY = Math.max(4, (this.height - totalH) / 2);

        // Prominent full-width strictness selector bar right below header
        int strictY = topY + 34;
        this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX, strictY, fullW, strictH,
            strictnessLabel(cfg.safeStrictness()),
            HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                cfg.strictness = cfg.safeStrictness().next();
                BuchstabierbieneClient.engine().setStrictness(cfg.strictness);
                this.rebuildWidgets();
            }
        ));

        int startY = strictY + strictH + 6;

        // Balanced 2x5 grid (10 self-explanatory options, zero scrolling even at 480x270!)
        // Left column: Lernen & Sprache
        addCard(leftX, startY, colW, cardH,
            "Rechtschreibhilfe", "Buchstabierbiene ein- oder ausschalten",
            () -> cfg.enabled, v -> cfg.enabled = v);

        addCard(leftX, startY + stepY, colW, cardH,
            "Hilfe auf Schildern", "Vorschläge beim Schilder schreiben",
            () -> cfg.enableSigns, v -> cfg.enableSigns = v);

        addCard(leftX, startY + stepY * 2, colW, cardH,
            "Selbst abtippen", "Wort abschreiben statt anklicken",
            () -> cfg.selfTypeMode, v -> cfg.selfTypeMode = v);

        addCard(leftX, startY + stepY * 3, colW, cardH,
            "Englische Wörter", "Erlaubt z. B. cool, nice oder spawn",
            () -> cfg.enableEnglish, v -> {
                cfg.enableEnglish = v;
                BuchstabierbieneClient.engine().setEnableEnglish(v);
            });

        addCard(leftX, startY + stepY * 4, colW, cardH,
            "Schweizer Deutsch", "Erlaubt ss statt ß (z. B. weiss, gross)",
            () -> cfg.swissGerman, v -> {
                cfg.swissGerman = v;
                BuchstabierbieneClient.engine().setSwissGerman(v);
            });

        // Right column: Server, Freundlichkeit & Aussehen
        addCard(rightX, startY, colW, cardH,
            "Freundliche Sprache", "Netter Hinweis bei Schimpfwörtern",
            () -> cfg.familyFriendlyHint, v -> cfg.familyFriendlyHint = v);

        addCard(rightX, startY + stepY, colW, cardH,
            "Server-Begriffe lernen", "Erkennt Welten- & Servernamen selbst",
            () -> cfg.learnServerWords, v -> {
                cfg.learnServerWords = v;
                BuchstabierbieneClient.engine().setLearnServerWords(v);
            });

        addCard(rightX, startY + stepY * 2, colW, cardH,
            "Biene im Chat", "Klick öffnet dein Bienen-Heft",
            () -> cfg.showBee, v -> cfg.showBee = v);

        addCard(rightX, startY + stepY * 3, colW, cardH,
            "Fehler unterstreichen", "Gelbe Wellenlinie unter Tippfehlern",
            () -> cfg.showUnderline, v -> cfg.showUnderline = v);

        addCard(rightX, startY + stepY * 4, colW, cardH,
            "Lob-Ton", "Leises Pling beim Verbessern",
            () -> cfg.playSounds, v -> cfg.playSounds = v);

        // Footer buttons
        int footerY = Math.min(this.height - 24, startY + stepY * 5 + 5);
        this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX, footerY, colW, 22,
            Component.literal("Mein Bienen-Heft (" + BienenHeft.getTotalBienchen() + " ★)"),
            HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                ModConfig.save();
                if (this.parent instanceof BienenHeftScreen) {
                    this.minecraft.gui.setScreen(this.parent);
                } else {
                    this.minecraft.gui.setScreen(new BienenHeftScreen(this.parent));
                }
            }
        ));

        this.addRenderableWidget(new HoneyUi.HoneyButton(
            rightX, footerY, colW, 22,
            Component.literal("Fertig"),
            HoneyUi.ButtonStyle.PRIMARY,
            this::onClose
        ));
    }

    private static Component strictnessLabel(de.tose.buchstabierbiene.core.SpellEngine.Strictness mode) {
        return switch (mode) {
            case RELAXED -> Component.literal("Strenge: Locker  —  erlaubt auch Umgangssprache (is, nich, net)");
            case NORMAL -> Component.literal("Strenge: Normal  —  ausgewogen für Kinder im Chat (Standard)");
            case STRICT -> Component.literal("Strenge: Streng  —  Schul-Übungsmodus (sauberes Hochdeutsch)");
        };
    }

    private void addCard(int x, int y, int w, int h, String title, String subtitle,
                         java.util.function.BooleanSupplier getter, java.util.function.Consumer<Boolean> setter) {
        this.addRenderableWidget(new HoneyUi.ToggleCardWidget(x, y, w, h, title, subtitle, getter, setter));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        BeeSprite.drawBee(graphics, leftX + 2, topY, 2, false);
        graphics.text(this.font, "Buchstabierbiene — Einstellungen", leftX + 34, topY + 2, HoneyUi.TEXT_GOLD, true);
        graphics.text(this.font, "Klicke auf eine Karte, um sie an- oder auszuschalten.", leftX + 34, topY + 15, HoneyUi.TEXT_SUBTITLE, false);
        graphics.fill(leftX, topY + 32, leftX + fullW, topY + 33, 0x44F59E0B);
    }

    @Override
    public void onClose() {
        ModConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
