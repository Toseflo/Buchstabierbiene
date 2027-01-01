package de.tose.buchstabierbiene.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared singleton {@link SpellEngine} loader for benchmark &amp; stress-test suites so all
 * JUnit test classes share a single ~4 s Hunspell + 80k phonetic index load per JVM.
 */
final class SharedTestEngine {
    static final Path ASSETS_ROOT = Path.of("src/client/resources/assets/buchstabierbiene");

    private static SpellEngine cached;

    private SharedTestEngine() {}

    static synchronized SpellEngine get() {
        if (cached == null) {
            SpellEngine eng = new SpellEngine();
            try {
                eng.load(rel -> {
                    Path p = ASSETS_ROOT.resolve(rel);
                    try {
                        return Files.exists(p) ? Files.newInputStream(p) : null;
                    } catch (IOException e) {
                        return null;
                    }
                });
            } catch (Exception e) {
                throw new IllegalStateException("Failed to load SharedTestEngine", e);
            }
            cached = eng;
        }
        resetDefault(cached);
        return cached;
    }

    static void resetDefault(SpellEngine eng) {
        eng.setStrictness(SpellEngine.Strictness.NORMAL);
        eng.setSwissGerman(false);
        eng.setEnableEnglish(true);
        eng.setAdaptiveScaffolding(true);
        eng.setScaffoldingLevel(3);
        eng.clearSessionState();
    }

    /**
     * Loads the first {@code limit} words (canonical lowercase strings) from the bundled
     * German frequency list for deterministic, non-overfitted blind corpus generation.
     */
    static List<String> loadFrequencyWords(int limit) throws IOException {
        Path freqPath = ASSETS_ROOT.resolve("frequency/de_word_frequency.txt");
        List<String> out = new ArrayList<>(Math.min(limit, 30_000));
        try (BufferedReader br = Files.newBufferedReader(freqPath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null && out.size() < limit) {
                int sp = line.indexOf(' ');
                String w = sp > 0 ? line.substring(0, sp).trim() : line.trim();
                if (w.length() >= 2) {
                    out.add(w);
                }
            }
        }
        return out;
    }
}
