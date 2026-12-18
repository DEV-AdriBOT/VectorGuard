package dev.vectorguard.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * Fired on the main thread after a check flagged a player and the flag was recorded.
 * Informational: the violation level has already been updated.
 */
public final class VectorGuardFlagEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String checkId;
    private final String checkName;
    private final String category;
    private final double evidence;
    private final double violationLevel;
    private final String details;
    private final boolean alertOnly;

    public VectorGuardFlagEvent(Player player, String checkId, String checkName, String category,
                                double evidence, double violationLevel, String details, boolean alertOnly) {
        super(player);
        this.checkId = checkId;
        this.checkName = checkName;
        this.category = category;
        this.evidence = evidence;
        this.violationLevel = violationLevel;
        this.details = details;
        this.alertOnly = alertOnly;
    }

    /** Config id of the check, e.g. {@code reach}. */
    public String getCheckId() {
        return checkId;
    }

    public String getCheckName() {
        return checkName;
    }

    /** {@code combat} or {@code packet}. */
    public String getCategory() {
        return category;
    }

    public double getEvidence() {
        return evidence;
    }

    /** The player's violation level for this check after the flag. */
    public double getViolationLevel() {
        return violationLevel;
    }

    public String getDetails() {
        return details;
    }

    /** True for checks that never set back or punish. */
    public boolean isAlertOnly() {
        return alertOnly;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
