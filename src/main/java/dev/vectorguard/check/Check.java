package dev.vectorguard.check;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.api.event.VectorGuardFlagEvent;
import dev.vectorguard.check.combat.ExplosiveCadenceCheck;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.MovementPacket;
import dev.vectorguard.movement.PredictionResult;
import dev.vectorguard.check.world.BlockPlacement;
import dev.vectorguard.violation.ViolationState;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

public abstract class Check {
    protected final VectorGuardPlugin plugin;
    private final String id;
    private final String displayName;
    private final CheckCategory category;

    private boolean enabled;
    private double bufferThreshold;
    private double bufferDecayPerTick;
    private double vlPerBreach;
    private double vlDecayPerTick;
    private boolean alertOnly;
    private boolean setbacks;
    private boolean punishes;

    protected Check(VectorGuardPlugin plugin, String id, String displayName, CheckCategory category) {
        this.plugin = plugin;
        this.id = id;
        this.displayName = displayName;
        this.category = category;
    }

    public final void reload() {
        String path = getConfigPath();
        this.enabled = plugin.getConfig().getBoolean(path + ".enabled", true);
        this.bufferThreshold = plugin.getConfig().getDouble(path + ".buffer-threshold", 3.0D);
        this.bufferDecayPerTick = plugin.getConfig().getDouble(path + ".buffer-decay-per-tick", 0.05D);
        this.vlPerBreach = plugin.getConfig().getDouble(path + ".vl-per-breach", 1.0D);
        this.vlDecayPerTick = plugin.getConfig().getDouble(path + ".vl-decay-per-tick", 0.002D);
        this.alertOnly = plugin.getConfig().getBoolean(path + ".alert-only", defaultAlertOnly());
        // Teleporting a player back only makes sense for movement; other checks alert and punish.
        this.setbacks = plugin.getConfig().getBoolean(path + ".setback", category == CheckCategory.MOVEMENT);
        this.punishes = plugin.getConfig().getBoolean(path + ".punish", true);

        ConfigurationSection thresholds = plugin.getConfig().getConfigurationSection(path + ".thresholds");
        onReload(thresholds);
    }

    protected abstract void onReload(ConfigurationSection thresholds);

    public void onTick(Player player, PlayerData data, long tick) {
    }

    public void onRotationPacket(Player player, PlayerData data, float yaw, float pitch, long timestampMillis, long tick) {
    }

    public void onAttackPacket(Player player, PlayerData data, int entityId, long timestampMillis, long tick) {
    }

    public void onInventoryClickPacket(Player player, PlayerData data, int slot, int button, int windowId, long timestampMillis, long tick) {
    }

    public void onHeldItemChangePacket(Player player, PlayerData data, int slot, long timestampMillis, long tick) {
    }

    public void onEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
    }

    public void onCrystalAttack(Player player, PlayerData data, UUID crystalId, long tick) {
    }

    public void onBlockDetonation(Player player, PlayerData data, ExplosiveCadenceCheck.Kind source, long tick) {
    }

    /** Alert only: never set back or punished. {@code alert-only} in the check's config overrides this default. */
    public final boolean isAlertOnly() {
        return alertOnly;
    }

    protected boolean defaultAlertOnly() {
        return false;
    }

    /**
     * Whether the check pauses while the server's TPS is low. Checks that measure time with server ticks
     * (Timer, FastBreak, click rates) misjudge a lagging server; checks that judge each packet on its own
     * (movement prediction, packet sanity, placements) do not, and must keep running: a lagging server is
     * exactly when cheaters try their luck.
     */
    public boolean pausesOnLowTps() {
        return true;
    }

    /** Whether reaching the setback VL teleports the player back ({@code setback} in config). */
    public final boolean setsBack() {
        return setbacks;
    }

    /** Whether reaching the punish VL runs the punish commands ({@code punish} in config). */
    public final boolean punishes() {
        return punishes;
    }

    public void onBlockPlace(Player player, PlayerData data, org.bukkit.block.Block block, long timestampMillis, long tick) {
    }

    public void onBowShot(Player player, PlayerData data, int chargeTicks, long timestampMillis, long tick) {
    }

    public void onProjectileHit(Player player, PlayerData data, double distance, long timestampMillis, long tick) {
    }

    /** Every movement-family packet as received, before prediction (raw values for packet sanity checks). */
    public void onMovementPacket(Player player, PlayerData data, MovementPacket packet, long tick) {
    }

    /** Client abilities packet (creative flight toggled). */
    public void onAbilitiesPacket(Player player, PlayerData data, boolean flying, long tick) {
    }

    /** Block digging: action is START_DIGGING, CANCELLED_DIGGING or FINISHED_DIGGING. */
    public void onDiggingPacket(Player player, PlayerData data, String action, int x, int y, int z, long tick) {
    }

    /** A block placement (use item on block): clicked block, face and the cursor position on it. */
    public void onBlockPlacementPacket(Player player, PlayerData data, BlockPlacement placement, long tick) {
    }

    /** Every movement packet of a player the movement engine tracks, with its prediction. */
    public void onMovement(Player player, PlayerData data, PredictionResult result, long tick) {
    }

    public void onPlayerQuit(UUID uniqueId) {
    }

    /**
     * Shared latency gate for ping-sensitive checks: skip when the ping is above the check's
     * cutoff or the connection's round trips are currently unstable.
     */
    protected final boolean isLatencyUnsafe(Player player, PlayerData data, int pingCutoffMs) {
        return player.getPing() > pingCutoffMs || !plugin.isLatencyStable(data);
    }

    protected final void fail(Player player, PlayerData data, double evidence, String details) {
        // Also gated here: a measurement started before an exemption may finish during it.
        if (!enabled || plugin.getExemptionManager().isExempt(player, this)) {
            return;
        }

        // Strictness profiles weigh evidence per player group.
        evidence *= plugin.getStrictness().profile(player).evidenceMultiplier();
        long now = System.currentTimeMillis();
        ViolationState state = plugin.getViolationManager().applyEvidence(
            player.getUniqueId(),
            id,
            evidence,
            bufferThreshold,
            vlPerBreach,
            now
        );

        plugin.getPunishmentPipeline().logFlag(player, this, evidence, state, details);

        plugin.getHistoryManager().record(player, data, id, evidence, state.getViolationLevel(), details);
        plugin.getFlagFeed().add(player, this, state.getViolationLevel(), details);
        Bukkit.getPluginManager().callEvent(new VectorGuardFlagEvent(player, id, displayName,
            category.name().toLowerCase(Locale.ROOT), evidence, state.getViolationLevel(), details, isAlertOnly()));

        plugin.getDebugManager().publishDebug(player, displayName,
            "evidence=" + format(evidence)
                + ", buffer=" + format(state.getBuffer())
                + ", vl=" + format(state.getViolationLevel())
                + ", " + details
        );

        plugin.getPunishmentPipeline().handleFailure(player, data, this, state, now, details);
    }

    private String format(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    public String getConfigPath() {
        return "checks." + category.name().toLowerCase(Locale.ROOT) + "." + id;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public CheckCategory getCategory() {
        return category;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public double getBufferDecayPerTick() {
        return bufferDecayPerTick;
    }

    public double getVlDecayPerTick() {
        return vlDecayPerTick;
    }
}
