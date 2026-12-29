package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ModConfigScreen;
import de.tose.buchstabierbiene.core.WordDiff;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;

import java.nio.file.Path;
import java.util.*;

/**
 * Full custom illustrated "Mein Bienen-Heft" screen:
 * Warm lined elementary-school notebook with spiral rings, honey-drip header,
 * bookmark tabs, yellow highlighter for tricky letters, 3 pixel honeycomb cells,
 * beehive rank, AND voluntary "Schau - Merk - Tipp!" practice mode to level rare words!
 */
public final class BienenHeftScreen extends Screen {
    private static final int DIM_BG = 0xAA1A140C;
    private static final int COVER_FILL = 0xFFD97706;
    private static final int COVER_BORDER = 0xFF78350F;
    private static final int COVER_LIGHT = 0xFFF59E0B;
    private static final int COVER_SHADOW = 0xFFB45309;
    private static final int PAPER_BG = 0xFFFAF3E0;
    private static final int ROW_HOVER_BG = 0xFFF4E8C8;
    private static final int PAGE_STACK = 0xFFE5D5B5;
    private static final int RULE_LINE = 0xFFBFD7EA;
    private static final int ROW_SEP = 0xFFEBD9B8;
    private static final int MARGIN_LINE = 0xFFE8A09A;
    private static final int INK = 0xFF2C2218;
    private static final int MARKER_BG = 0xFFFEF08A;
    private static final int MARKER_INK = 0xFF9A3412;
    private static final int TIP_GREEN = 0xFF166534;
    private static final int MUTED_INK = 0xFF6B5B4B;

    private record HitRect(int x, int y, int w, int h, BienenHeft.WordEntry entry) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final Screen parent;
    private boolean showMastered = false;
    private boolean showHelp = false;
    private boolean showRanks = false;
    private String pendingDeleteWord = null;
    private int scrollOffset = 0;
    private int rankPillX, rankPillY, rankPillW, rankPillH;
    private String hoveredCooldownTip = null;
    private int hoveredCooldownX = 0, hoveredCooldownY = 0;

    // Optional "Schau - Merk - Tipp!" practice state
    private BienenHeft.WordEntry practicing = null;
    private EditBox practiceInput = null;
    private long peekUntilMs = 0L;
    private String practiceFeedback = null;
    private String lastPracticeAttempt = null;
    private boolean practiceSuccess = false;
    private long celebrateUntilMs = 0L;

    private int bookX, bookY, bookW, bookH;
    private int pageX, pageY, pageW, pageH, marginX;
    private int scrollTrackX, scrollTrackY, scrollTrackH, scrollThumbY, scrollThumbH, lastMaxScroll;
    private boolean draggingScrollbar = false;
    private double scrollDragOffsetY = 0.0;

    private BookmarkTabButton practiceTab;
    private BookmarkTabButton masteredTab;
    private PaperButton practiceCheckBtn;
    private PaperButton practicePeekBtn;
    private PaperButton exportBtn;
    private String exportStatusMsg = null;
    private boolean exportStatusError = false;
    private long exportStatusUntilMs = 0L;
    private boolean practiceTypingStarted = false;
    private final List<HitRect> dismissRects = new ArrayList<>();
    private final List<HitRect> rowRects = new ArrayList<>();

