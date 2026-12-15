package top.jianpushibie.wishplanet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OfflineMatchEngineTest {
    private fun input(
        id: String = "match-test-0001",
        kills: Int = 0,
        rank: Int = 11,
        grenadeKills: Int = 0,
        squadWipes: Int = 0,
        rescues: Int = 0,
        revenge: Int = 0,
        taskPoints: Int = 0,
        teamwork: Boolean = false,
        teammateAlive: Boolean = false,
        teammateZeroKillsAlive: Boolean = false
    ) = MatchInput(
        matchId = id,
        kills = kills,
        rank = rank,
        grenadeKills = grenadeKills,
        squadWipes = squadWipes,
        rescues = rescues,
        revenge = revenge,
        taskPoints = taskPoints,
        teamwork = teamwork,
        teammateAlive = teammateAlive,
        teammateZeroKillsAlive = teammateZeroKillsAlive
    )

    @Test
    fun legacyScoringFormulaCountsGrenadesAndSquadWipesWithoutOverlap() {
        val score = MatchScoreCalculator.calculate(
            input(kills = 8, rank = 8, grenadeKills = 2, squadWipes = 1),
            streakBefore = 0
        )
        assertEquals(8, score.killsPoints)
        assertEquals(1, score.rankBonus)
        assertEquals(2, score.grenadeBonus)
        assertEquals(3, score.squadWipeBonus)
        assertEquals(14, score.rawScore)
    }

    @Test
    fun rankingAndKillMilestonesUseHighestTierOnly() {
        val first = MatchScoreCalculator.calculate(input(kills = 20, rank = 1), 0)
        assertEquals(5, first.rankBonus)
        assertEquals(6, first.killMilestoneBonus)
        assertEquals(31, first.rawScore)

        val topThree = MatchScoreCalculator.calculate(input(kills = 15, rank = 3), 0)
        assertEquals(3, topThree.rankBonus)
        assertEquals(4, topThree.killMilestoneBonus)

        val topFive = MatchScoreCalculator.calculate(input(kills = 10, rank = 5), 0)
        assertEquals(2, topFive.rankBonus)
        assertEquals(2, topFive.killMilestoneBonus)

        val topTen = MatchScoreCalculator.calculate(input(kills = 0, rank = 10), 0)
        assertEquals(1, topTen.rankBonus)
        assertEquals(0, topTen.killMilestoneBonus)
    }

    @Test
    fun rescueRevengeTaskAndTeamworkBonusesAreAddedExactly() {
        val score = MatchScoreCalculator.calculate(
            input(
                id = "match-bonus-0001",
                kills = 4,
                rank = 3,
                rescues = 2,
                revenge = 2,
                taskPoints = 5,
                teamwork = true
            ),
            0
        )
        assertEquals(4, score.killsPoints)
        assertEquals(4, score.rescueBonus)
        assertEquals(4, score.revengeBonus)
        assertEquals(5, score.taskBonus)
        assertEquals(2, score.teamworkBonus)
        assertEquals(22, score.rawScore)
    }

    @Test
    fun neutralTeammateSurvivalBonusesReplaceRemovedRoleSpecificConditions() {
        val score = MatchScoreCalculator.calculate(
            input(
                id = "match-teammate-001",
                kills = 0,
                rank = 1,
                teammateAlive = true,
                teammateZeroKillsAlive = true
            ),
            0
        )
        assertEquals(2, score.teammateAliveBonus)
        assertEquals(2, score.teammateZeroKillsBonus)
        assertEquals(9, score.rawScore)
    }

    @Test
    fun streakBonusMatchesOriginalCumulativeThresholdsAndResetsOnNonWin() {
        val first = MatchScoreCalculator.calculate(input(id = "streak-match-01", rank = 1), 0)
        assertEquals(0, first.streakBonus)
        assertEquals(1, first.streakAfter)

        val second = MatchScoreCalculator.calculate(input(id = "streak-match-02", rank = 1), first.streakAfter)
        assertEquals(2, second.streakBonus)
        assertEquals(2, second.streakAfter)

        val third = MatchScoreCalculator.calculate(input(id = "streak-match-03", rank = 1), second.streakAfter)
        assertEquals(3, third.streakBonus)
        assertEquals(3, third.streakAfter)

        val tenth = MatchScoreCalculator.calculate(input(id = "streak-match-10", rank = 1), 9)
        assertEquals(7, tenth.streakBonus)
        assertEquals(10, tenth.streakAfter)

        val eleventh = MatchScoreCalculator.calculate(input(id = "streak-match-11", rank = 1), 10)
        assertEquals(0, eleventh.streakBonus)
        assertEquals(10, eleventh.streakAfter)

        val loss = MatchScoreCalculator.calculate(input(id = "streak-loss-001", rank = 2), 10)
        assertEquals(0, loss.streakBonus)
        assertEquals(0, loss.streakAfter)

        val nextWin = MatchScoreCalculator.calculate(input(id = "streak-win-001", rank = 1), loss.streakAfter)
        assertEquals(0, nextWin.streakBonus)
        assertEquals(1, nextWin.streakAfter)
    }

    @Test
    fun invalidGrenadeAndSquadWipeOverlapIsRejected() {
        val result = runCatching {
            MatchScoreCalculator.calculate(
                input(id = "match-invalid-001", kills = 4, grenadeKills = 1, squadWipes = 1),
                0
            )
        }
        assertTrue(result.isFailure)
    }

    @Test
    fun teammateBonusRequiresWinnerAndZeroKillBonusRequiresAliveFlag() {
        assertTrue(runCatching {
            MatchScoreCalculator.calculate(
                input(id = "match-invalid-002", rank = 2, teammateAlive = true),
                0
            )
        }.isFailure)
        assertTrue(runCatching {
            MatchScoreCalculator.calculate(
                input(id = "match-invalid-003", rank = 1, teammateZeroKillsAlive = true),
                0
            )
        }.isFailure)
    }

    @Test
    fun taskBonusRejectsOneAndOutOfRangeValues() {
        assertFalse(runCatching {
            MatchScoreCalculator.calculate(input(id = "match-invalid-004", taskPoints = 1), 0)
        }.isSuccess)
        assertFalse(runCatching {
            MatchScoreCalculator.calculate(input(id = "match-invalid-005", taskPoints = 6), 0)
        }.isSuccess)
    }

    @Test
    fun beijingDayAndMondayWeekBoundariesAreStable() {
        val beforeMidnight = Instant.parse("2026-12-14T15:59:00Z").toEpochMilli()
        val afterMidnight = Instant.parse("2026-12-14T16:01:00Z").toEpochMilli()
        assertEquals("2026-12-14", MatchScoreCalculator.periodKeys(beforeMidnight).first)
        assertEquals("2026-12-15", MatchScoreCalculator.periodKeys(afterMidnight).first)
        assertEquals("2026-12-14", MatchScoreCalculator.periodKeys(beforeMidnight).second)
        assertEquals("2026-12-14", MatchScoreCalculator.periodKeys(afterMidnight).second)
    }
}
