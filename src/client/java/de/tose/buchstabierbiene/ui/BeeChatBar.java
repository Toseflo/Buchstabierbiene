package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ModConfigScreen;
import de.tose.buchstabierbiene.NicknameStore;
import de.tose.buchstabierbiene.ServerContextScanner;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import de.tose.buchstabierbiene.core.TextTokenizer;
import de.tose.buchstabierbiene.core.WordDiff;
import de.tose.buchstabierbiene.mixin.EditBoxAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.*;

/**
 * Kid-friendly dynamic suggestion overlay above the Minecraft chat input box:
 * Each misspelled word gets its own compact vertical suggestion column directly above
 * the word, with automatic overlap avoidance and a little golden pointer arrow down to the word!
 */
public final class BeeChatBar {
    private static final int BAR_BG = 0xF51F1B14;
    private static final int BAR_BORDER = 0xFFF59E0B;
    private static final int CHIP_BG = 0xFA2E271C;
    private static final int CHIP_TOP_BG = 0xFA382D1E;
    private static final int CHIP_HOVER = 0xFF4A3A22;
    private static final int CHIP_BORDER = 0xFFD97706;
    private static final int CHIP_SUB_BORDER = 0x999A7228;
    private static final int COPY_CARD_BORDER = 0xCC94A3B8;
    private static final int TEXT_NORMAL = 0xFFF8FAFC;
    private static final int TEXT_CHANGED = 0xFFFDE047;
    private static final int TIP_COLOR = 0xFF86EFAC;
    private static final int PRAISE_BG = 0xF5143321;
    private static final int PRAISE_BORDER = 0xFF4ADE80;
    private static final int WARN_BG = 0xF52B2118;
    private static final int WARN_BORDER = 0xFFFDBA74;
    private static final int WARN_TEXT = 0xFFFED7AA;
    private static final int UNDERLINE_ACTIVE = 0xFFFDE047;
    private static final int UNDERLINE_OTHER = 0xBBF59E0B;

    private record ChipRect(int x, int y, int w, int h, SpellEngine.Issue issue, SpellEngine.Suggestion suggestion) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private static final class WordColumn {
        final SpellEngine.Issue issue;
        final int anchorX; // exact center X of the misspelled word in EditBox
        int x;
        final int w;
        final int h;
        final List<SpellEngine.Suggestion> suggestions;
        final String joinTag; // "Zusammen!" or "Getrennt!" if applicable

        WordColumn(SpellEngine.Issue issue, int anchorX, int w, int h, List<SpellEngine.Suggestion> suggestions, String joinTag) {
            this.issue = issue;
            this.anchorX = anchorX;
            this.x = anchorX - w / 2;
            this.w = w;
            this.h = h;
            this.suggestions = suggestions;
            this.joinTag = joinTag;
        }
    }

    private final Screen parentScreen;
    private final EditBox input;
    private final AsyncSpellTracker tracker = new AsyncSpellTracker();
    private SpellEngine.Issue lastActiveIssue = null;

    private String praiseText = null;
    private long praiseUntilMs = 0L;

    private String selfTypeNudge = null;
    private long selfTypeNudgeUntilMs = 0L;

    private int beeX, beeY, beeW, beeH;
    private int capsBtnX, capsBtnY, capsBtnW, capsBtnH;
    private boolean showCapsHelp = false;
    private final List<ChipRect> chips = new ArrayList<>();
    private final Set<String> assistedWordsInCurrentMessage = new HashSet<>();

    public BeeChatBar(Screen parentScreen, EditBox input) {
        this.parentScreen = parentScreen;
        this.input = input;
    }

    public void render(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled) return;

        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return;

        ServerContextScanner.refreshIfNeeded();

        String text = input.getValue();
        if (!text.equals(tracker.lastText())) {
            onTextChanged(text, engine);
        }

        long now = System.currentTimeMillis();
        SpellEngine.Issue active = pickActiveIssue();
        // Only remember lastActiveIssue if the popup was actually visible to the child (not hidden while mid-word typing "i-s-t"!)
        if (active != null && !active.suggestions().isEmpty() && !isActivelyTypingIssue(active, text, now)) {
            lastActiveIssue = active;
        }

        // 1. Draw friendly wavy underlines beneath misspelled words
        if (cfg.showUnderline && (!tracker.currentIssues().isEmpty() || (cfg.familyFriendlyHint && tracker.currentWarning().isPresent()))) {
            drawUnderlines(graphics, text, active);
        }

        int barH = 22;
        int barY = input.getY() - barH - 4;
        int screenWidth = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        int[] bounds = computeAvailableBounds(input.getX(), barY, barH, screenWidth);
        int barX = bounds[0];
        int maxBarRight = bounds[1];

        boolean celebrating = praiseText != null && now < praiseUntilMs;

        chips.clear();
        capsBtnW = 0;
        Font font = Minecraft.getInstance().font;
        int cursorX = barX;

