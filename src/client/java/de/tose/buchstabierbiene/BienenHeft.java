package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * The child's personal "Bienen-Heft" (learning notebook).
 * Builds individually from the child's own chat messages (no fixed word list, 100% local).
 * Prevents Bienchen farming via cooldowns, rewards self-typing and true spaced retention (3 min, 3x).
 */
public final class BienenHeft {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path HEFT_PATH = FabricLoader.getInstance().getConfigDir().resolve("buchstabierbiene").resolve("heft.json");

    private static final long COOLDOWN_HONEYCOMB_2_MS = 30_000L;   // 30s before 2nd honeycomb
    private static final long COOLDOWN_HONEYCOMB_3_MS = 180_000L;  // 3 min before final 3rd ("Kann ich!") honeycomb
    public static final int MASTERY_GOAL = 3;

    /** Spaced-repetition cooldown: 0s for 1st honeycomb, 30s for 2nd, 3 minutes for final 3rd honeycomb! */
    public static long requiredCooldownMs(WordEntry entry) {
        if (entry == null || entry.timesMastered <= 0) return 0L;
        if (entry.timesMastered == 1) return COOLDOWN_HONEYCOMB_2_MS;
        return COOLDOWN_HONEYCOMB_3_MS;
    }

    public static final class WordEntry {
        public String word;
        public String lastTypo;
        public String tip;
        public int timesHelped;
        public int timesMastered;
        public long lastSeenMs;
        public long lastBeeMs;

        public WordEntry() {}

        public WordEntry(String word, String lastTypo, String tip) {
            this.word = word;
            this.lastTypo = lastTypo;
            this.tip = tip;
            this.timesHelped = 1;
            this.timesMastered = 0;
            this.lastSeenMs = System.currentTimeMillis();
            this.lastBeeMs = 0L;
        }

        public boolean isMastered() {
            return timesMastered >= MASTERY_GOAL;
        }
    }

    private static final class StoreData {
        int totalBienchen = 0;
        Map<String, WordEntry> entries = new LinkedHashMap<>();
    }

    private static StoreData data = new StoreData();

    public static synchronized void load() {
        if (Files.exists(HEFT_PATH)) {
            try {
                String json = Files.readString(HEFT_PATH, StandardCharsets.UTF_8);
                StoreData loaded = GSON.fromJson(json, StoreData.class);
                if (loaded != null && loaded.entries != null) {
                    data = loaded;
                }
            } catch (Exception e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte Bienen-Heft nicht laden.", e);
            }
        }
    }

    public static synchronized void save() {
        try {
            Files.createDirectories(HEFT_PATH.getParent());
            Files.writeString(HEFT_PATH, GSON.toJson(data), StandardCharsets.UTF_8);
        } catch (IOException e) {
            BuchstabierbieneClient.LOGGER.warn("Konnte Bienen-Heft nicht speichern.", e);
        }
    }

    /**
     * Records that the child improved a misspelled word.
     * 1-click replacement saves the word quietly without Bienchen farming;
     * genuine self-typing awards +1 Bienchen (with a 2-minute per-word cooldown).
     *
     * @return true if a Bienchen was awarded
     */
    public static synchronized boolean recordImproved(String typed, String correctWord, String tip, boolean selfTyped) {
        if (correctWord == null || correctWord.isBlank()) return false;
        long now = System.currentTimeMillis();
        String key = correctWord.toLowerCase(Locale.GERMAN);
        WordEntry entry = data.entries.get(key);
        if (entry == null) {
            entry = new WordEntry(correctWord, typed, tip);
            data.entries.put(key, entry);
        } else {
            entry.lastTypo = typed;
            if (tip != null && !tip.isBlank()) entry.tip = tip;
            entry.timesHelped++;
            entry.lastSeenMs = now;
            // Only step back a previously mastered word if the child needed a 1-click fix again (never on self-typing!)
            if (!selfTyped && entry.isMastered()) {
                entry.timesMastered = Math.max(0, entry.timesMastered - 1);
            }
        }

        boolean earnedBee = false;
        long reqCd = requiredCooldownMs(entry);
        if (selfTyped && (entry.lastBeeMs == 0L || now - entry.lastBeeMs >= reqCd)) {
            if (!entry.isMastered()) {
                entry.timesMastered++;
            }
            data.totalBienchen++;
            entry.lastBeeMs = now;
            earnedBee = true;
        }
        save();
        return earnedBee;
    }

