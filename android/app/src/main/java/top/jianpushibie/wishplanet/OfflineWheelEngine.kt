package top.jianpushibie.wishplanet

import kotlin.random.Random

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
    val system: Boolean = false
)

internal data class OfflineHistoryEntry(
    val id: String,
    val createdAt: Long,
    val kind: String,
    val wheelTitle: String,
    val optionLabel: String,
    val delta: Int,
    val balanceAfter: Int,
    val note: String
)

internal data class OfflineState(
    val points: Int,
    val wheels: List<WheelDefinition>,
    val history: List<OfflineHistoryEntry>
)

internal data class SpinReceipt(
    val wheelTitle: String,
    val labels: List<String>,
    val index: Int,
    val selectedLabel: String,
    val requestedDelta: Int,
    val appliedDelta: Int,
    val balanceAfter: Int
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
