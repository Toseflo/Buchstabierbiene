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
    public static final long TYPING_PAUSE_MS = 1_500L;
    private static final long DEBOUNCE_MS = 35L;

    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Buchstabierbiene-SpellCheck");
        t.setDaemon(true);
        return t;
    });

    private volatile String lastText = "";
    private volatile long lastEditMs = 0L;
    private volatile List<SpellEngine.Issue> currentIssues = List.of();
    private volatile Optional<FamilyFriendlyFilter.Warning> currentWarning = Optional.empty();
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

    /**
     * Returns the friendly-language warning only once the word is finished (space/punctuation)
     * or after the 1.5s typing pause, so harmless words never trigger a premature flash mid-word.
     */
    public Optional<FamilyFriendlyFilter.Warning> visibleWarning(String text, int cursorPos, long now) {
        Optional<FamilyFriendlyFilter.Warning> opt = currentWarning;
        if (opt.isEmpty()) return opt;
        FamilyFriendlyFilter.Warning w = opt.get();
        if (w.end() > text.length()) return Optional.empty();
        if (w.end() < text.length() && Character.isLetter(text.charAt(w.end()))) return Optional.empty();
        if (now - lastEditMs < TYPING_PAUSE_MS && cursorPos >= w.start() && cursorPos <= w.end()) {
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
        this.lastText = text;
        this.lastEditMs = resetPause ? 0L : System.currentTimeMillis();
        this.currentWarning = ModConfig.get().familyFriendlyHint
            ? FamilyFriendlyFilter.check(text)
            : Optional.empty();

        if (pendingCheck != null) {
            pendingCheck.cancel(false);
        }
        if (text.isBlank()) {
            this.currentIssues = List.of();
            return;
        }
        Collection<String> playersSnapshot = ServerContextScanner.getOnlinePlayerNames();
        pendingCheck = EXECUTOR.schedule(() -> {
            List<SpellEngine.Issue> computed = engine.checkMessage(text, playersSnapshot);
            if (text.equals(this.lastText)) {
                this.currentIssues = computed;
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
        this.currentWarning = ModConfig.get().familyFriendlyHint
            ? FamilyFriendlyFilter.check(text)
            : Optional.empty();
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
        if (now - lastEditMs >= TYPING_PAUSE_MS) return false;
        return cursorPos >= issue.start() && cursorPos <= issue.end();
    }
}
