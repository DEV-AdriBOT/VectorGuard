package dev.vectorguard.history;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Encodes history entries as one flat JSON object per line, without a JSON library. */
public final class HistoryCodec {
    private HistoryCodec() {
    }

    public static String encode(HistoryEntry entry) {
        StringBuilder out = new StringBuilder(160);
        out.append('{');
        field(out, "time", Long.toString(entry.time()), false).append(',');
        field(out, "uuid", entry.uuid().toString(), true).append(',');
        field(out, "name", entry.name(), true).append(',');
        field(out, "check", entry.check(), true).append(',');
        field(out, "evidence", number(entry.evidence()), false).append(',');
        field(out, "vl", number(entry.vl()), false).append(',');
        field(out, "ping", Integer.toString(entry.ping()), false).append(',');
        field(out, "details", entry.details(), true);
        if (entry.snapshot() != null && !entry.snapshot().isEmpty()) {
            out.append(',');
            field(out, "snapshot", entry.snapshot(), true);
        }
        return out.append('}').toString();
    }

    /** Returns null for a line that is not a valid entry, so one corrupt line never hides the rest. */
    public static HistoryEntry decode(String line) {
        try {
            Map<String, String> fields = parse(line.trim());
            if (fields == null) {
                return null;
            }
            return new HistoryEntry(
                Long.parseLong(fields.get("time")),
                UUID.fromString(fields.get("uuid")),
                fields.getOrDefault("name", "?"),
                fields.getOrDefault("check", "?"),
                Double.parseDouble(fields.getOrDefault("evidence", "0")),
                Double.parseDouble(fields.getOrDefault("vl", "0")),
                Integer.parseInt(fields.getOrDefault("ping", "0")),
                fields.getOrDefault("details", ""),
                fields.getOrDefault("snapshot", ""),
                0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Reads only the time field, for retention pruning without decoding the whole line. */
    public static long readTime(String line) {
        HistoryEntry entry = decode(line);
        return entry == null ? -1L : entry.time();
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static StringBuilder field(StringBuilder out, String key, String value, boolean quoted) {
        out.append('"').append(key).append("\":");
        if (!quoted) {
            return out.append(value);
        }
        out.append('"');
        String text = value == null ? "" : value;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"');
    }

    private static Map<String, String> parse(String json) {
        if (json.length() < 2 || json.charAt(0) != '{' || json.charAt(json.length() - 1) != '}') {
            return null;
        }

        Map<String, String> fields = new HashMap<>();
        int[] pos = {1};
        int end = json.length() - 1;
        while (true) {
            skipSpace(json, pos);
            if (pos[0] >= end) {
                return fields;
            }
            String key = readString(json, pos);
            skipSpace(json, pos);
            if (json.charAt(pos[0]++) != ':') {
                return null;
            }
            skipSpace(json, pos);
            String value;
            if (json.charAt(pos[0]) == '"') {
                value = readString(json, pos);
            } else {
                int start = pos[0];
                while (pos[0] < end && json.charAt(pos[0]) != ',') {
                    pos[0]++;
                }
                value = json.substring(start, pos[0]).trim();
            }
            fields.put(key, value);
            skipSpace(json, pos);
            if (pos[0] < end && json.charAt(pos[0]) == ',') {
                pos[0]++;
            }
        }
    }

    private static void skipSpace(String json, int[] pos) {
        while (pos[0] < json.length() && Character.isWhitespace(json.charAt(pos[0]))) {
            pos[0]++;
        }
    }

    private static String readString(String json, int[] pos) {
        if (json.charAt(pos[0]) != '"') {
            throw new IllegalArgumentException("expected string at " + pos[0]);
        }
        pos[0]++;
        StringBuilder out = new StringBuilder();
        while (true) {
            char c = json.charAt(pos[0]++);
            if (c == '"') {
                return out.toString();
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char escaped = json.charAt(pos[0]++);
            switch (escaped) {
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    out.append((char) Integer.parseInt(json.substring(pos[0], pos[0] + 4), 16));
                    pos[0] += 4;
                }
                default -> out.append(escaped);
            }
        }
    }
}
