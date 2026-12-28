package de.tose.buchstabierbiene;

import de.tose.buchstabierbiene.ui.BeeSprite;
import de.tose.buchstabierbiene.ui.BienenHeftScreen;
import de.tose.buchstabierbiene.ui.HoneyUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Self-explanatory, warm honey-themed settings screen for Buchstabierbiene:
 * 1 full-width master card + 2x3 balanced option cards (7 total options, zero scrolling at 480x270).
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
        topY = Math.max(10, (this.height - 246) / 2);

        int startY = topY + 38;
        int cardH = 36;
        int stepY = 42;

        // Full-width master card at top
        addCard(leftX, startY, fullW, cardH,
            "Rechtschreibhilfe im Chat", "Schaltet die ganze Buchstabierbiene im Chat ein oder aus",
            () -> cfg.enabled, v -> cfg.enabled = v);

        // Balanced 2x3 grid below
        int gridY = startY + stepY;

        // Left column: Lernen & Sprache
        addCard(leftX, gridY, colW, cardH,
            "Selbst abtippen", "Wort abschreiben statt anklicken",
            () -> cfg.selfTypeMode, v -> cfg.selfTypeMode = v);

        addCard(leftX, gridY + stepY, colW, cardH,
            "Englische Wörter", "Erlaubt z. B. cool, nice oder spawn",
            () -> cfg.enableEnglish, v -> {
                cfg.enableEnglish = v;
                BuchstabierbieneClient.engine().setEnableEnglish(v);
            });

        addCard(leftX, gridY + stepY * 2, colW, cardH,
            "Freundliche Sprache", "Netter Hinweis bei Schimpfwörtern",
            () -> cfg.familyFriendlyHint, v -> cfg.familyFriendlyHint = v);

        // Right column: Aussehen & Ton
        addCard(rightX, gridY, colW, cardH,
            "Biene im Chat", "Klick öffnet dein Bienen-Heft",
            () -> cfg.showBee, v -> cfg.showBee = v);

        addCard(rightX, gridY + stepY, colW, cardH,
            "Fehler unterstreichen", "Gelbe Wellenlinie unter Tippfehlern",
            () -> cfg.showUnderline, v -> cfg.showUnderline = v);

        addCard(rightX, gridY + stepY * 2, colW, cardH,
            "Lob-Ton", "Leises Pling beim Verbessern",
            () -> cfg.playSounds, v -> cfg.playSounds = v);

        // Footer buttons
        int footerY = Math.min(this.height - 28, gridY + stepY * 3 + 8);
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
            CommonComponents.GUI_DONE,
            HoneyUi.ButtonStyle.PRIMARY,
            this::onClose
        ));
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
