package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;
import de.tose.buchstabierbiene.BuchstabierbieneClient;
import de.tose.buchstabierbiene.CustomWordsStore;
import de.tose.buchstabierbiene.NicknameStore;
import de.tose.buchstabierbiene.ServerContextScanner;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.ServerVocabMemory;
import de.tose.buchstabierbiene.core.SpellEngine;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * Calm honey-themed management screen ("Wörter & Namen") for:
 * 1) Eigene Wörter (woerter.txt / CustomWordsStore)
 * 2) Server-Begriffe (learned ServerVocabMemory terms with promote & session-remove)
 * 3) Spitznamen (persistent NicknameStore & session nicknames)
 */
public final class WordListScreen extends Screen {
    private static final int DIM_BG = 0xAA16120C;
    private static final int ROW_H = 22;
    private static final int ROW_GAP = 2;
    private static final int ROW_STEP = ROW_H + ROW_GAP;

    private static final int BADGE_SRC_BG = 0xFF2F281E;
    private static final int BADGE_SRC_BORDER = 0xAA9A7228;
    private static final int BADGE_FADE_BG = 0xFF3E2D14;
    private static final int BADGE_FADE_BORDER = 0xFFD97706;
    private static final int BADGE_FADE_TEXT = 0xFFFDE68A;
    private static final int BADGE_SESSION_BG = 0xFF1E3246;
    private static final int BADGE_SESSION_BORDER = 0xFF38BDF8;
    private static final int BADGE_SESSION_TEXT = 0xFFBAE6FD;

    private static final int REMOVE_BG = 0xFF3B211E;
    private static final int REMOVE_HOVER_BG = 0xFF5C2822;
    private static final int REMOVE_BORDER = 0xAAEF4444;
    private static final int REMOVE_TEXT = 0xFFFCA5A5;

    private enum Tab {
        CUSTOM_WORDS,
        SERVER_TERMS,
        NICKNAMES
    }

    private record NicknameItem(String name, boolean persistent) {}

    private record ActionRect(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final Screen parent;
    private Tab activeTab = Tab.CUSTOM_WORDS;

    private List<String> customWords = List.of();
    private Set<String> customWordsLower = Set.of();
    private List<ServerVocabMemory.TermView> serverTerms = List.of();
    private List<NicknameItem> nicknameItems = List.of();

    private HoneyUi.HoneyButton customTabBtn;
    private HoneyUi.HoneyButton serverTabBtn;
    private HoneyUi.HoneyButton nicknameTabBtn;
    private EditBox addInput;

    private String feedbackMsg = null;
    private boolean feedbackError = false;
    private long feedbackUntilMs = 0L;

    private int panelX, panelY, panelW, panelH;
    private int innerX, innerW;
    private int statusY, listX, listY, listW, listH;
    private int scrollOffset = 0;
    private int scrollTrackX, scrollTrackY, scrollTrackH, scrollThumbY, scrollThumbH, lastMaxScroll;
    private boolean draggingScrollbar = false;
    private double scrollDragOffsetY = 0.0;

    private final List<ActionRect> actionRects = new ArrayList<>();

    public WordListScreen(Screen parent) {
        super(Component.literal("Wörter & Namen"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.clearWidgets();
        refreshDataOnly();

        panelW = Math.min(448, this.width - 16);
        panelH = Math.min(254, this.height - 14);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        int pad = 10;
        innerX = panelX + pad;
        innerW = panelW - pad * 2;

        // 3 honey tabs across the top
        int tabY = panelY + 38;
        int tabH = 20;
        int tabGap = 5;
        int tabW = (innerW - tabGap * 2) / 3;
        int lastTabW = innerW - tabW * 2 - tabGap * 2;

        customTabBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            innerX, tabY, tabW, tabH,
            Component.empty(),
            HoneyUi.ButtonStyle.TAB,
            () -> switchTab(Tab.CUSTOM_WORDS)
        ).setSelected(activeTab == Tab.CUSTOM_WORDS));

        serverTabBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            innerX + tabW + tabGap, tabY, tabW, tabH,
            Component.empty(),
            HoneyUi.ButtonStyle.TAB,
            () -> switchTab(Tab.SERVER_TERMS)
        ).setSelected(activeTab == Tab.SERVER_TERMS));

        nicknameTabBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            innerX + (tabW + tabGap) * 2, tabY, lastTabW, tabH,
            Component.empty(),
            HoneyUi.ButtonStyle.TAB,
            () -> switchTab(Tab.NICKNAMES)
        ).setSelected(activeTab == Tab.NICKNAMES));

        updateTabLabels();

        int footerY = panelY + panelH - 26;

        // Input row on "Eigene Wörter" and "Spitznamen" tabs
        if (activeTab == Tab.CUSTOM_WORDS || activeTab == Tab.NICKNAMES) {
            int inputY = tabY + tabH + 5;
            int addBtnW = 92;
            int inputW = Math.max(80, innerW - addBtnW - 6);
            addInput = new EditBox(this.font, innerX, inputY, inputW, 20, Component.literal("Wort eingeben"));
            addInput.setMaxLength(activeTab == Tab.CUSTOM_WORDS ? 32 : 20);
            addInput.setHint(Component.literal(
                activeTab == Tab.CUSTOM_WORDS
                    ? "Neues Wort eingeben (z. B. Plotwelt)..."
                    : "Spitzname eingeben (z. B. Alex)..."
            ));
            this.addRenderableWidget(addInput);

            this.addRenderableWidget(new HoneyUi.HoneyButton(
                innerX + inputW + 6, inputY, addBtnW, 20,
                Component.literal("+ Hinzufügen"),
                HoneyUi.ButtonStyle.PRIMARY,
                this::handleAddSubmit
            ));

            statusY = inputY + 23;
            listY = statusY + 12;
        } else {
            addInput = null;
            statusY = tabY + tabH + 5;
            listY = statusY + 13;
        }

        listX = innerX;
        listW = innerW;
        listH = Math.max(ROW_H, footerY - 6 - listY);

        // Footer: [‹ Zurück] left, [Fertig] right
        int footBtnW = 96;
        this.addRenderableWidget(new HoneyUi.HoneyButton(
            innerX, footerY, footBtnW, 20,
            Component.literal("‹ Zurück"),
            HoneyUi.ButtonStyle.SECONDARY,
            this::onClose
        ));
        this.addRenderableWidget(new HoneyUi.HoneyButton(
            innerX + innerW - footBtnW, footerY, footBtnW, 20,
            Component.literal("Fertig"),
            HoneyUi.ButtonStyle.PRIMARY,
            this::onClose
        ));

        clampScroll();
    }

    private void switchTab(Tab next) {
        if (this.activeTab == next) return;
        this.activeTab = next;
        this.scrollOffset = 0;
        this.feedbackMsg = null;
        this.draggingScrollbar = false;
        this.init();
    }

    private void refreshDataOnly() {
        List<String> words = new ArrayList<>(CustomWordsStore.getAll());
        words.sort(String.CASE_INSENSITIVE_ORDER);
        this.customWords = List.copyOf(words);

        Set<String> lowSet = new HashSet<>(words.size());
        for (String w : words) {
            lowSet.add(w.toLowerCase(Locale.GERMAN));
        }
        this.customWordsLower = lowSet;

        SpellEngine engine = BuchstabierbieneClient.engine();
        this.serverTerms = engine.listServerTermsSnapshot();

        List<NicknameItem> nicks = new ArrayList<>();
        for (String s : engine.listSessionNicknames()) {
            nicks.add(new NicknameItem(s, false));
        }
        for (String p : engine.listPersistentNicknames()) {
            nicks.add(new NicknameItem(p, true));
        }
        this.nicknameItems = List.copyOf(nicks);
    }

    private void refreshAll() {
        refreshDataOnly();
        updateTabLabels();
        clampScroll();
    }

    private void updateTabLabels() {
        if (customTabBtn != null) {
            customTabBtn.setMessage(Component.literal("Eigene Wörter (" + customWords.size() + ")"));
        }
        if (serverTabBtn != null) {
            serverTabBtn.setMessage(Component.literal("Server-Begriffe (" + serverTerms.size() + ")"));
        }
        if (nicknameTabBtn != null) {
            nicknameTabBtn.setMessage(Component.literal("Spitznamen (" + nicknameItems.size() + ")"));
        }
    }

    private int activeListSize() {
        return switch (activeTab) {
            case CUSTOM_WORDS -> customWords.size();
            case SERVER_TERMS -> serverTerms.size();
            case NICKNAMES -> nicknameItems.size();
        };
    }

    private int visibleRowCount() {
        return Math.max(1, (listH + ROW_GAP) / ROW_STEP);
    }

    private void clampScroll() {
        int maxScroll = Math.max(0, activeListSize() - visibleRowCount());
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
        if (scrollOffset < 0) scrollOffset = 0;
    }

    private void setFeedback(String message, boolean error) {
        this.feedbackMsg = message;
        this.feedbackError = error;
        this.feedbackUntilMs = System.currentTimeMillis() + 3_500L;
    }

    private void handleAddSubmit() {
        if (addInput == null) return;
        String raw = addInput.getValue().trim();
        if (raw.isEmpty()) {
            setFeedback(activeTab == Tab.CUSTOM_WORDS
                ? "Bitte gib zuerst ein Wort ein."
                : "Bitte gib zuerst einen Spitznamen ein.", true);
            return;
        }
        if (FamilyFriendlyFilter.check(raw).isPresent()) {
            setFeedback(activeTab == Tab.CUSTOM_WORDS
                ? "Dieses Wort möchte die Biene lieber nicht speichern."
                : "Diesen Namen möchte die Biene lieber nicht speichern.", true);
            return;
        }

        SpellEngine engine = BuchstabierbieneClient.engine();
        if (activeTab == Tab.CUSTOM_WORDS) {
            String low = raw.toLowerCase(Locale.GERMAN);
            if (customWordsLower.contains(low)) {
                setFeedback("„" + raw + "“ steht schon auf deiner Liste.", true);
                return;
            }
            if (CustomWordsStore.addWord(raw)) {
                engine.addCustomWords(List.of(raw));
                addInput.setValue("");
                refreshAll();
                setFeedback("„" + raw + "“ zu deinen eigenen Wörtern hinzugefügt!", false);
            } else {
                setFeedback("Bitte ein einzelnes Wort mit 2–32 Buchstaben eingeben.", true);
            }
        } else if (activeTab == Tab.NICKNAMES) {
            String low = raw.toLowerCase(Locale.GERMAN);
            if (NicknameStore.getAll().contains(low)) {
                setFeedback("„" + raw + "“ ist schon dauerhaft gespeichert.", true);
                return;
            }
            if (NicknameStore.addManualNickname(raw)) {
                engine.promoteSessionNickname(raw);
                engine.addPersistentNicknames(List.of(raw));
                addInput.setValue("");
                refreshAll();
                setFeedback("Spitzname „" + raw + "“ dauerhaft gespeichert!", false);
            } else {
                setFeedback("Spitzname: 3–20 Zeichen (Buchstaben, Zahlen, _ oder -).", true);
            }
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, DIM_BG);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, DIM_BG);

        // Warm honey container panel
        HoneyUi.drawRoundedBox(g, panelX, panelY, panelW, panelH, HoneyUi.PANEL_BG, HoneyUi.BORDER_HONEY);

        // Header
        BeeSprite.drawBee(g, innerX + 2, panelY + 9, 2, false);
        g.text(this.font, "Wörter & Namen", innerX + 34, panelY + 9, HoneyUi.TEXT_GOLD, true);
        g.text(this.font,
            this.font.plainSubstrByWidth("Eigene Wörter, gelernte Server-Begriffe & Spitznamen", innerW - 36),
            innerX + 34, panelY + 21, HoneyUi.TEXT_SUBTITLE, false);
        g.fill(innerX, panelY + 34, innerX + innerW, panelY + 35, 0x44F59E0B);

        // Status / feedback strip
        long now = System.currentTimeMillis();
        if (feedbackMsg != null && now < feedbackUntilMs) {
            int color = feedbackError ? 0xFFFDBA74 : HoneyUi.TEXT_MINT;
            g.text(this.font, this.font.plainSubstrByWidth(feedbackMsg, innerW), innerX, statusY, color, false);
        } else {
            String hint = switch (activeTab) {
                case CUSTOM_WORDS -> "Kennt die Biene ein Wort noch nicht? Bring es ihr einfach hier bei!";
                case SERVER_TERMS -> "Automatisch auf diesem Server erkannte Wörter — speichere sie dauerhaft oder entferne sie.";
                case NICKNAMES -> "Bekannte Spieler & Spitznamen werden im Chat automatisch erkannt.";
            };
            g.text(this.font, this.font.plainSubstrByWidth(hint, innerW), innerX, statusY, HoneyUi.TEXT_MUTED, false);
        }

        // Scrollable list box
        renderList(g, mouseX, mouseY);

        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    private void renderList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        actionRects.clear();
        HoneyUi.drawRoundedBox(g, listX, listY, listW, listH, 0xAA17130E, HoneyUi.BORDER_SUBTLE);

        int total = activeListSize();
        int visible = visibleRowCount();
        int maxScroll = Math.max(0, total - visible);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;

        if (total == 0) {
            lastMaxScroll = 0;
            draggingScrollbar = false;
            renderEmptyState(g);
            return;
        }

        boolean hasScrollbar = maxScroll > 0;
        int contentPad = 4;
        int rowX = listX + contentPad;
        int rowW = listW - contentPad * 2 - (hasScrollbar ? 10 : 0);

        int endIdx = Math.min(total, scrollOffset + visible);
        for (int i = scrollOffset; i < endIdx; i++) {
            int ry = listY + contentPad + (i - scrollOffset) * ROW_STEP;
            if (ry + ROW_H > listY + listH - 2) break;
            boolean rowHover = mouseX >= rowX && mouseX <= rowX + rowW && mouseY >= ry && mouseY <= ry + ROW_H;
            HoneyUi.drawRoundedBox(g, rowX, ry, rowW, ROW_H,
                rowHover ? HoneyUi.CARD_HOVER : HoneyUi.CARD_BG,
                rowHover ? HoneyUi.BORDER_ON_CARD : HoneyUi.BORDER_SUBTLE);

            switch (activeTab) {
                case CUSTOM_WORDS -> renderCustomWordRow(g, customWords.get(i), rowX, ry, rowW, mouseX, mouseY);
                case SERVER_TERMS -> renderServerTermRow(g, serverTerms.get(i), rowX, ry, rowW, mouseX, mouseY);
                case NICKNAMES -> renderNicknameRow(g, nicknameItems.get(i), rowX, ry, rowW, mouseX, mouseY);
            }
        }

        // Scrollbar
        if (hasScrollbar) {
            scrollTrackX = listX + listW - 9;
            scrollTrackY = listY + 4;
            scrollTrackH = Math.max(20, listH - 8);
            lastMaxScroll = maxScroll;
            scrollThumbH = Math.max(16, (int) ((double) visible / total * scrollTrackH));
            scrollThumbY = scrollTrackY + (int) ((double) scrollOffset / maxScroll * (scrollTrackH - scrollThumbH));
            boolean barHover = draggingScrollbar || (mouseX >= scrollTrackX - 3 && mouseX <= scrollTrackX + 8
                && mouseY >= scrollTrackY && mouseY <= scrollTrackY + scrollTrackH);
            g.fill(scrollTrackX, scrollTrackY, scrollTrackX + 5, scrollTrackY + scrollTrackH, 0x663A3022);
            g.fill(scrollTrackX, scrollThumbY, scrollTrackX + 5, scrollThumbY + scrollThumbH,
                barHover ? HoneyUi.BORDER_GOLD : HoneyUi.BORDER_HONEY);
        } else {
            lastMaxScroll = 0;
            draggingScrollbar = false;
        }
    }

    private void renderEmptyState(GuiGraphicsExtractor g) {
        String line1, line2;
        switch (activeTab) {
            case CUSTOM_WORDS -> {
                line1 = "Noch keine eigenen Wörter gespeichert.";
                line2 = "Trage oben z. B. Weltennamen, Events oder Lieblingswörter ein.";
            }
            case SERVER_TERMS -> {
                line1 = "Noch keine Server-Begriffe auf diesem Server gelernt.";
                line2 = "Die Biene erkennt Welten- & Servernamen im Spiel automatisch.";
            }
            default -> {
                line1 = "Noch keine Spitznamen gespeichert.";
                line2 = "Trage oben Namen von Freunden ein oder grüße sie im Chat.";
            }
        }
        int cy = listY + listH / 2 - 11;
        int maxW = listW - 16;
        g.centeredText(this.font, this.font.plainSubstrByWidth(line1, maxW), listX + listW / 2, cy, HoneyUi.TEXT_SUBTITLE);
        g.centeredText(this.font, this.font.plainSubstrByWidth(line2, maxW), listX + listW / 2, cy + 13, HoneyUi.TEXT_MUTED);
    }

    private void renderCustomWordRow(GuiGraphicsExtractor g, String word, int rx, int ry, int rw, int mouseX, int mouseY) {
        int delW = 18;
        int delH = 16;
        int delX = rx + rw - delW - 4;
        int delY = ry + 3;
        drawRemoveButton(g, delX, delY, delW, delH, mouseX, mouseY, () -> {
            CustomWordsStore.removeWord(word);
            BuchstabierbieneClient.engine().removeCustomWord(word);
            refreshAll();
            setFeedback("„" + word + "“ entfernt.", false);
        });

        int maxWordW = Math.max(40, delX - (rx + 8) - 6);
        g.text(this.font, this.font.plainSubstrByWidth(word, maxWordW), rx + 8, ry + 7, HoneyUi.TEXT_TITLE, false);
    }

    private void renderServerTermRow(GuiGraphicsExtractor g, ServerVocabMemory.TermView term,
                                     int rx, int ry, int rw, int mouseX, int mouseY) {
        int delW = 18;
        int delH = 16;
        int delX = rx + rw - delW - 4;
        int delY = ry + 3;
        drawRemoveButton(g, delX, delY, delW, delH, mouseX, mouseY, () -> {
            BuchstabierbieneClient.engine().removeServerTermForSession(term.lower());
            ServerContextScanner.flushActiveServerVocabNow();
            refreshAll();
            setFeedback("„" + term.displayWord() + "“ für diese Sitzung entfernt.", false);
        });

        boolean alreadySaved = customWordsLower.contains(term.lower());
        String starLabel = alreadySaved ? "★ Gespeichert" : "★ Dauerhaft";
        int starW = this.font.width(starLabel) + 10;
        int starX = delX - starW - 4;
        int starY = ry + 3;
        if (alreadySaved) {
            HoneyUi.drawRoundedBox(g, starX, starY, starW, 16, HoneyUi.PILL_ON_BG, HoneyUi.PILL_ON_BORDER);
            g.centeredText(this.font, starLabel, starX + starW / 2, starY + 4, HoneyUi.PILL_ON_TEXT);
        } else {
            drawPromoteButton(g, starX, starY, starW, 16, starLabel, mouseX, mouseY, () -> {
                if (FamilyFriendlyFilter.check(term.displayWord()).isPresent()) {
                    setFeedback("Dieses Wort möchte die Biene lieber nicht speichern.", true);
                    return;
                }
                if (CustomWordsStore.addWord(term.displayWord())) {
                    BuchstabierbieneClient.engine().addCustomWords(List.of(term.displayWord()));
                    refreshAll();
                    setFeedback("„" + term.displayWord() + "“ dauerhaft gespeichert!", false);
                } else {
                    setFeedback("„" + term.displayWord() + "“ ist schon bei Eigene Wörter.", false);
                }
            });
        }

        // Status pill (Aktiv vs. Verblasst)
        String statusText = term.accepted() ? "Aktiv" : "Verblasst";
        int statusW = this.font.width(statusText) + 8;
        int statusX = starX - statusW - 5;
        int badgeY = ry + 4;
        HoneyUi.drawRoundedBox(g, statusX, badgeY, statusW, 14,
            term.accepted() ? HoneyUi.PILL_ON_BG : BADGE_FADE_BG,
            term.accepted() ? HoneyUi.PILL_ON_BORDER : BADGE_FADE_BORDER);
        g.centeredText(this.font, statusText, statusX + statusW / 2, badgeY + 3,
            term.accepted() ? HoneyUi.PILL_ON_TEXT : BADGE_FADE_TEXT);

        // Origin pill (Server-UI vs. Chat)
        String srcText = term.source() == ServerVocabMemory.Source.SERVER_UI ? "Server-UI" : "Chat";
        int srcW = this.font.width(srcText) + 8;
        int srcX = statusX - srcW - 4;
        HoneyUi.drawRoundedBox(g, srcX, badgeY, srcW, 14, BADGE_SRC_BG, BADGE_SRC_BORDER);
        g.centeredText(this.font, srcText, srcX + srcW / 2, badgeY + 3, HoneyUi.TEXT_SUBTITLE);

        // Display word on the left
        int maxWordW = Math.max(36, srcX - (rx + 8) - 6);
        g.text(this.font, this.font.plainSubstrByWidth(term.displayWord(), maxWordW), rx + 8, ry + 7, HoneyUi.TEXT_TITLE, false);
    }

    private void renderNicknameRow(GuiGraphicsExtractor g, NicknameItem item, int rx, int ry, int rw, int mouseX, int mouseY) {
        int delW = 18;
        int delH = 16;
        int delX = rx + rw - delW - 4;
        int delY = ry + 3;
        drawRemoveButton(g, delX, delY, delW, delH, mouseX, mouseY, () -> {
            NicknameStore.removeNickname(item.name());
            BuchstabierbieneClient.engine().removeNickname(item.name());
            refreshAll();
            setFeedback("Spitzname „" + item.name() + "“ entfernt.", false);
        });

        int leftLimit = delX - 5;
        if (!item.persistent()) {
            String starLabel = "★ Dauerhaft";
            int starW = this.font.width(starLabel) + 10;
            int starX = delX - starW - 4;
            int starY = ry + 3;
            drawPromoteButton(g, starX, starY, starW, 16, starLabel, mouseX, mouseY, () -> {
                if (FamilyFriendlyFilter.check(item.name()).isPresent()) {
                    setFeedback("Diesen Namen möchte die Biene lieber nicht speichern.", true);
                    return;
                }
                NicknameStore.addManualNickname(item.name());
                BuchstabierbieneClient.engine().promoteSessionNickname(item.name());
                refreshAll();
                setFeedback("„" + item.name() + "“ dauerhaft gespeichert!", false);
            });
            leftLimit = starX - 5;
        }

        // Badge: Sitzung vs. Dauerhaft
        String tagText = item.persistent() ? "Dauerhaft" : "Sitzung";
        int tagW = this.font.width(tagText) + 8;
        int tagX = leftLimit - tagW;
        int badgeY = ry + 4;
        HoneyUi.drawRoundedBox(g, tagX, badgeY, tagW, 14,
            item.persistent() ? HoneyUi.PILL_ON_BG : BADGE_SESSION_BG,
            item.persistent() ? HoneyUi.PILL_ON_BORDER : BADGE_SESSION_BORDER);
        g.centeredText(this.font, tagText, tagX + tagW / 2, badgeY + 3,
            item.persistent() ? HoneyUi.PILL_ON_TEXT : BADGE_SESSION_TEXT);

        int maxNameW = Math.max(40, tagX - (rx + 8) - 6);
        g.text(this.font, this.font.plainSubstrByWidth(item.name(), maxNameW), rx + 8, ry + 7, HoneyUi.TEXT_TITLE, false);
    }

    private void drawPromoteButton(GuiGraphicsExtractor g, int x, int y, int w, int h, String label,
                                   int mouseX, int mouseY, Runnable onClick) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        HoneyUi.drawRoundedBox(g, x, y, w, h,
            hover ? HoneyUi.PRIMARY_HOVER : HoneyUi.PRIMARY_BG,
            hover ? HoneyUi.BORDER_GOLD : HoneyUi.BORDER_HONEY);
        g.centeredText(this.font, label, x + w / 2, y + 4, HoneyUi.TEXT_GOLD);
        actionRects.add(new ActionRect(x, y, w, h, onClick));
    }

    private void drawRemoveButton(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                  int mouseX, int mouseY, Runnable onClick) {
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        HoneyUi.drawRoundedBox(g, x, y, w, h,
            hover ? REMOVE_HOVER_BG : REMOVE_BG,
            hover ? 0xFFF87171 : REMOVE_BORDER);
        g.centeredText(this.font, "×", x + w / 2, y + 4, hover ? 0xFFFFFFFF : REMOVE_TEXT);
        actionRects.add(new ActionRect(x, y, w, h, onClick));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (addInput != null && addInput.isFocused()
                && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            handleAddSubmit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (lastMaxScroll > 0
                    && event.x() >= scrollTrackX - 3 && event.x() <= scrollTrackX + 8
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
            for (ActionRect r : actionRects) {
                if (r.contains(event.x(), event.y())) {
                    r.action().run();
                    return true;
                }
            }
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
        if (mouseX >= listX && mouseX <= listX + listW && mouseY >= listY && mouseY <= listY + listH) {
            if (scrollY > 0) scrollOffset = Math.max(0, scrollOffset - 1);
            else if (scrollY < 0) scrollOffset++;
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
    }
}
