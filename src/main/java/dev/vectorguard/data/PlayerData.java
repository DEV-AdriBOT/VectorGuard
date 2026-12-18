package dev.vectorguard.data;

import dev.vectorguard.data.model.AttackSample;
import dev.vectorguard.data.model.InventoryClickSample;
import dev.vectorguard.data.model.PositionSnapshot;
import dev.vectorguard.data.model.RotationSample;
import dev.vectorguard.util.AngleUtil;
import org.bukkit.Location;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

public final class PlayerData {
    private static final int MAX_ALIGNMENT_ERRORS = 128;
    private static final int MAX_POSITION_HISTORY = 60; // ~3 seconds of snapshots

    private final UUID uniqueId;
    private final int maxRotationHistory;
    private final int maxAttackHistory;
    private final int maxInventoryClickHistory;

    private final Deque<RotationSample> rotationSamples = new ArrayDeque<>();
    private final Deque<AttackSample> attackSamples = new ArrayDeque<>();
    private final Deque<InventoryClickSample> inventoryClickSamples = new ArrayDeque<>();
    private final Deque<Long> targetSwitchTicks = new ArrayDeque<>();
    private final Deque<Double> alignmentErrors = new ArrayDeque<>();
    private final Deque<PositionSnapshot> positionHistory = new ArrayDeque<>();

    private int lastAttackEntityId = Integer.MIN_VALUE;
    private long lastAttackTick = -1L;
    private volatile Location setbackLocation;
    private int totemPops;
    private long lastTotemPopMillis;
    private long lastLethalDamageMillis;
    private long firstSeenTick = -1L;
    private long lastDamageTakenMillis;
    private int totalAttacks;
    private long lastFlaggedMillis;

    // ---- Velocity (Anti-KB) tracking ----
    private final KnockbackTracker knockback = new KnockbackTracker();
    private final LatencyTracker latency = new LatencyTracker();

    // ---- Criticals tracking (windowed) ----
    private final Deque<Boolean> hitCritWindow = new ArrayDeque<>();
    private static final int MAX_HIT_WINDOW = 40;
    private final Deque<Long> preAttackPositionPacketTicks = new ArrayDeque<>();

    // ---- AutoClicker tracking ----
    private final Deque<Long> clickTimestamps = new ArrayDeque<>();
    private static final int MAX_CLICK_HISTORY = 60;

    // ---- KillAura multi-target tracking ----
    private final Deque<long[]> attacksPerTick = new ArrayDeque<>(); // [tick, entityId]
    private static final int MAX_ATTACKS_PER_TICK_HISTORY = 40;

    // ---- Sprint tracking ----
    private boolean lastSprintState;
    private long lastSprintToggleTick = -1L;
    private int sprintToggleAroundAttack;
    private long lastSprintToggleAroundAttackTick = -1L;

    // ---- Timer (packet balance) tracking ----
    private final TimerBalance timerBalance = new TimerBalance();

    // ---- Mace PvP tracking ----
    // MaceNoFallCheck: track Mace fall-bonus attacks vs fall damage received
    private long lastMaceFallAttackTick = -1L;
    private double lastMaceFallDistance;
    private int maceFallAttackCount;
    private int maceFallNoDamageCount;

    // MaceSwapCheck: track held-item slot changes near Mace attacks
    private long lastHeldItemChangeTick = -1L;
    private int lastHeldItemSlot = -1;
    private int previousHeldItemSlot = -1;
    private int maceAttacksWhileFalling;
    private long lastMaceAttackWhileFallingTick = -1L;
    private int macePreSwapPatterns;
    private int macePostSwapPatterns;

    public PlayerData(UUID uniqueId, int maxRotationHistory, int maxAttackHistory, int maxInventoryClickHistory) {
        this.uniqueId = uniqueId;
        this.maxRotationHistory = maxRotationHistory;
        this.maxAttackHistory = maxAttackHistory;
        this.maxInventoryClickHistory = maxInventoryClickHistory;
    }

    public UUID getUniqueId() {
        return uniqueId;
    }