    /**
     * Checks a sent message for previously tricky words that the child now wrote correctly
     * on their own! Uses the same staged cooldowns (0s / 30s / 3min) and skips words that were
     * just 1-click-inserted in the same message. Awards +1 honeycomb and +2 Bienchen until mastered (3x).
     */
    public static synchronized List<String> checkMasteredInSentMessage(String message, Set<String> excludeWords) {
        if (message == null || message.isBlank() || data.entries.isEmpty()) {
            return List.of();
        }
        String lowerMsg = message.toLowerCase(Locale.GERMAN);
        List<String> praised = new ArrayList<>();
        String[] parts = lowerMsg.split("[^a-zäöüß]+");
        Set<String> uniqueWords = new HashSet<>(Arrays.asList(parts));
        boolean changed = false;
        long now = System.currentTimeMillis();

        for (String w : uniqueWords) {
            if (w.isEmpty() || (excludeWords != null && excludeWords.contains(w))) continue;
            WordEntry entry = data.entries.get(w);
            if (entry != null && !entry.isMastered() && entry.timesHelped > 0) {
                if (remainingPracticeCooldownSeconds(entry) == 0) {
                    entry.timesMastered++;
                    entry.lastSeenMs = now;
                    entry.lastBeeMs = now;
                    data.totalBienchen += 2;
                    praised.add(entry.word);
                    changed = true;
                }
            }
        }
        if (changed) {
            save();
        }
        return praised;
    }

    /**
     * Records a successful voluntary practice attempt inside the Bienen-Heft ("Schau - Merk - Tipp!").
     * Awards 1 honeycomb + 1 Bienchen with a 2-minute per-word cooldown so the child truly remembers it.
     *
     * @return remaining cooldown seconds (>0) if practiced too recently, or 0 on success
     */
    public static int remainingPracticeCooldownSeconds(WordEntry entry) {
        if (entry == null || entry.isMastered() || entry.lastBeeMs <= 0L) return 0;
        long reqCd = requiredCooldownMs(entry);
        if (reqCd <= 0L) return 0;
        long elapsed = System.currentTimeMillis() - entry.lastBeeMs;
        if (elapsed >= reqCd) return 0;
        return (int) Math.ceil((reqCd - elapsed) / 1000.0);
    }

    public static String formatCooldown(int seconds) {
        if (seconds <= 0) return "";
        if (seconds >= 60) {
            int mins = seconds / 60;
            int secs = seconds % 60;
            return mins + ":" + (secs < 10 ? "0" : "") + secs;
        }
        return seconds + "s";
    }

    public static synchronized int recordPracticeSuccess(String word) {
        if (word == null || word.isBlank()) return 0;
        String key = word.toLowerCase(Locale.GERMAN);
        WordEntry entry = data.entries.get(key);
        if (entry == null || entry.isMastered()) return 0;

        int rem = remainingPracticeCooldownSeconds(entry);
        if (rem > 0) {
            return rem;
        }

        long now = System.currentTimeMillis();
        entry.timesMastered++;
        entry.lastSeenMs = now;
        entry.lastBeeMs = now;
        data.totalBienchen++;
        save();
        return 0;
    }

    public static synchronized void removeWord(String word) {
        if (word == null) return;
        if (data.entries.remove(word.toLowerCase(Locale.GERMAN)) != null) {
            save();
        }
    }

    public static synchronized boolean hasWord(String word) {
        return word != null && data.entries.containsKey(word.toLowerCase(Locale.GERMAN));
    }

    public static synchronized int getTotalBienchen() {
        return data.totalBienchen;
    }

    public static synchronized List<WordEntry> getPracticeWords() {
        return data.entries.values().stream()
            .filter(e -> !e.isMastered())
            // 1) "Almost mastered" words (2/3 honeycombs) for quick motivation
            // 2) Most frequent everyday typos (timesHelped) so kids see the biggest impact first
            // 3) Most recently seen
            .sorted((a, b) -> {
                boolean aAlmost = a.timesMastered == MASTERY_GOAL - 1;
                boolean bAlmost = b.timesMastered == MASTERY_GOAL - 1;
                if (aAlmost != bAlmost) return aAlmost ? -1 : 1;
                int freqCmp = Integer.compare(b.timesHelped, a.timesHelped);
                if (freqCmp != 0) return freqCmp;
                return Long.compare(b.lastSeenMs, a.lastSeenMs);
            })
            .toList();
    }

    public static synchronized List<WordEntry> getMasteredWords() {
        return data.entries.values().stream()
            .filter(WordEntry::isMastered)
            .sorted((a, b) -> Long.compare(b.lastSeenMs, a.lastSeenMs))
            .toList();
    }
}
