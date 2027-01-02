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
import java.util.function.BiConsumer;

/**
 * Unobtrusive honey suggestion strip + wavy sign underlines inside Minecraft's sign editor
 * (AbstractSignEditScreen). Checks all 4 sign lines asynchronously via AsyncSpellTracker,
 * underlines misspelled words directly on the sign, and lets the child fix any line with 1 click!
 */
public final class BeeSignBar {
    private static final int LINE_COUNT = 4;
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
    private static final int UNDERLINE_ACTIVE = 0xFFFDE047;
    private static final int UNDERLINE_OTHER = 0xCCF59E0B;

    private String selfTypeNudge = null;
    private long selfTypeNudgeUntilMs = 0L;
    private int lastUndoLine = -1;
    private String lastUndoText = null;

    private record ChipRect(int x, int y, int w, int h, int lineIndex, SpellEngine.Issue issue, SpellEngine.Suggestion suggestion) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final AsyncSpellTracker[] trackers = new AsyncSpellTracker[LINE_COUNT];
    private final List<ChipRect> chips = new ArrayList<>();

    public BeeSignBar() {
        for (int i = 0; i < LINE_COUNT; i++) {
            trackers[i] = new AsyncSpellTracker();
        }
    }

    private void syncLines(String[] messages, int activeLine, SpellEngine engine) {
        if (messages == null) return;
        int n = Math.min(LINE_COUNT, messages.length);
        for (int i = 0; i < n; i++) {
            String text = messages[i] == null ? "" : messages[i];
            if (!text.equals(trackers[i].lastText())) {
                trackers[i].onTextChanged(text, engine, i != activeLine);
            }
        }
    }

