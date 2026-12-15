package top.jianpushibie.wishplanet

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineStoreTest {
    private lateinit var context: Context
    private val stores = mutableListOf<OfflineStore>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(TARGET_DATABASE)
        stores.clear()
        context.getSharedPreferences("wish_planet_offline_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun newStore(databaseName: String = TEST_DATABASE): OfflineStore {
        return OfflineStore(context, databaseName).also { stores.add(it) }
    }

    @After
    fun tearDown() {
        stores.forEach { runCatching { it.close() } }
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(TARGET_DATABASE)
    }

    @Test
    fun newDatabaseStartsWithSeparateZeroWallets() {
        val state = newStore().load()
        assertEquals(0, state.battlePoints)
        assertEquals(0, state.rewardPoints)
        assertEquals(0, state.points)
        assertEquals(2, state.wheels.size)
        assertEquals("wheel-points", state.wheels[0].id)
        assertEquals("wheel-choice", state.wheels[1].id)
    }

    @Test
    fun adjustmentsWriteToSelectedWalletAndSurviveReopen() {
        val store = newStore()
        store.adjustPoints(120, "一场对局", WalletAccounts.BATTLE)
        store.adjustPoints(35, "免费奖励", WalletAccounts.REWARD)
        assertEquals(120, store.load().battlePoints)
        assertEquals(35, store.load().rewardPoints)
        assertEquals(155, store.load().points)
        store.close()

        val reopened = newStore().load()
        assertEquals(120, reopened.battlePoints)
        assertEquals(35, reopened.rewardPoints)
        assertEquals(155, reopened.points)
        assertEquals(2, reopened.history.size)
        assertEquals(WalletAccounts.REWARD, reopened.history[0].accountKey)
        assertEquals(WalletAccounts.BATTLE, reopened.history[1].accountKey)
    }

    @Test
    fun wheelAwardsRewardWalletWithoutChangingBattleWallet() {
        val store = newStore()
        val result = store.spin("wheel-points")
        assertEquals(0, result.first.battlePoints)
        assertTrue(result.first.rewardPoints in 1..10)
        assertEquals(result.first.rewardPoints, result.second.balanceAfter)
        assertEquals(result.first.points, result.second.totalBalanceAfter)
        assertEquals(WalletAccounts.REWARD, result.first.history.first().accountKey)
    }

    @Test
    fun ledgerIsNotTruncatedAtFiveHundredRows() {
        val store = newStore()
        repeat(520) { index ->
            store.adjustPoints(1, "R1测试 " + index, WalletAccounts.REWARD)
        }
        val state = store.load()
        assertEquals(520, state.history.size)
        assertEquals(520, state.rewardPoints)
    }

    @Test
    fun legacySharedPreferencesMigrateOnceAndPreserveOldHistory() {
        val oldHistory = JSONArray().put(
            JSONObject()
                .put("id", "old-entry-1")
                .put("created_at", 1700000000000L)
                .put("kind", "spin")
                .put("wheel_title", "旧版幸运转盘")
                .put("option_label", "+7积分")
                .put("delta", 7)
                .put("balance_after", 77)
                .put("note", "")
        )
        val legacy = JSONObject()
            .put("points", 77)
            .put("wheels", JSONArray())
            .put("history", oldHistory)
        context.getSharedPreferences("wish_planet_offline_v1", Context.MODE_PRIVATE)
            .edit().putString("state_v1", legacy.toString()).commit()

        val first = newStore()
        val state = first.load()
        assertEquals(0, state.battlePoints)
        assertEquals(77, state.rewardPoints)
        assertTrue(state.history.any { it.id == "old-entry-1" && it.legacy })
        assertTrue(state.history.any { it.kind == "legacy_opening_balance" && !it.legacy })
        first.close()

        val second = newStore().load()
        assertEquals(77, second.rewardPoints)
        assertEquals(2, second.history.size)
    }

    @Test
    fun versionOneJsonBackupCanStillBeImported() {
        val oldState = JSONObject()
            .put("points", 42)
            .put("wheels", JSONArray())
            .put("history", JSONArray())
        val backup = JSONObject()
            .put("format", "wish-planet-offline")
            .put("version", 1)
            .put("state", oldState)
            .toString()

        val restored = newStore().importBackup(backup)
        assertEquals(0, restored.battlePoints)
        assertEquals(42, restored.rewardPoints)
        assertEquals(42, restored.points)
        assertTrue(restored.history.any { it.kind == "legacy_opening_balance" })
    }

    @Test
    fun versionThreeBackupRoundTripPreservesWalletsLedgerAndWheelOrder() {
        val source = newStore()
        source.adjustPoints(18, "战绩", WalletAccounts.BATTLE)
        source.adjustPoints(29, "奖励", WalletAccounts.REWARD)
        source.saveWheel(
            null,
            "我的新转盘",
            listOf(
                WheelOption("a", "选项甲", 2, 0),
                WheelOption("b", "选项乙", 1, 3)
            )
        )
        val backup = source.exportBackup()
        source.close()

        val target = newStore(TARGET_DATABASE)
        val restored = target.importBackup(backup)
        assertEquals(18, restored.battlePoints)
        assertEquals(29, restored.rewardPoints)
        assertEquals(47, restored.points)
        assertEquals("wheel-points", restored.wheels[0].id)
        assertEquals("wheel-choice", restored.wheels[1].id)
        assertEquals("我的新转盘", restored.wheels[2].title)
        assertEquals(2, restored.history.size)
    }

    @Test
    fun invalidBackupDoesNotReplaceCurrentDatabase() {
        val store = newStore()
        store.adjustPoints(15, "保留的数据", WalletAccounts.REWARD)
        val root = JSONObject(store.exportBackup())
        root.getJSONObject("state").getJSONObject("wallets").put(WalletAccounts.REWARD, 999)

        val failed = runCatching { store.importBackup(root.toString()) }
        assertTrue(failed.isFailure)
        assertEquals(15, store.load().rewardPoints)
        assertEquals(0, store.load().battlePoints)
    }

    @Test
    fun insufficientDeductionRollsBackWithoutChangingWalletOrLedger() {
        val store = newStore()
        store.adjustPoints(3, "初始", WalletAccounts.BATTLE)
        val before = store.load()
        val failed = runCatching {
            store.adjustPoints(-4, "不应扣除", WalletAccounts.BATTLE)
        }
        assertTrue(failed.isFailure)
        val after = store.load()
        assertEquals(before.battlePoints, after.battlePoints)
        assertEquals(before.rewardPoints, after.rewardPoints)
        assertEquals(before.history.size, after.history.size)
    }

    @Test
    fun pointLedgerRejectsUpdateAndDelete() {
        val store = newStore()
        store.adjustPoints(5, "不可篡改", WalletAccounts.REWARD)
        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        val updateFailed = runCatching {
            db.execSQL("UPDATE point_ledger SET note='tampered'")
        }.exceptionOrNull()
        val deleteFailed = runCatching {
            db.execSQL("DELETE FROM point_ledger")
        }.exceptionOrNull()
        db.close()
        assertTrue(updateFailed is SQLiteConstraintException)
        assertTrue(deleteFailed is SQLiteConstraintException)
        assertEquals(5, store.load().rewardPoints)
        assertFalse(store.load().history.first().note == "tampered")
    }


    @Test
    fun wheelOrderRemainsUniqueAfterDeletingAndAddingWheels() {
        val store = newStore()
        val options = listOf(
            WheelOption("first-a", "甲", 1, 0),
            WheelOption("first-b", "乙", 1, 0)
        )
        val first = store.saveWheel(null, "自定义一", options).wheels.last()
        store.saveWheel(
            null,
            "自定义二",
            listOf(
                WheelOption("second-a", "丙", 1, 0),
                WheelOption("second-b", "丁", 1, 0)
            )
        )
        store.deleteWheel(first.id)
        val finalState = store.saveWheel(
            null,
            "自定义三",
            listOf(
                WheelOption("third-a", "戊", 1, 0),
                WheelOption("third-b", "己", 1, 0)
            )
        )
        assertEquals(
            finalState.wheels.size,
            finalState.wheels.map { it.sortOrder }.distinct().size
        )
        assertEquals("wheel-points", finalState.wheels[0].id)
        assertEquals("wheel-choice", finalState.wheels[1].id)
    }

    @Test
    fun concurrentAdjustmentsOnOneStoreAreSerialized() {
        val store = newStore()
        val executor = Executors.newFixedThreadPool(8)
        try {
            val futures = (0 until 80).map {
                executor.submit<Unit> {
                    store.adjustPoints(1, "并发流水", WalletAccounts.REWARD)
                    Unit
                }
            }
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
        val state = store.load()
        assertEquals(80, state.rewardPoints)
        assertEquals(80, state.history.size)
    }

    @Test
    fun corruptLegacyStateIsPreservedForRecovery() {
        val raw = "{broken legacy state"
        context.getSharedPreferences("wish_planet_offline_v1", Context.MODE_PRIVATE)
            .edit().putString("state_v1", raw).commit()
        val state = newStore().load()
        assertEquals(0, state.points)
        assertEquals(
            raw,
            context.getSharedPreferences("wish_planet_offline_v1", Context.MODE_PRIVATE)
                .getString("corrupt_state_backup", null)
        )
        assertEquals(2, state.wheels.size)
    }

    private companion object {
        const val TEST_DATABASE = "wish-planet-r1-test.db"
        const val TARGET_DATABASE = "wish-planet-r1-target.db"
    }
}
