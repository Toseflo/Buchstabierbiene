package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import de.tose.buchstabierbiene.core.WordDiff;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.*;
import java.util.function.Consumer;

/**
 * Unobtrusive honey suggestion strip inside Minecraft's writable book editor (BookEditScreen).
 * Reuses AsyncSpellTracker for 0 ms render-thread lag, respects selfTypeMode & two-tier friendly filter,
 * and lets the child fix misspelled words on the current book page with 1 click!
 */
public final class BeeBookBar {
    private static final int BAR_BG = 0xF51F1B14;
    private static final int BAR_BORDER = 0xFFF59E0B;
    private static final int CHIP_BG = 0xFA2E271C;
    private static final int CHIP_TOP_BG = 0xFA382D1E;
    private static final int CHIP_HOVER = 0xFF4A3A22;
    private static final int CHIP_BORDER = 0xFFD97706;
    private static final int COPY_CARD_BORDER = 0xCC94A3B8;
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

    private final AsyncSpellTracker tracker = new AsyncSpellTracker();
    private final List<ChipRect> chips = new ArrayList<>();
    private int lastPageIndex = -1;
    private int lastUndoPage = -1;
    private String lastUndoText = null;
    private String selfTypeNudge = null;
    private long selfTypeNudgeUntilMs = 0L;

