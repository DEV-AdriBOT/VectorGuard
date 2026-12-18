package dev.vectorguard.history;

import dev.vectorguard.data.model.PositionSnapshot;
import dev.vectorguard.data.model.RotationSample;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compact text capture of the seconds before a flag, stored with the history entry.
 *
 * Format: {@code r:<age>,<dYaw>,<dPitch>;...|p:<age>,<dx>,<dy>,<dz>,<flags>;...}. Ages are ticks
 * before the flag, positions are relative to the newest one, and flags are {@code g} (on ground)
 * and {@code s} (sprinting). The oldest samples are dropped first when the size cap is reached.
 */
public final class EvidenceSnapshot {
    public static final int MAX_LENGTH = 3000;

    public record Rotation(long age, float deltaYaw, float deltaPitch) {
    }

    public record Position(long age, double dx, double dy, double dz, boolean onGround, boolean sprinting) {
    }

    public record Parsed(List<Rotation> rotations, List<Position> positions) {
    }

    public record Summary(int rotations, double maxYaw, double meanYaw, double maxPitch,
                          int positions, int airTicks, double horizontalPath) {
    }

    private EvidenceSnapshot() {
    }

    public static Summary summarize(Parsed parsed) {
        double maxYaw = 0.0;
        double sumYaw = 0.0;
        double maxPitch = 0.0;
        for (Rotation rotation : parsed.rotations()) {
            maxYaw = Math.max(maxYaw, Math.abs(rotation.deltaYaw()));
            sumYaw += Math.abs(rotation.deltaYaw());
            maxPitch = Math.max(maxPitch, Math.abs(rotation.deltaPitch()));
        }
        double meanYaw = parsed.rotations().isEmpty() ? 0.0 : sumYaw / parsed.rotations().size();

        int airTicks = 0;
        double path = 0.0;
        Position previous = null;
        for (Position position : parsed.positions()) {
            if (!position.onGround()) airTicks++;
            if (previous != null) {
                double dx = position.dx() - previous.dx();
                double dz = position.dz() - previous.dz();
                path += Math.sqrt(dx * dx + dz * dz);
            }
            previous = position;
        }
        return new Summary(parsed.rotations().size(), maxYaw, meanYaw, maxPitch, parsed.positions().size(), airTicks, path);
    }

    public static String capture(List<RotationSample> rotations, List<PositionSnapshot> positions, long tick, int windowTicks) {
        List<String> rotationParts = new ArrayList<>();
        for (RotationSample sample : rotations) {
            long age = tick - sample.tick();
            if (age >= 0 && age <= windowTicks) {
                rotationParts.add(String.format(Locale.ROOT, "%d,%.2f,%.2f", age, sample.deltaYaw(), sample.deltaPitch()));
            }
        }

        List<String> positionParts = new ArrayList<>();
        PositionSnapshot newest = positions.isEmpty() ? null : positions.get(positions.size() - 1);
        for (PositionSnapshot snap : positions) {
            long age = tick - snap.tick();
            if (newest != null && age >= 0 && age <= windowTicks) {
                positionParts.add(String.format(Locale.ROOT, "%d,%.3f,%.3f,%.3f,%s%s", age,
                    snap.x() - newest.x(), snap.y() - newest.y(), snap.z() - newest.z(),
                    snap.onGround() ? "g" : "", snap.sprinting() ? "s" : ""));
            }
        }

        // Drop the oldest samples of the longer list until it fits.
        String text = join(rotationParts, positionParts);
        while (text.length() > MAX_LENGTH && !(rotationParts.isEmpty() && positionParts.isEmpty())) {
            List<String> longer = rotationParts.size() >= positionParts.size() ? rotationParts : positionParts;
            longer.remove(0);
            text = join(rotationParts, positionParts);
        }
        return rotationParts.isEmpty() && positionParts.isEmpty() ? "" : text;
    }

    public static Parsed parse(String text) {
        List<Rotation> rotations = new ArrayList<>();
        List<Position> positions = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return new Parsed(rotations, positions);
        }

        for (String block : text.split("\\|")) {
            if (block.startsWith("r:")) {
                for (String part : items(block)) {
                    String[] f = part.split(",");
                    if (f.length < 3) continue;
                    try {
                        rotations.add(new Rotation(Long.parseLong(f[0]), Float.parseFloat(f[1]), Float.parseFloat(f[2])));
                    } catch (NumberFormatException ignored) {
                        // Skip a damaged sample, keep the rest
                    }
                }
            } else if (block.startsWith("p:")) {
                for (String part : items(block)) {
                    String[] f = part.split(",", -1);
                    if (f.length < 5) continue;
                    try {
                        positions.add(new Position(Long.parseLong(f[0]), Double.parseDouble(f[1]),
                            Double.parseDouble(f[2]), Double.parseDouble(f[3]), f[4].contains("g"), f[4].contains("s")));
                    } catch (NumberFormatException ignored) {
                        // Skip a damaged sample, keep the rest
                    }
                }
            }
        }
        return new Parsed(rotations, positions);
    }

    private static List<String> items(String block) {
        List<String> out = new ArrayList<>();
        for (String part : block.substring(2).split(";")) {
            if (!part.isEmpty()) out.add(part);
        }
        return out;
    }

    private static String join(List<String> rotations, List<String> positions) {
        return "r:" + String.join(";", rotations) + "|p:" + String.join(";", positions);
    }
}
