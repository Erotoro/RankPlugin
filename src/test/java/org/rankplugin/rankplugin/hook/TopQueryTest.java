package org.rankplugin.rankplugin.hook;

import org.junit.jupiter.api.Test;
import org.rankplugin.rankplugin.storage.StatBoard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TopQueryTest {

    @Test
    void parsesLegacyScoreBoard() {
        TopQuery q = TopQuery.parse("1_name");
        assertEquals(StatBoard.SCORE, q.board());
        assertEquals(1, q.position());
        assertEquals("name", q.field());

        assertEquals("score", TopQuery.parse("3_score").field());
        assertEquals(3, TopQuery.parse("3_score").position());
    }

    @Test
    void parsesTypedBoards() {
        TopQuery kills = TopQuery.parse("kills_2_name");
        assertEquals(StatBoard.KILLS, kills.board());
        assertEquals(2, kills.position());
        assertEquals("name", kills.field());

        assertEquals(StatBoard.KDR, TopQuery.parse("kdr_1_value").board());
        assertEquals(StatBoard.STREAK, TopQuery.parse("streak_5_value").board());
    }

    @Test
    void rejectsMalformedInput() {
        assertNull(TopQuery.parse("garbage"));
        assertNull(TopQuery.parse("kills_x_name"), "non-numeric position");
        assertNull(TopQuery.parse("0_name"), "position must be at least 1");
        assertNull(TopQuery.parse("nosuchboard_1_name"), "unknown board");
        assertNull(TopQuery.parse("1_2_3_4"), "too many parts");
    }
}
