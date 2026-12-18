package dev.vectorguard.data.model;

public record InventoryClickSample(
    long timestampMillis,
    long tick,
    int slot,
    int button,
    int windowId
) {
}
