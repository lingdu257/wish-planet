package top.jianpushibie.wishplanet

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteException
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

internal class OfflineStore(
    context: Context,
    databaseName: String = DATABASE_NAME,
    private val random: Random = Random.Default,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val helper = OfflineDatabaseHelper(appContext, databaseName)

    init {
        helper.setWriteAheadLoggingEnabled(true)
        initializeIfNeeded()
    }

    @Synchronized
    fun load(): OfflineState {
        transaction { db -> releaseDueSpinPoints(db) }
        return readState(helper.readableDatabase)
    }

    @Synchronized
    fun spin(wheelId: String): Pair<OfflineState, SpinReceipt> {
        val receipt = transaction { db ->
            val wheel = readWheels(db).firstOrNull { it.id == wheelId }
                ?: throw IllegalArgumentException("找不到这个转盘")
            val index = weightedIndex(wheel.options.map { it.weight })
            val selected = wheel.options[index]
            val applied = changePoints(
                db = db,
                accountKey = WalletAccounts.REWARD,
                requestedDelta = selected.pointsDelta,
                eventType = "wheel_spin",
                wheelTitle = wheel.title,
                optionLabel = selected.label,
                note = if (selected.pointsDelta == 0) "本次抽取不改变积分" else "",
                transactionId = UUID.randomUUID().toString(),
                allowPartial = true
            )
            val after = walletBalance(db, WalletAccounts.REWARD)
            val total = totalBalance(db)
            SpinReceipt(
                wheelTitle = wheel.title,
                labels = wheel.options.map { it.label },
                index = index,
                selectedLabel = selected.label,
                requestedDelta = selected.pointsDelta,
                appliedDelta = applied,
                accountKey = WalletAccounts.REWARD,
                balanceAfter = after,
                totalBalanceAfter = total.toInt()
            )
        }
        return load() to receipt
    }

    @Synchronized
    fun adjustPoints(
        delta: Int,
        note: String,
        accountKey: String = WalletAccounts.REWARD
    ): OfflineState {
        require(delta != 0) { "请输入非零积分变化" }
        require(delta in -MAX_MANUAL_CHANGE..MAX_MANUAL_CHANGE) {
            "单次调整不能超过1000000积分"
        }
        WalletAccounts.requireValid(accountKey)
        transaction { db ->
            changePoints(
                db = db,
                accountKey = accountKey,
                requestedDelta = delta,
                eventType = "manual_adjustment",
                wheelTitle = "积分调整",
                optionLabel = if (delta > 0) "手动增加" else "手动扣除",
                note = note.trim().take(80),
                transactionId = UUID.randomUUID().toString(),
                allowPartial = false
            )
        }
        return load()
    }

    @Synchronized
    fun settleMatch(input: MatchInput, settledAt: Long = System.currentTimeMillis()): Pair<OfflineState, MatchRecord> {
        MatchScoreCalculator.validate(input)
        val record = transaction { db ->
            val existing = readMatches(db).firstOrNull { it.input.matchId == input.matchId }
            if (existing != null) {
                require(existing.input == input) { "这个对局编号已经用于另一份战绩，不能重复提交不同内容" }
                return@transaction existing
            }

            val previousStreak = readMatches(db).lastOrNull()?.breakdown?.streakAfter ?: 0
            val breakdown = MatchScoreCalculator.calculate(input, previousStreak)
            val (dayKey, weekKey) = MatchScoreCalculator.periodKeys(settledAt)
            val todayEarned = sumMatchEarned(db, "day_key", dayKey)
            val weekEarned = sumMatchEarned(db, "week_key", weekKey)
            val totalRemaining = (Int.MAX_VALUE.toLong() - totalBalance(db)).coerceAtLeast(0L)
            val earned = minOf(
                breakdown.rawScore.toLong(),
                MatchScoreCalculator.PER_MATCH_CAP.toLong(),
                (MatchScoreCalculator.DAILY_CAP - todayEarned).coerceAtLeast(0).toLong(),
                (MatchScoreCalculator.WEEKLY_CAP - weekEarned).coerceAtLeast(0).toLong(),
                totalRemaining
            ).toInt()

            val capNote = if (earned < breakdown.rawScore) {
                "原始得分" + breakdown.rawScore + "分；受单局30分、每日80分、每周400分或积分总额上限限制，实际入账" + earned + "分。"
            } else {
                "本局原始得分" + breakdown.rawScore + "分，实际入账" + earned + "分。"
            }
            changePoints(
                db = db,
                accountKey = WalletAccounts.BATTLE,
                requestedDelta = earned,
                eventType = "match_settlement",
                wheelTitle = "战绩结算",
                optionLabel = "第" + input.rank + "名 · 淘汰" + input.kills + " · +" + earned + "分",
                note = capNote,
                transactionId = input.matchId,
                allowPartial = false,
                createdAt = settledAt
            )
            val settled = MatchRecord(
                input = input,
                createdAt = settledAt,
                dayKey = dayKey,
                weekKey = weekKey,
                streakBefore = previousStreak,
                rawScore = breakdown.rawScore,
                earned = earned
            )
            insertMatch(db, settled)
            val allocation = OfflineSpinEngine.allocate(
                matchId = input.matchId,
                createdAt = settledAt,
                state = readSpinRoundState(db),
                random = random
            )
            writeSpinRoundState(db, allocation.nextState)
            insertSpin(db, allocation.record)
            settled
        }
        return load() to record
    }

    @Synchronized
    fun claimSpin(matchId: String): Pair<OfflineState, SpinRecord> {
        val claimed = transaction { db ->
            val current = readSpin(db, matchId) ?: throw IllegalArgumentException("找不到本局免费抽奖")
            if (current.state == SpinStates.PENDING) {
                updateSpin(db, current.copy(state = SpinStates.REVEALED))
            }
            releaseDueSpinPoints(db)
            readSpin(db, matchId) ?: throw IllegalStateException("抽奖记录读取失败")
        }
        return load() to claimed
    }

    @Synchronized
    fun chooseTruthQuestion(matchId: String): Pair<OfflineState, SpinRecord> {
        val selected = transaction { db ->
            val current = readSpin(db, matchId) ?: throw IllegalArgumentException("找不到本局真心话")
            require(current.kind == SpinKinds.TRUTH) { "本局不是真心话结果" }
            require(current.state == SpinStates.REVEALED) { "请先开启本局免费抽奖" }
            val round = readSpinRoundState(db)
            val designated = if (current.questionIndex == null) {
                current.designatedQuestion ?: round.designatedQuestion
            } else {
                round.designatedQuestion
            }
            val selection = OfflineSpinEngine.chooseQuestion(
                lastQuestion = round.lastQuestion,
                designatedQuestion = designated,
                random = random
            )
            updateSpin(
                db,
                current.copy(
                    designatedQuestion = if (selection.mode == "designated") designated else null,
                    questionIndex = selection.index,
                    questionMode = selection.mode,
                    skipped = false
                )
            )
            writeSpinRoundState(
                db,
                round.copy(
                    lastQuestion = selection.index,
                    designatedQuestion = if (designated != null) null else round.designatedQuestion
                )
            )
            readSpin(db, matchId) ?: throw IllegalStateException("题目转盘结果读取失败")
        }
        return load() to selected
    }

    @Synchronized
    fun finishTruth(matchId: String): OfflineState {
        transaction { db ->
            val current = readSpin(db, matchId) ?: throw IllegalArgumentException("找不到本局真心话")
            require(current.kind == SpinKinds.TRUTH) { "本局不是真心话结果" }
            if (current.state == SpinStates.COMPLETED) return@transaction
            require(current.state == SpinStates.REVEALED && current.questionIndex != null) {
                "请先完成第二轮题目转盘"
            }
            updateSpin(db, current.copy(state = SpinStates.COMPLETED))
        }
        return load()
    }

    @Synchronized
    fun skipTruth(matchId: String): OfflineState {
        transaction { db ->
            val current = readSpin(db, matchId) ?: throw IllegalArgumentException("找不到本局真心话")
            require(current.kind == SpinKinds.TRUTH) { "本局不是真心话结果" }
            if (current.state == SpinStates.COMPLETED && current.skipped) return@transaction
            require(current.state == SpinStates.REVEALED) { "请先开启本局免费抽奖" }
            updateSpin(db, current.copy(state = SpinStates.COMPLETED, skipped = true))
        }
        return load()
    }

    @Synchronized
    fun setDesignatedQuestion(questionIndex: Int?): OfflineState {
        require(questionIndex == null || questionIndex in OfflineSpinEngine.questions.indices) {
            "指定题目编号无效"
        }
        transaction { db ->
            val current = readSpinRoundState(db)
            writeSpinRoundState(db, current.copy(designatedQuestion = questionIndex))
        }
        return load()
    }

    @Synchronized
    fun releaseDeferredSpinPoints(): OfflineState {
        transaction { db -> releaseDueSpinPoints(db) }
        return load()
    }

    @Synchronized
    fun saveWheel(id: String?, title: String, options: List<WheelOption>): OfflineState {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty() && cleanTitle.length <= 24) { "转盘名称需为1到24个字" }
        validateOptions(options)
        transaction { db ->
            val currentWheels = readWheels(db)
            val existing = id?.let { key -> currentWheels.firstOrNull { it.id == key } }
            if (id != null && existing == null) throw IllegalArgumentException("找不到这个转盘")
            if (existing == null) require(currentWheels.size < MAX_WHEELS) { "最多创建20个转盘" }
            val wheel = WheelDefinition(
                id = existing?.id ?: UUID.randomUUID().toString(),
                title = cleanTitle,
                options = options,
                system = existing?.system ?: false,
                sortOrder = existing?.sortOrder ?: ((currentWheels.maxOfOrNull { it.sortOrder } ?: -1) + 1)
            )
            val values = ContentValues().apply {
                put("wheel_id", wheel.id)
                put("title", wheel.title)
                put("is_system", if (wheel.system) 1 else 0)
                put("sort_order", wheel.sortOrder)
                put("updated_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict(
                "wheel_definitions",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.delete("wheel_options", "wheel_id=?", arrayOf(wheel.id))
            insertWheelOptions(db, wheel)
        }
        return load()
    }

    @Synchronized
    fun deleteWheel(id: String): OfflineState {
        transaction { db ->
            val wheel = readWheels(db).firstOrNull { it.id == id }
                ?: throw IllegalArgumentException("找不到这个转盘")
            require(!wheel.system) { "系统积分转盘不能删除" }
            db.delete("wheel_definitions", "wheel_id=?", arrayOf(id))
        }
        return load()
    }

    @Synchronized
    fun exportBackup(): String {
        val db = helper.readableDatabase
        val root = JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", DATA_VERSION)
            .put("exported_at", System.currentTimeMillis())
            .put("state", snapshotToJson(readSnapshot(db)))
        return root.toString(2)
    }

    @Synchronized
    fun importBackup(raw: String): OfflineState {
        require(raw.length <= MAX_BACKUP_CHARS) { "备份文件过大" }
        val root = JSONObject(raw)
        require(root.optString("format") == BACKUP_FORMAT) { "这不是心愿乐园离线备份文件" }
        val version = root.optInt("version")
        val snapshot = when (version) {
            1 -> legacySnapshotFromJson(root.getJSONObject("state"))
            2 -> snapshotFromJson(root.getJSONObject("state"))
            3 -> snapshotFromJson(root.getJSONObject("state"))
            4 -> {
                val data = root.getJSONObject("state")
                require(data.has("spin_round_state") && data.has("spins")) {
                    "V4备份缺少免费抽奖数据"
                }
                snapshotFromJson(data)
            }
            DATA_VERSION -> {
                val data = root.getJSONObject("state")
                require(data.has("spin_round_state") && data.has("spins")) {
                    "V5备份缺少免费抽奖数据"
                }
                val rows = data.getJSONArray("spins")
                require((0 until rows.length()).all { rows.getJSONObject(it).has("skipped") }) {
                    "V5备份缺少真心话跳过状态"
                }
                snapshotFromJson(data)
            }
            else -> throw IllegalArgumentException("备份版本不兼容")
        }
        validateSnapshot(snapshot)
        transaction { db -> replaceSnapshot(db, snapshot) }
        return load()
    }

    @Synchronized
    fun reset(): OfflineState {
        val fresh = defaultWheels()
        val snapshot = BackupSnapshot(
            battlePoints = 0,
            rewardPoints = 0,
            wheels = fresh,
            ledger = emptyList(),
            legacyHistory = emptyList(),
            matches = emptyList(),
            spinRoundState = SpinRoundState(),
            spins = emptyList(),
            spinDataPresent = true
        )
        transaction { db -> replaceSnapshot(db, snapshot) }
        return load()
    }

    @Synchronized
    fun close() {
        helper.close()
    }

    private fun initializeIfNeeded() {
        transaction { db ->
            if (metadata(db, META_LEGACY_MIGRATION) == "done") return@transaction
            val raw = preferences.getString(LEGACY_STATE_KEY, null)
            if (raw.isNullOrBlank()) {
                insertDefaultWheels(db)
            } else {
                val legacy = runCatching { legacySnapshotFromJson(JSONObject(raw)) }
                if (legacy.isSuccess) {
                    insertLegacySnapshot(db, legacy.getOrThrow())
                } else {
                    preferences.edit().putString(CORRUPT_KEY, raw).commit()
                    insertDefaultWheels(db)
                }
            }
            setMetadata(db, META_LEGACY_MIGRATION, "done")
        }
    }

    private fun insertLegacySnapshot(db: SQLiteDatabase, snapshot: BackupSnapshot) {
        setWalletBalance(db, WalletAccounts.BATTLE, 0)
        setWalletBalance(db, WalletAccounts.REWARD, snapshot.rewardPoints)
        snapshot.wheels.forEach { wheel ->
            insertWheel(db, wheel)
        }
        val now = System.currentTimeMillis()
        val opening = LedgerRecord(
            seq = null,
            id = UUID.randomUUID().toString(),
            transactionId = "legacy-opening-" + UUID.randomUUID().toString(),
            accountKey = WalletAccounts.REWARD,
            eventType = "legacy_opening_balance",
            wheelTitle = "旧版数据迁移",
            optionLabel = "旧版单一积分余额",
            delta = snapshot.rewardPoints,
            balanceAfter = snapshot.rewardPoints,
            note = "旧版没有区分战绩积分与奖励积分，原余额完整保留在奖励积分账户；后续新增战绩积分单独记账。",
            createdAt = now
        )
        insertLedger(db, opening)
        snapshot.legacyHistory.forEach { insertLegacyHistory(db, it) }
    }

    private fun readState(db: SQLiteDatabase): OfflineState {
        val battle = walletBalance(db, WalletAccounts.BATTLE)
        val reward = walletBalance(db, WalletAccounts.REWARD)
        val wheels = readWheels(db)
        val matches = readMatches(db)
        val spins = readSpins(db)
        val spinRoundState = readSpinRoundState(db)
        val history = (readLedger(db).map { it.toHistory() } + readLegacyHistory(db))
            .sortedWith(compareByDescending<OfflineHistoryEntry> { it.createdAt }.thenByDescending { it.id })
        val (todayKey, weekKey) = MatchScoreCalculator.periodKeys(System.currentTimeMillis())
        val todayEarned = matches.filter { it.dayKey == todayKey }.sumOf { it.earned }
        val weekEarned = matches.filter { it.weekKey == weekKey }.sumOf { it.earned }
        val currentStreak = matches.lastOrNull()?.breakdown?.streakAfter ?: 0
        return OfflineState(
            battlePoints = battle,
            rewardPoints = reward,
            wheels = wheels,
            history = history,
            matches = matches,
            matchQuota = MatchScoreCalculator.quotaAfter(todayEarned, weekEarned, currentStreak),
            spins = spins,
            spinQuota = spinQuota(db, spins),
            spinRoundState = spinRoundState
        )
    }

    private fun readSnapshot(db: SQLiteDatabase): BackupSnapshot {
        return BackupSnapshot(
            battlePoints = walletBalance(db, WalletAccounts.BATTLE),
            rewardPoints = walletBalance(db, WalletAccounts.REWARD),
            wheels = readWheels(db),
            ledger = readLedger(db),
            legacyHistory = readLegacyHistory(db),
            matches = readMatches(db),
            spinRoundState = readSpinRoundState(db),
            spins = readSpins(db),
            spinDataPresent = true
        )
    }

    private fun changePoints(
        db: SQLiteDatabase,
        accountKey: String,
        requestedDelta: Int,
        eventType: String,
        wheelTitle: String,
        optionLabel: String,
        note: String,
        transactionId: String,
        allowPartial: Boolean,
        createdAt: Long = System.currentTimeMillis()
    ): Int {
        WalletAccounts.requireValid(accountKey)
        val current = walletBalance(db, accountKey)
        val total = totalBalance(db)
        val applied = when {
            requestedDelta > 0 -> minOf(
                requestedDelta.toLong(),
                (Int.MAX_VALUE.toLong() - total).coerceAtLeast(0L)
            ).toInt()
            requestedDelta < 0 -> -minOf(
                -requestedDelta.toLong(),
                current.toLong()
            ).toInt()
            else -> 0
        }
        if (!allowPartial) {
            require(applied == requestedDelta) {
                if (requestedDelta < 0) "该积分账户余额不足，不能扣除这么多积分"
                else "总积分已达到上限，不能继续增加"
            }
        }
        val after = current + applied
        val finalNote = if (applied != requestedDelta && note.isBlank()) {
            "积分变化受当前账户余额或总积分上限限制"
        } else note
        setWalletBalance(db, accountKey, after)
        insertLedger(
            db,
            LedgerRecord(
                seq = null,
                id = UUID.randomUUID().toString(),
                transactionId = transactionId,
                accountKey = accountKey,
                eventType = eventType,
                wheelTitle = wheelTitle,
                optionLabel = optionLabel,
                delta = applied,
                balanceAfter = after,
                note = finalNote,
                createdAt = createdAt
            )
        )
        return applied
    }

    private fun sumMatchEarned(db: SQLiteDatabase, column: String, key: String): Int {
        require(column == "day_key" || column == "week_key")
        db.rawQuery(
            "SELECT COALESCE(SUM(earned),0) FROM match_records WHERE " + column + "=?",
            arrayOf(key)
        ).use { cursor ->
            check(cursor.moveToFirst())
            return cursor.getInt(0)
        }
    }

    private fun insertMatch(db: SQLiteDatabase, row: MatchRecord) {
        val input = row.input
        val values = ContentValues().apply {
            put("match_id", input.matchId)
            put("created_at", row.createdAt)
            put("day_key", row.dayKey)
            put("week_key", row.weekKey)
            put("kills", input.kills)
            put("rank", input.rank)
            put("grenade_kills", input.grenadeKills)
            put("squad_wipes", input.squadWipes)
            put("rescues", input.rescues)
            put("revenge", input.revenge)
            put("task_points", input.taskPoints)
            put("teamwork", if (input.teamwork) 1 else 0)
            put("teammate_alive", if (input.teammateAlive) 1 else 0)
            put("teammate_zero_kills_alive", if (input.teammateZeroKillsAlive) 1 else 0)
            put("streak_before", row.streakBefore)
            put("raw_score", row.rawScore)
            put("earned", row.earned)
        }
        db.insertOrThrow("match_records", null, values)
    }

    private fun readMatches(db: SQLiteDatabase): List<MatchRecord> {
        val rows = mutableListOf<MatchRecord>()
        db.query(
            "match_records",
            arrayOf(
                "match_id", "created_at", "day_key", "week_key", "kills", "rank",
                "grenade_kills", "squad_wipes", "rescues", "revenge", "task_points",
                "teamwork", "teammate_alive", "teammate_zero_kills_alive",
                "streak_before", "raw_score", "earned"
            ),
            null, null, null, null, "seq ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val input = MatchInput(
                    matchId = cursor.getString(0),
                    kills = cursor.getInt(4),
                    rank = cursor.getInt(5),
                    grenadeKills = cursor.getInt(6),
                    squadWipes = cursor.getInt(7),
                    rescues = cursor.getInt(8),
                    revenge = cursor.getInt(9),
                    taskPoints = cursor.getInt(10),
                    teamwork = cursor.getInt(11) == 1,
                    teammateAlive = cursor.getInt(12) == 1,
                    teammateZeroKillsAlive = cursor.getInt(13) == 1
                )
                rows.add(
                    MatchRecord(
                        input = input,
                        createdAt = cursor.getLong(1),
                        dayKey = cursor.getString(2),
                        weekKey = cursor.getString(3),
                        streakBefore = cursor.getInt(14),
                        rawScore = cursor.getInt(15),
                        earned = cursor.getInt(16)
                    )
                )
            }
        }
        return rows
    }

    private fun readSpinRoundState(db: SQLiteDatabase): SpinRoundState {
        db.query(
            "spin_round_state",
            arrayOf(
                "truth_queue", "truth_group_id", "truth_group_position", "truth_group_total",
                "asker_queue", "asker_group_id", "asker_group_position",
                "last_question", "designated_question"
            ),
            "id=1", null, null, null, null
        ).use { cursor ->
            check(cursor.moveToFirst()) { "真心话队列状态不存在" }
            val truthArray = JSONArray(cursor.getString(0))
            val askerArray = JSONArray(cursor.getString(4))
            val state = SpinRoundState(
                truthQueue = (0 until truthArray.length()).map { truthArray.getBoolean(it) },
                truthGroupId = cursor.getString(1),
                truthGroupPosition = cursor.getInt(2),
                truthGroupTotal = cursor.getInt(3),
                askerQueue = (0 until askerArray.length()).map { askerArray.getString(it) },
                askerGroupId = cursor.getString(5),
                askerGroupPosition = cursor.getInt(6),
                lastQuestion = if (cursor.isNull(7)) null else cursor.getInt(7),
                designatedQuestion = if (cursor.isNull(8)) null else cursor.getInt(8)
            )
            OfflineSpinEngine.validateRoundState(state)
            return state
        }
    }

    private fun writeSpinRoundState(db: SQLiteDatabase, state: SpinRoundState) {
        OfflineSpinEngine.validateRoundState(state)
        val truth = JSONArray().apply { state.truthQueue.forEach { put(it) } }
        val askers = JSONArray().apply { state.askerQueue.forEach { put(it) } }
        val values = ContentValues().apply {
            put("truth_queue", truth.toString())
            put("truth_group_id", state.truthGroupId)
            put("truth_group_position", state.truthGroupPosition)
            put("truth_group_total", state.truthGroupTotal)
            put("asker_queue", askers.toString())
            put("asker_group_id", state.askerGroupId)
            put("asker_group_position", state.askerGroupPosition)
            if (state.lastQuestion == null) putNull("last_question") else put("last_question", state.lastQuestion)
            if (state.designatedQuestion == null) putNull("designated_question") else put("designated_question", state.designatedQuestion)
        }
        check(db.update("spin_round_state", values, "id=1", null) == 1) { "真心话队列状态保存失败" }
    }

    private fun insertSpin(db: SQLiteDatabase, row: SpinRecord) {
        val values = ContentValues().apply {
            put("match_id", row.matchId)
            put("created_at", row.createdAt)
            put("kind", row.kind)
            put("points", row.points)
            put("credited", row.credited)
            put("asker", row.asker)
            put("truth_group_id", row.truthGroupId)
            put("truth_group_position", row.truthGroupPosition)
            put("truth_group_total", row.truthGroupTotal)
            put("asker_group_id", row.askerGroupId)
            put("asker_group_position", row.askerGroupPosition)
            put("state", row.state)
            put("skipped", if (row.skipped) 1 else 0)
            if (row.designatedQuestion == null) putNull("designated_question") else put("designated_question", row.designatedQuestion)
            if (row.questionIndex == null) putNull("question_index") else put("question_index", row.questionIndex)
            put("question_mode", row.questionMode)
        }
        db.insertOrThrow("match_spins", null, values)
    }

    private fun readSpins(db: SQLiteDatabase): List<SpinRecord> {
        val rows = mutableListOf<SpinRecord>()
        db.query(
            "match_spins",
            arrayOf(
                "match_id", "created_at", "kind", "points", "credited", "asker",
                "truth_group_id", "truth_group_position", "truth_group_total",
                "asker_group_id", "asker_group_position", "state",
                "designated_question", "question_index", "question_mode", "skipped"
            ),
            null, null, null, null, "seq ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) rows.add(cursor.toSpinRecord())
        }
        return rows
    }

    private fun readSpin(db: SQLiteDatabase, matchId: String): SpinRecord? {
        db.query(
            "match_spins",
            arrayOf(
                "match_id", "created_at", "kind", "points", "credited", "asker",
                "truth_group_id", "truth_group_position", "truth_group_total",
                "asker_group_id", "asker_group_position", "state",
                "designated_question", "question_index", "question_mode", "skipped"
            ),
            "match_id=?", arrayOf(matchId), null, null, null
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toSpinRecord() else null
        }
    }

    private fun updateSpin(db: SQLiteDatabase, row: SpinRecord) {
        val values = ContentValues().apply {
            put("credited", row.credited)
            put("state", row.state)
            put("skipped", if (row.skipped) 1 else 0)
            if (row.designatedQuestion == null) putNull("designated_question") else put("designated_question", row.designatedQuestion)
            if (row.questionIndex == null) putNull("question_index") else put("question_index", row.questionIndex)
            put("question_mode", row.questionMode)
        }
        check(db.update("match_spins", values, "match_id=?", arrayOf(row.matchId)) == 1) {
            "本局免费抽奖状态保存失败"
        }
    }

    private fun releaseDueSpinPoints(db: SQLiteDatabase) {
        db.rawQuery(
            "SELECT 1 FROM match_spins WHERE kind='points' AND state='revealed' AND credited<points LIMIT 1",
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return
        }
        val timestamp = clock()
        val (todayKey, weekKey) = MatchScoreCalculator.periodKeys(timestamp)
        val credits = readLedger(db).filter { it.eventType == "spin_reward" }
        var todayUsed = credits.filter { MatchScoreCalculator.periodKeys(it.createdAt).first == todayKey }.sumOf { it.delta }
        var weekUsed = credits.filter { MatchScoreCalculator.periodKeys(it.createdAt).second == weekKey }.sumOf { it.delta }
        var total = totalBalance(db)
        val pending = readSpins(db).filter {
            it.kind == SpinKinds.POINTS &&
                it.state == SpinStates.REVEALED &&
                it.remainingPoints > 0
        }
        for (spin in pending) {
            val room = minOf(
                (OfflineSpinEngine.DAILY_CAP - todayUsed).coerceAtLeast(0),
                (OfflineSpinEngine.WEEKLY_CAP - weekUsed).coerceAtLeast(0),
                (Int.MAX_VALUE.toLong() - total).coerceAtLeast(0L).toInt()
            )
            if (room <= 0) break
            val amount = minOf(spin.remainingPoints, room)
            if (amount <= 0) continue
            val applied = changePoints(
                db = db,
                accountKey = WalletAccounts.REWARD,
                requestedDelta = amount,
                eventType = "spin_reward",
                wheelTitle = "每局免费幸运转盘",
                optionLabel = "本局抽中+" + spin.points + "奖励积分",
                note = if (amount < spin.remainingPoints) {
                    "本次发放" + amount + "分，剩余" + (spin.remainingPoints - amount) + "分待后续额度释放。"
                } else "",
                transactionId = spin.matchId + "-spin-credit-" + spin.credited,
                allowPartial = false,
                createdAt = timestamp
            )
            val credited = spin.credited + applied
            updateSpin(
                db,
                spin.copy(
                    credited = credited,
                    state = if (credited == spin.points) SpinStates.COMPLETED else SpinStates.REVEALED
                )
            )
            todayUsed += applied
            weekUsed += applied
            total += applied.toLong()
        }
    }

    private fun spinQuota(db: SQLiteDatabase, spins: List<SpinRecord>): SpinQuotaState {
        val (todayKey, weekKey) = MatchScoreCalculator.periodKeys(clock())
        val credits = readLedger(db).filter { it.eventType == "spin_reward" }
        val today = credits.filter { MatchScoreCalculator.periodKeys(it.createdAt).first == todayKey }.sumOf { it.delta }
        val week = credits.filter { MatchScoreCalculator.periodKeys(it.createdAt).second == weekKey }.sumOf { it.delta }
        val deferred = spins.filter {
            it.kind == SpinKinds.POINTS && it.state == SpinStates.REVEALED
        }.sumOf { it.remainingPoints }
        return SpinQuotaState(
            todayCredited = today,
            weekCredited = week,
            todayRemaining = (OfflineSpinEngine.DAILY_CAP - today).coerceAtLeast(0),
            weekRemaining = (OfflineSpinEngine.WEEKLY_CAP - week).coerceAtLeast(0),
            deferredPoints = deferred
        )
    }

    private fun Cursor.toSpinRecord(): SpinRecord = SpinRecord(
        matchId = getString(getColumnIndexOrThrow("match_id")),
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        kind = getString(getColumnIndexOrThrow("kind")),
        points = getInt(getColumnIndexOrThrow("points")),
        credited = getInt(getColumnIndexOrThrow("credited")),
        asker = if (isNull(getColumnIndexOrThrow("asker"))) null else getString(getColumnIndexOrThrow("asker")),
        truthGroupId = getString(getColumnIndexOrThrow("truth_group_id")),
        truthGroupPosition = getInt(getColumnIndexOrThrow("truth_group_position")),
        truthGroupTotal = getInt(getColumnIndexOrThrow("truth_group_total")),
        askerGroupId = if (isNull(getColumnIndexOrThrow("asker_group_id"))) null else getString(getColumnIndexOrThrow("asker_group_id")),
        askerGroupPosition = getInt(getColumnIndexOrThrow("asker_group_position")),
        state = getString(getColumnIndexOrThrow("state")),
        designatedQuestion = if (isNull(getColumnIndexOrThrow("designated_question"))) null else getInt(getColumnIndexOrThrow("designated_question")),
        questionIndex = if (isNull(getColumnIndexOrThrow("question_index"))) null else getInt(getColumnIndexOrThrow("question_index")),
        questionMode = if (isNull(getColumnIndexOrThrow("question_mode"))) null else getString(getColumnIndexOrThrow("question_mode")),
        skipped = getInt(getColumnIndexOrThrow("skipped")) == 1
    )

    private fun walletBalance(db: SQLiteDatabase, accountKey: String): Int {
        db.query(
            "wallet_accounts",
            arrayOf("balance"),
            "account_key=?",
            arrayOf(accountKey),
            null,
            null,
            null
        ).use { cursor ->
            check(cursor.moveToFirst()) { "积分账户不存在：" + accountKey }
            return cursor.getInt(0)
        }
    }

    private fun totalBalance(db: SQLiteDatabase): Long {
        db.rawQuery("SELECT COALESCE(SUM(balance),0) FROM wallet_accounts", null).use { cursor ->
            check(cursor.moveToFirst())
            return cursor.getLong(0)
        }
    }

    private fun setWalletBalance(db: SQLiteDatabase, accountKey: String, balance: Int) {
        require(balance >= 0) { "积分余额不能为负数" }
        val values = ContentValues().apply {
            put("balance", balance)
            put("updated_at", System.currentTimeMillis())
        }
        val changed = db.update("wallet_accounts", values, "account_key=?", arrayOf(accountKey))
        check(changed == 1) { "积分账户更新失败：" + accountKey }
    }

    private fun insertLedger(db: SQLiteDatabase, row: LedgerRecord) {
        val values = ContentValues().apply {
            if (row.seq != null) put("seq", row.seq)
            put("entry_id", row.id)
            put("transaction_id", row.transactionId)
            put("account_key", row.accountKey)
            put("event_type", row.eventType)
            put("wheel_title", row.wheelTitle)
            put("option_label", row.optionLabel)
            put("delta", row.delta)
            put("balance_after", row.balanceAfter)
            put("note", row.note)
            put("created_at", row.createdAt)
        }
        db.insertOrThrow("point_ledger", null, values)
    }

    private fun readLedger(db: SQLiteDatabase): List<LedgerRecord> {
        val rows = mutableListOf<LedgerRecord>()
        db.query(
            "point_ledger",
            arrayOf(
                "seq", "entry_id", "transaction_id", "account_key", "event_type",
                "wheel_title", "option_label", "delta", "balance_after", "note", "created_at"
            ),
            null, null, null, null, "seq ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) rows.add(cursor.toLedgerRecord())
        }
        return rows
    }

    private fun readLegacyHistory(db: SQLiteDatabase): List<OfflineHistoryEntry> {
        val rows = mutableListOf<OfflineHistoryEntry>()
        db.query(
            "legacy_history",
            arrayOf(
                "entry_id", "created_at", "kind", "wheel_title", "option_label",
                "delta", "balance_after", "note", "account_key"
            ),
            null, null, null, null, "created_at DESC, entry_id DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    OfflineHistoryEntry(
                        id = cursor.getString(0),
                        createdAt = cursor.getLong(1),
                        kind = cursor.getString(2),
                        wheelTitle = cursor.getString(3),
                        optionLabel = cursor.getString(4),
                        delta = cursor.getInt(5),
                        balanceAfter = cursor.getInt(6),
                        note = cursor.getString(7),
                        accountKey = cursor.getString(8),
                        transactionId = "legacy-" + cursor.getString(0),
                        legacy = true
                    )
                )
            }
        }
        return rows
    }

    private fun insertLegacyHistory(db: SQLiteDatabase, row: OfflineHistoryEntry) {
        val values = ContentValues().apply {
            put("entry_id", row.id)
            put("created_at", row.createdAt)
            put("kind", row.kind)
            put("wheel_title", row.wheelTitle)
            put("option_label", row.optionLabel)
            put("delta", row.delta)
            put("balance_after", row.balanceAfter)
            put("note", row.note)
            put("account_key", WalletAccounts.REWARD)
        }
        db.insertOrThrow("legacy_history", null, values)
    }

    private fun readWheels(db: SQLiteDatabase): List<WheelDefinition> {
        val wheels = mutableListOf<WheelDefinition>()
        db.query(
            "wheel_definitions",
            arrayOf("wheel_id", "title", "is_system", "sort_order"),
            null, null, null, null, "sort_order ASC, wheel_id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val options = mutableListOf<WheelOption>()
                db.query(
                    "wheel_options",
                    arrayOf("option_id", "label", "weight", "points_delta"),
                    "wheel_id=?",
                    arrayOf(id),
                    null,
                    null,
                    "sort_order ASC, option_id ASC"
                ).use { optionCursor ->
                    while (optionCursor.moveToNext()) {
                        options.add(
                            WheelOption(
                                id = optionCursor.getString(0),
                                label = optionCursor.getString(1),
                                weight = optionCursor.getInt(2),
                                pointsDelta = optionCursor.getInt(3)
                            )
                        )
                    }
                }
                wheels.add(
                    WheelDefinition(
                        id = id,
                        title = cursor.getString(1),
                        options = options,
                        system = cursor.getInt(2) == 1,
                        sortOrder = cursor.getInt(3)
                    )
                )
            }
        }
        return wheels
    }

    private fun insertWheel(db: SQLiteDatabase, wheel: WheelDefinition) {
        val values = ContentValues().apply {
            put("wheel_id", wheel.id)
            put("title", wheel.title)
            put("is_system", if (wheel.system) 1 else 0)
            put("sort_order", wheel.sortOrder)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertOrThrow("wheel_definitions", null, values)
        insertWheelOptions(db, wheel)
    }

    private fun insertWheelOptions(db: SQLiteDatabase, wheel: WheelDefinition) {
        wheel.options.forEachIndexed { index, option ->
            val values = ContentValues().apply {
                put("option_id", option.id)
                put("wheel_id", wheel.id)
                put("label", option.label)
                put("weight", option.weight)
                put("points_delta", option.pointsDelta)
                put("sort_order", index)
            }
            db.insertOrThrow("wheel_options", null, values)
        }
    }

    private fun insertDefaultWheels(db: SQLiteDatabase) {
        defaultWheels().forEach { insertWheel(db, it) }
    }

    private fun replaceSnapshot(db: SQLiteDatabase, snapshot: BackupSnapshot) {
        db.execSQL("DROP TRIGGER IF EXISTS point_ledger_no_update")
        db.execSQL("DROP TRIGGER IF EXISTS point_ledger_no_delete")
        db.execSQL("DROP TRIGGER IF EXISTS match_records_no_update")
        db.execSQL("DROP TRIGGER IF EXISTS match_records_no_delete")
        db.delete("match_spins", null, null)
        db.delete("match_records", null, null)
        db.delete("point_ledger", null, null)
        db.delete("legacy_history", null, null)
        db.delete("wheel_options", null, null)
        db.delete("wheel_definitions", null, null)
        setWalletBalance(db, WalletAccounts.BATTLE, snapshot.battlePoints)
        setWalletBalance(db, WalletAccounts.REWARD, snapshot.rewardPoints)
        snapshot.ledger.sortedBy { it.seq ?: Long.MAX_VALUE }.forEach { insertLedger(db, it) }
        snapshot.legacyHistory.forEach { insertLegacyHistory(db, it) }
        snapshot.wheels.forEach { insertWheel(db, it) }
        snapshot.matches.forEach { insertMatch(db, it) }
        snapshot.spins.forEach { insertSpin(db, it) }
        writeSpinRoundState(db, snapshot.spinRoundState)
        createLedgerTriggers(db)
        createMatchTriggers(db)
    }

    private fun legacySnapshotFromJson(root: JSONObject): BackupSnapshot {
        val points = root.optInt("points", 0)
        require(points >= 0) { "旧版积分余额无效" }
        val wheelArray = root.optJSONArray("wheels") ?: JSONArray()
        val wheels = if (wheelArray.length() == 0) defaultWheels() else
            (0 until wheelArray.length()).map { index ->
                val row = wheelArray.getJSONObject(index)
                val optionArray = row.optJSONArray("options") ?: JSONArray()
                val options = (0 until optionArray.length()).map { optionIndex ->
                    val option = optionArray.getJSONObject(optionIndex)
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
                    system = row.optBoolean("system", false),
                    sortOrder = index
                )
            }
        val legacyRows = mutableListOf<OfflineHistoryEntry>()
        val historyArray = root.optJSONArray("history") ?: JSONArray()
        for (index in 0 until historyArray.length()) {
            val row = historyArray.getJSONObject(index)
            val id = row.optString("id").ifBlank { UUID.randomUUID().toString() }
            legacyRows.add(
                OfflineHistoryEntry(
                    id = id,
                    createdAt = row.optLong("created_at", System.currentTimeMillis()),
                    kind = row.optString("kind", "legacy"),
                    wheelTitle = row.optString("wheel_title", "旧版记录"),
                    optionLabel = row.optString("option_label", "旧版积分记录"),
                    delta = row.optInt("delta", 0),
                    balanceAfter = row.optInt("balance_after", 0),
                    note = row.optString("note", ""),
                    accountKey = WalletAccounts.REWARD,
                    transactionId = "legacy-" + id,
                    legacy = true
                )
            )
        }
        val snapshot = BackupSnapshot(
            battlePoints = 0,
            rewardPoints = points,
            wheels = wheels,
            ledger = listOf(
                LedgerRecord(
                    seq = 1L,
                    id = "legacy-opening-" + UUID.randomUUID().toString(),
                    transactionId = "legacy-opening-" + UUID.randomUUID().toString(),
                    accountKey = WalletAccounts.REWARD,
                    eventType = "legacy_opening_balance",
                    wheelTitle = "旧版数据迁移",
                    optionLabel = "旧版单一积分余额",
                    delta = points,
                    balanceAfter = points,
                    note = "旧版没有区分战绩积分与奖励积分，原余额完整保留在奖励积分账户。",
                    createdAt = System.currentTimeMillis()
                )
            ),
            legacyHistory = legacyRows,
            matches = emptyList(),
            spinRoundState = SpinRoundState(),
            spins = emptyList(),
            spinDataPresent = false
        )
        validateSnapshot(snapshot)
        return snapshot
    }

    private fun snapshotFromJson(root: JSONObject): BackupSnapshot {
        val wallets = root.getJSONObject("wallets")
        val wheels = parseWheels(root.getJSONArray("wheels"))
        val ledgerArray = root.getJSONArray("ledger")
        val ledger = (0 until ledgerArray.length()).map { index ->
            val row = ledgerArray.getJSONObject(index)
            LedgerRecord(
                seq = row.getLong("seq"),
                id = row.getString("id"),
                transactionId = row.getString("transaction_id"),
                accountKey = row.getString("account_key"),
                eventType = row.getString("event_type"),
                wheelTitle = row.getString("wheel_title"),
                optionLabel = row.getString("option_label"),
                delta = row.getInt("delta"),
                balanceAfter = row.getInt("balance_after"),
                note = row.optString("note", ""),
                createdAt = row.getLong("created_at")
            )
        }
        val legacyArray = root.optJSONArray("legacy_history") ?: JSONArray()
        val legacy = (0 until legacyArray.length()).map { index ->
            val row = legacyArray.getJSONObject(index)
            OfflineHistoryEntry(
                id = row.getString("id"),
                createdAt = row.getLong("created_at"),
                kind = row.optString("kind", "legacy"),
                wheelTitle = row.optString("wheel_title", "旧版记录"),
                optionLabel = row.optString("option_label", "旧版积分记录"),
                delta = row.optInt("delta", 0),
                balanceAfter = row.optInt("balance_after", 0),
                note = row.optString("note", ""),
                accountKey = WalletAccounts.REWARD,
                transactionId = "legacy-" + row.getString("id"),
                legacy = true
            )
        }
        val hasSpinState = root.has("spin_round_state")
        val hasSpins = root.has("spins")
        require(hasSpinState == hasSpins) { "备份中的免费抽奖数据不完整" }
        val spinDataPresent = hasSpinState && hasSpins
        val snapshot = BackupSnapshot(
            battlePoints = wallets.getInt(WalletAccounts.BATTLE),
            rewardPoints = wallets.getInt(WalletAccounts.REWARD),
            wheels = wheels,
            ledger = ledger,
            legacyHistory = legacy,
            matches = parseMatches(root.optJSONArray("matches") ?: JSONArray()),
            spinRoundState = if (spinDataPresent) parseSpinRoundState(root.getJSONObject("spin_round_state")) else SpinRoundState(),
            spins = if (spinDataPresent) parseSpins(root.getJSONArray("spins")) else emptyList(),
            spinDataPresent = spinDataPresent
        )
        validateSnapshot(snapshot)
        return snapshot
    }

    private fun parseSpinRoundState(row: JSONObject): SpinRoundState {
        val truthArray = row.getJSONArray("truth_queue")
        val askerArray = row.getJSONArray("asker_queue")
        val state = SpinRoundState(
            truthQueue = (0 until truthArray.length()).map { truthArray.getBoolean(it) },
            truthGroupId = if (row.isNull("truth_group_id")) null else row.getString("truth_group_id"),
            truthGroupPosition = row.getInt("truth_group_position"),
            truthGroupTotal = row.getInt("truth_group_total"),
            askerQueue = (0 until askerArray.length()).map { askerArray.getString(it) },
            askerGroupId = if (row.isNull("asker_group_id")) null else row.getString("asker_group_id"),
            askerGroupPosition = row.getInt("asker_group_position"),
            lastQuestion = if (row.isNull("last_question")) null else row.getInt("last_question"),
            designatedQuestion = if (row.isNull("designated_question")) null else row.getInt("designated_question")
        )
        OfflineSpinEngine.validateRoundState(state)
        return state
    }

    private fun parseSpins(array: JSONArray): List<SpinRecord> {
        return (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            SpinRecord(
                matchId = row.getString("match_id"),
                createdAt = row.getLong("created_at"),
                kind = row.getString("kind"),
                points = row.getInt("points"),
                credited = row.getInt("credited"),
                asker = if (row.isNull("asker")) null else row.getString("asker"),
                truthGroupId = row.getString("truth_group_id"),
                truthGroupPosition = row.getInt("truth_group_position"),
                truthGroupTotal = row.getInt("truth_group_total"),
                askerGroupId = if (row.isNull("asker_group_id")) null else row.getString("asker_group_id"),
                askerGroupPosition = row.getInt("asker_group_position"),
                state = row.getString("state"),
                designatedQuestion = if (row.isNull("designated_question")) null else row.getInt("designated_question"),
                questionIndex = if (row.isNull("question_index")) null else row.getInt("question_index"),
                questionMode = if (row.isNull("question_mode")) null else row.getString("question_mode"),
                skipped = row.optBoolean("skipped", false)
            )
        }
    }

    private fun parseWheels(array: JSONArray): List<WheelDefinition> {
        return (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val optionsArray = row.getJSONArray("options")
            val options = (0 until optionsArray.length()).map { optionIndex ->
                val option = optionsArray.getJSONObject(optionIndex)
                WheelOption(
                    id = option.getString("id"),
                    label = option.getString("label"),
                    weight = option.getInt("weight"),
                    pointsDelta = option.getInt("points_delta")
                )
            }
            WheelDefinition(
                id = row.getString("id"),
                title = row.getString("title"),
                options = options,
                system = row.optBoolean("system", false),
                sortOrder = row.optInt("sort_order", index)
            )
        }
    }

    private fun snapshotToJson(snapshot: BackupSnapshot): JSONObject {
        val wallets = JSONObject()
            .put(WalletAccounts.BATTLE, snapshot.battlePoints)
            .put(WalletAccounts.REWARD, snapshot.rewardPoints)
        val wheels = JSONArray()
        snapshot.wheels.forEach { wheel ->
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
                    .put("sort_order", wheel.sortOrder)
                    .put("options", options)
            )
        }
        val matches = JSONArray()
        snapshot.matches.forEach { row ->
            matches.put(
                JSONObject()
                    .put("match_id", row.input.matchId)
                    .put("created_at", row.createdAt)
                    .put("day_key", row.dayKey)
                    .put("week_key", row.weekKey)
                    .put("kills", row.input.kills)
                    .put("rank", row.input.rank)
                    .put("grenade_kills", row.input.grenadeKills)
                    .put("squad_wipes", row.input.squadWipes)
                    .put("rescues", row.input.rescues)
                    .put("revenge", row.input.revenge)
                    .put("task_points", row.input.taskPoints)
                    .put("teamwork", row.input.teamwork)
                    .put("teammate_alive", row.input.teammateAlive)
                    .put("teammate_zero_kills_alive", row.input.teammateZeroKillsAlive)
                    .put("streak_before", row.streakBefore)
                    .put("raw_score", row.rawScore)
                    .put("earned", row.earned)
            )
        }
        val ledger = JSONArray()
        snapshot.ledger.forEach { row ->
            ledger.put(
                JSONObject()
                    .put("seq", row.seq)
                    .put("id", row.id)
                    .put("transaction_id", row.transactionId)
                    .put("account_key", row.accountKey)
                    .put("event_type", row.eventType)
                    .put("wheel_title", row.wheelTitle)
                    .put("option_label", row.optionLabel)
                    .put("delta", row.delta)
                    .put("balance_after", row.balanceAfter)
                    .put("note", row.note)
                    .put("created_at", row.createdAt)
            )
        }
        val legacy = JSONArray()
        snapshot.legacyHistory.forEach { row ->
            legacy.put(
                JSONObject()
                    .put("id", row.id)
                    .put("created_at", row.createdAt)
                    .put("kind", row.kind)
                    .put("wheel_title", row.wheelTitle)
                    .put("option_label", row.optionLabel)
                    .put("delta", row.delta)
                    .put("balance_after", row.balanceAfter)
                    .put("note", row.note)
            )
        }
        val truthQueue = JSONArray().apply { snapshot.spinRoundState.truthQueue.forEach { put(it) } }
        val askerQueue = JSONArray().apply { snapshot.spinRoundState.askerQueue.forEach { put(it) } }
        val spinRoundState = JSONObject()
            .put("truth_queue", truthQueue)
            .put("truth_group_id", snapshot.spinRoundState.truthGroupId)
            .put("truth_group_position", snapshot.spinRoundState.truthGroupPosition)
            .put("truth_group_total", snapshot.spinRoundState.truthGroupTotal)
            .put("asker_queue", askerQueue)
            .put("asker_group_id", snapshot.spinRoundState.askerGroupId)
            .put("asker_group_position", snapshot.spinRoundState.askerGroupPosition)
            .put("last_question", snapshot.spinRoundState.lastQuestion)
            .put("designated_question", snapshot.spinRoundState.designatedQuestion)
        val spins = JSONArray()
        snapshot.spins.forEach { row ->
            spins.put(
                JSONObject()
                    .put("match_id", row.matchId)
                    .put("created_at", row.createdAt)
                    .put("kind", row.kind)
                    .put("points", row.points)
                    .put("credited", row.credited)
                    .put("asker", row.asker)
                    .put("truth_group_id", row.truthGroupId)
                    .put("truth_group_position", row.truthGroupPosition)
                    .put("truth_group_total", row.truthGroupTotal)
                    .put("asker_group_id", row.askerGroupId)
                    .put("asker_group_position", row.askerGroupPosition)
                    .put("state", row.state)
                    .put("designated_question", row.designatedQuestion)
                    .put("question_index", row.questionIndex)
                    .put("question_mode", row.questionMode)
                    .put("skipped", row.skipped)
            )
        }
        return JSONObject()
            .put("wallets", wallets)
            .put("wheels", wheels)
            .put("ledger", ledger)
            .put("legacy_history", legacy)
            .put("matches", matches)
            .put("spin_round_state", spinRoundState)
            .put("spins", spins)
    }

    private fun validateSnapshot(snapshot: BackupSnapshot) {
        require(snapshot.battlePoints >= 0 && snapshot.rewardPoints >= 0) { "积分余额不能为负数" }
        require(snapshot.battlePoints.toLong() + snapshot.rewardPoints.toLong() <= Int.MAX_VALUE.toLong()) {
            "积分总余额超出允许范围"
        }
        require(snapshot.wheels.isNotEmpty() && snapshot.wheels.size <= MAX_WHEELS) { "转盘数量无效" }
        require(snapshot.wheels.map { it.id }.distinct().size == snapshot.wheels.size) { "转盘编号重复" }
        require(snapshot.wheels.map { it.sortOrder }.distinct().size == snapshot.wheels.size) { "转盘排序重复" }
        snapshot.wheels.forEach { validateWheel(it) }
        require(snapshot.legacyHistory.map { it.id }.distinct().size == snapshot.legacyHistory.size) {
            "旧版历史记录编号重复"
        }
        val sums = mutableMapOf(
            WalletAccounts.BATTLE to 0L,
            WalletAccounts.REWARD to 0L
        )
        val ids = mutableSetOf<String>()
        val transactions = mutableSetOf<String>()
        val sequences = mutableSetOf<Long>()
        snapshot.ledger.sortedBy { it.seq ?: Long.MAX_VALUE }.forEach { row ->
            WalletAccounts.requireValid(row.accountKey)
            require(row.seq == null || (row.seq > 0 && sequences.add(row.seq))) { "积分流水序号无效或重复" }
            require(row.id.isNotBlank() && ids.add(row.id)) { "积分流水编号重复" }
            require(row.transactionId.isNotBlank()) { "积分流水事务编号不能为空" }
            require(transactions.add(row.transactionId + ":" + row.accountKey)) { "积分流水事务重复" }
            val next = sums.getValue(row.accountKey) + row.delta.toLong()
            require(next in 0..Int.MAX_VALUE.toLong()) { "积分流水出现负余额或超出上限" }
            require(row.balanceAfter.toLong() == next) { "积分流水余额校验失败" }
            sums[row.accountKey] = next
        }
        require(sums.getValue(WalletAccounts.BATTLE) == snapshot.battlePoints.toLong()) {
            "战绩积分余额与流水合计不一致"
        }
        require(sums.getValue(WalletAccounts.REWARD) == snapshot.rewardPoints.toLong()) {
            "奖励积分余额与流水合计不一致"
        }

        require(snapshot.matches.map { it.input.matchId }.distinct().size == snapshot.matches.size) {
            "对局编号重复"
        }
        val matchLedgerRows = snapshot.ledger.filter {
            it.accountKey == WalletAccounts.BATTLE && it.eventType == "match_settlement"
        }
        require(matchLedgerRows.size == snapshot.matches.size) { "战绩记录与积分流水数量不一致" }
        val ledgerByMatch = matchLedgerRows.associateBy { it.transactionId }
        val dailySums = mutableMapOf<String, Int>()
        val weeklySums = mutableMapOf<String, Int>()
        var expectedStreak = 0
        snapshot.matches.forEach { row ->
            MatchScoreCalculator.validate(row.input)
            val expected = MatchScoreCalculator.calculate(row.input, expectedStreak)
            val (expectedDay, expectedWeek) = MatchScoreCalculator.periodKeys(row.createdAt)
            require(row.dayKey == expectedDay && row.weekKey == expectedWeek) { "对局日期或周次校验失败" }
            require(row.streakBefore == expectedStreak) { "连胜历史链不一致" }
            require(row.rawScore == expected.rawScore) { "对局原始得分与规则不一致" }
            require(row.earned in 0..minOf(row.rawScore, MatchScoreCalculator.PER_MATCH_CAP)) {
                "对局实际入账积分无效"
            }
            val ledgerRow = ledgerByMatch[row.input.matchId]
                ?: throw IllegalArgumentException("对局缺少对应积分流水")
            require(ledgerRow.delta == row.earned) { "对局入账与积分流水不一致" }
            val daily = (dailySums[row.dayKey] ?: 0) + row.earned
            val weekly = (weeklySums[row.weekKey] ?: 0) + row.earned
            require(daily <= MatchScoreCalculator.DAILY_CAP) { "每日战绩积分超出上限" }
            require(weekly <= MatchScoreCalculator.WEEKLY_CAP) { "每周战绩积分超出上限" }
            dailySums[row.dayKey] = daily
            weeklySums[row.weekKey] = weekly
            expectedStreak = expected.streakAfter
        }
        validateSpinSnapshot(snapshot)
    }

    private fun validateSpinSnapshot(snapshot: BackupSnapshot) {
        if (!snapshot.spinDataPresent) {
            require(snapshot.spins.isEmpty() && snapshot.spinRoundState == SpinRoundState()) {
                "旧版备份不应包含部分抽奖状态"
            }
            require(snapshot.ledger.none { it.eventType == "spin_reward" }) {
                "旧版备份包含无法核对的抽奖积分流水"
            }
            return
        }

        OfflineSpinEngine.validateRoundState(snapshot.spinRoundState)
        require(snapshot.spins.map { it.matchId }.distinct().size == snapshot.spins.size) {
            "免费抽奖对局编号重复"
        }
        val matches = snapshot.matches.associateBy { it.input.matchId }
        snapshot.spins.forEach { spin ->
            val match = matches[spin.matchId] ?: throw IllegalArgumentException("免费抽奖找不到对应战绩")
            require(spin.createdAt == match.createdAt) { "免费抽奖时间与战绩不一致" }
            require(spin.kind == SpinKinds.TRUTH || spin.kind == SpinKinds.POINTS) { "免费抽奖结果类型无效" }
            require(spin.state in setOf(SpinStates.PENDING, SpinStates.REVEALED, SpinStates.COMPLETED)) {
                "免费抽奖状态无效"
            }
            require(spin.truthGroupId.isNotBlank()) { "真心话分组编号不能为空" }
            require(spin.truthGroupPosition in 1..OfflineSpinEngine.MATCH_GROUP_SIZE) { "真心话分组位置无效" }
            require(spin.truthGroupTotal in 2..3) { "每组真心话次数无效" }
            require(spin.credited in 0..spin.points) { "已发放积分数量无效" }
            require(spin.designatedQuestion == null || spin.designatedQuestion in OfflineSpinEngine.questions.indices) {
                "指定题目编号无效"
            }
            require(spin.questionIndex == null || spin.questionIndex in OfflineSpinEngine.questions.indices) {
                "真心话题目编号无效"
            }
            if (spin.questionIndex == null) {
                require(spin.questionMode == null) { "未选题的真心话不能带题目模式" }
            } else {
                require(spin.questionMode == "random" || spin.questionMode == "designated") { "真心话题目模式无效" }
                if (spin.questionMode == "designated") {
                    require(spin.designatedQuestion == spin.questionIndex) { "指定题目与实际题目不一致" }
                }
            }
            if (spin.kind == SpinKinds.TRUTH) {
                require(spin.points == 0 && spin.credited == 0) { "真心话结果不能发放积分" }
                require(spin.asker == SpinAskers.ME || spin.asker == SpinAskers.HER) { "提问方向无效" }
                require(!spin.askerGroupId.isNullOrBlank()) { "提问方向分组编号不能为空" }
                require(spin.askerGroupPosition in 1..OfflineSpinEngine.ASKER_GROUP_SIZE) { "提问方向位置无效" }
                require(spin.state != SpinStates.PENDING || spin.questionIndex == null) { "尚未开启的真心话不能已有题目" }
                require(spin.state != SpinStates.COMPLETED || spin.questionIndex != null || spin.skipped) {
                    "完成的真心话必须有题目，除非本次免费跳过"
                }
                require(!spin.skipped || spin.state == SpinStates.COMPLETED) { "免费跳过状态必须已经结束" }
            } else {
                require(!spin.skipped) { "积分奖励不能标记为真心话跳过" }
                require(spin.points in 1..10) { "奖励积分结果必须在1到10分之间" }
                require(spin.asker == null && spin.askerGroupId == null && spin.askerGroupPosition == 0) {
                    "积分结果不能分配提问方向"
                }
                require(spin.designatedQuestion == null && spin.questionIndex == null && spin.questionMode == null) {
                    "积分结果不能携带真心话题目"
                }
                require(spin.state != SpinStates.PENDING || spin.credited == 0) { "未开启的积分结果不能提前发放" }
                require(spin.state != SpinStates.COMPLETED || spin.credited == spin.points) { "完成的积分结果必须全部发放" }
                require(spin.state != SpinStates.REVEALED || spin.credited < spin.points) { "已全部发放的积分结果状态错误" }
            }
        }

        val truthGroups = snapshot.spins.groupBy { it.truthGroupId }
        truthGroups.forEach { (groupId, rows) ->
            val ordered = rows.sortedBy { it.truthGroupPosition }
            val total = ordered.first().truthGroupTotal
            require(ordered.all { it.truthGroupTotal == total }) { "同一真心话分组的总次数不一致" }
            require(ordered.map { it.truthGroupPosition } == (1..ordered.size).toList()) {
                "真心话分组位置不连续"
            }
            require(ordered.size <= OfflineSpinEngine.MATCH_GROUP_SIZE) { "真心话分组超过5局" }
            if (ordered.size == OfflineSpinEngine.MATCH_GROUP_SIZE) {
                require(ordered.count { it.kind == SpinKinds.TRUTH } == total) {
                    "每5局真心话次数与分组规则不一致"
                }
            } else {
                val active = snapshot.spinRoundState
                require(active.truthGroupId == groupId) { "未完成的真心话分组状态丢失" }
                require(active.truthGroupPosition == ordered.size && active.truthGroupTotal == total) {
                    "当前真心话分组进度不一致"
                }
                require(
                    ordered.count { it.kind == SpinKinds.TRUTH } + active.truthQueue.count { it } == total
                ) { "当前真心话分组剩余次数不一致" }
            }
        }
        if (snapshot.spinRoundState.truthQueue.isNotEmpty()) {
            require(truthGroups[snapshot.spinRoundState.truthGroupId] != null) {
                "当前真心话队列没有对应分组记录"
            }
        } else {
            require(truthGroups.values.all { it.size == OfflineSpinEngine.MATCH_GROUP_SIZE }) {
                "存在未完成但没有剩余队列的真心话分组"
            }
        }

        val askerGroups = snapshot.spins.filter { it.kind == SpinKinds.TRUTH }.groupBy { it.askerGroupId }
        askerGroups.forEach { (groupIdNullable, rows) ->
            val groupId = requireNotNull(groupIdNullable)
            val ordered = rows.sortedBy { it.askerGroupPosition }
            require(ordered.map { it.askerGroupPosition } == (1..ordered.size).toList()) {
                "提问方向分组位置不连续"
            }
            require(ordered.size <= OfflineSpinEngine.ASKER_GROUP_SIZE) { "提问方向分组超过7次" }
            if (ordered.size == OfflineSpinEngine.ASKER_GROUP_SIZE) {
                require(ordered.count { it.asker == SpinAskers.ME } == 5 &&
                    ordered.count { it.asker == SpinAskers.HER } == 2) {
                    "提问方向分配不符合5比2规则"
                }
            } else {
                val active = snapshot.spinRoundState
                require(active.askerGroupId == groupId) { "未完成的提问方向分组状态丢失" }
                require(active.askerGroupPosition == ordered.size) { "当前提问方向分组进度不一致" }
                require(
                    ordered.count { it.asker == SpinAskers.ME } + active.askerQueue.count { it == SpinAskers.ME } == 5 &&
                        ordered.count { it.asker == SpinAskers.HER } + active.askerQueue.count { it == SpinAskers.HER } == 2
                ) { "当前提问方向分组剩余次数不一致" }
            }
        }
        if (snapshot.spinRoundState.askerQueue.isNotEmpty()) {
            require(askerGroups[snapshot.spinRoundState.askerGroupId] != null) {
                "当前提问方向队列没有对应分组记录"
            }
        } else {
            require(askerGroups.values.all { it.size == OfflineSpinEngine.ASKER_GROUP_SIZE }) {
                "存在未完成但没有剩余队列的提问方向分组"
            }
        }

        val creditRows = snapshot.ledger.filter {
            it.accountKey == WalletAccounts.REWARD && it.eventType == "spin_reward"
        }
        creditRows.forEach { row ->
            val owner = snapshot.spins.firstOrNull {
                row.transactionId.startsWith(it.matchId + "-spin-credit-")
            } ?: throw IllegalArgumentException("抽奖积分流水找不到对应抽奖记录")
            require(owner.kind == SpinKinds.POINTS) { "真心话记录不能有抽奖积分流水" }
        }
        snapshot.spins.forEach { spin ->
            val credited = creditRows.filter {
                it.transactionId.startsWith(spin.matchId + "-spin-credit-")
            }.sumOf { it.delta }
            require(credited == spin.credited) { "抽奖已发放积分与积分流水不一致" }
        }
        val dailyCredits = mutableMapOf<String, Int>()
        val weeklyCredits = mutableMapOf<String, Int>()
        creditRows.forEach { row ->
            val (day, week) = MatchScoreCalculator.periodKeys(row.createdAt)
            val daily = (dailyCredits[day] ?: 0) + row.delta
            val weekly = (weeklyCredits[week] ?: 0) + row.delta
            require(daily <= OfflineSpinEngine.DAILY_CAP) { "每日抽奖积分发放超出上限" }
            require(weekly <= OfflineSpinEngine.WEEKLY_CAP) { "每周抽奖积分发放超出上限" }
            dailyCredits[day] = daily
            weeklyCredits[week] = weekly
        }

    }

    private fun parseMatches(array: JSONArray): List<MatchRecord> {
        return (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val input = MatchInput(
                matchId = row.getString("match_id"),
                kills = row.getInt("kills"),
                rank = row.getInt("rank"),
                grenadeKills = row.optInt("grenade_kills", 0),
                squadWipes = row.optInt("squad_wipes", 0),
                rescues = row.optInt("rescues", 0),
                revenge = row.optInt("revenge", 0),
                taskPoints = row.optInt("task_points", 0),
                teamwork = row.optBoolean("teamwork", false),
                teammateAlive = row.optBoolean("teammate_alive", false),
                teammateZeroKillsAlive = row.optBoolean("teammate_zero_kills_alive", false)
            )
            MatchRecord(
                input = input,
                createdAt = row.getLong("created_at"),
                dayKey = row.getString("day_key"),
                weekKey = row.getString("week_key"),
                streakBefore = row.getInt("streak_before"),
                rawScore = row.getInt("raw_score"),
                earned = row.getInt("earned")
            )
        }
    }

    private fun validateWheel(wheel: WheelDefinition) {
        require(wheel.id.isNotBlank()) { "转盘编号不能为空" }
        require(wheel.sortOrder >= 0) { "转盘排序无效" }
        require(wheel.title.isNotBlank() && wheel.title.length <= 24) { "转盘名称需为1到24个字" }
        validateOptions(wheel.options)
    }

    private fun validateOptions(options: List<WheelOption>) {
        require(options.size in 2..32) { "每个转盘需要2到32个选项" }
        require(options.map { it.id }.distinct().size == options.size) { "选项编号重复" }
        require(options.all { it.id.isNotBlank() && it.label.isNotBlank() && it.label.length <= 28 }) {
            "选项编号或名称无效"
        }
        require(options.all { it.weight in 1..1000 }) { "每个选项的权重需为1到1000" }
        require(options.all { it.pointsDelta in -100000..100000 }) { "单个选项的积分变化超出范围" }
        require(options.sumOf { it.weight } <= 32000) { "权重总和不能超过32000" }
    }

    private fun metadata(db: SQLiteDatabase, key: String): String? {
        db.query(
            "app_metadata",
            arrayOf("meta_value"),
            "meta_key=?",
            arrayOf(key),
            null,
            null,
            null
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun setMetadata(db: SQLiteDatabase, key: String, value: String) {
        val values = ContentValues().apply {
            put("meta_key", key)
            put("meta_value", value)
        }
        db.insertWithOnConflict("app_metadata", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun <T> transaction(block: (SQLiteDatabase) -> T): T {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val result = block(db)
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    private fun LedgerRecord.toHistory(): OfflineHistoryEntry = OfflineHistoryEntry(
        id = id,
        createdAt = createdAt,
        kind = eventType,
        wheelTitle = wheelTitle,
        optionLabel = optionLabel,
        delta = delta,
        balanceAfter = balanceAfter,
        note = note,
        accountKey = accountKey,
        transactionId = transactionId,
        legacy = false
    )

    private fun Cursor.toLedgerRecord(): LedgerRecord = LedgerRecord(
        seq = getLong(getColumnIndexOrThrow("seq")),
        id = getString(getColumnIndexOrThrow("entry_id")),
        transactionId = getString(getColumnIndexOrThrow("transaction_id")),
        accountKey = getString(getColumnIndexOrThrow("account_key")),
        eventType = getString(getColumnIndexOrThrow("event_type")),
        wheelTitle = getString(getColumnIndexOrThrow("wheel_title")),
        optionLabel = getString(getColumnIndexOrThrow("option_label")),
        delta = getInt(getColumnIndexOrThrow("delta")),
        balanceAfter = getInt(getColumnIndexOrThrow("balance_after")),
        note = getString(getColumnIndexOrThrow("note")),
        createdAt = getLong(getColumnIndexOrThrow("created_at"))
    )

    private data class LedgerRecord(
        val seq: Long?,
        val id: String,
        val transactionId: String,
        val accountKey: String,
        val eventType: String,
        val wheelTitle: String,
        val optionLabel: String,
        val delta: Int,
        val balanceAfter: Int,
        val note: String,
        val createdAt: Long
    )

    private data class BackupSnapshot(
        val battlePoints: Int,
        val rewardPoints: Int,
        val wheels: List<WheelDefinition>,
        val ledger: List<LedgerRecord>,
        val legacyHistory: List<OfflineHistoryEntry>,
        val matches: List<MatchRecord>,
        val spinRoundState: SpinRoundState = SpinRoundState(),
        val spins: List<SpinRecord> = emptyList(),
        val spinDataPresent: Boolean = false
    )

    private fun defaultWheels(): List<WheelDefinition> {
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
            system = true,
            sortOrder = 0
        )
        val choiceWheel = WheelDefinition(
            id = "wheel-choice",
            title = "随机选择转盘",
            options = listOf("选项A", "选项B", "选项C", "选项D").mapIndexed { index, label ->
                WheelOption("choice-" + index, label, 1, 0)
            },
            sortOrder = 1
        )
        return listOf(pointsWheel, choiceWheel)
    }

    private class OfflineDatabaseHelper(
        context: Context,
        name: String
    ) : SQLiteOpenHelper(context, name, null, DATABASE_VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE wallet_accounts (" +
                    "account_key TEXT PRIMARY KEY CHECK(account_key IN ('battle','reward'))," +
                    "balance INTEGER NOT NULL DEFAULT 0 CHECK(balance>=0)," +
                    "updated_at INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE point_ledger (" +
                    "seq INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "entry_id TEXT NOT NULL UNIQUE," +
                    "transaction_id TEXT NOT NULL," +
                    "account_key TEXT NOT NULL," +
                    "event_type TEXT NOT NULL," +
                    "wheel_title TEXT NOT NULL," +
                    "option_label TEXT NOT NULL," +
                    "delta INTEGER NOT NULL," +
                    "balance_after INTEGER NOT NULL CHECK(balance_after>=0)," +
                    "note TEXT NOT NULL DEFAULT ''," +
                    "created_at INTEGER NOT NULL," +
                    "FOREIGN KEY(account_key) REFERENCES wallet_accounts(account_key)," +
                    "UNIQUE(transaction_id,account_key))"
            )
            db.execSQL("CREATE INDEX point_ledger_created_idx ON point_ledger(created_at DESC,seq DESC)")
            db.execSQL(
                "CREATE TABLE legacy_history (" +
                    "entry_id TEXT PRIMARY KEY," +
                    "created_at INTEGER NOT NULL," +
                    "kind TEXT NOT NULL," +
                    "wheel_title TEXT NOT NULL," +
                    "option_label TEXT NOT NULL," +
                    "delta INTEGER NOT NULL," +
                    "balance_after INTEGER NOT NULL," +
                    "note TEXT NOT NULL DEFAULT ''," +
                    "account_key TEXT NOT NULL DEFAULT 'reward')"
            )
            db.execSQL(
                "CREATE TABLE wheel_definitions (" +
                    "wheel_id TEXT PRIMARY KEY," +
                    "title TEXT NOT NULL," +
                    "is_system INTEGER NOT NULL DEFAULT 0 CHECK(is_system IN (0,1))," +
                    "sort_order INTEGER NOT NULL DEFAULT 0," +
                    "updated_at INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE wheel_options (" +
                    "option_id TEXT PRIMARY KEY," +
                    "wheel_id TEXT NOT NULL," +
                    "label TEXT NOT NULL," +
                    "weight INTEGER NOT NULL CHECK(weight BETWEEN 1 AND 1000)," +
                    "points_delta INTEGER NOT NULL CHECK(points_delta BETWEEN -100000 AND 100000)," +
                    "sort_order INTEGER NOT NULL," +
                    "FOREIGN KEY(wheel_id) REFERENCES wheel_definitions(wheel_id) ON DELETE CASCADE)"
            )
            db.execSQL(
                "CREATE TABLE app_metadata (" +
                    "meta_key TEXT PRIMARY KEY," +
                    "meta_value TEXT NOT NULL)"
            )
            val now = System.currentTimeMillis()
            db.execSQL(
                "INSERT INTO wallet_accounts(account_key,balance,updated_at) VALUES('battle',0,?)",
                arrayOf(now)
            )
            db.execSQL(
                "INSERT INTO wallet_accounts(account_key,balance,updated_at) VALUES('reward',0,?)",
                arrayOf(now)
            )
            createLedgerTriggers(db)
            createMatchTable(db)
            createSpinTables(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 1) throw SQLiteException("不支持的本地数据库版本")
            if (oldVersion < 2) createMatchTable(db)
            if (oldVersion < 3) createSpinTables(db)
            if (oldVersion < 4 && tableExists(db, "match_spins") && !columnExists(db, "match_spins", "skipped")) {
                db.execSQL("ALTER TABLE match_spins ADD COLUMN skipped INTEGER NOT NULL DEFAULT 0 CHECK(skipped IN (0,1))")
            }
        }
    }

    private companion object {
        const val DATABASE_NAME = "wish_planet_offline.db"
        const val DATABASE_VERSION = 4
        const val PREFERENCES_NAME = "wish_planet_offline_v1"
        const val LEGACY_STATE_KEY = "state_v1"
        const val CORRUPT_KEY = "corrupt_state_backup"
        const val META_LEGACY_MIGRATION = "legacy_shared_preferences_migrated"
        const val BACKUP_FORMAT = "wish-planet-offline"
        const val DATA_VERSION = 5
        const val MAX_WHEELS = 20
        const val MAX_MANUAL_CHANGE = 1_000_000
        const val MAX_BACKUP_CHARS = 20_000_000
    }
}

private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
    db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use {
        it.moveToFirst()
    }

private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean {
    db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
        val nameIndex = cursor.getColumnIndexOrThrow("name")
        while (cursor.moveToNext()) {
            if (cursor.getString(nameIndex) == column) return true
        }
    }
    return false
}

private fun createSpinTables(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS spin_round_state (" +
            "id INTEGER PRIMARY KEY CHECK(id=1)," +
            "truth_queue TEXT NOT NULL DEFAULT '[]'," +
            "truth_group_id TEXT," +
            "truth_group_position INTEGER NOT NULL DEFAULT 0 CHECK(truth_group_position BETWEEN 0 AND 4)," +
            "truth_group_total INTEGER NOT NULL DEFAULT 0 CHECK(truth_group_total IN (0,2,3))," +
            "asker_queue TEXT NOT NULL DEFAULT '[]'," +
            "asker_group_id TEXT," +
            "asker_group_position INTEGER NOT NULL DEFAULT 0 CHECK(asker_group_position BETWEEN 0 AND 6)," +
            "last_question INTEGER CHECK(last_question BETWEEN 0 AND 49)," +
            "designated_question INTEGER CHECK(designated_question BETWEEN 0 AND 49))"
    )
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS match_spins (" +
            "seq INTEGER PRIMARY KEY AUTOINCREMENT," +
            "match_id TEXT NOT NULL UNIQUE," +
            "created_at INTEGER NOT NULL," +
            "kind TEXT NOT NULL CHECK(kind IN ('truth','points'))," +
            "points INTEGER NOT NULL CHECK((kind='truth' AND points=0) OR (kind='points' AND points BETWEEN 1 AND 10))," +
            "credited INTEGER NOT NULL DEFAULT 0 CHECK(credited BETWEEN 0 AND 10)," +
            "asker TEXT CHECK(asker IS NULL OR asker IN ('me','her'))," +
            "truth_group_id TEXT NOT NULL," +
            "truth_group_position INTEGER NOT NULL CHECK(truth_group_position BETWEEN 1 AND 5)," +
            "truth_group_total INTEGER NOT NULL CHECK(truth_group_total IN (2,3))," +
            "asker_group_id TEXT," +
            "asker_group_position INTEGER NOT NULL DEFAULT 0 CHECK(asker_group_position BETWEEN 0 AND 7)," +
            "state TEXT NOT NULL CHECK(state IN ('pending','revealed','completed'))," +
            "designated_question INTEGER CHECK(designated_question BETWEEN 0 AND 49)," +
            "question_index INTEGER CHECK(question_index BETWEEN 0 AND 49)," +
            "question_mode TEXT CHECK(question_mode IS NULL OR question_mode IN ('random','designated'))," +
            "skipped INTEGER NOT NULL DEFAULT 0 CHECK(skipped IN (0,1))," +
            "FOREIGN KEY(match_id) REFERENCES match_records(match_id) ON DELETE CASCADE)"
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS match_spins_state_idx ON match_spins(state,seq)")
    db.execSQL("CREATE INDEX IF NOT EXISTS match_spins_created_idx ON match_spins(created_at,seq)")
    db.execSQL(
        "INSERT OR IGNORE INTO spin_round_state(" +
            "id,truth_queue,truth_group_id,truth_group_position,truth_group_total," +
            "asker_queue,asker_group_id,asker_group_position,last_question,designated_question" +
            ") VALUES(1,'[]',NULL,0,0,'[]',NULL,0,NULL,NULL)"
    )
}

private fun createMatchTable(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS match_records (" +
            "seq INTEGER PRIMARY KEY AUTOINCREMENT," +
            "match_id TEXT NOT NULL UNIQUE," +
            "created_at INTEGER NOT NULL," +
            "day_key TEXT NOT NULL," +
            "week_key TEXT NOT NULL," +
            "kills INTEGER NOT NULL CHECK(kills BETWEEN 0 AND 100)," +
            "rank INTEGER NOT NULL CHECK(rank BETWEEN 1 AND 100)," +
            "grenade_kills INTEGER NOT NULL CHECK(grenade_kills BETWEEN 0 AND 100)," +
            "squad_wipes INTEGER NOT NULL CHECK(squad_wipes BETWEEN 0 AND 25)," +
            "rescues INTEGER NOT NULL CHECK(rescues BETWEEN 0 AND 2)," +
            "revenge INTEGER NOT NULL CHECK(revenge BETWEEN 0 AND 2)," +
            "task_points INTEGER NOT NULL CHECK(task_points IN (0,2,3,4,5))," +
            "teamwork INTEGER NOT NULL CHECK(teamwork IN (0,1))," +
            "teammate_alive INTEGER NOT NULL CHECK(teammate_alive IN (0,1))," +
            "teammate_zero_kills_alive INTEGER NOT NULL CHECK(teammate_zero_kills_alive IN (0,1))," +
            "streak_before INTEGER NOT NULL CHECK(streak_before BETWEEN 0 AND 10)," +
            "raw_score INTEGER NOT NULL CHECK(raw_score>=0)," +
            "earned INTEGER NOT NULL CHECK(earned BETWEEN 0 AND 30))"
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS match_records_day_idx ON match_records(day_key)")
    db.execSQL("CREATE INDEX IF NOT EXISTS match_records_week_idx ON match_records(week_key)")
    createMatchTriggers(db)
}

private fun createMatchTriggers(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TRIGGER IF NOT EXISTS match_records_no_update " +
            "BEFORE UPDATE ON match_records BEGIN " +
            "SELECT RAISE(ABORT,'战绩记录不可修改'); END"
    )
    db.execSQL(
        "CREATE TRIGGER IF NOT EXISTS match_records_no_delete " +
            "BEFORE DELETE ON match_records BEGIN " +
            "SELECT RAISE(ABORT,'战绩记录不可删除'); END"
    )
}

private fun createLedgerTriggers(db: SQLiteDatabase) {
    db.execSQL(
        "CREATE TRIGGER IF NOT EXISTS point_ledger_no_update " +
            "BEFORE UPDATE ON point_ledger BEGIN " +
            "SELECT RAISE(ABORT,'积分流水不可修改'); END"
    )
    db.execSQL(
        "CREATE TRIGGER IF NOT EXISTS point_ledger_no_delete " +
            "BEFORE DELETE ON point_ledger BEGIN " +
            "SELECT RAISE(ABORT,'积分流水不可删除'); END"
    )
}
