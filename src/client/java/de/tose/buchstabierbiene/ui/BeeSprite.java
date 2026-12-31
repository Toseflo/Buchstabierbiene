package de.tose.buchstabierbiene.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Renders a cute, crisp pixel-art Minecraft-style bee directly on the GUI
 * with gentle bobbing, flapping wings, and a happy sparkle jump when celebrating!
 */
public final class BeeSprite {
    private static final int YELLOW = 0xFFFACC15;
    private static final int GOLD = 0xFFEAB308;
    private static final int DARK = 0xFF292524;
    private static final int EYE = 0xFF38BDF8;
    private static final int WING = 0xDDE0F2FE;
    private static final int WING_EDGE = 0xAA93C5FD;
    private static final int SPARKLE = 0xFFFEF08A;

    private BeeSprite() {}

    /**
     * Draws an animated 16x14 Minecraft bee (scaled by {@code scale}) at (x, y).
     *
     * @param celebrating if true, the bee bounces happily with golden sparkles
     */
    public static void drawBee(GuiGraphicsExtractor g, int x, int y, int scale, boolean celebrating) {
        long now = System.currentTimeMillis();
        // Calm, slow hover bobbing (or cheerful symmetric bounce across the full frame when celebrating)
        int bob = celebrating
            ? (int) Math.round(Math.sin(now / 160.0) * 1.5 * scale)
            : (int) Math.round(Math.sin(now / 850.0) * 1.0);
        boolean wingsUp = ((now / (celebrating ? 160 : 380)) % 2) == 0;

        int bx = x;
        int by = y + bob;

        // Wings (top of bee)
        int wingY = wingsUp ? by : by + scale;
        px(g, bx + 4 * scale, wingY, 3 * scale, 2 * scale, WING);
        px(g, bx + 8 * scale, wingY, 3 * scale, 2 * scale, WING);
        px(g, bx + 4 * scale, wingY, 3 * scale, scale, WING_EDGE);
        px(g, bx + 8 * scale, wingY, 3 * scale, scale, WING_EDGE);

        // Antennae (left-facing bee)
        px(g, bx + scale, by + 2 * scale, scale, scale, DARK);
        px(g, bx + 2 * scale, by + 3 * scale, scale, scale, DARK);

        // Body outline / base (10x6 pixels, starting at y+3)
        int bodyY = by + 3 * scale;
        px(g, bx + 2 * scale, bodyY, 10 * scale, 6 * scale, YELLOW);
        // Subtle warm shading on bottom edge
        px(g, bx + 2 * scale, bodyY + 5 * scale, 10 * scale, scale, GOLD);

        // Classic dark stripes
        px(g, bx + 6 * scale, bodyY, 2 * scale, 6 * scale, DARK);
        px(g, bx + 10 * scale, bodyY, 2 * scale, 6 * scale, DARK);

        // Cute Minecraft blue eye (left side of face)
        px(g, bx + 2 * scale, bodyY + 2 * scale, 2 * scale, 2 * scale, DARK);
        px(g, bx + 2 * scale, bodyY + 2 * scale, scale, scale, EYE);

        // Little stinger on right
        px(g, bx + 12 * scale, bodyY + 3 * scale, scale, scale, DARK);

        // Little feet
        px(g, bx + 4 * scale, bodyY + 6 * scale, scale, scale, DARK);
        px(g, bx + 7 * scale, bodyY + 6 * scale, scale, scale, DARK);
        px(g, bx + 10 * scale, bodyY + 6 * scale, scale, scale, DARK);

        // Golden sparkles when celebrating!
        if (celebrating) {
            int sp = (int) ((now / 120) % 3);
            if (sp == 0 || sp == 2) {
                px(g, bx - scale, by, scale, scale, SPARKLE);
                px(g, bx + 13 * scale, by + scale, scale, scale, SPARKLE);
            }
            if (sp == 1 || sp == 2) {
                px(g, bx + 12 * scale, by - scale, scale, scale, 0xFFFDE047);
                px(g, bx, by + 8 * scale, scale, scale, 0xFFFDE047);
            }
        }
    }

    /**
     * Draws a tiny static bee badge (for the Bienen-Heft counter).
     */
    public static void drawMiniBee(GuiGraphicsExtractor g, int x, int y) {
        drawBee(g, x, y, 1, false);
    }

    /**
     * Draws the 3-stripe "Bienenstreifen" emblem (24x10 px) for the adaptive scaffolding tier.
     * Distinct from hexagonal honeycombs (used for words & rules) and stars (Bienchen).
     */
    public static void drawBeeStripes(GuiGraphicsExtractor g, int x, int y, int filledStripes, boolean lightBackground) {
        int clamped = Math.max(0, Math.min(3, filledStripes));
        int emptyBorder = lightBackground ? 0xFFDCCCAE : 0x779A7228;
        int emptyFill = lightBackground ? 0xFFF5ECE0 : 0xFF241E16;
        for (int i = 0; i < 3; i++) {
            int sx = x + i * 9;
            boolean active = i < clamped;
            int border = active ? DARK : emptyBorder;
            int fill = active ? YELLOW : emptyFill;
            // Rounded 6x10 pixel stripe bar (1px chamfered corners)
            px(g, sx + 1, y, 4, 10, border);
            px(g, sx, y + 1, 6, 8, border);
            px(g, sx + 1, y + 1, 4, 8, fill);
            if (active) {
                px(g, sx + 1, y + 1, 4, 1, SPARKLE);
                px(g, sx + 1, y + 8, 4, 1, GOLD);
            }
        }
    }

    private static void px(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
    }
}
