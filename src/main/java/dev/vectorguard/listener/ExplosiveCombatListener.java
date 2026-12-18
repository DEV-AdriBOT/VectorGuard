package dev.vectorguard.listener;

import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.combat.ExplosiveCadenceCheck.Kind;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class ExplosiveCombatListener implements Listener {
    private record BlockKey(UUID world, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private record Interaction(Player player, Kind kind) {}

    private final VectorGuardPlugin plugin;
    private final Map<BlockKey, Interaction> interactions = new HashMap<>();
    private long interactionTick = -1;

    public ExplosiveCombatListener(VectorGuardPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.useInteractedBlock() == Event.Result.DENY) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;

        Kind kind;
        if (clicked.getType() == Material.RESPAWN_ANCHOR) {
            kind = Kind.ANCHOR;
        } else if (clicked.getBlockData() instanceof Bed bed) {
            kind = Kind.BED;
            if (bed.getPart() == Bed.Part.FOOT) clicked = clicked.getRelative(bed.getFacing());
        } else {
            return;
        }

        long tick = plugin.getCurrentTick();
        if (interactionTick != tick) {
            interactions.clear();
            interactionTick = tick;
        }
        BlockKey key = BlockKey.of(clicked);
        if (interactions.size() < 1024 || interactions.containsKey(key)) {
            interactions.put(key, new Interaction(event.getPlayer(), kind));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        long tick = plugin.getCurrentTick();
        if (tick != interactionTick) return;
        Interaction interaction = interactions.remove(BlockKey.of(event.getBlock()));
        if (interaction == null) return;
        var source = event.getExplodedBlockState();
        if (source == null || (interaction.kind() == Kind.ANCHOR
            ? source.getType() != Material.RESPAWN_ANCHOR : !(source.getBlockData() instanceof Bed))) return;
        Player player = interaction.player();
        if (!player.getWorld().equals(event.getBlock().getWorld())) return;
        plugin.getCheckManager().handleBlockDetonation(player,
            plugin.getPlayerDataManager().getOrCreate(player), interaction.kind(), tick);
    }
}
