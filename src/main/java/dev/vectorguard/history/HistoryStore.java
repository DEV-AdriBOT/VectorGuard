package dev.vectorguard.history;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One JSON-lines file per player plus a name index, so offline players can be looked up
 * without asking Mojang. Not thread-safe for writes: callers use a single writer thread.
 */
public final class HistoryStore {
    private static final String INDEX_FILE = "names.properties";

    private final File directory;
    private final Map<String, UUID> nameIndex = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastNames = new ConcurrentHashMap<>();

    public HistoryStore(File directory) {
        this.directory = directory;
    }

    public void load() throws IOException {
        Files.createDirectories(directory.toPath());
        File index = new File(directory, INDEX_FILE);
        if (!index.exists()) {
            return;
        }
        Properties properties = new Properties();
        try (InputStream in = new FileInputStream(index)) {
            properties.load(in);
        }
        for (String name : properties.stringPropertyNames()) {
            try {
                UUID uuid = UUID.fromString(properties.getProperty(name));
                nameIndex.put(name.toLowerCase(Locale.ROOT), uuid);
                lastNames.put(uuid, name);
            } catch (IllegalArgumentException ignored) {
                // A hand-edited index line; the player's file is still readable by UUID.
            }
        }
    }

    public void append(HistoryEntry entry) throws IOException {
        File file = fileFor(entry.uuid());
        try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8,
            StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            writer.write(HistoryCodec.encode(entry));
            writer.newLine();
        }

        String previous = lastNames.put(entry.uuid(), entry.name());
        if (!entry.name().equals(previous)) {
            if (previous != null) {
                nameIndex.remove(previous.toLowerCase(Locale.ROOT), entry.uuid());
            }
            nameIndex.put(entry.name().toLowerCase(Locale.ROOT), entry.uuid());
            saveIndex();
        }
    }

    /** All entries, oldest first, each carrying its line number. */
    public List<HistoryEntry> read(UUID uuid) throws IOException {
        File file = fileFor(uuid);
        if (!file.exists()) {
            return Collections.emptyList();
        }

        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        List<HistoryEntry> entries = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            HistoryEntry entry = HistoryCodec.decode(lines.get(i));
            if (entry != null) {
                entries.add(entry.withLine(i + 1));
            }
        }
        return entries;
    }

    /** Drops entries older than the cutoff. Returns how many were removed. */
    public int prune(long cutoffMillis) throws IOException {
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".jsonl"));
        if (files == null) {
            return 0;
        }

        int removed = 0;
        for (File file : files) {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            List<String> kept = new ArrayList<>(lines.size());
            for (String line : lines) {
                if (HistoryCodec.readTime(line) >= cutoffMillis) {
                    kept.add(line);
                }
            }
            if (kept.size() == lines.size()) {
                continue;
            }

            removed += lines.size() - kept.size();
            if (kept.isEmpty()) {
                Files.deleteIfExists(file.toPath());
            } else {
                File temp = new File(directory, file.getName() + ".tmp");
                Files.write(temp.toPath(), kept, StandardCharsets.UTF_8);
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return removed;
    }

    public UUID resolve(String name) {
        return nameIndex.get(name.toLowerCase(Locale.ROOT));
    }

    public String lastName(UUID uuid) {
        return lastNames.get(uuid);
    }

    public List<String> knownNames() {
        return new ArrayList<>(lastNames.values());
    }

    private File fileFor(UUID uuid) {
        return new File(directory, uuid + ".jsonl");
    }

    private void saveIndex() throws IOException {
        Properties properties = new Properties();
        for (Map.Entry<UUID, String> entry : lastNames.entrySet()) {
            properties.setProperty(entry.getValue(), entry.getKey().toString());
        }
        File temp = new File(directory, INDEX_FILE + ".tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            properties.store(out, "VectorGuard history name index");
        }
        Files.move(temp.toPath(), new File(directory, INDEX_FILE).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
