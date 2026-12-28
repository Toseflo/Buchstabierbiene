package de.tose.buchstabierbiene.ui;

import de.tose.buchstabierbiene.BienenHeft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

/**
 * Native top-right celebration toast shown when the child writes a previously tricky word
 * correctly from memory in chat. Never overlaps the chat box and features the dancing bee!
 */
public final class BeePraiseToast implements Toast {
    private static final long DISPLAY_DURATION_MS = 3_600L;
    private static final int BG = 0xF5143321;
    private static final int BORDER = 0xFF4ADE80;
    private static final int TITLE_COLOR = 0xFFBBF7D0;
    private static final int SUB_COLOR = 0xFFFDE047;

    private final String title;
    private final String subtitle;
    private final int filledHoneycombs;
    private final boolean showCombs;
    private final int toastWidth;
    private Toast.Visibility wantedVisibility = Toast.Visibility.SHOW;

    public BeePraiseToast(java.util.List<String> words, int firstWordFilledHoneycombs) {
        int count = words.size();
        String first = words.get(0);
        this.filledHoneycombs = Math.max(0, Math.min(BienenHeft.MASTERY_GOAL, firstWordFilledHoneycombs));
        this.showCombs = (count == 1);

        if (count == 1) {
            this.title = "Prima! „" + first + "“ richtig!";
            this.subtitle = (this.filledHoneycombs >= BienenHeft.MASTERY_GOAL)
                ? "Alle 3 Waben voll! +2 ★"
                : "+1 Wabe · +2 ★";
        } else {
            int extra = count - 1;
            this.title = "Prima! „" + first + "“ +" + extra + (extra == 1 ? " weiteres!" : " weitere!");
            this.subtitle = "+" + count + " Waben · +" + (count * 2) + " ★";
        }

        Font font = Minecraft.getInstance().font;
        int subW = font.width(subtitle) + (showCombs ? 40 : 0);
        int textW = Math.max(font.width(title), subW);
        this.toastWidth = Math.max(164, Math.min(245, 34 + textW + 10));
    }

    private BeePraiseToast(String title, String subtitle) {
        this.title = title;
        this.subtitle = subtitle;
        this.filledHoneycombs = 0;
        this.showCombs = false;
        Font font = Minecraft.getInstance().font;
        int textW = Math.max(font.width(title), font.width(subtitle));
        this.toastWidth = Math.max(164, Math.min(245, 34 + textW + 10));
    }

    public static BeePraiseToast forCleanStreak(int streakCount) {
        return new BeePraiseToast(
            "Super! " + streakCount + " Nachrichten fehlerfrei!",
            "Deine Biene tanzt! +1 ★"
        );
    }

    @Override
    public int width() {
        return toastWidth;
    }

    @Override
    public int height() {
        return 32;
    }

    @Override
    public Toast.Visibility getWantedVisibility() {
        return wantedVisibility;
    }

    @Override
    public void update(ToastManager manager, long timeSinceLastVisible) {
        double mult = manager.getNotificationDisplayTimeMultiplier();
        this.wantedVisibility = (timeSinceLastVisible >= DISPLAY_DURATION_MS * mult)
            ? Toast.Visibility.HIDE
            : Toast.Visibility.SHOW;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, Font font, long timeSinceLastVisible) {
        int w = width();
        int h = height();
        HoneyUi.drawRoundedBox(g, 0, 0, w, h, BG, BORDER);

        // Dancing celebrating bee with golden sparkles on the left
        BeeSprite.drawBee(g, 8, 11, 1, true);

        // Two crisp lines of text
        g.text(font, title, 30, 6, TITLE_COLOR, false);
        g.text(font, subtitle, 30, 18, SUB_COLOR, false);

        // 3 mini pixel honeycombs on the bottom-right (for single-word praise)
        if (showCombs) {
            int combStartX = w - 38;
            int combY = 17;
            for (int i = 0; i < BienenHeft.MASTERY_GOAL; i++) {
                drawMiniComb(g, combStartX + i * 11, combY, i < filledHoneycombs);
            }
        }
    }

    private static void drawMiniComb(GuiGraphicsExtractor g, int x, int y, boolean filled) {
        int border = filled ? 0xFFF59E0B : 0xFF2D5A3F;
        int fill = filled ? 0xFFFDE047 : 0xFF1A3E2A;
        g.fill(x + 2, y, x + 6, y + 1, border);
        g.fill(x + 1, y + 1, x + 7, y + 7, border);
        g.fill(x + 2, y + 1, x + 6, y + 7, fill);
        g.fill(x, y + 2, x + 8, y + 6, border);
        g.fill(x + 1, y + 2, x + 7, y + 6, fill);
        g.fill(x + 2, y + 7, x + 6, y + 8, border);
    }
}
