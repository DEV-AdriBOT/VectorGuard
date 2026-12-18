package dev.vectorguard.packet;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ids for the vanilla ping packets VectorGuard sends.
 *
 * The ids stay inside a negative 16-bit range: ViaVersion turns pings into window-confirmation
 * transactions for clients older than 1.17 and truncates the id to a short on the way, so a wider id
 * would come back different and its pong would never be matched. Vanilla window ids are positive,
 * so negative ones are never confused with a real inventory transaction.
 */
public final class TransactionIds {
    static final int MIN = -30_000;
    static final int MAX = -20_001;
    private static final int SPAN = MAX - MIN + 1;
    private static final AtomicInteger COUNTER = new AtomicInteger();

    private TransactionIds() {
    }

    public static int next() {
        return MIN + Math.floorMod(COUNTER.getAndIncrement(), SPAN);
    }

    public static boolean isOurs(int id) {
        return id >= MIN && id <= MAX;
    }
}
