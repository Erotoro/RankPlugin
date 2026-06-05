package org.rankplugin.rankplugin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies the 1.16 -> 26.1.2 support range and that garbage input never crashes the check. */
class VersionTest {

    @Test
    void supportedVersionsInRange() {
        assertTrue(RankPlugin.isSupportedVersion("1.16.5-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("1.20.4-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("1.21.4-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("26.1.2-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("1.16"));
    }

    @Test
    void rejectsOutsideRange() {
        assertFalse(RankPlugin.isSupportedVersion("1.15.2-R0.1-SNAPSHOT"));
        assertFalse(RankPlugin.isSupportedVersion("1.8.8"));
        assertFalse(RankPlugin.isSupportedVersion("26.1.3"));
        assertFalse(RankPlugin.isSupportedVersion("27.0.0"));
    }

    @Test
    void malformedInputIsNotSupportedButDoesNotThrow() {
        assertFalse(RankPlugin.isSupportedVersion("garbage"));
        assertFalse(RankPlugin.isSupportedVersion("1"));
        assertFalse(RankPlugin.isSupportedVersion("1.x.y"));
        assertFalse(RankPlugin.isSupportedVersion(""));
    }
}