        // 2. Animated bee button inside a crisp 22x22 rounded honey tile on the RIGHT
        // (stays clear of Minecraft's left-aligned /command Tab-completion popup & avoids ItemStudio widgets via maxBarRight!)
        boolean beeHovered = false;
        if (cfg.showBee) {
            beeW = 22;
            beeH = 22;
            beeX = maxBarRight - beeW;
            beeY = barY;
            beeHovered = mouseX >= beeX && mouseX <= beeX + beeW && mouseY >= beeY && mouseY <= beeY + beeH;
            int tileBg = celebrating ? 0xEE1E3324 : (beeHovered ? 0xF545351A : 0xE6262017);
            int tileBorder = celebrating ? 0xFF4ADE80 : (beeHovered ? TEXT_CHANGED : 0xCCCA8A04);
            HoneyUi.drawRoundedBox(graphics, beeX, beeY, beeW, beeH, tileBg, tileBorder);
            BeeSprite.drawBee(graphics, beeX + 4, beeY + 6, 1, celebrating);
            maxBarRight = beeX - 6;
        } else {
            beeW = 0;
        }

        int availableW = Math.max(40, maxBarRight - cursorX);

        // 3. Gentle Caps-Lock reminder (>= 8 letters, >= 75% uppercase) spoken by the bee on the right,
        // with an inline "Wie aus?" info button that shows a mini visual [⇩][A] keycap card!
        if (cfg.familyFriendlyHint && tracker.currentWarning().isEmpty() && isAccidentalCapsLock(text)) {
            String btnLabel = showCapsHelp ? "Okay" : "Wie aus?";
            int bw = font.width(btnLabel) + 12;
            String msg = "Alles GROSS — Feststelltaste noch an?";
            int bubbleRight = (beeW > 0) ? (beeX - 5) : maxBarRight;
            int maxMsgW = Math.max(60, (bubbleRight - cursorX) - bw - 18);
            String fitMsg = font.plainSubstrByWidth(msg, maxMsgW);
            int mw = font.width(fitMsg) + 14;
            int msgX = Math.max(cursorX + bw + 4, bubbleRight - mw);
            int py = barY + 1;

            HoneyUi.drawRoundedBox(graphics, msgX, py, mw, 20, WARN_BG, WARN_BORDER);
            graphics.text(font, fitMsg, msgX + 7, py + 6, WARN_TEXT, false);
            if (beeW > 0) {
                int tailX = msgX + mw;
                int tailY = py + 8;
                graphics.fill(tailX, tailY, tailX + 1, tailY + 5, WARN_BORDER);
                graphics.fill(tailX + 1, tailY + 1, tailX + 2, tailY + 4, WARN_BORDER);
                graphics.fill(tailX + 2, tailY + 2, tailX + 3, tailY + 3, WARN_BORDER);
            }

            capsBtnX = Math.max(cursorX, msgX - bw - 4);
            capsBtnY = py;
            capsBtnW = bw;
            capsBtnH = 20;
            boolean capsHover = mouseX >= capsBtnX && mouseX <= capsBtnX + capsBtnW
                && mouseY >= capsBtnY && mouseY <= capsBtnY + capsBtnH;
            HoneyUi.drawRoundedBox(graphics, capsBtnX, capsBtnY, capsBtnW, capsBtnH,
                (capsHover || showCapsHelp) ? CHIP_HOVER : CHIP_TOP_BG,
                (capsHover || showCapsHelp) ? TEXT_CHANGED : BAR_BORDER);
            graphics.text(font, btnLabel, capsBtnX + 6, capsBtnY + 6, TEXT_CHANGED, false);

            if (showCapsHelp) {
                String line1 = "Drücke 1× die Taste links neben „A“!";
                String line2 = "Dann schreibst du wieder normal klein.";
                int keycapsW = 46; // [⇩] [A]
                int cardW = Math.min(screenWidth - 12, Math.max(font.width(line1) + keycapsW + 18, font.width(line2) + 16));
                int cardH = 34;
                int cardX = Math.max(6, Math.min(bubbleRight - cardW, screenWidth - cardW - 6));
                int cardY = Math.max(4, py - cardH - 4);
                HoneyUi.drawRoundedBox(graphics, cardX, cardY, cardW, cardH, BAR_BG, BAR_BORDER);

                // Mini visual keyboard keys: glowing [⇩] (Caps Lock) right next to [A]
                HoneyUi.drawRoundedBox(graphics, cardX + 6, cardY + 5, 22, 13, CHIP_HOVER, TEXT_CHANGED);
                graphics.text(font, "⇩", cardX + 14, cardY + 8, TEXT_CHANGED, false);
                HoneyUi.drawRoundedBox(graphics, cardX + 30, cardY + 5, 16, 13, CHIP_BG, 0xFF78716C);
                graphics.text(font, "A", cardX + 35, cardY + 8, TEXT_NORMAL, false);

                graphics.text(font, font.plainSubstrByWidth(line1, cardW - keycapsW - 12), cardX + keycapsW + 6, cardY + 8, TEXT_CHANGED, false);
                graphics.text(font, font.plainSubstrByWidth(line2, cardW - 14), cardX + 7, cardY + 21, WARN_TEXT, false);
            }

            if (beeHovered) drawBeeTooltip(graphics, font, screenWidth, barY);
            return;
        }
        showCapsHelp = false;

