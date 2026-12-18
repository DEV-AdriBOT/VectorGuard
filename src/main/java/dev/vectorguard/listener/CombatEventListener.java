package dev.vectorguard.listener;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.CheckManager;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.PlayerDataManager;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;

public final class CombatEventListener implements Listener {
    private final VectorGuardPlugin plugin;
    private final PlayerDataManager playerDataManager;
    private final CheckManager checkManager;

    public CombatEventListener(VectorGuardPlugin plugin, PlayerDataManager playerDataManager, CheckManager checkManager) {
        this.plugin = plugin;
        this.playerDataManager = playerDataManager;
        this.checkManager = checkManager;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }

        // Sweep hits are extra victims of one swing and thorns damage is dealt by the wearer;
        // neither is a deliberate attack by this player.
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK || cause == EntityDamageEvent.DamageCause.THORNS) {
            return;
        }

        long tick = plugin.getCurrentTick();
        if (event.getEntity() instanceof EnderCrystal crystal && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            checkManager.handleCrystalAttack(attacker, playerDataManager.getOrCreate(attacker), crystal.getUniqueId(), tick);
        } else if (event.getEntity() instanceof LivingEntity victim) {
            checkManager.handleEntityAttack(attacker, playerDataManager.getOrCreate(attacker), victim, System.currentTimeMillis(), tick);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalPlace(EntityPlaceEvent event) {
        if (event.getEntity() instanceof EnderCrystal crystal && event.getPlayer() != null) {
            playerDataManager.getOrCreate(event.getPlayer()).recordCrystalPlace(crystal.getUniqueId(), plugin.getCurrentTick());
        }
    }

    /**
     * Tracks ALL incoming damage to the player (for aimbot false-positive exclusion)
     * AND the lethal-damage window used by the AutoTotem check.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDamaged(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player player)) {
            return;
        }

        PlayerData data = playerDataManager.getOrCreate(player);
        long now = System.currentTimeMillis();

        // Record any incoming damage for aimbot/rotation false-positive gating
        data.recordDamageTaken(now);

        // Only knockback from a hit is verified by VelocityCheck; a shield-blocked hit moves nobody
        if (event instanceof EntityDamageByEntityEvent && isKnockbackCause(event.getCause()) && !player.isBlocking()) {
            data.getKnockback().recordHit(plugin.getCurrentTick());
        }

        // Lethal-damage window for AutoTotem check
        double combinedHealth = player.getHealth() + player.getAbsorptionAmount();
        if (event.getFinalDamage() + 1.0E-4 >= combinedHealth) {
            data.recordLethalDamageWindow(now);
        }
    }

    private static boolean isKnockbackCause(EntityDamageEvent.DamageCause cause) {
        return cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK
            || cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK
            || cause == EntityDamageEvent.DamageCause.PROJECTILE;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }

        PlayerData data = playerDataManager.getOrCreate(player);
        data.recordTotemPop(System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        PlayerData data = playerDataManager.getOrCreate(player);
        long now = System.currentTimeMillis();
        long tick = plugin.getCurrentTick();

        checkManager.handleBlockPlace(player, data, event.getBlockPlaced(), now, tick);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBowShot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        PlayerData data = playerDataManager.getOrCreate(player);
        long now = System.currentTimeMillis();
        long tick = plugin.getCurrentTick();

        // force is 0.0-1.0 representing charge percentage; full = 1.0 at 20 ticks
        int chargeTicks = Math.max(1, (int) (event.getForce() * 20.0));
        checkManager.handleBowShot(player, data, chargeTicks, now, tick);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        // Only arrows pair with EntityShootBowEvent shots; snowballs, tridents etc. would inflate the hit rate.
        if (!(projectile instanceof AbstractArrow) || projectile instanceof Trident) return;
        if (!(projectile.getShooter() instanceof Player player)) return;
        if (event.getHitEntity() == null) return; // only count entity hits

        PlayerData data = playerDataManager.getOrCreate(player);
        long now = System.currentTimeMillis();
        long tick = plugin.getCurrentTick();

        double distance = player.getLocation().distance(event.getHitEntity().getLocation());
        checkManager.handleProjectileHit(player, data, distance, now, tick);
    }
}
