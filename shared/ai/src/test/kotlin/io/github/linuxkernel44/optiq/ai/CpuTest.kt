package io.github.linuxkernel44.optiq.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class CpuTest {

    private fun cores(vararg groups: Pair<Int, Int>) = groups.flatMap { (count, speed) -> List(count) { speed } }

    @Test
    fun efficiencyCoresAreLeftOut() {
        // Galaxy S10: two large, two medium and four small.
        assertEquals(4, threadCount(cores(2 to 2_730_000, 2 to 2_310_000, 4 to 1_950_000)))
    }

    @Test
    fun aChipWithoutEfficiencyCoresUsesUpToSix() {
        assertEquals(6, threadCount(cores(2 to 4_608_000, 6 to 3_628_000)))
    }

    @Test
    fun coresThatCannotBeToldApartGiveFourThreads() {
        assertEquals(4, threadCount(emptyList()))
        assertEquals(4, threadCount(cores(8 to 2_000_000)))
    }
}
