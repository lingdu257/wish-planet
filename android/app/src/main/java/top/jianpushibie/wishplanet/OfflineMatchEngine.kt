package top.jianpushibie.wishplanet

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

internal data class MatchInput(
    val matchId: String,
    val kills: Int,
    val rank: Int,
    val grenadeKills: Int = 0,
    val squadWipes: Int = 0,
    val rescues: Int = 0,
    val revenge: Int = 0,
    val taskPoints: Int = 0,
    val teamwork: Boolean = false,
    val teammateAlive: Boolean = false,
    val teammateZeroKillsAlive: Boolean = false
)

internal data class MatchScoreBreakdown(
    val killsPoints: Int,
    val rankBonus: Int,
    val killMilestoneBonus: Int,
    val grenadeBonus: Int,
    val squadWipeBonus: Int,
    val rescueBonus: Int,
    val revengeBonus: Int,
    val taskBonus: Int,
    val teamworkBonus: Int,
    val teammateAliveBonus: Int,
    val teammateZeroKillsBonus: Int,
    val streakBefore: Int,
    val streakAfter: Int,
    val streakBonus: Int,
    val rawScore: Int
)

internal data class MatchRecord(
    val input: MatchInput,
    val createdAt: Long,
    val dayKey: String,
    val weekKey: String,
    val streakBefore: Int,
    val rawScore: Int,
    val earned: Int
) {
    val breakdown: MatchScoreBreakdown
        get() = MatchScoreCalculator.calculate(input, streakBefore)

    val quotaLimited: Boolean
        get() = earned < rawScore
}

internal data class MatchQuotaState(
    val currentStreak: Int = 0,
    val todayEarned: Int = 0,
    val weekEarned: Int = 0,
    val todayRemaining: Int = 80,
    val weekRemaining: Int = 400
)

internal object MatchScoreCalculator {
    const val PER_MATCH_CAP = 30
    const val DAILY_CAP = 80
    const val WEEKLY_CAP = 400
    const val MAX_STREAK = 10
    const val ZONE_ID = "Asia/Shanghai"

    private val streakTotals = listOf(0, 0, 2, 5, 8, 12, 16, 21, 27, 33, 40)

    fun validate(input: MatchInput) {
        require(input.matchId.length in 8..128 &&
            input.matchId.matches(Regex("[A-Za-z0-9_-]+"))) { "对局编号无效" }
        require(input.kills in 0..100) { "淘汰数必须在0到100之间" }
        require(input.rank in 1..100) { "名次必须在1到100之间" }
        require(input.grenadeKills in 0..100) { "手雷淘汰数无效" }
        require(input.squadWipes in 0..25) { "单灭满编队次数无效" }
        require(input.grenadeKills.toLong() + input.squadWipes.toLong() * 4L <= input.kills.toLong()) {
            "手雷淘汰与满编队所含4次淘汰不能重复计算，合计不能超过总淘汰数"
        }
        require(input.rescues in 0..2) { "有效救援最多填写2次" }
        require(input.revenge in 0..2) { "复仇最多填写2次" }
        require(input.taskPoints == 0 || input.taskPoints in 2..5) { "指定任务奖励只能为0或2到5分" }
        require(!input.teammateAlive || input.rank == 1) { "队友存活奖励仅适用于吃鸡对局" }
        require(!input.teammateZeroKillsAlive || input.teammateAlive) {
            "队友零淘汰存活奖励需要先勾选队友存活吃鸡"
        }
    }

    fun calculate(input: MatchInput, streakBefore: Int): MatchScoreBreakdown {
        validate(input)
        require(streakBefore in 0..MAX_STREAK) { "当前连胜记录无效" }

        val rankBonus = when {
            input.rank == 1 -> 5
            input.rank <= 3 -> 3
            input.rank <= 5 -> 2
            input.rank <= 10 -> 1
            else -> 0
        }
        val killMilestoneBonus = when {
            input.kills >= 20 -> 6
            input.kills >= 15 -> 4
            input.kills >= 10 -> 2
            else -> 0
        }
        val streakAfter = if (input.rank == 1) {
            minOf(MAX_STREAK, streakBefore + 1)
        } else {
            0
        }
        val streakBonus = if (input.rank == 1) {
            streakTotals[streakAfter] - streakTotals[streakBefore]
        } else {
            0
        }
        val teammateAliveBonus = if (input.rank == 1 && input.teammateAlive) 2 else 0
        val teammateZeroKillsBonus =
            if (input.rank == 1 && input.teammateAlive && input.teammateZeroKillsAlive) 2 else 0

        val raw = input.kills +
            rankBonus +
            killMilestoneBonus +
            input.grenadeKills +
            input.squadWipes * 3 +
            input.rescues * 2 +
            input.revenge * 2 +
            input.taskPoints +
            (if (input.teamwork) 2 else 0) +
            teammateAliveBonus +
            teammateZeroKillsBonus +
            streakBonus

        return MatchScoreBreakdown(
            killsPoints = input.kills,
            rankBonus = rankBonus,
            killMilestoneBonus = killMilestoneBonus,
            grenadeBonus = input.grenadeKills,
            squadWipeBonus = input.squadWipes * 3,
            rescueBonus = input.rescues * 2,
            revengeBonus = input.revenge * 2,
            taskBonus = input.taskPoints,
            teamworkBonus = if (input.teamwork) 2 else 0,
            teammateAliveBonus = teammateAliveBonus,
            teammateZeroKillsBonus = teammateZeroKillsBonus,
            streakBefore = streakBefore,
            streakAfter = streakAfter,
            streakBonus = streakBonus,
            rawScore = raw
        )
    }

    fun periodKeys(timestamp: Long): Pair<String, String> {
        val date = Instant.ofEpochMilli(timestamp).atZone(ZoneId.of(ZONE_ID)).toLocalDate()
        val weekStart = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return date.toString() to weekStart.toString()
    }

    fun quotaAfter(todayEarned: Int, weekEarned: Int, currentStreak: Int): MatchQuotaState {
        return MatchQuotaState(
            currentStreak = currentStreak,
            todayEarned = todayEarned,
            weekEarned = weekEarned,
            todayRemaining = (DAILY_CAP - todayEarned).coerceAtLeast(0),
            weekRemaining = (WEEKLY_CAP - weekEarned).coerceAtLeast(0)
        )
    }
}
