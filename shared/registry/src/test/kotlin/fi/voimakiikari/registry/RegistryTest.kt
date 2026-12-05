package fi.voimakiikari.registry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RegistryTest {
    @Test
    fun idsAndKeysAreUnique() {
        assertEquals(Registry.datasets.size, Registry.datasets.map { it.id }.toSet().size)
        assertEquals(Registry.datasets.size, Registry.datasets.map { it.key }.toSet().size)
    }

    @Test
    fun bordersAndProductionPointAtRegisteredDatasets() {
        for (b in Registry.borders) {
            assertNotNull(Registry.dataset(b.flowDatasetId), "flow of ${b.code}")
            b.exportCapId?.let { assertNotNull(Registry.dataset(it), "export capacity of ${b.code}") }
            b.importCapId?.let { assertNotNull(Registry.dataset(it), "import capacity of ${b.code}") }
            assertTrue(b.sign == 1 || b.sign == -1)
        }
        for (p in Registry.productionTypes) assertNotNull(Registry.dataset(p.datasetId), p.key)
    }

    @Test
    fun bordersUseIntradayCapacities() {
        val caps = Registry.borders.associate { it.code to (it.exportCapId to it.importCapId) }
        assertEquals(44 to 38, caps["SE1"])
        assertEquals(45 to 39, caps["SE3"])
        assertEquals(114 to 111, caps["EE"])
    }

    @Test
    fun endedOrMissingSeriesAreNotPolled() {
        val ended = setOf(26, 24, 27, 25, 115, 112, 189)
        assertTrue(Registry.datasets.none { it.id in ended })
    }

    @Test
    fun solarUsesTheFifteenMinuteForecast() {
        assertEquals(248, Registry.productionTypes.single { it.key == "solar" }.datasetId)
        assertFalse(Registry.datasets.any { it.id == 247 })
    }

    @Test
    fun dailyCallsStayWellUnderFingridQuota() {
        // Fingrid allows 10,000 calls a day; leave room for backfills after restarts.
        assertTrue(Registry.callsPerDay() <= 9_000, "planned ${Registry.callsPerDay()} calls a day")
    }

    @Test
    fun tierOneHoldsTheSpecSeries() {
        assertEquals(setOf(87, 89, 180, 187, 90, 195, 192, 193, 194), Registry.datasets.filter { it.tier == Tier.T1 }.map { it.id }.toSet())
    }
}
