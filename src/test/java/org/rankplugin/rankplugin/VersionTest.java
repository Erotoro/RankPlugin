package org.rankplugin.rankplugin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies the 1.16 -> 26.2 support range and that garbage input never crashes the check. */
class VersionTest {

    @Test
    void supportedVersionsInRange() {
        assertTrue(RankPlugin.isSupportedVersion("1.16.5-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("1.20.4-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("1.21.4-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("26.1.1-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("26.1.2-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("26.2-R0.1-SNAPSHOT"));
        assertTrue(RankPlugin.isSupportedVersion("26.2.4-R0.1-SNAPSHOT"), "future 26.2.x patches stay in range");
        assertTrue(RankPlugin.isSupportedVersion("26.2.build.40-alpha"), "dev-build version strings resolve to 26.2");
        assertTrue(RankPlugin.isSupportedVersion("1.16"));
    }

    @Test
    void rejectsOutsideRange() {
        assertFalse(RankPlugin.isSupportedVersion("1.15.2-R0.1-SNAPSHOT"));
        assertFalse(RankPlugin.isSupportedVersion("1.8.8"));
        assertFalse(RankPlugin.isSupportedVersion("26.3.0"), "next minor is not certified yet");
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
