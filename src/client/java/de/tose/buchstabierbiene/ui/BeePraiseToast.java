package de.tose.buchstabierbiene.ui;

import de.tose.buchstabierbiene.BienenHeft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Top-right celebration toast shown when the child writes a previously tricky word
 * correctly from memory in chat or reaches a 5-message error-free streak.
 * Rendered in a dedicated top stratum after F3 / debug overlays (priority 2000 in HudMixin)
 * so it always appears crisply in front of F3 and HUD mods like MiniHUD.
 */
public final class BeePraiseToast implements Toast {
    private static final long DISPLAY_DURATION_MS = 5_000L;
    private static final long LEVEL_UP_DURATION_MS = 6_500L;
    private static final long SLIDE_MS = 280L;
    private static final int BG = 0xF5143321;
    private static final int BORDER = 0xFF4ADE80;
    private static final int TITLE_COLOR = 0xFFBBF7D0;
    private static final int SUB_COLOR = 0xFFFDE047;

    private static final Deque<BeePraiseToast> OVERLAY_QUEUE = new ArrayDeque<>();
    private static BeePraiseToast activeToast = null;
    private static long activeShownAtMs = 0L;

    private final String title;
    private final String subtitle;
    private final int filledHoneycombs;
    private final boolean showCombs;
    private final int toastWidth;
    private final long displayDurationMs;
    private Toast.Visibility wantedVisibility = Toast.Visibility.SHOW;

    public BeePraiseToast(java.util.List<String> words, int firstWordFilledHoneycombs) {
        this(words, firstWordFilledHoneycombs, words != null ? words.size() : 0);
    }

    public BeePraiseToast(java.util.List<String> words, int firstWordFilledHoneycombs, int starsAwarded) {
        int count = words.size();
        int stars = Math.max(0, starsAwarded);
        String first = words.get(0);
        this.filledHoneycombs = Math.max(0, Math.min(BienenHeft.MASTERY_GOAL, firstWordFilledHoneycombs));
        this.showCombs = (count == 1);

        if (count == 1) {
            this.title = "Prima! „" + first + "“ richtig!";
            if (this.filledHoneycombs >= BienenHeft.MASTERY_GOAL) {
                this.subtitle = stars > 0
                    ? "Alle 3 Waben voll! +" + stars + " ★"
                    : "+1 Wabe · Alle 3 voll!";
            } else {
                this.subtitle = stars > 0
                    ? "+1 Wabe · +" + stars + " ★"
                    : "+1 Wabe";
            }
        } else {
            int extra = count - 1;
            this.title = "Prima! „" + first + "“ +" + extra + (extra == 1 ? " weiteres!" : " weitere!");
            this.subtitle = stars > 0
                ? "+" + count + " Waben · +" + stars + " ★"
                : "+" + count + " Waben";
        }

        Font font = Minecraft.getInstance().font;
        int subW = font.width(subtitle) + (showCombs ? 40 : 0);
        int textW = Math.max(font.width(title), subW);
        this.toastWidth = Math.max(164, Math.min(245, 34 + textW + 10));
        this.displayDurationMs = DISPLAY_DURATION_MS;
    }

    private BeePraiseToast(String title, String subtitle, long displayDurationMs) {
        this.title = title;
        this.subtitle = subtitle;
        this.filledHoneycombs = 0;
        this.showCombs = false;
        this.displayDurationMs = displayDurationMs;
        Font font = Minecraft.getInstance().font;
        int textW = Math.max(font.width(title), font.width(subtitle));
        this.toastWidth = Math.max(164, Math.min(260, 34 + textW + 10));
    }

    public static BeePraiseToast forCleanStreak(int streakCount) {
        return new BeePraiseToast(
            "Super! " + streakCount + " Nachrichten fehlerfrei!",
            "Deine Biene tanzt! +2 ★",
            DISPLAY_DURATION_MS
        );
    }