        // 4. Dynamic per-word vertical suggestion columns directly above each misspelled word!
        List<WordColumn> columns = buildWordColumns(text, font, cfg.selfTypeMode, cursorX, maxBarRight);

        // 5. Speech bubble right next to the bee (as if the bee is saying it!):
        // Friendly-language reminder takes priority over praise, while keeping spelling columns visible on the left!
        int colsRightEdge = columns.isEmpty() ? cursorX - 8 : columns.get(columns.size() - 1).x + columns.get(columns.size() - 1).w;
        Optional<FamilyFriendlyFilter.Warning> warning = tracker.currentWarning();
        boolean hasFriendlyWarn = cfg.familyFriendlyHint && warning.isPresent();
        if (hasFriendlyWarn || celebrating) {
            int bubbleRight = (beeW > 0) ? (beeX - 5) : maxBarRight;
            int freeSpace = bubbleRight - colsRightEdge - 8;
            String bubbleMsg = hasFriendlyWarn ? warning.get().message() : praiseText;
            int bBg = hasFriendlyWarn ? WARN_BG : PRAISE_BG;
            int bBorder = hasFriendlyWarn ? WARN_BORDER : PRAISE_BORDER;
            int bText = hasFriendlyWarn ? WARN_TEXT : 0xFFBBF7D0;

            // Always show friendly warning (even if space is tight, place above columns if needed); praise only if free space fits
            if (freeSpace >= 55 || hasFriendlyWarn) {
                int maxTextW = Math.max(40, (freeSpace >= 55 ? freeSpace : availableW) - 14);
                String fitMsg = font.plainSubstrByWidth(bubbleMsg, maxTextW);
                int pw = font.width(fitMsg) + 14;
                int px = Math.max(cursorX, bubbleRight - pw);
                int py = (freeSpace >= 55) ? (barY + 1) : Math.max(4, barY - 22);
                HoneyUi.drawRoundedBox(graphics, px, py, pw, 20, bBg, bBorder);
                graphics.text(font, fitMsg, px + 7, py + 6, bText, false);
                if (beeW > 0 && freeSpace >= 55) {
                    int tailX = px + pw;
                    int tailY = py + 8;
                    graphics.fill(tailX, tailY, tailX + 1, tailY + 5, bBorder);
                    graphics.fill(tailX + 1, tailY + 1, tailX + 2, tailY + 4, bBorder);
                    graphics.fill(tailX + 2, tailY + 2, tailX + 3, tailY + 3, bBorder);
                }
            }
        }

        if (columns.isEmpty()) {
            if (beeHovered) drawBeeTooltip(graphics, font, screenWidth, barY);
            return;
        }

        int bottomAnchorY = input.getY() - 5; // 5px above EditBox leaves room for the golden pointer triangle!
        int minColTopY = barY;