    public BienenHeftScreen(Screen parent) {
        super(Component.literal("Mein Bienen-Heft"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.clearWidgets();
        bookW = Math.min(376, this.width - 28);
        bookH = Math.min(236, this.height - 34);
        bookX = (this.width - bookW) / 2;
        bookY = Math.max(26, (this.height - bookH) / 2 + 8);

        pageX = bookX + 12;
        pageY = bookY + 3;
        pageW = bookW - 18;
        pageH = bookH - 9;
        marginX = pageX + 14;

        // Top bookmark tabs
        int tab1W = Math.min(152, (pageW - 28) / 2);
        int tab2W = Math.min(160, (pageW - 28) / 2);
        practiceTab = this.addRenderableWidget(new BookmarkTabButton(
            pageX + 12, pageY, tab1W, 0xFFF59E0B,
            Component.empty(),
            () -> {
                showMastered = false;
                showHelp = false;
                showRanks = false;
                practicing = null;
                scrollOffset = 0;
                this.init();
            }
        ));
        masteredTab = this.addRenderableWidget(new BookmarkTabButton(
            pageX + 12 + tab1W + 6, pageY, tab2W, 0xFF22C55E,
            Component.empty(),
            () -> {
                showMastered = true;
                showHelp = false;
                showRanks = false;
                practicing = null;
                scrollOffset = 0;
                this.init();
            }
        ));
        updateTabStates();

        // Compact "?" help button right next to the rank badge in the notebook header
        this.addRenderableWidget(new PaperButton(
            pageX + pageW - 26, pageY + 11, 18, 17,
            Component.literal(showHelp ? "×" : "?"), showHelp,
            () -> {
                showHelp = !showHelp;
                showRanks = false;
                practicing = null;
                this.init();
            }
        ));

        int footerY = pageY + pageH - 24;

        if (showHelp || showRanks) {
            practiceInput = null;
            exportBtn = null;
            this.addRenderableWidget(new PaperButton(
                marginX + 4, footerY, 108, 20,
                Component.literal("Einstellungen"), false,
                () -> this.minecraft.gui.setScreen(new ModConfigScreen(this))
            ));
            this.addRenderableWidget(new PaperButton(
                pageX + pageW - 114, footerY, 104, 20,
                Component.literal(showRanks ? "‹ Zurück" : "Verstanden!"), true,
                () -> {
                    showHelp = false;
                    showRanks = false;
                    this.init();
                }
            ));
        } else if (practicing != null) {
            exportBtn = null;
            // Practice mode widgets inside the notebook page:
            // Phase 1 (Schau & Merk): word card is visible, no Prüfen/Spicken clutter yet!
            // Phase 2 (Tipp!): clicking the input box hides the word card and overlays Spicken directly on it + shows Prüfen.
            int fieldX = marginX + 14;
            int fieldY = pageY + 114;
            int fieldW = Math.max(130, pageW - 108);
            practiceInput = new EditBox(this.font, fieldX, fieldY, fieldW, 20, Component.literal("Wort eintippen"));
            practiceInput.setMaxLength(40);
            practiceInput.setEditable(!practicing.isMastered());
            practiceInput.setHint(Component.literal("Klick hier zum Eintippen..."));
            final int[] lastLen = {0};
            practiceInput.setResponder(s -> {
                int len = s.length();
                if (len > 0) {
                    practiceSuccess = false;
                    practiceTypingStarted = true;
                    // Only cover the peek card when typing forward (not when pressing Backspace to fix a mistake!)
                    if (len > lastLen[0]) {
                        peekUntilMs = 0L;
                    }
                }
                lastLen[0] = len;
            });
            this.addRenderableWidget(practiceInput);

            int btnX = fieldX + fieldW + 6;
            practiceCheckBtn = this.addRenderableWidget(new PaperButton(
                btnX, fieldY, 60, 20,
                Component.literal("Prüfen"), true,
                this::checkPracticeAttempt
            ));
            practiceCheckBtn.visible = false;

            int cardTopY = pageY + 43 + 22;
            int cardRightX = pageX + pageW - 12;
            practicePeekBtn = this.addRenderableWidget(new PaperButton(
                cardRightX - 72, cardTopY + 8, 62, 20,
                Component.literal("Spicken"), false,
                () -> {
                    this.lastPracticeAttempt = null;
                    this.peekUntilMs = System.currentTimeMillis() + 2500L;
                    if (this.practiceInput != null) {
                        this.setFocused(this.practiceInput);
                    }
                }
            ));
            practicePeekBtn.visible = false;

            this.addRenderableWidget(new PaperButton(
                marginX + 4, footerY, 108, 20,
                Component.literal("‹ Zurück"), false,
                () -> {
                    practicing = null;
                    practiceFeedback = null;
                    lastPracticeAttempt = null;
                    practiceTypingStarted = false;
                    this.init();
                }
            ));
            BienenHeft.WordEntry nextReady = findNextReadyPracticeWord(practicing);
            if (nextReady != null) {
                this.addRenderableWidget(new PaperButton(
                    pageX + pageW - 122, footerY, 112, 20,
                    Component.literal("Nächstes Wort ›"), true,
                    () -> startPractice(nextReady)
                ));
            } else {
                this.addRenderableWidget(new PaperButton(
                    pageX + pageW - 114, footerY, 104, 20,
                    Component.literal("Fertig"), true,
                    this::onClose
                ));
            }
        } else {
            practiceInput = null;
            practiceCheckBtn = null;
            practicePeekBtn = null;
            practiceTypingStarted = false;
            this.addRenderableWidget(new PaperButton(
                marginX + 4, footerY, 108, 20,
                Component.literal("Einstellungen"), false,
                () -> this.minecraft.gui.setScreen(new ModConfigScreen(this))
            ));
            BienenHeft.WordEntry nextReady = findNextReadyPracticeWord(practicing);
            int rightBtnW = nextReady != null ? 112 : 104;
            int rightBtnX = nextReady != null ? (pageX + pageW - 122) : (pageX + pageW - 114);
            int gapStart = marginX + 4 + 108 + 6;
            int gapAvail = rightBtnX - 6 - gapStart;
            int exportW = Math.min(92, Math.max(74, gapAvail));
            int exportX = gapStart + (gapAvail - exportW) / 2;
            exportBtn = this.addRenderableWidget(new PaperButton(
                exportX, footerY, exportW, 20,
                Component.literal("Übersicht .txt"), false,
                this::handleExportClick
            ));
            if (nextReady != null) {
                this.addRenderableWidget(new PaperButton(
                    rightBtnX, footerY, rightBtnW, 20,
                    Component.literal("Nächstes Wort ›"), true,
                    () -> startPractice(nextReady)
                ));
            } else {
                this.addRenderableWidget(new PaperButton(
                    rightBtnX, footerY, rightBtnW, 20,
                    Component.literal("Fertig"), true,
                    this::onClose
                ));
            }
        }
    }

    private static BienenHeft.WordEntry findNextReadyPracticeWord(BienenHeft.WordEntry current) {
        String curLow = current != null && current.word != null ? current.word.toLowerCase(Locale.GERMAN) : "";
        for (BienenHeft.WordEntry e : BienenHeft.getPracticeWords()) {
            if (e.word == null || e.word.toLowerCase(Locale.GERMAN).equals(curLow)) continue;
            if (BienenHeft.remainingPracticeCooldownSeconds(e) == 0) {
                return e;
            }
        }
        return null;
    }

    private void startPractice(BienenHeft.WordEntry entry) {
        this.practicing = entry;
        this.practiceFeedback = null;
        this.lastPracticeAttempt = null;
        this.practiceSuccess = false;
        this.practiceTypingStarted = false;
        this.peekUntilMs = 0L;
        this.init();
    }

    private void checkPracticeAttempt() {
        if (practicing == null || practiceInput == null || practicing.isMastered()) return;
        String typed = practiceInput.getValue().trim();
        if (typed.isEmpty()) return;

        if (typed.equals(practicing.word)) {
            int cooldown = BienenHeft.recordPracticeSuccess(practicing.word);
            practiceSuccess = true;
            lastPracticeAttempt = null;
            celebrateUntilMs = System.currentTimeMillis() + 2400L;
            playGentleChime(practicing.isMastered() ? 1.35f : 1.18f);
            updateTabStates();

            if (practicing.isMastered()) {
                practiceFeedback = "Geschafft! Alle 3 Honigwaben voll! (+1 ★)";
                practiceInput.setEditable(false);
            } else if (cooldown > 0) {
                practiceFeedback = "Richtig! Noch " + BienenHeft.formatCooldown(cooldown) + " Denk-Pause bis zur nächsten Wabe.";
            } else {
                practiceFeedback = "Super! 1 Honigwabe gefüllt! (+1 Bienchen ★)";
            }
            practiceInput.setValue("");
            practiceTypingStarted = false;
            this.setFocused(null);
        } else if (typed.equalsIgnoreCase(practicing.word)) {
            practiceSuccess = false;
            lastPracticeAttempt = typed;
            peekUntilMs = System.currentTimeMillis() + 2500L;
            practiceFeedback = "Fast! Achte auf Groß- und Kleinschreibung!";
        } else {
            practiceSuccess = false;
            lastPracticeAttempt = typed;
            peekUntilMs = System.currentTimeMillis() + 3000L;
            boolean hasYellowHighlight = heftCaseAwareDiff(typed, practicing.word).stream().anyMatch(WordDiff.Segment::changed);
            practiceFeedback = hasYellowHighlight
                ? "Fast! Schau dir die gelben Buchstaben nochmal kurz an."
                : "Fast! Da hat sich ein Buchstabe zu viel eingeschlichen.";
        }
    }

    private void handleExportClick(InputWithModifiers input) {
        try {
            String rank = getBeeRank(BienenHeft.getTotalBienchen());
            Path saved = BienenHeft.exportSummaryText(rank);
            exportStatusError = false;
            exportStatusMsg = "Gespeichert: config/buchstabierbiene/" + saved.getFileName();
            exportStatusUntilMs = System.currentTimeMillis() + 3500L;
            playGentleChime(1.15f);
            if (input != null && input.hasShiftDown() && saved.getParent() != null) {
                openFolder(saved.getParent());
            }
        } catch (Exception e) {
            exportStatusError = true;
            exportStatusMsg = "Speichern hat leider nicht geklappt.";
            exportStatusUntilMs = System.currentTimeMillis() + 3500L;
        }
    }

    private static void openFolder(Path dir) {
        try {
            String abs = dir.toAbsolutePath().toString();
            ProcessBuilder pb = switch (Util.getPlatform()) {
                case WINDOWS -> new ProcessBuilder("explorer.exe", abs);
                case OSX -> new ProcessBuilder("open", abs);
                default -> new ProcessBuilder("xdg-open", abs);
            };
            pb.start();
        } catch (Exception ignored) {
            // Optional convenience action — file is already saved
        }
    }

    private void playGentleChime(float pitch) {
        if (!ModConfig.get().playSounds) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, pitch, 0.15f));
        }
    }

    private void updateTabStates() {
        if (practiceTab != null && masteredTab != null) {
            practiceTab.setSelected(!showMastered);
            masteredTab.setSelected(showMastered);
            practiceTab.setMessage(Component.literal("Übungswörter (" + BienenHeft.getPracticeWords().size() + ")"));
            masteredTab.setMessage(Component.literal("Kann ich schon (" + BienenHeft.getMasteredWords().size() + ")"));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, DIM_BG);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, DIM_BG);

        // Inactive bookmark tab behind the notebook
        if (practiceTab != null && !practiceTab.isSelected()) {
            practiceTab.extractRenderState(g, mouseX, mouseY, partialTick);
        }
        if (masteredTab != null && !masteredTab.isSelected()) {
            masteredTab.extractRenderState(g, mouseX, mouseY, partialTick);
        }

        // Beeswax cover + page stack + cream notebook page
        HoneyUi.drawRoundedBox(g, bookX, bookY, bookW, bookH, COVER_FILL, COVER_BORDER);
        g.fill(bookX + 1, bookY + 1, bookX + bookW - 1, bookY + 2, COVER_LIGHT);
        g.fill(bookX + 1, bookY + bookH - 3, bookX + bookW - 1, bookY + bookH - 1, COVER_SHADOW);

        g.fill(pageX + 2, pageY + pageH, pageX + pageW + 2, pageY + pageH + 2, PAGE_STACK);
        g.fill(pageX + pageW, pageY + 2, pageX + pageW + 2, pageY + pageH + 2, PAGE_STACK);
        g.fill(pageX, pageY, pageX + pageW, pageY + pageH, PAPER_BG);
        g.fill(pageX, pageY, pageX + pageW, pageY + 1, 0xFFD6C29F);

        drawHoneyDrips(g, pageX, pageY, pageW);
        drawSpiralRings(g, bookX, pageX, pageY, pageH);

        // Header
        boolean happyBee = (System.currentTimeMillis() < celebrateUntilMs)
            || (showMastered && !BienenHeft.getMasteredWords().isEmpty());
        BeeSprite.drawBee(g, pageX + 16, pageY + 7, 2, happyBee);
        g.text(this.font, "Mein Bienen-Heft", pageX + 52, pageY + 11, INK, false);

        int bees = BienenHeft.getTotalBienchen();
        int masteredCount = BienenHeft.getMasteredWords().size();
        int todayCount = BienenHeft.getPracticedTodayCount();
        String rank = getBeeRank(bees);
        String statsLine = masteredCount > 0
            ? bees + " Bienchen · " + masteredCount + (masteredCount == 1 ? " gemeistert" : " gemeistert")
            : bees + " Bienchen gesammelt";
        if (todayCount > 0) {
            statsLine += " · Heute: " + todayCount;
        }
        int pillW = this.font.width(rank) + 14;
        int pillX = pageX + pageW - pillW - 32;
        int maxStatsW = Math.max(60, pillX - (pageX + 52) - 6);
        g.text(this.font, this.font.plainSubstrByWidth(statsLine, maxStatsW), pageX + 52, pageY + 23, MUTED_INK, false);

        // Crisp clickable rank pill + slim golden progress bar to next rank (left of "?" help button)
        int pillY = pageY + 9;
        int barY = pillY + 19;
        rankPillX = pillX;
        rankPillY = pillY;
        rankPillW = pillW;
        rankPillH = (barY + 5) - pillY;
        boolean rankHover = mouseX >= pillX && mouseX <= pillX + pillW && mouseY >= pillY && mouseY <= barY + 5;
        HoneyUi.drawRoundedBox(g, pillX, pillY, pillW, 16,
            (showRanks || rankHover) ? 0xFFFDE68A : 0xFFFEF3C7,
            (showRanks || rankHover) ? 0xFFB45309 : 0xFFD97706);
        g.text(this.font, rank, pillX + (pillW - this.font.width(rank)) / 2, pillY + 4, 0xFF92400E, false);

        int[] rankRange = getRankBounds(bees);
        g.fill(pillX + 1, barY, pillX + pillW - 1, barY + 4, 0xFFE8D8B5);
        float progress = (rankRange[1] <= rankRange[0]) ? 1.0f
            : Math.min(1.0f, Math.max(0.08f, (float) (bees - rankRange[0]) / (rankRange[1] - rankRange[0])));
        int fillW = Math.max(2, Math.round((pillW - 2) * progress));
        g.fill(pillX + 1, barY, pillX + 1 + fillW, barY + 4, 0xFFF59E0B);

        int headerBottom = pageY + 39;
        g.fill(pageX + 4, headerBottom, pageX + pageW - 4, headerBottom + 1, 0xFFD97706);
        g.fill(pageX + 4, headerBottom + 1, pageX + pageW - 4, headerBottom + 2, 0xFFFDE68A);
        g.fill(marginX, headerBottom + 2, marginX + 1, pageY + pageH - 28, MARGIN_LINE);

        int listY = headerBottom + 4;
        if (!showHelp && !showRanks && practicing == null && !showMastered && !BienenHeft.getPracticeWords().isEmpty()) {
            // Subtle 1-line orientation strip: left = how to practice, right = what the 3 honeycombs mean
            g.text(this.font, "Klick auf ein Wort zum Üben", marginX + 6, listY + 1, MUTED_INK, false);
            String legend = "3 volle Waben = Kann ich!";
            int lw = this.font.width(legend);
            g.text(this.font, legend, pageX + pageW - lw - 12, listY + 1, MUTED_INK, false);
            listY += 11;
        }
        int listH = (pageY + pageH - 28) - listY;

        hoveredCooldownTip = null;
        if (showHelp) {
            renderHelpPage(g, listY, listH);
        } else if (showRanks) {
            renderRanksPage(g, listY, listH, bees);
        } else if (practicing != null) {
            renderPracticeView(g, listY, listH);
        } else {
            renderWordList(g, mouseX, mouseY, listY, listH);
        }

        // Render active bookmark tab + footer/practice widgets on top
        long nowMs = System.currentTimeMillis();
        if (exportBtn != null) {
            boolean recentlySaved = !exportStatusError && exportStatusMsg != null && nowMs < exportStatusUntilMs;
            exportBtn.setMessage(Component.literal(recentlySaved ? "✓ Gespeichert!" : "Übersicht .txt"));
        }
        for (var child : this.children()) {
            if (child instanceof BookmarkTabButton tab && !tab.isSelected()) continue;
            if (child instanceof Renderable r) {
                r.extractRenderState(g, mouseX, mouseY, partialTick);
            }
        }

        // Export status toast or hover tooltip directly above the export button
        if (exportBtn != null && exportStatusMsg != null && nowMs < exportStatusUntilMs) {
            int maxW = pageW - 24;
            String msg = this.font.plainSubstrByWidth(exportStatusMsg, maxW);
            int tw = this.font.width(msg) + 12;
            int tx = Math.max(pageX + 8, pageX + (pageW - tw) / 2);
            int ty = pageY + pageH - 44;
            int bg = exportStatusError ? 0xFFFEE2E2 : 0xFF2B2118;
            int border = exportStatusError ? 0xFFDC2626 : 0xFFF59E0B;
            int txtColor = exportStatusError ? 0xFF991B1B : 0xFFFEF08A;
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 16, bg, border);
            g.text(this.font, msg, tx + 6, ty + 4, txtColor, false);
        } else if (exportBtn != null && exportBtn.isHovered()) {
            String tip = "Lernübersicht speichern (Shift+Klick: Ordner öffnen)";
            int tw = this.font.width(tip) + 10;
            int tx = Math.min(this.width - tw - 6, Math.max(6, exportBtn.getX() + (exportBtn.getWidth() - tw) / 2));
            int ty = exportBtn.getY() - 18;
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 15, 0xFF2B2118, 0xFFF59E0B);
            g.text(this.font, tip, tx + 5, ty + 4, 0xFFFEF08A, false);
        }

        if (hoveredCooldownTip != null) {
            int tw = this.font.width(hoveredCooldownTip) + 10;
            int tx = Math.min(this.width - tw - 6, Math.max(6, hoveredCooldownX - tw / 2));
            int ty = Math.max(6, hoveredCooldownY - 18);
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 15, 0xFF2B2118, 0xFFF59E0B);
            g.text(this.font, hoveredCooldownTip, tx + 5, ty + 4, 0xFFFEF08A, false);
        }

        // Hover tooltip on rank pill showing progress toward next rank
        if (rankHover) {
            String nextRank = getNextRankName(bees);
            String tip = (nextRank == null)
                ? "Goldene Biene! (Klick für alle 8 Ränge)"
                : "Noch " + Math.max(1, rankRange[1] - bees) + " ★ bis „" + nextRank + "“ (Klick = alle Ränge)";
            int tw = this.font.width(tip) + 10;
            int tx = Math.min(this.width - tw - 6, Math.max(6, pillX + pillW - tw));
            int ty = barY + 7;
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 15, 0xFF2B2118, 0xFFF59E0B);
            g.text(this.font, tip, tx + 5, ty + 4, 0xFFFEF08A, false);
        }
    }

    private static final String[] ALL_RANK_NAMES = {
        "Kleine Biene", "Honigsammler", "Wort-Bienchen", "Honig-Profi",
        "Super-Biene", "Waben-Meister", "Schreib-Champion", "Goldene Biene"
    };
    private static final int[] ALL_RANK_GOALS = {0, 10, 30, 75, 150, 300, 600, 1000};

    private void renderRanksPage(GuiGraphicsExtractor g, int topY, int areaH, int bees) {
        int left = marginX + 8;
        int right = pageX + pageW - 10;
        int totalW = right - left;

        g.text(this.font, "Dein Bienenstock-Weg (8 Ränge)", left, topY + 3, 0xFF92400E, false);
        String starInfo = bees + " ★ gesammelt";
        g.text(this.font, starInfo, right - this.font.width(starInfo), topY + 3, TIP_GREEN, false);
        g.fill(left, topY + 14, right, topY + 15, RULE_LINE);

        int currentIdx = 0;
        for (int i = 0; i < ALL_RANK_GOALS.length; i++) {
            if (bees >= ALL_RANK_GOALS[i]) currentIdx = i;
        }

        int gapX = 8;
        int colW = (totalW - gapX) / 2;
        int rowH = 26;
        int gridTop = topY + 20;

        for (int i = 0; i < ALL_RANK_NAMES.length; i++) {
            int col = i / 4;
            int row = i % 4;
            int cx = left + col * (colW + gapX);
            int cy = gridTop + row * (rowH + 4);

            boolean reached = i < currentIdx;
            boolean current = i == currentIdx;
            int bg = current ? 0xFFFEF3C7 : (reached ? 0xFFEDF7EE : 0xFFF5EFE2);
            int border = current ? 0xFFD97706 : (reached ? 0xFF86C596 : 0xFFDCCCAE);
            HoneyUi.drawRoundedBox(g, cx, cy, colW, rowH, bg, border);

            String badge = reached ? "✓" : (current ? "★" : String.valueOf(i + 1));
            int badgeColor = reached ? TIP_GREEN : (current ? 0xFFB45309 : MUTED_INK);
            g.text(this.font, badge, cx + 6, cy + 5, badgeColor, false);

            String name = this.font.plainSubstrByWidth(ALL_RANK_NAMES[i], colW - 22);
            g.text(this.font, name, cx + 18, cy + 5, (reached || current) ? INK : MUTED_INK, false);

            String sub = current
                ? (i == ALL_RANK_NAMES.length - 1 ? "Höchster Rang!" : "Du bist hier! (" + bees + "/" + ALL_RANK_GOALS[i + 1] + " ★)")
                : (reached ? "Geschafft! (" + ALL_RANK_GOALS[i] + " ★)" : "Ab " + ALL_RANK_GOALS[i] + " ★");
            int subColor = current ? 0xFF92400E : (reached ? TIP_GREEN : MUTED_INK);
            g.text(this.font, this.font.plainSubstrByWidth(sub, colW - 22), cx + 18, cy + 15, subColor, false);
        }
    }

    private void renderHelpPage(GuiGraphicsExtractor g, int topY, int areaH) {
        int left = marginX + 10;
        int maxW = (pageX + pageW - 12) - left;

        g.text(this.font, "So klappt dein Bienen-Heft!", left, topY + 4, 0xFF92400E, false);
        g.fill(left, topY + 15, pageX + pageW - 12, topY + 16, RULE_LINE);

        // Step 1
        int y1 = topY + 22;
        g.text(this.font, "1. Wörter sammeln:", left, y1, INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("Verbesserte Wörter aus dem Chat landen hier.", maxW), left + 8, y1 + 11, MUTED_INK, false);

        // Step 2 (with live visual honeycombs!)
        int y2 = y1 + 28;
        g.text(this.font, "2. Honigwaben füllen:", left, y2, INK, false);
        int cellsX = left + this.font.width("2. Honigwaben füllen:") + 8;
        drawHoneycombCell(g, cellsX, y2 - 1, true);
        drawHoneycombCell(g, cellsX + 12, y2 - 1, true);
        drawHoneycombCell(g, cellsX + 24, y2 - 1, false);
        g.text(this.font, this.font.plainSubstrByWidth("Schreib ein Wort im Chat richtig oder klick auf Üben ›.", maxW), left + 8, y2 + 12, MUTED_INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("Kurze Denk-Pause zwischen den Waben — 3 volle = Kann ich!", maxW), left + 8, y2 + 22, TIP_GREEN, false);

        // Step 3 (Beehive ranks, clean-chat streak & Tab tip)
        int y3 = y2 + 39;
        g.text(this.font, "3. Bienchen & Ränge:", left, y3, INK, false);
        String ranks = "Kleine Biene -> Honigsammler -> Wort-Bienchen -> Super-Biene";
        g.text(this.font, this.font.plainSubstrByWidth(ranks, maxW), left + 8, y3 + 11, 0xFF92400E, false);
        g.text(this.font, this.font.plainSubstrByWidth("5 fehlerfreie Nachrichten im Chat = Extra-Bienchen!", maxW), left + 8, y3 + 22, TIP_GREEN, false);
        g.text(this.font, this.font.plainSubstrByWidth("Tipp: Mit Tab im Chat nimmst du direkt den untersten Vorschlag!", maxW), left + 8, y3 + 33, MUTED_INK, false);
    }

    private void renderPracticeView(GuiGraphicsExtractor g, int topY, int areaH) {
        int left = marginX + 14;
        int right = pageX + pageW - 12;

        // Title + live cooldown badge + 3 honeycomb cells
        g.text(this.font, "Schau – Merk – Tipp!", left, topY + 6, 0xFF92400E, false);
        int cellsX = right - 36;
        int filled = Math.min(3, practicing.timesMastered);
        for (int c = 0; c < 3; c++) {
            drawHoneycombCell(g, cellsX + c * 12, topY + 4, c < filled);
        }
        int liveCd = BienenHeft.remainingPracticeCooldownSeconds(practicing);
        if (liveCd > 0 && !practicing.isMastered()) {
            String cdTxt = "Denk-Pause: " + BienenHeft.formatCooldown(liveCd);
            int cdW = this.font.width(cdTxt) + 10;
            int cdX = cellsX - cdW - 8;
            HoneyUi.drawRoundedBox(g, cdX, topY + 2, cdW, 14, 0xFFF2EAD8, 0xFFD9C9AA);
            g.text(this.font, cdTxt, cdX + 5, topY + 5, 0xFF7C5A32, false);
        }

        // Target word card: visible in Phase 1 (Schau & Merk), covered once the child clicks into the input box!
        int cardY = topY + 22;
        int cardH = 36;
        if (practiceInput != null && (practiceInput.isFocused() || !practiceInput.getValue().isEmpty()) && !practicing.isMastered()) {
            practiceTypingStarted = true;
        }
        boolean peeking = System.currentTimeMillis() < peekUntilMs;
        boolean celebratingNow = practiceSuccess && System.currentTimeMillis() < celebrateUntilMs;
        boolean showWord = !practiceTypingStarted || peeking || celebratingNow || practicing.isMastered();

        if (practiceCheckBtn != null) {
            practiceCheckBtn.visible = practiceTypingStarted && !practicing.isMastered();
        }
        if (practicePeekBtn != null) {
            practicePeekBtn.visible = !showWord;
        }

        HoneyUi.drawRoundedBox(g, left, cardY, right - left, cardH, showWord ? 0xFFFFFBF0 : 0xFFFEF3C7, 0xFFD97706);

        if (showWord) {
            g.fill(left + 10, cardY + 25, right - 10, cardY + 26, RULE_LINE);
            int tx = left + 12;
            int ty = cardY + 13;
            String diffSource = (peeking && lastPracticeAttempt != null && !lastPracticeAttempt.isEmpty())
                ? lastPracticeAttempt
                : practicing.lastTypo;
            if (diffSource != null && !diffSource.isEmpty()) {
                for (WordDiff.Segment seg : heftCaseAwareDiff(diffSource, practicing.word)) {
                    int sw = this.font.width(seg.text());
                    if (seg.changed()) {
                        g.fill(tx - 1, ty - 1, tx + sw + 1, ty + 9, MARKER_BG);
                        g.text(this.font, seg.text(), tx, ty, MARKER_INK, false);
                    } else {
                        g.text(this.font, seg.text(), tx, ty, INK, false);
                    }
                    tx += sw;
                }
            } else {
                g.text(this.font, practicing.word, tx, ty, INK, false);
            }
        } else {
            int availW = (right - left) - 86;
            String hiddenMsg = "Verdeckt — tippe aus dem Kopf!";
            g.text(this.font, this.font.plainSubstrByWidth(hiddenMsg, availW), left + 12, cardY + 14, 0xFF92400E, false);
        }

        // Live feedback / countdown line below the input box
        int fbY = pageY + 140;
        if (practiceFeedback != null && !practiceFeedback.isEmpty()) {
            int fbColor = practiceSuccess ? TIP_GREEN : 0xFF9A3412;
            String fit = this.font.plainSubstrByWidth(practiceFeedback, right - left);
            g.text(this.font, fit, left, fbY, fbColor, false);
        } else if (liveCd > 0 && !practicing.isMastered()) {
            String waitHint = (practicing.timesMastered == BienenHeft.MASTERY_GOAL - 1)
                ? "Kurze Denk-Pause (" + BienenHeft.formatCooldown(liveCd) + ") vor der letzten Wabe — so merkst du es dir!"
                : "Kurze Denk-Pause (" + BienenHeft.formatCooldown(liveCd) + ") bis zur nächsten Wabe — üb gern ein anderes Wort!";
            g.text(this.font, this.font.plainSubstrByWidth(waitHint, right - left), left, fbY, MUTED_INK, false);
        } else {
            g.text(this.font, "Tippe das Wort ein und drücke Enter!", left, fbY, MUTED_INK, false);
        }
    }

    /**
     * Highlights both inner spelling differences AND a missed initial capital letter ("[H][ä]user" for "heuser"),
     * because the Bienen-Heft teaches exact noun capitalization.
     */
    private static List<WordDiff.Segment> heftCaseAwareDiff(String source, String target) {
        List<WordDiff.Segment> base = WordDiff.diff(source, target);
        if (base.isEmpty() || source == null || source.isEmpty() || target == null || target.isEmpty()) {
            return base;
        }
        if (Character.isLowerCase(source.charAt(0)) && Character.isUpperCase(target.charAt(0))) {
            WordDiff.Segment first = base.get(0);
            if (!first.changed() && !first.text().isEmpty()) {
                List<WordDiff.Segment> out = new ArrayList<>(base.size() + 1);
                out.add(new WordDiff.Segment(first.text().substring(0, 1), true));
                if (first.text().length() > 1) {
                    out.add(new WordDiff.Segment(first.text().substring(1), false));
                }
                for (int i = 1; i < base.size(); i++) out.add(base.get(i));
                return out;
            }
        }
        return base;
    }

    private void renderWordList(GuiGraphicsExtractor g, int mouseX, int mouseY, int listY, int listH) {
        dismissRects.clear();
        rowRects.clear();

        List<BienenHeft.WordEntry> entries = showMastered
            ? BienenHeft.getMasteredWords()
            : BienenHeft.getPracticeWords();

        if (entries.isEmpty()) {
            for (int ly = listY + 16; ly < listY + listH - 8; ly += 24) {
                g.fill(pageX + 8, ly, pageX + pageW - 10, ly + 1, RULE_LINE);
            }
            String emptyMsg;
            if (showMastered) {
                emptyMsg = "Schreib ein Wort 3-mal richtig, dann füllen sich alle 3 Waben!";
            } else if (!BienenHeft.getMasteredWords().isEmpty()) {
                emptyMsg = "Super! Alle Wörter geschafft — schau bei „Kann ich schon“!";
            } else {
                emptyMsg = "Dein Heft ist noch ganz frisch! Schreib einfach im Chat los.";
            }
            String fit = this.font.plainSubstrByWidth(emptyMsg, pageW - 36);
            g.text(this.font, fit, pageX + (pageW - this.font.width(fit)) / 2 + 4, listY + listH / 2 - 4, MUTED_INK, false);
            return;
        }

        int rowH = 26;
        int visibleRows = Math.max(1, listH / rowH);
        int maxScroll = Math.max(0, entries.size() - visibleRows);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        int rightPad = maxScroll > 0 ? 14 : 8;
        int y = listY;
        String combTooltip = null;
        for (int i = scrollOffset; i < Math.min(entries.size(), scrollOffset + visibleRows); i++) {
            BienenHeft.WordEntry e = entries.get(i);
            int rowLeft = marginX + 2;
            int rowRight = pageX + pageW - rightPad;
            boolean rowHover = !showMastered && mouseX >= rowLeft && mouseX <= rowRight - 16 && mouseY >= y && mouseY < y + rowH - 1;
            if (rowHover) {
                g.fill(rowLeft, y + 1, rowRight, y + rowH - 2, ROW_HOVER_BG);
            }

            // Single clean blue school-notebook line right beneath the word & badge
            g.fill(pageX + 8, y + 22, rowRight, y + 23, RULE_LINE);

            // Correct word ONLY, resting naturally on the blue line with yellow highlighter
            int tx = marginX + 6;
            int textY = y + 9;
            if (!showMastered && e.lastTypo != null && !e.lastTypo.isEmpty()) {
                for (WordDiff.Segment seg : heftCaseAwareDiff(e.lastTypo, e.word)) {
                    int sw = this.font.width(seg.text());
                    if (seg.changed()) {
                        g.fill(tx - 1, textY - 1, tx + sw + 1, textY + 9, MARKER_BG);
                        g.text(this.font, seg.text(), tx, textY, MARKER_INK, false);
                    } else {
                        g.text(this.font, seg.text(), tx, textY, INK, false);
                    }
                    tx += sw;
                }
            } else {
                g.text(this.font, e.word, tx, textY, INK, false);
            }

            // Right side: Übungswörter = 2-click safe dismiss (× -> "Weg?"); Kann ich schon = friendly "Nochmal" retry button
            int rightEdge = rowRight - 4;
            if (!showMastered) {
                boolean confirmDel = e.word.equalsIgnoreCase(pendingDeleteWord);
                if (confirmDel) {
                    String delLbl = "Weg?";
                    int dw = this.font.width(delLbl) + 8;
                    int dx = rightEdge - dw;
                    int dy = y + 4;
                    boolean dHover = mouseX >= dx && mouseX <= dx + dw && mouseY >= dy && mouseY <= dy + 16;
                    HoneyUi.drawRoundedBox(g, dx, dy, dw, 16, dHover ? 0xFFFECACA : 0xFFFEE2E2, 0xFFDC2626);
                    g.text(this.font, delLbl, dx + 4, dy + 4, 0xFF991B1B, false);
                    dismissRects.add(new HitRect(dx, dy, dw, 16, e));
                    rowRects.add(new HitRect(rowLeft, y, (dx - 4) - rowLeft, rowH - 1, e));
                    rightEdge = dx - 6;
                } else {
                    int dx = rightEdge - 10;
                    int dy = y + 8;
                    boolean xHover = mouseX >= dx - 2 && mouseX <= dx + 10 && mouseY >= dy - 2 && mouseY <= dy + 10;
                    g.text(this.font, "×", dx + 1, dy, xHover ? 0xFFB91C1C : 0xFFA89984, false);
                    dismissRects.add(new HitRect(dx - 2, dy - 2, 12, 12, e));
                    rowRects.add(new HitRect(rowLeft, y, (dx - 4) - rowLeft, rowH - 1, e));
                    rightEdge = dx - 8;
                }
            } else {
                String retryLbl = "Nochmal";
                int rw = this.font.width(retryLbl) + 10;
                int rx = rightEdge - rw;
                int ry = y + 3;
                int rh = 18;
                boolean rHover = mouseX >= rx && mouseX <= rx + rw && mouseY >= ry && mouseY <= ry + rh;
                HoneyUi.drawRoundedBox(g, rx, ry, rw, rh,
                    rHover ? 0xFFFEF3C7 : 0xFFFAF1DC,
                    rHover ? 0xFFD97706 : 0xFFE2CCA2);
                g.text(this.font, retryLbl, rx + 5, ry + 5, rHover ? 0xFF92400E : 0xFF7C5A32, false);
                if (rHover) {
                    hoveredCooldownTip = "Nochmal üben (deine Bienchen bleiben!)";
                    hoveredCooldownX = rx + rw / 2;
                    hoveredCooldownY = ry;
                }
                dismissRects.add(new HitRect(rx, ry, rw, rh, e));
                rightEdge = rx - 6;
            }

            int cellsTotalW = 3 * 9 + 2 * 3;
            int cooldownSec = showMastered ? 0 : BienenHeft.remainingPracticeCooldownSeconds(e);
            boolean almostDone = !showMastered && cooldownSec == 0 && e.timesMastered == BienenHeft.MASTERY_GOAL - 1;
            String actLbl = showMastered
                ? "Kann ich!"
                : (cooldownSec > 0 ? "Pause " + BienenHeft.formatCooldown(cooldownSec) : (almostDone ? "Noch 1! ›" : "Üben ›"));
            int aw = this.font.width(actLbl);
            int badgePadX = 6;
            int gapLblCells = 6;
            int badgeW = badgePadX + aw + gapLblCells + cellsTotalW + badgePadX;
            int badgeX = rightEdge - badgeW;
            int badgeY = y + 3;
            int badgeH = 18;
            if (cooldownSec > 0 && mouseX >= badgeX && mouseX <= badgeX + badgeW && mouseY >= badgeY && mouseY <= badgeY + badgeH) {
                hoveredCooldownTip = "Denk-Pause (" + BienenHeft.formatCooldown(cooldownSec) + ") — so bleibt das Wort wirklich im Kopf!";
                hoveredCooldownX = badgeX + badgeW / 2;
                hoveredCooldownY = badgeY;
            }
            int badgeBg = showMastered ? 0xFFEAF4EC
                : (cooldownSec > 0 ? 0xFFF2EAD8 : (rowHover || almostDone ? 0xFFFEF3C7 : 0xFFFAF1DC));
            int badgeBorder = showMastered ? 0xFFA7D7B2
                : (cooldownSec > 0 ? 0xFFD9C9AA : (rowHover ? 0xFFD97706 : (almostDone ? 0xFFE09F24 : 0xFFE2CCA2)));
            HoneyUi.drawRoundedBox(g, badgeX, badgeY, badgeW, badgeH, badgeBg, badgeBorder);

            int lblColor = showMastered ? TIP_GREEN
                : (cooldownSec > 0 ? MUTED_INK : (rowHover || almostDone ? 0xFF92400E : 0xFF7C5A32));
            g.text(this.font, actLbl, badgeX + badgePadX, badgeY + 5, lblColor, false);

            int cellStartX = badgeX + badgePadX + aw + gapLblCells;
            int filledCount = Math.min(3, e.timesMastered);
            for (int c = 0; c < 3; c++) {
                drawHoneycombCell(g, cellStartX + c * 12, badgeY + 4, c < filledCount);
            }
            if (mouseX >= cellStartX - 2 && mouseX <= cellStartX + cellsTotalW + 2 && mouseY >= badgeY && mouseY <= badgeY + badgeH) {
                int remaining = Math.max(0, BienenHeft.MASTERY_GOAL - filledCount);
                combTooltip = remaining == 0
                    ? "Alle 3 Honigwaben voll — super!"
                    : filledCount + " von 3 Honigwaben voll — noch " + remaining + "× richtig schreiben!";
            }

            y += rowH;
        }

        // Fill remaining blank notebook lines below so the page feels like a real school notebook
        for (int ly = y + 22; ly < listY + listH - 2; ly += rowH) {
            g.fill(pageX + 8, ly, pageX + pageW - rightPad, ly + 1, RULE_LINE);
        }

        if (maxScroll > 0) {
            scrollTrackX = pageX + pageW - 10;
            scrollTrackY = listY + 2;
            scrollTrackH = listH - 4;
            lastMaxScroll = maxScroll;
            scrollThumbH = Math.max(18, (int) ((double) visibleRows / entries.size() * scrollTrackH));
            scrollThumbY = scrollTrackY + (int) ((double) scrollOffset / maxScroll * (scrollTrackH - scrollThumbH));
            boolean barHover = draggingScrollbar || (mouseX >= scrollTrackX - 3 && mouseX <= scrollTrackX + 9
                && mouseY >= scrollTrackY && mouseY <= scrollTrackY + scrollTrackH);
            g.fill(scrollTrackX, scrollTrackY, scrollTrackX + 6, scrollTrackY + scrollTrackH, PAGE_STACK);
            g.fill(scrollTrackX, scrollThumbY, scrollTrackX + 6, scrollThumbY + scrollThumbH,
                barHover ? 0xFFF59E0B : 0xFFD97706);
        } else {
            lastMaxScroll = 0;
            draggingScrollbar = false;
        }

        if (combTooltip != null) {
            int tw = this.font.width(combTooltip) + 12;
            int tx = Math.max(4, Math.min(mouseX - tw + 10, this.width - tw - 4));
            int ty = Math.max(4, mouseY - 22);
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 17, 0xEE262017, 0xFFF59E0B);
            g.text(this.font, combTooltip, tx + 6, ty + 5, 0xFFFDE047, false);
        }
    }

    private static void drawHoneyDrips(GuiGraphicsExtractor g, int px, int py, int pw) {
        g.fill(px, py, px + pw, py + 2, 0xFFF59E0B);
        g.fill(px, py + 2, px + pw, py + 3, 0xFFB45309);
        int[] heights = {4, 3, 5, 3, 4, 5, 3, 4, 3, 5, 4, 3};
        int idx = 0;
        for (int dx = px + 18; dx < px + pw - 14; dx += 28) {
            int dh = heights[idx++ % heights.length];
            g.fill(dx, py + 2, dx + 4, py + 2 + dh, 0xFFF59E0B);
            g.fill(dx + 1, py + 2 + dh, dx + 3, py + 3 + dh, 0xFFB45309);
            g.fill(dx + 1, py + 3, dx + 2, py + 4, 0xFFFDE68A);
        }
    }

    private static void drawSpiralRings(GuiGraphicsExtractor g, int bx, int px, int py, int ph) {
        for (int ry = py + 16; ry < py + ph - 16; ry += 30) {
            g.fill(px + 3, ry, px + 7, ry + 4, 0xFF5C4028);
            g.fill(bx - 3, ry + 1, px + 5, ry + 3, 0xFF78716C);
            g.fill(bx - 3, ry + 1, px + 5, ry + 2, 0xFFD6D3D1);
            g.fill(bx - 2, ry + 3, px + 4, ry + 4, 0x44000000);
        }
    }

    private static void drawHoneycombCell(GuiGraphicsExtractor g, int x, int y, boolean filled) {
        int border = filled ? 0xFFB45309 : 0xFFC4B08E;
        int fill = filled ? 0xFFF59E0B : 0xFFF3E7CC;
        g.fill(x + 3, y, x + 6, y + 1, border);
        g.fill(x + 1, y + 1, x + 8, y + 2, border);
        g.fill(x + 3, y + 1, x + 6, y + 2, fill);
        g.fill(x, y + 2, x + 9, y + 8, border);
        g.fill(x + 1, y + 2, x + 8, y + 8, fill);
        g.fill(x + 1, y + 8, x + 8, y + 9, border);
        g.fill(x + 3, y + 8, x + 6, y + 9, fill);
        g.fill(x + 3, y + 9, x + 6, y + 10, border);
        if (filled) {
            g.fill(x + 1, y + 6, x + 8, y + 8, 0xFFD97706);
            g.fill(x + 2, y + 2, x + 4, y + 3, 0xFFFEF08A);
            g.fill(x + 2, y + 3, x + 3, y + 4, 0xFFFEF08A);
        }
    }

    private static int getRankIndex(int bees) {
        int idx = 0;
        for (int i = 0; i < ALL_RANK_GOALS.length; i++) {
            if (bees >= ALL_RANK_GOALS[i]) idx = i;
        }
        return idx;
    }

    private static String getBeeRank(int bees) {
        return ALL_RANK_NAMES[getRankIndex(bees)];
    }

    private static int[] getRankBounds(int bees) {
        int idx = getRankIndex(bees);
        int min = ALL_RANK_GOALS[idx];
        int max = (idx + 1 < ALL_RANK_GOALS.length) ? ALL_RANK_GOALS[idx + 1] : min;
        return new int[]{min, max};
    }

    private static String getNextRankName(int bees) {
        int idx = getRankIndex(bees);
        return (idx + 1 < ALL_RANK_NAMES.length) ? ALL_RANK_NAMES[idx + 1] : null;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (practicing != null && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            checkPracticeAttempt();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
            && event.x() >= rankPillX && event.x() <= rankPillX + rankPillW
            && event.y() >= rankPillY && event.y() <= rankPillY + rankPillH) {
            showRanks = !showRanks;
            showHelp = false;
            practicing = null;
            this.init();
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && practicing == null && !showHelp && !showRanks) {
            // Grab or click anywhere on the scrollbar track
            if (lastMaxScroll > 0
                && event.x() >= scrollTrackX - 3 && event.x() <= scrollTrackX + 9
                && event.y() >= scrollTrackY && event.y() <= scrollTrackY + scrollTrackH) {
                draggingScrollbar = true;
                if (event.y() >= scrollThumbY && event.y() <= scrollThumbY + scrollThumbH) {
                    scrollDragOffsetY = event.y() - scrollThumbY;
                } else {
                    scrollDragOffsetY = scrollThumbH / 2.0;
                    updateScrollFromMouseY(event.y());
                }
                return true;
            }
            for (HitRect d : dismissRects) {
                if (d.contains(event.x(), event.y())) {
                    if (showMastered) {
                        BienenHeft.resetWordForPractice(d.entry.word);
                        pendingDeleteWord = null;
                        updateTabStates();
                    } else if (d.entry.word.equalsIgnoreCase(pendingDeleteWord)) {
                        BienenHeft.removeWord(d.entry.word);
                        pendingDeleteWord = null;
                        updateTabStates();
                    } else {
                        pendingDeleteWord = d.entry.word;
                    }
                    return true;
                }
            }
            pendingDeleteWord = null;
            for (HitRect r : rowRects) {
                if (r.contains(event.x(), event.y())) {
                    startPractice(r.entry);
                    return true;
                }
            }
        } else {
            pendingDeleteWord = null;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void updateScrollFromMouseY(double mouseY) {
        if (lastMaxScroll <= 0) return;
        int travel = Math.max(1, scrollTrackH - scrollThumbH);
        double rel = (mouseY - scrollDragOffsetY - scrollTrackY) / travel;
        int next = (int) Math.round(rel * lastMaxScroll);
        scrollOffset = Math.max(0, Math.min(lastMaxScroll, next));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingScrollbar && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            updateScrollFromMouseY(event.y());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingScrollbar && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (practicing == null) {
            if (scrollY > 0) scrollOffset = Math.max(0, scrollOffset - 1);
            else if (scrollY < 0) scrollOffset++;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        // Esc steps back out of sub-views (practice / help / ranks) before closing the entire notebook!
        if (practicing != null || showHelp || showRanks) {
            practicing = null;
            showHelp = false;
            showRanks = false;
            this.init();
            return;
        }
        this.minecraft.gui.setScreen(this.parent);
    }

    private static final class BookmarkTabButton extends AbstractButton {
        private final int pageTopY;
        private final int stripeColor;
        private final Runnable onPressAction;
        private boolean selected;

        BookmarkTabButton(int x, int pageTopY, int w, int stripeColor, Component label, Runnable onPressAction) {
            super(x, pageTopY - 22, w, 23, label);
            this.pageTopY = pageTopY;
            this.stripeColor = stripeColor;
            this.onPressAction = onPressAction;
        }

        void setSelected(boolean selected) {
            this.selected = selected;
            this.setY(selected ? pageTopY - 23 : pageTopY - 19);
            this.setHeight(selected ? 24 : 19);
        }

        boolean isSelected() {
            return selected;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (onPressAction != null) onPressAction.run();
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hover = this.isHoveredOrFocused();

            if (selected) {
                g.fill(x + 1, y + 1, x + w - 1, y + h, PAPER_BG);
                g.fill(x + 1, y, x + w - 1, y + 1, 0xFF78350F);
                g.fill(x, y + 1, x + 1, y + h, 0xFF78350F);
                g.fill(x + w - 1, y + 1, x + w, y + h, 0xFF78350F);
                g.fill(x + 1, y + 1, x + w - 1, y + 4, stripeColor);
            } else {
                int bg = hover ? 0xFFEFE3C8 : PAGE_STACK;
                g.fill(x + 1, y + 1, x + w - 1, y + h, bg);
                g.fill(x + 1, y, x + w - 1, y + 1, 0xFFB89F78);
                g.fill(x, y + 1, x + 1, y + h, 0xFFB89F78);
                g.fill(x + w - 1, y + 1, x + w, y + h, 0xFFB89F78);
            }

            Font font = Minecraft.getInstance().font;
            int textColor = selected ? INK : MUTED_INK;
            int ty = selected ? (y + 9) : (y + 6);
            g.text(font, this.getMessage(), x + (w - font.width(this.getMessage())) / 2, ty, textColor, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private static final class PaperButton extends AbstractButton {
        private final boolean primary;
        private final java.util.function.Consumer<InputWithModifiers> onPressAction;

        PaperButton(int x, int y, int w, int h, Component label, boolean primary, Runnable onPressAction) {
            this(x, y, w, h, label, primary, input -> {
                if (onPressAction != null) onPressAction.run();
            });
        }

        PaperButton(int x, int y, int w, int h, Component label, boolean primary, java.util.function.Consumer<InputWithModifiers> onPressAction) {
            super(x, y, w, h, label);
            this.primary = primary;
            this.onPressAction = onPressAction;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (onPressAction != null) onPressAction.accept(input);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hover = this.isHoveredOrFocused();
            int bg = primary ? (hover ? 0xFFFBBF24 : 0xFFF59E0B) : (hover ? 0xFFE5D2AE : 0xFFEDE0C4);
            int border = primary ? 0xFF92400E : 0xFFB89F78;
            int textColor = primary ? INK : 0xFF4A3728;
            HoneyUi.drawRoundedBox(g, x, y, w, h, bg, border);

            Font font = Minecraft.getInstance().font;
            g.text(font, this.getMessage(), x + (w - font.width(this.getMessage())) / 2, y + (h - 8) / 2, textColor, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }
}