    public static BeePraiseToast forLevelUp(int newLevel) {
        if (newLevel == 2) {
            return new BeePraiseToast(
                "Neue Tipps freigeschaltet!",
                "Jetzt auch Wort-Paare (z. B. seid/seit)",
                LEVEL_UP_DURATION_MS
            );
        }
        return new BeePraiseToast(
            "Alle Profi-Tipps freigeschaltet!",
            "Deine Biene hilft jetzt bei allen Feinheiten",
            LEVEL_UP_DURATION_MS
        );
    }

    /** Cheap lock-free-friendly check so GuiMixin skips allocation when no toast is visible. */
    public static synchronized boolean hasActiveOrQueued() {
        return activeToast != null || !OVERLAY_QUEUE.isEmpty();
    }

    /** Queues a toast for top-layer rendering above F3 / MiniHUD. */
    public static synchronized void show(BeePraiseToast toast) {
        if (toast == null) return;
        if (OVERLAY_QUEUE.size() >= 3) {
            OVERLAY_QUEUE.pollFirst();
        }
        OVERLAY_QUEUE.addLast(toast);
    }

    /** Renders the active celebration toast on a fresh top stratum after F3 / debug overlays. */
    public static void renderOverlay(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null || mc.gui.hud.isHidden()) return;

        BeePraiseToast current;
        long elapsed;
        long totalMs;
        synchronized (BeePraiseToast.class) {
            long now = System.currentTimeMillis();
            double mult = (mc.gui.toastManager() != null)
                ? Math.max(0.5, mc.gui.toastManager().getNotificationDisplayTimeMultiplier())
                : 1.0;

            if (activeToast != null) {
                long activeTotalMs = Math.round(activeToast.displayDurationMs * mult) + SLIDE_MS * 2L;
                if ((now - activeShownAtMs) >= activeTotalMs) {
                    activeToast = null;
                }
            }
            if (activeToast == null && !OVERLAY_QUEUE.isEmpty()) {
                activeToast = OVERLAY_QUEUE.pollFirst();
                activeShownAtMs = now;
            }
            current = activeToast;
            elapsed = now - activeShownAtMs;
            totalMs = current != null
                ? Math.round(current.displayDurationMs * mult) + SLIDE_MS * 2L
                : 0L;
        }
        if (current == null) return;

        double slideProgress;
        if (elapsed < SLIDE_MS) {
            double t = elapsed / (double) SLIDE_MS;
            slideProgress = 1.0 - Math.pow(1.0 - t, 3.0); // ease-out cubic
        } else if (elapsed > totalMs - SLIDE_MS) {
            double t = Math.max(0.0, (totalMs - elapsed) / (double) SLIDE_MS);
            slideProgress = t * t * t; // ease-in cubic
        } else {
            slideProgress = 1.0;
        }

        int w = current.width();
        int hiddenX = g.guiWidth() + 4;
        int targetX = g.guiWidth() - w - 4;
        int drawX = (int) Math.round(hiddenX + (targetX - hiddenX) * slideProgress);
        int drawY = 4;

        g.nextStratum();
        current.drawAt(g, mc.font, drawX, drawY);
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
        this.wantedVisibility = (timeSinceLastVisible >= this.displayDurationMs * mult)
            ? Toast.Visibility.HIDE
            : Toast.Visibility.SHOW;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, Font font, long timeSinceLastVisible) {
        drawAt(g, font, 0, 0);
    }

    private void drawAt(GuiGraphicsExtractor g, Font font, int x, int y) {
        int w = width();
        int h = height();
        HoneyUi.drawRoundedBox(g, x, y, w, h, BG, BORDER);

        // Dancing celebrating bee with golden sparkles on the left
        BeeSprite.drawBee(g, x + 8, y + 11, 1, true);

        // Two crisp lines of text
        g.text(font, title, x + 30, y + 6, TITLE_COLOR, false);
        g.text(font, subtitle, x + 30, y + 18, SUB_COLOR, false);

        // 3 mini pixel honeycombs on the bottom-right (for single-word praise)
        if (showCombs) {
            int combStartX = x + w - 38;
            int combY = y + 17;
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
