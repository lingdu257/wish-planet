package top.jianpushibie.wishplanet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class OfflineStore(context: Context) {
    private val preferences = context.getSharedPreferences("wish_planet_offline_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun load(): OfflineState {
        val raw = preferences.getString(STATE_KEY, null) ?: return defaultState()
        return try {
            parseState(JSONObject(raw))
        } catch (error: Exception) {
            preferences.edit().putString(CORRUPT_KEY, raw).remove(STATE_KEY).commit()
            defaultState()
        }
    }

    @Synchronized
    fun spin(wheelId: String): Pair<OfflineState, SpinReceipt> {
        val current = load()
        val wheel = current.wheels.firstOrNull { it.id == wheelId }
            ?: throw IllegalArgumentException("找不到这个转盘")
        val index = weightedIndex(wheel.options.map { it.weight })
        val selected = wheel.options[index]
        val nextPoints = applyPointDelta(current.points, selected.pointsDelta)
        val applied = nextPoints - current.points
        val note = if (applied == selected.pointsDelta) "" else "积分变化受当前余额或上限限制"
        val entry = OfflineHistoryEntry(
            id = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis(),
            kind = "spin",
            wheelTitle = wheel.title,
            optionLabel = selected.label,
            delta = applied,
            balanceAfter = nextPoints,
            note = note
        )
        val next = current.copy(
            points = nextPoints,
            history = (listOf(entry) + current.history).take(MAX_HISTORY)
        )
        persist(next)
        return next to SpinReceipt(
            wheelTitle = wheel.title,
            labels = wheel.options.map { it.label },
            index = index,
            selectedLabel = selected.label,
            requestedDelta = selected.pointsDelta,
            appliedDelta = applied,
            balanceAfter = nextPoints
        )
    }

    @Synchronized
    fun adjustPoints(delta: Int, note: String): OfflineState {
        require(delta != 0) { "请输入非零积分变化" }
        require(delta in -MAX_MANUAL_CHANGE..MAX_MANUAL_CHANGE) { "单次调整不能超过1000000积分" }
        val current = load()
        val nextPoints = applyPointDelta(current.points, delta)
        require(delta >= 0 || nextPoints == current.points + delta) { "积分不足，不能扣除这么多积分" }
        val applied = nextPoints - current.points
        require(applied != 0) { "积分余额已达到上限" }
        val finalNote = when {
            applied == delta -> note.trim().take(80)
            else -> (note.trim() + "（受积分上限限制，实际增加" + applied + "分）").take(80)
        }
        val entry = OfflineHistoryEntry(
            id = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis(),
            kind = "adjust",
            wheelTitle = "积分调整",
            optionLabel = if (applied > 0) "手动增加积分" else "手动扣除积分",
            delta = applied,
            balanceAfter = nextPoints,
            note = finalNote
        )
        val next = current.copy(
            points = nextPoints,
            history = (listOf(entry) + current.history).take(MAX_HISTORY)
        )
        persist(next)
        return next
    }

    @Synchronized
    fun saveWheel(id: String?, title: String, options: List<WheelOption>): OfflineState {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= 24) { "转盘名称需为1到24个字" }
        validateOptions(options)
        val current = load()
        val existing = id?.let { key -> current.wheels.firstOrNull { it.id == key } }
        if (existing == null) require(current.wheels.size < MAX_WHEELS) { "最多创建20个转盘" }
        val wheel = WheelDefinition(
            id = existing?.id ?: UUID.randomUUID().toString(),
            title = cleanTitle,
            options = options,
            system = existing?.system ?: false
        )
        val wheels = if (existing == null) current.wheels + wheel
            else current.wheels.map { if (it.id == existing.id) wheel else it }
        val next = current.copy(wheels = wheels)
        persist(next)
        return next
    }

    @Synchronized
    fun deleteWheel(id: String): OfflineState {
        val current = load()
        val wheel = current.wheels.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("找不到这个转盘")
        require(!wheel.system) { "系统积分转盘不能删除" }
        val next = current.copy(wheels = current.wheels.filterNot { it.id == id })
        persist(next)
        return next
    }

    @Synchronized
    fun exportBackup(): String {
        val root = JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", DATA_VERSION)
            .put("exported_at", System.currentTimeMillis())
            .put("state", stateToJson(load()))
        return root.toString(2)
    }

    @Synchronized
    fun importBackup(raw: String): OfflineState {
        require(raw.length <= MAX_BACKUP_CHARS) { "备份文件过大" }
        val root = JSONObject(raw)
        require(root.optString("format") == BACKUP_FORMAT) { "这不是心愿乐园离线备份文件" }
        require(root.optInt("version") == DATA_VERSION) { "备份版本不兼容" }
        val restored = parseState(root.getJSONObject("state"))
        persist(restored)
        return restored
    }

    @Synchronized
    fun reset(): OfflineState {
        val fresh = defaultState()
        persist(fresh)
        return fresh
    }

    private fun persist(state: OfflineState) {
        validateState(state)
        val committed = preferences.edit().putString(STATE_KEY, stateToJson(state).toString()).commit()
        check(committed) { "本地保存失败，请检查手机存储空间" }
    }

    private fun parseState(root: JSONObject): OfflineState {
        val wheelArray = root.optJSONArray("wheels") ?: JSONArray()
        val wheels = (0 until wheelArray.length()).mapNotNull wheelLoop@ { index ->
            val row = wheelArray.optJSONObject(index) ?: return@wheelLoop null
            val optionArray = row.optJSONArray("options") ?: JSONArray()
            val options = (0 until optionArray.length()).mapNotNull optionLoop@ { optionIndex ->
                val option = optionArray.optJSONObject(optionIndex) ?: return@optionLoop null
                WheelOption(
                    id = option.optString("id"),
                    label = option.optString("label"),
                    weight = option.optInt("weight", 1),
                    pointsDelta = option.optInt("points_delta", 0)
                )
            }
            WheelDefinition(
                id = row.optString("id"),
                title = row.optString("title"),
                options = options,
                system = row.optBoolean("system", false)
            )
        }
        val historyArray = root.optJSONArray("history") ?: JSONArray()
        val history = (0 until historyArray.length()).mapNotNull historyLoop@ { index ->
            val row = historyArray.optJSONObject(index) ?: return@historyLoop null
            OfflineHistoryEntry(
                id = row.optString("id"),
                createdAt = row.optLong("created_at"),
                kind = row.optString("kind", "spin"),
                wheelTitle = row.optString("wheel_title"),
                optionLabel = row.optString("option_label"),
                delta = row.optInt("delta"),
                balanceAfter = row.optInt("balance_after"),
                note = row.optString("note")
            )
        }
        val state = OfflineState(
            points = root.optInt("points", 0),
            wheels = wheels,
            history = history
        )
        validateState(state)
        return state
    }

    private fun stateToJson(state: OfflineState): JSONObject {
        val wheels = JSONArray()
        state.wheels.forEach { wheel ->
            val options = JSONArray()
            wheel.options.forEach { option ->
                options.put(
                    JSONObject()
                        .put("id", option.id)
                        .put("label", option.label)
                        .put("weight", option.weight)
                        .put("points_delta", option.pointsDelta)
                )
            }
            wheels.put(
                JSONObject()
                    .put("id", wheel.id)
                    .put("title", wheel.title)
                    .put("system", wheel.system)
                    .put("options", options)
            )
        }
        val history = JSONArray()
        state.history.forEach { entry ->
            history.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("created_at", entry.createdAt)
                    .put("kind", entry.kind)
                    .put("wheel_title", entry.wheelTitle)
                    .put("option_label", entry.optionLabel)
                    .put("delta", entry.delta)
                    .put("balance_after", entry.balanceAfter)
                    .put("note", entry.note)
            )
        }
        return JSONObject()
            .put("points", state.points)
            .put("wheels", wheels)
            .put("history", history)
    }

    private fun validateState(state: OfflineState) {
        require(state.points >= 0) { "积分余额不能为负数" }
        require(state.wheels.isNotEmpty() && state.wheels.size <= MAX_WHEELS) { "转盘数量无效" }
        require(state.wheels.map { it.id }.distinct().size == state.wheels.size) { "转盘编号重复" }
        state.wheels.forEach { validateWheel(it) }
        require(state.history.size <= MAX_HISTORY) { "积分记录数量超出上限" }
        require(state.history.all { it.id.isNotBlank() && it.balanceAfter >= 0 }) { "积分记录无效" }
    }

    private fun validateWheel(wheel: WheelDefinition) {
        require(wheel.id.isNotBlank()) { "转盘编号不能为空" }
        require(wheel.title.isNotBlank() && wheel.title.length <= 24) { "转盘名称需为1到24个字" }
        validateOptions(wheel.options)
    }

    private fun validateOptions(options: List<WheelOption>) {
        require(options.size in 2..32) { "每个转盘需要2到32个选项" }
        require(options.map { it.id }.distinct().size == options.size) { "选项编号重复" }
        require(options.all { it.label.isNotBlank() && it.label.length <= 28 }) { "选项名称需为1到28个字" }
        require(options.all { it.weight in 1..1000 }) { "每个选项的权重需为1到1000" }
        require(options.all { it.pointsDelta in -100000..100000 }) { "单个选项的积分变化超出范围" }
        require(options.sumOf { it.weight } <= 32000) { "权重总和不能超过32000" }
    }

    private fun defaultState(): OfflineState {
        val weights = listOf(30, 24, 18, 12, 8, 6, 4, 3, 2, 1)
        val pointsWheel = WheelDefinition(
            id = "wheel-points",
            title = "幸运积分转盘",
            options = (1..10).map { points ->
                WheelOption(
                    id = "points-" + points,
                    label = "+" + points + "积分",
                    weight = weights[points - 1],
                    pointsDelta = points
                )
            },
            system = true
        )
        val choiceWheel = WheelDefinition(
            id = "wheel-choice",
            title = "随机选择转盘",
            options = listOf("选项A", "选项B", "选项C", "选项D").mapIndexed { index, label ->
                WheelOption("choice-" + index, label, 1, 0)
            }
        )
        return OfflineState(points = 0, wheels = listOf(pointsWheel, choiceWheel), history = emptyList())
    }

    private companion object {
        const val STATE_KEY = "state_v1"
        const val CORRUPT_KEY = "corrupt_state_backup"
        const val BACKUP_FORMAT = "wish-planet-offline"
        const val DATA_VERSION = 1
        const val MAX_HISTORY = 500
        const val MAX_WHEELS = 20
        const val MAX_MANUAL_CHANGE = 1_000_000
        const val MAX_BACKUP_CHARS = 2_000_000
    }
}
