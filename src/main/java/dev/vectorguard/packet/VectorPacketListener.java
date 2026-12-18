package dev.vectorguard.packet;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.teleport.RelativeFlag;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientAttack;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerAbilities;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerInput;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientTeleportConfirm;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerExplosion;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerPositionAndLook;
import dev.vectorguard.VectorGuardPlugin;
import dev.vectorguard.check.world.BlockPlacement;
import dev.vectorguard.movement.MovementManager;
import dev.vectorguard.movement.MovementPacket;

import java.util.UUID;

public final class VectorPacketListener implements PacketListener {
    private final PacketEventsBridge bridge;
    private final VectorGuardPlugin plugin;

    public VectorPacketListener(PacketEventsBridge bridge, VectorGuardPlugin plugin) {
        this.bridge = bridge;
        this.plugin = plugin;
    }

    private MovementManager movement() {
        return plugin.getMovementManager();
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        UUID uniqueId = event.getUser().getUUID();
        if (uniqueId == null) {
            return;
        }

        // Every movement-family packet is one client tick: Timer balance and knockback travel use them all
        if (isPositionPacket(event)) {
            WrapperPlayClientPlayerFlying wrapper = new WrapperPlayClientPlayerFlying(event);
            long now = System.currentTimeMillis();
            boolean hasPosition = wrapper.hasPositionChanged();
            boolean hasRotation = wrapper.hasRotationChanged();
            double x = hasPosition ? wrapper.getLocation().getX() : 0.0D;
            double y = hasPosition ? wrapper.getLocation().getY() : 0.0D;
            double z = hasPosition ? wrapper.getLocation().getZ() : 0.0D;
            float yaw = hasRotation ? wrapper.getLocation().getYaw() : 0.0F;
            float pitch = hasRotation ? wrapper.getLocation().getPitch() : 0.0F;
            bridge.enqueuePositionPacket(uniqueId, now, hasPosition, x, y, z);

            if (hasRotation) {
                bridge.enqueueRotation(uniqueId, yaw, pitch, now);
            }
            plugin.getPreventionManager().onClientMovement(uniqueId);
            bridge.enqueueMovement(uniqueId, new MovementPacket(hasPosition, x, y, z, hasRotation, yaw, pitch,
                wrapper.isOnGround(), now));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PONG) {
            int id = new WrapperPlayClientPong(event).getId();
            if (TransactionIds.isOurs(id)) {
                event.setCancelled(true);
                bridge.onPong(uniqueId, id, System.currentTimeMillis());
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.TELEPORT_CONFIRM) {
            // The client answers a teleport with an extra position packet; restart the timer balance after it.
            int teleportId = new WrapperPlayClientTeleportConfirm(event).getTeleportId();
            bridge.enqueueTeleportConfirm(uniqueId);
            bridge.enqueue(() -> movement().onTeleportConfirm(uniqueId, teleportId));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.ENTITY_ACTION) {
            String action = new WrapperPlayClientEntityAction(event).getAction().name();
            bridge.enqueue(() -> movement().onEntityAction(uniqueId, action, plugin.getCurrentTick()));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_ABILITIES) {
            boolean flying = new WrapperPlayClientPlayerAbilities(event).isFlying();
            bridge.enqueue(() -> movement().onAbilities(uniqueId, flying));
            bridge.enqueuePlayer(uniqueId, (player, data) ->
                plugin.getCheckManager().handleAbilities(player, data, flying, plugin.getCurrentTick()));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_INPUT) {
            WrapperPlayClientPlayerInput input = new WrapperPlayClientPlayerInput(event);
            boolean forward = input.isForward();
            boolean backward = input.isBackward();
            boolean left = input.isLeft();
            boolean right = input.isRight();
            boolean jump = input.isJump();
            boolean shift = input.isShift();
            bridge.enqueue(() -> movement().onInput(uniqueId, forward, backward, left, right, jump, shift));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            WrapperPlayClientPlayerBlockPlacement placement = new WrapperPlayClientPlayerBlockPlacement(event);
            BlockFace face = placement.getFace();
            Vector3i position = placement.getBlockPosition();
            if (position != null && face != null && face != BlockFace.OTHER) {
                Vector3f cursor = placement.getCursorPosition();
                BlockPlacement data = new BlockPlacement(position.getX(), position.getY(), position.getZ(),
                    face.getModX(), face.getModY(), face.getModZ(),
                    cursor == null ? 0.5F : cursor.getX(), cursor == null ? 0.5F : cursor.getY(), cursor == null ? 0.5F : cursor.getZ(),
                    placement.getHand() == InteractionHand.MAIN_HAND);
                // Judge against the world as the client saw it, before marking the placed block uncertain.
                bridge.enqueuePlayer(uniqueId, (player, playerData) ->
                    plugin.getCheckManager().handleBlockPlacement(player, playerData, data, plugin.getCurrentTick()));
                // The client shows its own placement before the server confirms it.
                int px = position.getX() + face.getModX();
                int py = position.getY() + face.getModY();
                int pz = position.getZ() + face.getModZ();
                bridge.enqueue(() -> {
                    movement().onBlockUncertain(uniqueId, px, py, pz, plugin.getCurrentTick());
                    movement().onBlockUncertain(uniqueId, position.getX(), position.getY(), position.getZ(), plugin.getCurrentTick());
                });
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            WrapperPlayClientPlayerDigging digging = new WrapperPlayClientPlayerDigging(event);
            DiggingAction action = digging.getAction();
            Vector3i position = digging.getBlockPosition();
            if (position != null && (action == DiggingAction.START_DIGGING || action == DiggingAction.CANCELLED_DIGGING
                || action == DiggingAction.FINISHED_DIGGING)) {
                String name = action.name();
                bridge.enqueuePlayer(uniqueId, (player, data) -> plugin.getCheckManager().handleDigging(player, data, name,
                    position.getX(), position.getY(), position.getZ(), plugin.getCurrentTick()));
                if (action != DiggingAction.CANCELLED_DIGGING) {
                    bridge.enqueue(() -> movement().onBlockUncertain(uniqueId, position.getX(), position.getY(), position.getZ(),
                        plugin.getCurrentTick()));
                }
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            WrapperPlayClientAttack wrapper = new WrapperPlayClientAttack(event);
            plugin.getPreventionManager().onAttackPacket(uniqueId, wrapper.getEntityId(), System.currentTimeMillis());
            bridge.enqueueAttack(uniqueId, wrapper.getEntityId(), System.currentTimeMillis());
            bridge.enqueue(() -> movement().onAttack(uniqueId));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity wrapper = new WrapperPlayClientInteractEntity(event);
            if (wrapper.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                plugin.getPreventionManager().onAttackPacket(uniqueId, wrapper.getEntityId(), System.currentTimeMillis());
                bridge.enqueueAttack(uniqueId, wrapper.getEntityId(), System.currentTimeMillis());
                bridge.enqueue(() -> movement().onAttack(uniqueId));
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.CLICK_WINDOW) {
            WrapperPlayClientClickWindow wrapper = new WrapperPlayClientClickWindow(event);
            bridge.enqueueInventoryClick(uniqueId, wrapper.getSlot(), wrapper.getButton(), wrapper.getWindowId(), System.currentTimeMillis());
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            WrapperPlayClientHeldItemChange wrapper = new WrapperPlayClientHeldItemChange(event);
            bridge.enqueueHeldItemChange(uniqueId, wrapper.getSlot(), System.currentTimeMillis());
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        UUID uniqueId = event.getUser().getUUID();
        if (uniqueId == null) {
            return;
        }
        User user = event.getUser();

        // Capture outgoing velocity (knockback) packets for VelocityCheck and the movement engine
        if (event.getPacketType() == PacketType.Play.Server.ENTITY_VELOCITY) {
            WrapperPlayServerEntityVelocity wrapper = new WrapperPlayServerEntityVelocity(event);
            if (wrapper.getEntityId() != user.getEntityId()) {
                return;
            }

            // A ping right behind the velocity tells us when the client has received it.
            int transactionId = TransactionIds.next();
            event.getPostTasks().add(() -> bridge.sendTransaction(uniqueId, user, transactionId));

            bridge.enqueueVelocity(uniqueId, wrapper.getEntityId(),
                wrapper.getVelocity().getX(),
                wrapper.getVelocity().getY(),
                wrapper.getVelocity().getZ(),
                transactionId);
            return;
        }

        if (event.getPacketType() == PacketType.Play.Server.EXPLOSION) {
            WrapperPlayServerExplosion wrapper = new WrapperPlayServerExplosion(event);
            double kx;
            double ky;
            double kz;
            Vector3d knockback = wrapper.getKnockback();
            Vector3f motion = wrapper.getPlayerMotion();
            if (knockback != null) {
                kx = knockback.getX();
                ky = knockback.getY();
                kz = knockback.getZ();
            } else if (motion != null) {
                kx = motion.getX();
                ky = motion.getY();
                kz = motion.getZ();
            } else {
                return;
            }
            if (kx == 0.0D && ky == 0.0D && kz == 0.0D) {
                return;
            }
            int transactionId = TransactionIds.next();
            event.getPostTasks().add(() -> bridge.sendTransaction(uniqueId, user, transactionId));
            bridge.enqueue(() -> movement().onExplosion(uniqueId, kx, ky, kz, transactionId));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Server.PLAYER_POSITION_AND_LOOK) {
            WrapperPlayServerPlayerPositionAndLook wrapper = new WrapperPlayServerPlayerPositionAndLook(event);
            int teleportId = wrapper.getTeleportId();
            double x = wrapper.getX();
            double y = wrapper.getY();
            double z = wrapper.getZ();
            boolean relX = wrapper.isRelativeFlag(RelativeFlag.X);
            boolean relY = wrapper.isRelativeFlag(RelativeFlag.Y);
            boolean relZ = wrapper.isRelativeFlag(RelativeFlag.Z);
            Vector3d delta = wrapper.getDeltaMovement();
            double vx = delta == null ? 0.0D : delta.getX();
            double vy = delta == null ? 0.0D : delta.getY();
            double vz = delta == null ? 0.0D : delta.getZ();
            bridge.enqueue(() -> movement().onTeleport(uniqueId, teleportId, x, y, z, relX, relY, relZ, vx, vy, vz));
            return;
        }

        // Blocks changing next to the player: the client sees them one round trip later.
        if (event.getPacketType() == PacketType.Play.Server.BLOCK_CHANGE) {
            Vector3i position = new WrapperPlayServerBlockChange(event).getBlockPosition();
            if (movement().isNear(uniqueId, position.getX(), position.getY(), position.getZ())) {
                bridge.enqueue(() -> movement().onBlockUncertain(uniqueId, position.getX(), position.getY(), position.getZ(),
                    plugin.getCurrentTick()));
            }
            return;
        }

        if (event.getPacketType() == PacketType.Play.Server.MULTI_BLOCK_CHANGE) {
            for (WrapperPlayServerMultiBlockChange.EncodedBlock block : new WrapperPlayServerMultiBlockChange(event).getBlocks()) {
                int bx = block.getX();
                int by = block.getY();
                int bz = block.getZ();
                if (movement().isNear(uniqueId, bx, by, bz)) {
                    bridge.enqueue(() -> movement().onBlockUncertain(uniqueId, bx, by, bz, plugin.getCurrentTick()));
                }
            }
        }
    }

    /**
     * Returns true for any movement-family packet (position, rotation, flying).
     * The vanilla client sends at most one of these per tick, and none on idle ticks.
     */
    private boolean isPositionPacket(PacketReceiveEvent event) {
        return event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION
            || event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION
            || event.getPacketType() == PacketType.Play.Client.PLAYER_ROTATION
            || event.getPacketType() == PacketType.Play.Client.PLAYER_FLYING;
    }
}