    public void render(GuiGraphicsExtractor g, int screenWidth, int screenHeight, int pageIndex, String pageText, int mouseX, int mouseY) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns) return;

        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;

        String text = pageText == null ? "" : pageText;
        boolean pageSwitched = (pageIndex != lastPageIndex);
        if (pageSwitched || !text.equals(tracker.lastText())) {
            lastPageIndex = pageIndex;
            tracker.onTextChanged(text, engine, pageSwitched);
        }

        chips.clear();
        Font font = Minecraft.getInstance().font;
        int barY = Math.max(4, Math.min(screenHeight - 26, 224));
        long now = System.currentTimeMillis();

        // 1. Friendly-language reminder on the current book page
        if (cfg.safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF) {
            Optional<FamilyFriendlyFilter.Warning> warn = tracker.visibleWarning(text, text.length(), now);
            if (warn.isPresent()) {
                String msg = warn.get().message();
                int bw = font.width(msg) + 34;
                int bx = Math.max(4, (screenWidth - bw) / 2);
                HoneyUi.drawRoundedBox(g, bx, barY, bw, 22, WARN_BG, WARN_BORDER);
                BeeSprite.drawBee(g, bx + 5, barY + 6, 1, false);
                g.text(font, msg, bx + 24, barY + 7, WARN_TEXT, false);
                return;
            }
        }

        // 2. Most recent confident spelling issue on the current book page
        SpellEngine.Issue active = null;
        List<SpellEngine.Issue> issues = tracker.currentIssues();
        for (int i = issues.size() - 1; i >= 0; i--) {
            SpellEngine.Issue cand = issues.get(i);
            if (cand.suggestions().isEmpty()) continue;
            if (tracker.isActivelyTyping(cand, text, text.length(), now)) continue;
            if (cand.end() > text.length() || !text.regionMatches(cand.start(), cand.typed(), 0, cand.typed().length())) continue;
            active = cand;
            break;
        }
        if (active == null) return;

        List<SpellEngine.Suggestion> sugs = active.suggestions();
        boolean ctrlPeek = !cfg.selfTypeMode && BeeShortcutKeys.isControlPeekHeld();
        String srcWord = active.typed();
        String arrow = " → ";
        String selfTag = cfg.selfTypeMode ? " (Abschreiben)" : "";
        int srcW = font.width(srcWord);
        int arrowW = font.width(arrow);
        int selfW = cfg.selfTypeMode ? font.width(selfTag) : 0;
        int numPad = ctrlPeek ? 9 : 0;
        int totalW = 24 + srcW + arrowW + 2 + selfW;
        int[] chipWidths = new int[sugs.size()];
        for (int i = 0; i < sugs.size(); i++) {
            chipWidths[i] = font.width(sugs.get(i).word()) + 12 + numPad;
            totalW += chipWidths[i] + 4;
        }
        totalW += 4;

        int bx = Math.max(4, (screenWidth - totalW) / 2);
        HoneyUi.drawRoundedBox(g, bx, barY, totalW, 22, BAR_BG, cfg.selfTypeMode ? COPY_CARD_BORDER : (ctrlPeek ? TEXT_CHANGED : BAR_BORDER));
        BeeSprite.drawBee(g, bx + 5, barY + 6, 1, false);
        g.text(font, srcWord, bx + 24, barY + 7, 0xFFE2D3B8, false);
        g.text(font, arrow, bx + 24 + srcW, barY + 7, cfg.selfTypeMode ? COPY_CARD_BORDER : BAR_BORDER, false);

        int cx = bx + 24 + srcW + arrowW + 2;
        for (int i = 0; i < sugs.size(); i++) {
            SpellEngine.Suggestion sug = sugs.get(i);
            int cw = chipWidths[i];
            int cy = barY + 3;
            int ch = 16;
            boolean hovered = !cfg.selfTypeMode && mouseX >= cx && mouseX <= cx + cw && mouseY >= cy && mouseY <= cy + ch;
            int bg = hovered ? CHIP_HOVER : (i == 0 ? CHIP_TOP_BG : CHIP_BG);
            int border = cfg.selfTypeMode ? COPY_CARD_BORDER : (hovered ? TEXT_CHANGED : CHIP_BORDER);
            HoneyUi.drawRoundedBox(g, cx, cy, cw, ch, bg, border);

            int tx = cx + 6;
            if (ctrlPeek) {
                g.text(font, Integer.toString(i + 1), cx + 4, cy + 4, hovered ? TEXT_CHANGED : 0xFFD6B982, false);
                tx += 9;
            }
            for (WordDiff.Segment seg : sug.diff()) {
                g.text(font, seg.text(), tx, cy + 4, seg.changed() ? TEXT_CHANGED : TEXT_NORMAL, false);
                tx += font.width(seg.text());
            }
            chips.add(new ChipRect(cx, cy, cw, ch, active, sug));
            cx += cw + 4;
        }
        if (cfg.selfTypeMode) {
            g.text(font, selfTag, cx, barY + 7, 0xFFCBD5E1, false);
        }
        if (selfTypeNudge != null && now < selfTypeNudgeUntilMs) {
            int nw = font.width(selfTypeNudge) + 12;
            int nx = Math.max(4, (screenWidth - nw) / 2);
            HoneyUi.drawRoundedBox(g, nx, barY - 20, nw, 17, BAR_BG, COPY_CARD_BORDER);
            g.text(font, selfTypeNudge, nx + 6, barY - 15, TEXT_NORMAL, false);
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button, String currentPageText, Consumer<String> pageSetter) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns || button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        String text = currentPageText == null ? "" : currentPageText;

        for (ChipRect chip : chips) {
            if (chip.contains(mouseX, mouseY)) {
                return applyChip(chip, lastPageIndex, text, pageSetter, cfg);
            }
        }
        return false;
    }

    public boolean keyPressed(int keyCode, int modifiers, int pageIndex, String currentPageText, Consumer<String> pageSetter) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns) return false;
        String text = currentPageText == null ? "" : currentPageText;

        if (!cfg.selfTypeMode && BeeShortcutKeys.isUndoKey(keyCode, modifiers)
                && lastUndoPage == pageIndex && lastUndoText != null) {
            String prev = lastUndoText;
            lastUndoPage = -1;
            lastUndoText = null;
            pageSetter.accept(prev);
            tracker.updateImmediately(prev, BuchstabierbieneClient.engine());
            return true;
        }

        int pickIdx = -1;
        boolean alwaysConsume = false;
        if (BeeShortcutKeys.isQuickFixKey(keyCode, modifiers)) {
            pickIdx = 0;
            alwaysConsume = (keyCode == InputConstants.KEY_TAB);
        } else {
            pickIdx = BeeShortcutKeys.ctrlNumberIndex(keyCode, modifiers);
        }
        if (pickIdx < 0) return false;

        if (cfg.selfTypeMode) {
            if (!chips.isEmpty()) {
                selfTypeNudge = "Tippe es selbst ab — du schaffst das!";
                selfTypeNudgeUntilMs = System.currentTimeMillis() + 2000L;
                return true;
            }
            return alwaysConsume;
        }

        if (pickIdx < chips.size()) {
            return applyChip(chips.get(pickIdx), pageIndex, text, pageSetter, cfg);
        }
        return alwaysConsume;
    }

    private boolean applyChip(ChipRect chip, int pageIndex, String text, Consumer<String> pageSetter, ModConfig cfg) {
        if (cfg.selfTypeMode) {
            selfTypeNudge = "Tippe es selbst ab — du schaffst das!";
            selfTypeNudgeUntilMs = System.currentTimeMillis() + 2000L;
            return true;
        }
        int start = chip.issue.start();
        int end = chip.issue.end();
        if (start < 0 || end > text.length()
                || !text.regionMatches(start, chip.issue.typed(), 0, chip.issue.typed().length())) {
            return false;
        }
        lastUndoPage = pageIndex;
        lastUndoText = text;
        String updated = text.substring(0, start) + chip.suggestion.word() + text.substring(end);
        pageSetter.accept(updated);
        BienenHeft.recordImproved(chip.issue.typed(), chip.suggestion.word(), false);
        if (cfg.playSounds && Minecraft.getInstance().getSoundManager() != null) {
            Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15f, 0.14f)
            );
        }
        tracker.updateImmediately(updated, BuchstabierbieneClient.engine());
        return true;
    }
}
