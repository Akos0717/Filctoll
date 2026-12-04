package hu.filctoll.calendar

import hu.filctoll.location.BmeRooms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeptunTest {
    @Test
    fun cleansLessonTitles() {
        assertEquals(
            "Analízis 1 informatikusoknak (A1)",
            Neptun.cleanTitle("Analízis 1 informatikusoknak ( - A1) - Nagy Ilona;Dr. Tasnádi Tamás Péter;Dr. Nagy Noémi - Tanóra"),
        )
        assertEquals("Tanköri foglalkozás 1 (I07)", Neptun.cleanTitle("Tanköri foglalkozás 1 ( - I07) - Tanóra"))
        assertEquals("Saját esemény", Neptun.cleanTitle("Saját esemény"))
    }

    @Test
    fun comparesVersions() {
        assertTrue(hu.filctoll.update.Updater.isNewer("1.2", "1.1"))
        assertTrue(hu.filctoll.update.Updater.isNewer("v1.10", "1.9"))
        assertTrue(hu.filctoll.update.Updater.isNewer("1.1.1", "1.1"))
        assertFalse(hu.filctoll.update.Updater.isNewer("1.1", "1.1"))
        assertFalse(hu.filctoll.update.Updater.isNewer("1.0", "1.1"))
    }

    @Test
    fun detectsDeadlines() {
        assertTrue(Neptun.isDeadline("Zárthelyi (összegző értékelés) - Feladat - Határidő: 20:00:00"))
        assertFalse(Neptun.isDeadline("Bevezetés a számításelméletbe 1 ( - 1) - Dr. Szeszlér Dávid - Tanóra"))
    }

    @Test
    fun mapsBmeRoomsToBuildings() {
        assertEquals("I", BmeRooms.building("IB025")?.code)
        assertEquals("R", BmeRooms.building("R507")?.code)
        assertEquals("E", BmeRooms.building("E306ab")?.code)
        assertEquals("Q", BmeRooms.building("QBF10")?.code)
        assertEquals("ST", BmeRooms.building("St 101")?.code)
        assertEquals("E", BmeRooms.building("E1B")?.code)
        assertEquals("R", BmeRooms.building("R4L")?.code)
        assertEquals("Q", BmeRooms.building("QBP")?.code)
        assertEquals("Q", BmeRooms.building("Q-I")?.code)
        assertEquals("I", BmeRooms.building("IB027, IB028, IE007")?.code)
        assertNull(BmeRooms.building("TBA"))
        assertNull(BmeRooms.building("Budapest, Rákóczi út 5"))
        assertNull(BmeRooms.building("Ráday utca 12"))
    }
}
