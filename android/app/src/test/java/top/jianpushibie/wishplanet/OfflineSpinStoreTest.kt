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
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineSpinStoreTest {
    private lateinit var context: Context
    private val stores = mutableListOf<OfflineStore>()
    private var clock = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(TARGET_DATABASE)
        stores.clear()
        clock = Instant.parse("2026-12-14T04:00:00Z").toEpochMilli()
        context.getSharedPreferences("wish_planet_offline_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun newStore(
        name: String = TEST_DATABASE,
        seed: Int = 20261215
    ): OfflineStore {
        return OfflineStore(context, name, Random(seed)) { clock }.also { stores.add(it) }
    }

    private fun match(id: String, kills: Int = 8, rank: Int = 8) =
        MatchInput(matchId = id, kills = kills, rank = rank)

    @After
    fun tearDown() {
        stores.forEach { runCatching { it.close() } }
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(TARGET_DATABASE)
    }

    @Test
    fun everySettledMatchGetsExactlyOnePendingFreeSpinAndReplayDoesNotDuplicateIt() {
        val store = newStore()
        val input = match("r3-auto-spin-0001")
        val first = store.settleMatch(input, clock)
        assertEquals(1, first.first.spins.size)
        assertEquals(input.matchId, first.first.spins.single().matchId)
        assertEquals(SpinStates.PENDING, first.first.spins.single().state)

        val replay = store.settleMatch(input, clock + 60_000)
        assertEquals(first.second, replay.second)
        assertEquals(1, replay.first.spins.size)
        assertEquals(first.first.battlePoints, replay.first.battlePoints)
    }

    @Test
    fun claimingSameSpinTwiceDoesNotDuplicateRewardOrChangeItsResult() {
        val store = newStore(seed = 42)
        store.settleMatch(match("r3-claim-spin-0001"), clock)
        val spin = store.load().spins.single()
        val first = store.claimSpin(spin.matchId).second
        val rewardAfterFirst = store.load().rewardPoints
        val ledgerAfterFirst = store.load().history.count { it.kind == "spin_reward" }

        val second = store.claimSpin(spin.matchId).second
        val final = store.load()
        assertEquals(first, second)
        assertEquals(rewardAfterFirst, final.rewardPoints)
        assertEquals(ledgerAfterFirst, final.history.count { it.kind == "spin_reward" })
        if (spin.kind == SpinKinds.POINTS) {
            assertEquals(SpinStates.COMPLETED, second.state)
            assertEquals(spin.points, second.credited)
        } else {
            assertEquals(SpinStates.REVEALED, second.state)
            assertEquals(0, final.history.count { it.kind == "spin_reward" })
        }
    }

    @Test
    fun truthGroupAndAskerDirectionQueuesFollowFiveAndSevenTurnRules() {
        val store = newStore(seed = 881)
        repeat(100) { index ->
            store.settleMatch(
                match("r3-group-match-${index.toString().padStart(4, '0')}"),
                clock + index * 1000L
            )
        }
        val spins = store.load().spins
        assertEquals(100, spins.size)
        spins.chunked(5).forEach { group ->
            assertEquals(5, group.size)
            assertEquals(listOf(1, 2, 3, 4, 5), group.map { it.truthGroupPosition })
            assertEquals(1, group.map { it.truthGroupId }.distinct().size)
            assertTrue(group.count { it.kind == SpinKinds.TRUTH } in 2..3)
        }
        val askers = spins.filter { it.kind == SpinKinds.TRUTH }.map { it.asker }
        assertTrue(askers.size >= 14)
        askers.chunked(7).filter { it.size == 7 }.forEach { group ->
            assertEquals(5, group.count { it == SpinAskers.ME })
            assertEquals(2, group.count { it == SpinAskers.HER })
        }
    }

    @Test
    fun truthQuestionAndDesignatedChoiceSurviveRestartAndV5BackupRoundTrip() {
        val source = newStore(seed = 99)
        repeat(10) { index ->
            source.settleMatch(match("r3-backup-match-${index.toString().padStart(3, '0')}"), clock + index * 1000L)
        }
        source.setDesignatedQuestion(49)
        val truth = source.load().spins.first { it.kind == SpinKinds.TRUTH }
        source.claimSpin(truth.matchId)
        val selected = source.chooseTruthQuestion(truth.matchId).second
        assertEquals(49, selected.questionIndex)
        assertEquals("designated", selected.questionMode)
        assertEquals(49, source.load().spinRoundState.lastQuestion)
        source.finishTruth(truth.matchId)
        val backup = source.exportBackup()
        assertEquals(5, JSONObject(backup).getInt("version"))
        source.close()

        val restored = newStore(TARGET_DATABASE)
        val state = restored.importBackup(backup)
        assertEquals(10, state.matches.size)
        assertEquals(10, state.spins.size)
        assertEquals(49, state.spinRoundState.lastQuestion)
        assertEquals(SpinStates.COMPLETED, state.spins.first { it.matchId == truth.matchId }.state)
        assertEquals(49, state.spins.first { it.matchId == truth.matchId }.questionIndex)
        assertEquals(null, state.spinRoundState.designatedQuestion)
    }

    @Test
    fun versionThreeR2BackupRemainsImportableWithoutRetroactiveSpinResults() {
        val source = newStore()
        source.settleMatch(match("r3-legacy-r2-match-01"), clock)
        val root = JSONObject(source.exportBackup())
            .put("version", 3)
        root.getJSONObject("state").remove("spin_round_state")
        root.getJSONObject("state").remove("spins")
        source.close()

        val restoredStore = newStore(TARGET_DATABASE)
        val restored = restoredStore.importBackup(root.toString())
        assertEquals(1, restored.matches.size)
        assertTrue(restored.spins.isEmpty())
        val next = restoredStore.settleMatch(match("r3-new-after-r2-import"), clock + 60_000)
        assertEquals(2, next.first.matches.size)
        assertEquals(1, next.first.spins.size)
    }

    @Test
    fun schemaUpgradeFromR2CreatesSpinTablesAndKeepsOldMatches() {
        val original = newStore()
        original.settleMatch(match("r3-upgrade-old-match"), clock)
        original.close()

        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        db.execSQL("DROP TABLE IF EXISTS match_spins")
        db.execSQL("DROP TABLE IF EXISTS spin_round_state")
        db.version = 2
        db.close()

        val upgraded = newStore()
        assertEquals(1, upgraded.load().matches.size)
        assertTrue(upgraded.load().spins.isEmpty())
        val next = upgraded.settleMatch(match("r3-upgrade-new-match"), clock + 60_000)
        assertEquals(2, next.first.matches.size)
        assertEquals(1, next.first.spins.size)
    }

    @Test
    fun spinInsertFailureRollsBackMatchWalletLedgerAndRoundQueueTogether() {
        val store = newStore()
        val before = store.load()
        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        db.execSQL(
            "CREATE TRIGGER fail_spin_insert BEFORE INSERT ON match_spins " +
                "BEGIN SELECT RAISE(ABORT,'forced spin insert failure'); END"
        )
        db.close()

        val failed = runCatching {
            store.settleMatch(match("r3-spin-rollback-0001"), clock)
        }
        assertTrue(failed.isFailure)
        val after = store.load()
        assertEquals(before.battlePoints, after.battlePoints)
        assertEquals(before.history.size, after.history.size)
        assertTrue(after.matches.isEmpty())
        assertTrue(after.spins.isEmpty())
        assertEquals(SpinRoundState(), after.spinRoundState)
    }

    @Test
    fun rewardCreditsRespectDailyAndWeeklyCapsAndDeferredPointsAreNeverLost() {
        val store = newStore(seed = 123456)
        repeat(600) { index ->
            store.settleMatch(
                match("r3-quota-match-${index.toString().padStart(4, '0')}", kills = 0, rank = 100),
                clock + index * 1000L
            )
        }
        val pointSpins = store.load().spins.filter { it.kind == SpinKinds.POINTS }
        val totalAwarded = pointSpins.sumOf { it.points }
        assertTrue("five-match groups guarantee at least 240 point spins", pointSpins.size >= 240)
        pointSpins.forEach { store.claimSpin(it.matchId) }

        var state = store.load()
        assertEquals(30, state.spinQuota.todayCredited)
        assertEquals(30, state.spinQuota.weekCredited)
        assertEquals(totalAwarded - 30, state.spinQuota.deferredPoints)
        assertTrue(state.spinQuota.deferredPoints > 0)

        repeat(4) {
            clock += 24L * 60L * 60L * 1000L
            state = store.load()
            assertEquals(30, state.spinQuota.todayCredited)
        }
        assertEquals(150, state.spinQuota.weekCredited)
        assertEquals(totalAwarded - 150, state.spinQuota.deferredPoints)

        clock += 3L * 24L * 60L * 60L * 1000L
        state = store.load()
        assertEquals(30, state.spinQuota.todayCredited)
        assertEquals(30, state.spinQuota.weekCredited)
        assertEquals((totalAwarded - 180).coerceAtLeast(0), state.spinQuota.deferredPoints)
    }

    @Test
    fun invalidBackupSpinReferenceIsRejectedWithoutReplacingCurrentData() {
        val source = newStore()
        source.settleMatch(match("r3-invalid-backup-0001"), clock)
        val root = JSONObject(source.exportBackup())
        val spins = root.getJSONObject("state").getJSONArray("spins")
        spins.getJSONObject(0).put("question_index", 99)
        val target = newStore(TARGET_DATABASE)
        target.adjustPoints(77, "原有积分")
        val before = target.load()
        val failed = runCatching { target.importBackup(root.toString()) }
        assertTrue(failed.isFailure)
        assertEquals(before.rewardPoints, target.load().rewardPoints)
        assertEquals(before.battlePoints, target.load().battlePoints)
        assertTrue(target.load().matches.isEmpty())
    }

    @Test
    fun truthQuestionCanBeRerolledWithoutRepeatingThePreviousQuestion() {
        val store = newStore(seed = 99)
        repeat(5) { index ->
            store.settleMatch(match("r3-reroll-match-$index"), clock + index * 1000L)
        }
        val truth = store.load().spins.first { it.kind == SpinKinds.TRUTH }
        store.claimSpin(truth.matchId)
        store.setDesignatedQuestion(49)

        val first = store.chooseTruthQuestion(truth.matchId).second
        assertEquals(49, first.questionIndex)
        assertEquals("designated", first.questionMode)

        val second = store.chooseTruthQuestion(truth.matchId).second
        assertTrue(second.questionIndex in OfflineSpinEngine.questions.indices)
        assertTrue(second.questionIndex != first.questionIndex)
        assertEquals("random", second.questionMode)
        assertEquals(second.questionIndex, store.load().spinRoundState.lastQuestion)
    }

    @Test
    fun truthCanBeSkippedForFreeBeforeChoosingAQuestionAndSkipSurvivesBackup() {
        val source = newStore(seed = 77)
        repeat(5) { index ->
            source.settleMatch(match("r3-skip-match-$index"), clock + index * 1000L)
        }
        val truth = source.load().spins.first { it.kind == SpinKinds.TRUTH }
        val pointsBefore = source.load().rewardPoints
        source.claimSpin(truth.matchId)
        val skippedState = source.skipTruth(truth.matchId)
        val skipped = skippedState.spins.first { it.matchId == truth.matchId }

        assertEquals(SpinStates.COMPLETED, skipped.state)
        assertTrue(skipped.skipped)
        assertEquals(null, skipped.questionIndex)
        assertEquals(pointsBefore, skippedState.rewardPoints)
        assertEquals(0, skippedState.history.count { it.kind == "spin_reward" })

        val backup = source.exportBackup()
        source.close()
        val restored = newStore(TARGET_DATABASE).importBackup(backup)
        val restoredSpin = restored.spins.first { it.matchId == truth.matchId }
        assertTrue(restoredSpin.skipped)
        assertEquals(SpinStates.COMPLETED, restoredSpin.state)
        assertEquals(null, restoredSpin.questionIndex)
    }

    @Test
    fun versionFourSpinBackupImportsWithDefaultNotSkippedState() {
        val source = newStore(seed = 55)
        repeat(5) { index ->
            source.settleMatch(match("r3-v4-backup-match-$index"), clock + index * 1000L)
        }
        val truth = source.load().spins.first { it.kind == SpinKinds.TRUTH }
        source.claimSpin(truth.matchId)
        source.chooseTruthQuestion(truth.matchId)
        val legacy = JSONObject(source.exportBackup()).put("version", 4)
        val rows = legacy.getJSONObject("state").getJSONArray("spins")
        for (index in 0 until rows.length()) rows.getJSONObject(index).remove("skipped")

        val restored = newStore(TARGET_DATABASE).importBackup(legacy.toString())
        assertEquals(5, restored.spins.size)
        assertTrue(restored.spins.all { !it.skipped })
        assertEquals(SpinStates.REVEALED, restored.spins.first { it.matchId == truth.matchId }.state)
    }

    @Test
    fun schemaUpgradeFromV3AddsSkipFlagWithoutLosingExistingSpins() {
        val original = newStore(seed = 22)
        repeat(5) { index ->
            original.settleMatch(match("r3-v3-upgrade-match-$index"), clock + index * 1000L)
        }
        original.close()

        val db = context.openOrCreateDatabase(TEST_DATABASE, Context.MODE_PRIVATE, null)
        db.execSQL("ALTER TABLE match_spins DROP COLUMN skipped")
        db.version = 3
        db.close()

        val upgraded = newStore(seed = 23)
        assertEquals(5, upgraded.load().spins.size)
        assertTrue(upgraded.load().spins.all { !it.skipped })
        val truth = upgraded.load().spins.first { it.kind == SpinKinds.TRUTH }
        upgraded.claimSpin(truth.matchId)
        val skipped = upgraded.skipTruth(truth.matchId).spins.first { it.matchId == truth.matchId }
        assertTrue(skipped.skipped)
    }

    private companion object {
        const val TEST_DATABASE = "wish-planet-r3-test.db"
        const val TARGET_DATABASE = "wish-planet-r3-target.db"
    }
}
