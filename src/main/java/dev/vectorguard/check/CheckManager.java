package dev.vectorguard.check;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.combat.AimbotCheckV1;
import dev.vectorguard.check.combat.AutoClickerCheck;
import dev.vectorguard.check.combat.AutoTotemCheck;
import dev.vectorguard.check.combat.CriticalsCheck;
import dev.vectorguard.check.combat.KillAuraCheck;
import dev.vectorguard.check.combat.MaceNoFallCheck;
import dev.vectorguard.check.combat.MaceSpoofCheck;
import dev.vectorguard.check.combat.MaceSwapCheck;
import dev.vectorguard.check.combat.ReachCheck;
import dev.vectorguard.check.combat.SprintCheck;
import dev.vectorguard.check.combat.TimerCheck;
import dev.vectorguard.check.combat.TriggerBotCheck;
import dev.vectorguard.check.combat.VelocityCheck;
import dev.vectorguard.check.combat.AutoArmorCheck;
import dev.vectorguard.check.combat.AutoWeaponCheck;
import dev.vectorguard.check.combat.BowManipulationCheck;
import dev.vectorguard.check.combat.CrystalAuraCheck;
import dev.vectorguard.check.combat.ExplosiveCadenceCheck;
import dev.vectorguard.check.combat.HitboxExpandCheck;
import dev.vectorguard.check.combat.InventoryCleanerCheck;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.movement.MovementPacket;
import dev.vectorguard.movement.PredictionResult;
import dev.vectorguard.check.packet.BadPacketsCheck;
import dev.vectorguard.check.world.BlockPlacement;
import dev.vectorguard.check.world.FastBreakCheck;
import dev.vectorguard.check.world.PlaceCheck;
import dev.vectorguard.check.movement.GroundSpoofCheck;
import dev.vectorguard.check.movement.PredictionCheck;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class CheckManager {
    private final VectorGuardPlugin plugin;
    private final List<Check> checks = new ArrayList<>();

    public CheckManager(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void registerDefaults() {
        checks.clear();
        checks.add(new AimbotCheckV1(plugin));
        checks.add(new TriggerBotCheck(plugin));
        checks.add(new AutoTotemCheck(plugin));
        checks.add(new ReachCheck(plugin));
        checks.add(new VelocityCheck(plugin));
        checks.add(new CriticalsCheck(plugin));
        checks.add(new AutoClickerCheck(plugin));
        checks.add(new KillAuraCheck(plugin));
        checks.add(new SprintCheck(plugin));
        checks.add(new TimerCheck(plugin));
        checks.add(new MaceSpoofCheck(plugin));
        checks.add(new MaceNoFallCheck(plugin));
        checks.add(new MaceSwapCheck(plugin));
        checks.add(new CrystalAuraCheck(plugin));
        checks.add(new ExplosiveCadenceCheck(plugin, ExplosiveCadenceCheck.Kind.ANCHOR));
        checks.add(new ExplosiveCadenceCheck(plugin, ExplosiveCadenceCheck.Kind.BED));
        checks.add(new BowManipulationCheck(plugin));
        checks.add(new InventoryCleanerCheck(plugin));
        checks.add(new AutoWeaponCheck(plugin));
        checks.add(new HitboxExpandCheck(plugin));
        checks.add(new AutoArmorCheck(plugin));
        checks.add(new PredictionCheck(plugin));
        checks.add(new GroundSpoofCheck(plugin));
        checks.add(new BadPacketsCheck(plugin));
        checks.add(new FastBreakCheck(plugin));
        checks.add(new PlaceCheck(plugin));
        reload();
    }

    public void reload() {
        for (Check check : checks) {
            check.reload();
        }
    }

    public void handleTick(Player player, PlayerData data, long tick) {
        for (Check check : checks) {
            if (!check.isEnabled()) {
                continue;
            }

            plugin.getViolationManager().decay(player.getUniqueId(), check.getId(), check.getBufferDecayPerTick(), check.getVlDecayPerTick());
            if (!isExempt(player, check)) {
                check.onTick(player, data, tick);
            }
        }
    }

    public void handleRotationPacket(Player player, PlayerData data, float yaw, float pitch, long timestampMillis, long tick) {
        data.recordRotation(yaw, pitch, timestampMillis, tick);

        for (Check check : checks) {
            if (canRun(player, check)) {
                check.onRotationPacket(player, data, yaw, pitch, timestampMillis, tick);
            }
        }
    }

    public void handleAttackPacket(Player player, PlayerData data, int entityId, long timestampMillis, long tick) {
        data.recordAttack(entityId, timestampMillis, tick, true);

        for (Check check : checks) {
            if (canRun(player, check)) {
                check.onAttackPacket(player, data, entityId, timestampMillis, tick);
            }
        }
    }

    public void handleInventoryClickPacket(Player player, PlayerData data, int slot, int button, int windowId, long timestampMillis, long tick) {
        data.recordInventoryClick(slot, button, windowId, timestampMillis, tick);

        for (Check check : checks) {
            if (canRun(player, check)) {
                check.onInventoryClickPacket(player, data, slot, button, windowId, timestampMillis, tick);
            }
        }
    }

    public void handleHeldItemChangePacket(Player player, PlayerData data, int slot, long timestampMillis, long tick) {
        data.recordHeldItemChange(slot, tick);

        for (Check check : checks) {
            if (canRun(player, check)) {
                check.onHeldItemChangePacket(player, data, slot, timestampMillis, tick);
            }
        }
    }

    public void handleEntityAttack(Player player, PlayerData data, Entity victim, long timestampMillis, long tick) {
        // Only increment totalAttacks here — don't call recordAttack() again to avoid
        // double-counting in getCps() (packet-level recordAttack already called in handleAttackPacket)
        data.incrementTotalAttacks();

        for (Check check : checks) {
            if (canRun(player, check)) {
                check.onEntityAttack(player, data, victim, timestampMillis, tick);
            }
        }
    }

    public void handleMovementPacket(Player player, PlayerData data, MovementPacket packet, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onMovementPacket(player, data, packet, tick);
        }
    }

    public void handleAbilities(Player player, PlayerData data, boolean flying, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onAbilitiesPacket(player, data, flying, tick);
        }
    }

    public void handleDigging(Player player, PlayerData data, String action, int x, int y, int z, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onDiggingPacket(player, data, action, x, y, z, tick);
        }
    }

    public void handleBlockPlacement(Player player, PlayerData data, BlockPlacement placement, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onBlockPlacementPacket(player, data, placement, tick);
        }
    }

    public void handleMovement(Player player, PlayerData data, PredictionResult result, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onMovement(player, data, result, tick);
        }
    }

    public void handleBlockPlace(Player player, PlayerData data, Block block, long timestampMillis, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onBlockPlace(player, data, block, timestampMillis, tick);
        }
    }

    public void handleCrystalAttack(Player player, PlayerData data, UUID crystalId, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onCrystalAttack(player, data, crystalId, tick);
        }
    }

    public void handleBlockDetonation(Player player, PlayerData data, ExplosiveCadenceCheck.Kind source, long tick) {
        for (Check check : checks) {
            if (canRun(player, check)) check.onBlockDetonation(player, data, source, tick);
        }
    }

    public void handleBowShot(Player player, PlayerData data, int chargeTicks, long timestampMillis, long tick) {
        data.recordBowShot(chargeTicks, tick);
        for (Check check : checks) {
            if (canRun(player, check)) check.onBowShot(player, data, chargeTicks, timestampMillis, tick);
        }
    }

    public void handleProjectileHit(Player player, PlayerData data, double distance, long timestampMillis, long tick) {
        data.recordBowHit();
        for (Check check : checks) {
            if (canRun(player, check)) check.onProjectileHit(player, data, distance, timestampMillis, tick);
        }
    }

    /** Every check dispatch goes through here, so bypass permissions and exemptions apply to all checks. */
    private boolean canRun(Player player, Check check) {
        return check.isEnabled() && !isExempt(player, check);
    }

    private boolean isExempt(Player player, Check check) {
        return plugin.getExemptionManager().isExempt(player, check);
    }

    public List<Check> getChecks() {
        return Collections.unmodifiableList(checks);
    }

    public void handlePlayerQuit(UUID uniqueId) {
        for (Check check : checks) {
            check.onPlayerQuit(uniqueId);
        }
    }
}
