package top.jianpushibie.wishplanet

import kotlin.random.Random

internal object WalletAccounts {
    const val BATTLE = "battle"
    const val REWARD = "reward"

    fun label(key: String): String = when (key) {
        BATTLE -> "战绩积分"
        REWARD -> "奖励积分"
        else -> "未知积分"
    }

    fun requireValid(key: String) {
        require(key == BATTLE || key == REWARD) { "积分账户类型无效" }
    }
}

internal data class WheelOption(
    val id: String,
    val label: String,
    val weight: Int,
    val pointsDelta: Int
)

internal data class WheelDefinition(
    val id: String,
    val title: String,
    val options: List<WheelOption>,
    val system: Boolean = false,
    val sortOrder: Int = 0
)

internal data class OfflineHistoryEntry(
    val id: String,
    val createdAt: Long,
    val kind: String,
    val wheelTitle: String,
    val optionLabel: String,
    val delta: Int,
    val balanceAfter: Int,
    val note: String,
    val accountKey: String = WalletAccounts.REWARD,
    val transactionId: String = id,
    val legacy: Boolean = false
)

internal data class OfflineState(
    val battlePoints: Int,
    val rewardPoints: Int,
    val wheels: List<WheelDefinition>,
    val history: List<OfflineHistoryEntry>,
    val matches: List<MatchRecord> = emptyList(),
    val matchQuota: MatchQuotaState = MatchQuotaState(),
    val spins: List<SpinRecord> = emptyList(),
    val spinQuota: SpinQuotaState = SpinQuotaState(),
    val spinRoundState: SpinRoundState = SpinRoundState()
) {
    val pendingSpins: List<SpinRecord>
        get() = spins.filter { it.state == SpinStates.PENDING }

    val revealedTruthSpins: List<SpinRecord>
        get() = spins.filter { it.kind == SpinKinds.TRUTH && it.state == SpinStates.REVEALED }
    val points: Int
        get() = (battlePoints.toLong() + rewardPoints.toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

internal data class SpinReceipt(
    val wheelTitle: String,
    val labels: List<String>,
    val index: Int,
    val selectedLabel: String,
    val requestedDelta: Int,
    val appliedDelta: Int,
    val accountKey: String,
    val balanceAfter: Int,
    val totalBalanceAfter: Int
)

internal fun weightedIndex(weights: List<Int>, random: Random = Random.Default): Int {
    require(weights.isNotEmpty()) { "转盘至少需要一个选项" }
    require(weights.all { it in 1..10000 }) { "权重必须在1到10000之间" }
    val total = weights.sumOf { it.toLong() }
    require(total <= Int.MAX_VALUE) { "权重总和过大" }
    var cursor = random.nextInt(total.toInt())
    weights.forEachIndexed { index, weight ->
        if (cursor < weight) return index
        cursor -= weight
    }
    error("无法计算随机选项")
}

internal fun applyPointDelta(balance: Int, delta: Int): Int {
    require(balance >= 0) { "积分余额不能为负数" }
    return (balance.toLong() + delta.toLong())
        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}
