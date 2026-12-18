package dev.vectorguard.punish;

/** Which flags and alerts are printed to the console. History records every flag regardless. */
public record LoggingPolicy(boolean allFlags, boolean flagsFromAlertVl, boolean alerts) {
    public boolean shouldLogFlag(double vl, double alertVl) {
        return allFlags || (flagsFromAlertVl && vl >= alertVl);
    }
}