    /**
     * Draws wavy yellow (spelling) and coral (unfriendly) underlines directly beneath
     * misspelled words on all 4 lines of the sign inside extractSignText's local pose!
     */
    public void renderUnderlines(GuiGraphicsExtractor g, Font font, int activeLine, String[] messages, int lineHeight) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns || !cfg.showUnderline || messages == null) return;
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;

        syncLines(messages, activeLine, engine);
        long now = System.currentTimeMillis();
        int halfH = LINE_COUNT * lineHeight / 2;
        int n = Math.min(LINE_COUNT, messages.length);

        for (int i = 0; i < n; i++) {
            String text = messages[i] == null ? "" : messages[i];
            if (text.isEmpty()) continue;

            int lineX = -font.width(text) / 2;
            int uy = i * lineHeight - halfH + 9;
            int cursor = (i == activeLine) ? text.length() : -1;

            // Coral highlight + wavy underline on unfriendly words
            Optional<FamilyFriendlyFilter.Warning> warn = cfg.safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF
                ? trackers[i].visibleWarning(text, cursor, now)
                : Optional.empty();
            if (warn.isPresent()) {
                FamilyFriendlyFilter.Warning w = warn.get();
                int x1 = lineX + font.width(text.substring(0, Math.min(w.start(), text.length())));
                int x2 = lineX + font.width(text.substring(0, Math.min(w.end(), text.length())));
                if (x2 > x1) {
                    for (int x = x1; x < x2; x += 2) {
                        int dy = ((x / 2) % 2 == 0) ? 0 : 1;
                        int ex = Math.min(x + 2, x2);
                        g.fill(x, uy + dy + 1, ex, uy + dy + 2, 0x88000000);
                        g.fill(x, uy + dy, ex, uy + dy + 1, 0xFFFB7185);
                    }
                }
            }

            // Friendly yellow wavy underline on words with confident spelling suggestions
            for (SpellEngine.Issue issue : trackers[i].currentIssues()) {
                if (issue.suggestions().isEmpty()) continue;
                if (i == activeLine && trackers[i].isActivelyTyping(issue, text, cursor, now)) continue;
                if (issue.end() > text.length()) continue;
                int x1 = lineX + font.width(text.substring(0, issue.start()));
                int x2 = lineX + font.width(text.substring(0, issue.end()));
                if (x2 <= x1) continue;
                int color = (i == activeLine) ? UNDERLINE_ACTIVE : UNDERLINE_OTHER;
                for (int x = x1; x < x2; x += 2) {
                    int dy = ((x / 2) % 2 == 0) ? 0 : 1;
                    int ex = Math.min(x + 2, x2);
                    g.fill(x, uy + dy + 1, ex, uy + dy + 2, 0x88000000);
                    g.fill(x, uy + dy, ex, uy + dy + 1, color);
                }
            }
        }
    }

    public void render(GuiGraphicsExtractor g, int screenWidth, int screenHeight, int activeLine, String[] messages, int mouseX, int mouseY) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns || messages == null) return;

        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;

        syncLines(messages, activeLine, engine);

        chips.clear();
        Font font = Minecraft.getInstance().font;
        int barY = Math.min(screenHeight - 54, screenHeight / 4 + 114);
        long now = System.currentTimeMillis();
        int n = Math.min(LINE_COUNT, messages.length);

        // Build check order: active line first, then all other lines 0..3
        int[] order = new int[n];
        int k = 0;
        if (activeLine >= 0 && activeLine < n) order[k++] = activeLine;
        for (int i = 0; i < n; i++) {
            if (i != activeLine) order[k++] = i;
        }

        // 1. Check friendly-language warnings across all lines (active line first)
        if (cfg.safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF) {
            for (int idx : order) {
                String text = messages[idx] == null ? "" : messages[idx];
                int cursor = (idx == activeLine) ? text.length() : -1;
                Optional<FamilyFriendlyFilter.Warning> warning = trackers[idx].visibleWarning(text, cursor, now);
                if (warning.isPresent()) {
                    String prefix = (idx != activeLine) ? ("Zeile " + (idx + 1) + ": ") : "";
                    String msg = prefix + warning.get().message();
                    int bw = font.width(msg) + 34;
                    int bx = Math.max(4, (screenWidth - bw) / 2);
                    HoneyUi.drawRoundedBox(g, bx, barY, bw, 22, WARN_BG, WARN_BORDER);
                    BeeSprite.drawBee(g, bx + 5, barY + 6, 1, false);
                    g.text(font, msg, bx + 24, barY + 7, WARN_TEXT, false);
                    return;
                }
            }
        }

        // 2. Find the best spelling issue (active line first; if clean, fall back to other lines!)
        int targetLine = -1;
        SpellEngine.Issue active = null;
        for (int idx : order) {
            String text = messages[idx] == null ? "" : messages[idx];
            int cursor = (idx == activeLine) ? text.length() : -1;
            List<SpellEngine.Issue> issues = trackers[idx].currentIssues();
            for (int i = issues.size() - 1; i >= 0; i--) {
                SpellEngine.Issue cand = issues.get(i);
                if (cand.suggestions().isEmpty()) continue;
                if (idx == activeLine && trackers[idx].isActivelyTyping(cand, text, cursor, now)) continue;
                if (cand.end() > text.length() || !text.regionMatches(cand.start(), cand.typed(), 0, cand.typed().length())) continue;
                active = cand;
                targetLine = idx;
                break;
            }
            if (active != null) break;
        }
        if (active == null || targetLine < 0) return;

        List<SpellEngine.Suggestion> sugs = active.suggestions();
        boolean ctrlPeek = !cfg.selfTypeMode && BeeShortcutKeys.isControlPeekHeld();
        String linePrefix = (targetLine != activeLine) ? ("Zeile " + (targetLine + 1) + ": ") : "";
        String srcWord = linePrefix + active.typed();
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
            chips.add(new ChipRect(cx, cy, cw, ch, targetLine, active, sug));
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

    public boolean mouseClicked(double mouseX, double mouseY, int button, String[] messages, BiConsumer<Integer, String> lineSetter) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns || button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (messages == null) return false;

        for (ChipRect chip : chips) {
            if (chip.contains(mouseX, mouseY)) {
                return applyChip(chip, messages, lineSetter, cfg);
            }
        }
        return false;
    }

    public boolean keyPressed(int keyCode, int modifiers, int activeLine, String[] messages, BiConsumer<Integer, String> lineSetter) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled || !cfg.enableSigns || messages == null) return false;

        if (!cfg.selfTypeMode && BeeShortcutKeys.isUndoKey(keyCode, modifiers)
                && lastUndoLine >= 0 && lastUndoLine < messages.length && lastUndoText != null) {
            int idx = lastUndoLine;
            String prev = lastUndoText;
            lastUndoLine = -1;
            lastUndoText = null;
            lineSetter.accept(idx, prev);
            trackers[idx].updateImmediately(prev, BuchstabierbieneClient.engine());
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
            return applyChip(chips.get(pickIdx), messages, lineSetter, cfg);
        }
        return alwaysConsume;
    }

    private boolean applyChip(ChipRect chip, String[] messages, BiConsumer<Integer, String> lineSetter, ModConfig cfg) {
        if (cfg.selfTypeMode) {
            selfTypeNudge = "Tippe es selbst ab — du schaffst das!";
            selfTypeNudgeUntilMs = System.currentTimeMillis() + 2000L;
            return true;
        }
        int idx = chip.lineIndex;
        if (idx < 0 || idx >= messages.length) return false;
        String currentLine = messages[idx] == null ? "" : messages[idx];
        int start = chip.issue.start();
        int end = chip.issue.end();
        if (start < 0 || end > currentLine.length()
                || !currentLine.regionMatches(start, chip.issue.typed(), 0, chip.issue.typed().length())) {
            return false;
        }
        lastUndoLine = idx;
        lastUndoText = currentLine;
        String updated = currentLine.substring(0, start) + chip.suggestion.word() + currentLine.substring(end);
        lineSetter.accept(idx, updated);
        BienenHeft.recordImproved(chip.issue.typed(), chip.suggestion.word(), false);
        if (cfg.playSounds && Minecraft.getInstance().getSoundManager() != null) {
            Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.15f, 0.14f)
            );
        }
        trackers[idx].updateImmediately(updated, BuchstabierbieneClient.engine());
        return true;
    }
}
