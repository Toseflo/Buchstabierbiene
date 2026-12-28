package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ServerContextScanner;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import de.tose.buchstabierbiene.core.WordDiff;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Unobtrusive honey suggestion strip shown inside Minecraft's sign editor
 * (AbstractSignEditScreen) right between the sign preview and the Done button.
 */
public final class BeeSignBar {
    private static final int BAR_BG = 0xF51F1B14;
    private static final int BAR_BORDER = 0xFFF59E0B;
    private static final int CHIP_BG = 0xFA2E271C;
    private static final int CHIP_TOP_BG = 0xFA382D1E;
    private static final int CHIP_HOVER = 0xFF4A3A22;
    private static final int CHIP_BORDER = 0xFFD97706;
    private static final int TEXT_NORMAL = 0xFFF8FAFC;
    private static final int TEXT_CHANGED = 0xFFFDE047;
    private static final int WARN_BG = 0xF52B2118;
    private static final int WARN_BORDER = 0xFFFDBA74;
    private static final int WARN_TEXT = 0xFFFED7AA;

    private record ChipRect(int x, int y, int w, int h, SpellEngine.Issue issue, SpellEngine.Suggestion suggestion) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private static final ScheduledExecutorService SIGN_CHECK_EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Buchstabierbiene-SignCheck");
        t.setDaemon(true);
        return t;
    });

    private volatile String lastText = "";
    private int lastLineIndex = -1;
    private volatile long lastEditMs = 0L;
    private volatile List<SpellEngine.Issue> currentIssues = List.of();
    private volatile Optional<FamilyFriendlyFilter.Warning> currentWarning = Optional.empty();
    private ScheduledFuture<?> pendingCheck = null;
    private final List<ChipRect> chips = new ArrayList<>();

    public void render(GuiGraphicsExtractor g, int screenWidth, int screenHeight, int lineIndex, String currentLine, int mouseX, int mouseY) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns) return;

        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;

        String text = currentLine == null ? "" : currentLine;
        long now = System.currentTimeMillis();
        boolean switchedLine = (lineIndex != lastLineIndex);
        if (switchedLine || !text.equals(lastText)) {
            lastLineIndex = lineIndex;
            lastText = text;
            lastEditMs = switchedLine ? 0L : now;
            currentWarning = FamilyFriendlyFilter.check(text);
            if (pendingCheck != null) {
                pendingCheck.cancel(false);
            }
            if (text.isBlank()) {
                currentIssues = List.of();
            } else {
                Collection<String> playersSnapshot = ServerContextScanner.getOnlinePlayerNames();
                pendingCheck = SIGN_CHECK_EXECUTOR.schedule(() -> {
                    List<SpellEngine.Issue> computed = engine.checkMessage(text, playersSnapshot);
                    if (text.equals(this.lastText)) {
                        this.currentIssues = computed;
                    }
                }, 35, TimeUnit.MILLISECONDS);
            }
        }

        chips.clear();
        Font font = Minecraft.getInstance().font;
        int barY = Math.min(screenHeight - 54, screenHeight / 4 + 114);

        if (cfg.familyFriendlyHint && currentWarning.isPresent()) {
            String msg = currentWarning.get().message();
            int bw = font.width(msg) + 34;
            int bx = (screenWidth - bw) / 2;
            HoneyUi.drawRoundedBox(g, bx, barY, bw, 22, WARN_BG, WARN_BORDER);
            BeeSprite.drawBee(g, bx + 5, barY + 6, 1, false);
            g.text(font, msg, bx + 24, barY + 7, WARN_TEXT, false);
            return;
        }

        // Find the last finished issue on the active sign line (wait 1.5s or space/punctuation for the word still being typed)
        SpellEngine.Issue active = null;
        for (int i = currentIssues.size() - 1; i >= 0; i--) {
            SpellEngine.Issue cand = currentIssues.get(i);
            if (cand.suggestions().isEmpty()) continue;
            if (cand.end() > text.length() || !text.regionMatches(cand.start(), cand.typed(), 0, cand.typed().length())) continue;
            if (cand.end() < text.length() && Character.isLetter(text.charAt(cand.end()))) continue;
            if (cand.end() == text.length() && now - lastEditMs < 1_500L) continue;
            active = cand;
            break;
        }
        if (active == null) return;

        List<SpellEngine.Suggestion> sugs = active.suggestions();
        String srcWord = active.typed();
        String arrow = " → ";
        int srcW = font.width(srcWord);
        int arrowW = font.width(arrow);
        int totalW = 24 + srcW + arrowW + 2; // bee + "typed → "
        int[] chipWidths = new int[sugs.size()];
        for (int i = 0; i < sugs.size(); i++) {
            chipWidths[i] = font.width(sugs.get(i).word()) + 12;
            totalW += chipWidths[i] + 4;
        }
        totalW += 4;

        int bx = Math.max(4, (screenWidth - totalW) / 2);
        HoneyUi.drawRoundedBox(g, bx, barY, totalW, 22, BAR_BG, BAR_BORDER);
        BeeSprite.drawBee(g, bx + 5, barY + 6, 1, false);
        g.text(font, srcWord, bx + 24, barY + 7, 0xFFE2D3B8, false);
        g.text(font, arrow, bx + 24 + srcW, barY + 7, BAR_BORDER, false);

        int cx = bx + 24 + srcW + arrowW + 2;
        for (int i = 0; i < sugs.size(); i++) {
            SpellEngine.Suggestion sug = sugs.get(i);
            int cw = chipWidths[i];
            int cy = barY + 3;
            int ch = 16;
            boolean hovered = !cfg.selfTypeMode && mouseX >= cx && mouseX <= cx + cw && mouseY >= cy && mouseY <= cy + ch;
            int bg = hovered ? CHIP_HOVER : (i == 0 ? CHIP_TOP_BG : CHIP_BG);
            int border = hovered ? TEXT_CHANGED : CHIP_BORDER;
            HoneyUi.drawRoundedBox(g, cx, cy, cw, ch, bg, border);

            int tx = cx + 6;
            for (WordDiff.Segment seg : sug.diff()) {
                g.text(font, seg.text(), tx, cy + 4, seg.changed() ? TEXT_CHANGED : TEXT_NORMAL, false);
                tx += font.width(seg.text());
            }
            chips.add(new ChipRect(cx, cy, cw, ch, active, sug));
            cx += cw + 4;
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, String currentLine, Consumer<String> lineSetter) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns || cfg.selfTypeMode || button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (currentLine == null) return false;

        for (ChipRect chip : chips) {
            if (chip.contains(mouseX, mouseY)) {
                int start = Math.max(0, Math.min(chip.issue.start(), currentLine.length()));
                int end = Math.max(start, Math.min(chip.issue.end(), currentLine.length()));
                String updated = currentLine.substring(0, start) + chip.suggestion.word() + currentLine.substring(end);
                lineSetter.accept(updated);
                BienenHeft.recordImproved(chip.issue.typed(), chip.suggestion.word(), chip.suggestion.tip(), false);
                if (cfg.playSounds && Minecraft.getInstance().getSoundManager() != null) {
                    Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15f, 0.14f)
                    );
                }
                if (pendingCheck != null) {
                    pendingCheck.cancel(false);
                    pendingCheck = null;
                }
                lastText = updated;
                lastEditMs = 0L;
                currentWarning = FamilyFriendlyFilter.check(updated);
                currentIssues = BuchstabierbieneClient.engine().checkMessage(updated, ServerContextScanner.getOnlinePlayerNames());
                return true;
            }
        }
        return false;
    }
}
