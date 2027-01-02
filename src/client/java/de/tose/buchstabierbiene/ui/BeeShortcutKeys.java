package de.tose.buchstabierbiene.ui;

import com.mojang.blaze3d.platform.InputConstants;

/**
 * Shared, cross-platform, DE-QWERTZ-safe keyboard shortcut helpers used consistently across
 * {@link BeeChatBar}, {@link BeeSignBar}, {@link BeeBookBar}, and {@link BeeAnvilBar}.
 *
 * <p>Design guarantees:
 * <ul>
 *   <li>Bare {@code Tab} is NEVER stolen from Minecraft command/player completion.</li>
 *   <li>{@code AltGr} ({@code Ctrl+Alt} on Windows DE-QWERTZ) is strictly excluded from all Ctrl shortcuts.</li>
 *   <li>{@code Ctrl+Enter} is intentionally NOT bound so it can never accidentally send a chat message or switch sign lines.</li>
 * </ul>
 */
public final class BeeShortcutKeys {
    private BeeShortcutKeys() {}

    /** True when Ctrl is held WITHOUT Alt (prevents collisions with German AltGr = Ctrl+Alt). */
    public static boolean isCtrlOnly(int modifiers) {
        return (modifiers & InputConstants.MOD_CONTROL) != 0
            && (modifiers & InputConstants.MOD_ALT) == 0;
    }

    /** True when Ctrl or macOS Cmd (Super) is held without Alt — ideal for Undo (Ctrl+Z / Cmd+Z). */
    public static boolean isCtrlOrCmdOnly(int modifiers) {
        boolean primary = (modifiers & (InputConstants.MOD_CONTROL | InputConstants.MOD_SUPER)) != 0;
        return primary && (modifiers & InputConstants.MOD_ALT) == 0;
    }

    public static boolean isShift(int modifiers) {
        return (modifiers & InputConstants.MOD_SHIFT) != 0;
    }

    public static boolean hasNoModifiers(int modifiers) {
        return (modifiers & (InputConstants.MOD_CONTROL | InputConstants.MOD_ALT | InputConstants.MOD_SHIFT | InputConstants.MOD_SUPER)) == 0;
    }

    /**
     * Surgical single-word Quick-Fix:
     * {@code Ctrl+Tab} (universal cross-platform primary, zero Win/macOS/Linux OS conflicts),
     * {@code Ctrl+Space} (familiar Windows/Linux IDE alias), or {@code Ctrl+.} (VS Code alias).
     */
    public static boolean isQuickFixKey(int keyCode, int modifiers) {
        if (!isCtrlOnly(modifiers) || isShift(modifiers)) return false;
        return keyCode == InputConstants.KEY_TAB
            || keyCode == InputConstants.KEY_SPACE
            || keyCode == InputConstants.KEY_PERIOD;
    }

    /**
     * Explicit power-user batch fix for all visible unambiguous 1-suggestion issues:
     * {@code Ctrl+Shift+Tab} or {@code Ctrl+Shift+Space}.
     */
    public static boolean isBatchFixKey(int keyCode, int modifiers) {
        if (!isCtrlOnly(modifiers) || !isShift(modifiers)) return false;
        return keyCode == InputConstants.KEY_TAB || keyCode == InputConstants.KEY_SPACE;
    }

    /** Local 1-step Undo: {@code Ctrl+Z} (or {@code Cmd+Z} on macOS). */
    public static boolean isUndoKey(int keyCode, int modifiers) {
        return isCtrlOrCmdOnly(modifiers) && !isShift(modifiers) && keyCode == InputConstants.KEY_Z;
    }

    /**
     * Opt-in Quick-Remember shortcut ({@code Ctrl + +}): covers German QWERTZ physical '+' key
     * ({@code KEY_RBRACKET}), US '+'/'=' ({@code KEY_EQUALS}), and Numpad '+' ({@code KEY_ADD}).
     */
    public static boolean isQuickRememberKey(int keyCode, int modifiers) {
        if (!isCtrlOnly(modifiers)) return false;
        return keyCode == InputConstants.KEY_RBRACKET
            || keyCode == InputConstants.KEY_EQUALS
            || keyCode == InputConstants.KEY_ADD;
    }

    /** Direct suggestion pick via {@code Ctrl+1 / Ctrl+2 / Ctrl+3} (returns 0..2, or -1). */
    public static int ctrlNumberIndex(int keyCode, int modifiers) {
        if (!isCtrlOnly(modifiers) || isShift(modifiers)) return -1;
        return rawNumberIndex(keyCode);
    }

    /** Unmodified {@code 1 / 2 / 3} pick inside keyboard-focus mode (returns 0..2, or -1). */
    public static int plainNumberIndex(int keyCode, int modifiers) {
        if (!hasNoModifiers(modifiers)) return -1;
        return rawNumberIndex(keyCode);
    }

    private static int rawNumberIndex(int keyCode) {
        if (keyCode == InputConstants.KEY_1 || keyCode == InputConstants.KEY_NUMPAD1) return 0;
        if (keyCode == InputConstants.KEY_2 || keyCode == InputConstants.KEY_NUMPAD2) return 1;
        if (keyCode == InputConstants.KEY_3 || keyCode == InputConstants.KEY_NUMPAD3) return 2;
        return -1;
    }

    /** GLFW_KEY_LEFT_SUPER / GLFW_KEY_RIGHT_SUPER (Win / macOS Cmd). */
    private static final int KEY_LEFT_SUPER = 343;
    private static final int KEY_RIGHT_SUPER = 347;

    /** True when the key event is a pure modifier key press (Shift / Ctrl / Alt / Super). */
    public static boolean isPureModifierKey(int keyCode) {
        return keyCode == InputConstants.KEY_LSHIFT || keyCode == InputConstants.KEY_RSHIFT
            || keyCode == InputConstants.KEY_LCONTROL || keyCode == InputConstants.KEY_RCONTROL
            || keyCode == InputConstants.KEY_LALT || keyCode == InputConstants.KEY_RALT
            || keyCode == KEY_LEFT_SUPER || keyCode == KEY_RIGHT_SUPER;
    }

    /**
     * True while either Ctrl key is physically held down without Alt — drives the calm Live-Peek
     * that reveals {@code 1 / 2 / 3} badges only on the single active target column so children
     * never see confusing numbers during everyday typing.
     */
    public static boolean isControlPeekHeld() {
        try {
            boolean ctrl = InputConstants.isKeyDown(InputConstants.KEY_LCONTROL)
                || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL);
            boolean alt = InputConstants.isKeyDown(InputConstants.KEY_LALT)
                || InputConstants.isKeyDown(InputConstants.KEY_RALT);
            return ctrl && !alt;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
