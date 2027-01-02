package de.tose.buchstabierbiene;

import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import de.tose.buchstabierbiene.ui.BeeSprite;
import de.tose.buchstabierbiene.ui.BienenHeftScreen;
import de.tose.buchstabierbiene.ui.HoneyUi;
import de.tose.buchstabierbiene.ui.WordListScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Self-explanatory, warm honey-themed settings screen for Buchstabierbiene:
 * 3-button strictness selector + balanced 2x5 grid + adaptive scaffolding bar (zero scrolling even at 480x270).
 */
public final class ModConfigScreen extends Screen {
    private final Screen parent;
    private int leftX, colW, gapX, fullW, topY, strictY, strictBtnH, strictDescY;
    private int adaptY, adaptH, adaptStatusX, adaptStatusW;
    private boolean confirmResetProfile = false;
    private HoneyUi.HoneyButton relaxedBtn, normalBtn, strictBtn, adaptiveToggleBtn, quickRememberBtn;

    public ModConfigScreen(Screen parent) {
        super(Component.literal("Buchstabierbiene — Einstellungen"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ModConfig cfg = ModConfig.get();
        gapX = 10;
        colW = Math.min(230, (this.width - 32 - gapX) / 2);
        fullW = colW * 2 + gapX;
        leftX = this.width / 2 - colW - gapX / 2;
        int rightX = this.width / 2 + gapX / 2;

        boolean roomy = this.height >= 310;
        strictBtnH = roomy ? 19 : 16;
        int strictBlockH = roomy ? 32 : 27;
        int cardH = roomy ? 32 : 26;
        int stepY = roomy ? 35 : 28;
        adaptH = roomy ? 22 : 20;
        int gridH = stepY * 4 + cardH;
        int gridGapBefore = roomy ? 3 : 2;
        int adaptGap = roomy ? 6 : 5;
        int footerGap = roomy ? 6 : 5;
        int footerH = 22;
        int headerH = roomy ? 35 : 34;
        int totalH = headerH + strictBlockH + gridGapBefore + gridH + adaptGap + adaptH + footerGap + footerH;
        topY = Math.max(4, (this.height - totalH) / 2);

        // 3 side-by-side strictness buttons (Locker | Normal | Streng) + live description line
        strictY = topY + headerH;
        strictDescY = strictY + strictBtnH + (roomy ? 3 : 2);
        int segGap = 6;
        int segW = (fullW - segGap * 2) / 3;
        int lastSegW = fullW - segW * 2 - segGap * 2;
        SpellEngine.Strictness active = cfg.safeStrictness();

        relaxedBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX, strictY, segW, strictBtnH,
            Component.literal("Strenge: Locker"),
            active == SpellEngine.Strictness.RELAXED ? HoneyUi.ButtonStyle.PRIMARY : HoneyUi.ButtonStyle.SECONDARY,
            () -> selectStrictness(SpellEngine.Strictness.RELAXED)
        ));
        normalBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX + segW + segGap, strictY, segW, strictBtnH,
            Component.literal("Strenge: Normal"),
            active == SpellEngine.Strictness.NORMAL ? HoneyUi.ButtonStyle.PRIMARY : HoneyUi.ButtonStyle.SECONDARY,
            () -> selectStrictness(SpellEngine.Strictness.NORMAL)
        ));
        strictBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX + (segW + segGap) * 2, strictY, lastSegW, strictBtnH,
            Component.literal("Strenge: Streng"),
            active == SpellEngine.Strictness.STRICT ? HoneyUi.ButtonStyle.PRIMARY : HoneyUi.ButtonStyle.SECONDARY,
            () -> selectStrictness(SpellEngine.Strictness.STRICT)
        ));

        int startY = strictY + strictBlockH + gridGapBefore;

        // Balanced 2x5 grid (10 self-explanatory options, zero scrolling even at 480x270!)
        // Left column: Lernen & Sprache
        addCard(leftX, startY, colW, cardH,
            "Rechtschreibhilfe", "Buchstabierbiene ein- oder ausschalten",
            () -> cfg.enabled, v -> cfg.enabled = v);

        addCard(leftX, startY + stepY, colW, cardH,
            "Schilder, Bücher & Amboss", "Hilfe auf Schildern, Büchern & Amboss",
            () -> cfg.enableSigns, v -> cfg.enableSigns = v);

        addCard(leftX, startY + stepY * 2, colW, cardH,
            "Selbst abtippen", "Wort abschreiben statt anklicken",
            () -> cfg.selfTypeMode, v -> cfg.selfTypeMode = v);

        addCard(leftX, startY + stepY * 3, colW, cardH,
            "Englische Wörter", "Erlaubt z. B. cool, nice oder spawn",
            () -> cfg.enableEnglish, v -> {
                cfg.enableEnglish = v;
                BuchstabierbieneClient.engine().setEnableEnglish(v);
            });

        addCard(leftX, startY + stepY * 4, colW, cardH,
            "Schweizer Deutsch", "Erlaubt ss statt ß (z. B. weiss, gross)",
            () -> cfg.swissGerman, v -> {
                cfg.swissGerman = v;
                BuchstabierbieneClient.engine().setSwissGerman(v);
            });

        // Right column: Server, Freundlichkeit & Aussehen
        this.addRenderableWidget(new HoneyUi.CycleCardWidget(
            rightX, startY, colW, cardH,
            "Freundliche Sprache",
            () -> switch (cfg.safeFamilyFriendlyMode()) {
                case ALL -> new HoneyUi.CycleCardWidget.PillStyle(
                    "STRENG", "Hinweis bei Beleidigungen & Flüchen",
                    HoneyUi.PILL_ON_BG, HoneyUi.PILL_ON_BORDER, HoneyUi.PILL_ON_TEXT, true
                );
                case INSULTS_ONLY -> new HoneyUi.CycleCardWidget.PillStyle(
                    "LOCKER", "Nur Beleidigungen (Flüche bleiben frei)",
                    HoneyUi.PRIMARY_BG, HoneyUi.BORDER_HONEY, HoneyUi.TEXT_GOLD, true
                );
                case OFF -> new HoneyUi.CycleCardWidget.PillStyle(
                    "AUS", "Keine Hinweise zur Wortwahl im Chat",
                    HoneyUi.PILL_OFF_BG, HoneyUi.PILL_OFF_BORDER, HoneyUi.PILL_OFF_TEXT, false
                );
            },
            () -> {
                FamilyFriendlyFilter.FilterMode next = switch (cfg.safeFamilyFriendlyMode()) {
                    case ALL -> FamilyFriendlyFilter.FilterMode.INSULTS_ONLY;
                    case INSULTS_ONLY -> FamilyFriendlyFilter.FilterMode.OFF;
                    case OFF -> FamilyFriendlyFilter.FilterMode.ALL;
                };
                cfg.setFamilyFriendlyMode(next);
            }
        ));

        addCard(rightX, startY + stepY, colW, cardH,
            "Server-Begriffe lernen", "Erkennt Welten- & Servernamen selbst",
            () -> cfg.learnServerWords, v -> {
                cfg.learnServerWords = v;
                BuchstabierbieneClient.engine().setLearnServerWords(v);
            });

        addCard(rightX, startY + stepY * 2, colW, cardH,
            "Biene im Chat", "Links: Heft · Mitte: Wörter · Rechts: Menü",
            () -> cfg.showBee, v -> cfg.showBee = v);

        addCard(rightX, startY + stepY * 3, colW, cardH,
            "Fehler unterstreichen", "Gelbe Wellenlinie unter Tippfehlern",
            () -> cfg.showUnderline, v -> cfg.showUnderline = v);

        addCard(rightX, startY + stepY * 4, colW, cardH,
            "Lob-Ton", "Leises Pling beim Verbessern",
            () -> cfg.playSounds, v -> cfg.playSounds = v);

        // Compact 1-line utility bar: adaptive scaffolding ("Auto-Tipps: AN" + status + "Reset") + opt-in Quick-Remember
        adaptY = startY + gridH + adaptGap;
        int adaptGapX = 4;
        int toggleW = Math.min(104, (int) Math.round(fullW * 0.23));
        int resetW = Math.min(62, (int) Math.round(fullW * 0.14));
        int rememberW = Math.min(148, (int) Math.round(fullW * 0.33));
        adaptStatusX = leftX + toggleW + adaptGapX;
        adaptStatusW = Math.max(54, fullW - toggleW - resetW - rememberW - adaptGapX * 3);
        int resetX = adaptStatusX + adaptStatusW + adaptGapX;
        int rememberX = resetX + resetW + adaptGapX;

        adaptiveToggleBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX, adaptY, toggleW, adaptH,
            Component.literal("Auto-Tipps: " + (cfg.adaptiveScaffolding ? "AN" : "AUS")),
            cfg.adaptiveScaffolding ? HoneyUi.ButtonStyle.PRIMARY : HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                boolean next = !cfg.adaptiveScaffolding;
                cfg.adaptiveScaffolding = next;
                BuchstabierbieneClient.engine().setAdaptiveScaffolding(next);
                confirmResetProfile = false;
                this.rebuildWidgets();
            }
        ));

        this.addRenderableWidget(new HoneyUi.HoneyButton(
            resetX, adaptY, resetW, adaptH,
            Component.literal(confirmResetProfile ? "Wirklich?" : "Reset"),
            confirmResetProfile ? HoneyUi.ButtonStyle.PRIMARY : HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                if (!confirmResetProfile) {
                    confirmResetProfile = true;
                    this.rebuildWidgets();
                } else {
                    confirmResetProfile = false;
                    LearnerProfileStore.reset();
                    BuchstabierbieneClient.engine().setScaffoldingLevel(LearnerProfileStore.levelNumber());
                    this.rebuildWidgets();
                }
            }
        ));

        quickRememberBtn = this.addRenderableWidget(new HoneyUi.HoneyButton(
            rememberX, adaptY, rememberW, adaptH,
            Component.literal("Schnell-Merken: " + (cfg.quickRememberInChat ? "AN" : "AUS")),
            cfg.quickRememberInChat ? HoneyUi.ButtonStyle.PRIMARY : HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                cfg.quickRememberInChat = !cfg.quickRememberInChat;
                confirmResetProfile = false;
                this.rebuildWidgets();
            }
        ));

        // Footer buttons (3 evenly balanced buttons across fullW, fits cleanly at 480x270)
        int footerY = Math.min(this.height - footerH - 2, adaptY + adaptH + footerGap);
        int fGap = 6;
        int heftW = (int) Math.round((fullW - fGap * 2) * 0.42);
        int wordsW = (int) Math.round((fullW - fGap * 2) * 0.34);
        int doneW = fullW - fGap * 2 - heftW - wordsW;

        this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX, footerY, heftW, footerH,
            Component.literal("Mein Bienen-Heft (" + BienenHeft.getTotalStars() + " ★)"),
            HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                confirmResetProfile = false;
                ModConfig.save();
                if (this.parent instanceof BienenHeftScreen) {
                    this.minecraft.gui.setScreen(this.parent);
                } else {
                    this.minecraft.gui.setScreen(new BienenHeftScreen(this.parent));
                }
            }
        ));

        this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX + heftW + fGap, footerY, wordsW, footerH,
            Component.literal("Wörter & Namen"),
            HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                confirmResetProfile = false;
                ModConfig.save();
                if (this.parent instanceof WordListScreen) {
                    this.minecraft.gui.setScreen(this.parent);
                } else {
                    this.minecraft.gui.setScreen(new WordListScreen(this));
                }
            }
        ));

        this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX + heftW + fGap + wordsW + fGap, footerY, doneW, footerH,
            Component.literal("Fertig"),
            HoneyUi.ButtonStyle.PRIMARY,
            this::onClose
        ));
    }

    private void selectStrictness(SpellEngine.Strictness mode) {
        ModConfig cfg = ModConfig.get();
        cfg.strictness = mode;
        BuchstabierbieneClient.engine().setStrictness(mode);
        confirmResetProfile = false;
        this.rebuildWidgets();
    }

    private static String strictnessDescription(SpellEngine.Strictness mode) {
        return switch (mode) {
            case RELAXED -> "Locker: entspannt für den Chat — erlaubt auch Umgangssprache (is, nich, net)";
            case NORMAL -> "Normal: ausgewogen für Kinder im Chat (Standard)";
            case STRICT -> "Streng: Schul-Übungsmodus — prüft auch Umgangssprache & sauberes Hochdeutsch";
        };
    }

    private void addCard(int x, int y, int w, int h, String title, String subtitle,
                         java.util.function.BooleanSupplier getter, java.util.function.Consumer<Boolean> setter) {
        this.addRenderableWidget(new HoneyUi.ToggleCardWidget(x, y, w, h, title, subtitle, getter, setter));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        BeeSprite.drawBee(graphics, leftX + 2, topY, 2, false);
        graphics.text(this.font, "Buchstabierbiene — Einstellungen", leftX + 34, topY + 2, HoneyUi.TEXT_GOLD, true);
        graphics.text(this.font, "Klicke auf eine Karte, um sie an- oder auszuschalten.", leftX + 34, topY + 15, HoneyUi.TEXT_SUBTITLE, false);
        graphics.fill(leftX, topY + 32, leftX + fullW, topY + 33, 0x44F59E0B);

        // Live description for hovered (or currently active) strictness mode
        SpellEngine.Strictness preview = ModConfig.get().safeStrictness();
        if (relaxedBtn != null && relaxedBtn.isHovered()) preview = SpellEngine.Strictness.RELAXED;
        else if (normalBtn != null && normalBtn.isHovered()) preview = SpellEngine.Strictness.NORMAL;
        else if (strictBtn != null && strictBtn.isHovered()) preview = SpellEngine.Strictness.STRICT;
        String desc = this.font.plainSubstrByWidth(strictnessDescription(preview), fullW);
        int dx = leftX + (fullW - this.font.width(desc)) / 2;
        graphics.text(this.font, desc, dx, strictDescY, HoneyUi.TEXT_SUBTITLE, false);

        // Warm status badge for active adaptive tip package (clear text without mysterious icons, never shows percentages or grades!)
        ModConfig cfg = ModConfig.get();
        int badgeBorder = cfg.adaptiveScaffolding ? HoneyUi.BORDER_ON_CARD : HoneyUi.BORDER_SUBTLE;
        HoneyUi.drawRoundedBox(graphics, adaptStatusX, adaptY, adaptStatusW, adaptH, HoneyUi.CARD_BG, badgeBorder);
        if (cfg.adaptiveScaffolding) {
            var level = LearnerProfileStore.level();
            String statusText = this.font.plainSubstrByWidth(
                "Tipps " + level.level() + "/3 · " + level.shortName(),
                Math.max(20, adaptStatusW - 10)
            );
            graphics.centeredText(this.font, statusText, adaptStatusX + adaptStatusW / 2, adaptY + (adaptH - 8) / 2, HoneyUi.TEXT_MINT);
        } else {
            String fitStatus = this.font.plainSubstrByWidth("Alle Tipps dauerhaft aktiv", Math.max(20, adaptStatusW - 10));
            graphics.centeredText(this.font, fitStatus, adaptStatusX + adaptStatusW / 2, adaptY + (adaptH - 8) / 2, HoneyUi.TEXT_SUBTITLE);
        }

        // Crisp hover explanation above the adaptive scaffolding or quick-remember toggles
        if (adaptiveToggleBtn != null && adaptiveToggleBtn.isHovered()) {
            String tip = this.font.plainSubstrByWidth("Passt Sprachregeln automatisch an dein Schreib-Tempo an", Math.max(80, fullW - 12));
            int tw = this.font.width(tip) + 12;
            int tx = Math.max(leftX, Math.min(leftX + fullW - tw, leftX));
            int ty = Math.max(4, adaptY - 19);
            HoneyUi.drawRoundedBox(graphics, tx, ty, tw, 17, HoneyUi.BAR_BG, HoneyUi.BORDER_HONEY);
            graphics.text(this.font, tip, tx + 6, ty + 5, HoneyUi.TEXT_GOLD, false);
        } else if (quickRememberBtn != null && quickRememberBtn.isHovered()) {
            String tip = this.font.plainSubstrByWidth("Profi-Option (Standard AUS für Kinder): Rechtsklick / Strg++ merkt Wörter im Chat", Math.max(80, fullW - 12));
            int tw = this.font.width(tip) + 12;
            int tx = Math.max(leftX, leftX + fullW - tw);
            int ty = Math.max(4, adaptY - 19);
            HoneyUi.drawRoundedBox(graphics, tx, ty, tw, 17, HoneyUi.BAR_BG, HoneyUi.BORDER_HONEY);
            graphics.text(this.font, tip, tx + 6, ty + 5, HoneyUi.TEXT_GOLD, false);
        }
    }

    @Override
    public void onClose() {
        confirmResetProfile = false;
        ModConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
