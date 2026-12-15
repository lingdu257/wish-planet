package top.jianpushibie.wishplanet

import java.util.UUID
import kotlin.random.Random

internal object SpinKinds {
    const val TRUTH = "truth"
    const val POINTS = "points"
}

internal object SpinStates {
    const val PENDING = "pending"
    const val REVEALED = "revealed"
    const val COMPLETED = "completed"
}

internal object SpinAskers {
    const val ME = "me"
    const val HER = "her"
}

internal data class SpinRoundState(
    val truthQueue: List<Boolean> = emptyList(),
    val truthGroupId: String? = null,
    val truthGroupPosition: Int = 0,
    val truthGroupTotal: Int = 0,
    val askerQueue: List<String> = emptyList(),
    val askerGroupId: String? = null,
    val askerGroupPosition: Int = 0,
    val lastQuestion: Int? = null,
    val designatedQuestion: Int? = null
)

internal data class SpinRecord(
    val matchId: String,
    val createdAt: Long,
    val kind: String,
    val points: Int,
    val credited: Int,
    val asker: String?,
    val truthGroupId: String,
    val truthGroupPosition: Int,
    val truthGroupTotal: Int,
    val askerGroupId: String?,
    val askerGroupPosition: Int,
    val state: String,
    val designatedQuestion: Int?,
    val questionIndex: Int?,
    val questionMode: String?,
    val skipped: Boolean = false
) {
    val remainingPoints: Int
        get() = (points - credited).coerceAtLeast(0)
}

internal data class SpinQuotaState(
    val todayCredited: Int = 0,
    val weekCredited: Int = 0,
    val todayRemaining: Int = 30,
    val weekRemaining: Int = 150,
    val deferredPoints: Int = 0
)

internal data class SpinAllocation(
    val record: SpinRecord,
    val nextState: SpinRoundState
)

internal data class TruthQuestionSelection(
    val index: Int,
    val themeIndex: Int,
    val mode: String
)

internal object OfflineSpinEngine {
    const val MATCH_GROUP_SIZE = 5
    const val ASKER_GROUP_SIZE = 7
    const val DAILY_CAP = 30
    const val WEEKLY_CAP = 150

    val pointValues = (1..10).toList()
    val pointWeights = listOf(120, 100, 80, 60, 50, 35, 25, 15, 10, 5)
    val themeNames = listOf("轻松日常", "兴趣与喜好", "性格与价值观", "感情观与相处方式", "自由提问")
    val themeWeights = listOf(25, 25, 20, 20, 10)

    // 原阶段03题库，保持原文和原顺序，不以新题替换。
    val questions = listOf(
        "你最喜欢吃什么东西？",
        "你最喜欢什么颜色？",
        "你喜欢猫还是狗？",
        "最近有什么开心的事情？",
        "你最喜欢哪个季节？",
        "你平时最喜欢喝什么？",
        "你最想去哪里旅游？",
        "你有什么奇怪的小习惯？",
        "你喜欢惊喜还是提前安排？",
        "你最喜欢收到什么礼物？",
        "你对我的第一印象是什么？",
        "你最喜欢我们游戏中的哪个瞬间？",
        "你觉得我有什么优点？",
        "你觉得我有哪些需要改进的地方？",
        "如果一起出去玩，你想去哪里？",
        "你最喜欢怎样度过休息日？",
        "哪种聊天方式最让你舒服？",
        "你喜欢热闹还是安静？",
        "什么事情最容易让你开心？",
        "你希望别人怎么关心你？",
        "你觉得自己是什么性格？",
        "你最看重朋友的什么品质？",
        "你觉得信任是怎么建立的？",
        "你不开心时喜欢独处还是聊天？",
        "你有什么特别想实现的愿望？",
        "你觉得自己的最大优点是什么？",
        "你希望未来过怎样的生活？",
        "你最不能接受哪种相处方式？",
        "你遇到压力时通常怎么处理？",
        "什么事情会让你觉得被尊重？",
        "你欣赏什么样的异性？",
        "你更看重外貌还是性格？",
        "你相信一见钟情吗？",
        "你觉得两个人最重要的默契是什么？",
        "你喜欢怎样表达关心？",
        "你认为理想的约会是什么样的？",
        "你如何看待异地恋？",
        "你觉得怎样的相处才有安全感？",
        "你认为两个人需要保留独立空间吗？",
        "你觉得认识一个人最好的方式是什么？",
        "如果可以问我一个问题，你想问什么？",
        "有什么是你希望我了解的？",
        "你对我们目前的相处方式有什么建议？",
        "如果共同制定一个小目标，你想选什么？",
        "你希望我们游戏时增加什么玩法？",
        "有什么话题是你特别喜欢聊的？",
        "你最想体验哪一种心愿奖励？",
        "你希望我以后少做什么事情？",
        "你想和我分享什么有趣的经历？",
        "自由提出一个双方都愿意讨论的问题。"
    )