    public synchronized void recordRotation(float yaw, float pitch, long timestampMillis, long tick) {
        RotationSample previous = rotationSamples.peekLast();

        float deltaYaw = 0.0F;
        float deltaPitch = 0.0F;
        float yawAcceleration = 0.0F;
        float pitchAcceleration = 0.0F;

        if (previous != null) {
            deltaYaw = (float) AngleUtil.wrapDegrees(yaw - previous.yaw());
            deltaPitch = (float) AngleUtil.wrapDegrees(pitch - previous.pitch());
            yawAcceleration = deltaYaw - previous.deltaYaw();
            pitchAcceleration = deltaPitch - previous.deltaPitch();
        }

        rotationSamples.addLast(new RotationSample(timestampMillis, tick, yaw, pitch, deltaYaw, deltaPitch, yawAcceleration, pitchAcceleration));
        while (rotationSamples.size() > maxRotationHistory) {
            rotationSamples.removeFirst();
        }
    }

    public synchronized List<RotationSample> getRecentRotations(long currentTick, int windowTicks) {
        List<RotationSample> out = new ArrayList<>();
        for (RotationSample sample : rotationSamples) {
            if (currentTick - sample.tick() <= windowTicks) {
                out.add(sample);
            }
        }
        return out;
    }

    public synchronized RotationSample getLatestRotation() {
        return rotationSamples.peekLast();
    }

    public synchronized void recordAttack(int entityId, long timestampMillis, long tick, boolean fromPacket) {
        if (lastAttackEntityId != Integer.MIN_VALUE && entityId != lastAttackEntityId && tick - lastAttackTick <= 20L) {
            targetSwitchTicks.addLast(tick);
        }

        lastAttackEntityId = entityId;
        lastAttackTick = tick;

        attackSamples.addLast(new AttackSample(timestampMillis, tick, entityId, fromPacket));
        while (attackSamples.size() > maxAttackHistory) {
            attackSamples.removeFirst();
        }
    }

    public synchronized void recordInventoryClick(int slot, int button, int windowId, long timestampMillis, long tick) {
        inventoryClickSamples.addLast(new InventoryClickSample(timestampMillis, tick, slot, button, windowId));
        while (inventoryClickSamples.size() > maxInventoryClickHistory) {
            inventoryClickSamples.removeFirst();
        }
    }

    public synchronized int getRapidTargetSwitchCount(long currentTick, int windowTicks) {
        while (!targetSwitchTicks.isEmpty() && currentTick - targetSwitchTicks.peekFirst() > windowTicks) {
            targetSwitchTicks.removeFirst();
        }
        return targetSwitchTicks.size();
    }

    public synchronized double getCps(long currentTimeMillis, long windowMillis) {
        int count = 0;
        for (AttackSample sample : attackSamples) {
            if (currentTimeMillis - sample.timestampMillis() <= windowMillis) {
                count++;
            }
        }
        return count / Math.max(0.001D, windowMillis / 1000.0D);
    }

    public synchronized void addAlignmentError(double error) {
        alignmentErrors.addLast(error);
        while (alignmentErrors.size() > MAX_ALIGNMENT_ERRORS) {
            alignmentErrors.removeFirst();
        }
    }

    public synchronized List<Double> getRecentAlignmentErrors(int sampleSize) {
        List<Double> values = new ArrayList<>(alignmentErrors);
        if (values.size() <= sampleSize) {
            return values;
        }
        return values.subList(values.size() - sampleSize, values.size());
    }

    public synchronized int countInventoryClicksSince(long sinceMillis) {
        int count = 0;
        for (InventoryClickSample sample : inventoryClickSamples) {
            if (sample.timestampMillis() >= sinceMillis) {
                count++;
            }
        }
        return count;
    }

    public synchronized void recordTotemPop(long timestampMillis) {
        totemPops++;
        lastTotemPopMillis = timestampMillis;
    }

    public synchronized int getTotemPops() {
        return totemPops;
    }

    public synchronized long getLastTotemPopMillis() {
        return lastTotemPopMillis;
    }

    public synchronized void recordLethalDamageWindow(long timestampMillis) {
        lastLethalDamageMillis = timestampMillis;
    }

    public synchronized long getLastLethalDamageMillis() {
        return lastLethalDamageMillis;
    }

    public void setSetbackLocation(Location setbackLocation) {
        this.setbackLocation = setbackLocation == null ? null : setbackLocation.clone();
    }

    public Location getSetbackLocation() {
        return setbackLocation == null ? null : setbackLocation.clone();
    }

    // ---- Position history for interpolation ----

