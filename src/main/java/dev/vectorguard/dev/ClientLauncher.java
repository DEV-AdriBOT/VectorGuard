package dev.vectorguard.dev;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;

public final class ClientLauncher {
    private ClientLauncher() {
    }

    public static void main(String[] args) throws IOException {
        String explicit = System.getenv("VG_CLIENT_CMD");
        if (explicit != null && !explicit.isBlank()) {
            Runtime.getRuntime().exec(explicit);
            System.out.println("Launched client using VG_CLIENT_CMD.");
            return;
        }

        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                // Tries to hand off to Minecraft Launcher URI handler if present.
                Desktop.getDesktop().browse(URI.create("minecraft://"));
                System.out.println("Requested client launch via minecraft:// URI.");
                return;
            } catch (Exception ignored) {
                // Fall through to OS-specific fallback.
            }
        }

        String os = System.getProperty("os.name", "unknown").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            Runtime.getRuntime().exec(new String[] {"open", "-a", "Minecraft Launcher"});
            System.out.println("Requested client launch via macOS app name.");
            return;
        }

        if (os.contains("win")) {
            Runtime.getRuntime().exec(new String[] {"cmd", "/c", "start", "minecraft://"});
            System.out.println("Requested client launch via Windows URI.");
            return;
        }

        if (os.contains("linux")) {
            Runtime.getRuntime().exec(new String[] {"xdg-open", "minecraft://"});
            System.out.println("Requested client launch via Linux URI.");
            return;
        }

        throw new IOException("Unsupported OS for automatic launcher open: " + os);
    }
}
