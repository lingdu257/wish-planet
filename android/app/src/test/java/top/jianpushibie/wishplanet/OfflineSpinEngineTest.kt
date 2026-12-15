package top.jianpushibie.wishplanet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OfflineSpinEngineTest {
    @Test
    fun originalQuestionBankContainsExactlyFiftyQuestionsInFiveThemes() {
        assertEquals(50, OfflineSpinEngine.questions.size)
        assertEquals(5, OfflineSpinEngine.themeNames.size)
        assertEquals(listOf(25, 25, 20, 20, 10), OfflineSpinEngine.themeWeights)
        assertEquals("你最喜欢吃什么东西？", OfflineSpinEngine.questions.first())
        assertEquals("自由提出一个双方都愿意讨论的问题。", OfflineSpinEngine.questions.last())
        assertEquals(10, OfflineSpinEngine.questions.take(10).size)
        assertEquals(10, OfflineSpinEngine.questions.drop(10).take(10).size)
        assertEquals(10, OfflineSpinEngine.questions.drop(20).take(10).size)
        assertEquals(10, OfflineSpinEngine.questions.drop(30).take(10).size)
        assertEquals(10, OfflineSpinEngine.questions.drop(40).take(10).size)
    }

    @Test
    fun everyFiveMatchGroupContainsExactlyTwoOrThreeTruthResults() {
        var state = SpinRoundState()
        val random = Random(20261215)
        val records = (0 until 100).map { index ->
            val allocation = OfflineSpinEngine.allocate(
                matchId = "engine-match-$index",
                createdAt = index.toLong(),
                state = state,
                random = random
            )
            state = allocation.nextState
            allocation.record
        }
        records.chunked(5).forEach { group ->
            assertEquals(5, group.size)
            assertEquals(listOf(1, 2, 3, 4, 5), group.map { it.truthGroupPosition })
            assertEquals(1, group.map { it.truthGroupId }.distinct().size)
            assertTrue(group.count { it.kind == SpinKinds.TRUTH } in 2..3)
            assertEquals(group.count { it.kind == SpinKinds.TRUTH }, group.first().truthGroupTotal)
        }
    }

    @Test
    fun everySevenTruthTurnsContainFiveMeAskHerAndTwoHerAskMe() {
        var state = SpinRoundState()
        val random = Random(7331)
        val askers = mutableListOf<String>()
        repeat(100) { index ->
            val allocation = OfflineSpinEngine.allocate(
                matchId = "asker-match-$index",
                createdAt = index.toLong(),
                state = state,
                random = random
            )
            state = allocation.nextState
            if (allocation.record.kind == SpinKinds.TRUTH) {
                askers.add(requireNotNull(allocation.record.asker))
            }
        }
        assertTrue(askers.size >= 14)
        askers.chunked(7).forEach { group ->
            if (group.size == 7) {
                assertEquals(5, group.count { it == SpinAskers.ME })
                assertEquals(2, group.count { it == SpinAskers.HER })
            }
        }
    }

    @Test
    fun pointRewardsUseOriginalDescendingWeightsAndNeverProduceEmptyResults() {
        assertEquals(listOf(120, 100, 80, 60, 50, 35, 25, 15, 10, 5), OfflineSpinEngine.pointWeights)
        assertTrue(OfflineSpinEngine.pointWeights.zipWithNext().all { it.first > it.second })
        val random = Random(991)
        repeat(20_000) {
            assertTrue(OfflineSpinEngine.weightedPoints(random) in 1..10)
        }
    }

    @Test
    fun secondWheelAlwaysSelectsOneOfFiftyQuestionsAndAvoidsImmediateRepeat() {
        val random = Random(115)
        var previous: Int? = null
        repeat(500) {
            val selected = OfflineSpinEngine.chooseQuestion(previous, null, random)
            assertTrue(selected.index in 0..49)
            assertEquals(selected.index / 10, selected.themeIndex)
            assertEquals("random", selected.mode)
            assertNotEquals(previous, selected.index)
            previous = selected.index
        }
    }

    @Test
    fun designatedQuestionIsUsedExactlyAsSelected() {
        val selected = OfflineSpinEngine.chooseQuestion(18, 42, Random(1))
        assertEquals(42, selected.index)
        assertEquals(4, selected.themeIndex)
        assertEquals("designated", selected.mode)
    }

    @Test
    fun allocationDoesNotConsumeDesignatedQuestionBeforeTheSecondWheel() {
        val allocation = OfflineSpinEngine.allocate(
            "designated-match-001",
            1L,
            SpinRoundState(designatedQuestion = 18),
            Random(7)
        )
        assertEquals(18, allocation.nextState.designatedQuestion)
    }

    @Test
    fun invalidQueueStateIsRejected() {
        val invalid = SpinRoundState(
            truthQueue = listOf(true, false),
            truthGroupId = "group",
            truthGroupPosition = 1,
            truthGroupTotal = 2
        )
        assertTrue(runCatching { OfflineSpinEngine.validateRoundState(invalid) }.isFailure)
    }
}
