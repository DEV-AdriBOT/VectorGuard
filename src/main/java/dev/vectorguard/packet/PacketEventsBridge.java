package dev.vectorguard.packet;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPing;
import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.CheckManager;
import dev.vectorguard.check.combat.TimerCheck;
import dev.vectorguard.check.combat.VelocityCheck;
import dev.vectorguard.data.PlayerData;
import dev.vectorguard.data.PlayerDataManager;
import dev.vectorguard.movement.MovementPacket;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class PacketEventsBridge {
    private static final int MAX_DRAIN_PER_TICK = 16384;

    private final VectorGuardPlugin plugin;
    private final Queue<Runnable> mainThreadQueue = new ConcurrentLinkedQueue<>();

    private final VectorPacketListener listener;
    private PlayerDataManager playerDataManager;
    private CheckManager checkManager;
    private PacketListenerCommon registeredListener;
    private boolean initialized;

    public PacketEventsBridge(VectorGuardPlugin plugin) {
        this.plugin = plugin;
        this.listener = new VectorPacketListener(this, plugin);
    }

    public void bindRuntime(PlayerDataManager playerDataManager, CheckManager checkManager) {
        this.playerDataManager = Objects.requireNonNull(playerDataManager, "playerDataManager");
        this.checkManager = Objects.requireNonNull(checkManager, "checkManager");
    }

    public void bootstrap() {
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(plugin));
        PacketEvents.getAPI().getSettings().checkForUpdates(false);
        PacketEvents.getAPI().load();
    }

    public void start() {
        if (playerDataManager == null || checkManager == null) {
            throw new IllegalStateException("PacketEventsBridge runtime was not bound before start().");
        }

        if (!initialized) {
            PacketEvents.getAPI().init();
            initialized = true;
        }

        registeredListener = PacketEvents.getAPI().getEventManager().registerListener(listener, PacketListenerPriority.NORMAL);
    }

    public void stop() {
        try {
            if (registeredListener != null) {
                PacketEvents.getAPI().getEventManager().unregisterListener(registeredListener);
                registeredListener = null;
            }

            if (initialized) {
                PacketEvents.getAPI().terminate();
                initialized = false;
            }
        } catch (Exception ignored) {
            // Ignore shutdown races from plugin disable ordering.
        }
    }

    public void enqueueRotation(UUID uniqueId, float yaw, float pitch, long timestampMillis) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }

            long tick = plugin.getCurrentTick();
            PlayerData data = playerDataManager.getOrCreate(player);
            checkManager.handleRotationPacket(player, data, yaw, pitch, timestampMillis, tick);
        });
    }

    public void enqueueAttack(UUID uniqueId, int entityId, long timestampMillis) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }

            long tick = plugin.getCurrentTick();
            PlayerData data = playerDataManager.getOrCreate(player);
            checkManager.handleAttackPacket(player, data, entityId, timestampMillis, tick);
        });
    }

    public void enqueueInventoryClick(UUID uniqueId, int slot, int button, int windowId, long timestampMillis) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }

            long tick = plugin.getCurrentTick();
            PlayerData data = playerDataManager.getOrCreate(player);
            checkManager.handleInventoryClickPacket(player, data, slot, button, windowId, timestampMillis, tick);
        });
    }

    public void enqueueVelocity(UUID uniqueId, int entityId, double velX, double velY, double velZ, int transactionId) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }

            // Only track velocity sent TO this player (entity ID must match player)
            if (player.getEntityId() != entityId) return;

            plugin.getMovementManager().onVelocity(uniqueId, velX, velY, velZ, transactionId);
            long tick = plugin.getCurrentTick();
            PlayerData data = playerDataManager.getOrCreate(player);
            data.getKnockback().onVelocity(velX, velY, velZ, transactionId, tick, VelocityCheck.MAX_ATTRIBUTION_TICKS);
        });
    }

    /** Sends one of our pings and starts its round-trip clock. Safe from any thread. */
    public void sendTransaction(UUID uniqueId, User user, int transactionId) {
        PlayerData data = playerDataManager.get(uniqueId);
        if (data != null) {
            data.getLatency().onSent(transactionId, System.currentTimeMillis());
        }
        user.sendPacket(new WrapperPlayServerPing(transactionId));
    }

    /** Main thread: a latency probe; the pong only feeds the round-trip tracker. */
    public void sendLatencyProbe(Player player) {
        User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
        if (user != null) {
            sendTransaction(player.getUniqueId(), user, TransactionIds.next());
        }
    }

    /** Network thread: measures the round trip right away, then hands the pong to knockback tracking. */
    public void onPong(UUID uniqueId, int transactionId, long nowMillis) {
        PlayerData known = playerDataManager.get(uniqueId);
        if (known != null) {
            known.getLatency().onPong(transactionId, nowMillis, plugin.getLatencySettings());
        }

        mainThreadQueue.add(() -> {
            PlayerData data = playerDataManager.get(uniqueId);
            if (data != null) {
                data.getKnockback().onPong(transactionId, plugin.getCurrentTick());
            }
            plugin.getMovementManager().onPong(uniqueId, transactionId);
        });
    }

    public void enqueueTeleportConfirm(UUID uniqueId) {
        mainThreadQueue.add(() -> {
            PlayerData data = playerDataManager.get(uniqueId);
            if (data != null) {
                data.getTimerBalance().reset();
            }
        });
    }

    public void enqueuePositionPacket(UUID uniqueId, long timestampMillis, boolean hasPosition, double x, double y, double z) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }

            PlayerData data = playerDataManager.getOrCreate(player);
            data.recordPositionPacket(timestampMillis, TimerCheck.settings());
            data.getKnockback().onMovement(hasPosition, x, y, z);
        });
    }

    public void enqueueHeldItemChange(UUID uniqueId, int slot, long timestampMillis) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }

            long tick = plugin.getCurrentTick();
            PlayerData data = playerDataManager.getOrCreate(player);
            checkManager.handleHeldItemChangePacket(player, data, slot, timestampMillis, tick);
        });
    }

    /** Full movement packet for the prediction engine; queued behind the Timer and rotation tasks of the same packet. */
    public void enqueueMovement(UUID uniqueId, MovementPacket packet) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player == null) {
                return;
            }
            PlayerData data = playerDataManager.getOrCreate(player);
            checkManager.handleMovementPacket(player, data, packet, plugin.getCurrentTick());
            plugin.getMovementManager().onMovementPacket(player, data, packet, plugin.getCurrentTick());
        });
    }

    /** Runs a task for an online player on the main thread, in packet order. */
    public void enqueuePlayer(UUID uniqueId, java.util.function.BiConsumer<Player, PlayerData> task) {
        mainThreadQueue.add(() -> {
            Player player = Bukkit.getPlayer(uniqueId);
            if (player != null) {
                task.accept(player, playerDataManager.getOrCreate(player));
            }
        });
    }

    /** Runs a task on the main thread in packet order. */
    public void enqueue(Runnable task) {
        mainThreadQueue.add(task);
    }

    private boolean flushing;

    /**
     * Runs the queued packet tasks in order. Called at the start of every tick, and also from inside the
     * server's own handling of a movement packet so it can be judged before the server applies it.
     * Never re-entered: a task that triggers another flush leaves it to the running one.
     */
    public void flushMainThreadQueue() {
        if (flushing) {
            return;
        }
        flushing = true;
        try {
            int drained = 0;
            Runnable task;
            while (drained < MAX_DRAIN_PER_TICK && (task = mainThreadQueue.poll()) != null) {
                task.run();
                drained++;
            }
        } finally {
            flushing = false;
        }
    }
}
