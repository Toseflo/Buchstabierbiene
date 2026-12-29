package de.tose.buchstabierbiene.ui;

import de.tose.buchstabierbiene.ModConfig;
import de.tose.buchstabierbiene.ServerContextScanner;
import de.tose.buchstabierbiene.core.FamilyFriendlyFilter;
import de.tose.buchstabierbiene.core.SpellEngine;

import java.util.*;
import java.util.concurrent.*;

/**
 * Shared asynchronous spellcheck & mid-word typing-pause tracker used by both
 * BeeChatBar (chat) and BeeSignBar (signs) so timing, debouncing, and stale-issue
 * suppression stay 100% consistent with 0 ms render-thread lag.
 */
public final class AsyncSpellTracker {
    public static final long MAX_TYPING_PAUSE_MS = 1_000L;
    private static final long DEBOUNCE_MS = 35L;
    private static volatile double avgKeystrokeMs = 450.0;

    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Buchstabierbiene-SpellCheck");
        t.setDaemon(true);
        return t;
    });

    private volatile String lastText = "";
    private volatile long lastEditMs = 0L;
    private volatile List<SpellEngine.Issue> currentIssues = List.of();
    private volatile Optional<FamilyFriendlyFilter.Warning> currentWarning = Optional.empty();
    private volatile FamilyFriendlyFilter.FilterMode currentWarningMode = null;
    private ScheduledFuture<?> pendingCheck = null;

    public String lastText() {
        return lastText;
    }

    public List<SpellEngine.Issue> currentIssues() {
        return currentIssues;
    }

    public Optional<FamilyFriendlyFilter.Warning> currentWarning() {
        return currentWarning;
    }

    public static long currentTypingPauseMs() {
        return Math.min(MAX_TYPING_PAUSE_MS, Math.round(avgKeystrokeMs * 1.5));
    }

    /**
     * Returns the friendly-language warning only once the word is finished (space/punctuation)
     * or after the adaptive typing pause, so harmless words never trigger a premature flash mid-word.
     */
    public Optional<FamilyFriendlyFilter.Warning> visibleWarning(String text, int cursorPos, long now) {
        FamilyFriendlyFilter.FilterMode liveMode = ModConfig.get().safeFamilyFriendlyMode();
        if (liveMode == FamilyFriendlyFilter.FilterMode.OFF) {
            return Optional.empty();
        }
        if (liveMode != currentWarningMode) {
            currentWarningMode = liveMode;
            currentWarning = FamilyFriendlyFilter.check(text, liveMode);
        }
        Optional<FamilyFriendlyFilter.Warning> opt = currentWarning;
        if (opt.isEmpty()) return opt;
        FamilyFriendlyFilter.Warning w = opt.get();
        if (w.end() > text.length()) return Optional.empty();
        if (w.end() < text.length() && Character.isLetter(text.charAt(w.end()))) return Optional.empty();
        if (now - lastEditMs < currentTypingPauseMs() && cursorPos >= w.start() && cursorPos <= w.end()) {
            return Optional.empty();
        }
        return opt;
    }

    /**
     * Schedules an asynchronous 35ms-debounced spellcheck for newText.
     * Pass resetPause=true when switching lines so already-written words show immediately.
     */
    public void onTextChanged(String newText, SpellEngine engine, boolean resetPause) {
        String text = (newText == null) ? "" : newText;
        long now = System.currentTimeMillis();
        if (!resetPause && lastEditMs > 0L && Math.abs(text.length() - lastText.length()) == 1) {
            long dt = now - lastEditMs;
            if (dt >= 40L && dt <= 1_500L) {
                avgKeystrokeMs = avgKeystrokeMs * 0.8 + dt * 0.2;
            }
        }
        this.lastText = text;
        this.lastEditMs = resetPause ? 0L : now;
        FamilyFriendlyFilter.FilterMode mode = ModConfig.get().safeFamilyFriendlyMode();
        this.currentWarningMode = mode;
        this.currentWarning = FamilyFriendlyFilter.check(text, mode);

        if (pendingCheck != null) {
            pendingCheck.cancel(false);
        }
        if (text.isBlank()) {
            this.currentIssues = List.of();
            return;
        }
        Collection<String> playersSnapshot = ServerContextScanner.getOnlinePlayerNames();
        pendingCheck = EXECUTOR.schedule(() -> {
            try {
                List<SpellEngine.Issue> computed = engine.checkMessage(text, playersSnapshot);
                if (text.equals(this.lastText)) {
                    this.currentIssues = computed;
                }
            } catch (Throwable t) {
                de.tose.buchstabierbiene.BuchstabierbieneClient.LOGGER.warn("Async spellcheck failed", t);
            }
        }, DEBOUNCE_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Immediately updates state after a 1-click suggestion replacement (warm cache, 0 flicker).
     */
    public void updateImmediately(String updatedText, SpellEngine engine) {
        String text = (updatedText == null) ? "" : updatedText;
        if (pendingCheck != null) {
            pendingCheck.cancel(false);
            pendingCheck = null;
        }
        this.lastText = text;
        this.lastEditMs = 0L;
        FamilyFriendlyFilter.FilterMode mode = ModConfig.get().safeFamilyFriendlyMode();
        this.currentWarningMode = mode;
        this.currentWarning = FamilyFriendlyFilter.check(text, mode);
        this.currentIssues = text.isBlank()
            ? List.of()
            : engine.checkMessage(text, ServerContextScanner.getOnlinePlayerNames());
    }

    /**
     * Returns true if an issue is stale (text moved on) or the user is still actively typing
     * this word (within 1.5s of the last keystroke without a trailing space/punctuation).
     */
    public boolean isActivelyTyping(SpellEngine.Issue issue, String text, int cursorPos, long now) {
        if (issue.end() > text.length()) return true;
        if (issue.end() < text.length() && Character.isLetter(text.charAt(issue.end()))) return true;
        if (!text.regionMatches(issue.start(), issue.typed(), 0, issue.typed().length())) return true;
        if (now - lastEditMs >= currentTypingPauseMs()) return false;
        return cursorPos >= issue.start() && cursorPos <= issue.end();
    }
}