        for (WordColumn col : columns) {
            int colTopY = Math.max(4, bottomAnchorY - col.h);
            minColTopY = Math.min(minColTopY, colTopY);
            int colBottomY = colTopY + col.h;

            // Column container box
            int boxBorder = cfg.selfTypeMode ? COPY_CARD_BORDER : BAR_BORDER;
            HoneyUi.drawRoundedBox(graphics, col.x, colTopY, col.w, col.h, BAR_BG, boxBorder);

            // Little golden pointer down to the word (straight triangle if aligned, crisp 45° slanted arrow ↙/↘ if shifted!)
            int ptrX = Math.max(col.x + 5, Math.min(col.x + col.w - 6, col.anchorX));
            int ptrColor = cfg.selfTypeMode ? COPY_CARD_BORDER : TEXT_CHANGED;
            if (Math.abs(col.anchorX - ptrX) <= 3) {
                graphics.fill(ptrX - 2, colBottomY, ptrX + 3, colBottomY + 1, ptrColor);
                graphics.fill(ptrX - 1, colBottomY + 1, ptrX + 2, colBottomY + 2, ptrColor);
                graphics.fill(ptrX, colBottomY + 2, ptrX + 1, colBottomY + 3, ptrColor);
            } else if (col.anchorX < ptrX) {
                // Crisp 4x4 slanted arrow pointing down-left (↙) toward the shifted word
                int ax = ptrX - 3;
                graphics.fill(ax + 3, colBottomY, ax + 4, colBottomY + 1, ptrColor);
                graphics.fill(ax, colBottomY + 1, ax + 1, colBottomY + 2, ptrColor);
                graphics.fill(ax + 2, colBottomY + 1, ax + 3, colBottomY + 2, ptrColor);
                graphics.fill(ax, colBottomY + 2, ax + 2, colBottomY + 3, ptrColor);
                graphics.fill(ax, colBottomY + 3, ax + 3, colBottomY + 4, ptrColor);
            } else {
                // Crisp 4x4 slanted arrow pointing down-right (↘) toward the shifted word
                int ax = ptrX;
                graphics.fill(ax, colBottomY, ax + 1, colBottomY + 1, ptrColor);
                graphics.fill(ax + 1, colBottomY + 1, ax + 2, colBottomY + 2, ptrColor);
                graphics.fill(ax + 3, colBottomY + 1, ax + 4, colBottomY + 2, ptrColor);
                graphics.fill(ax + 2, colBottomY + 2, ax + 4, colBottomY + 3, ptrColor);
                graphics.fill(ax + 1, colBottomY + 3, ax + 4, colBottomY + 4, ptrColor);
            }

            int rowY = colBottomY - 3; // Draw bottom-up so #1 best suggestion sits closest to the misspelled word!
            int rowH = 15;

            for (int i = 0; i < col.suggestions.size(); i++) {
                SpellEngine.Suggestion sug = col.suggestions.get(i);
                int cy = rowY - rowH;
                int cx = col.x + 3;
                int cw = col.w - 6;

                boolean isPrimary = (i == 0);
                boolean hovered = !cfg.selfTypeMode && mouseX >= cx && mouseX <= cx + cw && mouseY >= cy && mouseY <= cy + rowH;
                int bg = hovered ? CHIP_HOVER : (isPrimary ? CHIP_TOP_BG : CHIP_BG);
                int border = cfg.selfTypeMode ? COPY_CARD_BORDER
                    : (hovered ? TEXT_CHANGED : (isPrimary ? CHIP_BORDER : CHIP_SUB_BORDER));
                HoneyUi.drawRoundedBox(graphics, cx, cy, cw, rowH, bg, border);

                // Center diff-highlighted word inside the chip
                int wordW = font.width(sug.word());
                int tx = cx + (cw - wordW) / 2;
                int ty = cy + 4;
                for (WordDiff.Segment seg : sug.diff()) {
                    int color = seg.changed() ? TEXT_CHANGED : TEXT_NORMAL;
                    graphics.text(font, seg.text(), tx, ty, color, false);
                    tx += font.width(seg.text());
                }

                chips.add(new ChipRect(cx, cy, cw, rowH, col.issue, sug));
                rowY = cy - 2;
            }

            // Optional tiny top header inside the column ("Zusammen!" / "Getrennt!" / "Abschreiben")
            if (col.joinTag != null && !col.joinTag.isEmpty()) {
                int lw = font.width(col.joinTag);
                graphics.text(font, col.joinTag, col.x + (col.w - lw) / 2, colTopY + 3, TIP_COLOR, false);
            }
        }

        // Calm inline self-type nudge placed cleanly ABOVE the tallest suggestion column (never covers the word!)
        if (cfg.selfTypeMode && selfTypeNudge != null && now < selfTypeNudgeUntilMs) {
            int nw = font.width(selfTypeNudge) + 12;
            int nx = Math.min(cursorX, screenWidth - nw - 6);
            int ny = Math.max(4, minColTopY - 21);
            HoneyUi.drawRoundedBox(graphics, nx, ny, nw, 17, BAR_BG, TIP_COLOR);
            graphics.text(font, selfTypeNudge, nx + 6, ny + 5, TIP_COLOR, false);
        }

