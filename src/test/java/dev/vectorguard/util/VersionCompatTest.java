package dev.vectorguard.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionCompatTest {
    @Test
    void recognizesBothMinecraftVersionSchemesWithoutClaimingFutureReleases() {
        assertTrue(VersionCompat.isSupportedRelease("1.20"));
        assertTrue(VersionCompat.isSupportedRelease("1.21.11"));
        assertTrue(VersionCompat.isSupportedRelease("26.1.2"));
        assertTrue(VersionCompat.isSupportedRelease("26.4"));
        assertFalse(VersionCompat.isSupportedRelease("1.21.12"));
        assertFalse(VersionCompat.isSupportedRelease("26.4-rc-2"));
        assertFalse(VersionCompat.isSupportedRelease("26.5"));
        assertFalse(VersionCompat.isSupportedRelease("unknown"));
    }
}
