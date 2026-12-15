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

internal class OfflineStore(
    context: Context,
    databaseName: String = DATABASE_NAME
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
            DATA_VERSION -> snapshotFromJson(root.getJSONObject("state"))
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
            legacyHistory = emptyList()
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
        val history = (readLedger(db).map { it.toHistory() } + readLegacyHistory(db))
            .sortedWith(compareByDescending<OfflineHistoryEntry> { it.createdAt }.thenByDescending { it.id })
        return OfflineState(
            battlePoints = battle,
            rewardPoints = reward,
            wheels = wheels,
            history = history
        )
    }

    private fun readSnapshot(db: SQLiteDatabase): BackupSnapshot {
        return BackupSnapshot(
            battlePoints = walletBalance(db, WalletAccounts.BATTLE),
            rewardPoints = walletBalance(db, WalletAccounts.REWARD),
            wheels = readWheels(db),
            ledger = readLedger(db),
            legacyHistory = readLegacyHistory(db)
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
        allowPartial: Boolean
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
                createdAt = System.currentTimeMillis()
            )
        )
        return applied
    }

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
        db.delete("point_ledger", null, null)
        db.delete("legacy_history", null, null)
        db.delete("wheel_options", null, null)
        db.delete("wheel_definitions", null, null)
        setWalletBalance(db, WalletAccounts.BATTLE, snapshot.battlePoints)
        setWalletBalance(db, WalletAccounts.REWARD, snapshot.rewardPoints)
        snapshot.ledger.sortedBy { it.seq ?: Long.MAX_VALUE }.forEach { insertLedger(db, it) }
        snapshot.legacyHistory.forEach { insertLegacyHistory(db, it) }
        snapshot.wheels.forEach { insertWheel(db, it) }
        createLedgerTriggers(db)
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
            legacyHistory = legacyRows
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
        val snapshot = BackupSnapshot(
            battlePoints = wallets.getInt(WalletAccounts.BATTLE),
            rewardPoints = wallets.getInt(WalletAccounts.REWARD),
            wheels = wheels,
            ledger = ledger,
            legacyHistory = legacy
        )
        validateSnapshot(snapshot)
        return snapshot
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
        return JSONObject()
            .put("wallets", wallets)
            .put("wheels", wheels)
            .put("ledger", ledger)
            .put("legacy_history", legacy)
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
        val legacyHistory: List<OfflineHistoryEntry>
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
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 1) throw SQLiteException("不支持的本地数据库版本")
        }
    }

    private companion object {
        const val DATABASE_NAME = "wish_planet_offline.db"
        const val DATABASE_VERSION = 1
        const val PREFERENCES_NAME = "wish_planet_offline_v1"
        const val LEGACY_STATE_KEY = "state_v1"
        const val CORRUPT_KEY = "corrupt_state_backup"
        const val META_LEGACY_MIGRATION = "legacy_shared_preferences_migrated"
        const val BACKUP_FORMAT = "wish-planet-offline"
        const val DATA_VERSION = 2
        const val MAX_WHEELS = 20
        const val MAX_MANUAL_CHANGE = 1_000_000
        const val MAX_BACKUP_CHARS = 20_000_000
    }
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
