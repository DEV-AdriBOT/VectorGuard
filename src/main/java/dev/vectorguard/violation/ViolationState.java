package dev.vectorguard.violation;

public final class ViolationState {
    private double violationLevel;
    private double buffer;
    private long lastFlagMillis;
    private long lastAlertMillis;
    private long lastSetbackMillis;
    private long lastPunishMillis;

    public double getViolationLevel() {
        return violationLevel;
    }

    public void setViolationLevel(double violationLevel) {
        this.violationLevel = violationLevel;
    }

    public double getBuffer() {
        return buffer;
    }

    public void setBuffer(double buffer) {
        this.buffer = buffer;
    }

    public long getLastFlagMillis() {
        return lastFlagMillis;
    }

    public void setLastFlagMillis(long lastFlagMillis) {
        this.lastFlagMillis = lastFlagMillis;
    }

    public long getLastAlertMillis() {
        return lastAlertMillis;
    }

    public void setLastAlertMillis(long lastAlertMillis) {
        this.lastAlertMillis = lastAlertMillis;
    }

    public long getLastSetbackMillis() {
        return lastSetbackMillis;
    }

    public void setLastSetbackMillis(long lastSetbackMillis) {
        this.lastSetbackMillis = lastSetbackMillis;
    }

    public long getLastPunishMillis() {
        return lastPunishMillis;
    }

    public void setLastPunishMillis(long lastPunishMillis) {
        this.lastPunishMillis = lastPunishMillis;
    }
}