    public synchronized void recordPosition(long tick, long timestampMillis, double x, double y, double z,
                                             float yaw, float pitch, boolean onGround, boolean sprinting) {
        positionHistory.addLast(new PositionSnapshot(tick, timestampMillis, x, y, z, yaw, pitch, onGround, sprinting));
        while (positionHistory.size() > MAX_POSITION_HISTORY) {
            positionHistory.removeFirst();
        }
    }

    /**
     * Find the position snapshot closest to the given tick, rewound by latency
     * ticks to compensate for network delay.
     */
    public synchronized PositionSnapshot getInterpolatedPosition(long targetTick) {
        PositionSnapshot best = null;
        long bestDiff = Long.MAX_VALUE;
        for (PositionSnapshot snap : positionHistory) {
            long diff = Math.abs(snap.tick() - targetTick);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = snap;
            }
        }
        return best;
    }

    public synchronized List<PositionSnapshot> getPositionHistory() {
        return new ArrayList<>(positionHistory);
    }

    // ---- Session tracking ----

    public void initSession(long tick) {
        if (firstSeenTick < 0) {
            firstSeenTick = tick;
        }
    }

    public long getFirstSeenTick() {
        return firstSeenTick;
    }

    public long getSessionTicks(long currentTick) {
        return firstSeenTick < 0 ? 0 : currentTick - firstSeenTick;
    }

    public synchronized void recordDamageTaken(long timestampMillis) {
        lastDamageTakenMillis = timestampMillis;
    }

    public synchronized long getLastDamageTakenMillis() {
        return lastDamageTakenMillis;
    }

    public synchronized void incrementTotalAttacks() {
        totalAttacks++;
    }

    public synchronized int getTotalAttacks() {
        return totalAttacks;
    }

    public synchronized void setLastFlaggedMillis(long millis) {
        lastFlaggedMillis = millis;
    }

    public synchronized long getLastFlaggedMillis() {
        return lastFlaggedMillis;
    }

    // ---- GCD sensitivity detection ----

    /**
     * Computes the approximate GCD of recent yaw deltas to detect
     * client sensitivity quantization (non-human rotation patterns).
     */
    public synchronized double computeRotationGcd(int sampleCount) {
        List<Float> deltas = new ArrayList<>();
        for (RotationSample sample : rotationSamples) {
            float d = Math.abs(sample.deltaYaw());
            if (d > 0.03F && d < 180.0F) {
                deltas.add(d);
            }
        }
        if (deltas.size() < sampleCount) {
            return -1.0;
        }
        // Use last N samples
        List<Float> recent = deltas.subList(Math.max(0, deltas.size() - sampleCount), deltas.size());

        double gcd = recent.get(0);
        for (int i = 1; i < recent.size(); i++) {
            gcd = gcd(gcd, recent.get(i));
            if (gcd < 0.001) return 0.0;
        }
        return gcd;
    }

    private static double gcd(double a, double b) {
        for (int i = 0; i < 50; i++) {
            if (Math.abs(b) < 0.001) return a;
            double temp = b;
            b = a % b;
            a = temp;
        }
        return a;
    }

    // ---- Velocity (Anti-KB) tracking ----

    public KnockbackTracker getKnockback() {
        return knockback;
    }

    public LatencyTracker getLatency() {
        return latency;
    }

    // ---- Criticals tracking (windowed) ----

    public synchronized void recordCriticalHit() {
        hitCritWindow.addLast(true);
        while (hitCritWindow.size() > MAX_HIT_WINDOW) hitCritWindow.removeFirst();
    }

    public synchronized void recordNormalHit() {
        hitCritWindow.addLast(false);
        while (hitCritWindow.size() > MAX_HIT_WINDOW) hitCritWindow.removeFirst();
    }

    public synchronized int getCriticalHits() {
        int c = 0;
        for (Boolean b : hitCritWindow) if (b) c++;
        return c;
    }

    public synchronized int getNormalHits() {
        int c = 0;
        for (Boolean b : hitCritWindow) if (!b) c++;
        return c;
    }

    public synchronized int getTotalHits() { return hitCritWindow.size(); }

    public synchronized double getCriticalRate() {
        int total = hitCritWindow.size();
        if (total == 0) return 0.0;
        int crits = 0;
        for (Boolean b : hitCritWindow) if (b) crits++;
        return (double) crits / total;
    }

    public synchronized void recordPreAttackPositionPacket(long tick) {
        preAttackPositionPacketTicks.addLast(tick);
        while (preAttackPositionPacketTicks.size() > 20) {
            preAttackPositionPacketTicks.removeFirst();
        }
    }

    public synchronized int countPreAttackPositionPackets(long attackTick, int windowTicks) {
        int count = 0;
        for (Long t : preAttackPositionPacketTicks) {
            if (attackTick - t >= 0 && attackTick - t <= windowTicks) {
                count++;
            }
        }
        return count;
    }

    // ---- AutoClicker tracking ----

    public synchronized void recordClick(long timestampMillis) {
        clickTimestamps.addLast(timestampMillis);
        while (clickTimestamps.size() > MAX_CLICK_HISTORY) {
            clickTimestamps.removeFirst();
        }
    }

    /**
     * Computes the standard deviation of click intervals (ms) from the last N clicks.
     * Low stddev = robotic clicking pattern.
     */
    public synchronized double getClickIntervalStdDev(int minSamples) {
        if (clickTimestamps.size() < minSamples + 1) return -1.0;

        List<Long> times = new ArrayList<>(clickTimestamps);
        int start = Math.max(0, times.size() - minSamples - 1);
        List<Long> intervals = new ArrayList<>();
        for (int i = start + 1; i < times.size(); i++) {
            intervals.add(times.get(i) - times.get(i - 1));
        }

        if (intervals.isEmpty()) return -1.0;

        double mean = intervals.stream().mapToLong(Long::longValue).average().orElse(0);
        double variance = 0;
        for (long interval : intervals) {
            variance += (interval - mean) * (interval - mean);
        }
        variance /= intervals.size();
        return Math.sqrt(variance);
    }

    /**
     * Returns mean click interval in ms from the last N clicks.
     */
    public synchronized double getClickIntervalMean(int minSamples) {
        if (clickTimestamps.size() < minSamples + 1) return -1.0;

        List<Long> times = new ArrayList<>(clickTimestamps);
        int start = Math.max(0, times.size() - minSamples - 1);
        long sum = 0;
        int count = 0;
        for (int i = start + 1; i < times.size(); i++) {
            sum += times.get(i) - times.get(i - 1);
            count++;
        }
        return count == 0 ? -1.0 : (double) sum / count;
    }

    // ---- KillAura multi-target per tick ----

    public synchronized void recordAttackEntityThisTick(long tick, int entityId) {
        attacksPerTick.addLast(new long[]{tick, entityId});
        while (attacksPerTick.size() > MAX_ATTACKS_PER_TICK_HISTORY) {
            attacksPerTick.removeFirst();
        }
    }

    /**
     * Returns the number of distinct entities attacked in the specified tick.
     */
    public synchronized int getDistinctEntitiesAttackedInTick(long tick) {
        java.util.Set<Long> entities = new java.util.HashSet<>();
        for (long[] entry : attacksPerTick) {
            if (entry[0] == tick) {
                entities.add(entry[1]);
            }
        }
        return entities.size();
    }

    /**
     * Counts ticks with multi-entity attacks in recent window.
     */
    public synchronized int countMultiEntityAttackTicks(long currentTick, int windowTicks) {
        java.util.Map<Long, java.util.Set<Long>> tickEntities = new java.util.HashMap<>();
        for (long[] entry : attacksPerTick) {
            if (currentTick - entry[0] <= windowTicks) {
                tickEntities.computeIfAbsent(entry[0], k -> new java.util.HashSet<>()).add(entry[1]);
            }
        }
        int count = 0;
        for (java.util.Set<Long> entities : tickEntities.values()) {
            if (entities.size() > 1) count++;
        }
        return count;
    }

    // ---- Sprint tracking ----

    public synchronized void recordSprintState(boolean sprinting, long tick) {
        if (sprinting != lastSprintState) {
            lastSprintToggleTick = tick;
        }
        lastSprintState = sprinting;
    }

    public synchronized boolean getLastSprintState() { return lastSprintState; }
    public synchronized long getLastSprintToggleTick() { return lastSprintToggleTick; }

    public synchronized void incrementSprintToggleAroundAttack() {
        sprintToggleAroundAttack++;
        lastSprintToggleAroundAttackTick = System.currentTimeMillis();
    }
    public synchronized void resetSprintToggleAroundAttack() { sprintToggleAroundAttack = 0; }
    public synchronized int getSprintToggleAroundAttack() { return sprintToggleAroundAttack; }
    public synchronized long getLastSprintToggleAroundAttackTick() { return lastSprintToggleAroundAttackTick; }

    // ---- Timer (packet balance) tracking ----

    public synchronized void recordPositionPacket(long timestampMillis, TimerBalance.Settings settings) {
        timerBalance.onPacket(timestampMillis, settings);
    }

    public TimerBalance getTimerBalance() {
        return timerBalance;
    }

    /** Teleports, world and gamemode changes, respawns and lag spikes break movement continuity. */
    public synchronized void resetMovementTracking() {
        timerBalance.reset();
        knockback.reset();
    }

    // ---- Mace PvP tracking ----

    // -- MaceNoFallCheck methods --

    public synchronized void recordMaceFallAttack(long tick, double fallDistance) {
        this.lastMaceFallAttackTick = tick;
        this.lastMaceFallDistance = fallDistance;
        this.maceFallAttackCount++;
    }

    public synchronized long getLastMaceFallAttackTick() { return lastMaceFallAttackTick; }
    public synchronized double getLastMaceFallDistance() { return lastMaceFallDistance; }
    public synchronized int getMaceFallAttackCount() { return maceFallAttackCount; }

    public synchronized void recordMaceFallNoDamage() {
        this.maceFallNoDamageCount++;
    }

    public synchronized int getMaceFallNoDamageCount() { return maceFallNoDamageCount; }

    // -- MaceSwapCheck methods --

    public synchronized void recordHeldItemChange(int newSlot, long tick) {
        this.lastHeldItemChangeTick = tick;
        this.previousHeldItemSlot = this.lastHeldItemSlot;
        this.lastHeldItemSlot = newSlot;
    }

    public synchronized long getLastHeldItemChangeTick() { return lastHeldItemChangeTick; }
    public synchronized int getLastHeldItemSlot() { return lastHeldItemSlot; }
    public synchronized int getPreviousHeldItemSlot() { return previousHeldItemSlot; }

    public synchronized void recordMaceAttackWhileFalling(long tick) {
        this.maceAttacksWhileFalling++;
        this.lastMaceAttackWhileFallingTick = tick;
    }

    public synchronized int getMaceAttacksWhileFalling() { return maceAttacksWhileFalling; }
    public synchronized long getLastMaceAttackWhileFallingTick() { return lastMaceAttackWhileFallingTick; }

    public synchronized void clearLastMaceAttackWhileFallingTick() {
        this.lastMaceAttackWhileFallingTick = -1L;
    }

    public synchronized void recordMacePreSwapPattern() { this.macePreSwapPatterns++; }
    public synchronized int getMacePreSwapPatterns() { return macePreSwapPatterns; }

    public synchronized void recordMacePostSwapPattern() { this.macePostSwapPatterns++; }
    public synchronized int getMacePostSwapPatterns() { return macePostSwapPatterns; }

    // ---- Crystal Aura tracking ----
    private record CrystalAttack(long tick, long placeToAttackTicks) {}
    public record CrystalWindow(int attacks, int rapidOwnBreaks) {}

    private static final int MAX_CRYSTAL_EVENTS = 256;
    private final LinkedHashMap<UUID, Long> crystalPlacements = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, CrystalAttack> crystalAttacks = new LinkedHashMap<>();

    public synchronized void recordCrystalPlace(UUID crystalId, long tick) {
        crystalPlacements.put(crystalId, tick);
        if (crystalPlacements.size() > MAX_CRYSTAL_EVENTS) crystalPlacements.pollFirstEntry();
    }

    public synchronized boolean recordCrystalAttack(UUID crystalId, long tick) {
        if (crystalAttacks.containsKey(crystalId)) return false;
        Long placementTick = crystalPlacements.remove(crystalId);
        crystalAttacks.put(crystalId, new CrystalAttack(tick, placementTick == null ? -1 : tick - placementTick));
        if (crystalAttacks.size() > MAX_CRYSTAL_EVENTS) crystalAttacks.pollFirstEntry();
        return true;
    }

    public synchronized CrystalWindow getCrystalWindow(long tick, int windowTicks, int maxGapTicks) {
        int attacks = 0;
        int rapid = 0;
        for (CrystalAttack attack : crystalAttacks.values()) {
            long age = tick - attack.tick();
            if (age < 0 || age >= windowTicks) continue;
            attacks++;
            if (attack.placeToAttackTicks() >= 0 && attack.placeToAttackTicks() <= maxGapTicks) rapid++;
        }
        return new CrystalWindow(attacks, rapid);
    }

    // ---- Bow Manipulation tracking ----
    private final Deque<long[]> bowShotEvents = new ArrayDeque<>(); // [tick, chargeTicks]
    private static final int MAX_BOW_SHOTS = 40;
    private int bowShotsTotal;
    private int bowShotsHit;

    public synchronized void recordBowShot(int chargeTicks, long tick) {
        bowShotEvents.addLast(new long[]{tick, chargeTicks});
        while (bowShotEvents.size() > MAX_BOW_SHOTS) bowShotEvents.removeFirst();
        bowShotsTotal++;
    }

    public synchronized void recordBowHit() { bowShotsHit++; }
    public synchronized int getBowShotsTotal() { return bowShotsTotal; }
    public synchronized int getBowShotsHit() { return bowShotsHit; }

    public synchronized double getBowHitRate() {
        return bowShotsTotal == 0 ? 0.0 : (double) bowShotsHit / bowShotsTotal;
    }

    /** Returns the stddev of charge times (ticks) for recent bow shots. */
    public synchronized double getBowChargeStdDev(int minSamples) {
        if (bowShotEvents.size() < minSamples) return -1.0;
        List<Long> charges = new ArrayList<>();
        for (long[] e : bowShotEvents) charges.add(e[1]);
        int start = Math.max(0, charges.size() - minSamples);
        List<Long> recent = charges.subList(start, charges.size());
        double mean = recent.stream().mapToLong(Long::longValue).average().orElse(0);
        double variance = 0;
        for (long c : recent) variance += (c - mean) * (c - mean);
        variance /= recent.size();
        return Math.sqrt(variance);
    }

    /** Returns the mean charge time (ticks) for recent bow shots. */
    public synchronized double getBowChargeMean(int minSamples) {
        if (bowShotEvents.size() < minSamples) return -1.0;
        List<Long> charges = new ArrayList<>();
        for (long[] e : bowShotEvents) charges.add(e[1]);
        int start = Math.max(0, charges.size() - minSamples);
        List<Long> recent = charges.subList(start, charges.size());
        return recent.stream().mapToLong(Long::longValue).average().orElse(-1.0);
    }

    public synchronized int getBowShotsInWindow(long currentTick, int windowTicks) {
        int count = 0;
        for (long[] e : bowShotEvents) {
            if (currentTick - e[0] <= windowTicks) count++;
        }
        return count;
    }

    // ---- Inventory Manipulation tracking ----
    private int inventoryClickBurstCount;
    private long inventoryBurstStartMillis;
    private final Deque<Long> inventoryClickTimestamps = new ArrayDeque<>();
    private static final int MAX_INV_CLICK_TIMESTAMPS = 120;

    public synchronized void recordInventoryClickTimestamp(long timestampMillis) {
        inventoryClickTimestamps.addLast(timestampMillis);
        while (inventoryClickTimestamps.size() > MAX_INV_CLICK_TIMESTAMPS) inventoryClickTimestamps.removeFirst();
    }

    /** Returns inventory clicks per second over a time window. */
    public synchronized double getInventoryClickRate(long currentMillis, long windowMillis) {
        int count = 0;
        for (Long t : inventoryClickTimestamps) {
            if (currentMillis - t <= windowMillis) count++;
        }
        return count / Math.max(0.001, windowMillis / 1000.0);
    }

    /** Detect sequential slot iteration (chest stealer pattern). */
    public synchronized int getSequentialSlotRuns(long sinceMillis) {
        List<InventoryClickSample> recent = new ArrayList<>();
        for (InventoryClickSample s : inventoryClickSamples) {
            if (s.timestampMillis() >= sinceMillis) recent.add(s);
        }
        if (recent.size() < 3) return 0;
        int runs = 0;
        int seqLen = 1;
        for (int i = 1; i < recent.size(); i++) {
            int prevSlot = recent.get(i - 1).slot();
            int currSlot = recent.get(i).slot();
            if (currSlot == prevSlot + 1) {
                seqLen++;
                if (seqLen >= 3) runs++;
            } else {
                seqLen = 1;
            }
        }
        return runs;
    }

    // ---- Auto-Weapon (generalized swap-attack) tracking ----
    private final Deque<long[]> heldItemChanges = new ArrayDeque<>(); // [tick, fromSlot, toSlot]
    private static final int MAX_HELD_ITEM_CHANGES = 60;
    private int preAttackSwapCount;
    private int swapBackCount;
    private long lastSwapBackAttackTick = -1L;
    private int totalAttacksForSwap;

    public synchronized void recordHeldItemChangeDetailed(int fromSlot, int toSlot, long tick) {
        heldItemChanges.addLast(new long[]{tick, fromSlot, toSlot});
        while (heldItemChanges.size() > MAX_HELD_ITEM_CHANGES) heldItemChanges.removeFirst();
    }

    /** Count how many slot changes occurred within windowTicks before the given tick. */
    public synchronized int getSlotChangesBeforeAttack(long attackTick, int windowTicks) {
        int count = 0;
        for (long[] e : heldItemChanges) {
            long diff = attackTick - e[0];
            if (diff >= 0 && diff <= windowTicks) count++;
        }
        return count;
    }

    /** Detect A→B→A swap-back pattern within windowTicks. */
    public synchronized boolean hasSwapBackPattern(long attackTick, int preWindowTicks, int postWindowTicks) {
        // Find slot changes just before and after attack
        long[] preSample = null;
        long[] postSample = null;
        for (long[] e : heldItemChanges) {
            long diff = attackTick - e[0];
            if (diff >= 0 && diff <= preWindowTicks) preSample = e;
            long postDiff = e[0] - attackTick;
            if (postDiff >= 0 && postDiff <= postWindowTicks) {
                if (postSample == null) postSample = e;
            }
        }
        if (preSample == null || postSample == null) return false;
        // A→B (pre) then B→A (post) → preSample[1]==postSample[2] (back to original)
        return preSample[1] == postSample[2];
    }

    /** True if a slot change within windowTicks before attackTick moved away from fromSlot. */
    public synchronized boolean hasSwapAwayFromSlot(long attackTick, int windowTicks, int fromSlot) {
        for (long[] e : heldItemChanges) {
            long diff = attackTick - e[0];
            if (diff >= 0 && diff <= windowTicks && e[1] == fromSlot) return true;
        }
        return false;
    }

    /** Counts a swap-back at most once per attack. */
    public synchronized void recordSwapBack(long attackTick) {
        if (attackTick == lastSwapBackAttackTick) return;
        lastSwapBackAttackTick = attackTick;
        swapBackCount++;
    }

    public synchronized void incrementPreAttackSwapCount() { preAttackSwapCount++; }
    public synchronized void incrementSwapBackCount() { swapBackCount++; }
    public synchronized void incrementTotalAttacksForSwap() { totalAttacksForSwap++; }
    public synchronized int getPreAttackSwapCount() { return preAttackSwapCount; }
    public synchronized int getSwapBackCount() { return swapBackCount; }
    public synchronized int getTotalAttacksForSwap() { return totalAttacksForSwap; }

    // ---- Auto-Armor tracking ----
    private final Deque<Long> armorClickTimestamps = new ArrayDeque<>();
    private static final int MAX_ARMOR_CLICKS = 40;
    private int armorAntiBreakPatterns;

    public synchronized void recordArmorClick(long timestampMillis) {
        armorClickTimestamps.addLast(timestampMillis);
        while (armorClickTimestamps.size() > MAX_ARMOR_CLICKS) armorClickTimestamps.removeFirst();
    }

    public synchronized int getArmorClicksInWindow(long currentMillis, long windowMillis) {
        int count = 0;
        for (Long t : armorClickTimestamps) {
            if (currentMillis - t <= windowMillis) count++;
        }
        return count;
    }

    public synchronized void recordArmorAntiBreakPattern() { armorAntiBreakPatterns++; }
    public synchronized int getArmorAntiBreakPatterns() { return armorAntiBreakPatterns; }

    // ---- Last attack tick accessor (for cross-check use) ----
    public synchronized long getLastAttackTick() { return lastAttackTick; }
    public synchronized int getLastAttackEntityId() { return lastAttackEntityId; }
}
