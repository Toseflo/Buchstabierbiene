package de.tose.buchstabierbiene.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Shared warm honey-espresso UI system for Buchstabierbiene:
 * 1px chamfered rounded boxes, HoneyButton (PRIMARY / SECONDARY / TAB),
 * and self-explanatory 2-line ToggleCardWidget with AN/AUS pills.
 */
public final class HoneyUi {
    public static final int PANEL_BG = 0xCC1F1B14;
    public static final int BAR_BG = 0xE61F1B14;
    public static final int CARD_BG = 0xEE2B2419;
    public static final int CARD_HOVER = 0xF53B3020;
    public static final int PRIMARY_BG = 0xEE4A3818;
    public static final int PRIMARY_HOVER = 0xF55E471E;
    public static final int BORDER_SUBTLE = 0xAA9A7228;
    public static final int BORDER_ON_CARD = 0xBBCA8A04;
    public static final int BORDER_HONEY = 0xFFF59E0B;
    public static final int BORDER_GOLD = 0xFFFDE047;
    public static final int TEXT_TITLE = 0xFFFDF8EE;
    public static final int TEXT_GOLD = 0xFFFDE047;
    public static final int TEXT_SUBTITLE = 0xFFD6C7A9;
    public static final int TEXT_MUTED = 0xFFB8A98E;
    public static final int TEXT_MINT = 0xFF86EFAC;
    public static final int PILL_ON_BG = 0xFF166534;
    public static final int PILL_ON_BORDER = 0xFF4ADE80;
    public static final int PILL_ON_TEXT = 0xFFDCFCE7;
    public static final int PILL_OFF_BG = 0xFF332D24;
    public static final int PILL_OFF_BORDER = 0xFF78716C;
    public static final int PILL_OFF_TEXT = 0xFFD6D3D1;

    private HoneyUi() {}

