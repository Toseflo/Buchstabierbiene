package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.CustomWordsStore;
import de.tose.buchstabierbiene.LearnerProfileStore;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ModConfigScreen;
import de.tose.buchstabierbiene.NicknameStore;
import de.tose.buchstabierbiene.ServerContextScanner;
import de.tose.buchstabierbiene.core.ChatTextHelpers;
import de.tose.buchstabierbiene.core.ClozeTrainer;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.LearnerProfile;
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

import java.time.LocalDate;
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
    private static final int RULE_HINT_COLOR = 0xFF7DD3FC;
    private static final int RULE_HELP_BG = 0xEE18283B;
    private static final int RULE_HELP_HOVER_BG = 0xFF1E3A5F;
    private static final int RULE_HELP_HOVER_BORDER = 0xFFBAE6FD;
    private static final int PRAISE_BG = 0xF5143321;
    private static final int PRAISE_BORDER = 0xFF4ADE80;
    private static final int WARN_BG = 0xF52B2118;
    private static final int WARN_BORDER = 0xFFFDBA74;
    private static final int WARN_TEXT = 0xFFFED7AA;
    private static final int UNDERLINE_ACTIVE = 0xFFFDE047;
    private static final int UNDERLINE_OTHER = 0xBBF59E0B;

    private enum BannerHelpTopic {
        SPAM(
            "Wenn oft dasselbe oder viel auf einmal kommt, rutschen andere Nachrichten im Chat weg. "
                + "Einmal senden reicht — so lesen alle gern mit!"
        ),
        PATIENCE(
            "Ein „?“ direkt hinterher wirkt schnell wie Drängeln, dabei bauen oder tippen andere vielleicht noch. "
                + "Mit etwas Geduld antworten sie viel lieber!"
        ),
        FLOOD(
            "Viele Zeichen am Stück sind schwer zu lesen und machen das Chatfeld schnell voll. "
                + "Kurz geschrieben verstehen dich andere gleich viel besser!"
        ),
        INSULT(
            "Im Chat sieht man kein Lächeln — harte Wörter tun anderen oft schneller weh als gedacht. "
                + "Du entscheidest: ändern oder mit 2× Enter trotzdem senden."
        ),
        SWEAR(
            "Im Chat sieht man dein Gesicht nicht — manche Wörter klingen für andere strenger als gemeint. "
                + "Du entscheidest selbst: ändern oder einfach absenden."
        );

        final String explanation;

        BannerHelpTopic(String explanation) {
            this.explanation = explanation;
        }
    }

    private record MultiSpamHint(String message, BannerHelpTopic topic) {}

    private record PendingBannerCard(int minX, int anchorRight, int bannerY, BannerHelpTopic topic) {}

    private record ChipRect(int x, int y, int w, int h, SpellEngine.Issue issue, SpellEngine.Suggestion suggestion) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record RuleHelpRect(int x, int y, int w, int h, String ruleId, int colCenterX, int colTopY) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record UndoEntry(String prevText, int prevCursor, List<String> ignoredWordsToAdd, String rememberedWordToRemove) {}

    private static final class WordColumn {
        final SpellEngine.Issue issue;
        final int anchorX; // exact center X of the misspelled word in EditBox
        int x;
        int topY;
        final int w;
        final int h;
        final List<SpellEngine.Suggestion> suggestions;
        final String joinTag; // rule hint, "Zusammen!", "Getrennt!", or "Abschreiben"
        final boolean hasRuleHint;

        WordColumn(SpellEngine.Issue issue, int anchorX, int w, int h,
                   List<SpellEngine.Suggestion> suggestions, String joinTag, boolean hasRuleHint) {
            this.issue = issue;
            this.anchorX = anchorX;
            this.x = anchorX - w / 2;
            this.w = w;
            this.h = h;
            this.suggestions = suggestions;
            this.joinTag = joinTag;
            this.hasRuleHint = hasRuleHint;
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

    private String pendingInsultConfirmText = null;
    private long pendingInsultConfirmUntilMs = 0L;

    private int beeX, beeY, beeW, beeH;
    private int capsConvertBtnX, capsConvertBtnY, capsConvertBtnW, capsConvertBtnH;
    private int capsBtnX, capsBtnY, capsBtnW, capsBtnH;
    private int spamBtnX, spamBtnY, spamBtnW, spamBtnH;
    private int bannerHelpBtnX, bannerHelpBtnY, bannerHelpBtnW, bannerHelpBtnH;
    private BannerHelpTopic currentBannerHelpTopic = null;
    private BannerHelpTopic pinnedBannerHelpTopic = null;
    private String cachedCapsSrc = null;
    private String cachedCapsFixed = null;
    private String cachedFloodSrc = null;
    private String cachedFloodFixed = null;
    private final List<ChipRect> chips = new ArrayList<>();
    private final List<RuleHelpRect> ruleHelpRects = new ArrayList<>();
    private List<WordColumn> lastRenderedColumns = List.of();
    private boolean kbFocusActive = false;
    private int kbFocusedIssueStart = -1;
    private int kbFocusedSugIdx = 0;
    private int suppressNextCharCodepoint = -1;
    private long suppressNextCharUntilMs = 0L;
    private final Deque<UndoEntry> undoStack = new ArrayDeque<>();
    private static final int MAX_UNDO_ENTRIES = 8;
    private final Set<String> ignoredIssuesInCurrentMessage = new HashSet<>();
    private final Set<String> assistedWordsInCurrentMessage = new HashSet<>();
    private final Set<String> shownSuggestionsInCurrentMessage = new HashSet<>();
    private final Set<String> assistedBasicWordsInCurrentMessage = new HashSet<>();
    private final Set<String> assistedContextWordsInCurrentMessage = new HashSet<>();
    private final EnumMap<LearnerProfile.ErrorCategory, Integer> assistedCategoriesInCurrentMessage = new EnumMap<>(LearnerProfile.ErrorCategory.class);

    private record SentRecord(String normalizedBody, long timestampMs) {}
    private static final Deque<SentRecord> RECENT_SENT = new ArrayDeque<>();
    private static final Deque<String> RECENT_CLEAN_BODIES = new ArrayDeque<>();
    private static final int MAX_RECENT_CLEAN_BODIES = 5;
    private static volatile long lastOtherChatMs = 0L;
    private static final long REPEAT_SPAM_WINDOW_MS = 180_000L; // 3 min across intervening messages (e.g. "wo bleib...?", "???", "wo bleib...?")
    private static final long PATIENCE_WINDOW_MS = 90_000L;     // 90s patience window for "?" / "???" pings with no reply yet
    private static final long BURST_SPAM_WINDOW_MS = 10_000L;   // >= 3 messages sent within 10s
    private static final java.util.regex.Pattern QUESTION_PING_PATTERN = java.util.regex.Pattern.compile("^[?!.\\s]+$");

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
        BuchstabierbieneClient.syncLocalizedMinecraftTermsIfNeeded();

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
        Optional<FamilyFriendlyFilter.Warning> visibleWarn = cfg.safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF
            ? tracker.visibleWarning(text, input.getCursorPosition(), now)
            : Optional.empty();
        if (cfg.showUnderline && (!tracker.currentIssues().isEmpty() || visibleWarn.isPresent())) {
            drawUnderlines(graphics, text, active, visibleWarn);
        }

        int barH = 22;
        int barY = input.getY() - barH - 4;
        int screenWidth = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        int[] bounds = computeAvailableBounds(input.getX(), barY, barH, screenWidth);
        int barX = bounds[0];
        int maxBarRight = bounds[1];

        boolean celebrating = praiseText != null && now < praiseUntilMs;

        chips.clear();
        ruleHelpRects.clear();
        capsConvertBtnW = 0;
        capsBtnW = 0;
        spamBtnW = 0;
        bannerHelpBtnW = 0;
        currentBannerHelpTopic = null;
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

        // 3. Gentle Caps-Lock reminder (>= 8 letters, >= 75% uppercase) spoken by the bee on the right:
        // unified speech bubble "[ Alles GROẞ — Feststelltaste an?  [Klein machen] [Ausschalten?] ]▸ 🐝"
        if (visibleWarn.isEmpty() && ChatTextHelpers.isAccidentalCapsLock(text, ServerContextScanner.getOnlinePlayerNames())) {
            String fixedFull = getCachedCapsFixed(text, engine);
            if (!fixedFull.equals(text)) {
                pinnedBannerHelpTopic = null;
                String convertLabel = "Klein machen";
                String helpLabel = "Ausschalten?";
                int cw = font.width(convertLabel) + 10;
                int hw = font.width(helpLabel) + 10;
                String msg = "Alles GROẞ — Feststelltaste an?";
                int bubbleRight = (beeW > 0) ? (beeX - 5) : maxBarRight;
                int maxMsgW = Math.max(44, (bubbleRight - cursorX) - cw - hw - 26);
                String fitMsg = font.plainSubstrByWidth(msg, maxMsgW);
                int mw = font.width(fitMsg);
                int bubbleW = 7 + mw + 6 + cw + 4 + hw + 4;
                int bubbleX = Math.max(cursorX, bubbleRight - bubbleW);
                int py = barY + 1;

                HoneyUi.drawRoundedBox(graphics, bubbleX, py, bubbleW, 20, WARN_BG, WARN_BORDER);
                graphics.text(font, fitMsg, bubbleX + 7, py + 6, WARN_TEXT, false);
                drawSpeechTailRight(graphics, bubbleX + bubbleW, py + 8, WARN_BORDER);

                capsConvertBtnX = bubbleX + 7 + mw + 6;
                capsConvertBtnY = py + 2;
                capsConvertBtnW = cw;
                capsConvertBtnH = 16;
                boolean convertHover = mouseX >= capsConvertBtnX && mouseX <= capsConvertBtnX + capsConvertBtnW
                    && mouseY >= capsConvertBtnY && mouseY <= capsConvertBtnY + capsConvertBtnH;
                HoneyUi.drawRoundedBox(graphics, capsConvertBtnX, capsConvertBtnY, capsConvertBtnW, capsConvertBtnH,
                    convertHover ? CHIP_HOVER : CHIP_TOP_BG, convertHover ? TEXT_CHANGED : BAR_BORDER);
                graphics.text(font, convertLabel, capsConvertBtnX + 5, capsConvertBtnY + 4, TEXT_CHANGED, false);

                capsBtnX = capsConvertBtnX + capsConvertBtnW + 4;
                capsBtnY = py + 2;
                capsBtnW = hw;
                capsBtnH = 16;
                boolean capsHover = mouseX >= capsBtnX && mouseX <= capsBtnX + capsBtnW
                    && mouseY >= capsBtnY && mouseY <= capsBtnY + capsBtnH;
                HoneyUi.drawRoundedBox(graphics, capsBtnX, capsBtnY, capsBtnW, capsBtnH,
                    capsHover ? CHIP_HOVER : CHIP_BG, capsHover ? TEXT_CHANGED : CHIP_SUB_BORDER);
                graphics.text(font, helpLabel, capsBtnX + 5, capsBtnY + 4, TEXT_NORMAL, false);

                if (convertHover) {
                    int bodyStart = Math.max(0, TextTokenizer.extractChatBodyStart(text));
                    String preview = bodyStart < fixedFull.length() ? fixedFull.substring(bodyStart).trim() : fixedFull;
                    drawActionPreviewTooltip(graphics, font, cursorX, bubbleRight, py, preview);
                } else if (beeHovered) {
                    drawBeeTooltip(graphics, font, screenWidth, barY);
                }
                lastRenderedColumns = List.of();
                kbFocusActive = false;
                return;
            }
        }

        // 3b. Gentle character-flood / spam reminder ("aaaaaaaaaaaaahhhhhhhhhhh" -> "[Kürzen] [?]" with cached hover preview!)
        if (visibleWarn.isEmpty() && ChatTextHelpers.isCharacterFlood(text)) {
            String fixedFull = getCachedFloodFixed(text, engine);
            if (!fixedFull.equals(text)) {
                String btnLabel = "Kürzen";
                int bw = font.width(btnLabel) + 10;
                int helpW = 14;
                String msg = "Ganz schön viele Zeichen am Stück!";
                int bubbleRight = (beeW > 0) ? (beeX - 5) : maxBarRight;
                int maxMsgW = Math.max(44, (bubbleRight - cursorX) - bw - helpW - 26);
                String fitMsg = font.plainSubstrByWidth(msg, maxMsgW);
                int mw = font.width(fitMsg);
                int bubbleW = 7 + mw + 6 + bw + 4 + helpW + 4;
                int bubbleX = Math.max(cursorX, bubbleRight - bubbleW);
                int py = barY + 1;

                HoneyUi.drawRoundedBox(graphics, bubbleX, py, bubbleW, 20, WARN_BG, WARN_BORDER);
                graphics.text(font, fitMsg, bubbleX + 7, py + 6, WARN_TEXT, false);
                drawSpeechTailRight(graphics, bubbleX + bubbleW, py + 8, WARN_BORDER);

                spamBtnX = bubbleX + 7 + mw + 6;
                spamBtnY = py + 2;
                spamBtnW = bw;
                spamBtnH = 16;
                boolean spamHover = mouseX >= spamBtnX && mouseX <= spamBtnX + spamBtnW
                    && mouseY >= spamBtnY && mouseY <= spamBtnY + spamBtnH;
                HoneyUi.drawRoundedBox(graphics, spamBtnX, spamBtnY, spamBtnW, spamBtnH,
                    spamHover ? CHIP_HOVER : CHIP_TOP_BG, spamHover ? TEXT_CHANGED : BAR_BORDER);
                graphics.text(font, btnLabel, spamBtnX + 5, spamBtnY + 4, TEXT_CHANGED, false);

                bannerHelpBtnX = spamBtnX + spamBtnW + 4;
                bannerHelpBtnY = py + 2;
                bannerHelpBtnW = helpW;
                bannerHelpBtnH = 16;
                currentBannerHelpTopic = BannerHelpTopic.FLOOD;
                if (pinnedBannerHelpTopic != null && pinnedBannerHelpTopic != BannerHelpTopic.FLOOD) {
                    pinnedBannerHelpTopic = null;
                }
                boolean helpHover = drawBannerHelpButton(graphics, font, bannerHelpBtnX, bannerHelpBtnY, bannerHelpBtnW, bannerHelpBtnH,
                    mouseX, mouseY, pinnedBannerHelpTopic == BannerHelpTopic.FLOOD);

                if (spamHover) {
                    int bodyStart = Math.max(0, TextTokenizer.extractChatBodyStart(text));
                    String preview = bodyStart < fixedFull.length() ? fixedFull.substring(bodyStart).trim() : fixedFull;
                    drawActionPreviewTooltip(graphics, font, cursorX, bubbleRight, py, preview);
                } else if (helpHover || pinnedBannerHelpTopic == BannerHelpTopic.FLOOD) {
                    drawBannerHelpCard(graphics, font, cursorX, bubbleRight, py, BannerHelpTopic.FLOOD.explanation, screenWidth);
                } else if (beeHovered) {
                    drawBeeTooltip(graphics, font, screenWidth, barY);
                }
                lastRenderedColumns = List.of();
                kbFocusActive = false;
                return;
            }
        }

        // 3c. Gentle multi-message spam & patience reminder (repeated message within 3 min, impatient "?", or >= 3 rapid sends in 10s)
        MultiSpamHint multiSpamHint = visibleWarn.isEmpty() ? detectMultiMessageSpamHint(text, now) : null;
        if (multiSpamHint != null) {
            int helpW = 14;
            int bubbleRight = (beeW > 0) ? (beeX - 5) : maxBarRight;
            String fitMsg = font.plainSubstrByWidth(multiSpamHint.message(), Math.max(44, (bubbleRight - cursorX) - helpW - 22));
            int mw = font.width(fitMsg);
            int bubbleW = 7 + mw + 6 + helpW + 4;
            int bubbleX = Math.max(cursorX, bubbleRight - bubbleW);
            int py = barY + 1;
            HoneyUi.drawRoundedBox(graphics, bubbleX, py, bubbleW, 20, WARN_BG, WARN_BORDER);
            graphics.text(font, fitMsg, bubbleX + 7, py + 6, WARN_TEXT, false);
            drawSpeechTailRight(graphics, bubbleX + bubbleW, py + 8, WARN_BORDER);

            bannerHelpBtnX = bubbleX + 7 + mw + 6;
            bannerHelpBtnY = py + 2;
            bannerHelpBtnW = helpW;
            bannerHelpBtnH = 16;
            currentBannerHelpTopic = multiSpamHint.topic();
            if (pinnedBannerHelpTopic != null && pinnedBannerHelpTopic != multiSpamHint.topic()) {
                pinnedBannerHelpTopic = null;
            }
            boolean helpHover = drawBannerHelpButton(graphics, font, bannerHelpBtnX, bannerHelpBtnY, bannerHelpBtnW, bannerHelpBtnH,
                mouseX, mouseY, pinnedBannerHelpTopic == multiSpamHint.topic());

            if (helpHover || pinnedBannerHelpTopic == multiSpamHint.topic()) {
                drawBannerHelpCard(graphics, font, cursorX, bubbleRight, py, multiSpamHint.topic().explanation, screenWidth);
            } else if (beeHovered) {
                drawBeeTooltip(graphics, font, screenWidth, barY);
            }
            lastRenderedColumns = List.of();
            kbFocusActive = false;
            return;
        }

        // 4. Dynamic per-word vertical suggestion columns directly above each misspelled word!
        boolean ctrlPeek = !cfg.selfTypeMode && BeeShortcutKeys.isControlPeekHeld();
        List<WordColumn> columns = buildWordColumns(text, font, cfg.selfTypeMode, ctrlPeek, cursorX, maxBarRight);

        // 5. Speech bubble right next to the bee (as if the bee is saying it!):
        // Friendly-language reminder takes priority over praise, while keeping spelling columns visible on the left!
        if (pendingInsultConfirmText != null && (!text.equals(pendingInsultConfirmText) || now >= pendingInsultConfirmUntilMs)) {
            pendingInsultConfirmText = null;
        }
        boolean awaitingInsultConfirm = pendingInsultConfirmText != null;
        int colsRightEdge = columns.isEmpty() ? cursorX - 8 : columns.get(columns.size() - 1).x + columns.get(columns.size() - 1).w;
        boolean hasFriendlyWarn = visibleWarn.isPresent() || awaitingInsultConfirm;
        PendingBannerCard pendingBannerCard = null;
        if (!hasFriendlyWarn) {
            pinnedBannerHelpTopic = null;
        }
        if (hasFriendlyWarn || celebrating) {
            int bubbleRight = (beeW > 0) ? (beeX - 5) : maxBarRight;
            int freeSpace = bubbleRight - colsRightEdge - 8;
            String bubbleMsg = awaitingInsultConfirm
                ? "Wirklich so senden? Das könnte verletzen — nochmal Enter sendet trotzdem."
                : (visibleWarn.isPresent() ? visibleWarn.get().message() : praiseText);
            int bBg = hasFriendlyWarn ? WARN_BG : PRAISE_BG;
            int bBorder = awaitingInsultConfirm ? 0xFFFB923C : (hasFriendlyWarn ? WARN_BORDER : PRAISE_BORDER);
            int bText = awaitingInsultConfirm ? 0xFFFEF08A : (hasFriendlyWarn ? WARN_TEXT : 0xFFBBF7D0);

            // Always show friendly warning (even if space is tight, place above columns if needed); praise only if free space fits
            if (freeSpace >= 55 || hasFriendlyWarn) {
                int helpW = hasFriendlyWarn ? 14 : 0;
                int extraPad = hasFriendlyWarn ? (helpW + 10) : 0;
                int maxTextW = Math.max(40, (freeSpace >= 55 ? freeSpace : availableW) - 14 - extraPad);
                String fitMsg = font.plainSubstrByWidth(bubbleMsg, maxTextW);
                int mw = font.width(fitMsg);
                int pw = hasFriendlyWarn ? (7 + mw + 6 + helpW + 4) : (mw + 14);
                int px = Math.max(cursorX, bubbleRight - pw);
                int py = (freeSpace >= 55) ? (barY + 1) : Math.max(4, barY - 22);
                HoneyUi.drawRoundedBox(graphics, px, py, pw, 20, bBg, bBorder);
                graphics.text(font, fitMsg, px + 7, py + 6, bText, false);
                if (beeW > 0 && freeSpace >= 55) {
                    drawSpeechTailRight(graphics, px + pw, py + 8, bBorder);
                }
                if (hasFriendlyWarn) {
                    BannerHelpTopic warnTopic = (awaitingInsultConfirm
                        || (visibleWarn.isPresent() && visibleWarn.get().category() == FamilyFriendlyFilter.Category.INSULT))
                        ? BannerHelpTopic.INSULT
                        : BannerHelpTopic.SWEAR;
                    bannerHelpBtnX = px + 7 + mw + 6;
                    bannerHelpBtnY = py + 2;
                    bannerHelpBtnW = helpW;
                    bannerHelpBtnH = 16;
                    currentBannerHelpTopic = warnTopic;
                    if (pinnedBannerHelpTopic != null && pinnedBannerHelpTopic != warnTopic) {
                        pinnedBannerHelpTopic = null;
                    }
                    boolean helpHover = drawBannerHelpButton(graphics, font, bannerHelpBtnX, bannerHelpBtnY, bannerHelpBtnW, bannerHelpBtnH,
                        mouseX, mouseY, pinnedBannerHelpTopic == warnTopic);
                    if (helpHover || pinnedBannerHelpTopic == warnTopic) {
                        pendingBannerCard = new PendingBannerCard(cursorX, px + pw, py, warnTopic);
                    }
                }
            }
        }

        if (columns.isEmpty()) {
            lastRenderedColumns = List.of();
            kbFocusActive = false;
            if (pendingBannerCard != null) {
                drawBannerHelpCard(graphics, font, pendingBannerCard.minX(), pendingBannerCard.anchorRight(),
                    pendingBannerCard.bannerY(), pendingBannerCard.topic().explanation, screenWidth);
            } else if (beeHovered) {
                drawBeeTooltip(graphics, font, screenWidth, barY);
            }
            return;
        }
        lastRenderedColumns = columns;
        int focusedColIdx = kbFocusActive ? findFocusedColumnIndex(columns) : -1;
        if (kbFocusActive && focusedColIdx < 0) {
            kbFocusActive = false;
        }
        int peekColIdx = (!kbFocusActive && ctrlPeek) ? findCursorClosestColumnIndex(columns) : -1;

        int bottomAnchorY = input.getY() - 5; // 5px above EditBox leaves room for the golden pointer triangle!
        int minColTopY = barY;
        RuleHelpRect hoveredRuleHelp = null;
        WordColumn focusedColRef = null;

        for (int colIdx = 0; colIdx < columns.size(); colIdx++) {
            WordColumn col = columns.get(colIdx);
            boolean isFocusedCol = (colIdx == focusedColIdx);
            boolean isPeekCol = (colIdx == peekColIdx);
            if (isFocusedCol) focusedColRef = col;
            int colTopY = Math.max(4, bottomAnchorY - col.h);
            col.topY = colTopY;
            minColTopY = Math.min(minColTopY, colTopY);
            int colBottomY = colTopY + col.h;

            // Column container box
            int boxBorder = cfg.selfTypeMode ? COPY_CARD_BORDER
                : ((isFocusedCol || isPeekCol) ? TEXT_CHANGED : BAR_BORDER);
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
            // Calm Live-Peek: zero numbers during everyday typing! Only show 1/2/3 on the single active column while
            // holding Ctrl or inside explicit keyboard-focus mode.
            boolean showNumbers = !cfg.selfTypeMode && (isFocusedCol || isPeekCol);
            int clampedKbSug = isFocusedCol ? Math.max(0, Math.min(kbFocusedSugIdx, col.suggestions.size() - 1)) : -1;

            for (int i = 0; i < col.suggestions.size(); i++) {
                SpellEngine.Suggestion sug = col.suggestions.get(i);
                int cy = rowY - rowH;
                int cx = col.x + 3;
                int cw = col.w - 6;

                boolean isPrimary = (i == 0);
                boolean kbSelected = isFocusedCol && (i == clampedKbSug);
                boolean hovered = !cfg.selfTypeMode && mouseX >= cx && mouseX <= cx + cw && mouseY >= cy && mouseY <= cy + rowH;
                int bg = (hovered || kbSelected) ? CHIP_HOVER : (isPrimary ? CHIP_TOP_BG : CHIP_BG);
                int border = cfg.selfTypeMode ? COPY_CARD_BORDER
                    : ((hovered || kbSelected) ? TEXT_CHANGED : (isPrimary ? CHIP_BORDER : CHIP_SUB_BORDER));
                HoneyUi.drawRoundedBox(graphics, cx, cy, cw, rowH, bg, border);

                int contentLeft = cx;
                int contentW = cw;
                if (showNumbers) {
                    String badge = kbSelected ? ("▸" + (i + 1)) : Integer.toString(i + 1);
                    int badgeColor = (kbSelected || hovered) ? TEXT_CHANGED : 0xFFD6B982;
                    graphics.text(font, badge, cx + 3, cy + 4, badgeColor, false);
                    int badgeW = font.width(badge) + 4;
                    contentLeft = cx + badgeW;
                    contentW = Math.max(10, cw - badgeW - 2);
                }

                // Center diff-highlighted word inside the chip
                int wordW = font.width(sug.word());
                int tx = contentLeft + (contentW - wordW) / 2;
                int ty = cy + 4;
                for (WordDiff.Segment seg : sug.diff()) {
                    int color = seg.changed() ? TEXT_CHANGED : TEXT_NORMAL;
                    graphics.text(font, seg.text(), tx, ty, color, false);
                    tx += font.width(seg.text());
                }

                chips.add(new ChipRect(cx, cy, cw, rowH, col.issue, sug));
                shownSuggestionsInCurrentMessage.add(sug.word().toLowerCase(Locale.GERMAN));
                rowY = cy - 2;
            }

            // Optional tiny top header inside the column (sky-blue confusion-pair hint + [?], or "Zusammen!" / "Getrennt!" / "Abschreiben")
            if (col.joinTag != null && !col.joinTag.isEmpty()) {
                if (col.hasRuleHint) {
                    int hintW = font.width(col.joinTag);
                    int totalHeaderW = hintW + 3 + 11;
                    int hx = col.x + (col.w - totalHeaderW) / 2;
                    graphics.text(font, col.joinTag, hx, colTopY + 4, RULE_HINT_COLOR, false);

                    int qx = hx + hintW + 3;
                    int qy = colTopY + 2;
                    boolean qHover = mouseX >= qx && mouseX <= qx + 11 && mouseY >= qy && mouseY <= qy + 11;
                    HoneyUi.drawRoundedBox(graphics, qx, qy, 11, 11,
                        qHover ? RULE_HELP_HOVER_BG : RULE_HELP_BG,
                        qHover ? RULE_HELP_HOVER_BORDER : RULE_HINT_COLOR);
                    graphics.text(font, "?", qx + 3, qy + 2, qHover ? 0xFFFFFFFF : RULE_HINT_COLOR, false);

                    RuleHelpRect rect = new RuleHelpRect(qx, qy, 11, 11, col.issue.ruleId(), col.x + col.w / 2, colTopY);
                    ruleHelpRects.add(rect);
                    if (qHover) {
                        hoveredRuleHelp = rect;
                    }
                } else {
                    int lw = font.width(col.joinTag);
                    graphics.text(font, col.joinTag, col.x + (col.w - lw) / 2, colTopY + 3, TIP_COLOR, false);
                }
            }
        }

        // Tiny 1-line focus-mode legend cleanly above the focused column (only visible while actively in keyboard-focus mode!)
        if (kbFocusActive && focusedColRef != null && hoveredRuleHelp == null) {
            boolean canRemember = cfg.quickRememberInChat && engine.canQuickRememberIssue(focusedColRef.issue);
            String hint = canRemember
                ? "↑↓ / 1–3 · Enter · Entf · Strg++ Merken · Esc"
                : "↑↓ / 1–3 · Enter · Entf · Esc";
            String fitHint = font.plainSubstrByWidth(hint, Math.max(80, screenWidth - 18));
            int hw = font.width(fitHint) + 10;
            int hx = Math.max(4, Math.min(focusedColRef.x + (focusedColRef.w - hw) / 2, screenWidth - hw - 4));
            int hy = Math.max(2, focusedColRef.topY - 17);
            HoneyUi.drawRoundedBox(graphics, hx, hy, hw, 14, BAR_BG, BAR_BORDER);
            graphics.text(font, fitHint, hx + 5, hy + 3, 0xFFE2D3B8, false);
        }

        // Calm inline self-type nudge placed cleanly ABOVE the tallest suggestion column (never covers the word!)
        if (cfg.selfTypeMode && selfTypeNudge != null && now < selfTypeNudgeUntilMs) {
            int nw = font.width(selfTypeNudge) + 12;
            int nx = Math.min(cursorX, screenWidth - nw - 6);
            int ny = Math.max(4, minColTopY - 21);
            HoneyUi.drawRoundedBox(graphics, nx, ny, nw, 17, BAR_BG, TIP_COLOR);
            graphics.text(font, selfTypeNudge, nx + 6, ny + 5, TIP_COLOR, false);
        }

        // Draw floating hover/help cards LAST so they always render cleanly above any suggestion columns!
        if (hoveredRuleHelp != null) {
            drawRuleHelpCard(graphics, font, hoveredRuleHelp, screenWidth, cfg.swissGerman);
        } else if (pendingBannerCard != null) {
            drawBannerHelpCard(graphics, font, pendingBannerCard.minX(), pendingBannerCard.anchorRight(),
                pendingBannerCard.bannerY(), pendingBannerCard.topic().explanation, screenWidth);
        } else if (beeHovered) {
            drawBeeTooltip(graphics, font, screenWidth, barY);
        }
    }

    private void drawSpeechTailRight(GuiGraphicsExtractor graphics, int tailX, int tailY, int color) {
        if (beeW > 0) {
            graphics.fill(tailX, tailY, tailX + 1, tailY + 5, color);
            graphics.fill(tailX + 1, tailY + 1, tailX + 2, tailY + 4, color);
            graphics.fill(tailX + 2, tailY + 2, tailX + 3, tailY + 3, color);
        }
    }

    private void drawActionPreviewTooltip(GuiGraphicsExtractor graphics, Font font, int minX, int maxRight, int bubbleY, String previewBody) {
        if (previewBody == null || previewBody.isBlank()) return;
        String label = "Vorschau: ";
        int labelW = font.width(label);
        int maxBodyW = Math.max(40, (maxRight - minX) - labelW - 22);
        String shown = previewBody;
        if (font.width(shown) > maxBodyW) {
            shown = font.plainSubstrByWidth(shown, Math.max(20, maxBodyW - font.width("…"))) + "…";
        }
        String quoted = "„" + shown + "“";
        int totalW = 12 + labelW + font.width(quoted);
        int tx = Math.max(minX, maxRight - totalW);
        int ty = Math.max(2, bubbleY - 20);
        HoneyUi.drawRoundedBox(graphics, tx, ty, totalW, 17, BAR_BG, BAR_BORDER);
        graphics.text(font, label, tx + 6, ty + 5, TEXT_CHANGED, false);
        graphics.text(font, quoted, tx + 6 + labelW, ty + 5, TEXT_NORMAL, false);
    }

    private boolean drawBannerHelpButton(GuiGraphicsExtractor graphics, Font font,
                                         int x, int y, int w, int h, int mouseX, int mouseY, boolean active) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        int bg = (hover || active) ? CHIP_HOVER : CHIP_BG;
        int border = (hover || active) ? TEXT_CHANGED : WARN_BORDER;
        HoneyUi.drawRoundedBox(graphics, x, y, w, h, bg, border);
        graphics.text(font, "?", x + (w - font.width("?")) / 2, y + 4, (hover || active) ? TEXT_CHANGED : WARN_TEXT, false);
        return hover;
    }

    private void drawBannerHelpCard(GuiGraphicsExtractor graphics, Font font,
                                    int minX, int anchorRight, int bannerY, String explanation, int screenWidth) {
        int maxCardW = Math.min(256, Math.max(150, screenWidth - 16));
        List<String> lines = wrapLines(font, explanation, maxCardW - 14);
        if (lines.isEmpty()) return;
        int textW = 0;
        for (String line : lines) {
            textW = Math.max(textW, font.width(line));
        }
        int cardW = Math.min(maxCardW, textW + 14);
        int cardH = 10 + lines.size() * 10;
        int cardX = Math.max(4, Math.min(anchorRight - cardW, screenWidth - cardW - 4));
        if (cardX < minX && minX + cardW <= screenWidth - 4) {
            cardX = minX;
        }
        int cardY = Math.max(4, bannerY - cardH - 4);
        HoneyUi.drawRoundedBox(graphics, cardX, cardY, cardW, cardH, BAR_BG, WARN_BORDER);
        for (int i = 0; i < lines.size(); i++) {
            graphics.text(font, lines.get(i), cardX + 7, cardY + 5 + i * 10, TEXT_NORMAL, false);
        }
    }

    private void drawRuleHelpCard(GuiGraphicsExtractor graphics, Font font,
                                  RuleHelpRect rect, int screenWidth, boolean swissGerman) {
        String tip = ClozeTrainer.findRule(rect.ruleId())
            .map(ClozeTrainer.RuleInfo::tip)
            .orElse("Tippe zum Üben im Bienen-Heft.");
        if (swissGerman) {
            tip = tip.replace("ß", "ss").replace("ẞ", "SS");
        }
        String cta = "Klick: Regel im Bienen-Heft üben";
        int maxCardW = Math.min(256, Math.max(160, screenWidth - 16));
        List<String> tipLines = wrapLines(font, tip, maxCardW - 14);
        int contentW = font.width(cta);
        for (String line : tipLines) {
            contentW = Math.max(contentW, font.width(line));
        }
        int cardW = Math.min(maxCardW, contentW + 14);
        int cardH = 11 + tipLines.size() * 10 + 11;
        int cardX = Math.max(4, Math.min(rect.colCenterX() - cardW / 2, screenWidth - cardW - 4));
        int cardY = Math.max(4, rect.colTopY() - cardH - 4);

        HoneyUi.drawRoundedBox(graphics, cardX, cardY, cardW, cardH, BAR_BG, RULE_HINT_COLOR);
        int ty = cardY + 5;
        for (String line : tipLines) {
            graphics.text(font, line, cardX + 7, ty, TEXT_NORMAL, false);
            ty += 10;
        }
        graphics.text(font, font.plainSubstrByWidth(cta, cardW - 14), cardX + 7, ty + 2, RULE_HINT_COLOR, false);
    }

    private static List<String> wrapLines(Font font, String text, int maxWidth) {
        if (text == null || text.isBlank()) return List.of();
        int limit = Math.max(40, maxWidth);
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            if (word.isEmpty()) continue;
            if (cur.isEmpty()) {
                cur.append(word);
            } else if (font.width(cur + " " + word) <= limit) {
                cur.append(' ').append(word);
            } else {
                lines.add(cur.toString());
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (!cur.isEmpty()) {
            lines.add(cur.toString());
        }
        return lines;
    }

    private void drawBeeTooltip(GuiGraphicsExtractor graphics, Font font, int screenWidth, int barY) {
        int maxW = Math.max(80, screenWidth - 18);
        String line1 = font.plainSubstrByWidth("Links: Heft · Mitte: Wörter · Rechts: Optionen", maxW);
        String line2 = font.plainSubstrByWidth("Tastatur: Strg+Tab / Strg+Leer (Fix) · Strg+Z (Zurück)", maxW);
        int tw = Math.max(font.width(line1), font.width(line2)) + 10;
        int th = 27;
        int tipX = Math.max(4, Math.min(beeX + beeW - tw, screenWidth - tw - 4));
        int tipY = Math.max(2, barY - th - 4);
        HoneyUi.drawRoundedBox(graphics, tipX, tipY, tw, th, BAR_BG, BAR_BORDER);
        graphics.text(font, line1, tipX + 5, tipY + 5, TEXT_CHANGED, false);
        graphics.text(font, line2, tipX + 5, tipY + 15, 0xFFE2D3B8, false);
    }

    /**
     * Builds up to 3 per-word vertical columns anchored directly above their misspelled words,
     * then dynamically resolves horizontal overlaps while keeping columns within [minX, maxRight].
     */
    private List<WordColumn> buildWordColumns(String text, Font font, boolean selfTypeMode, boolean ctrlPeek, int minX, int maxRight) {
        EditBoxAccessor acc = (EditBoxAccessor) input;
        int displayPos = acc.buchstabierbiene$displayPos();
        int textX = acc.buchstabierbiene$textX();
        if (displayPos < 0 || displayPos > text.length()) return List.of();
        String visible = text.substring(displayPos);

        long now = System.currentTimeMillis();
        List<WordColumn> cols = new ArrayList<>();
        SpellEngine.Issue peekIssue = (!kbFocusActive && ctrlPeek) ? pickActiveIssue() : null;
        for (SpellEngine.Issue issue : tracker.currentIssues()) {
            if (issue.suggestions().isEmpty()) continue;
            if (isIssueIgnored(issue)) continue;
            boolean isPinnedFocus = kbFocusActive && issue.start() == kbFocusedIssueStart;
            if (!isPinnedFocus && isActivelyTypingIssue(issue, text, now)) continue;
            if (issue.end() <= displayPos) continue;

            int visStart = Math.max(0, issue.start() - displayPos);
            int visEnd = Math.min(visible.length(), issue.end() - displayPos);
            if (visEnd <= visStart) continue;

            int x1 = textX + font.width(visible.substring(0, visStart));
            int x2 = textX + font.width(visible.substring(0, visEnd));
            int anchorX = (x1 + x2) / 2;

            List<SpellEngine.Suggestion> sugs = issue.suggestions();
            boolean hasRuleHint = issue.ruleId() != null && !issue.ruleId().isBlank()
                && issue.ruleHint() != null && !issue.ruleHint().isBlank();
            String tag = null;
            if (hasRuleHint) tag = issue.ruleHint();
            else if (issue.joinedCompound()) tag = "Zusammen!";
            else if (sugs.get(0).word().contains(" ") && !issue.typed().contains(" ")) tag = "Getrennt!";
            else if (selfTypeMode) tag = "Abschreiben";

            int maxTextW = tag != null ? (font.width(tag) + (hasRuleHint ? 14 : 0)) : 0;
            boolean needsBadgePad = !selfTypeMode && (isPinnedFocus || (peekIssue != null && issue.start() == peekIssue.start()));
            int numPad = needsBadgePad ? (isPinnedFocus ? 16 : 11) : 0;
            for (SpellEngine.Suggestion s : sugs) {
                maxTextW = Math.max(maxTextW, font.width(s.word()) + numPad);
            }
            int colW = Math.max(38, maxTextW + 16);
            int headerH = (tag != null) ? (hasRuleHint ? 13 : 11) : 0;
            int colH = 6 + headerH + sugs.size() * 15 + Math.max(0, sugs.size() - 1) * 2;

            cols.add(new WordColumn(issue, anchorX, colW, colH, sugs, tag, hasRuleHint));
        }

        if (cols.isEmpty()) return cols;

        int gap = 5;

        // 1. Placement-aware selection when > 3 misspelled words are visible:
        // Pin keyboard-focused column first (if active), then pick cursor-closest + up to 2 well-spaced companions.
        if (cols.size() > 3) {
            int cursor = input.getCursorPosition();
            List<WordColumn> remaining = new ArrayList<>(cols);
            List<WordColumn> selected = new ArrayList<>(3);

            if (kbFocusActive) {
                for (int i = 0; i < remaining.size(); i++) {
                    if (remaining.get(i).issue.start() == kbFocusedIssueStart) {
                        selected.add(remaining.remove(i));
                        break;
                    }
                }
            }
            if (selected.isEmpty() && !remaining.isEmpty()) {
                remaining.sort(Comparator.comparingInt(c -> cursorDistance(cursor, c.issue)));
                selected.add(remaining.remove(0));
            }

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
                if (kbFocusActive && cols.get(0).issue.start() == kbFocusedIssueStart) {
                    cols.remove(cols.size() - 1);
                } else {
                    cols.remove(0);
                }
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
        kbFocusActive = false;

        if (button == InputConstants.MOUSE_BUTTON_LEFT && bannerHelpBtnW > 0
            && mouseX >= bannerHelpBtnX && mouseX <= bannerHelpBtnX + bannerHelpBtnW
            && mouseY >= bannerHelpBtnY && mouseY <= bannerHelpBtnY + bannerHelpBtnH) {
            pinnedBannerHelpTopic = (pinnedBannerHelpTopic == currentBannerHelpTopic) ? null : currentBannerHelpTopic;
            return true;
        }
        pinnedBannerHelpTopic = null;

        if (button == InputConstants.MOUSE_BUTTON_LEFT && capsConvertBtnW > 0
            && mouseX >= capsConvertBtnX && mouseX <= capsConvertBtnX + capsConvertBtnW
            && mouseY >= capsConvertBtnY && mouseY <= capsConvertBtnY + capsConvertBtnH) {
            fixCapsLockInInput();
            return true;
        }

        if (button == InputConstants.MOUSE_BUTTON_LEFT && capsBtnW > 0
            && mouseX >= capsBtnX && mouseX <= capsBtnX + capsBtnW
            && mouseY >= capsBtnY && mouseY <= capsBtnY + capsBtnH) {
            Minecraft.getInstance().gui.setScreen(new CapsLockHelpScreen(parentScreen, this::fixCapsLockInInput));
            return true;
        }

        if (button == InputConstants.MOUSE_BUTTON_LEFT && spamBtnW > 0
            && mouseX >= spamBtnX && mouseX <= spamBtnX + spamBtnW
            && mouseY >= spamBtnY && mouseY <= spamBtnY + spamBtnH) {
            fixFloodInInput();
            return true;
        }

        if (beeW > 0 && mouseX >= beeX && mouseX <= beeX + beeW && mouseY >= beeY && mouseY <= beeY + beeH) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                Minecraft.getInstance().gui.setScreen(new BienenHeftScreen(parentScreen));
                return true;
            } else if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                Minecraft.getInstance().gui.setScreen(new ModConfigScreen(parentScreen));
                return true;
            } else if (button == InputConstants.MOUSE_BUTTON_MIDDLE) {
                Minecraft.getInstance().gui.setScreen(new WordListScreen(parentScreen));
                return true;
            }
        }

        // Opt-in Pro Quick-Remember via right-click on a suggestion column (default OFF for children!)
        if (button == InputConstants.MOUSE_BUTTON_RIGHT && ModConfig.get().quickRememberInChat && !ModConfig.get().selfTypeMode) {
            for (WordColumn col : lastRenderedColumns) {
                if (mouseX >= col.x && mouseX <= col.x + col.w && mouseY >= col.topY && mouseY <= col.topY + col.h) {
                    tryQuickRememberIssue(col.issue);
                    return true;
                }
            }
        }

        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;

        for (RuleHelpRect rh : ruleHelpRects) {
            if (rh.contains(mouseX, mouseY)) {
                Minecraft.getInstance().gui.setScreen(new BienenHeftScreen(parentScreen, rh.ruleId()));
                return true;
            }
        }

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

    /**
     * Swallows the follow-up GLFW {@code charTyped} callback right after focus-mode consumes a plain
     * {@code 1 / 2 / 3} digit key so no stray digit is ever inserted into the chat EditBox.
     */
    public boolean charTyped(int codepoint) {
        if (suppressNextCharCodepoint >= 0 && codepoint == suppressNextCharCodepoint
                && System.currentTimeMillis() <= suppressNextCharUntilMs) {
            suppressNextCharCodepoint = -1;
            return true;
        }
        return false;
    }

    public boolean keyPressed(int keyCode, int modifiers) {
        ModConfig cfg = ModConfig.get();
        if (!cfg.enabled) return false;
        String text = input.getValue();

        // 1. Local 1-step Undo (Ctrl+Z / macOS Cmd+Z) — restores text, cursor, and undoes Quick-Remember!
        if (!cfg.selfTypeMode && BeeShortcutKeys.isUndoKey(keyCode, modifiers) && !undoStack.isEmpty()) {
            performUndo();
            return true;
        }

        // 2. Opt-in Quick-Remember (Ctrl + +) — default OFF for kids, strictly guarded by canQuickRememberIssue!
        if (!cfg.selfTypeMode && cfg.quickRememberInChat && BeeShortcutKeys.isQuickRememberKey(keyCode, modifiers)) {
            SpellEngine.Issue target = pickKeyboardTargetIssue(text);
            if (target != null) {
                tryQuickRememberIssue(target);
                return true;
            }
            return false;
        }

        // 3. Primary surgical Quick-Fix: Ctrl+Tab (universal) / Ctrl+Space / Ctrl+.
        // Bare Tab stays 100% Minecraft's own; Ctrl+Enter is intentionally NEVER bound!
        if (BeeShortcutKeys.isQuickFixKey(keyCode, modifiers)) {
            boolean alwaysConsume = (keyCode == InputConstants.KEY_TAB);
            if (cfg.selfTypeMode) {
                if (!lastRenderedColumns.isEmpty() || capsConvertBtnW > 0 || spamBtnW > 0) {
                    this.selfTypeNudge = "Tippe es selbst ab — du schaffst das!";
                    this.selfTypeNudgeUntilMs = System.currentTimeMillis() + 2400L;
                    return true;
                }
                return alwaysConsume;
            }
            return handleQuickFixShortcut(text, alwaysConsume);
        }

        // 4. Explicit Power-User Batch Fix: Ctrl+Shift+Tab / Ctrl+Shift+Space
        if (BeeShortcutKeys.isBatchFixKey(keyCode, modifiers)) {
            boolean alwaysConsume = (keyCode == InputConstants.KEY_TAB);
            if (cfg.selfTypeMode) {
                if (!lastRenderedColumns.isEmpty()) {
                    this.selfTypeNudge = "Tippe es selbst ab — du schaffst das!";
                    this.selfTypeNudgeUntilMs = System.currentTimeMillis() + 2400L;
                    return true;
                }
                return alwaysConsume;
            }
            return handleBatchFixShortcut(text, alwaysConsume);
        }

        // 5. Direct suggestion pick anywhere in the sentence: Ctrl+1 / Ctrl+2 / Ctrl+3
        if (!cfg.selfTypeMode) {
            int ctrlNum = BeeShortcutKeys.ctrlNumberIndex(keyCode, modifiers);
            if (ctrlNum >= 0) {
                SpellEngine.Issue target = pickKeyboardTargetIssue(text);
                if (target != null && ctrlNum < target.suggestions().size()) {
                    kbFocusActive = false;
                    applySuggestion(target, target.suggestions().get(ctrlNum));
                    return true;
                }
                return false;
            }
        }

        // 6. Keyboard-focus mode (entered explicitly via Quick-Fix on an ambiguous 2-3 suggestion word)
        if (!cfg.selfTypeMode && kbFocusActive) {
            List<WordColumn> cols = lastRenderedColumns;
            int colIdx = findFocusedColumnIndex(cols);
            if (colIdx < 0) {
                kbFocusActive = false;
            } else {
                WordColumn col = cols.get(colIdx);
                int sugCount = col.suggestions.size();
                if (keyCode == InputConstants.KEY_ESCAPE) {
                    kbFocusActive = false;
                    return true; // Only dismiss focus; keep chat open!
                }
                if (keyCode == InputConstants.KEY_UP) {
                    // Bottom-up rows (#1 at bottom -> #3 at top), clamped cleanly without confusing wrap-around
                    if (kbFocusedSugIdx < sugCount - 1) kbFocusedSugIdx++;
                    return true;
                }
                if (keyCode == InputConstants.KEY_DOWN) {
                    if (kbFocusedSugIdx > 0) kbFocusedSugIdx--;
                    return true;
                }
                if (keyCode == InputConstants.KEY_LEFT && cols.size() > 1) {
                    int nextCol = (colIdx - 1 + cols.size()) % cols.size();
                    kbFocusedIssueStart = cols.get(nextCol).issue.start();
                    kbFocusedSugIdx = 0;
                    return true;
                }
                if (keyCode == InputConstants.KEY_RIGHT && cols.size() > 1) {
                    int nextCol = (colIdx + 1) % cols.size();
                    kbFocusedIssueStart = cols.get(nextCol).issue.start();
                    kbFocusedSugIdx = 0;
                    return true;
                }
                if (keyCode == InputConstants.KEY_DELETE) {
                    if (cfg.quickRememberInChat && BeeShortcutKeys.isShift(modifiers)) {
                        tryQuickRememberIssue(col.issue);
                        kbFocusActive = false;
                        return true;
                    }
                    ignoreIssueForCurrentMessage(col.issue, cols, colIdx);
                    return true;
                }
                int plainNum = BeeShortcutKeys.plainNumberIndex(keyCode, modifiers);
                if (plainNum >= 0 && plainNum < sugCount) {
                    suppressNextCharCodepoint = '1' + plainNum;
                    suppressNextCharUntilMs = System.currentTimeMillis() + 140L;
                    kbFocusActive = false;
                    applySuggestion(col.issue, col.suggestions.get(plainNum));
                    return true;
                }
                if (BeeShortcutKeys.hasNoModifiers(modifiers)
                        && (keyCode == InputConstants.KEY_RETURN
                            || keyCode == InputConstants.KEY_NUMPADENTER
                            || keyCode == InputConstants.KEY_TAB)) {
                    int pickIdx = Math.max(0, Math.min(kbFocusedSugIdx, sugCount - 1));
                    kbFocusActive = false;
                    applySuggestion(col.issue, col.suggestions.get(pickIdx));
                    return true;
                }
                // Keep focus alive while holding pure modifier keys (Shift / Ctrl / Alt)
                if (!BeeShortcutKeys.isPureModifierKey(keyCode)) {
                    kbFocusActive = false;
                }
            }
        }

        // 7. Gentle 2x-Enter confirmation pause on direct insults (active in BOTH Normal and selfTypeMode!)
        if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
            if (cfg.safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF) {
                int bodyStart = TextTokenizer.extractChatBodyStart(text);
                if (bodyStart >= 0 && bodyStart < text.length()) {
                    String body = (bodyStart == 0) ? text : text.substring(bodyStart);
                    Optional<FamilyFriendlyFilter.Warning> warn = FamilyFriendlyFilter.check(body, cfg.safeFamilyFriendlyMode());
                    if (warn.isPresent() && warn.get().category() == FamilyFriendlyFilter.Category.INSULT) {
                        long now = System.currentTimeMillis();
                        if (!text.equals(pendingInsultConfirmText) || now >= pendingInsultConfirmUntilMs) {
                            pendingInsultConfirmText = text;
                            pendingInsultConfirmUntilMs = now + 10_000L;
                            return true; // Gentle 1-pause breath on direct insults; 2nd Enter sends normally
                        }
                        pendingInsultConfirmText = null;
                    }
                }
            }
            return false;
        }
        return false;
    }

    private boolean isIssueIgnored(SpellEngine.Issue issue) {
        return issue != null && issue.typed() != null
            && ignoredIssuesInCurrentMessage.contains(issue.typed().toLowerCase(Locale.GERMAN));
    }

    private void ignoreIssueForCurrentMessage(SpellEngine.Issue issue, List<WordColumn> cols, int colIdx) {
        if (issue == null || issue.typed() == null) {
            kbFocusActive = false;
            return;
        }
        ignoredIssuesInCurrentMessage.add(issue.typed().toLowerCase(Locale.GERMAN));
        showPraise("Übersprungen: „" + issue.typed() + "“");
        // Advance to next visible column if any, otherwise exit focus cleanly
        if (cols != null && cols.size() > 1) {
            int nextIdx = (colIdx + 1) % cols.size();
            SpellEngine.Issue nextIss = cols.get(nextIdx).issue;
            if (!isIssueIgnored(nextIss)) {
                kbFocusedIssueStart = nextIss.start();
                kbFocusedSugIdx = 0;
                return;
            }
        }
        kbFocusActive = false;
    }

    private void tryQuickRememberIssue(SpellEngine.Issue issue) {
        if (issue == null || issue.typed() == null || issue.typed().isBlank()) return;
        SpellEngine engine = BuchstabierbieneClient.engine();
        String word = issue.typed().trim();
        if (!engine.canQuickRememberIssue(issue)) {
            showPraise("Lieber in „Wörter & Namen“ prüfen");
            return;
        }
        if (CustomWordsStore.addWord(word)) {
            engine.addCustomWords(List.of(word));
            pushUndo(new UndoEntry(input.getValue(), input.getCursorPosition(), List.of(), word));
            kbFocusActive = false;
            showPraise("Gemerkt: „" + word + "“ (Strg+Z rückgängig)");
            playGentleChime(1.2f);
            tracker.updateImmediately(input.getValue(), engine);
        } else {
            showPraise("„" + word + "“ ist schon gemerkt");
        }
    }

    private void pushUndo(UndoEntry entry) {
        undoStack.push(entry);
        while (undoStack.size() > MAX_UNDO_ENTRIES) {
            undoStack.removeLast();
        }
    }

    private void performUndo() {
        if (undoStack.isEmpty()) return;
        UndoEntry entry = undoStack.pop();
        SpellEngine engine = BuchstabierbieneClient.engine();
        kbFocusActive = false;
        lastActiveIssue = null;

        if (entry.rememberedWordToRemove() != null) {
            String removed = entry.rememberedWordToRemove();
            CustomWordsStore.removeWord(removed);
            engine.removeCustomWord(removed);
            showPraise("Wieder entfernt: „" + removed + "“");
            tracker.updateImmediately(input.getValue(), engine);
            return;
        }

        for (String w : entry.ignoredWordsToAdd()) {
            if (w != null && !w.isBlank()) {
                ignoredIssuesInCurrentMessage.add(w.toLowerCase(Locale.GERMAN));
            }
        }
        input.setValue(entry.prevText());
        int clamped = Math.max(0, Math.min(entry.prevText().length(), entry.prevCursor()));
        input.setCursorPosition(clamped);
        input.setHighlightPos(clamped);
        showPraise("Rückgängig gemacht");
        tracker.updateImmediately(entry.prevText(), engine);
    }

    private boolean handleQuickFixShortcut(String text, boolean alwaysConsume) {
        if (text == null || text.isBlank()) return alwaysConsume;
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return alwaysConsume;

        // If already in keyboard-focus mode, confirm the highlighted suggestion and exit focus cleanly (no auto-trap!)
        if (kbFocusActive) {
            int colIdx = findFocusedColumnIndex(lastRenderedColumns);
            if (colIdx >= 0) {
                WordColumn col = lastRenderedColumns.get(colIdx);
                int pickIdx = Math.max(0, Math.min(kbFocusedSugIdx, col.suggestions.size() - 1));
                kbFocusActive = false;
                applySuggestion(col.issue, col.suggestions.get(pickIdx));
                return true;
            }
            kbFocusActive = false;
        }

        // Priority 1: Visible Caps-Lock or Flood banner takes precedence over spelling issues!
        if (capsConvertBtnW > 0) {
            fixCapsLockInInput();
            return true;
        }
        if (spamBtnW > 0) {
            fixFloodInInput();
            return true;
        }

        // Priority 2: Surgical single-word Quick-Fix on the cursor-closest non-ignored issue
        tracker.updateImmediately(text, engine);
        SpellEngine.Issue target = pickActiveIssue();
        if (target == null || target.suggestions().isEmpty()) {
            return alwaysConsume;
        }

        if (target.suggestions().size() == 1) {
            applySuggestion(target, target.suggestions().get(0));
            return true;
        }

        // 2-3 suggestions -> enter calm keyboard-focus mode on that exact word!
        kbFocusActive = true;
        kbFocusedIssueStart = target.start();
        kbFocusedSugIdx = 0;
        return true;
    }

    private boolean handleBatchFixShortcut(String text, boolean alwaysConsume) {
        if (text == null || text.isBlank()) return alwaysConsume;
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (!engine.isReady()) return alwaysConsume;

        if (capsConvertBtnW > 0) {
            fixCapsLockInInput();
            return true;
        }
        if (spamBtnW > 0) {
            fixFloodInInput();
            return true;
        }

        tracker.updateImmediately(text, engine);
        List<SpellEngine.Issue> unambiguous = new ArrayList<>();
        for (SpellEngine.Issue iss : tracker.currentIssues()) {
            if (isIssueIgnored(iss)) continue;
            if (iss.suggestions().size() == 1) {
                unambiguous.add(iss);
            }
        }
        if (unambiguous.isEmpty()) {
            return alwaysConsume;
        }
        applyAllUnambiguousIssues(unambiguous);
        return true;
    }

    private int findFocusedColumnIndex(List<WordColumn> cols) {
        if (cols == null || cols.isEmpty()) return -1;
        for (int i = 0; i < cols.size(); i++) {
            if (cols.get(i).issue.start() == kbFocusedIssueStart) {
                return i;
            }
        }
        return -1;
    }

    private int findCursorClosestColumnIndex(List<WordColumn> cols) {
        if (cols == null || cols.isEmpty()) return -1;
        int cursor = input.getCursorPosition();
        int bestIdx = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < cols.size(); i++) {
            int dist = cursorDistance(cursor, cols.get(i).issue);
            if (dist < bestDist) {
                bestDist = dist;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private SpellEngine.Issue pickKeyboardTargetIssue(String text) {
        if (kbFocusActive) {
            int colIdx = findFocusedColumnIndex(lastRenderedColumns);
            if (colIdx >= 0) return lastRenderedColumns.get(colIdx).issue;
        }
        SpellEngine engine = BuchstabierbieneClient.engine();
        if (engine.isReady() && text != null && !text.isBlank()) {
            tracker.updateImmediately(text, engine);
        }
        return pickActiveIssue();
    }

    private void applyAllUnambiguousIssues(List<SpellEngine.Issue> unambiguous) {
        if (unambiguous.size() == 1) {
            applySuggestion(unambiguous.get(0), unambiguous.get(0).suggestions().get(0));
            return;
        }
        String text = input.getValue();
        int origCursor = input.getCursorPosition();
        int cursor = origCursor;
        // Sort right-to-left so earlier indices never shift while replacing
        List<SpellEngine.Issue> sorted = new ArrayList<>(unambiguous);
        sorted.sort(Comparator.comparingInt(SpellEngine.Issue::start).reversed());

        int applied = 0;
        List<String> revertedWords = new ArrayList<>();
        StringBuilder sb = new StringBuilder(text);
        int lastStart = Integer.MAX_VALUE;
        for (SpellEngine.Issue issue : sorted) {
            if (issue.start() < 0 || issue.end() > sb.length() || issue.end() > lastStart) continue;
            if (!sb.substring(issue.start(), issue.end()).equals(issue.typed())) continue;

            String replacement = issue.suggestions().get(0).word();
            int delta = replacement.length() - issue.typed().length();
            sb.replace(issue.start(), issue.end(), replacement);
            lastStart = issue.start();
            revertedWords.add(issue.typed());

            if (cursor > issue.end()) {
                cursor += delta;
            } else if (cursor >= issue.start()) {
                cursor = issue.start() + replacement.length();
            }

            assistedWordsInCurrentMessage.add(replacement.toLowerCase(Locale.GERMAN));
            recordAssistedIssue(issue);
            BienenHeft.recordImproved(issue.typed(), replacement, false);
            if (issue.ruleId() != null && !issue.ruleId().isBlank()) {
                BienenHeft.recordRuleTriggered(issue.ruleId());
            }
            applied++;
        }
        if (applied == 0) return;

        pushUndo(new UndoEntry(text, origCursor, revertedWords, null));
        String updated = sb.toString();
        lastActiveIssue = null;
        kbFocusActive = false;
        input.setValue(updated);
        int clampedCursor = Math.max(0, Math.min(updated.length(), cursor));
        input.setCursorPosition(clampedCursor);
        input.setHighlightPos(clampedCursor);
        showPraise(applied + " Wörter verbessert!");
        playGentleChime(1.15f);
        tracker.updateImmediately(updated, BuchstabierbieneClient.engine());
    }

    public void onMessageSent(String message) {
        pendingInsultConfirmText = null;
        if (!ModConfig.get().enabled || message == null) {
            clearCurrentMessageTracking();
            return;
        }
        int bodyStart = TextTokenizer.extractChatBodyStart(message);
        if (bodyStart < 0) {
            clearCurrentMessageTracking();
            return;
        }
        long now = System.currentTimeMillis();
        String chatBody = (bodyStart == 0) ? message : message.substring(bodyStart);
        String normSent = chatBody.trim().replaceAll("\\s+", " ").toLowerCase(Locale.GERMAN);
        if (!normSent.isEmpty()) {
            RECENT_SENT.addLast(new SentRecord(normSent, now));
            while (RECENT_SENT.size() > 6) {
                RECENT_SENT.removeFirst();
            }
        }

        SpellEngine engine = BuchstabierbieneClient.engine();
        Collection<String> online = ServerContextScanner.getOnlinePlayerNames();
        if (NicknameStore.rememberOnlineNames(online)) {
            engine.addPersistentNicknames(NicknameStore.getAll());
        }
        for (String verified : engine.observeSentMessage(chatBody, online)) {
            NicknameStore.rememberVerifiedNickname(verified);
        }

        boolean hadAssisted = !assistedWordsInCurrentMessage.isEmpty();
        int assistedBasic = assistedBasicWordsInCurrentMessage.size();
        int assistedContext = assistedContextWordsInCurrentMessage.size();
        EnumMap<LearnerProfile.ErrorCategory, Integer> catHits = new EnumMap<>(LearnerProfile.ErrorCategory.class);
        catHits.putAll(assistedCategoriesInCurrentMessage);
        Set<String> excludeFromMastery = new HashSet<>(assistedWordsInCurrentMessage);
        excludeFromMastery.addAll(shownSuggestionsInCurrentMessage);
        List<String> mastered = BienenHeft.checkMasteredInSentMessage(chatBody, excludeFromMastery);
        clearCurrentMessageTracking();

        int wordCount = TextTokenizer.tokenize(chatBody).size();
        List<SpellEngine.Issue> unresolvedIssues = engine.checkMessage(chatBody, online);

        // Adaptive scaffolding observation (anti-bias: includes assisted + unresolved issues; own sent messages only)
        boolean playedChime = false;
        if (engine.isReady() && wordCount > 0) {
            int unresolvedBasic = 0;
            int unresolvedContext = 0;
            for (SpellEngine.Issue issue : unresolvedIssues) {
                if (issue.ruleId() != null && !issue.ruleId().isBlank()) {
                    unresolvedContext++;
                } else {
                    unresolvedBasic++;
                }
                LearnerProfile.ErrorCategory cat = LearnerProfile.classifyIssue(issue);
                if (cat != null) {
                    catHits.merge(cat, 1, Integer::sum);
                }
            }
            int basicErrors = assistedBasic + unresolvedBasic;
            int contextErrors = assistedContext + unresolvedContext;
            LearnerProfile.TransitionEvent event = LearnerProfileStore.observe(
                new LearnerProfile.Observation(wordCount, basicErrors, contextErrors, catHits, now, LocalDate.now())
            );
            engine.setScaffoldingLevel(LearnerProfileStore.levelNumber());
            if (wordCount >= LearnerProfile.MIN_QUALIFIED_WORDS) {
                int correctBasicWords = Math.max(0, wordCount - Math.min(wordCount, basicErrors));
                BienenHeft.recordCheckedWords(wordCount, correctBasicWords);
            }
            if (event != null && event.promoted() && event.firstTimeReached()) {
                playGentleChime(1.2f);
                playedChime = true;
                BeePraiseToast.show(BeePraiseToast.forLevelUp(event.current().level()));
            }
        }

        if (!mastered.isEmpty()) {
            if (!playedChime) {
                playGentleChime(1.35f);
            }
            BeePraiseToast.show(new BeePraiseToast(
                mastered,
                BienenHeft.getMasteredCount(mastered.get(0)),
                BienenHeft.getLastChatMasteryStarsAwarded()
            ));
            return;
        }

        // Clean-message collector celebration (5 error-free messages of >= 3 words, anti-duplicate + 5 min cooldown + daily cap)
        boolean hadIssues = hadAssisted
            || FamilyFriendlyFilter.check(chatBody, ModConfig.get().safeFamilyFriendlyMode()).isPresent()
            || !unresolvedIssues.isEmpty();
        boolean isDuplicateClean = !normSent.isEmpty() && RECENT_CLEAN_BODIES.contains(normSent);
        if (!hadIssues && wordCount >= 3 && !isDuplicateClean && !normSent.isEmpty()) {
            RECENT_CLEAN_BODIES.addLast(normSent);
            while (RECENT_CLEAN_BODIES.size() > MAX_RECENT_CLEAN_BODIES) {
                RECENT_CLEAN_BODIES.removeFirst();
            }
        }
        if (BienenHeft.recordSentChatCleanliness(wordCount, hadIssues || isDuplicateClean)) {
            if (!playedChime) {
                playGentleChime(1.35f);
            }
            BeePraiseToast.show(BeePraiseToast.forCleanStreak(BienenHeft.CLEAN_STREAK_GOAL));
        }
    }

    private void recordAssistedIssue(SpellEngine.Issue issue) {
        if (issue == null) return;
        String typedLower = (issue.typed() != null) ? issue.typed().toLowerCase(Locale.GERMAN) : "";
        boolean isContext = issue.ruleId() != null && !issue.ruleId().isBlank();
        boolean firstTime = isContext
            ? assistedContextWordsInCurrentMessage.add(typedLower)
            : assistedBasicWordsInCurrentMessage.add(typedLower);
        if (firstTime) {
            LearnerProfile.ErrorCategory cat = LearnerProfile.classifyIssue(issue);
            if (cat != null) {
                assistedCategoriesInCurrentMessage.merge(cat, 1, Integer::sum);
            }
        }
    }

    private void clearCurrentMessageTracking() {
        kbFocusActive = false;
        undoStack.clear();
        ignoredIssuesInCurrentMessage.clear();
        assistedWordsInCurrentMessage.clear();
        shownSuggestionsInCurrentMessage.clear();
        assistedBasicWordsInCurrentMessage.clear();
        assistedContextWordsInCurrentMessage.clear();
        assistedCategoriesInCurrentMessage.clear();
    }

    private void onTextChanged(String newText, SpellEngine engine) {
        kbFocusActive = false;
        String prevText = tracker.lastText();
        // Track manual corrections of any visible suggestion in BOTH modes (so fixing a shown suggestion by hand
        // never awards a free chat-mastery star or biases Schreib-Sicherheit), while only adding to the Bienen-Heft
        // on self-typed fixes in "Selbst abtippen" mode so Normal mode stays quiet and uncluttered.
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
                        recordAssistedIssue(lastActiveIssue);
                        if (ModConfig.get().selfTypeMode) {
                            boolean alreadyInHeft = BienenHeft.hasWord(sug.word());
                            BienenHeft.recordImproved(lastActiveIssue.typed(), sug.word(), true);
                            boolean addedToHeft = !alreadyInHeft && BienenHeft.hasWord(sug.word());
                            if (lastActiveIssue.ruleId() != null && !lastActiveIssue.ruleId().isBlank()) {
                                BienenHeft.recordRuleTriggered(lastActiveIssue.ruleId());
                            }
                            showPraise(addedToHeft ? "Ins Heft: „" + sug.word() + "“" : "Selbst verbessert!");
                            playGentleChime(1.15f);
                        }
                        lastActiveIssue = null;
                        selfTypeNudge = null;
                        break;
                    }
                }
            }
        }

        if (newText.isBlank()) {
            clearCurrentMessageTracking();
        }
        tracker.onTextChanged(newText, engine, false);
    }

    private void applySuggestion(SpellEngine.Issue issue, SpellEngine.Suggestion suggestion) {
        String text = input.getValue();
        if (issue.start() < 0 || issue.end() > text.length()) return;
        if (!text.regionMatches(issue.start(), issue.typed(), 0, issue.typed().length())) return;

        int oldCursor = input.getCursorPosition();
        String replacement = suggestion.word();
        int delta = replacement.length() - issue.typed().length();
        pushUndo(new UndoEntry(text, oldCursor, List.of(issue.typed()), null));
        String updated = text.substring(0, issue.start()) + replacement + text.substring(issue.end());
        input.setValue(updated);

        // Preserve logical cursor position: if cursor was already past the word (e.g. after trailing space or at end
        // of sentence), keep it there instead of jumping back mid-sentence!
        int newCursor;
        if (oldCursor > issue.end()) {
            newCursor = oldCursor + delta;
        } else if (oldCursor < issue.start()) {
            newCursor = oldCursor;
        } else {
            newCursor = issue.start() + replacement.length();
        }
        newCursor = Math.max(0, Math.min(updated.length(), newCursor));
        input.setCursorPosition(newCursor);
        input.setHighlightPos(newCursor);

        lastActiveIssue = null;
        kbFocusActive = false;
        assistedWordsInCurrentMessage.add(replacement.toLowerCase(Locale.GERMAN));
        recordAssistedIssue(issue);
        boolean alreadyInHeft = BienenHeft.hasWord(replacement);
        BienenHeft.recordImproved(issue.typed(), replacement, false);
        boolean addedToHeft = !alreadyInHeft && BienenHeft.hasWord(replacement);
        if (issue.ruleId() != null && !issue.ruleId().isBlank()) {
            BienenHeft.recordRuleTriggered(issue.ruleId());
        }
        showPraise((addedToHeft ? "Ins Heft: „" : "Verbessert: „") + replacement + "“");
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
            if (isIssueIgnored(issue)) continue;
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

    private void drawUnderlines(GuiGraphicsExtractor graphics, String text, SpellEngine.Issue active, Optional<FamilyFriendlyFilter.Warning> warning) {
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
        if (warning.isPresent()) {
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
            if (isIssueIgnored(issue)) continue;
            if (!(kbFocusActive && issue.start() == kbFocusedIssueStart)
                    && isActivelyTypingIssue(issue, text, now)) continue;
            if (issue.end() <= displayPos) continue;
            int visStart = Math.max(0, issue.start() - displayPos);
            int visEnd = Math.min(visiblePrefixBase.length(), issue.end() - displayPos);
            if (visEnd <= visStart) continue;

            int x1 = textX + font.width(visiblePrefixBase.substring(0, visStart));
            int x2 = Math.min(maxRight, textX + font.width(visiblePrefixBase.substring(0, visEnd)));
            if (x2 <= x1) continue;

            boolean isWarnWord = ModConfig.get().safeFamilyFriendlyMode() != FamilyFriendlyFilter.FilterMode.OFF
                && warning.isPresent()
                && issue.start() >= warning.get().start() && issue.end() <= warning.get().end();
            boolean isActive = (issue == active);
            int color = isWarnWord ? WARN_BORDER : (isActive ? UNDERLINE_ACTIVE : UNDERLINE_OTHER);
            int thickness = (isActive || isWarnWord) ? 2 : 1;
            int uy = textY + 9;
            for (int x = x1; x < x2; x += 2) {
                int dy = ((x / 2) % 2 == 0) ? 0 : 1;
                graphics.fill(x, uy + dy, Math.min(x + 2, x2), uy + dy + thickness, color);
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

    private String getCachedCapsFixed(String text, SpellEngine engine) {
        if (text.equals(cachedCapsSrc) && cachedCapsFixed != null) {
            return cachedCapsFixed;
        }
        int start = TextTokenizer.extractChatBodyStart(text);
        String fixed = (start < 0 || start >= text.length())
            ? text
            : engine.restoreNaturalCasing(text, ServerContextScanner.getOnlinePlayerNames());
        cachedCapsSrc = text;
        cachedCapsFixed = fixed;
        return fixed;
    }

    private void fixCapsLockInInput() {
        String text = input.getValue();
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || start >= text.length()) return;
        SpellEngine engine = BuchstabierbieneClient.engine();
        String fixed = getCachedCapsFixed(text, engine);
        pushUndo(new UndoEntry(text, input.getCursorPosition(), List.of(), null));
        input.setValue(fixed);
        input.setCursorPosition(fixed.length());
        input.setHighlightPos(fixed.length());
        capsConvertBtnW = 0;
        capsBtnW = 0;
        showPraise("Wieder normal geschrieben!");
        playGentleChime(1.15f);
        tracker.onTextChanged(fixed, engine, true);
    }

    private String getCachedFloodFixed(String text, SpellEngine engine) {
        if (text.equals(cachedFloodSrc) && cachedFloodFixed != null) {
            return cachedFloodFixed;
        }
        String fixed = ChatTextHelpers.shortenCharacterFlood(text, engine);
        cachedFloodSrc = text;
        cachedFloodFixed = fixed;
        return fixed;
    }

    private void fixFloodInInput() {
        String text = input.getValue();
        SpellEngine engine = BuchstabierbieneClient.engine();
        String fixed = getCachedFloodFixed(text, engine);
        pushUndo(new UndoEntry(text, input.getCursorPosition(), List.of(), null));
        input.setValue(fixed);
        input.setCursorPosition(fixed.length());
        input.setHighlightPos(fixed.length());
        spamBtnW = 0;
        showPraise("Schön gekürzt!");
        playGentleChime(1.15f);
        tracker.onTextChanged(fixed, engine, true);
    }

    /**
     * Records incoming chat activity from other players so the patience reminder resets
     * as soon as someone else writes in chat. Ignores the echo of our own just-sent message.
     */
    public static void observeIncomingChat(String rawMessage) {
        if (rawMessage == null || rawMessage.isBlank()) return;
        Minecraft mc = Minecraft.getInstance();
        String selfName = (mc != null && mc.player != null) ? mc.player.getGameProfile().name() : null;
        if (selfName != null && !selfName.isEmpty()) {
            String lowRaw = rawMessage.toLowerCase(Locale.GERMAN);
            String lowSelf = selfName.toLowerCase(Locale.GERMAN);
            if (lowRaw.contains(lowSelf + ":") || lowRaw.contains("<" + lowSelf + ">")) {
                return;
            }
        }
        SentRecord lastOwn = RECENT_SENT.peekLast();
        long now = System.currentTimeMillis();
        if (lastOwn != null && now - lastOwn.timestampMs < 2_500L
                && rawMessage.toLowerCase(Locale.GERMAN).contains(lastOwn.normalizedBody)) {
            return;
        }
        lastOtherChatMs = now;
    }

    /**
     * Gentle multi-message spam & patience awareness:
     * 1) Impatient "?" / "???" ping within 90s of own unanswered message (only when prev ended with "?" or >= 2 "?",
     *    so fixing a forgotten "?" stays 100% quiet), OR
     * 2) Repeating the same >= 8-char message within 3 minutes (even across intervening messages like "???"), OR
     * 3) Rapid-fire bursting (>= 3 messages sent within the last 10 seconds) while already typing another one.
     */
    private static MultiSpamHint detectMultiMessageSpamHint(String text, long now) {
        if (RECENT_SENT.isEmpty()) return null;
        int start = TextTokenizer.extractChatBodyStart(text);
        if (start < 0 || start >= text.length()) return null;
        String norm = text.substring(start).trim().replaceAll("\\s+", " ").toLowerCase(Locale.GERMAN);
        if (norm.isEmpty()) return null;

        if (norm.indexOf('?') >= 0 && QUESTION_PING_PATTERN.matcher(norm).matches()) {
            SentRecord lastOwn = RECENT_SENT.peekLast();
            if (lastOwn != null && now - lastOwn.timestampMs <= PATIENCE_WINDOW_MS
                    && lastOtherChatMs < lastOwn.timestampMs) {
                int qCount = 0;
                for (int i = 0; i < norm.length(); i++) {
                    if (norm.charAt(i) == '?') qCount++;
                }
                if (qCount >= 2 || lastOwn.normalizedBody.endsWith("?")) {
                    return new MultiSpamHint(
                        "Hab kurz Geduld — andere tippen oder lesen vielleicht gerade!",
                        BannerHelpTopic.PATIENCE
                    );
                }
            }
            return null;
        }

        if (norm.length() < 2) return null;

        if (norm.length() >= 8) {
            for (SentRecord rec : RECENT_SENT) {
                if (now - rec.timestampMs <= REPEAT_SPAM_WINDOW_MS && norm.equals(rec.normalizedBody)) {
                    return new MultiSpamHint(
                        "Das hast du eben schon geschrieben — einmal reicht meist!",
                        BannerHelpTopic.SPAM
                    );
                }
            }
        }
        int recentBurst = 0;
        for (SentRecord rec : RECENT_SENT) {
            if (now - rec.timestampMs <= BURST_SPAM_WINDOW_MS) {
                recentBurst++;
            }
        }
        if (recentBurst >= 3) {
            return new MultiSpamHint(
                "Kurz Luft holen — sonst rutscht der Chat schnell weg!",
                BannerHelpTopic.SPAM
            );
        }
        return null;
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
