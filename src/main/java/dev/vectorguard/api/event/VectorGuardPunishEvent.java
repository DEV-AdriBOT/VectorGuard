package dev.vectorguard.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

import java.util.List;

/**
 * Fired on the main thread right before the punish commands run. Cancelling it skips the
 * commands; the punish cooldown still applies. The command list can be changed.
 */
public final class VectorGuardPunishEvent extends PlayerEvent implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String checkId;
    private final String checkName;
    private final double violationLevel;
    private final List<String> commands;
    private boolean cancelled;

    public VectorGuardPunishEvent(Player player, String checkId, String checkName, double violationLevel, List<String> commands) {
        super(player);
        this.checkId = checkId;
        this.checkName = checkName;
        this.violationLevel = violationLevel;
        this.commands = commands;
    }

    public String getCheckId() {
        return checkId;
    }

    public String getCheckName() {
        return checkName;
    }

    public double getViolationLevel() {
        return violationLevel;
    }

    /** Console commands about to run, placeholders already filled in. Mutable. */
    public List<String> getCommands() {
        return commands;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