    /**
     * Draws a soft 1px chamfered (rounded corner) box with background fill and 1px border.
     */
    public static void drawRoundedBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int bg, int border) {
        if (w < 4 || h < 4) {
            g.fill(x, y, x + w, y + h, bg);
            return;
        }
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        g.fill(x + 1, y, x + w - 1, y + 1, border);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, border);
        g.fill(x, y + 1, x + 1, y + h - 1, border);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, border);
    }

    public enum ButtonStyle { PRIMARY, SECONDARY, TAB }

    /**
     * Unified warm honey button (replaces cold vanilla stone buttons across all screens).
     */
    public static final class HoneyButton extends AbstractButton {
        private final ButtonStyle style;
        private final Runnable onPressAction;
        private boolean selected;

        public HoneyButton(int x, int y, int w, int h, Component label, ButtonStyle style, Runnable onPressAction) {
            super(x, y, w, h, label);
            this.style = style;
            this.onPressAction = onPressAction;
        }

        public HoneyButton setSelected(boolean selected) {
            this.selected = selected;
            return this;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (this.active && this.onPressAction != null) {
                this.onPressAction.run();
            }
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean hover = this.active && this.isHoveredOrFocused();

            int bg, border, textColor;
            switch (style) {
                case PRIMARY -> {
                    bg = hover ? PRIMARY_HOVER : PRIMARY_BG;
                    border = hover ? BORDER_GOLD : BORDER_HONEY;
                    textColor = TEXT_GOLD;
                }
                case TAB -> {
                    if (selected) {
                        bg = PRIMARY_BG;
                        border = BORDER_GOLD;
                        textColor = TEXT_GOLD;
                    } else {
                        bg = hover ? CARD_HOVER : CARD_BG;
                        border = hover ? BORDER_HONEY : BORDER_SUBTLE;
                        textColor = hover ? TEXT_TITLE : TEXT_MUTED;
                    }
                }
                case SECONDARY -> {
                    bg = hover ? CARD_HOVER : CARD_BG;
                    border = hover ? BORDER_HONEY : BORDER_SUBTLE;
                    textColor = TEXT_TITLE;
                }
                default -> {
                    bg = CARD_BG;
                    border = BORDER_SUBTLE;
                    textColor = TEXT_TITLE;
                }
            }

            drawRoundedBox(g, x, y, w, h, bg, border);
            // Active tab golden accent bar along bottom inside edge
            if (style == ButtonStyle.TAB && selected) {
                g.fill(x + 2, y + h - 3, x + w - 2, y + h - 1, BORDER_GOLD);
            }

            Font font = Minecraft.getInstance().font;
            g.centeredText(font, this.getMessage(), x + w / 2, y + (h - 8) / 2, textColor);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    /**
     * Self-explanatory 2-line setting card: clear title, directly visible 1-line explanation,
     * and crisp green AN / muted AUS pill badge. Clicking anywhere on the card toggles it.
     */
    public static final class ToggleCardWidget extends AbstractButton {
        private final String title;
        private final String subtitle;
        private final BooleanSupplier getter;
        private final Consumer<Boolean> setter;

        public ToggleCardWidget(int x, int y, int w, int h, String title, String subtitle,
                                BooleanSupplier getter, Consumer<Boolean> setter) {
            super(x, y, w, h, Component.literal(title));
            this.title = title;
            this.subtitle = subtitle;
            this.getter = getter;
            this.setter = setter;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            setter.accept(!getter.getAsBoolean());
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            boolean on = getter.getAsBoolean();
            boolean hover = this.isHoveredOrFocused();

            int bg = hover ? CARD_HOVER : CARD_BG;
            int border = hover ? BORDER_HONEY : (on ? BORDER_ON_CARD : BORDER_SUBTLE);
            drawRoundedBox(g, x, y, w, h, bg, border);

            Font font = Minecraft.getInstance().font;

            boolean compact = h <= 31;
            int titleY = compact ? y + 4 : y + 6;
            int pillY = compact ? y + 3 : y + 5;
            int subY = compact ? y + 16 : y + 20;

            // Top-left title
            String fitTitle = font.plainSubstrByWidth(title, Math.max(20, w - 50));
            g.text(font, fitTitle, x + 8, titleY, TEXT_TITLE, false);

            // Top-right AN / AUS pill
            int pillW = 30;
            int pillH = compact ? 12 : 13;
            int pillX = x + w - 8 - pillW;
            drawRoundedBox(g, pillX, pillY, pillW, pillH,
                on ? PILL_ON_BG : PILL_OFF_BG,
                on ? PILL_ON_BORDER : PILL_OFF_BORDER);
            g.centeredText(font, on ? "AN" : "AUS", pillX + pillW / 2, pillY + (compact ? 2 : 3), on ? PILL_ON_TEXT : PILL_OFF_TEXT);

            // Bottom 1-line plain-German explanation (cleanly padded above bottom border!)
            String fitSub = font.plainSubstrByWidth(subtitle, Math.max(20, w - 16));
            g.text(font, fitSub, x + 8, subY, TEXT_SUBTITLE, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    /**
     * Multi-state cycle card matching ToggleCardWidget's warm honey aesthetic:
     * displays a dynamic badge pill (e.g. ALLE / DIREKT / AUS) and live 1-line explanation.
     */
    public static final class CycleCardWidget extends AbstractButton {
        public record PillStyle(String label, String subtitle, int bg, int border, int textColor, boolean activeBorder) {}

        private final String title;
        private final java.util.function.Supplier<PillStyle> stateSupplier;
        private final Runnable onCycle;

        public CycleCardWidget(int x, int y, int w, int h, String title,
                               java.util.function.Supplier<PillStyle> stateSupplier, Runnable onCycle) {
            super(x, y, w, h, Component.literal(title));
            this.title = title;
            this.stateSupplier = stateSupplier;
            this.onCycle = onCycle;
        }

        @Override
        public void onPress(InputWithModifiers input) {
            if (onCycle != null) onCycle.run();
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            PillStyle st = stateSupplier.get();
            boolean hover = this.isHoveredOrFocused();

            int bg = hover ? CARD_HOVER : CARD_BG;
            int border = hover ? BORDER_HONEY : (st.activeBorder() ? BORDER_ON_CARD : BORDER_SUBTLE);
            drawRoundedBox(g, x, y, w, h, bg, border);

            Font font = Minecraft.getInstance().font;
            boolean compact = h <= 31;
            int titleY = compact ? y + 4 : y + 6;
            int pillY = compact ? y + 3 : y + 5;
            int subY = compact ? y + 16 : y + 20;

            int pillW = Math.max(30, font.width(st.label()) + 10);
            int pillH = compact ? 12 : 13;
            int pillX = x + w - 8 - pillW;

            String fitTitle = font.plainSubstrByWidth(title, Math.max(20, w - pillW - 20));
            g.text(font, fitTitle, x + 8, titleY, TEXT_TITLE, false);

            drawRoundedBox(g, pillX, pillY, pillW, pillH, st.bg(), st.border());
            g.centeredText(font, st.label(), pillX + pillW / 2, pillY + (compact ? 2 : 3), st.textColor());

            String fitSub = font.plainSubstrByWidth(st.subtitle(), Math.max(20, w - 16));
            g.text(font, fitSub, x + 8, subY, TEXT_SUBTITLE, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }
}