    fun newTruthGroup(random: Random = Random.Default): List<Boolean> {
        val truthCount = 2 + random.nextInt(2)
        val positions = (0 until MATCH_GROUP_SIZE).shuffled(random).take(truthCount).toSet()
        return List(MATCH_GROUP_SIZE) { it in positions }
    }

    fun newAskerGroup(random: Random = Random.Default): List<String> {
        return (List(5) { SpinAskers.ME } + List(2) { SpinAskers.HER }).shuffled(random)
    }

    fun weightedPoints(random: Random = Random.Default): Int {
        return pointValues[weightedIndex(pointWeights, random)]
    }

    fun allocate(
        matchId: String,
        createdAt: Long,
        state: SpinRoundState,
        random: Random = Random.Default
    ): SpinAllocation {
        require(matchId.isNotBlank() && matchId.length <= 128) { "对局编号无效" }
        validateRoundState(state)

        var truthQueue = state.truthQueue
        var truthGroupId = state.truthGroupId
        var truthPosition = state.truthGroupPosition
        var truthTotal = state.truthGroupTotal

        if (truthQueue.isEmpty()) {
            val newGroup = newTruthGroup(random)
            truthQueue = newGroup
            truthGroupId = UUID.randomUUID().toString()
            truthPosition = 0
            truthTotal = newGroup.count { it }
        }

        val isTruth = truthQueue.first()
        truthQueue = truthQueue.drop(1)
        val usedTruthGroupId = requireNotNull(truthGroupId)
        val usedTruthPosition = truthPosition + 1
        val usedTruthTotal = truthTotal
        truthPosition = usedTruthPosition

        var askerQueue = state.askerQueue
        var askerGroupId = state.askerGroupId
        var askerPosition = state.askerGroupPosition
        var asker: String? = null
        var usedAskerGroupId: String? = null
        var usedAskerPosition = 0
        var points = 0

        if (isTruth) {
            if (askerQueue.isEmpty()) {
                askerQueue = newAskerGroup(random)
                askerGroupId = UUID.randomUUID().toString()
                askerPosition = 0
            }
            asker = askerQueue.first()
            askerQueue = askerQueue.drop(1)
            usedAskerGroupId = requireNotNull(askerGroupId)
            usedAskerPosition = askerPosition + 1
            askerPosition = usedAskerPosition
        } else {
            points = weightedPoints(random)
        }

        val nextState = SpinRoundState(
            truthQueue = truthQueue,
            truthGroupId = if (truthQueue.isEmpty()) null else usedTruthGroupId,
            truthGroupPosition = if (truthQueue.isEmpty()) 0 else truthPosition,
            truthGroupTotal = if (truthQueue.isEmpty()) 0 else usedTruthTotal,
            askerQueue = askerQueue,
            askerGroupId = if (askerQueue.isEmpty()) null else askerGroupId,
            askerGroupPosition = if (askerQueue.isEmpty()) 0 else askerPosition,
            lastQuestion = state.lastQuestion,
            // 指定题目在真正开启第二轮题目转盘时才消费。
            designatedQuestion = state.designatedQuestion
        )

        val record = SpinRecord(
            matchId = matchId,
            createdAt = createdAt,
            kind = if (isTruth) SpinKinds.TRUTH else SpinKinds.POINTS,
            points = points,
            credited = 0,
            asker = asker,
            truthGroupId = usedTruthGroupId,
            truthGroupPosition = usedTruthPosition,
            truthGroupTotal = usedTruthTotal,
            askerGroupId = usedAskerGroupId,
            askerGroupPosition = usedAskerPosition,
            state = SpinStates.PENDING,
            designatedQuestion = null,
            questionIndex = null,
            questionMode = null
        )
        validateRoundState(nextState)
        return SpinAllocation(record, nextState)
    }

