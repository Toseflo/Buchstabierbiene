package de.tose.buchstabierbiene;

import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;
import de.tose.buchstabierbiene.ui.BeeSprite;
import de.tose.buchstabierbiene.ui.BienenHeftScreen;
import de.tose.buchstabierbiene.ui.HoneyUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Self-explanatory, warm honey-themed settings screen for Buchstabierbiene:
 * 3-button strictness selector + balanced 2x5 grid (zero scrolling even at 480x270).
 */
public final class ModConfigScreen extends Screen {
    private final Screen parent;
    private int leftX, colW, gapX, fullW, topY, strictY, strictBtnH, strictDescY;
    private HoneyUi.HoneyButton relaxedBtn, normalBtn, strictBtn;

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
        strictBtnH = roomy ? 19 : 17;
        int strictBlockH = strictBtnH + 13;
        int cardH = roomy ? 34 : 29;
        int stepY = roomy ? 38 : 31;
        int totalH = 34 + strictBlockH + 4 + stepY * 5 + 4 + 22;
        topY = Math.max(4, (this.height - totalH) / 2);

        // 3 side-by-side strictness buttons (Locker | Normal | Streng) + live description line
        strictY = topY + 35;
        strictDescY = strictY + strictBtnH + 3;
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

        int startY = strictY + strictBlockH + 4;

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
            "Biene im Chat", "Links: Heft · Rechts: Einstellungen",
            () -> cfg.showBee, v -> cfg.showBee = v);

        addCard(rightX, startY + stepY * 3, colW, cardH,
            "Fehler unterstreichen", "Gelbe Wellenlinie unter Tippfehlern",
            () -> cfg.showUnderline, v -> cfg.showUnderline = v);

        addCard(rightX, startY + stepY * 4, colW, cardH,
            "Lob-Ton", "Leises Pling beim Verbessern",
            () -> cfg.playSounds, v -> cfg.playSounds = v);

        // Footer buttons
        int footerY = Math.min(this.height - 24, startY + stepY * 5 + 5);
        this.addRenderableWidget(new HoneyUi.HoneyButton(
            leftX, footerY, colW, 22,
            Component.literal("Mein Bienen-Heft (" + BienenHeft.getTotalBienchen() + " ★)"),
            HoneyUi.ButtonStyle.SECONDARY,
            () -> {
                ModConfig.save();
                if (this.parent instanceof BienenHeftScreen) {
                    this.minecraft.gui.setScreen(this.parent);
                } else {
                    this.minecraft.gui.setScreen(new BienenHeftScreen(this.parent));
                }
            }
        ));

        this.addRenderableWidget(new HoneyUi.HoneyButton(
            rightX, footerY, colW, 22,
            Component.literal("Fertig"),
            HoneyUi.ButtonStyle.PRIMARY,
            this::onClose
        ));
    }

    private void selectStrictness(SpellEngine.Strictness mode) {
        ModConfig cfg = ModConfig.get();
        cfg.strictness = mode;
        BuchstabierbieneClient.engine().setStrictness(mode);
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
    }

    @Override
    public void onClose() {
        ModConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
