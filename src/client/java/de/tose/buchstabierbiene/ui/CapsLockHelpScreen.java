package de.tose.buchstabierbiene.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Kid-friendly, 100% offline visual keyboard-sketch popup explaining how to turn off
 * Caps Lock ("Feststelltaste") on a German QWERTZ keyboard.
 */
public final class CapsLockHelpScreen extends Screen {
    private static final int DIM_BG = 0xAA100D09;
    private static final int CARD_BG = 0xFFFCF7E8;
    private static final int CARD_BORDER = 0xFFD97706;
    private static final int INK = 0xFF3E2723;
    private static final int MUTED_INK = 0xFF7C5A32;
    private static final int KEY_BG = 0xFFEFE6D0;
    private static final int KEY_BORDER = 0xFFB8A382;
    private static final int KEY_SHADOW = 0xFFD4C4A3;
    private static final int CAPS_BG = 0xFFFDE047;
    private static final int CAPS_BORDER = 0xFFB45309;
    private static final int CAPS_SHADOW = 0xFFF59E0B;

    private final Screen parent;
    private final Runnable onConvertLowercase;
    private int cardX, cardY, cardW, cardH;

    public CapsLockHelpScreen(Screen parent) {
        this(parent, null);
    }

    public CapsLockHelpScreen(Screen parent, Runnable onConvertLowercase) {
        super(Component.literal("Feststelltaste ausschalten"));
        this.parent = parent;
        this.onConvertLowercase = onConvertLowercase;
    }

    @Override
    protected void init() {
        cardW = Math.min(340, this.width - 28);
        cardH = Math.min(220, this.height - 28);
        cardX = (this.width - cardW) / 2;
        cardY = (this.height - cardH) / 2;

        if (onConvertLowercase != null) {
            int btnW = 176;
            this.addRenderableWidget(new HoneyUi.HoneyButton(
                cardX + (cardW - btnW) / 2,
                cardY + cardH - 28,
                btnW, 20,
                Component.literal("Verstanden & klein machen!"),
                HoneyUi.ButtonStyle.PRIMARY,
                () -> {
                    onConvertLowercase.run();
                    this.onClose();
                }
            ));
        } else {
            int btnW = 120;
            this.addRenderableWidget(new HoneyUi.HoneyButton(
                cardX + (cardW - btnW) / 2,
                cardY + cardH - 28,
                btnW, 20,
                Component.literal("Verstanden!"),
                HoneyUi.ButtonStyle.PRIMARY,
                this::onClose
            ));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, DIM_BG);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, DIM_BG);

        // Warm honey-paper card
        HoneyUi.drawRoundedBox(g, cardX, cardY, cardW, cardH, CARD_BG, CARD_BORDER);
        g.fill(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + 3, 0xFFF59E0B);

        // Header with bee
        BeeSprite.drawBee(g, cardX + 14, cardY + 11, 2, false);
        g.text(this.font, "Wie schalte ich GROẞBUCHSTABEN aus?", cardX + 50, cardY + 14, INK, false);
        g.text(this.font, "Das ist die Feststelltaste (Caps Lock)!", cardX + 50, cardY + 26, MUTED_INK, false);
        g.fill(cardX + 12, cardY + 41, cardX + cardW - 12, cardY + 42, 0xFFE6D5B3);

        // Visual German QWERTZ keyboard sketch (left side of keyboard, 3 rows)
        int kbW = 212;
        int kbH = 74;
        int kbX = cardX + (cardW - kbW) / 2;
        int kbY = cardY + 49;
        HoneyUi.drawRoundedBox(g, kbX, kbY, kbW, kbH, 0xFFF4ECDA, 0xFFD6C29F);

        int r1Y = kbY + 7;
        int r2Y = kbY + 28;
        int r3Y = kbY + 49;
        int kH = 18;

        // Row 1: [Tab] [Q] [W] [E] [R] [T]
        int x = kbX + 8;
        drawKey(g, x, r1Y, 34, kH, "Tab", false); x += 38;
        drawKey(g, x, r1Y, 24, kH, "Q", false); x += 28;
        drawKey(g, x, r1Y, 24, kH, "W", false); x += 28;
        drawKey(g, x, r1Y, 24, kH, "E", false); x += 28;
        drawKey(g, x, r1Y, 24, kH, "R", false); x += 28;
        drawKey(g, x, r1Y, 24, kH, "T", false);

        // Row 2: [ ⇩ ] (glowing highlight!) [A] [S] [D] [F]
        x = kbX + 8;
        boolean pulse = ((System.currentTimeMillis() / 450L) % 2L) == 0L;
        drawKey(g, x, r2Y, 44, kH, "⇩", true);
        // Little pulsing golden border around the Caps Lock key
        if (pulse) {
            g.fill(x - 2, r2Y - 2, x + 46, r2Y - 1, 0xFFDC2626);
            g.fill(x - 2, r2Y + kH + 1, x + 46, r2Y + kH + 2, 0xFFDC2626);
            g.fill(x - 2, r2Y - 1, x - 1, r2Y + kH + 1, 0xFFDC2626);
            g.fill(x + 45, r2Y - 1, x + 46, r2Y + kH + 1, 0xFFDC2626);
        }
        x += 48;
        drawKey(g, x, r2Y, 24, kH, "A", false); x += 28;
        drawKey(g, x, r2Y, 24, kH, "S", false); x += 28;
        drawKey(g, x, r2Y, 24, kH, "D", false); x += 28;
        drawKey(g, x, r2Y, 24, kH, "F", false);

        // Row 3: [⇧] [Y] [X] [C] [V]
        x = kbX + 8;
        drawKey(g, x, r3Y, 32, kH, "⇧", false); x += 36;
        drawKey(g, x, r3Y, 24, kH, "Y", false); x += 28;
        drawKey(g, x, r3Y, 24, kH, "X", false); x += 28;
        drawKey(g, x, r3Y, 24, kH, "C", false); x += 28;
        drawKey(g, x, r3Y, 24, kH, "V", false);

        // Pointer callout badge on the left of the keyboard pointing at [⇩]
        String tag = "Hier! →";
        int tagW = this.font.width(tag);
        if (kbX - cardX >= tagW + 10) {
            g.text(this.font, tag, kbX - tagW - 5, r2Y + 5, 0xFFB91C1C, false);
        }

        // 3 short, calm kid-friendly steps below the keyboard sketch
        int infoX = cardX + 16;
        int maxW = cardW - 32;
        int iy = kbY + kbH + 10;
        g.text(this.font, this.font.plainSubstrByWidth("1. Suche die Taste links neben dem „A“ (Pfeil ⇩ / Schloss).", maxW), infoX, iy, INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("2. Drücke sie 1-mal kurz (oft geht ein kleines Licht aus).", maxW), infoX, iy + 13, INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("3. Schon schreibst du wieder normal klein!", maxW), infoX, iy + 26, 0xFF2E6F40, false);

        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void drawKey(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean highlighted) {
        int bg = highlighted ? CAPS_BG : KEY_BG;
        int border = highlighted ? CAPS_BORDER : KEY_BORDER;
        int shadow = highlighted ? CAPS_SHADOW : KEY_SHADOW;
        HoneyUi.drawRoundedBox(g, x, y, w, h, bg, border);
        g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, shadow);
        int lw = this.font.width(label);
        g.text(this.font, label, x + (w - lw) / 2, y + 4, highlighted ? 0xFF7C2D12 : INK, false);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
    }
}
