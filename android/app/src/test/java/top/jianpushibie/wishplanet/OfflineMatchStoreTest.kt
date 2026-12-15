package top.jianpushibie.wishplanet

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineMatchStoreTest {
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

    private fun newStore(name: String = TEST_DATABASE): OfflineStore {
        return OfflineStore(context, name).also { stores.add(it) }
    }

    @After
    fun tearDown() {
        stores.forEach { runCatching { it.close() } }
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(TARGET_DATABASE)
    }

    private fun todayBase(): Long {
        val zone = ZoneId.of(MatchScoreCalculator.ZONE_ID)
        return java.time.ZonedDateTime.now(zone).toLocalDate()
            .atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    private fun mondayBase(): Long {
        val zone = ZoneId.of(MatchScoreCalculator.ZONE_ID)
        val monday = java.time.ZonedDateTime.now(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return monday.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    private fun highMatch(id: String) = MatchInput(
        matchId = id,
        kills = 20,
        rank = 1
    )

    @Test
    fun settlementWritesBattleWalletLedgerAndMatchRecordAtomically() {
        val store = newStore()
        val timestamp = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        val (state, record) = store.settleMatch(
            MatchInput(
                matchId = "manual-match-0001",
                kills = 8,
                rank = 8,
                grenadeKills = 2,
                squadWipes = 1,
                rescues = 1,
                revenge = 1,
                taskPoints = 3,
                teamwork = true
            ),
            timestamp
        )
        assertEquals(8, record.input.kills)
        assertEquals(1, record.breakdown.rankBonus)
        assertEquals(2, record.breakdown.grenadeBonus)
        assertEquals(3, record.breakdown.squadWipeBonus)
        assertEquals(2, record.breakdown.rescueBonus)
        assertEquals(2, record.breakdown.revengeBonus)
        assertEquals(3, record.breakdown.taskBonus)
        assertEquals(2, record.breakdown.teamworkBonus)
        assertEquals(23, record.rawScore)
        assertEquals(23, record.earned)
        assertEquals(23, state.battlePoints)
        assertEquals(0, state.rewardPoints)
        assertEquals(1, state.matches.size)
        assertTrue(state.history.any {
            it.kind == "match_settlement" &&
                it.transactionId == "manual-match-0001" &&
                it.delta == 23
        })
    }

    @Test
    fun settlementIsIdempotentAndRejectsConflictingReplay() {
        val store = newStore()
        val input = highMatch("idempotent-match-001")
        val first = store.settleMatch(input, 1_797_000_000_000L).second
        val repeated = store.settleMatch(input, 1_797_000_100_000L).second
        assertEquals(first, repeated)
        assertEquals(1, store.load().matches.size)
        assertEquals(first.earned, store.load().battlePoints)

        val conflict = runCatching {
            store.settleMatch(input.copy(kills = 19), 1_797_000_200_000L)
        }
        assertTrue(conflict.isFailure)
        assertEquals(1, store.load().matches.size)
        assertEquals(first.earned, store.load().battlePoints)
    }

    @Test
    fun perMatchAndDailyCapsAreAppliedWithoutDiscardingTheMatchRecord() {
        val store = newStore()
        val base = todayBase()
        val first = store.settleMatch(highMatch("daily-match-0001"), base).second
        val second = store.settleMatch(highMatch("daily-match-0002"), base + 60_000).second
        val third = store.settleMatch(highMatch("daily-match-0003"), base + 120_000).second
        val fourth = store.settleMatch(highMatch("daily-match-0004"), base + 180_000).second

        assertEquals(30, first.earned)
        assertEquals(30, second.earned)
        assertEquals(20, third.earned)
        assertEquals(0, fourth.earned)
        assertEquals(31, first.rawScore)
        assertEquals(4, store.load().matches.size)
        assertEquals(80, store.load().matchQuota.todayEarned)
        assertEquals(0, store.load().matchQuota.todayRemaining)
        assertEquals(80, store.load().matchQuota.weekEarned)
    }

    @Test
    fun weeklyCapIsFourHundredAndResetsOnNextMonday() {
        val store = newStore()
        val monday = mondayBase()
        var credited = 0
        for (day in 0 until 5) {
            for (matchIndex in 0 until 4) {
                val id = "weekly-" + day + "-" + matchIndex
                credited += store.settleMatch(
                    highMatch(id),
                    monday + day * 24L * 60L * 60L * 1000L + matchIndex * 60_000L
                ).second.earned
            }
        }
        assertEquals(400, credited)
        val sameWeek = store.settleMatch(
            highMatch("weekly-limit-0001"),
            monday + 5L * 24L * 60L * 60L * 1000L
        ).second
        assertEquals(0, sameWeek.earned)

        val nextMonday = store.settleMatch(
            highMatch("weekly-next-0001"),
            monday + 7L * 24L * 60L * 60L * 1000L
        ).second
        assertEquals(30, nextMonday.earned)
    }

    @Test
    fun spendingBattlePointsDoesNotRestoreEarnedQuota() {
        val store = newStore()
        val base = todayBase()
        assertEquals(30, store.settleMatch(highMatch("spend-match-0001"), base).second.earned)
        store.adjustPoints(-30, "测试消费", WalletAccounts.BATTLE)
        assertEquals(30, store.settleMatch(highMatch("spend-match-0002"), base + 60_000).second.earned)
        assertEquals(20, store.settleMatch(highMatch("spend-match-0003"), base + 120_000).second.earned)
        assertEquals(80, store.load().matchQuota.todayEarned)
        assertEquals(50, store.load().battlePoints)
    }

    @Test
    fun streakAndMatchRecordsSurviveDatabaseReopen() {
        val store = newStore()
        val base = todayBase()
        val first = store.settleMatch(highMatch("persist-match-0001"), base).second
        val second = store.settleMatch(highMatch("persist-match-0002"), base + 60_000).second
        assertEquals(0, first.breakdown.streakBonus)
        assertEquals(2, second.breakdown.streakBonus)
        store.close()

        val reopened = newStore().load()
        assertEquals(2, reopened.matches.size)
        assertEquals(2, reopened.matchQuota.currentStreak)
        assertEquals(60, reopened.matchQuota.todayEarned)
    }

    @Test
    fun versionThreeBackupRoundTripPreservesMatchesAndStreak() {
        val source = newStore()
        val base = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        source.settleMatch(highMatch("backup-match-0001"), base)
        source.settleMatch(highMatch("backup-match-0002"), base + 60_000)
        val backup = source.exportBackup()
        assertEquals(3, JSONObject(backup).getInt("version"))
        source.close()

        val restored = newStore(TARGET_DATABASE).importBackup(backup)
        assertEquals(2, restored.matches.size)
        assertEquals(2, restored.matchQuota.currentStreak)
        assertEquals(60, restored.battlePoints)
        assertEquals(2, restored.history.count { it.kind == "match_settlement" })
    }

    @Test
    fun versionTwoBackupWithoutMatchTableDataRemainsImportable() {
        val source = newStore()
        source.adjustPoints(25, "旧版R1战绩余额", WalletAccounts.BATTLE)
        val root = JSONObject(source.exportBackup())
            .put("version", 2)
        root.getJSONObject("state").remove("matches")
        source.close()

        val restored = newStore(TARGET_DATABASE).importBackup(root.toString())
        assertEquals(25, restored.battlePoints)
        assertTrue(restored.matches.isEmpty())
    }

    @Test
    fun versionOneBackupRemainsImportableAfterR2Upgrade() {
        val oldState = JSONObject()
            .put("points", 42)
            .put("wheels", org.json.JSONArray())
            .put("history", org.json.JSONArray())
        val backup = JSONObject()
            .put("format", "wish-planet-offline")
            .put("version", 1)
            .put("state", oldState)
            .toString()
        val restored = newStore(TARGET_DATABASE).importBackup(backup)
        assertEquals(42, restored.rewardPoints)
        assertTrue(restored.matches.isEmpty())
    }

    @Test
    fun schemaUpgradeFromR1PreservesExistingWalletAndLedger() {
        val first = newStore()
        first.adjustPoints(37, "R1保留积分", WalletAccounts.BATTLE)
        first.close()

        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        db.execSQL("DROP TRIGGER IF EXISTS match_records_no_update")
        db.execSQL("DROP TRIGGER IF EXISTS match_records_no_delete")
        db.execSQL("DROP TABLE IF EXISTS match_records")
        db.version = 1
        db.close()

        val upgraded = newStore()
        assertEquals(37, upgraded.load().battlePoints)
        assertTrue(upgraded.load().matches.isEmpty())
        val saved = upgraded.settleMatch(highMatch("upgrade-match-001")).second
        assertEquals(30, saved.earned)
        assertEquals(67, upgraded.load().battlePoints)
    }

    @Test
    fun matchRecordsAreAppendOnly() {
        val store = newStore()
        store.settleMatch(highMatch("append-only-match-001"))
        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        val updateFailed = runCatching {
            db.execSQL("UPDATE match_records SET earned=0")
        }.exceptionOrNull()
        val deleteFailed = runCatching {
            db.execSQL("DELETE FROM match_records")
        }.exceptionOrNull()
        db.close()
        assertTrue(updateFailed is SQLiteConstraintException)
        assertTrue(deleteFailed is SQLiteConstraintException)
        assertEquals(1, store.load().matches.size)
    }

    @Test
    fun failedMatchInsertRollsBackWalletAndLedger() {
        val store = newStore()
        val before = store.load()
        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        db.execSQL(
            "CREATE TRIGGER fail_match_insert BEFORE INSERT ON match_records " +
                "BEGIN SELECT RAISE(ABORT,'forced match insert failure'); END"
        )
        db.close()

        val failed = runCatching {
            store.settleMatch(highMatch("rollback-match-001"))
        }
        assertTrue(failed.isFailure)
        val after = store.load()
        assertEquals(before.battlePoints, after.battlePoints)
        assertEquals(before.history.size, after.history.size)
        assertTrue(after.matches.isEmpty())
    }

    private companion object {
        const val TEST_DATABASE = "wish-planet-r2-test.db"
        const val TARGET_DATABASE = "wish-planet-r2-target.db"
    }
}
