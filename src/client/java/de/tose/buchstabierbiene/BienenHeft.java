package de.tose.buchstabierbiene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
    public static final int CLEAN_STREAK_GOAL = 5;
    private static final long CLEAN_STREAK_COOLDOWN_MS = 5 * 60_000L; // 5 min cooldown between clean-streak celebrations

    private static int cleanMessageStreak = 0;
    private static long lastCleanStreakMs = 0L;

    /** Spaced-repetition cooldown: 0s for 1st honeycomb, 30s for 2nd, 3 minutes for final 3rd honeycomb! */
    public static long requiredCooldownMs(WordEntry entry) {
        if (entry == null || entry.timesMastered <= 0) return 0L;
        if (entry.timesMastered == 1) return COOLDOWN_HONEYCOMB_2_MS;
        return COOLDOWN_HONEYCOMB_3_MS;
    }

    public static final class WordEntry {
        public String word;
        public String lastTypo;
        public int timesHelped;
        public int timesMastered;
        public long lastSeenMs;
        public long lastBeeMs;

        public WordEntry() {}

        public WordEntry(String word, String lastTypo) {
            this.word = word;
            this.lastTypo = lastTypo;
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
        String lastPracticeDate = "";
        int practicedToday = 0;
        Map<String, WordEntry> entries = new LinkedHashMap<>();
    }

    private static void incrementPracticedToday() {
        String today = java.time.LocalDate.now().toString();
        if (!today.equals(data.lastPracticeDate)) {
            data.lastPracticeDate = today;
            data.practicedToday = 0;
        }
        data.practicedToday++;
    }

    public static synchronized int getPracticedTodayCount() {
        String today = java.time.LocalDate.now().toString();
        return today.equals(data.lastPracticeDate) ? data.practicedToday : 0;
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
        String snapshot = GSON.toJson(data);
        BuchstabierbieneClient.runAsyncIo(() -> {
            try {
                Files.createDirectories(HEFT_PATH.getParent());
                Path tmp = HEFT_PATH.resolveSibling(HEFT_PATH.getFileName() + ".tmp");
                Files.writeString(tmp, snapshot, StandardCharsets.UTF_8);
                Files.move(tmp, HEFT_PATH, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                BuchstabierbieneClient.LOGGER.warn("Konnte Bienen-Heft nicht speichern.", e);
            }
        });
    }

    /**
     * Records that the child improved a misspelled word (either by 1-click or by copying from the popup).
     * Never awards Bienchen or honeycombs directly so deliberately mistyping & fixing cannot be gamed —
     * honeycombs are only earned by writing the word from memory (in a sent chat message or in "Schau - Merk - Tipp!").
     */
    public static synchronized boolean recordImproved(String typed, String correctWord, boolean selfTyped) {
        if (correctWord == null || correctWord.isBlank()) return false;
        long now = System.currentTimeMillis();
        String key = correctWord.toLowerCase(Locale.GERMAN);
        WordEntry entry = data.entries.get(key);
        if (entry == null) {
            entry = new WordEntry(correctWord, typed);
            data.entries.put(key, entry);
        } else {
            entry.lastTypo = typed;
            entry.timesHelped++;
            entry.lastSeenMs = now;
            if (!selfTyped && entry.isMastered()) {
                entry.timesMastered = Math.max(0, entry.timesMastered - 1);
            }
        }
        save();
        return false;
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
        String lowerMsg = message.toLowerCase(Locale.GERMAN).replace('’', '\'').replaceAll("\\s+", " ");
        List<String> praised = new ArrayList<>();
        String[] parts = lowerMsg.split("[^a-zäöüß]+");
        Set<String> uniqueWords = new HashSet<>(Arrays.asList(parts));
        // Also detect multi-word ("gar nicht", "zum Glück") and apostrophe ("geht's") entries in the Heft!
        for (String key : data.entries.keySet()) {
            if (key.indexOf(' ') >= 0 || key.indexOf('\'') >= 0) {
                int idx = lowerMsg.indexOf(key);
                while (idx >= 0) {
                    boolean startOk = (idx == 0) || !Character.isLetter(lowerMsg.charAt(idx - 1));
                    int end = idx + key.length();
                    boolean endOk = (end == lowerMsg.length()) || !Character.isLetter(lowerMsg.charAt(end));
                    if (startOk && endOk) {
                        uniqueWords.add(key);
                        break;
                    }
                    idx = lowerMsg.indexOf(key, idx + 1);
                }
            }
        }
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
        incrementPracticedToday();
        save();
        return 0;
    }

    public static synchronized void removeWord(String word) {
        if (word == null) return;
        if (data.entries.remove(word.toLowerCase(Locale.GERMAN)) != null) {
            save();
        }
    }

    /** Moves a mastered word back into Übungswörter (0 honeycombs) while keeping all earned Bienchen! */
    public static synchronized void resetWordForPractice(String word) {
        if (word == null) return;
        WordEntry entry = data.entries.get(word.toLowerCase(Locale.GERMAN));
        if (entry != null) {
            entry.timesMastered = 0;
            entry.lastBeeMs = 0L;
            entry.lastSeenMs = System.currentTimeMillis();
            save();
        }
    }

    /**
     * Tracks consecutive error-free chat messages (with >= 3 words).
     * Every 5 clean messages (with a 5-minute cooldown), awards +1 Bienchen so even children
     * who already write everything correctly still see the dancing bee celebrate occasionally!
     */
    public static synchronized boolean recordSentChatCleanliness(int wordCount, boolean hadAnyIssueOrAssist) {
        if (hadAnyIssueOrAssist) {
            cleanMessageStreak = 0;
            return false;
        }
        if (wordCount < 3) {
            return false; // Ignore tiny "hi"/"ok" messages without breaking the streak
        }
        cleanMessageStreak++;
        if (cleanMessageStreak >= CLEAN_STREAK_GOAL) {
            long now = System.currentTimeMillis();
            if (lastCleanStreakMs == 0L || now - lastCleanStreakMs >= CLEAN_STREAK_COOLDOWN_MS) {
                cleanMessageStreak = 0;
                lastCleanStreakMs = now;
                data.totalBienchen++;
                save();
                return true;
            }
            cleanMessageStreak = CLEAN_STREAK_GOAL;
        }
        return false;
    }

    public static synchronized boolean hasWord(String word) {
        return word != null && data.entries.containsKey(word.toLowerCase(Locale.GERMAN));
    }

    public static synchronized int getMasteredCount(String word) {
        if (word == null) return 0;
        WordEntry entry = data.entries.get(word.toLowerCase(Locale.GERMAN));
        return entry != null ? entry.timesMastered : 0;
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

    public static Path getExportPath() {
        return HEFT_PATH.resolveSibling("bienen-heft-uebersicht.txt");
    }

    /**
     * Builds an encouraging, parent- and teacher-friendly UTF-8 summary of the child's Bienen-Heft
     * (achievements first, never lists past typos as an "error log").
     */
    public static synchronized String buildSummaryText(String rankName, java.time.LocalDate date) {
        List<WordEntry> mastered = getMasteredWords();
        List<WordEntry> practice = getPracticeWords();
        int bees = data.totalBienchen;
        String formattedDate = date.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));

        StringBuilder sb = new StringBuilder();
        sb.append("==================================================\n");
        sb.append("MEIN BIENEN-HEFT — LERNÜBERSICHT\n");
        sb.append("Stand: ").append(formattedDate).append('\n');
        sb.append("==================================================\n\n");

        sb.append("Rang: ").append(rankName).append(" (").append(bees).append(" Bienchen gesammelt)\n");
        sb.append("Gemeisterte Wörter: ").append(mastered.size())
          .append(" | Aktuelle Übungswörter: ").append(practice.size()).append("\n\n");

        if (mastered.isEmpty() && practice.isEmpty()) {
            sb.append("Das Bienen-Heft ist noch ganz frisch — sobald erste\n");
            sb.append("Wörter geübt werden, erscheinen sie hier.\n\n");
        } else {
            if (!mastered.isEmpty()) {
                sb.append("--------------------------------------------------\n");
                sb.append("KANN ICH SCHON! (3× selbst richtig geschrieben)\n");
                sb.append("--------------------------------------------------\n");
                for (WordEntry e : mastered) {
                    sb.append("- ").append(e.word).append('\n');
                }
                sb.append('\n');
            }
            if (!practice.isEmpty()) {
                sb.append("--------------------------------------------------\n");
                sb.append("GERADE AM ÜBEN (Honigwaben-Fortschritt)\n");
                sb.append("--------------------------------------------------\n");
                for (WordEntry e : practice) {
                    int combs = Math.min(MASTERY_GOAL, Math.max(0, e.timesMastered));
                    String note = combs == MASTERY_GOAL - 1 ? " — fast geschafft!" : "";
                    sb.append(String.format("- %-18s (%d/%d Waben%s)\n", e.word, combs, MASTERY_GOAL, note));
                }
                sb.append('\n');
            }
        }

        sb.append("--------------------------------------------------\n");
        sb.append("Tipp für Eltern & Lehrkräfte:\n");
        sb.append("Diese Wörter stammen aus dem eigenen Schreiben im\n");
        sb.append("Spiel. Ein kurzes Lob für gemeisterte Wörter\n");
        sb.append("motiviert besonders! Bei Übungswörtern hilft oft\n");
        sb.append("ein gemeinsamer Blick auf die knifflige Stelle.\n\n");
        sb.append("(100 % lokal gespeichert — Buchstabierbiene)\n");
        return sb.toString();
    }

    /**
     * Atomically exports the child's Bienen-Heft summary to config/buchstabierbiene/bienen-heft-uebersicht.txt.
     */
    public static Path exportSummaryText(String rankName) throws IOException {
        String content = buildSummaryText(rankName, java.time.LocalDate.now());
        Path target = getExportPath();
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        return target;
    }
}
