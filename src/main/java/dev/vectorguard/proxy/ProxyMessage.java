package dev.vectorguard.proxy;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

/**
 * The message the proxy companion sends to a backend: the player's real protocol version, which the
 * backend cannot see when ViaVersion/ViaBackwards translate on the proxy.
 *
 * Signed with HMAC-SHA256 and a secret shared between proxy and backends, so a client cannot forge
 * one (for example claiming an old version to get its movement exempted) even where the proxy
 * companion is missing. Platform-neutral: used by the Bukkit plugin and both proxy companions.
 */
public record ProxyMessage(UUID player, int protocol, long timestampMillis) {
    public static final String CHANNEL = "vectorguard:proxy";
    private static final int FORMAT = 1;
    private static final int MAC_LENGTH = 32;
    /** Messages older than this are rejected. */
    public static final long MAX_AGE_MILLIS = 60_000L;

    public byte[] encode(String secret) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(FORMAT);
            out.writeLong(player.getMostSignificantBits());
            out.writeLong(player.getLeastSignificantBits());
            out.writeInt(protocol);
            out.writeLong(timestampMillis);
            byte[] body = bytes.toByteArray();
            out.write(mac(secret, body));
            return bytes.toByteArray();
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Could not encode proxy message", e);
        }
    }

    /** Null when the message is malformed, badly signed or stale. */
    public static ProxyMessage decode(byte[] data, String secret, long nowMillis) {
        if (secret == null || secret.isEmpty() || data.length != 1 + 8 + 8 + 4 + 8 + MAC_LENGTH) {
            return null;
        }
        try {
            int bodyLength = data.length - MAC_LENGTH;
            byte[] body = java.util.Arrays.copyOf(data, bodyLength);
            byte[] signature = java.util.Arrays.copyOfRange(data, bodyLength, data.length);
            if (!MessageDigest.isEqual(signature, mac(secret, body))) {
                return null;
            }
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            if (in.readByte() != FORMAT) {
                return null;
            }
            UUID player = new UUID(in.readLong(), in.readLong());
            int protocol = in.readInt();
            long timestamp = in.readLong();
            if (Math.abs(nowMillis - timestamp) > MAX_AGE_MILLIS) {
                return null;
            }
            return new ProxyMessage(player, protocol, timestamp);
        } catch (IOException | GeneralSecurityException e) {
            return null;
        }
    }

    private static byte[] mac(String secret, byte[] body) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(body);
    }

    /** A random secret for first-time setup. */
    public static String generateSecret() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * The client's real protocol from ViaVersion on the proxy, looked up reflectively so the companion
     * works with or without it. Returns -1 when ViaVersion is absent or does not know the player.
     */
    public static int viaProtocol(UUID player) {
        try {
            Class<?> via = Class.forName("com.viaversion.viaversion.api.Via");
            Object api = via.getMethod("getAPI").invoke(null);
            try {
                // ViaVersion 5: ProtocolVersion getPlayerProtocolVersion(UUID)
                Object version = api.getClass().getMethod("getPlayerProtocolVersion", UUID.class).invoke(api, player);
                Object protocol = version.getClass().getMethod("getVersion").invoke(version);
                return protocol instanceof Integer number ? number : -1;
            } catch (NoSuchMethodException older) {
                // ViaVersion 4: int getPlayerVersion(UUID)
                Object version = api.getClass().getMethod("getPlayerVersion", UUID.class).invoke(api, player);
                return version instanceof Integer protocol ? protocol : -1;
            }
        } catch (Throwable absent) {
            return -1;
        }
    }
}
