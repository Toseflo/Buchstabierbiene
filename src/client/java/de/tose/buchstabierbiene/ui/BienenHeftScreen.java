package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BienenHeft;
import de.tose.buchstabierbiene.LearnerProfileStore;
import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ModConfigScreen;
import de.tose.buchstabierbiene.core.ClozeTrainer;
import de.tose.buchstabierbiene.core.LearnerProfile;
import de.tose.buchstabierbiene.core.ProgressStats;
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
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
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

    // Sky-blue Training accent & calm warm feedback palette (matches the cream school-notebook paper)
    private static final int TRAINING_STRIPE = 0xFF38BDF8;
    private static final int TIP_CARD_BG = 0xFFEEF7FD;
    private static final int TIP_CARD_BORDER = 0xFF7DD3FC;
    private static final int TIP_CARD_INK = 0xFF0C4A6E;
    private static final int CHAT_TAG_BG = 0xFFE0F2FE;
    private static final int CHAT_TAG_BORDER = 0xFF38BDF8;
    private static final int CHAT_TAG_INK = 0xFF0369A1;
    private static final int WRONG_HINT_BG = 0xFFFFF7ED;
    private static final int WRONG_HINT_BORDER = 0xFFF59E0B;
    private static final int WRONG_HINT_INK = 0xFF9A3412;
    private static final int SOLVED_BG = 0xFFDCFCE7;
    private static final int SOLVED_BORDER = 0xFF22C55E;
    private static final int PROGRESS_STRIPE = 0xFFA855F7;
    private static final int UNSOLVED_BLANK_PILL_W = 26;

    private enum HeftTab { TRAINING, WORDS, PROGRESS }

    private enum WordFilter { PRACTICE, MASTERED }

    private enum TrainingFilter {
        ALL("Alle"),
        PAIRS("Wort-Paare"),
        SOUND("Lautregeln");

        final String label;

        TrainingFilter(String label) {
            this.label = label;
        }
    }

    private record HitRect(int x, int y, int w, int h, BienenHeft.WordEntry entry) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record RuleHitRect(int x, int y, int w, int h, ClozeTrainer.RuleInfo rule) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record FilterHitRect(int x, int y, int w, int h, TrainingFilter filter) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record RangeHitRect(int x, int y, int w, int h, ProgressStats.Range range) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record MetricHitRect(int x, int y, int w, int h, ProgressStats.ChartMetric metric) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record WordFilterHitRect(int x, int y, int w, int h, WordFilter filter) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record TipCardHitRect(int x, int y, int w, int h, int tier) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final Screen parent;
    private HeftTab activeTab = HeftTab.TRAINING;
    private WordFilter wordFilter = WordFilter.PRACTICE;
    private TrainingFilter trainingFilter = TrainingFilter.ALL;
    private ProgressStats.Range progressRange = ProgressStats.Range.WEEK_7D;
    private ProgressStats.ChartMetric progressMetric = ProgressStats.ChartMetric.ACCURACY;
    private boolean showHelp = false;
    private boolean showRanks = false;
    private boolean showStripes = false;
    private int selectedTipDetailTier = 0;
    private String pendingDeleteWord = null;
    private int scrollOffset = 0;
    private int rankPillX, rankPillY, rankPillW, rankPillH;
    private int stripesCardX, stripesCardY, stripesCardW, stripesCardH;
    private String hoveredCooldownTip = null;
    private int hoveredCooldownX = 0, hoveredCooldownY = 0;
    private String progressTooltip = null;
    private int progressTooltipX = 0, progressTooltipY = 0;

    // Optional "Schau - Merk - Tipp!" practice state
    private BienenHeft.WordEntry practicing = null;
    private EditBox practiceInput = null;
    private long peekUntilMs = 0L;
    private String practiceFeedback = null;
    private String lastPracticeAttempt = null;
    private boolean practiceSuccess = false;
    private long celebrateUntilMs = 0L;

    // Cloze ("Lückentext") & single-rule training session state
    private boolean inClozeSession = false;
    private boolean clozeIsSingleRule = false;
    private String clozeSingleRuleId = null;
    private ClozeTrainer.RuleInfo clozeSingleRuleInfo = null;
    private List<ClozeTrainer.ClozeQuestion> clozeQuestions = List.of();
    private int clozeIndex = 0;
    private int clozeFirstTryCorrect = 0;
    private boolean clozeCurrentHadMistake = false;
    private boolean clozeCurrentSolved = false;
    private boolean clozeShowTip = false;
    private String clozeFeedback = null;
    private boolean clozeFeedbackPositive = false;
    private final Set<Integer> clozeWrongOptionIndices = new HashSet<>();
    private boolean clozeFinished = false;
    private int clozeBeesAwarded = 0;
    private boolean clozeShowMasterCombOnSummary = false;
    private String clozeSummaryNote = null;
    private final Random clozeRng = new Random();

    private int bookX, bookY, bookW, bookH;
    private int pageX, pageY, pageW, pageH, marginX;
    private int scrollTrackX, scrollTrackY, scrollTrackH, scrollThumbY, scrollThumbH, lastMaxScroll;
    private boolean draggingScrollbar = false;
    private double scrollDragOffsetY = 0.0;

    private BookmarkTabButton trainingTab;
    private BookmarkTabButton wordsTab;
    private BookmarkTabButton progressTab;
    private PaperButton practiceCheckBtn;
    private PaperButton practicePeekBtn;
    private PaperButton exportBtn;
    private PaperButton wordsBtn;
    private PaperButton clozeTipBtn;
    private PaperButton clozeNextBtn;
    private final List<ClozeOptionButton> clozeOptionButtons = new ArrayList<>();
    private String exportStatusMsg = null;
    private boolean exportStatusError = false;
    private long exportStatusUntilMs = 0L;
    private boolean practiceTypingStarted = false;
    private final List<HitRect> dismissRects = new ArrayList<>();
    private final List<HitRect> rowRects = new ArrayList<>();
    private final List<RuleHitRect> ruleRowRects = new ArrayList<>();
    private final List<FilterHitRect> trainingFilterRects = new ArrayList<>();
    private final List<WordFilterHitRect> wordFilterRects = new ArrayList<>();
    private final List<TipCardHitRect> tipCardRects = new ArrayList<>();
    private final List<RangeHitRect> progressRangeRects = new ArrayList<>();
    private final List<MetricHitRect> metricCardRects = new ArrayList<>();

    public BienenHeftScreen(Screen parent) {
        this(parent, null);
    }

    /** Opens "Mein Bienen-Heft" directly on the Training tab. */
    public static BienenHeftScreen openTrainingTab(Screen parent) {
        BienenHeftScreen s = new BienenHeftScreen(parent, null);
        s.activeTab = HeftTab.TRAINING;
        return s;
    }

    /** Opens "Mein Bienen-Heft" directly on the Wörter tab (Zum Üben / Kann ich). */
    public static BienenHeftScreen openWordsTab(Screen parent) {
        BienenHeftScreen s = new BienenHeftScreen(parent, null);
        s.activeTab = HeftTab.WORDS;
        s.wordFilter = WordFilter.PRACTICE;
        return s;
    }

    /** Opens "Mein Bienen-Heft" directly on the Fortschritt tab with the requested range and metric. */
    public static BienenHeftScreen openProgressTab(Screen parent, ProgressStats.Range range, ProgressStats.ChartMetric metric) {
        BienenHeftScreen s = new BienenHeftScreen(parent, null);
        s.activeTab = HeftTab.PROGRESS;
        s.progressRange = range != null ? range : ProgressStats.Range.WEEK_7D;
        s.progressMetric = metric != null ? metric : ProgressStats.ChartMetric.ACCURACY;
        return s;
    }

    /** Opens "Mein Bienen-Heft" directly on the kid-friendly "Was deine Biene im Chat prüft" info page. */
    public static BienenHeftScreen openStripesInfo(Screen parent) {
        BienenHeftScreen s = new BienenHeftScreen(parent, null);
        s.activeTab = HeftTab.PROGRESS;
        s.showStripes = true;
        return s;
    }

    public BienenHeftScreen(Screen parent, String initialRuleId) {
        super(Component.literal("Mein Bienen-Heft"));
        this.parent = parent;
        if (initialRuleId != null) {
            ClozeTrainer.findRule(initialRuleId).ifPresent(rule -> {
                int level = BienenHeft.getRuleLevel(rule.id());
                int count = BienenHeft.sentencesForRuleLevel(level);
                List<ClozeTrainer.ClozeQuestion> qs = ClozeTrainer.buildRulePractice(
                    rule.id(), count, ModConfig.get().swissGerman, this.clozeRng
                );
                if (!qs.isEmpty()) {
                    this.activeTab = HeftTab.TRAINING;
                    beginClozeSession(true, rule.id(), qs);
                }
            });
        }
    }

    @Override
    protected void init() {
        this.clearWidgets();
        clozeOptionButtons.clear();
        clozeTipBtn = null;
        clozeNextBtn = null;
        wordsBtn = null;

        bookW = Math.min(404, this.width - 28);
        bookH = Math.min(296, this.height - 34);
        bookX = (this.width - bookW) / 2;
        bookY = Math.max(24, (this.height - bookH) / 2 + 8);

        pageX = bookX + 12;
        pageY = bookY + 3;
        pageW = bookW - 18;
        pageH = bookH - 9;
        marginX = pageX + 14;

        // 3 clean, spacious bookmark tabs above the notebook: Training | Wörter | Fortschritt
        int availTabW = pageW - 12;
        int tabGap = 4;
        int netTabW = Math.max(120, availTabW - tabGap * 2);
        int tab1W = netTabW / 3;
        int tab2W = netTabW / 3;
        int tab3W = netTabW - tab1W - tab2W;
        int tabStartX = pageX + 6;

        trainingTab = this.addRenderableWidget(new BookmarkTabButton(
            tabStartX, pageY, tab1W, TRAINING_STRIPE,
            Component.empty(),
            () -> {
                activeTab = HeftTab.TRAINING;
                showHelp = false;
                showRanks = false;
                showStripes = false;
                selectedTipDetailTier = 0;
                practicing = null;
                inClozeSession = false;
                scrollOffset = 0;
                this.init();
            }
        ));
        wordsTab = this.addRenderableWidget(new BookmarkTabButton(
            tabStartX + tab1W + tabGap, pageY, tab2W, 0xFFF59E0B,
            Component.empty(),
            () -> {
                activeTab = HeftTab.WORDS;
                showHelp = false;
                showRanks = false;
                showStripes = false;
                selectedTipDetailTier = 0;
                practicing = null;
                inClozeSession = false;
                scrollOffset = 0;
                this.init();
            }
        ));
        progressTab = this.addRenderableWidget(new BookmarkTabButton(
            tabStartX + tab1W + tabGap + tab2W + tabGap, pageY, tab3W, PROGRESS_STRIPE,
            Component.empty(),
            () -> {
                activeTab = HeftTab.PROGRESS;
                showHelp = false;
                showRanks = false;
                showStripes = false;
                selectedTipDetailTier = 0;
                practicing = null;
                inClozeSession = false;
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
                showStripes = false;
                selectedTipDetailTier = 0;
                practicing = null;
                inClozeSession = false;
                this.init();
            }
        ));

        int footerY = pageY + pageH - 24;

        if (showHelp || showRanks || showStripes) {
            practiceInput = null;
            exportBtn = null;
            this.addRenderableWidget(new PaperButton(
                marginX + 4, footerY, 108, 20,
                Component.literal("Einstellungen"), false,
                () -> this.minecraft.gui.setScreen(new ModConfigScreen(this))
            ));
            this.addRenderableWidget(new PaperButton(
                pageX + pageW - 114, footerY, 104, 20,
                Component.literal((showRanks || showStripes) ? (selectedTipDetailTier > 0 ? "‹ Alle 3" : "‹ Zurück") : "Verstanden!"), true,
                () -> {
                    if (showStripes && selectedTipDetailTier > 0) {
                        selectedTipDetailTier = 0;
                        this.init();
                        return;
                    }
                    showHelp = false;
                    showRanks = false;
                    showStripes = false;
                selectedTipDetailTier = 0;
                    selectedTipDetailTier = 0;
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
        } else if (inClozeSession) {
            practiceInput = null;
            practiceCheckBtn = null;
            practicePeekBtn = null;
            exportBtn = null;
            practiceTypingStarted = false;

            int contentLeft = marginX + 8;
            int contentRight = pageX + pageW - 10;
            int contentW = contentRight - contentLeft;
            int listY = pageY + 43;

            if (!clozeFinished && clozeIndex < clozeQuestions.size()) {
                ClozeTrainer.ClozeQuestion q = clozeQuestions.get(clozeIndex);

                // Collapsible [ Merk-Tipp ] button (open by default on honeycomb 0 or gentle review for single-rule)
                boolean tipAlwaysOpen = clozeIsSingleRule
                    && (BienenHeft.getRuleHoneycombs(clozeSingleRuleId) == 0 || BienenHeft.getRuleNeedsReview(clozeSingleRuleId));
                if (!tipAlwaysOpen) {
                    clozeTipBtn = this.addRenderableWidget(new PaperButton(
                        contentRight - 68, listY + 1, 68, 16,
                        Component.literal(clozeShowTip ? "Tipp aus" : "Merk-Tipp"), false,
                        () -> {
                            clozeShowTip = !clozeShowTip;
                            if (clozeTipBtn != null) {
                                clozeTipBtn.setMessage(Component.literal(clozeShowTip ? "Tipp aus" : "Merk-Tipp"));
                            }
                        }
                    ));
                }

                // 2–3 large paper choice buttons near bottom of content area (also reachable via keys 1/2/3)
                List<String> opts = q.options();
                int n = opts.size();
                int optGap = 8;
                int optW = (contentW - optGap * Math.max(0, n - 1)) / Math.max(1, n);
                int optH = 24;
                int optY = pageY + pageH - 54;
                for (int i = 0; i < n; i++) {
                    final int idx = i;
                    int ox = contentLeft + i * (optW + optGap);
                    ClozeOptionButton btn = new ClozeOptionButton(
                        ox, optY, optW, optH, idx, opts.get(idx),
                        () -> handleClozeOptionSelected(idx)
                    );
                    btn.active = !clozeCurrentSolved && !clozeWrongOptionIndices.contains(idx);
                    this.addRenderableWidget(btn);
                    clozeOptionButtons.add(btn);
                }

                this.addRenderableWidget(new PaperButton(
                    marginX + 4, footerY, 88, 20,
                    Component.literal("‹ Zurück"), false,
                    () -> {
                        inClozeSession = false;
                        this.init();
                    }
                ));

                boolean isLast = (clozeIndex + 1 >= clozeQuestions.size());
                clozeNextBtn = this.addRenderableWidget(new PaperButton(
                    pageX + pageW - 114, footerY, 104, 20,
                    Component.literal(isLast ? "Ergebnis ›" : "Weiter ›"), true,
                    this::advanceClozeQuestion
                ));
                clozeNextBtn.visible = clozeCurrentSolved;
            } else {
                // Completion summary footer: [ ‹ Zurück ] and [ Nochmal ]
                this.addRenderableWidget(new PaperButton(
                    marginX + 4, footerY, 96, 20,
                    Component.literal("‹ Zurück"), false,
                    () -> {
                        inClozeSession = false;
                        this.init();
                    }
                ));
                this.addRenderableWidget(new PaperButton(
                    pageX + pageW - 114, footerY, 104, 20,
                    Component.literal("Nochmal"), true,
                    this::restartClozeSession
                ));
            }
        } else {
            practiceInput = null;
            practiceCheckBtn = null;
            practicePeekBtn = null;
            practiceTypingStarted = false;

            if (activeTab == HeftTab.TRAINING) {
                // Clear 2-line Honey Mix hero button (explains immediately: mixed quiz for stars, independent from rule combs!)
                int heroX = marginX + 6;
                int heroY = pageY + 42;
                int heroW = (pageX + pageW - 10) - heroX;
                this.addRenderableWidget(new HoneyRoundHeroButton(
                    heroX, heroY, heroW, 28,
                    this::startFiveSentenceRound
                ));
            }

            // Compact 4-button footer sized carefully for 480x270 (pageW = 358px, avail ~332px):
            // [Einstellungen] (74) · [Wörterbuch] (64) · [Export .txt] (68) · [Nächstes Wort › / Fertig] (96) = 314px!
            int leftX = marginX + 4;
            int rightEdge = pageX + pageW - 8;
            int gap = 4;
            int settingsW = 74;
            int wordsW = 64;
            int exportW = 68;
            int totalAvail = rightEdge - leftX;
            int rightW = Math.min(96, Math.max(66, totalAvail - settingsW - wordsW - exportW - gap * 3));

            this.addRenderableWidget(new PaperButton(
                leftX, footerY, settingsW, 20,
                Component.literal("Einstellungen"), false,
                () -> this.minecraft.gui.setScreen(new ModConfigScreen(this))
            ));
            wordsBtn = this.addRenderableWidget(new PaperButton(
                leftX + settingsW + gap, footerY, wordsW, 20,
                Component.literal("Wörterbuch"), false,
                () -> this.minecraft.gui.setScreen(new WordListScreen(this))
            ));
            exportBtn = this.addRenderableWidget(new PaperButton(
                leftX + settingsW + gap + wordsW + gap, footerY, exportW, 20,
                Component.literal("Export .txt"), false,
                this::handleExportClick
            ));

            BienenHeft.WordEntry nextReady = (activeTab == HeftTab.WORDS && wordFilter == WordFilter.PRACTICE)
                ? findNextReadyPracticeWord(null)
                : null;
            int rightBtnX = rightEdge - rightW;
            if (nextReady != null) {
                this.addRenderableWidget(new PaperButton(
                    rightBtnX, footerY, rightW, 20,
                    Component.literal("Nächstes Wort ›"), true,
                    () -> startPractice(nextReady)
                ));
            } else {
                this.addRenderableWidget(new PaperButton(
                    rightBtnX, footerY, rightW, 20,
                    Component.literal("Fertig"), true,
                    this::onClose
                ));
            }
        }
    }

    private void beginClozeSession(boolean singleRule, String ruleId, List<ClozeTrainer.ClozeQuestion> questions) {
        this.inClozeSession = true;
        this.clozeIsSingleRule = singleRule;
        this.clozeSingleRuleId = singleRule ? ruleId : null;
        this.clozeSingleRuleInfo = singleRule ? ClozeTrainer.findRule(ruleId).orElse(null) : null;
        this.clozeQuestions = questions;
        this.clozeIndex = 0;
        this.clozeFirstTryCorrect = 0;
        this.clozeFinished = false;
        this.clozeBeesAwarded = 0;
        this.clozeShowMasterCombOnSummary = false;
        this.clozeSummaryNote = null;
        resetClozeQuestionState();
    }

    private void resetClozeQuestionState() {
        this.clozeCurrentHadMistake = false;
        this.clozeCurrentSolved = false;
        this.clozeFeedback = null;
        this.clozeFeedbackPositive = false;
        this.clozeWrongOptionIndices.clear();
        // Single-rule honeycomb 0 or gentle review -> rule info card always open; honeycomb 1+ or 5-sentence round -> collapsible!
        this.clozeShowTip = clozeIsSingleRule
            && (BienenHeft.getRuleHoneycombs(clozeSingleRuleId) == 0 || BienenHeft.getRuleNeedsReview(clozeSingleRuleId));
    }

    private void startFiveSentenceRound() {
        boolean swiss = ModConfig.get().swissGerman;
        List<ClozeTrainer.ClozeQuestion> qs = ClozeTrainer.buildRound(
            5,
            BienenHeft.getPriorityRuleIds(),
            BienenHeft.getRecentMistakeWords(),
            swiss,
            this.clozeRng
        );
        if (!qs.isEmpty()) {
            this.activeTab = HeftTab.TRAINING;
            this.showHelp = false;
            this.showRanks = false;
            this.showStripes = false;
            this.practicing = null;
            beginClozeSession(false, null, qs);
            this.init();
        }
    }

    private void startSingleRulePractice(String ruleId) {
        int level = BienenHeft.getRuleLevel(ruleId);
        int count = BienenHeft.sentencesForRuleLevel(level);
        List<ClozeTrainer.ClozeQuestion> qs = ClozeTrainer.buildRulePractice(
            ruleId, count, ModConfig.get().swissGerman, this.clozeRng
        );
        if (!qs.isEmpty()) {
            this.activeTab = HeftTab.TRAINING;
            this.showHelp = false;
            this.showRanks = false;
            this.showStripes = false;
            this.practicing = null;
            beginClozeSession(true, ruleId, qs);
            this.init();
        }
    }

    private void restartClozeSession() {
        if (clozeIsSingleRule && clozeSingleRuleId != null) {
            startSingleRulePractice(clozeSingleRuleId);
        } else {
            startFiveSentenceRound();
        }
    }

    private void handleClozeOptionSelected(int optionIndex) {
        if (!inClozeSession || clozeFinished || clozeCurrentSolved || clozeIndex >= clozeQuestions.size()) return;
        ClozeTrainer.ClozeQuestion q = clozeQuestions.get(clozeIndex);
        if (optionIndex < 0 || optionIndex >= q.options().size()) return;
        if (clozeWrongOptionIndices.contains(optionIndex)) return;

        if (optionIndex == q.correctIndex()) {
            clozeCurrentSolved = true;
            if (!clozeCurrentHadMistake) {
                clozeFirstTryCorrect++;
            }
            clozeFeedbackPositive = true;
            clozeFeedback = clozeCurrentHadMistake
                ? "Super! Jetzt sitzt das richtige Wort!"
                : "Super! Genau richtig!";
            celebrateUntilMs = System.currentTimeMillis() + 1800L;
            playGentleChime(1.22f);
            for (ClozeOptionButton btn : clozeOptionButtons) {
                btn.active = false;
            }
            if (clozeNextBtn != null) {
                clozeNextBtn.visible = true;
            }
        } else {
            clozeWrongOptionIndices.add(optionIndex);
            clozeCurrentHadMistake = true;
            clozeFeedbackPositive = false;
            clozeFeedback = q.wrongHint();
            if (optionIndex < clozeOptionButtons.size()) {
                clozeOptionButtons.get(optionIndex).active = false;
            }
        }
    }

    private void advanceClozeQuestion() {
        if (!inClozeSession || clozeFinished || !clozeCurrentSolved) return;
        if (clozeIndex + 1 < clozeQuestions.size()) {
            clozeIndex++;
            resetClozeQuestionState();
            this.init();
            return;
        }
        finishClozeSession();
    }

    private void finishClozeSession() {
        clozeFinished = true;
        clozeShowMasterCombOnSummary = false;
        int total = clozeQuestions.size();
        if (clozeIsSingleRule && clozeSingleRuleId != null) {
            int requiredFirstTry = BienenHeft.passThresholdForRuleCount(total);
            if (clozeFirstTryCorrect >= requiredFirstTry && total >= 1) {
                BienenHeft.RulePracticeResult res = BienenHeft.recordRulePracticeSuccess(clozeSingleRuleId);
                clozeBeesAwarded = res.beesAwarded();
                if (res.honeycombFilled()) {
                    celebrateUntilMs = System.currentTimeMillis() + 2600L;
                    playGentleChime(res.mastered() ? 1.38f : 1.26f);
                    int level = res.totalHoneycombs();
                    String beeSuffix = res.beesAwarded() > 0 ? " +" + res.beesAwarded() + " ★" : "";
                    if (level == BienenHeft.RULE_MASTERY_GOAL) {
                        clozeShowMasterCombOnSummary = true;
                        clozeSummaryNote = "Meisterwabe ✦1 freigeschaltet!" + beeSuffix;
                    } else if (level > BienenHeft.RULE_MASTERY_GOAL) {
                        int prestige = BienenHeft.getRulePrestigeLevel(clozeSingleRuleId);
                        clozeShowMasterCombOnSummary = true;
                        clozeSummaryNote = "Meisterwabe ✦" + prestige + " erreicht!" + beeSuffix;
                    } else {
                        clozeSummaryNote = res.beesAwarded() > 0
                            ? "Klasse! Honigwabe " + level + "/3 gefüllt! (+" + res.beesAwarded() + " ★)"
                            : "Klasse! Honigwabe " + level + "/3 gefüllt! (Tages-Limit für Extra-★ erreicht)";
                    }
                } else if (res.cooldownSeconds() > 0) {
                    String startBonus = res.beesAwarded() > 0 ? " (+" + res.beesAwarded() + " ★ Tages-Start!)" : "";
                    clozeSummaryNote = "Super geübt!" + startBonus + " Nächste Wabe in "
                        + BienenHeft.formatCooldown(res.cooldownSeconds()) + " (probier gern andere Regeln!)";
                } else {
                    clozeSummaryNote = "Super wiederholt! Weiter so!";
                }
            } else {
                clozeBeesAwarded = 0;
                clozeSummaryNote = "Fast geschafft! (" + clozeFirstTryCorrect + "/" + total
                    + ") — Schau in den Tipp & probier es gleich nochmal!";
            }
        } else {
            clozeBeesAwarded = BienenHeft.recordClozeRoundCompleted(clozeFirstTryCorrect, total);
            if (clozeBeesAwarded > 0) {
                celebrateUntilMs = System.currentTimeMillis() + 2600L;
                playGentleChime(1.32f);
                int rem = BienenHeft.getRemainingRewardedRoundsToday();
                clozeSummaryNote = rem > 0
                    ? "Stark gemacht! Heute noch " + rem + " belohnte Honigrunden verfügbar."
                    : "Stark gemacht! Alle 6 belohnten Honigrunden für heute geschafft — weiterüben geht immer!";
            } else {
                clozeSummaryNote = "Prima geübt! (Dein Tages-Limit für Extra-Sterne ist voll — frei weiterüben geht immer!)";
            }
        }
        updateTabStates();
        this.init();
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

            int awarded = BienenHeft.getLastPracticeBeesAwarded();
            if (practicing.isMastered()) {
                practiceFeedback = awarded > 0
                    ? "Geschafft! Alle 3 Honigwaben voll! (+" + awarded + " ★)"
                    : "Geschafft! Alle 3 Honigwaben voll — Kann ich!";
                practiceInput.setEditable(false);
            } else if (cooldown > 0) {
                practiceFeedback = "Richtig! Noch " + BienenHeft.formatCooldown(cooldown) + " Denk-Pause bis zur nächsten Wabe.";
            } else {
                practiceFeedback = awarded > 0
                    ? "Super! Honigwabe " + practicing.timesMastered + "/" + BienenHeft.MASTERY_GOAL + " gefüllt! (+" + awarded + " ★)"
                    : "Super! Honigwabe " + practicing.timesMastered + "/" + BienenHeft.MASTERY_GOAL + " gefüllt!";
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
            String rank = ProgressStats.rankStatusFor(BienenHeft.getTotalStars()).displayName();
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
        if (trainingTab != null && wordsTab != null && progressTab != null) {
            trainingTab.setSelected(activeTab == HeftTab.TRAINING);
            wordsTab.setSelected(activeTab == HeftTab.WORDS);
            progressTab.setSelected(activeTab == HeftTab.PROGRESS);
            trainingTab.setMessage(Component.literal("Training"));
            trainingTab.setNotificationDot(!BienenHeft.getPriorityRuleIds().isEmpty());
            int practiceCount = BienenHeft.getPracticeWords().size();
            wordsTab.setMessage(Component.literal(practiceCount > 0 ? "Übungswörter (" + practiceCount + ")" : "Übungswörter"));
            progressTab.setMessage(Component.literal("Fortschritt"));
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, DIM_BG);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, DIM_BG);

        // Inactive bookmark tabs behind the notebook
        if (trainingTab != null && !trainingTab.isSelected()) {
            trainingTab.extractRenderState(g, mouseX, mouseY, partialTick);
        }
        if (wordsTab != null && !wordsTab.isSelected()) {
            wordsTab.extractRenderState(g, mouseX, mouseY, partialTick);
        }
        if (progressTab != null && !progressTab.isSelected()) {
            progressTab.extractRenderState(g, mouseX, mouseY, partialTick);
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
            || (activeTab == HeftTab.WORDS && wordFilter == WordFilter.MASTERED && !BienenHeft.getMasteredWords().isEmpty())
            || (inClozeSession && clozeFinished && clozeFirstTryCorrect >= 2);
        BeeSprite.drawBee(g, pageX + 16, pageY + 7, 2, happyBee);
        String headerTitle = "Mein Bienen-Heft";
        g.text(this.font, headerTitle, pageX + 52, pageY + 11, INK, false);

        int stars = BienenHeft.getTotalStars();
        int masteredCount = BienenHeft.getMasteredWords().size();
        int todayCount = BienenHeft.getPracticedTodayCount();
        ProgressStats.RankStatus rankStatus = ProgressStats.rankStatusFor(stars);
        String rank = rankStatus.displayName();
        String starWord = (stars == 1) ? "Stern" : "Sterne";
        String statsLine = masteredCount > 0
            ? stars + " " + starWord + " ★ · " + masteredCount + " gemeistert"
            : stars + " " + starWord + " ★ gesammelt";
        if (todayCount > 0) {
            statsLine += " · Heute: " + todayCount;
        }
        int pillW = this.font.width(rank) + 14;
        int pillX = pageX + pageW - pillW - 32;
        int maxStatsW = Math.max(60, pillX - (pageX + 52) - 6);
        g.text(this.font, this.font.plainSubstrByWidth(statsLine, maxStatsW), pageX + 52, pageY + 23, MUTED_INK, false);

        // Compact clickable "Tipps X/3 ›" pill in the header (accessible from ALL 3 tabs, decoupled from Fortschritt!)
        boolean adaptiveNow = ModConfig.get().adaptiveScaffolding;
        LearnerProfile.Level curLvl = LearnerProfileStore.level();
        int curTipTier = adaptiveNow ? (curLvl != null ? curLvl.level() : 1) : 3;
        int tipPillStartX = pageX + 52 + this.font.width(headerTitle) + 6;
        int tipAvailW = pillX - tipPillStartX - 5;
        String tipPillLbl = "Tipps " + curTipTier + "/3 ›";
        int tipW = this.font.width(tipPillLbl) + 8;
        if (tipW > tipAvailW) {
            tipPillLbl = curTipTier + "/3 ›";
            tipW = this.font.width(tipPillLbl) + 8;
        }
        boolean tipHover = false;
        if (tipAvailW >= tipW && tipW >= 24) {
            int tipY = pageY + 8;
            int tipH = 13;
            stripesCardX = tipPillStartX;
            stripesCardY = tipY;
            stripesCardW = tipW;
            stripesCardH = tipH;
            tipHover = mouseX >= tipPillStartX && mouseX <= tipPillStartX + tipW
                && mouseY >= tipY && mouseY <= tipY + tipH;
            int tBg = (showStripes || tipHover) ? 0xFFE0F2FE : 0xFFF3EFE2;
            int tBd = (showStripes || tipHover) ? 0xFF0284C7 : 0xFFCDB996;
            int tInk = (showStripes || tipHover) ? 0xFF0369A1 : 0xFF6B5B4B;
            HoneyUi.drawRoundedBox(g, tipPillStartX, tipY, tipW, tipH, tBg, tBd);
            g.text(this.font, tipPillLbl, tipPillStartX + 4, tipY + 3, tInk, false);
        } else {
            stripesCardW = 0;
        }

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

        g.fill(pillX + 1, barY, pillX + pillW - 1, barY + 4, 0xFFE8D8B5);
        float progress = (rankStatus.nextGoal() <= rankStatus.currentFloor()) ? 1.0f
            : Math.min(1.0f, Math.max(0.08f, (float) (stars - rankStatus.currentFloor()) / (rankStatus.nextGoal() - rankStatus.currentFloor())));
        int fillW = Math.max(2, Math.round((pillW - 2) * progress));
        g.fill(pillX + 1, barY, pillX + 1 + fillW, barY + 4, 0xFFF59E0B);

        int headerBottom = pageY + 39;
        g.fill(pageX + 4, headerBottom, pageX + pageW - 4, headerBottom + 1, 0xFFD97706);
        g.fill(pageX + 4, headerBottom + 1, pageX + pageW - 4, headerBottom + 2, 0xFFFDE68A);
        g.fill(marginX, headerBottom + 2, marginX + 1, pageY + pageH - 28, MARGIN_LINE);

        int listY = headerBottom + 4;
        int listH = (pageY + pageH - 28) - listY;

        hoveredCooldownTip = null;
        progressTooltip = null;
        if (showHelp) {
            renderHelpPage(g, listY, listH);
        } else if (showRanks) {
            renderRanksPage(g, listY, listH, stars);
        } else if (showStripes) {
            renderStripesPage(g, mouseX, mouseY, listY, listH);
        } else if (practicing != null) {
            renderPracticeView(g, listY, listH);
        } else if (inClozeSession) {
            renderClozeSession(g, listY, listH);
        } else if (activeTab == HeftTab.TRAINING) {
            renderTrainingTab(g, mouseX, mouseY, listY, listH);
        } else if (activeTab == HeftTab.PROGRESS) {
            renderProgressTab(g, mouseX, mouseY, listY, listH, stars, rankStatus);
        } else {
            renderWordList(g, mouseX, mouseY, listY, listH);
        }

        // Render active bookmark tab + footer/practice widgets on top
        long nowMs = System.currentTimeMillis();
        if (exportBtn != null) {
            boolean recentlySaved = !exportStatusError && exportStatusMsg != null && nowMs < exportStatusUntilMs;
            exportBtn.setMessage(Component.literal(recentlySaved ? "✓ Gespeichert" : "Export .txt"));
        }
        for (var child : this.children()) {
            if (child instanceof BookmarkTabButton tab && !tab.isSelected()) continue;
            if (child instanceof Renderable r) {
                r.extractRenderState(g, mouseX, mouseY, partialTick);
            }
        }

        // Export status toast or hover tooltip directly above footer buttons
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
        } else if (wordsBtn != null && wordsBtn.isHovered()) {
            String tip = "Eigenes Wörterbuch (Wörter hinzufügen & entfernen)";
            int tw = this.font.width(tip) + 10;
            int tx = Math.min(this.width - tw - 6, Math.max(6, wordsBtn.getX() + (wordsBtn.getWidth() - tw) / 2));
            int ty = wordsBtn.getY() - 18;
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

        if (progressTooltip != null) {
            String fitTip = this.font.plainSubstrByWidth(progressTooltip, Math.max(80, this.width - 24));
            int tw = this.font.width(fitTip) + 10;
            int tx = Math.max(6, Math.min(this.width - tw - 6, progressTooltipX - tw / 2));
            int ty = Math.max(6, Math.min(this.height - 22, progressTooltipY - 18));
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 15, 0xFF2B2118, 0xFFF59E0B);
            g.text(this.font, fitTip, tx + 5, ty + 4, 0xFFFEF08A, false);
        }

        // Hover tooltip on header "Tipps X/3 ›" pill
        if (tipHover) {
            String rawTip = "Was deine Biene im Chat prüft (Klick für Infos)";
            String tip = this.font.plainSubstrByWidth(rawTip, Math.max(120, this.width - 22));
            int tw = this.font.width(tip) + 10;
            int tx = Math.min(this.width - tw - 6, Math.max(6, stripesCardX));
            int ty = stripesCardY + stripesCardH + 4;
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 15, 0xFF2B2118, 0xFF38BDF8);
            g.text(this.font, tip, tx + 5, ty + 4, 0xFFBAE6FD, false);
        }

        // Hover tooltip on rank pill showing progress toward next rank
        if (rankHover) {
            int missing = Math.max(1, rankStatus.nextGoal() - stars);
            String rawTip = "Noch " + missing + " ★ bis „" + rankStatus.nextDisplayName() + "“ (Klick für alle 12 Ränge)";
            String tip = this.font.plainSubstrByWidth(rawTip, Math.max(120, this.width - 22));
            int tw = this.font.width(tip) + 10;
            int tx = Math.min(this.width - tw - 6, Math.max(6, pillX + pillW - tw));
            int ty = barY + 7;
            HoneyUi.drawRoundedBox(g, tx, ty, tw, 15, 0xFF2B2118, 0xFFF59E0B);
            g.text(this.font, tip, tx + 5, ty + 4, 0xFFFEF08A, false);
        }
    }

    private void renderRanksPage(GuiGraphicsExtractor g, int topY, int areaH, int stars) {
        int left = marginX + 8;
        int right = pageX + pageW - 10;
        int totalW = right - left;

        g.text(this.font, "Dein Bienenstock-Weg (12 Ränge)", left, topY + 2, 0xFF92400E, false);
        String starInfo = stars + " ★ gesammelt";
        g.text(this.font, starInfo, right - this.font.width(starInfo), topY + 2, TIP_GREEN, false);
        g.fill(left, topY + 13, right, topY + 14, RULE_LINE);

        ProgressStats.RankStatus status = ProgressStats.rankStatusFor(stars);
        int currentIdx = status.baseIndex();
        int rankCount = ProgressStats.RANK_NAMES.length;
        int rowsPerCol = 6;

        int gapX = 6;
        int gapY = 2;
        int colW = (totalW - gapX) / 2;
        int rowH = Math.min(28, Math.max(20, (areaH - 20) / 6 - 2));
        int gridTop = topY + 16;

        for (int i = 0; i < rankCount; i++) {
            int col = i / rowsPerCol;
            int row = i % rowsPerCol;
            int cx = left + col * (colW + gapX);
            int cy = gridTop + row * (rowH + gapY);

            boolean reached = i < currentIdx;
            boolean current = i == currentIdx;
            int bg = current ? 0xFFFEF3C7 : (reached ? 0xFFEDF7EE : 0xFFF5EFE2);
            int border = current ? 0xFFD97706 : (reached ? 0xFF86C596 : 0xFFDCCCAE);
            HoneyUi.drawRoundedBox(g, cx, cy, colW, rowH, bg, border);

            int textTop = cy + Math.max(2, (rowH - 18) / 2);
            if (reached) {
                drawMiniCheckmark(g, cx + 5, textTop + 2, TIP_GREEN);
            } else {
                String badge = current ? "★" : String.valueOf(i + 1);
                int badgeColor = current ? 0xFFB45309 : MUTED_INK;
                g.text(this.font, badge, cx + 5, textTop, badgeColor, false);
            }

            String rawName = (current && status.goldenTier() >= 1)
                ? status.displayName()
                : ProgressStats.RANK_NAMES[i];
            int textX = cx + 19;
            int availTextW = Math.max(24, colW - 23);
            g.text(this.font, this.font.plainSubstrByWidth(rawName, availTextW), textX, textTop, (reached || current) ? INK : MUTED_INK, false);

            String sub = current
                ? "Du bist hier! (" + stars + "/" + status.nextGoal() + " ★)"
                : (reached ? "Geschafft!" : "Ab " + ProgressStats.RANK_GOALS[i] + " ★");
            int subColor = current ? 0xFF92400E : (reached ? TIP_GREEN : MUTED_INK);
            g.text(this.font, this.font.plainSubstrByWidth(sub, availTextW), textX, textTop + 9, subColor, false);
        }
    }

    private void renderStripesPage(GuiGraphicsExtractor g, int mouseX, int mouseY, int topY, int areaH) {
        tipCardRects.clear();
        int left = marginX + 8;
        int right = pageX + pageW - 10;
        int totalW = right - left;

        boolean adaptive = ModConfig.get().adaptiveScaffolding;
        LearnerProfile.Level level = LearnerProfileStore.level();
        int currentLevel = adaptive ? (level != null ? level.level() : 1) : 3;

        if (selectedTipDetailTier >= 1 && selectedTipDetailTier <= 3) {
            renderTipPackageDetail(g, mouseX, mouseY, left, right, totalW, topY, areaH, selectedTipDetailTier, currentLevel, adaptive);
            return;
        }

        g.text(this.font, "Was deine Biene im Chat prüft", left, topY + 2, 0xFF92400E, false);
        String statusLbl = adaptive ? "Automatisch aktiv" : "Alle 3 fest an";
        g.text(this.font, statusLbl, right - this.font.width(statusLbl), topY + 2,
            adaptive ? TIP_GREEN : MUTED_INK, false);
        g.fill(left, topY + 13, right, topY + 14, RULE_LINE);

        boolean twoLineExplain = areaH >= 165;
        int explainH = twoLineExplain ? 26 : 14;
        int explainY = topY + areaH - explainH - 1;
        int cardsTop = topY + 16;
        int cardsAvail = Math.max(108, (explainY - 4) - cardsTop);
        int gap = 4;
        int cardH = Math.max(34, (cardsAvail - gap * 2) / 3);

        // Left vertical Bienen-Pfad (connects the 3 tip packages cleanly with crisp pixel-art checkmarks)
        int pathX = left + 9;
        int cardLeft = left + 22;
        int cardW = Math.max(120, right - cardLeft);
        int firstCenterY = cardsTop + cardH / 2;
        int lastCenterY = cardsTop + 2 * (cardH + gap) + cardH / 2;
        g.fill(pathX - 1, firstCenterY, pathX + 1, lastCenterY, 0xFFD97706);

        String[] titles = {
            "1 · Alltagswörter",
            "2 · + Wort-Paare",
            "3 · + Profi-Tipps"
        };
        String[] descs = {
            "Grund-Tipps in Ruhe — ohne knifflige Grammatik:",
            "+ 8 wichtige Paare & Flüchtigkeits-Schutz im Heft:",
            "+ Alle 17 Satzregeln & zusammengesetzte Wörter:"
        };
        String[][] chips = {
            {"heuser → Häuser", "fil → viel", "Keine Regelflut"},
            {"seid ↔ seit", "viel ↔ fiel", "Vertipper-Schutz"},
            {"das ↔ dass", "ihr helft", "Baumhaus"}
        };
        int[] chipBgs = {0xFFFFFBEB, 0xFFE0F2FE, 0xFFF3E8FF};
        int[] chipBorders = {0xFFD97706, 0xFF38BDF8, 0xFFC084FC};
        int[] chipInks = {0xFF78350F, 0xFF0369A1, 0xFF6B21A8};

        for (int i = 0; i < 3; i++) {
            int tier = i + 1;
            int cy = cardsTop + i * (cardH + gap);
            int centerY = cy + cardH / 2;
            boolean isCurrent = (tier == currentLevel);
            boolean isIncluded = (tier < currentLevel);
            boolean cardHover = mouseX >= cardLeft && mouseX <= cardLeft + cardW && mouseY >= cy && mouseY <= cy + cardH;

            // Path node on the left: mini bee on current highest package, crisp pixel checkmark on included, number on future
            if (isCurrent) {
                HoneyUi.drawRoundedBox(g, pathX - 9, centerY - 8, 18, 16, 0xFFFEF08A, 0xFFD97706);
                BeeSprite.drawBee(g, pathX - 7, centerY - 6, 1, false);
            } else if (isIncluded) {
                HoneyUi.drawRoundedBox(g, pathX - 7, centerY - 7, 14, 14, 0xFFDCFCE7, 0xFF22C55E);
                drawPixelCheckmark(g, pathX, centerY, TIP_GREEN);
            } else {
                HoneyUi.drawRoundedBox(g, pathX - 7, centerY - 7, 14, 14, 0xFFF4ECDA, 0xFFC8B594);
                String num = String.valueOf(tier);
                g.text(this.font, num, pathX - this.font.width(num) / 2, centerY - 4, MUTED_INK, false);
            }

            // Clickable package card on the right (subtle hover highlight + › hint for detail view)
            int bg = cardHover
                ? (isCurrent ? 0xFFFDE68A : (isIncluded ? 0xFFE2F5E5 : 0xFFFAF0DA))
                : (isCurrent ? 0xFFFEF3C7 : (isIncluded ? 0xFFEDF7EE : 0xFFFFFBF0));
            int border = cardHover
                ? (isCurrent ? 0xFFB45309 : (isIncluded ? 0xFF22C55E : 0xFFB45309))
                : (isCurrent ? 0xFFD97706 : (isIncluded ? 0xFF86C596 : 0xFFDCCCAE));
            HoneyUi.drawRoundedBox(g, cardLeft, cy, cardW, cardH, bg, border);
            tipCardRects.add(new TipCardHitRect(cardLeft, cy, cardW, cardH, tier));

            String badgeText;
            boolean badgeHasCheck = false;
            int badgeBg, badgeBorder, badgeInk;
            if (!adaptive) {
                badgeText = "Fest aktiv";
                badgeHasCheck = true;
                badgeBg = 0xFFDCFCE7;
                badgeBorder = 0xFF22C55E;
                badgeInk = TIP_GREEN;
            } else if (isCurrent) {
                badgeText = "Aktuell aktiv";
                badgeBg = 0xFFFDE68A;
                badgeBorder = 0xFFD97706;
                badgeInk = 0xFF92400E;
            } else if (isIncluded) {
                badgeText = "Aktiv";
                badgeHasCheck = true;
                badgeBg = 0xFFDCFCE7;
                badgeBorder = 0xFF22C55E;
                badgeInk = TIP_GREEN;
            } else {
                badgeText = "Später automatisch";
                badgeBg = 0xFFF3E8FF;
                badgeBorder = PROGRESS_STRIPE;
                badgeInk = 0xFF6B21A8;
            }
            int checkExtra = badgeHasCheck ? 9 : 0;
            int bw = this.font.width(badgeText) + 8 + checkExtra;
            int bx = right - bw - 5;
            int by = cy + 3;
            HoneyUi.drawRoundedBox(g, bx, by, bw, 13, badgeBg, badgeBorder);
            g.text(this.font, badgeText, bx + 4, by + 3, badgeInk, false);
            if (badgeHasCheck) {
                drawMiniCheckmark(g, bx + 4 + this.font.width(badgeText) + 3, by + 4, badgeInk);
            }

            int titleX = cardLeft + 7;
            int maxTitleW = Math.max(40, bx - titleX - 4);
            g.text(this.font, this.font.plainSubstrByWidth(titles[i], maxTitleW),
                titleX, cy + 5, isCurrent ? 0xFF78350F : INK, false);

            // Description + colorful concrete example chips + subtle clickable "›" on bottom right
            int chipRowY;
            if (cardH >= 48) {
                g.text(this.font, this.font.plainSubstrByWidth(descs[i], cardW - 14),
                    cardLeft + 7, cy + 19, MUTED_INK, false);
                chipRowY = cy + 31;
            } else {
                chipRowY = cy + 19;
            }
            int cx = cardLeft + 7;
            int chipsMaxX = right - 14;
            for (String chip : chips[i]) {
                int cw = this.font.width(chip) + 8;
                if (cx + cw > chipsMaxX) break;
                HoneyUi.drawRoundedBox(g, cx, chipRowY, cw, 13, chipBgs[i], chipBorders[i]);
                g.text(this.font, chip, cx + 4, chipRowY + 3, chipInks[i], false);
                cx += cw + 4;
            }
            g.text(this.font, "›", right - 10, chipRowY + 3, cardHover ? 0xFFB45309 : MUTED_INK, false);

            if (cardHover) {
                progressTooltip = "Klick für alle Regeln & Beispiele in „" + titles[i] + "“";
                progressTooltipX = cardLeft + cardW / 2;
                progressTooltipY = cy;
            }
        }

        // Clear, calm explanation of WHERE the automatic selection comes from (chat writing, 100% local, editable in settings)
        if (twoLineExplain) {
            HoneyUi.drawRoundedBox(g, left, explainY, totalW, explainH, 0xFFF4EFE0, 0xFFDCCCAE);
            String qLbl = "Wie wählt die Biene? ";
            g.text(this.font, qLbl, left + 7, explainY + 4, 0xFF92400E, false);
            int qW = this.font.width(qLbl);
            String a1 = "Sie schaut beim Chatten still mit (nur lokal).";
            g.text(this.font, this.font.plainSubstrByWidth(a1, Math.max(40, totalW - 14 - qW)),
                left + 7 + qW, explainY + 4, MUTED_INK, false);
            String a2 = "Sitzen Wörter sicher, kommen mehr Tipps — jederzeit umstellbar!";
            g.text(this.font, this.font.plainSubstrByWidth(a2, totalW - 14),
                left + 7, explainY + 15, TIP_GREEN, false);
        } else {
            String compactExplain = "Wächst beim Chatten lokal mit — in Einstellungen umstellbar!";
            String fitFoot = this.font.plainSubstrByWidth(compactExplain, totalW);
            g.text(this.font, fitFoot, left + (totalW - this.font.width(fitFoot)) / 2, explainY + 3, TIP_GREEN, false);
        }
    }

    private void renderTipPackageDetail(
        GuiGraphicsExtractor g,
        int mouseX,
        int mouseY,
        int left,
        int right,
        int totalW,
        int topY,
        int areaH,
        int tier,
        int currentLevel,
        boolean adaptive
    ) {
        // Quick 3-package switcher pills along top so kids/parents can browse all 3 details directly!
        String[] tabNames = {"1 · Alltag", "2 · + Paare", "3 · + Profi"};
        int pillGap = 4;
        int basePillW = (totalW - pillGap * 2) / 3;
        int px = left;
        int pillY = topY + 1;
        int pillH = 15;
        for (int i = 0; i < 3; i++) {
            int t = i + 1;
            int pw = (i == 2) ? (right - px) : basePillW;
            boolean sel = (t == tier);
            boolean hov = mouseX >= px && mouseX <= px + pw && mouseY >= pillY && mouseY <= pillY + pillH;
            int bg = sel ? 0xFFFEF3C7 : (hov ? 0xFFF4E8C8 : 0xFFFDF8EB);
            int bd = sel ? 0xFFD97706 : (hov ? 0xFFC4A876 : 0xFFDCCCAE);
            int ink = sel ? 0xFF78350F : (hov ? INK : MUTED_INK);
            HoneyUi.drawRoundedBox(g, px, pillY, pw, pillH, bg, bd);
            String fit = this.font.plainSubstrByWidth(tabNames[i], pw - 6);
            g.text(this.font, fit, px + (pw - this.font.width(fit)) / 2, pillY + 4, ink, false);
            tipCardRects.add(new TipCardHitRect(px, pillY, pw, pillH, t));
            px += pw + pillGap;
        }

        // Main detail card
        int cardY = topY + 20;
        int cardH = Math.max(96, areaH - 22);
        boolean isCurrent = (tier == currentLevel);
        boolean isIncluded = (tier < currentLevel);
        int bg = isCurrent ? 0xFFFFFBF0 : (isIncluded ? 0xFFF2FAF3 : 0xFFFFFBF0);
        int bd = isCurrent ? 0xFFD97706 : (isIncluded ? 0xFF86C596 : 0xFFDCCCAE);
        HoneyUi.drawRoundedBox(g, left, cardY, totalW, cardH, bg, bd);

        String title;
        String headline;
        String[] ruleChips;
        int chipBg, chipBd, chipInk;
        String specialTitle;
        String specialLine;
        String whenLine;
        if (tier == 1) {
            title = "1 · Alltagswörter";
            headline = "Was die Biene hier im Chat prüft:";
            ruleChips = new String[]{"heuser → Häuser", "fil → viel", "gipt → gibt", "fer gessen → vergessen"};
            chipBg = 0xFFFFFBEB; chipBd = 0xFFD97706; chipInk = 0xFF78350F;
            specialTitle = "Bleibt entspannt in Ruhe:";
            specialLine = "Normale Kleinschreibung (haus), Minecraft-Namen & knifflige Regeln.";
            whenLine = "Startet automatisch hier — ideal zum entspannten Ankommen!";
        } else if (tier == 2) {
            title = "2 · + Wort-Paare";
            headline = "Neu dazu — die 8 wichtigsten Verwechslungs-Regeln:";
            ruleChips = new String[]{"seid ↔ seit", "viel ↔ fiel", "tot ↔ Tod", "wieder ↔ wider", "war ↔ wahr", "mehr ↔ Meer", "du + -st", "sahen → Sachen"};
            chipBg = 0xFFE0F2FE; chipBd = 0xFF38BDF8; chipInk = 0xFF0369A1;
            specialTitle = "Flüchtigkeits-Schutz fürs Heft:";
            specialLine = "Einzelne Tastatur-Vertipper (wie kommeb) landen erst beim 2. Mal im Heft!";
            whenLine = "Schaltet sich beim Chatten frei, wenn Alltagswörter sicher sitzen.";
        } else {
            title = "3 · + Profi-Tipps";
            headline = "Alle 17 Satzregeln (+ 9 weitere Feinheiten):";
            ruleChips = new String[]{"das ↔ dass", "den ↔ denn", "wen ↔ wenn", "im ↔ ihm", "in ↔ ihn", "man ↔ Mann", "ist ↔ isst", "wir + -en", "ihr helft"};
            chipBg = 0xFFF3E8FF; chipBd = 0xFFC084FC; chipInk = 0xFF6B21A8;
            specialTitle = "Zusammengesetzte Nomen:";
            specialLine = "Erkennt getrennt getippte Wörter wie „ein baum haus“ → Baumhaus!";
            whenLine = "Kommt für sehr sichere Schreiber automatisch — oder fest in Einstellungen.";
        }

        // Header inside detail card
        g.text(this.font, title, left + 8, cardY + 7, 0xFF78350F, false);
        String badgeText;
        boolean badgeHasCheck = false;
        int badgeBg, badgeBorder, badgeInk;
        if (!adaptive) {
            badgeText = "Fest aktiv"; badgeHasCheck = true;
            badgeBg = 0xFFDCFCE7; badgeBorder = 0xFF22C55E; badgeInk = TIP_GREEN;
        } else if (isCurrent) {
            badgeText = "Aktuell aktiv";
            badgeBg = 0xFFFDE68A; badgeBorder = 0xFFD97706; badgeInk = 0xFF92400E;
        } else if (isIncluded) {
            badgeText = "Aktiv"; badgeHasCheck = true;
            badgeBg = 0xFFDCFCE7; badgeBorder = 0xFF22C55E; badgeInk = TIP_GREEN;
        } else {
            badgeText = "Später automatisch";
            badgeBg = 0xFFF3E8FF; badgeBorder = PROGRESS_STRIPE; badgeInk = 0xFF6B21A8;
        }
        int bw = this.font.width(badgeText) + 8 + (badgeHasCheck ? 9 : 0);
        int bx = right - bw - 7;
        int by = cardY + 5;
        HoneyUi.drawRoundedBox(g, bx, by, bw, 13, badgeBg, badgeBorder);
        g.text(this.font, badgeText, bx + 4, by + 3, badgeInk, false);
        if (badgeHasCheck) {
            drawMiniCheckmark(g, bx + 4 + this.font.width(badgeText) + 3, by + 4, badgeInk);
        }
        g.fill(left + 7, cardY + 21, right - 7, cardY + 22, RULE_LINE);

        // Section 1: Concrete wrapping chips
        int y = cardY + 26;
        g.text(this.font, this.font.plainSubstrByWidth(headline, totalW - 16), left + 8, y, INK, false);
        y += 12;
        int cx = left + 8;
        int chipMaxX = right - 8;
        int chipRows = 1;
        for (String chip : ruleChips) {
            int cw = this.font.width(chip) + 8;
            if (cx > left + 8 && cx + cw > chipMaxX) {
                cx = left + 8;
                y += 16;
                chipRows++;
                if (chipRows > 3) break;
            }
            HoneyUi.drawRoundedBox(g, cx, y, cw, 13, chipBg, chipBd);
            g.text(this.font, chip, cx + 4, y + 3, chipInk, false);
            cx += cw + 4;
        }
        y += 19;

        // Bottom reassurance (word-wrapped cleanly from bottom so it never clips on any window width!)
        int wrapW = Math.max(80, totalW - 16);
        List<FormattedCharSequence> whenLines = this.font.split(Component.literal(whenLine), wrapW);
        int maxWhenLines = Math.min(2, whenLines.size());
        int whenTopY = cardY + cardH - 5 - maxWhenLines * 10;
        for (int i = 0; i < maxWhenLines; i++) {
            g.text(this.font, whenLines.get(i), left + 8, whenTopY + i * 10, TIP_GREEN, false);
        }

        // Section 2: Special benefit (word-wrapped cleanly above the bottom reassurance)
        if (y + 18 <= whenTopY - 2) {
            g.text(this.font, specialTitle, left + 8, y, 0xFF92400E, false);
            y += 11;
            List<FormattedCharSequence> specLines = this.font.split(Component.literal(specialLine), wrapW);
            for (FormattedCharSequence line : specLines) {
                if (y + 9 > whenTopY - 3) break;
                g.text(this.font, line, left + 8, y, MUTED_INK, false);
                y += 10;
            }
        }
    }

    /** Draws a crisp 7x5 pixel-art checkmark centered at (cx, cy), replacing Minecraft's spindly Unicode ✓ glyph. */
    private static void drawPixelCheckmark(GuiGraphicsExtractor g, int cx, int cy, int color) {
        g.fill(cx - 3, cy,     cx - 2, cy + 2, color);
        g.fill(cx - 2, cy + 1, cx - 1, cy + 3, color);
        g.fill(cx - 1, cy + 2, cx,     cy + 4, color);
        g.fill(cx,     cy + 1, cx + 1, cy + 3, color);
        g.fill(cx + 1, cy,     cx + 2, cy + 2, color);
        g.fill(cx + 2, cy - 1, cx + 3, cy + 1, color);
        g.fill(cx + 3, cy - 2, cx + 4, cy,     color);
    }

    /** Draws a compact 5x5 pixel-art checkmark at top-left (x, y) for badges, filter pills, and rank rows. */
    private static void drawMiniCheckmark(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x,     y + 2, x + 1, y + 4, color);
        g.fill(x + 1, y + 3, x + 2, y + 5, color);
        g.fill(x + 2, y + 2, x + 3, y + 4, color);
        g.fill(x + 3, y + 1, x + 4, y + 3, color);
        g.fill(x + 4, y,     x + 5, y + 2, color);
    }

    private void renderHelpPage(GuiGraphicsExtractor g, int topY, int areaH) {
        int left = marginX + 10;
        int maxW = (pageX + pageW - 12) - left;

        g.text(this.font, "So klappt dein Bienen-Heft!", left, topY + 4, 0xFF92400E, false);
        g.fill(left, topY + 15, pageX + pageW - 12, topY + 16, RULE_LINE);

        // Step 1
        int y1 = topY + 20;
        g.text(this.font, "1. Wörter sammeln:", left, y1, INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("Verbesserte Wörter aus dem Chat landen hier.", maxW), left + 8, y1 + 10, MUTED_INK, false);

        // Step 2 (with live visual honeycombs!)
        int y2 = y1 + 24;
        g.text(this.font, "2. Honigwaben füllen:", left, y2, INK, false);
        int cellsX = left + this.font.width("2. Honigwaben füllen:") + 8;
        drawHoneycombCell(g, cellsX, y2 - 1, true);
        drawHoneycombCell(g, cellsX + 12, y2 - 1, true);
        drawHoneycombCell(g, cellsX + 24, y2 - 1, false);
        g.text(this.font, this.font.plainSubstrByWidth("Schreib ein Wort im Chat richtig oder klick auf Üben ›.", maxW), left + 8, y2 + 11, MUTED_INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("Kurze Denk-Pause zwischen den Waben — 3 volle = Kann ich!", maxW), left + 8, y2 + 21, TIP_GREEN, false);

        // Step 3 (Training tab, clean-chat collector & daily start star)
        int y3 = y2 + 34;
        g.text(this.font, "3. Training, Mix & Sterne ★:", left, y3, INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("Im Tab „Training“: Bunter 5-Satz-Mix (+1–2 ★) & Einzelregeln!", maxW), left + 8, y3 + 10, 0xFF0369A1, false);
        g.text(this.font, this.font.plainSubstrByWidth("5 fehlerfreie Nachrichten = +2 ★ · 1. Übung/Tag = +1 ★!", maxW), left + 8, y3 + 20, TIP_GREEN, false);

        // Step 4 (Empowering AI-literacy note: even the bee can make mistakes!)
        int y4 = y3 + 34;
        g.text(this.font, "4. Du bist der Chef:", left, y4, 0xFF92400E, false);
        g.text(this.font, this.font.plainSubstrByWidth("Auch die Biene irrt sich manchmal — du entscheidest immer selbst!", maxW), left + 8, y4 + 10, MUTED_INK, false);
        g.text(this.font, this.font.plainSubstrByWidth("Kennt sie ein Wort nicht? Bring es ihr unten im „Wörterbuch“ bei!", maxW), left + 8, y4 + 20, 0xFF0369A1, false);
    }

    private void renderProgressTab(
        GuiGraphicsExtractor g,
        int mouseX,
        int mouseY,
        int listY,
        int listH,
        int totalStars,
        ProgressStats.RankStatus rankStatus
    ) {
        dismissRects.clear();
        rowRects.clear();
        ruleRowRects.clear();
        trainingFilterRects.clear();
        progressRangeRects.clear();
        metricCardRects.clear();
        lastMaxScroll = 0;
        draggingScrollbar = false;

        int contentLeft = marginX + 6;
        int contentRight = pageX + pageW - 10;
        int contentW = contentRight - contentLeft;
        if (contentW < 100 || listH < 100) return;

        ProgressStats.PeriodSummary summary = BienenHeft.getProgressSummary(progressRange);
        boolean adaptive = ModConfig.get().adaptiveScaffolding;
        LearnerProfile.Level level = LearnerProfileStore.level();
        int levelNum = adaptive ? (level != null ? level.level() : 1) : 3;

        // 1) y = 1..15 (15px): Zeitraum-Leiste (100% pure Fortschritt — Tipp-Pakete live cleanly in the header!)
        int rangeY = listY + 1;
        int rangeH = 15;
        int rx = contentLeft;
        for (ProgressStats.Range r : ProgressStats.Range.values()) {
            int rw = this.font.width(r.label()) + 10;
            boolean active = (progressRange == r);
            boolean rHover = mouseX >= rx && mouseX <= rx + rw && mouseY >= rangeY && mouseY <= rangeY + rangeH;
            int bg = active ? 0xFFFEF3C7 : (rHover ? 0xFFF4E8C8 : 0xFFFDF8EB);
            int border = active ? 0xFFD97706 : (rHover ? 0xFFC4A876 : 0xFFDCCCAE);
            int ink = active ? 0xFF92400E : (rHover ? INK : MUTED_INK);
            HoneyUi.drawRoundedBox(g, rx, rangeY, rw, rangeH, bg, border);
            g.text(this.font, r.label(), rx + 5, rangeY + 4, ink, false);
            progressRangeRects.add(new RangeHitRect(rx, rangeY, rw, rangeH, r));
            rx += rw + 4;
        }
        String activeDaysLbl = "Aktive Tage: " + summary.activeDays();
        int activeDaysW = this.font.width(activeDaysLbl);
        int activeDaysX = contentRight - activeDaysW;
        if (activeDaysX >= rx + 4) {
            g.text(this.font, activeDaysLbl, activeDaysX, rangeY + 4, MUTED_INK, false);
        }

        // 2) y = 19..46 (28px): 4 clickable metric tiles (Sicherheit | Sterne | Gemeistert | Geübt)
        int tileY = listY + 19;
        int tileH = 28;
        int tileGap = 4;
        int baseTileW = (contentW - tileGap * 3) / 4;
        int overallAcc = summary.overallAccuracyPercent();

        ProgressStats.ChartMetric[] metrics = {
            ProgressStats.ChartMetric.ACCURACY,
            ProgressStats.ChartMetric.STARS,
            ProgressStats.ChartMetric.MASTERED,
            ProgressStats.ChartMetric.PRACTICED
        };
        String[] tileValues = {
            overallAcc >= 0 ? (overallAcc + " %") : "—",
            summary.beesEarned() + " ★",
            String.valueOf(summary.masteredWords()),
            String.valueOf(summary.practicedCount())
        };
        String[] tileLabels = {"Sicherheit", "Sterne", "Gemeistert", "Geübt"};
        int[] tileAccents = {0xFF16A34A, 0xFFF59E0B, PROGRESS_STRIPE, TRAINING_STRIPE};
        int[] tileActiveBgs = {0xFFEDF7EE, 0xFFFEF3C7, 0xFFF5ECFF, 0xFFEBF7FE};
        int[] tileActiveBorders = {0xFF16A34A, 0xFFD97706, 0xFF9333EA, 0xFF0284C7};
        int[] tileValInks = {0xFF166534, 0xFF92400E, 0xFF6B21A8, 0xFF0369A1};
        String[] tileTips = {
            "Direkt richtige Wörter im Chat (Klick für Kurve)",
            "Gesammelte Sterne ★ durch Schreiben & Üben (Klick für Balken)",
            "Wörter mit 3 vollen Honigwaben (Klick für Balken)",
            "Abgeschlossene Übungen & 5-Satz-Mix (Klick für Balken)"
        };

        int tx = contentLeft;
        for (int i = 0; i < 4; i++) {
            int tw = (i == 3) ? (contentRight - tx) : baseTileW;
            boolean isActive = (progressRange != ProgressStats.Range.ALL_TIME) && (progressMetric == metrics[i]);
            boolean tHover = mouseX >= tx && mouseX <= tx + tw && mouseY >= tileY && mouseY <= tileY + tileH;

            int bg = isActive ? tileActiveBgs[i] : (tHover ? 0xFFFDF4D7 : 0xFFFFFBF0);
            int border = isActive ? tileActiveBorders[i] : (tHover ? 0xFFD97706 : 0xFFE2CCA2);
            HoneyUi.drawRoundedBox(g, tx, tileY, tw, tileH, bg, border);
            g.fill(tx + 1, tileY + 1, tx + tw - 1, tileY + (isActive ? 4 : 3), tileAccents[i]);

            String val = this.font.plainSubstrByWidth(tileValues[i], tw - 6);
            String lbl = this.font.plainSubstrByWidth(tileLabels[i], tw - 6);
            int valColor = isActive ? tileValInks[i] : (i == 0 && overallAcc >= 0 ? 0xFF166534 : (i == 1 ? 0xFF92400E : INK));
            g.text(this.font, val, tx + (tw - this.font.width(val)) / 2, tileY + 6, valColor, false);
            g.text(this.font, lbl, tx + (tw - this.font.width(lbl)) / 2, tileY + 17, isActive ? INK : MUTED_INK, false);

            if (isActive) {
                // Centered 5x3 pixel pointer directly below the active tile pointing toward the chart
                int px = tx + tw / 2;
                int py = tileY + tileH;
                g.fill(px - 2, py, px + 3, py + 1, border);
                g.fill(px - 1, py + 1, px + 2, py + 2, border);
                g.fill(px, py + 2, px + 1, py + 3, border);
            }

            metricCardRects.add(new MetricHitRect(tx, tileY, tw, tileH, metrics[i]));
            if (tHover) {
                progressTooltip = tileTips[i];
                progressTooltipX = tx + tw / 2;
                progressTooltipY = tileY;
            }
            tx += tw + tileGap;
        }

        // 3) Generous dynamic-height chart / all-time card (~91px at 480x270 up to ~149px on large windows!)
        int footerY = listY + listH - 9;
        int chartY = listY + 51;
        int chartH = Math.max(48, (footerY - 3) - chartY);
        HoneyUi.drawRoundedBox(g, contentLeft, chartY, contentW, chartH, 0xFFFFFBF0, 0xFFDCCCAE);

        if (progressRange == ProgressStats.Range.ALL_TIME) {
            renderAllTimeMilestoneCard(g, mouseX, mouseY, contentLeft, contentRight, contentW, chartY, chartH, totalStars, rankStatus);
        } else if (progressMetric == ProgressStats.ChartMetric.ACCURACY) {
            renderAccuracyLineChart(g, mouseX, mouseY, contentLeft, contentRight, contentW, chartY, chartH, summary);
        } else {
            renderMetricBarChart(g, mouseX, mouseY, contentLeft, contentRight, contentW, chartY, chartH, summary, progressMetric);
        }

        // 5) Encouraging bottom footer line
        boolean anyLifetime = BienenHeft.getTotalActiveDays() > 0
            || totalStars > 0
            || BienenHeft.getTotalWordsChecked() > 0
            || !BienenHeft.getPracticeWords().isEmpty()
            || !BienenHeft.getMasteredWords().isEmpty();
        String footer = ProgressStats.encouragingFooter(progressRange, summary, levelNum, anyLifetime);
        String fitFooter = this.font.plainSubstrByWidth(footer, contentW);
        int footerX = contentLeft + (contentW - this.font.width(fitFooter)) / 2;
        g.text(this.font, fitFooter, footerX, footerY, TIP_GREEN, false);
    }

    private void renderAccuracyLineChart(
        GuiGraphicsExtractor g,
        int mouseX,
        int mouseY,
        int contentLeft,
        int contentRight,
        int contentW,
        int chartY,
        int chartH,
        ProgressStats.PeriodSummary summary
    ) {
        List<ProgressStats.Bucket> rawBuckets = summary.buckets();
        int minWords = Math.max(1, summary.minWordsForDot());

        int firstValidRaw = -1;
        int validCountRaw = 0;
        for (int i = 0; i < rawBuckets.size(); i++) {
            if (rawBuckets.get(i).hasValidAccuracy(minWords)) {
                if (firstValidRaw < 0) firstValidRaw = i;
                validCountRaw++;
            }
        }

        // Friendly cold-start card when no bucket meets the minimum word count yet
        if (validCountRaw == 0) {
            int centerY = chartY + chartH / 2;
            BeeSprite.drawMiniBee(g, contentLeft + 12, centerY - 7);
            int textLeft = contentLeft + 34;
            int maxTextW = Math.max(60, contentRight - textLeft - 8);
            String line1 = "Schreib-Sicherheit startet ab " + minWords + " Wörtern im Chat!";
            String line2 = "Klick oben auf Sterne ★, Gemeistert oder Geübt für Balken.";
            g.text(this.font, this.font.plainSubstrByWidth(line1, maxTextW), textLeft, centerY - 10, INK, false);
            g.text(this.font, this.font.plainSubstrByWidth(line2, maxTextW), textLeft, centerY + 2, MUTED_INK, false);
            return;
        }

        // Proud Day-1 start card when only 1 active data point exists (no empty desert + lone dot on the right edge!)
        if (validCountRaw == 1) {
            ProgressStats.Bucket only = rawBuckets.get(firstValidRaw);
            int centerY = chartY + chartH / 2;
            BeeSprite.drawMiniBee(g, contentLeft + 12, centerY - 7);
            int textLeft = contentLeft + 34;
            int maxTextW = Math.max(60, contentRight - textLeft - 8);

            String pill = only.accuracyPercent() + " % sicher";
            int pw = this.font.width(pill) + 10;
            HoneyUi.drawRoundedBox(g, textLeft, centerY - 14, pw, 14, 0xFFDCFCE7, 0xFF22C55E);
            g.text(this.font, pill, textLeft + 5, centerY - 11, 0xFF166534, false);

            String countLbl = only.correctWordsChecked() + " von " + only.totalWordsChecked() + " Wörtern direkt richtig!";
            int countX = textLeft + pw + 6;
            if (contentRight - countX - 6 >= 60) {
                g.text(this.font, this.font.plainSubstrByWidth(countLbl, contentRight - countX - 6), countX, centerY - 11, INK, false);
            }
            String hint = "Starker Start! Ab dem 2. aktiven Tag wächst hier deine Verlaufskurve.";
            g.text(this.font, this.font.plainSubstrByWidth(hint, maxTextW), textLeft, centerY + 4, MUTED_INK, false);
            return;
        }

        // Trim leading empty days/months before the child's very first active bucket in 30-day & 1-year views
        // (keeps 7 Tage as a crisp Mon..Sun week and preserves real vacation/rest gaps BETWEEN active buckets!)
        List<ProgressStats.Bucket> buckets = (progressRange != ProgressStats.Range.WEEK_7D && firstValidRaw > 0)
            ? rawBuckets.subList(firstValidRaw, rawBuckets.size())
            : rawBuckets;
        int n = buckets.size();

        List<Integer> validIndices = new ArrayList<>();
        int minValidPct = 100;
        for (int i = 0; i < n; i++) {
            ProgressStats.Bucket b = buckets.get(i);
            if (b.hasValidAccuracy(minWords)) {
                validIndices.add(i);
                minValidPct = Math.min(minValidPct, b.accuracyPercent());
            }
        }

        // Adaptive Y-axis bounds (yMin..100)
        int rawFloor = (int) Math.floor((minValidPct - 5.0) / 10.0) * 10;
        int yMin = Math.max(0, Math.min(80, rawFloor));
        int yMid = (100 + yMin) / 2;

        // Calm header strip inside chart when there is vertical headroom
        if (chartH >= 72) {
            int delta = summary.accuracyTrendDelta();
            int overallAcc = summary.overallAccuracyPercent();
            int rightReserve = 0;
            if (delta >= 2) {
                String badge = "↗ +" + delta + " seit Start";
                int bw = this.font.width(badge) + 8;
                int bx = contentRight - bw - 6;
                HoneyUi.drawRoundedBox(g, bx, chartY + 3, bw, 12, 0xFFDCFCE7, 0xFF22C55E);
                g.text(this.font, badge, bx + 4, chartY + 5, 0xFF166534, false);
                rightReserve = bw + 10;
            } else if (overallAcc >= 0) {
                String avgLbl = "Ø " + overallAcc + " von 100";
                int aw = this.font.width(avgLbl);
                g.text(this.font, avgLbl, contentRight - aw - 7, chartY + 5, MUTED_INK, false);
                rightReserve = aw + 12;
            }
            String title = "Schreib-Sicherheit (richtig von 100)";
            int maxTitleW = Math.max(40, contentW - 16 - rightReserve);
            g.text(this.font, this.font.plainSubstrByWidth(title, maxTitleW), contentLeft + 8, chartY + 5, 0xFF166534, false);
        }

        int plotTop = chartY + (chartH >= 72 ? 19 : 7);
        int axisY = chartY + chartH - 11;
        int plotBottom = axisY - 4;
        int plotH = Math.max(18, plotBottom - plotTop);
        int plotLeft = contentLeft + 28;
        int plotRight = contentRight - 8;
        int plotW = Math.max(40, plotRight - plotLeft);

        // 3 gentle horizontal gridlines & right-aligned Y-axis labels
        int midY = plotTop + plotH / 2;
        g.fill(plotLeft, plotTop, plotRight, plotTop + 1, 0xFFEDE2C8);
        g.fill(plotLeft, midY, plotRight, midY + 1, 0xFFEDE2C8);
        g.fill(plotLeft, plotBottom, plotRight, plotBottom + 1, 0xFFE2CCA2);

        String topLbl = "100%";
        g.text(this.font, topLbl, plotLeft - 3 - this.font.width(topLbl), plotTop - 3, MUTED_INK, false);
        if (chartH >= 68) {
            String midLbl = yMid + "%";
            g.text(this.font, midLbl, plotLeft - 3 - this.font.width(midLbl), midY - 3, MUTED_INK, false);
        }
        String botLbl = yMin + "%";
        g.text(this.font, botLbl, plotLeft - 3 - this.font.width(botLbl), plotBottom - 4, MUTED_INK, false);

        double slotW = (double) plotW / Math.max(1, n);
        int[] xs = new int[n];
        double[] ys = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = plotLeft + (int) Math.round((i + 0.5) * slotW);
            ProgressStats.Bucket b = buckets.get(i);
            if (b.hasValidAccuracy(minWords)) {
                double norm = Math.max(0.0, Math.min(1.0, (b.accuracyPercent() - yMin) / (double) (100 - yMin)));
                ys[i] = plotBottom - norm * plotH;
            } else {
                ys[i] = plotBottom;
            }
        }

        // Single valid point: calm dotted horizontal preview line
        if (validIndices.size() == 1) {
            int onlyIdx = validIndices.get(0);
            int py = (int) Math.round(ys[onlyIdx]);
            for (int x = plotLeft; x < plotRight; x++) {
                if (((x - plotLeft) % 6) < 2) {
                    g.fill(x, py, x + 1, py + 1, 0x6616A34A);
                }
            }
        } else {
            // Xiaolin-Wu smooth column-sweep curve for adjacent segments + calm dashed bridge across gaps
            for (int k = 0; k + 1 < validIndices.size(); k++) {
                int idxA = validIndices.get(k);
                int idxB = validIndices.get(k + 1);
                int x0 = xs[idxA];
                int x1 = xs[idxB];
                double y0 = ys[idxA];
                double y1 = ys[idxB];
                boolean adjacent = (idxB == idxA + 1);

                if (adjacent) {
                    int prevCoreY = (int) Math.floor(y0);
                    for (int x = x0; x <= x1; x++) {
                        double t = (x1 == x0) ? 0.0 : (x - x0) / (double) (x1 - x0);
                        double yf = y0 + t * (y1 - y0);
                        int yFloor = (int) Math.floor(yf);
                        double frac = yf - yFloor;

                        // Soft 2-step emerald area fill under curve
                        int fillTop = Math.min(plotBottom, yFloor + 1);
                        if (fillTop < plotBottom) {
                            int midFill = fillTop + (plotBottom - fillTop) / 2;
                            if (midFill > fillTop) {
                                g.fill(x, fillTop, x + 1, midFill, 0x3022C55E);
                            }
                            if (plotBottom > midFill) {
                                g.fill(x, midFill, x + 1, plotBottom, 0x1222C55E);
                            }
                        }

                        // Vertical bridge protection on steep slopes
                        if (x > x0 && Math.abs(yFloor - prevCoreY) > 1) {
                            int bridgeTop = Math.max(plotTop, Math.min(prevCoreY, yFloor));
                            int bridgeBot = Math.min(plotBottom, Math.max(prevCoreY, yFloor) + 1);
                            g.fill(x, bridgeTop, x + 1, bridgeBot, 0xFF16A34A);
                        }
                        prevCoreY = yFloor;

                        // Smooth 2px Xiaolin-Wu emerald line with subpixel AA edges
                        if (yFloor >= plotTop - 1 && yFloor <= plotBottom) {
                            g.fill(x, yFloor, x + 1, yFloor + 1, withAlpha(0x16A34A, 1.0 - frac));
                        }
                        if (yFloor + 1 >= plotTop && yFloor + 1 <= plotBottom) {
                            g.fill(x, yFloor + 1, x + 1, yFloor + 2, 0xFF16A34A);
                        }
                        if (yFloor + 2 >= plotTop && yFloor + 2 <= plotBottom && frac > 0.05) {
                            g.fill(x, yFloor + 2, x + 1, yFloor + 3, withAlpha(0x16A34A, frac));
                        }
                    }
                } else {
                    // Calm dashed bridge across rest days / pauses (never plunges to 0!)
                    for (int x = x0; x <= x1; x++) {
                        if (((x - x0) % 6) < 3) {
                            double t = (x1 == x0) ? 0.0 : (x - x0) / (double) (x1 - x0);
                            int yi = Math.max(plotTop, Math.min(plotBottom, (int) Math.round(y0 + t * (y1 - y0))));
                            g.fill(x, yi, x + 1, yi + 1, 0x9916A34A);
                        }
                    }
                }
            }
        }

        // Hover slot detection
        int hoveredIdx = -1;
        if (mouseX >= plotLeft && mouseX <= plotRight && mouseY >= plotTop - 5 && mouseY <= axisY + 9) {
            int rawIdx = (int) Math.floor((mouseX - plotLeft) / slotW);
            hoveredIdx = Math.max(0, Math.min(n - 1, rawIdx));
        }

        if (hoveredIdx >= 0 && buckets.get(hoveredIdx).hasValidAccuracy(minWords)) {
            g.fill(xs[hoveredIdx], plotTop, xs[hoveredIdx] + 1, plotBottom, 0x3316A34A);
        }

        // Draw points, milestone diamonds, partial-word dots & X-axis labels
        for (int i = 0; i < n; i++) {
            ProgressStats.Bucket b = buckets.get(i);
            boolean isHovered = (i == hoveredIdx);
            if (b.hasValidAccuracy(minWords)) {
                int py = (int) Math.round(ys[i]);
                drawRoundDataPoint(g, xs[i], py, b.todayOrCurrent(), isHovered);
                if (b.levelUpHere()) {
                    int dy = (py - 7 >= chartY + 3) ? (py - 7) : (py + 7);
                    drawMilestoneDiamond(g, xs[i], dy);
                }
            } else if (b.totalWordsChecked() > 0) {
                int dotColor = isHovered ? 0xFFD97706 : 0xFFDCCCAE;
                g.fill(xs[i] - 1, plotBottom - 2, xs[i] + 2, plotBottom + 1, dotColor);
            } else {
                g.fill(xs[i], plotBottom - 1, xs[i] + 1, plotBottom + 1, isHovered ? 0xFFD4BE94 : 0xFFE5D5B5);
            }

            if (progressRange == ProgressStats.Range.WEEK_7D) {
                String lbl = b.shortLabel();
                int lw = this.font.width(lbl);
                g.text(this.font, lbl, xs[i] - lw / 2, axisY, b.todayOrCurrent() ? 0xFFB45309 : MUTED_INK, false);
            } else if (progressRange == ProgressStats.Range.YEAR_12M && !b.monthAxisLabel().isEmpty()) {
                String lbl = b.monthAxisLabel();
                int lw = this.font.width(lbl);
                int lx = Math.max(plotLeft, Math.min(plotRight - lw, xs[i] - lw / 2));
                g.text(this.font, lbl, lx, axisY, b.todayOrCurrent() ? 0xFFB45309 : MUTED_INK, false);
            }
        }

        if (progressRange == ProgressStats.Range.MONTH_30D) {
            drawMonthAxisMarkers(g, plotLeft, plotW, axisY, buckets);
        }

        if (hoveredIdx >= 0) {
            ProgressStats.Bucket b = buckets.get(hoveredIdx);
            progressTooltip = formatAccuracyBucketTooltip(b, minWords);
            progressTooltipX = xs[hoveredIdx];
            progressTooltipY = chartY + 4;
        }
    }

    private void renderMetricBarChart(
        GuiGraphicsExtractor g,
        int mouseX,
        int mouseY,
        int contentLeft,
        int contentRight,
        int contentW,
        int chartY,
        int chartH,
        ProgressStats.PeriodSummary summary,
        ProgressStats.ChartMetric metric
    ) {
        int barMain, barTop, barShade, barHoverBorder, barHoverFill, titleColor;
        String headerTitle;
        switch (metric) {
            case MASTERED -> {
                barMain = PROGRESS_STRIPE;
                barTop = 0xFFC084FC;
                barShade = 0xFF7E22CE;
                barHoverBorder = 0xFF6B21A8;
                barHoverFill = 0xFFD8B4FE;
                titleColor = 0xFF6B21A8;
                headerTitle = "Gemeisterte Wörter (3/3 Honigwaben)";
            }
            case PRACTICED -> {
                barMain = TRAINING_STRIPE;
                barTop = 0xFF7DD3FC;
                barShade = 0xFF0284C7;
                barHoverBorder = 0xFF0369A1;
                barHoverFill = 0xFFBAE6FD;
                titleColor = 0xFF0369A1;
                headerTitle = "Übungsrunden & Wort-Übungen";
            }
            default -> {
                barMain = 0xFFF59E0B;
                barTop = 0xFFFBBF24;
                barShade = 0xFFD97706;
                barHoverBorder = 0xFFB45309;
                barHoverFill = 0xFFFDE047;
                titleColor = 0xFF92400E;
                headerTitle = "Gesammelte Sterne ★";
            }
        }

        if (chartH >= 72) {
            g.text(this.font, this.font.plainSubstrByWidth(headerTitle, contentW - 16),
                contentLeft + 8, chartY + 5, titleColor, false);
        }

        int topPad = chartH >= 72 ? 18 : 7;
        int axisY = chartY + chartH - 11;
        int baseY = axisY - 3;
        int maxBarH = Math.max(16, baseY - (chartY + topPad));

        int midLineY = chartY + topPad + maxBarH / 2;
        g.fill(contentLeft + 8, midLineY, contentRight - 8, midLineY + 1, 0xFFF3EAD4);
        g.fill(contentLeft + 8, baseY, contentRight - 8, baseY + 1, 0xFFE5D5B5);

        List<ProgressStats.Bucket> rawBuckets = summary.buckets();
        if (rawBuckets.isEmpty()) return;

        // Trim leading empty buckets before the child's first active period in 30-day & 1-year views
        List<ProgressStats.Bucket> buckets = rawBuckets;
        if (progressRange != ProgressStats.Range.WEEK_7D) {
            int firstActive = -1;
            for (int i = 0; i < rawBuckets.size(); i++) {
                ProgressStats.Bucket b = rawBuckets.get(i);
                if (metricBucketValue(b, metric) > 0 || b.hasActivity()) {
                    firstActive = i;
                    break;
                }
            }
            if (firstActive > 0) {
                buckets = rawBuckets.subList(firstActive, rawBuckets.size());
            }
        }

        int maxVal = 1;
        for (ProgressStats.Bucket b : buckets) {
            int val = metricBucketValue(b, metric);
            if (val > maxVal) {
                maxVal = val;
            }
        }

        int innerLeft = contentLeft + 10;
        int innerRight = contentRight - 10;
        int innerW = Math.max(40, innerRight - innerLeft);
        double slotW = (double) innerW / buckets.size();
        int barW = buckets.size() <= 7
            ? Math.min(26, Math.max(14, (int) (slotW * 0.50)))
            : (buckets.size() <= 16
                ? Math.min(16, Math.max(8, (int) (slotW * 0.62)))
                : Math.min(10, Math.max(5, (int) (slotW * 0.68))));

        for (int i = 0; i < buckets.size(); i++) {
            ProgressStats.Bucket b = buckets.get(i);
            int slotStart = innerLeft + (int) Math.round(i * slotW);
            int slotEnd = innerLeft + (int) Math.round((i + 1) * slotW);
            int slotCenter = (slotStart + slotEnd) / 2;
            int bx = slotCenter - barW / 2;

            boolean barHover = mouseX >= slotStart && mouseX < slotEnd
                && mouseY >= chartY + 3 && mouseY <= chartY + chartH - 2;

            int val = metricBucketValue(b, metric);
            if (val > 0) {
                int barH = Math.max(4, (int) Math.round((val / (double) maxVal) * maxBarH));
                int by = baseY - barH;
                if (barHover) {
                    g.fill(bx - 1, by - 1, bx + barW + 1, baseY + 1, barHoverBorder);
                    g.fill(bx, by, bx + barW, baseY, barHoverFill);
                } else {
                    g.fill(bx, by, bx + barW, baseY, barMain);
                    g.fill(bx, by, bx + barW, Math.min(baseY, by + 2), barTop);
                    if (barW >= 6) {
                        g.fill(bx + barW - 1, by + 1, bx + barW, baseY, barShade);
                    }
                }
                if (b.todayOrCurrent()) {
                    g.fill(bx, baseY, bx + barW, baseY + 1, barHoverBorder);
                }
            } else {
                // Rest day: gentle warm cream dot on baseline — never red, never a punishing "0"!
                int dotColor = barHover ? 0xFFD4BE94 : 0xFFE5D5B5;
                g.fill(slotCenter - 1, baseY - 2, slotCenter + 2, baseY, dotColor);
            }

            if (progressRange == ProgressStats.Range.WEEK_7D) {
                String lbl = b.shortLabel();
                int lw = this.font.width(lbl);
                int lblColor = b.todayOrCurrent() ? 0xFFB45309 : MUTED_INK;
                g.text(this.font, lbl, slotCenter - lw / 2, axisY, lblColor, false);
            } else if (progressRange == ProgressStats.Range.YEAR_12M && !b.monthAxisLabel().isEmpty()) {
                String lbl = b.monthAxisLabel();
                int lw = this.font.width(lbl);
                int lx = Math.max(innerLeft, Math.min(innerRight - lw, slotCenter - lw / 2));
                g.text(this.font, lbl, lx, axisY, b.todayOrCurrent() ? 0xFFB45309 : MUTED_INK, false);
            }

            if (barHover) {
                progressTooltip = formatBucketTooltip(b);
                progressTooltipX = slotCenter;
                progressTooltipY = chartY + 4;
            }
        }

        if (progressRange == ProgressStats.Range.MONTH_30D) {
            drawMonthAxisMarkers(g, innerLeft, innerW, axisY, buckets);
        }
    }

    private void drawMonthAxisMarkers(GuiGraphicsExtractor g, int left, int width, int axisY, List<ProgressStats.Bucket> buckets) {
        if (buckets == null || buckets.isEmpty()) return;
        if (buckets.size() >= 15) {
            g.text(this.font, "vor 30T", left, axisY, MUTED_INK, false);
            String m20 = "vor 20T";
            g.text(this.font, m20, left + width / 3 - this.font.width(m20) / 2, axisY, MUTED_INK, false);
            String m10 = "vor 10T";
            g.text(this.font, m10, left + (width * 2) / 3 - this.font.width(m10) / 2, axisY, MUTED_INK, false);
            String todayLbl = "Heute";
            g.text(this.font, todayLbl, left + width - this.font.width(todayLbl), axisY, 0xFFB45309, false);
            return;
        }
        String todayLbl = "Heute";
        if (buckets.size() == 1) {
            g.text(this.font, todayLbl, left + (width - this.font.width(todayLbl)) / 2, axisY, 0xFFB45309, false);
            return;
        }
        String startLbl = buckets.get(0).shortLabel();
        g.text(this.font, startLbl, left, axisY, MUTED_INK, false);
        if (buckets.size() >= 5) {
            String midLbl = buckets.get(buckets.size() / 2).shortLabel();
            g.text(this.font, midLbl, left + (width - this.font.width(midLbl)) / 2, axisY, MUTED_INK, false);
        }
        g.text(this.font, todayLbl, left + width - this.font.width(todayLbl), axisY, 0xFFB45309, false);
    }

    private static int metricBucketValue(ProgressStats.Bucket b, ProgressStats.ChartMetric metric) {
        return switch (metric) {
            case STARS -> b.beesEarned();
            case MASTERED -> b.masteredWords();
            case PRACTICED -> b.practicedCount();
            case ACCURACY -> Math.max(0, b.accuracyPercent());
        };
    }

    private static int withAlpha(int rgb, double alpha) {
        int a = Math.max(0, Math.min(255, (int) Math.round(alpha * 255.0)));
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    private static void drawRoundDataPoint(GuiGraphicsExtractor g, int cx, int cy, boolean isToday, boolean hovered) {
        if (hovered) {
            g.fill(cx - 2, cy - 3, cx + 3, cy + 4, 0xFFB45309);
            g.fill(cx - 3, cy - 2, cx + 4, cy + 3, 0xFFB45309);
            g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFFFDE047);
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFF16A34A);
            g.fill(cx, cy, cx + 1, cy + 1, 0xFFFEF08A);
            return;
        }
        g.fill(cx - 1, cy - 2, cx + 2, cy + 3, 0xFFFFFBF0);
        g.fill(cx - 2, cy - 1, cx + 3, cy + 2, 0xFFFFFBF0);
        int core = isToday ? 0xFFD97706 : 0xFF16A34A;
        int shine = isToday ? 0xFFFEF08A : 0xFF86EFAC;
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, core);
        g.fill(cx, cy - 1, cx + 1, cy, shine);
    }

    private static void drawMilestoneDiamond(GuiGraphicsExtractor g, int cx, int cy) {
        int border = 0xFFB45309;
        int core = 0xFFFACC15;
        g.fill(cx, cy - 2, cx + 1, cy + 3, border);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, border);
        g.fill(cx - 2, cy, cx + 3, cy + 1, border);
        g.fill(cx, cy - 1, cx + 1, cy + 2, core);
        g.fill(cx - 1, cy, cx + 2, cy + 1, core);
        g.fill(cx, cy, cx + 1, cy + 1, 0xFFFFFFFF);
    }

    private static String formatAccuracyBucketTooltip(ProgressStats.Bucket b, int minWords) {
        if (b.hasValidAccuracy(minWords)) {
            StringBuilder sb = new StringBuilder();
            sb.append(b.fullLabel()).append(": ")
              .append(b.accuracyPercent()).append(" % sicher (")
              .append(b.correctWordsChecked()).append(" von ")
              .append(b.totalWordsChecked()).append(" Wörtern)");
            if (b.levelUpHere()) {
                sb.append(" · ★ Tipps ").append(b.maxActiveLevel()).append("/3 freigeschaltet!");
            }
            return sb.toString();
        }
        if (b.totalWordsChecked() > 0) {
            int w = b.totalWordsChecked();
            return b.fullLabel() + ": " + w + (w == 1 ? " Wort" : " Wörter")
                + " geschrieben (ab " + minWords + " Wörtern erscheint ein Punkt)";
        }
        return b.fullLabel() + ": Ruhetag — Pausen gehören zum Lernen!";
    }

    private static String formatBucketTooltip(ProgressStats.Bucket b) {
        if (!b.hasActivity()) {
            return b.fullLabel() + ": Ruhetag — Pausen gehören zum Lernen!";
        }
        List<String> parts = new ArrayList<>(5);
        if (b.beesEarned() > 0) parts.add(b.beesEarned() + " ★");
        if (b.cleanMessages() > 0) parts.add(b.cleanMessages() + " fehlerfreie Nachr.");
        if (b.masteredWords() > 0) parts.add(b.masteredWords() + " gemeistert");
        if (b.practicedCount() > 0) parts.add(b.practicedCount() + "× geübt");
        if (parts.isEmpty() && b.improvedWords() > 0) parts.add(b.improvedWords() + " verbessert");
        if (parts.isEmpty() && b.totalWordsChecked() > 0) parts.add(b.totalWordsChecked() + " Wörter");
        return b.fullLabel() + ": " + String.join(" · ", parts);
    }

    private void renderAllTimeMilestoneCard(
        GuiGraphicsExtractor g,
        int mouseX,
        int mouseY,
        int contentLeft,
        int contentRight,
        int contentW,
        int chartY,
        int chartH,
        int totalStars,
        ProgressStats.RankStatus rankStatus
    ) {
        int innerLeft = contentLeft + 8;
        int innerRight = contentRight - 8;
        int innerW = innerRight - innerLeft;

        String leftHead = "Rang: " + rankStatus.displayName();
        int missing = Math.max(1, rankStatus.nextGoal() - totalStars);
        String rightHead = "Noch " + missing + " ★ bis " + rankStatus.nextDisplayName();
        int rightHeadW = this.font.width(rightHead);
        g.text(this.font, this.font.plainSubstrByWidth(leftHead, Math.max(40, innerW - rightHeadW - 8)),
            innerLeft, chartY + 5, 0xFF78350F, false);
        g.text(this.font, rightHead, innerRight - rightHeadW, chartY + 5,
            rankStatus.goldenTier() >= 1 ? TIP_GREEN : MUTED_INK, false);

        int barY = chartY + 15;
        g.fill(innerLeft, barY, innerRight, barY + 5, 0xFFE8D8B5);
        float progress = (rankStatus.nextGoal() <= rankStatus.currentFloor()) ? 1.0f
            : Math.min(1.0f, Math.max(0.06f, (float) (totalStars - rankStatus.currentFloor()) / (rankStatus.nextGoal() - rankStatus.currentFloor())));
        int fillW = Math.max(4, Math.round(innerW * progress));
        g.fill(innerLeft, barY, innerLeft + fillW, barY + 5, 0xFFF59E0B);
        g.fill(innerLeft, barY, innerLeft + fillW, barY + 2, 0xFFFBBF24);

        // 2x2 milestone grid: Aktive Lerntage | Wörter geschrieben | Fehlerfreie Nachr. | Regeln ✦
        int gridTop = chartY + 23;
        int gridAvailH = Math.max(28, (chartY + chartH - 4) - gridTop);
        int gapX = 5;
        int gapY = gridAvailH >= 60 ? 5 : 2;
        int cellW = (innerW - gapX) / 2;
        int cellH = Math.min(34, Math.max(13, (gridAvailH - gapY) / 2));
        int totalGridH = cellH * 2 + gapY;
        int startY = gridTop + Math.max(0, (gridAvailH - totalGridH) / 2);

        int activeDays = BienenHeft.getTotalActiveDays();
        int wordsChecked = BienenHeft.getTotalWordsChecked();
        int cleanMsgs = BienenHeft.getTotalCleanMessages();
        int masteredRules = BienenHeft.getMasteredRuleCount();

        String[] values = {
            String.valueOf(activeDays),
            String.valueOf(wordsChecked),
            String.valueOf(cleanMsgs),
            String.valueOf(masteredRules)
        };
        String[] labels = {
            "Aktive Lerntage",
            "Wörter geschrieben",
            "Fehlerfreie Nachr.",
            "Regeln ✦"
        };
        String[] compactLines = {
            activeDays + (activeDays == 1 ? " Lerntag" : " Lerntage"),
            wordsChecked + " Wörter geschr.",
            cleanMsgs + " fehlerfreie Nachr.",
            masteredRules + (masteredRules == 1 ? " Regel ✦" : " Regeln ✦")
        };
        int[] bgs = {0xFFFEF3C7, 0xFFEDF7EE, 0xFFF5ECFF, TIP_CARD_BG};
        int[] borders = {0xFFE2CCA2, 0xFF86C596, 0xFFD8B4FE, TIP_CARD_BORDER};
        int[] inks = {0xFF78350F, TIP_GREEN, 0xFF6B21A8, TIP_CARD_INK};
        String[] tips = {
            "Aktive Tage mit Schreiben oder Üben — jeder Tag zählt!",
            "Im Chat geschriebene & geprüfte Wörter insgesamt",
            "Fehlerfreie Chat-Nachrichten (ab 3 Wörtern)",
            "Gemeisterte Sprachregeln im Training (3/3 Waben)"
        };

        boolean twoLine = cellH >= 24;
        for (int i = 0; i < 4; i++) {
            int col = i % 2;
            int row = i / 2;
            int cx = innerLeft + col * (cellW + gapX);
            int cw = (col == 1) ? (innerRight - cx) : cellW;
            int cy = startY + row * (cellH + gapY);
            boolean pHover = mouseX >= cx && mouseX <= cx + cw && mouseY >= cy && mouseY <= cy + cellH;
            HoneyUi.drawRoundedBox(g, cx, cy, cw, cellH, bgs[i], pHover ? 0xFFD97706 : borders[i]);

            if (twoLine) {
                int textTop = cy + Math.max(3, (cellH - 19) / 2);
                String val = this.font.plainSubstrByWidth(values[i], cw - 10);
                String lbl = this.font.plainSubstrByWidth(labels[i], cw - 10);
                g.text(this.font, val, cx + (cw - this.font.width(val)) / 2, textTop, inks[i], false);
                g.text(this.font, lbl, cx + (cw - this.font.width(lbl)) / 2, textTop + 10, MUTED_INK, false);
            } else {
                String fit = this.font.plainSubstrByWidth(compactLines[i], cw - 8);
                g.text(this.font, fit, cx + (cw - this.font.width(fit)) / 2, cy + (cellH - 8) / 2, inks[i], false);
            }

            if (pHover) {
                progressTooltip = tips[i];
                progressTooltipX = cx + cw / 2;
                progressTooltipY = cy;
            }
        }
    }

    private void renderTrainingTab(GuiGraphicsExtractor g, int mouseX, int mouseY, int listY, int listH) {
        ruleRowRects.clear();
        trainingFilterRects.clear();
        dismissRects.clear();
        rowRects.clear();

        // Clear 2-line hero button sits at (pageY + 42, h = 28), ending at listY + 27
        int heroBottom = (listY - 1) + 28;
        int filterY = heroBottom + 2;
        int filterH = 15;

        // 1) Compact filter pills row (Alle | Wort-Paare | Lautregeln) + subtle right legend
        int fx = marginX + 6;
        for (TrainingFilter f : TrainingFilter.values()) {
            int fw = this.font.width(f.label) + 10;
            boolean active = (trainingFilter == f);
            boolean fHover = mouseX >= fx && mouseX <= fx + fw && mouseY >= filterY && mouseY <= filterY + filterH;
            int bg = active ? 0xFFBAE6FD : (fHover ? 0xFFEFE3C8 : 0xFFF4ECDA);
            int border = active ? 0xFF0284C7 : (fHover ? 0xFFB89F78 : 0xFFD6C29F);
            int txtColor = active ? TIP_CARD_INK : (fHover ? INK : MUTED_INK);
            HoneyUi.drawRoundedBox(g, fx, filterY, fw, filterH, bg, border);
            g.text(this.font, f.label, fx + 5, filterY + 4, txtColor, false);
            trainingFilterRects.add(new FilterHitRect(fx, filterY, fw, filterH, f));
            fx += fw + 4;
        }
        String legend = "3 Waben → ✦ Meisterwabe";
        int lw = this.font.width(legend);
        int legendX = pageX + pageW - 10 - lw;
        if (legendX >= fx + 4) {
            g.text(this.font, legend, legendX, filterY + 4, MUTED_INK, false);
        }

        // 2) 2-column card grid right below the filter strip (fits 4 rows = 8 cards at 480x270)
        int gridTop = filterY + filterH + 2;
        int gridBottom = (pageY + pageH - 24) - 2;
        int gridH = gridBottom - gridTop;
        if (gridH < 26) return;

        Set<String> priorityIds = BienenHeft.getPriorityRuleIds();
        List<ClozeTrainer.RuleInfo> rules = new ArrayList<>();
        Map<String, int[]> ruleSnapshot = new HashMap<>(); // [level, remCd, triggers, needsReview(0/1)]
        for (ClozeTrainer.RuleInfo r : ClozeTrainer.getAllRules(ModConfig.get().swissGerman)) {
            if (trainingFilter == TrainingFilter.PAIRS && r.kind() != ClozeTrainer.Kind.CONFUSION_PAIR) continue;
            if (trainingFilter == TrainingFilter.SOUND && r.kind() != ClozeTrainer.Kind.SOUND_RULE) continue;
            rules.add(r);
            ruleSnapshot.put(r.id(), new int[]{
                BienenHeft.getRuleLevel(r.id()),
                BienenHeft.remainingRuleCooldownSeconds(r.id()),
                BienenHeft.getRuleChatTriggers(r.id()),
                BienenHeft.getRuleNeedsReview(r.id()) ? 1 : 0
            });
        }
        // Breadth-first natural sorting across groups (all cards remain freely clickable!):
        // 0) Ready & unmastered (level < 3, remCd == 0): lowest level first (0 -> 1 -> 2), chat triggers first within level
        // 1) Cooldown & unmastered (level < 3, remCd > 0): lowest level first, then shortest remaining cooldown
        // 2) Mastered (level >= 3) & gentle chat review requested (needsReview): front of the Meisterwaben group!
        // 3) Mastered (level >= 3) & prestige upgrade ready (remCd == 0): lowest prestige level first
        // 4) Mastered (level >= 3) & prestige cooldown active (remCd > 0): shortest remaining cooldown first
        rules.sort((a, b) -> {
            int[] sa = ruleSnapshot.get(a.id());
            int[] sb = ruleSnapshot.get(b.id());
            int la = sa[0], cda = sa[1], ta = sa[2];
            int lb = sb[0], cdb = sb[1], tb = sb[2];
            boolean ra = sa[3] != 0, rb = sb[3] != 0;
            int ga = trainingRuleSortGroup(la, cda, ra);
            int gb = trainingRuleSortGroup(lb, cdb, rb);
            if (ga != gb) return Integer.compare(ga, gb);
            return switch (ga) {
                case 0 -> {
                    int lvlCmp = Integer.compare(la, lb);
                    if (lvlCmp != 0) yield lvlCmp;
                    boolean ha = ta > 0;
                    boolean hb = tb > 0;
                    if (ha != hb) yield ha ? -1 : 1;
                    yield Integer.compare(tb, ta);
                }
                case 1 -> {
                    int lvlCmp = Integer.compare(la, lb);
                    if (lvlCmp != 0) yield lvlCmp;
                    yield Integer.compare(cda, cdb);
                }
                case 2 -> {
                    boolean readyA = cda == 0;
                    boolean readyB = cdb == 0;
                    if (readyA != readyB) yield readyA ? -1 : 1;
                    int lvlCmp = Integer.compare(la, lb);
                    if (lvlCmp != 0) yield lvlCmp;
                    yield Integer.compare(cda, cdb);
                }
                case 3 -> Integer.compare(la, lb);
                default -> Integer.compare(cda, cdb);
            };
        });

        int rowH = 26;
        int rowGap = 4;
        int colGap = 6;
        int totalRows = (rules.size() + 1) / 2;
        int visibleRows = Math.max(1, (gridH + rowGap) / (rowH + rowGap));
        int maxScroll = Math.max(0, totalRows - visibleRows);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        int gridLeft = marginX + 6;
        int rightPad = maxScroll > 0 ? 14 : 10;
        int availW = (pageX + pageW - rightPad) - gridLeft;
        int cardW = (availW - colGap) / 2;
        if (cardW < 60) return;

        String combTooltip = null;
        int miniSpacing = 8;
        int miniTotalW = 3 * 7 + 2 * 1; // 23 px

        for (int row = scrollOffset; row < Math.min(totalRows, scrollOffset + visibleRows); row++) {
            int cy = gridTop + (row - scrollOffset) * (rowH + rowGap);
            for (int col = 0; col < 2; col++) {
                int idx = row * 2 + col;
                if (idx >= rules.size()) break;

                ClozeTrainer.RuleInfo rule = rules.get(idx);
                int cx = gridLeft + col * (cardW + colGap);
                boolean cardHover = mouseX >= cx && mouseX <= cx + cardW && mouseY >= cy && mouseY <= cy + rowH;

                int[] snap = ruleSnapshot.get(rule.id());
                int level = snap[0];
                int remCd = snap[1];
                boolean needsReview = snap[3] != 0;
                int filledCount = Math.min(BienenHeft.RULE_MASTERY_GOAL, level);
                boolean mastered = level >= BienenHeft.RULE_MASTERY_GOAL;
                int prestige = mastered ? (level - 2) : 0;
                boolean onCooldown = remCd > 0;
                boolean isPriority = priorityIds.contains(rule.id());

                int bg, border;
                if (mastered) {
                    if (needsReview) {
                        // Gentle review nudge on an intact Meisterwabe: calm sky-blue tint
                        bg = cardHover ? 0xFFE0F2FE : 0xFFF3FAFE;
                        border = cardHover ? 0xFF0284C7 : 0xFF7DD3FC;
                    } else if (!onCooldown) {
                        // Ready for prestige upgrade: subtle champagne gold with shimmering turquoise border
                        bg = cardHover ? 0xFFE0F2FE : 0xFFFDF8E7;
                        border = cardHover ? 0xFF0284C7 : 0xFF38BDF8;
                    } else {
                        bg = cardHover ? 0xFFDCFCE7 : 0xFFEDF7EE;
                        border = cardHover ? 0xFF22C55E : 0xFF86C596;
                    }
                } else if (onCooldown) {
                    // Gently dimmed while spaced-repetition pause is active (still freely clickable!)
                    bg = cardHover ? 0xFFF3EAD8 : 0xFFF5EFE2;
                    border = cardHover ? 0xFFC5AF89 : 0xFFDFD3BC;
                } else if (isPriority) {
                    bg = cardHover ? 0xFFE0F2FE : 0xFFF3FAFE;
                    border = cardHover ? 0xFF0284C7 : 0xFF7DD3FC;
                } else {
                    bg = cardHover ? 0xFFFEF3C7 : 0xFFFFFBF0;
                    border = cardHover ? 0xFFD97706 : 0xFFDFCFAF;
                }
                HoneyUi.drawRoundedBox(g, cx, cy, cardW, rowH, bg, border);
                ruleRowRects.add(new RuleHitRect(cx, cy, cardW, rowH, rule));

                // Line 1 (top): optional small blue dot (chat-prioritized or mastered review) + rule.title() left + honeycombs or Fancy Meisterwabe right
                int badgeLeftX;
                if (mastered) {
                    String prestigeLbl = "✦" + prestige;
                    int pLblW = this.font.width(prestigeLbl);
                    int pTotalW = 9 + 2 + pLblW;
                    badgeLeftX = cx + cardW - pTotalW - 5;
                    drawFancyPrestigeComb(g, badgeLeftX, cy + 3);
                    g.text(this.font, prestigeLbl, badgeLeftX + 11, cy + 4, (onCooldown && !needsReview) ? 0xFF92400E : 0xFF0369A1, false);
                    if (mouseX >= badgeLeftX - 2 && mouseX <= badgeLeftX + pTotalW + 2 && mouseY >= cy + 1 && mouseY <= cy + 13) {
                        combTooltip = onCooldown
                            ? "Meisterwabe ✦" + prestige + " · ✦" + (prestige + 1) + " in " + BienenHeft.formatCooldown(remCd)
                            : "Meisterwabe ✦" + prestige + " — bereit für ✦" + (prestige + 1) + " (5/6 → +2 ★)!";
                    }
                } else {
                    badgeLeftX = cx + cardW - miniTotalW - 5;
                    int combsY = cy + 4;
                    for (int c = 0; c < 3; c++) {
                        drawMiniHoneycombCell(g, badgeLeftX + c * miniSpacing, combsY, c < filledCount);
                    }
                    if (mouseX >= badgeLeftX - 2 && mouseX <= badgeLeftX + miniTotalW + 2 && mouseY >= combsY - 2 && mouseY <= combsY + 10) {
                        int nextSent = BienenHeft.sentencesForRuleLevel(level);
                        int needPass = BienenHeft.passThresholdForRuleCount(nextSent);
                        combTooltip = onCooldown
                            ? filledCount + "/3 Waben · Denk-Pause noch " + BienenHeft.formatCooldown(remCd) + " (frei üben geht immer!)"
                            : filledCount + " von 3 Waben — " + needPass + " von " + nextSent + " direkt richtig = 1 Wabe!";
                    }
                }

                int titleX = cx + 6;
                if ((isPriority && !mastered) || needsReview) {
                    g.fill(cx + 5, cy + 6, cx + 9, cy + 10, (!mastered && onCooldown) ? 0xFF7DD3FC : 0xFF0284C7);
                    g.fill(cx + 6, cy + 7, cx + 8, cy + 9, 0xFF38BDF8);
                    titleX = cx + 12;
                }
                int availTitleW = Math.max(24, badgeLeftX - titleX - 4);
                String fitTitle = this.font.plainSubstrByWidth(rule.title(), availTitleW);
                int titleColor = mastered ? 0xFF14532D : (onCooldown ? MUTED_INK : INK);
                g.text(this.font, fitTitle, titleX, cy + 4, titleColor, false);

                // Line 2 (bottom): rule.shortRule() muted left + "Nochmal?" / timer pill / "↑" / "›" right
                int rightIndicatorLeft;
                if (mastered && needsReview) {
                    String reviewLbl = "Nochmal?";
                    int rLblW = this.font.width(reviewLbl);
                    int rx = cx + cardW - rLblW - 5;
                    int rColor = cardHover ? 0xFF0284C7 : CHAT_TAG_INK;
                    g.text(this.font, reviewLbl, rx, cy + 14, rColor, false);
                    if (mouseX >= rx - 2 && mouseX <= cx + cardW - 2 && mouseY >= cy + 13 && mouseY <= cy + 24) {
                        combTooltip = onCooldown
                            ? "Im Chat wieder begegnet — schau es dir gern nochmal an! (Upgrade in " + BienenHeft.formatCooldown(remCd) + ")"
                            : "Im Chat wieder begegnet — schau es dir gern nochmal an! (Upgrade auf ✦" + (prestige + 1) + " bereit!)";
                    }
                    rightIndicatorLeft = rx;
                } else if (onCooldown) {
                    String cdShort = BienenHeft.formatCooldownShort(remCd);
                    int pillW = this.font.width(cdShort) + 6;
                    int pillX = cx + cardW - pillW - 4;
                    int pillY = cy + 13;
                    int pillBg = mastered ? 0xFFDCF0E0 : 0xFFEBE2CE;
                    int pillBorder = mastered ? 0xFFA6D3B0 : 0xFFD5C7AD;
                    int pillInk = mastered ? 0xFF3F6A4A : 0xFF7C6A56;
                    HoneyUi.drawRoundedBox(g, pillX, pillY, pillW, 10, pillBg, pillBorder);
                    g.text(this.font, cdShort, pillX + 3, pillY + 1, pillInk, false);
                    if (mouseX >= pillX && mouseX <= pillX + pillW && mouseY >= pillY && mouseY <= pillY + 10) {
                        combTooltip = "Denk-Pause noch " + BienenHeft.formatCooldown(remCd) + " — du kannst aber jederzeit frei üben!";
                    }
                    rightIndicatorLeft = pillX;
                } else if (mastered) {
                    int upX = cx + cardW - 9;
                    int upColor = cardHover ? 0xFF0284C7 : 0xFF0EA5E9;
                    g.text(this.font, "↑", upX, cy + 14, upColor, false);
                    rightIndicatorLeft = upX;
                } else {
                    int chevronX = cx + cardW - 9;
                    int chevronColor = cardHover ? (isPriority ? 0xFF0284C7 : 0xFFB45309) : 0xFF9A7B56;
                    g.text(this.font, "›", chevronX, cy + 14, chevronColor, false);
                    rightIndicatorLeft = chevronX;
                }

                String shortRule = rule.shortRule() == null ? "" : rule.shortRule();
                int availSubW = Math.max(20, rightIndicatorLeft - (cx + 6) - 4);
                g.text(this.font, this.font.plainSubstrByWidth(shortRule, availSubW), cx + 6, cy + 14, MUTED_INK, false);
            }
        }

        if (maxScroll > 0) {
            scrollTrackX = pageX + pageW - 10;
            scrollTrackY = gridTop;
            scrollTrackH = gridH;
            lastMaxScroll = maxScroll;
            scrollThumbH = Math.max(18, (int) ((double) visibleRows / totalRows * scrollTrackH));
            scrollThumbY = scrollTrackY + (int) ((double) scrollOffset / maxScroll * (scrollTrackH - scrollThumbH));
            boolean barHover = draggingScrollbar || (mouseX >= scrollTrackX - 3 && mouseX <= scrollTrackX + 9
                && mouseY >= scrollTrackY && mouseY <= scrollTrackY + scrollTrackH);
            g.fill(scrollTrackX, scrollTrackY, scrollTrackX + 6, scrollTrackY + scrollTrackH, PAGE_STACK);
            g.fill(scrollTrackX, scrollThumbY, scrollTrackX + 6, scrollThumbY + scrollThumbH,
                barHover ? 0xFF38BDF8 : 0xFF0284C7);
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

    private int blankPillWidth(String blankText) {
        if (!clozeCurrentSolved) {
            return UNSOLVED_BLANK_PILL_W;
        }
        return Math.max(UNSOLVED_BLANK_PILL_W, this.font.width(blankText) + 10);
    }

    private void renderClozeSession(GuiGraphicsExtractor g, int listY, int listH) {
        int left = marginX + 8;
        int right = pageX + pageW - 10;
        int w = right - left;

        if (clozeFinished || clozeIndex >= clozeQuestions.size()) {
            renderClozeSummaryCard(g, left, listY, w, listH);
            return;
        }

        ClozeTrainer.ClozeQuestion q = clozeQuestions.get(clozeIndex);

        // 1) Compact header strip: mode/rule title + progress + (optional) honeycombs / Fancy Meisterwabe
        int headerY = listY + 4;
        if (clozeIsSingleRule) {
            String title = q.ruleTitle();
            g.text(this.font, title, left, headerY, CHAT_TAG_INK, false);
            int combsX = left + this.font.width(title) + 8;
            int level = BienenHeft.getRuleLevel(clozeSingleRuleId);
            int stepX;
            if (level >= BienenHeft.RULE_MASTERY_GOAL) {
                int prestige = BienenHeft.getRulePrestigeLevel(clozeSingleRuleId);
                String pLbl = "✦" + prestige;
                drawFancyPrestigeComb(g, combsX, listY + 3);
                g.text(this.font, pLbl, combsX + 11, headerY, 0xFF0369A1, false);
                stepX = combsX + 11 + this.font.width(pLbl) + 8;
            } else {
                for (int c = 0; c < 3; c++) {
                    drawHoneycombCell(g, combsX + c * 12, listY + 3, c < level);
                }
                stepX = combsX + 42;
            }
            String step = "Satz " + (clozeIndex + 1) + "/" + clozeQuestions.size();
            int stepLimit = (clozeTipBtn != null) ? (right - 72) : (right - 2);
            if (stepX + this.font.width(step) <= stepLimit) {
                g.text(this.font, step, stepX, headerY, MUTED_INK, false);
            }
        } else {
            String head = "Honigrunde · Satz " + (clozeIndex + 1) + "/" + clozeQuestions.size();
            g.text(this.font, head, left, headerY, 0xFF92400E, false);
            int dotsX = left + this.font.width(head) + 8;
            for (int i = 0; i < clozeQuestions.size(); i++) {
                int dotColor = (i < clozeIndex) ? 0xFF22C55E : (i == clozeIndex ? 0xFFF59E0B : 0xFFD6C29F);
                g.fill(dotsX + i * 9, headerY + 2, dotsX + i * 9 + 5, headerY + 7, dotColor);
            }
        }

        boolean reviewMode = clozeIsSingleRule && BienenHeft.getRuleNeedsReview(clozeSingleRuleId);
        int tipBoxY = listY + 20;
        if (reviewMode) {
            int noteY = listY + 15;
            g.fill(left, noteY + 2, left + 4, noteY + 6, 0xFF0284C7);
            g.fill(left + 1, noteY + 3, left + 3, noteY + 5, 0xFF38BDF8);
            String reviewNote = "Im Chat wieder begegnet — schau es dir gern nochmal an!";
            g.text(this.font, this.font.plainSubstrByWidth(reviewNote, w - 8), left + 7, noteY, CHAT_TAG_INK, false);
            tipBoxY = listY + 26;
        }
        int cardY;

        // 2) Dynamic-height blue rule info card ("Merk-Tipp") — never clips 2–3 wrapped lines!
        if (clozeShowTip) {
            String tipText = q.ruleTitle() + ": " + q.memoryTip();
            List<FormattedCharSequence> tipLines = this.font.split(Component.literal(tipText), w - 12);
            int tipBoxH = Math.max(reviewMode ? 22 : 24, tipLines.size() * 10 + (reviewMode ? 8 : 12));
            HoneyUi.drawRoundedBox(g, left, tipBoxY, w, tipBoxH, TIP_CARD_BG, TIP_CARD_BORDER);
            int totalTextH = Math.max(1, tipLines.size()) * 10 - 2;
            int tipTextY = tipBoxY + (tipBoxH - totalTextH) / 2;
            for (int i = 0; i < tipLines.size(); i++) {
                g.text(this.font, tipLines.get(i), left + 6, tipTextY + i * 10, TIP_CARD_INK, false);
            }
            cardY = tipBoxY + tipBoxH + (reviewMode ? 4 : 6);
        } else {
            cardY = tipBoxY + 2;
        }

        // 3) Sentence card cleanly positioned below the tip box, with fixed golden "?" blank pill or green solved word
        int maxFeedbackBottom = (pageY + pageH - 54) - 3;
        int sentMaxW = w - 16;
        List<List<SentenceToken>> wrappedSent = wrapClozeSentence(q, sentMaxW);
        int sentLines = Math.min(2, Math.max(1, wrappedSent.size()));
        if (wrappedSent.size() >= 3 && cardY + 48 <= maxFeedbackBottom - 14) {
            sentLines = 3;
        }
        int sentCardH = sentLines == 1 ? 26 : (sentLines == 2 ? 36 : 48);
        HoneyUi.drawRoundedBox(g, left, cardY, w, sentCardH, 0xFFFFFBF0, 0xFFD97706);

        int sentStartY = cardY + (sentLines == 1 ? 9 : 6);
        for (int lineIdx = 0; lineIdx < sentLines; lineIdx++) {
            int ly = sentStartY + lineIdx * 14;
            g.fill(left + 8, ly + 10, right - 8, ly + 11, RULE_LINE);
            int tx = left + 9;
            for (SentenceToken tok : wrappedSent.get(lineIdx)) {
                if (tok.isBlank) {
                    int pillW = blankPillWidth(tok.text);
                    int pillBg = clozeCurrentSolved ? SOLVED_BG : MARKER_BG;
                    int pillBorder = clozeCurrentSolved ? SOLVED_BORDER : 0xFFD97706;
                    int pillInk = clozeCurrentSolved ? TIP_GREEN : 0xFF92400E;
                    HoneyUi.drawRoundedBox(g, tx, ly - 2, pillW, 12, pillBg, pillBorder);
                    int textW = this.font.width(tok.text);
                    g.text(this.font, tok.text, tx + (pillW - textW) / 2, ly, pillInk, false);
                    tx += pillW + tok.trailingGap;
                } else {
                    g.text(this.font, tok.text, tx, ly, INK, false);
                    tx += this.font.width(tok.text) + tok.trailingGap;
                }
            }
        }
        int curY = cardY + sentCardH + 4;

        // 4) Warm-orange wrongHint / positive praise / subtle instruction directly under the sentence
        if (clozeFeedback != null && !clozeFeedback.isEmpty()) {
            List<FormattedCharSequence> fbLines = this.font.split(Component.literal(clozeFeedback), w - 12);
            int shownFb = Math.min(2, fbLines.size());
            int fbH = shownFb == 1 ? 15 : 22;
            int ink = clozeFeedbackPositive ? TIP_GREEN : WRONG_HINT_INK;
            if (curY + fbH <= maxFeedbackBottom) {
                int bg = clozeFeedbackPositive ? SOLVED_BG : WRONG_HINT_BG;
                int border = clozeFeedbackPositive ? SOLVED_BORDER : WRONG_HINT_BORDER;
                HoneyUi.drawRoundedBox(g, left, curY, w, fbH, bg, border);
                int fbStartY = curY + (shownFb == 1 ? 4 : 3);
                for (int i = 0; i < shownFb; i++) {
                    g.text(this.font, fbLines.get(i), left + 6, fbStartY + i * 9, ink, false);
                }
            } else if (shownFb == 2 && curY + 17 <= maxFeedbackBottom) {
                for (int i = 0; i < 2; i++) {
                    g.text(this.font, fbLines.get(i), left + 2, curY + i * 9, ink, false);
                }
            } else if (curY + 8 <= maxFeedbackBottom) {
                String fit = this.font.plainSubstrByWidth(clozeFeedback, w - 4);
                g.text(this.font, fit, left + 2, curY + 1, ink, false);
            }
        } else if (curY + 10 <= maxFeedbackBottom) {
            String hint = "Wähle das passende Wort (oder drücke 1–" + q.options().size() + "):";
            g.text(this.font, this.font.plainSubstrByWidth(hint, w), left + 2, curY + 2, MUTED_INK, false);
        }
    }

    private void renderClozeSummaryCard(GuiGraphicsExtractor g, int left, int listY, int w, int listH) {
        int cardH = Math.min(118, listH - 14);
        int cardY = listY + Math.max(4, (listH - cardH) / 2);
        HoneyUi.drawRoundedBox(g, left, cardY, w, cardH, 0xFFFFFBF0, 0xFFD97706);

        // Happy bee on left of summary card
        BeeSprite.drawBee(g, left + 12, cardY + 14, 2, clozeFirstTryCorrect >= 2 || clozeBeesAwarded > 0);

        int tx = left + 48;
        int total = clozeQuestions.size();

        if (clozeIsSingleRule && clozeSingleRuleInfo != null) {
            String title = clozeSingleRuleInfo.title();
            g.text(this.font, title, tx, cardY + 16, CHAT_TAG_INK, false);
            int combsX = tx + this.font.width(title) + 10;
            int level = BienenHeft.getRuleLevel(clozeSingleRuleId);
            if (level >= BienenHeft.RULE_MASTERY_GOAL) {
                int prestige = BienenHeft.getRulePrestigeLevel(clozeSingleRuleId);
                drawFancyPrestigeComb(g, combsX, cardY + 15);
                g.text(this.font, "✦" + prestige, combsX + 12, cardY + 16, 0xFF0369A1, false);
            } else {
                for (int c = 0; c < 3; c++) {
                    drawHoneycombCell(g, combsX + c * 12, cardY + 15, c < level);
                }
            }
            if (clozeBeesAwarded > 0) {
                String badge = "+" + clozeBeesAwarded + " ★";
                int bw = this.font.width(badge) + 10;
                int bx = left + w - bw - 10;
                HoneyUi.drawRoundedBox(g, bx, cardY + 12, bw, 15, 0xFFFEF3C7, 0xFFD97706);
                g.text(this.font, badge, bx + 5, cardY + 16, 0xFF92400E, false);
            }
            g.text(this.font, clozeFirstTryCorrect + " von " + total + " im 1. Versuch richtig!", tx, cardY + 30, INK, false);
        } else {
            String headline = clozeFirstTryCorrect + " von " + total + " richtig!";
            g.text(this.font, headline, tx, cardY + 18, INK, false);
            if (clozeBeesAwarded > 0) {
                String badge = "+" + clozeBeesAwarded + " ★";
                int bw = this.font.width(badge) + 10;
                int bx = tx + this.font.width(headline) + 10;
                HoneyUi.drawRoundedBox(g, bx, cardY + 14, bw, 15, 0xFFFEF3C7, 0xFFD97706);
                g.text(this.font, badge, bx + 5, cardY + 18, 0xFF92400E, false);
            }
        }

        g.fill(left + 12, cardY + 46, left + w - 12, cardY + 47, RULE_LINE);

        if (clozeSummaryNote != null && !clozeSummaryNote.isEmpty()) {
            int noteX = left + 12;
            int noteMaxW = w - 24;
            int ny = cardY + 54;
            if (clozeShowMasterCombOnSummary) {
                drawFancyPrestigeComb(g, noteX, ny - 1);
                noteX += 13;
                noteMaxW -= 13;
            }
            List<FormattedCharSequence> lines = this.font.split(Component.literal(clozeSummaryNote), noteMaxW);
            int maxLines = Math.min(3, lines.size());
            boolean rulePassed = clozeIsSingleRule && clozeFirstTryCorrect >= BienenHeft.passThresholdForRuleCount(total);
            int noteColor = clozeShowMasterCombOnSummary
                ? 0xFF0369A1
                : ((clozeBeesAwarded > 0 || clozeFirstTryCorrect == total || rulePassed) ? TIP_GREEN : 0xFF92400E);
            for (int i = 0; i < maxLines; i++) {
                g.text(this.font, lines.get(i), noteX, ny + i * 11, noteColor, false);
            }
        }

        int remToday = BienenHeft.getRemainingRewardedRoundsToday();
        String footerHint = remToday > 0
            ? "Noch " + remToday + " von " + BienenHeft.MAX_REWARDED_CLOZE_ROUNDS_PER_DAY + " belohnten Trainingsrunden heute"
            : "Tages-Belohnung voll — frei weiterüben geht jederzeit!";
        g.text(this.font, this.font.plainSubstrByWidth(footerHint, w - 24), left + 12, cardY + cardH - 16, MUTED_INK, false);
    }

    private record SentenceToken(String text, boolean isBlank, int trailingGap) {}

    private List<List<SentenceToken>> wrapClozeSentence(ClozeTrainer.ClozeQuestion q, int maxLineW) {
        String before = q.sentenceBefore() == null ? "" : q.sentenceBefore().trim();
        String after = q.sentenceAfter() == null ? "" : q.sentenceAfter().trim();
        String blankText = clozeCurrentSolved ? q.correctAnswer() : "?";
        boolean afterStartsPunct = !after.isEmpty() && ".,!?;:".indexOf(after.charAt(0)) >= 0;

        List<SentenceToken> tokens = new ArrayList<>();
        if (!before.isEmpty()) {
            String[] words = before.split("\\s+");
            for (String word : words) {
                if (!word.isEmpty()) {
                    tokens.add(new SentenceToken(word, false, 3));
                }
            }
        }
        tokens.add(new SentenceToken(blankText, true, afterStartsPunct ? 1 : 3));
        if (!after.isEmpty()) {
            String[] words = after.split("\\s+");
            for (int i = 0; i < words.length; i++) {
                if (!words[i].isEmpty()) {
                    tokens.add(new SentenceToken(words[i], false, i + 1 < words.length ? 3 : 0));
                }
            }
        }

        List<List<SentenceToken>> lines = new ArrayList<>();
        List<SentenceToken> current = new ArrayList<>();
        int curW = 0;
        for (SentenceToken tok : tokens) {
            int tokW = tok.isBlank ? blankPillWidth(tok.text) : this.font.width(tok.text);
            if (!current.isEmpty() && curW + tokW > maxLineW) {
                lines.add(current);
                current = new ArrayList<>();
                curW = 0;
            }
            current.add(tok);
            curW += tokW + tok.trailingGap;
        }
        if (!current.isEmpty()) {
            lines.add(current);
        }
        return lines;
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
        ruleRowRects.clear();
        trainingFilterRects.clear();
        wordFilterRects.clear();

        // Compact 2-pill filter strip inside Wörter tab: [ Zum Üben (X) ]  [ Kann ich (Y) ✓ ]
        int practiceCount = BienenHeft.getPracticeWords().size();
        int masteredCount = BienenHeft.getMasteredWords().size();
        int filterY = listY;
        int filterH = 15;
        int fx = marginX + 6;
        WordFilter[] filters = {WordFilter.PRACTICE, WordFilter.MASTERED};
        String[] filterLabels = {
            "Zum Üben (" + practiceCount + ")",
            "Kann ich (" + masteredCount + ")"
        };
        for (int i = 0; i < 2; i++) {
            WordFilter f = filters[i];
            String fl = filterLabels[i];
            boolean hasCheck = (f == WordFilter.MASTERED);
            int fw = this.font.width(fl) + 10 + (hasCheck ? 8 : 0);
            boolean active = (wordFilter == f);
            boolean fHover = mouseX >= fx && mouseX <= fx + fw && mouseY >= filterY && mouseY <= filterY + filterH;
            int bg = active ? (f == WordFilter.MASTERED ? 0xFFDCFCE7 : 0xFFFEF3C7) : (fHover ? 0xFFEFE3C8 : 0xFFF4ECDA);
            int border = active ? (f == WordFilter.MASTERED ? 0xFF22C55E : 0xFFD97706) : (fHover ? 0xFFB89F78 : 0xFFD6C29F);
            int ink = active ? (f == WordFilter.MASTERED ? TIP_GREEN : 0xFF92400E) : (fHover ? INK : MUTED_INK);
            HoneyUi.drawRoundedBox(g, fx, filterY, fw, filterH, bg, border);
            g.text(this.font, fl, fx + 5, filterY + 4, ink, false);
            if (hasCheck) {
                drawMiniCheckmark(g, fx + 5 + this.font.width(fl) + 3, filterY + 5, ink);
            }
            wordFilterRects.add(new WordFilterHitRect(fx, filterY, fw, filterH, f));
            fx += fw + 4;
        }
        boolean showMastered = (wordFilter == WordFilter.MASTERED);
        String legend = showMastered ? "Klick „Nochmal“ zum Auffrischen" : "3 volle Waben = Kann ich!";
        int lw = this.font.width(legend);
        int legendX = pageX + pageW - 10 - lw;
        if (legendX >= fx + 4) {
            g.text(this.font, legend, legendX, filterY + 4, MUTED_INK, false);
        }

        int rowsTop = filterY + filterH + 3;
        int rowsH = Math.max(24, (listY + listH) - rowsTop);

        List<BienenHeft.WordEntry> entries = showMastered
            ? BienenHeft.getMasteredWords()
            : BienenHeft.getPracticeWords();

        if (entries.isEmpty()) {
            for (int ly = rowsTop + 16; ly < rowsTop + rowsH - 8; ly += 24) {
                g.fill(pageX + 8, ly, pageX + pageW - 10, ly + 1, RULE_LINE);
            }
            String emptyMsg;
            if (showMastered) {
                emptyMsg = "Schreib ein Wort 3-mal richtig, dann füllen sich alle 3 Waben!";
            } else if (masteredCount > 0) {
                emptyMsg = "Super! Alle Wörter geschafft — schau bei „Kann ich“!";
            } else {
                emptyMsg = "Noch keine Übungswörter — schau gern im Tab „Training“ vorbei!";
            }
            String fit = this.font.plainSubstrByWidth(emptyMsg, pageW - 36);
            g.text(this.font, fit, pageX + (pageW - this.font.width(fit)) / 2 + 4, rowsTop + rowsH / 2 - 4, MUTED_INK, false);
            return;
        }

        int rowH = 26;
        int visibleRows = Math.max(1, rowsH / rowH);
        int maxScroll = Math.max(0, entries.size() - visibleRows);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        int rightPad = maxScroll > 0 ? 14 : 8;
        int y = rowsTop;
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
                    hoveredCooldownTip = "Nochmal üben (deine Sterne bleiben!)";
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
            scrollTrackY = rowsTop + 2;
            scrollTrackH = rowsH - 4;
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

    private static int trainingRuleSortGroup(int level, int remCd, boolean needsReview) {
        if (level < BienenHeft.RULE_MASTERY_GOAL) {
            return remCd == 0 ? 0 : 1;
        }
        if (needsReview) {
            return 2;
        }
        return remCd == 0 ? 3 : 4;
    }

    /**
     * Draws a glittering diamond-gold Meisterwabe (9x9 px) with a shimmering turquoise/cyan
     * border (0xFF38BDF8) and two tiny twinkling sparkle pixels (0xFFFEF08A / 0xFFFFFFFF).
     */
    private static void drawFancyPrestigeComb(GuiGraphicsExtractor g, int x, int y) {
        int outerCyan = 0xFF38BDF8;
        int deepCyan = 0xFF0284C7;
        int goldFill = 0xFFF59E0B;
        int goldBright = 0xFFFBBF24;
        int goldShade = 0xFFD97706;
        g.fill(x + 3, y, x + 6, y + 1, outerCyan);
        g.fill(x + 1, y + 1, x + 8, y + 2, outerCyan);
        g.fill(x + 3, y + 1, x + 6, y + 2, goldBright);
        g.fill(x, y + 2, x + 9, y + 7, outerCyan);
        g.fill(x + 1, y + 2, x + 8, y + 7, goldFill);
        g.fill(x + 1, y + 7, x + 8, y + 8, deepCyan);
        g.fill(x + 3, y + 7, x + 6, y + 8, goldShade);
        g.fill(x + 3, y + 8, x + 6, y + 9, deepCyan);
        g.fill(x + 1, y + 5, x + 8, y + 7, goldShade);
        g.fill(x + 2, y + 2, x + 5, y + 3, goldBright);
        boolean alt = ((System.currentTimeMillis() / 650L) & 1L) == 0L;
        g.fill(x + 2, y + 2, x + 3, y + 3, alt ? 0xFFFFFFFF : 0xFFFEF08A);
        g.fill(x + 6, y + 4, x + 7, y + 5, alt ? 0xFFFEF08A : 0xFFFFFFFF);
    }

    private static void drawMiniHoneycombCell(GuiGraphicsExtractor g, int x, int y, boolean filled) {
        int border = filled ? 0xFFB45309 : 0xFFC4B08E;
        int fill = filled ? 0xFFF59E0B : 0xFFF3E7CC;
        g.fill(x + 2, y, x + 5, y + 1, border);
        g.fill(x + 1, y + 1, x + 6, y + 2, border);
        g.fill(x + 2, y + 1, x + 5, y + 2, fill);
        g.fill(x, y + 2, x + 7, y + 6, border);
        g.fill(x + 1, y + 2, x + 6, y + 6, fill);
        g.fill(x + 1, y + 6, x + 6, y + 7, border);
        g.fill(x + 2, y + 6, x + 5, y + 7, fill);
        g.fill(x + 2, y + 7, x + 5, y + 8, border);
        if (filled) {
            g.fill(x + 1, y + 5, x + 6, y + 6, 0xFFD97706);
            g.fill(x + 2, y + 2, x + 3, y + 3, 0xFFFEF08A);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (practicing != null && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            checkPracticeAttempt();
            return true;
        }
        if (inClozeSession) {
            int key = event.key();
            if (!clozeFinished) {
                if (!clozeCurrentSolved) {
                    if (key == InputConstants.KEY_1 || key == InputConstants.KEY_NUMPAD1) {
                        handleClozeOptionSelected(0);
                        return true;
                    }
                    if (key == InputConstants.KEY_2 || key == InputConstants.KEY_NUMPAD2) {
                        handleClozeOptionSelected(1);
                        return true;
                    }
                    if (key == InputConstants.KEY_3 || key == InputConstants.KEY_NUMPAD3) {
                        handleClozeOptionSelected(2);
                        return true;
                    }
                } else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_SPACE) {
                    advanceClozeQuestion();
                    return true;
                }
            } else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                restartClozeSession();
                return true;
            }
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
            showStripes = false;
            practicing = null;
            inClozeSession = false;
            this.init();
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
            && stripesCardW > 0
            && event.x() >= stripesCardX && event.x() <= stripesCardX + stripesCardW
            && event.y() >= stripesCardY && event.y() <= stripesCardY + stripesCardH) {
            showStripes = !showStripes;
            selectedTipDetailTier = 0;
            showHelp = false;
            showRanks = false;
            practicing = null;
            inClozeSession = false;
            playGentleChime(1.08f);
            this.init();
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && showStripes) {
            for (TipCardHitRect tc : tipCardRects) {
                if (tc.contains(event.x(), event.y())) {
                    if (selectedTipDetailTier != tc.tier) {
                        selectedTipDetailTier = tc.tier;
                        playGentleChime(1.12f);
                        this.init();
                    }
                    return true;
                }
            }
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && practicing == null && !inClozeSession && !showHelp && !showRanks && !showStripes) {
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
            if (activeTab == HeftTab.PROGRESS) {
                for (RangeHitRect rr : progressRangeRects) {
                    if (rr.contains(event.x(), event.y())) {
                        if (progressRange != rr.range) {
                            progressRange = rr.range;
                            playGentleChime(1.08f);
                        }
                        return true;
                    }
                }
                for (MetricHitRect mr : metricCardRects) {
                    if (mr.contains(event.x(), event.y())) {
                        boolean changed = (progressMetric != mr.metric) || (progressRange == ProgressStats.Range.ALL_TIME);
                        progressMetric = mr.metric;
                        if (progressRange == ProgressStats.Range.ALL_TIME) {
                            progressRange = ProgressStats.Range.MONTH_30D;
                        }
                        if (changed) {
                            playGentleChime(1.08f);
                        }
                        return true;
                    }
                }
                return super.mouseClicked(event, doubleClick);
            }
            if (activeTab == HeftTab.TRAINING) {
                for (FilterHitRect fr : trainingFilterRects) {
                    if (fr.contains(event.x(), event.y())) {
                        if (trainingFilter != fr.filter) {
                            trainingFilter = fr.filter;
                            scrollOffset = 0;
                        }
                        return true;
                    }
                }
                for (RuleHitRect rr : ruleRowRects) {
                    if (rr.contains(event.x(), event.y())) {
                        startSingleRulePractice(rr.rule.id());
                        return true;
                    }
                }
                return super.mouseClicked(event, doubleClick);
            }
            for (WordFilterHitRect wf : wordFilterRects) {
                if (wf.contains(event.x(), event.y())) {
                    if (wordFilter != wf.filter) {
                        wordFilter = wf.filter;
                        pendingDeleteWord = null;
                        scrollOffset = 0;
                        playGentleChime(1.08f);
                        this.init();
                    }
                    return true;
                }
            }
            boolean showMastered = (wordFilter == WordFilter.MASTERED);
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
        if (practicing == null && !inClozeSession && activeTab != HeftTab.PROGRESS) {
            if (scrollY > 0) scrollOffset = Math.max(0, scrollOffset - 1);
            else if (scrollY < 0) scrollOffset++;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        // Esc steps back out of sub-views (practice / cloze / help / ranks / stripes) before closing the entire notebook!
        if (practicing != null || inClozeSession || showHelp || showRanks || showStripes) {
            practicing = null;
            inClozeSession = false;
            showHelp = false;
            showRanks = false;
            showStripes = false;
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
        private boolean notificationDot;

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

        void setNotificationDot(boolean show) {
            this.notificationDot = show;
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
                g.fill(x + 1, y + 1, x + w - 1, y + 3, stripeColor);
            }

            Font font = Minecraft.getInstance().font;
            int textColor = selected ? INK : MUTED_INK;
            int ty = selected ? (y + 9) : (y + 6);
            int dotSpace = notificationDot ? 7 : 0;
            String fitMsg = font.plainSubstrByWidth(this.getMessage().getString(), Math.max(16, w - 6 - dotSpace));
            int msgW = font.width(fitMsg);
            int tx = x + (w - msgW - dotSpace) / 2;
            g.text(font, fitMsg, tx, ty, textColor, false);
            if (notificationDot) {
                int dx = tx + msgW + 3;
                int dy = ty + 2;
                g.fill(dx, dy, dx + 4, dy + 4, 0xFF0284C7);
                g.fill(dx + 1, dy + 1, dx + 3, dy + 3, 0xFF38BDF8);
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class HoneyRoundHeroButton extends AbstractButton {
        private final Runnable onPressAction;

        HoneyRoundHeroButton(int x, int y, int w, int h, Runnable onPressAction) {
            super(x, y, w, h, Component.literal("Bunter 5-Satz-Mix"));
            this.onPressAction = onPressAction;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (onPressAction != null) onPressAction.run();
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hover = this.isHoveredOrFocused();
            int bg = hover ? 0xFFFDE68A : 0xFFFEF3C7;
            int border = hover ? 0xFFB45309 : 0xFFD97706;
            HoneyUi.drawRoundedBox(g, x, y, w, h, bg, border);
            g.fill(x + 1, y + 1, x + w - 1, y + 3, hover ? 0xFFF59E0B : 0xFFFBBF24);

            Font f = Minecraft.getInstance().font;
            int rem = BienenHeft.getRemainingRewardedRoundsToday();
            String badge = rem > 0
                ? "+2 ★ · noch " + rem + "× heute"
                : "Frei üben";
            int bw = f.width(badge) + 10;
            int bx = x + w - bw - 6;
            int pillY = y + (h - 14) / 2;
            HoneyUi.drawRoundedBox(g, bx, pillY, bw, 14,
                rem > 0 ? 0xFFF59E0B : 0xFFEDE0C4,
                rem > 0 ? 0xFF92400E : 0xFFB89F78);
            g.text(f, badge, bx + 5, pillY + 3, INK, false);

            int textMaxW = Math.max(40, bx - (x + 8) - 6);
            String title = "★ Bunter 5-Satz-Mix ›";
            String subtitle = "Gemischtes Sterne-Quiz · ohne Regel-Waben";
            if (h >= 26) {
                g.text(f, f.plainSubstrByWidth(title, textMaxW), x + 8, y + 5, 0xFF78350F, false);
                g.text(f, f.plainSubstrByWidth(subtitle, textMaxW), x + 8, y + 16, MUTED_INK, false);
            } else {
                g.text(f, f.plainSubstrByWidth(title, textMaxW), x + 8, y + (h - 8) / 2, 0xFF78350F, false);
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class ClozeOptionButton extends AbstractButton {
        private final int optionIndex;
        private final String optionText;
        private final Runnable onPressAction;

        ClozeOptionButton(int x, int y, int w, int h, int optionIndex, String optionText, Runnable onPressAction) {
            super(x, y, w, h, Component.literal(optionText));
            this.optionIndex = optionIndex;
            this.optionText = optionText;
            this.onPressAction = onPressAction;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (this.active && onPressAction != null) onPressAction.run();
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean isWrong = clozeWrongOptionIndices.contains(optionIndex);
            boolean isCorrectSolved = clozeCurrentSolved && clozeIndex < clozeQuestions.size()
                && optionIndex == clozeQuestions.get(clozeIndex).correctIndex();
            boolean hover = this.active && this.isHoveredOrFocused();

            int bg, border, textColor, keyColor;
            if (isCorrectSolved) {
                bg = SOLVED_BG;
                border = SOLVED_BORDER;
                textColor = TIP_GREEN;
                keyColor = TIP_GREEN;
            } else if (isWrong) {
                bg = 0xFFEDE6D6;
                border = 0xFFCBBFA6;
                textColor = 0xFFA89984;
                keyColor = 0xFFA89984;
            } else {
                bg = hover ? 0xFFFEF3C7 : 0xFFFFFBF0;
                border = hover ? 0xFFB45309 : 0xFFD97706;
                textColor = INK;
                keyColor = MUTED_INK;
            }

            HoneyUi.drawRoundedBox(g, x, y, w, h, bg, border);

            Font f = Minecraft.getInstance().font;
            String keyLbl = String.valueOf(optionIndex + 1);
            int keyX = x + 6;
            int keyY = y + (h - 12) / 2;
            HoneyUi.drawRoundedBox(g, keyX, keyY, 12, 12,
                isCorrectSolved ? 0xFFBBF7D0 : (isWrong ? 0xFFE5DEC9 : 0xFFF3E7CC), border);
            g.text(f, keyLbl, keyX + 4, keyY + 2, keyColor, false);

            int textAreaX = keyX + 16;
            int textAreaW = Math.max(16, (x + w - 6) - textAreaX);
            String fit = f.plainSubstrByWidth(optionText, textAreaW);
            int tx = textAreaX + (textAreaW - f.width(fit)) / 2;
            g.text(f, fit, tx, y + (h - 8) / 2, textColor, false);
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
