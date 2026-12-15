package top.jianpushibie.wishplanet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OfflineWheelEngineTest {
    @Test
    fun oneOptionAlwaysWins() {
        repeat(50) { seed ->
            assertEquals(0, weightedIndex(listOf(7), Random(seed)))
        }
    }

    @Test
    fun weightedChoiceAlwaysReturnsAnExistingIndex() {
        val weights = listOf(30, 24, 18, 12, 8, 6, 4, 3, 2, 1)
        repeat(5000) { seed ->
            val index = weightedIndex(weights, Random(seed))
            assertTrue(index in weights.indices)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroWeightIsRejected() {
        weightedIndex(listOf(1, 0, 2), Random(1))
    }

    @Test
    fun pointChangesNeverCreateNegativeBalance() {
        assertEquals(0, applyPointDelta(3, -10))
        assertEquals(8, applyPointDelta(3, 5))
    }

    @Test
    fun pointBalanceIsCappedAtIntegerLimit() {
        assertEquals(Int.MAX_VALUE, applyPointDelta(Int.MAX_VALUE - 1, 100))
    }
}
