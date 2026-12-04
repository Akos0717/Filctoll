package hu.filctoll.tracking

import hu.filctoll.data.Detection
import hu.filctoll.data.LocationSample
import hu.filctoll.data.PlaceEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class EvaluatorTest {
    private val min = 60_000L
    private val begin = 1_000_000_000L
    private val end = begin + 90 * min
    private val radius = 150f

    private fun sample(distance: Float, accuracy: Float = 20f, at: Long = begin + 10 * min) =
        LocationSample(sessionId = 1, time = at, distance = distance, accuracy = accuracy)

    private fun event(at: Long, entered: Boolean) = PlaceEvent(placeId = 1, time = at, entered = entered)

    @Test
    fun noPlaceIsUnknown() {
        val v = Evaluator.evaluate(null, begin, end, listOf(sample(10f)), emptyList())
        assertEquals(Detection.UNKNOWN, v.detection)
    }

    @Test
    fun anyInsideSampleIsPresent() {
        val v = Evaluator.evaluate(radius, begin, end, listOf(sample(2000f), sample(40f), sample(3000f)), emptyList())
        assertEquals(Detection.PRESENT, v.detection)
    }

    @Test
    fun allOutsideIsAbsent() {
        val v = Evaluator.evaluate(radius, begin, end, listOf(sample(2000f), sample(1500f)), emptyList())
        assertEquals(Detection.ABSENT, v.detection)
    }

    @Test
    fun accuracyGivesTolerance() {
        // 250 m-re van, de 120 m a pontatlanság: 150 + 120 = 270 m-en belül -> bent.
        assertEquals(Detection.PRESENT, Evaluator.evaluate(radius, begin, end, listOf(sample(250f, 120f)), emptyList()).detection)
        // A tűrés legfeljebb a sugárnyi: 350 m > 150 + 150.
        assertEquals(Detection.ABSENT, Evaluator.evaluate(radius, begin, end, listOf(sample(350f, 400f)), emptyList()).detection)
    }

    @Test
    fun inaccurateSamplesAreIgnored() {
        val v = Evaluator.evaluate(radius, begin, end, listOf(sample(5000f, 2000f)), emptyList())
        assertEquals(Detection.UNKNOWN, v.detection)
    }

    @Test
    fun noDataIsUnknown() {
        assertEquals(Detection.UNKNOWN, Evaluator.evaluate(radius, begin, end, emptyList(), emptyList()).detection)
    }

    @Test
    fun geofenceEnterBeforeClassIsPresent() {
        val v = Evaluator.evaluate(radius, begin, end, emptyList(), listOf(event(begin - 20 * min, true)))
        assertEquals(Detection.PRESENT, v.detection)
    }

    @Test
    fun geofenceTransitionDuringClassIsPresent() {
        val events = listOf(event(begin - 60 * min, false), event(begin + 30 * min, true))
        assertEquals(Detection.PRESENT, Evaluator.evaluate(radius, begin, end, emptyList(), events).detection)
    }

    @Test
    fun geofenceExitBeforeClassIsAbsent() {
        val events = listOf(event(begin - 120 * min, true), event(begin - 60 * min, false))
        assertEquals(Detection.ABSENT, Evaluator.evaluate(radius, begin, end, emptyList(), events).detection)
    }

    @Test
    fun staleGeofenceEventIsIgnored() {
        val events = listOf(event(begin - 13 * 60 * min, true))
        assertEquals(Detection.UNKNOWN, Evaluator.evaluate(radius, begin, end, emptyList(), events).detection)
    }

    @Test
    fun geofenceInsideOverridesOutsideSamples() {
        val v = Evaluator.evaluate(radius, begin, end, listOf(sample(900f)), listOf(event(begin + 5 * min, true)))
        assertEquals(Detection.PRESENT, v.detection)
    }

    @Test
    fun checkpointsAreInsideTheClass() {
        val points = Evaluator.checkpoints(begin, end)
        assertEquals(listOf(begin + 10 * min, begin + 45 * min, end - 10 * min), points)

        val short = Evaluator.checkpoints(begin, begin + 15 * min)
        assertEquals(1, short.size)
    }
}