        // Draw bee tooltip LAST so it always renders cleanly above any suggestion columns!
        if (beeHovered) {
            drawBeeTooltip(graphics, font, screenWidth, barY);
        }
    }

    private void drawBeeTooltip(GuiGraphicsExtractor graphics, Font font, int screenWidth, int barY) {
        String label = "Mein Bienen-Heft (" + BienenHeft.getTotalBienchen() + " ★)";
        int tw = font.width(label) + 10;
        int tipX = Math.max(4, Math.min(beeX + beeW - tw, screenWidth - tw - 4));
        int tipY = Math.max(2, barY - 21);
        HoneyUi.drawRoundedBox(graphics, tipX, tipY, tw, 17, BAR_BG, BAR_BORDER);
        graphics.text(font, label, tipX + 5, tipY + 5, TEXT_CHANGED, false);
    }

    /**
     * Builds up to 4 per-word vertical columns anchored directly above their misspelled words,
     * then dynamically resolves horizontal overlaps while keeping columns within [minX, maxRight].
     */
    private List<WordColumn> buildWordColumns(String text, Font font, boolean selfTypeMode, int minX, int maxRight) {
        EditBoxAccessor acc = (EditBoxAccessor) input;
        int displayPos = acc.buchstabierbiene$displayPos();
        int textX = acc.buchstabierbiene$textX();
        if (displayPos < 0 || displayPos > text.length()) return List.of();
        String visible = text.substring(displayPos);

        long now = System.currentTimeMillis();
        List<WordColumn> cols = new ArrayList<>();
        for (SpellEngine.Issue issue : tracker.currentIssues()) {
            if (issue.suggestions().isEmpty()) continue;
            if (isActivelyTypingIssue(issue, text, now)) continue;
            if (issue.end() <= displayPos) continue;

            int visStart = Math.max(0, issue.start() - displayPos);
            int visEnd = Math.min(visible.length(), issue.end() - displayPos);
            if (visEnd <= visStart) continue;

            int x1 = textX + font.width(visible.substring(0, visStart));
            int x2 = textX + font.width(visible.substring(0, visEnd));
            int anchorX = (x1 + x2) / 2;

            List<SpellEngine.Suggestion> sugs = issue.suggestions();
            String rawTip = sugs.get(0).tip();
            String tag = null;
            if (issue.joinedCompound()) tag = "Zusammen!";
            else if ("Getrennt schreiben!".equals(rawTip)) tag = "Getrennt!";
            else if (selfTypeMode) tag = "Abschreiben";

            int maxTextW = tag != null ? font.width(tag) : 0;
            for (SpellEngine.Suggestion s : sugs) {
                maxTextW = Math.max(maxTextW, font.width(s.word()));
            }
            int colW = Math.max(38, maxTextW + 16);
            int headerH = (tag != null) ? 11 : 0;
            int colH = 6 + headerH + sugs.size() * 15 + Math.max(0, sugs.size() - 1) * 2;

            cols.add(new WordColumn(issue, anchorX, colW, colH, sugs, tag));
        }

        if (cols.isEmpty()) return cols;

        int gap = 5;

        // 1. Placement-aware selection when > 3 misspelled words are visible:
        // Always include the word closest to the cursor, then pick up to 2 more balancing cursor proximity
        // AND clean horizontal fit (so well-spaced words like "heuser ... wil ... hols" win over 3 cramped ones!).
        if (cols.size() > 3) {
            int cursor = input.getCursorPosition();
            List<WordColumn> remaining = new ArrayList<>(cols);
            List<WordColumn> selected = new ArrayList<>(3);

            // Always pick cursor-closest word first
            remaining.sort(Comparator.comparingInt(c -> cursorDistance(cursor, c.issue)));
            selected.add(remaining.remove(0));

            while (selected.size() < 3 && !remaining.isEmpty()) {
                WordColumn bestCand = null;
                double bestCost = Double.MAX_VALUE;
                for (WordColumn cand : remaining) {
                    double cost = cursorDistance(cursor, cand.issue) * 0.8;
                    int cLeft = cand.anchorX - cand.w / 2;
                    int cRight = cLeft + cand.w;
                    for (WordColumn s : selected) {
                        int sLeft = s.anchorX - s.w / 2;
                        int sRight = sLeft + s.w;
                        int overlap = Math.min(cRight + gap, sRight + gap) - Math.max(cLeft, sLeft);
                        if (overlap > 0) {
                            cost += overlap * 2.5;
                        }
                    }
                    if (cost < bestCost) {
                        bestCost = cost;
                        bestCand = cand;
                    }
                }
                if (bestCand == null) break;
                selected.add(bestCand);
                remaining.remove(bestCand);
            }
            cols = selected;
        }

        // 2. Sort left-to-right and symmetrically center any overlapping blocks (1D Pool-Adjacent-Violators!)
        // Instead of pushing everything blindly to the right, colliding columns split the shift evenly left & right.
        cols.sort(Comparator.comparingInt(c -> c.anchorX));
        List<List<WordColumn>> blocks = new ArrayList<>();
        for (WordColumn c : cols) {
            List<WordColumn> block = new ArrayList<>();
            block.add(c);
            blocks.add(block);
            // Merge adjacent blocks while they overlap
            while (blocks.size() >= 2) {
                List<WordColumn> rightBlk = blocks.get(blocks.size() - 1);
                List<WordColumn> leftBlk = blocks.get(blocks.size() - 2);
                int leftEnd = blockStartX(leftBlk, gap) + blockTotalWidth(leftBlk, gap);
                int rightStart = blockStartX(rightBlk, gap);
                if (leftEnd + gap > rightStart) {
                    leftBlk.addAll(rightBlk);
                    blocks.remove(blocks.size() - 1);
                } else {
                    break;
                }
            }
        }
        for (List<WordColumn> blk : blocks) {
            int curX = blockStartX(blk, gap);
            for (WordColumn c : blk) {
                c.x = curX;
                curX += c.w + gap;
            }
        }

        // 3. Final bounds clamping within [minX, maxRight]
        for (int i = 0; i < cols.size(); i++) {
            WordColumn c = cols.get(i);
            if (i == 0) {
                c.x = Math.max(minX, c.x);
            } else {
                WordColumn prev = cols.get(i - 1);
                c.x = Math.max(c.x, prev.x + prev.w + gap);
            }
        }
        WordColumn last = cols.get(cols.size() - 1);
        if (last.x + last.w > maxRight) {
            last.x = maxRight - last.w;
            for (int i = cols.size() - 2; i >= 0; i--) {
                WordColumn c = cols.get(i);
                WordColumn next = cols.get(i + 1);
                if (c.x + c.w + gap > next.x) {
                    c.x = next.x - c.w - gap;
                }
            }
            while (cols.size() > 1 && cols.get(0).x < minX) {
                cols.remove(0);
            }
            if (!cols.isEmpty() && cols.get(0).x < minX) {
                cols.get(0).x = minX;
            }
        }

        return cols;
    }

    private static int cursorDistance(int cursor, SpellEngine.Issue issue) {
        if (cursor >= issue.start() && cursor <= issue.end()) return 0;
        return Math.min(Math.abs(cursor - issue.start()), Math.abs(cursor - issue.end()));
    }

    private static int blockTotalWidth(List<WordColumn> blk, int gap) {
        int total = 0;
        for (int i = 0; i < blk.size(); i++) {
            total += blk.get(i).w;
            if (i > 0) total += gap;
        }
        return total;
    }

    /** Optimal minimum-squared-error left edge for a packed block of columns around their word anchors. */
    private static int blockStartX(List<WordColumn> blk, int gap) {
        int offset = 0;
        double sumDesiredStart = 0.0;
        for (WordColumn c : blk) {
            double idealCenter = c.anchorX;
            double relCenter = offset + c.w / 2.0;
            sumDesiredStart += (idealCenter - relCenter);
            offset += c.w + gap;
        }
        return (int) Math.round(sumDesiredStart / blk.size());
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!ModConfig.get().enabled) return false;

        if (button == InputConstants.MOUSE_BUTTON_LEFT && capsBtnW > 0
            && mouseX >= capsBtnX && mouseX <= capsBtnX + capsBtnW
            && mouseY >= capsBtnY && mouseY <= capsBtnY + capsBtnH) {
            showCapsHelp = !showCapsHelp;
            return true;
        }

        if (beeW > 0 && mouseX >= beeX && mouseX <= beeX + beeW && mouseY >= beeY && mouseY <= beeY + beeH) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                Minecraft.getInstance().gui.setScreen(new BienenHeftScreen(parentScreen));
                return true;
            } else if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                Minecraft.getInstance().gui.setScreen(new ModConfigScreen(parentScreen));
                return true;
            }
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;

        for (ChipRect chip : chips) {
            if (chip.contains(mouseX, mouseY)) {
                if (ModConfig.get().selfTypeMode) {
                    this.selfTypeNudge = "Tippe es selbst ab — du schaffst das!";
                    this.selfTypeNudgeUntilMs = System.currentTimeMillis() + 2400L;
                    return true;
                }
                applySuggestion(chip.issue, chip.suggestion);
                return true;
            }
        }
        return false;
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        if (!ModConfig.get().enabled || ModConfig.get().selfTypeMode) return false;
        String text = input.getValue();
        // Kid-friendly 1-key Tab shortcut: accepts #1 suggestion ONLY when the popup is visibly shown at the cursor
        // (never steals /command completion or mid-word player-name Tab-completion!)
        if (keyCode == InputConstants.KEY_TAB && text != null && !text.startsWith("/")) {
            SpellEngine.Issue active = pickActiveIssue();
            if (active != null && !active.suggestions().isEmpty()
                && !isActivelyTypingIssue(active, text, System.currentTimeMillis())) {
                int cursor = input.getCursorPosition();
                if (cursor >= active.start() && cursor <= active.end() + 1) {
                    applySuggestion(active, active.suggestions().get(0));
                    return true;
                }
            }
        }
        boolean ctrl = (modifiers & InputConstants.MOD_CONTROL) != 0;
        if (ctrl && keyCode == InputConstants.KEY_PERIOD) {
            SpellEngine.Issue active = pickActiveIssue();
            if (active != null && !active.suggestions().isEmpty()) {
                applySuggestion(active, active.suggestions().get(0));
                return true;
            }
        }
        return false;
    }

    public void onMessageSent(String message) {
        if (!ModConfig.get().enabled || message == null) return;
        int bodyStart = TextTokenizer.extractChatBodyStart(message);
        if (bodyStart < 0) return;
        String chatBody = (bodyStart == 0) ? message : message.substring(bodyStart);

        Collection<String> online = ServerContextScanner.getOnlinePlayerNames();
        if (NicknameStore.rememberOnlineNames(online)) {
            BuchstabierbieneClient.engine().addPersistentNicknames(NicknameStore.getAll());
        }
        for (String verified : BuchstabierbieneClient.engine().observeSentMessage(chatBody, online)) {
            NicknameStore.rememberVerifiedNickname(verified);
        }
        boolean hadAssisted = !assistedWordsInCurrentMessage.isEmpty();
        List<String> mastered = BienenHeft.checkMasteredInSentMessage(chatBody, assistedWordsInCurrentMessage);
        assistedWordsInCurrentMessage.clear();
        Minecraft mc = Minecraft.getInstance();
        if (!mastered.isEmpty()) {
            playGentleChime(1.35f);
            if (mc.gui != null && mc.gui.toastManager() != null) {
                mc.gui.toastManager().addToast(new BeePraiseToast(mastered, BienenHeft.getMasteredCount(mastered.get(0))));
            }
            return;
        }

        // Clean-message streak celebration (5 consecutive error-free messages of >= 3 words, 5 min cooldown)
        int wordCount = TextTokenizer.tokenize(chatBody).size();
        boolean hadIssues = hadAssisted
            || FamilyFriendlyFilter.check(chatBody).isPresent()
            || !BuchstabierbieneClient.engine().checkMessage(chatBody, online).isEmpty();
        if (BienenHeft.recordSentChatCleanliness(wordCount, hadIssues)) {
            playGentleChime(1.35f);
            if (mc.gui != null && mc.gui.toastManager() != null) {
                mc.gui.toastManager().addToast(BeePraiseToast.forCleanStreak(BienenHeft.CLEAN_STREAK_GOAL));
            }
        }
    }

    private void onTextChanged(String newText, SpellEngine engine) {
        String prevText = tracker.lastText();
        if (lastActiveIssue != null && !lastActiveIssue.suggestions().isEmpty()) {
            Set<String> newTokens = extractLowerTokens(newText);
            Set<String> oldTokens = extractLowerTokens(prevText);
            String typedLow = lastActiveIssue.typed().toLowerCase(Locale.GERMAN);

            if (!newTokens.contains(typedLow)) {
                for (SpellEngine.Suggestion sug : lastActiveIssue.suggestions()) {
                    String sugLow = sug.word().toLowerCase(Locale.GERMAN);
                    boolean matched = sugLow.contains(" ")
                        ? newText.toLowerCase(Locale.GERMAN).contains(sugLow) && !prevText.toLowerCase(Locale.GERMAN).contains(sugLow)
                        : newTokens.contains(sugLow) && !oldTokens.contains(sugLow);
                    if (matched) {
                        assistedWordsInCurrentMessage.add(sugLow);
                        boolean alreadyInHeft = BienenHeft.hasWord(sug.word());
                        BienenHeft.recordImproved(lastActiveIssue.typed(), sug.word(), sug.tip(), true);
                        showPraise(alreadyInHeft ? "Selbst verbessert!" : "Ins Heft: \"" + sug.word() + "\"");
                        playGentleChime(1.15f);
                        lastActiveIssue = null;
                        selfTypeNudge = null;
                        break;
                    }
                }
            }
        }

        if (newText.isBlank()) {
            this.assistedWordsInCurrentMessage.clear();
        }
        tracker.onTextChanged(newText, engine, false);
    }

    private void applySuggestion(SpellEngine.Issue issue, SpellEngine.Suggestion suggestion) {
        String text = input.getValue();
        if (issue.start() < 0 || issue.end() > text.length()) return;

        String replacement = suggestion.word();
        String updated = text.substring(0, issue.start()) + replacement + text.substring(issue.end());
        input.setValue(updated);
        int newCursor = Math.min(updated.length(), issue.start() + replacement.length());
        input.setCursorPosition(newCursor);
        input.setHighlightPos(newCursor);

        lastActiveIssue = null;
        assistedWordsInCurrentMessage.add(replacement.toLowerCase(Locale.GERMAN));
        boolean alreadyInHeft = BienenHeft.hasWord(replacement);
        BienenHeft.recordImproved(issue.typed(), replacement, suggestion.tip(), false);
        showPraise((alreadyInHeft ? "Verbessert: \"" : "Ins Heft: \"") + replacement + "\"");
        playGentleChime(1.1f);

        // Warm cache update eliminates any 10ms jump or button flicker completely
        tracker.updateImmediately(updated, BuchstabierbieneClient.engine());
    }

    private SpellEngine.Issue pickActiveIssue() {
        List<SpellEngine.Issue> issues = tracker.currentIssues();
        if (issues.isEmpty()) return null;
        int cursor = input.getCursorPosition();
        SpellEngine.Issue best = null;
        int bestDist = Integer.MAX_VALUE;
        for (SpellEngine.Issue issue : issues) {
            if (issue.suggestions().isEmpty()) continue;
            if (cursor >= issue.start() && cursor <= issue.end() + 1) {
                return issue;
            }
            int dist = Math.min(Math.abs(cursor - issue.start()), Math.abs(cursor - issue.end()));
            if (dist < bestDist) {
                bestDist = dist;
                best = issue;
            }
        }
        return best;
    }

    private void drawUnderlines(GuiGraphicsExtractor graphics, String text, SpellEngine.Issue active) {
        EditBoxAccessor acc = (EditBoxAccessor) input;
        Font font = acc.buchstabierbiene$font();
        int displayPos = acc.buchstabierbiene$displayPos();
        int textX = acc.buchstabierbiene$textX();
        int textY = acc.buchstabierbiene$textY();
        int maxRight = input.getX() + input.getWidth() - 4;

        if (displayPos < 0 || displayPos > text.length()) return;
        String visiblePrefixBase = text.substring(displayPos);
        long now = System.currentTimeMillis();

        // Clearly highlight any unfriendly word directly inside the chat input (soft coral highlight + bold wavy underline)
        Optional<FamilyFriendlyFilter.Warning> warning = tracker.currentWarning();
        if (ModConfig.get().familyFriendlyHint && warning.isPresent()) {
            FamilyFriendlyFilter.Warning warn = warning.get();
            if (warn.end() > displayPos) {
                int visStart = Math.max(0, warn.start() - displayPos);
                int visEnd = Math.min(visiblePrefixBase.length(), warn.end() - displayPos);
                if (visEnd > visStart) {
                    int wx1 = textX + font.width(visiblePrefixBase.substring(0, visStart));
                    int wx2 = Math.min(maxRight, textX + font.width(visiblePrefixBase.substring(0, visEnd)));
                    if (wx2 > wx1) {
                        graphics.fill(wx1 - 1, textY - 1, wx2 + 1, textY + 10, 0x44FB7185);
                        int uy = textY + 9;
                        for (int x = wx1; x < wx2; x++) {
                            int dy = ((x / 2) % 2 == 0) ? 0 : 1;
                            graphics.fill(x, uy + dy, x + 1, uy + dy + 2, 0xFFFB7185);
                        }
                    }
                }
            }
        }

        for (SpellEngine.Issue issue : tracker.currentIssues()) {
            if (issue.suggestions().isEmpty()) continue;
            if (isActivelyTypingIssue(issue, text, now)) continue;
            if (issue.end() <= displayPos) continue;
            int visStart = Math.max(0, issue.start() - displayPos);
            int visEnd = Math.min(visiblePrefixBase.length(), issue.end() - displayPos);
            if (visEnd <= visStart) continue;

            int x1 = textX + font.width(visiblePrefixBase.substring(0, visStart));
            int x2 = Math.min(maxRight, textX + font.width(visiblePrefixBase.substring(0, visEnd)));
            if (x2 <= x1) continue;

            boolean isWarnWord = ModConfig.get().familyFriendlyHint && warning.isPresent()
                && issue.start() >= warning.get().start() && issue.end() <= warning.get().end();
            boolean isActive = (issue == active);
            int color = isWarnWord ? WARN_BORDER : (isActive ? UNDERLINE_ACTIVE : UNDERLINE_OTHER);
            int thickness = (isActive || isWarnWord) ? 2 : 1;
            int uy = textY + 9;
            for (int x = x1; x < x2; x++) {
                int dy = ((x / 2) % 2 == 0) ? 0 : 1;
                graphics.fill(x, uy + dy, x + 1, uy + dy + thickness, color);
            }
        }
    }

    private static Set<String> extractLowerTokens(String text) {
        Set<String> out = new HashSet<>();
        for (TextTokenizer.Token tok : TextTokenizer.tokenize(text)) {
            out.add(tok.text().toLowerCase(Locale.GERMAN));
        }
        return out;
    }

    /**
     * Suppresses popups & underlines on stale issues (when the user just typed another letter like "is" -> "ist")
     * or on the word currently being typed at the cursor until finished (space/punctuation) or 1.5s pause!
     */
    private boolean isActivelyTypingIssue(SpellEngine.Issue issue, String text, long now) {
        return tracker.isActivelyTyping(issue, text, input.getCursorPosition(), now);
    }

    private static boolean isAccidentalCapsLock(String text) {
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0) return false;
        int letters = 0, upper = 0;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) upper++;
            }
        }
        return letters >= 8 && upper * 100 >= letters * 75;
    }

    private void showPraise(String text) {
        this.praiseText = text;
        this.praiseUntilMs = System.currentTimeMillis() + 1800L;
    }

    private void playGentleChime(float pitch) {
        if (!ModConfig.get().playSounds) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, pitch, 0.15f));
        }
    }

    private int[] computeAvailableBounds(int startX, int barY, int barH, int screenWidth) {
        int left = startX;
        int right = screenWidth - 8;
        int mid = screenWidth / 2;

        for (boolean moved = true; moved; ) {
            moved = false;
            for (GuiEventListener child : parentScreen.children()) {
                if (!(child instanceof AbstractWidget w)) continue;
                if (!w.visible || w instanceof EditBox || w.getWidth() > mid) continue;
                if (w.getY() >= barY + barH || w.getY() + w.getHeight() <= barY) continue;
                if (w.getX() < mid && w.getX() + w.getWidth() + 4 > left && w.getX() <= left + 24) {
                    left = w.getX() + w.getWidth() + 4;
                    moved = true;
                }
            }
        }

        for (GuiEventListener child : parentScreen.children()) {
            if (!(child instanceof AbstractWidget w)) continue;
            if (!w.visible || w instanceof EditBox || w.getWidth() > mid) continue;
            if (w.getY() >= barY + barH || w.getY() + w.getHeight() <= barY) continue;
            if (w.getX() >= mid && w.getX() - 4 < right) {
                right = w.getX() - 4;
            }
        }

        if (right - left < 80) {
            left = startX;
            right = screenWidth - 8;
        }
        return new int[]{left, right};
    }
}