    fun chooseQuestion(
        lastQuestion: Int?,
        designatedQuestion: Int?,
        random: Random = Random.Default
    ): TruthQuestionSelection {
        if (designatedQuestion != null) {
            require(designatedQuestion in questions.indices) { "指定题目无效" }
            return TruthQuestionSelection(
                index = designatedQuestion,
                themeIndex = designatedQuestion / 10,
                mode = "designated"
            )
        }
        val theme = weightedIndex(themeWeights, random)
        var question = theme * 10 + random.nextInt(10)
        if (question == lastQuestion) {
            question = theme * 10 + ((question % 10 + 1) % 10)
        }
        return TruthQuestionSelection(question, theme, "random")
    }

    fun themeIndex(questionIndex: Int): Int {
        require(questionIndex in questions.indices) { "题目编号无效" }
        return questionIndex / 10
    }

    fun validateRoundState(state: SpinRoundState) {
        require(state.truthQueue.size in 0 until MATCH_GROUP_SIZE) { "真心话队列长度无效" }
        require(state.askerQueue.size in 0 until ASKER_GROUP_SIZE) { "提问方向队列长度无效" }
        require(state.truthQueue.isNotEmpty() || (
            state.truthGroupId == null &&
                state.truthGroupPosition == 0 &&
                state.truthGroupTotal == 0
            )) { "空真心话队列的分组状态不一致" }
        if (state.truthQueue.isNotEmpty()) {
            require(!state.truthGroupId.isNullOrBlank()) { "真心话分组编号缺失" }
            require(state.truthGroupPosition in 1 until MATCH_GROUP_SIZE) { "真心话分组位置无效" }
            require(state.truthGroupTotal in 2..3) { "真心话分组总数无效" }
            require(state.truthQueue.size == MATCH_GROUP_SIZE - state.truthGroupPosition) {
                "真心话剩余队列与分组位置不一致"
            }
        }
        require(state.askerQueue.isNotEmpty() || (
            state.askerGroupId == null && state.askerGroupPosition == 0
            )) { "空提问队列的分组状态不一致" }
        if (state.askerQueue.isNotEmpty()) {
            require(!state.askerGroupId.isNullOrBlank()) { "提问方向分组编号缺失" }
            require(state.askerGroupPosition in 1 until ASKER_GROUP_SIZE) { "提问方向分组位置无效" }
            require(state.askerQueue.size == ASKER_GROUP_SIZE - state.askerGroupPosition) {
                "提问方向剩余队列与分组位置不一致"
            }
        }
        require(state.askerQueue.all { it == SpinAskers.ME || it == SpinAskers.HER }) {
            "提问方向队列内容无效"
        }
        require(state.lastQuestion == null || state.lastQuestion in questions.indices) { "上一题编号无效" }
        require(state.designatedQuestion == null || state.designatedQuestion in questions.indices) {
            "指定题目编号无效"
        }
    }
}
