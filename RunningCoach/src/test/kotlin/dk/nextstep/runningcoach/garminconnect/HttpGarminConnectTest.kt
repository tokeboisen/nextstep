package dk.nextstep.runningcoach.garminconnect

import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/**
 * The anti-corruption layer for EXT-01 "Garmin Connect" (as described by Feature-008 SVC-02/SVC-03) against the fake
 * Garmin: the key is exchanged for a token, Garmin's JSON becomes [GarminActivity], and errors become
 * [GarminKeyRejectedException] and [GarminUnavailableException] without the key.
 */
class HttpGarminConnectTest {

    private val garmin = HttpGarminConnect(FakeGarminConnect.baseUrl, JsonMapper.builder().build(), Clock.systemDefaultZone())

    // Feature-008 CMD-01 "Get userprofile/settings": the key is exchanged for a token, and Garmin is called with the token.
    @Test
    fun `Feature-008 CMD-01 exchanges the key for an access token and calls Garmin with the token - EXT-01`() {
        val key = FakeGarminConnect.newKey()

        garmin.getUserProfileSettings(GarminApiKey(key))

        val tokenRequests = FakeGarminConnect.requestsWith("ApiKey $key")
        assertEquals(listOf("POST /personalapitoken-service/personal-api/personal-api-key/token"), tokenRequests.map { "${it.method} ${it.path}" })
        val settings = FakeGarminConnect.requests.filter { it.path == "/userprofile-service/userprofile/settings" && it.authorization?.startsWith("Bearer ") == true }
        assertTrue(settings.isNotEmpty())
        assertTrue(settings.none { it.authorization!!.contains(key) })
    }

    @Test
    fun `The access token is reused for 24 hours - one token request for several calls`() {
        val key = FakeGarminConnect.newKey()

        garmin.getUserProfileSettings(GarminApiKey(key))
        garmin.activities(GarminApiKey(key), LocalDate.of(2026, 11, 4), LocalDate.of(2026, 11, 10))
        garmin.getUserProfileSettings(GarminApiKey(key))

        assertEquals(1, FakeGarminConnect.requestsWith("ApiKey $key").size)
    }

    @Test
    fun `A key Garmin does not accept is rejected, and the key is not in the message - GarminKeyRejectedException`() {
        val key = FakeGarminConnect.unknownKey()

        val e = assertFailsWith<GarminKeyRejectedException> { garmin.getUserProfileSettings(GarminApiKey(key)) }

        assertFalse(e.message.orEmpty().contains(key))
        assertEquals("GarminApiKey(***)", GarminApiKey(key).toString())
    }

    @Test
    fun `A key Garmin deletes later is rejected, also with an access token that has not expired - GarminKeyRejectedException`() {
        val key = FakeGarminConnect.newKey()
        garmin.getUserProfileSettings(GarminApiKey(key))

        FakeGarminConnect.account(key).rejected = true

        assertFailsWith<GarminKeyRejectedException> { garmin.activities(GarminApiKey(key), LocalDate.of(2026, 11, 4), LocalDate.of(2026, 11, 10)) }
    }

    @Test
    fun `Garmin answering with an error is unavailable, not a rejected key - GarminUnavailableException`() {
        val key = FakeGarminConnect.newKey()
        FakeGarminConnect.account(key).unavailable = true

        val e = assertFailsWith<GarminUnavailableException> { garmin.getUserProfileSettings(GarminApiKey(key)) }

        assertFalse(e.message.orEmpty().contains(key))
    }

    @Test
    fun `Garmin that cannot be reached is unavailable - GarminUnavailableException`() {
        val unreachable = HttpGarminConnect("http://127.0.0.1:1", JsonMapper.builder().build(), Clock.systemDefaultZone())

        assertFailsWith<GarminUnavailableException> { unreachable.getUserProfileSettings(GarminApiKey(FakeGarminConnect.newKey())) }
    }

    // Feature-004 the Garmin list: Garmin's activity list for the dates, with runs and Garmin's subtypes of running marked.
    @Test
    fun `The activity list has the activities of the dates with km, seconds and pace, and marks runs - EXT-01`() {
        val key = FakeGarminConnect.newKey()
        val account = FakeGarminConnect.account(key)
        val run = FakeGarminConnect.Activity(start = LocalDateTime.of(2026, 11, 9, 17, 30))
        val treadmill = FakeGarminConnect.Activity(start = LocalDateTime.of(2026, 11, 7, 6, 15), typeKey = "treadmill_running", name = "Treadmill")
        val ride = FakeGarminConnect.Activity(start = LocalDateTime.of(2026, 11, 10, 8, 0), typeKey = "cycling", name = "Ride")
        val old = FakeGarminConnect.Activity(start = LocalDateTime.of(2026, 11, 2, 17, 0))
        account.activities += listOf(run, treadmill, ride, old)

        val activities = garmin.activities(GarminApiKey(key), LocalDate.of(2026, 11, 4), LocalDate.of(2026, 11, 10))

        assertEquals(listOf(ride.id, run.id, treadmill.id), activities.map { it.id })
        assertEquals(listOf(false, true, true), activities.map { it.running })
        val first = activities[1]
        assertEquals("Aarhus Run", first.name)
        assertEquals("Running", first.activityType)
        assertEquals("Treadmill running", activities[2].activityType)
        assertEquals(LocalDateTime.of(2026, 11, 9, 17, 30), first.start)
        assertEquals(BigDecimal("8.00"), first.distance)
        assertEquals(2700L, first.duration)
        assertEquals(339, first.averagePace)
    }

    // Feature-004 AGG-03: the fields are read from the activity's summary and intervals, and the workout from /workouts.
    @Test
    fun `An activity has the summary, the intervals and the workout performed - AGG-03 fields`() {
        val key = FakeGarminConnect.newKey()
        val activity = FakeGarminConnect.Activity(
            start = LocalDateTime.of(2026, 11, 10, 17, 30),
            ltHr = 169.0,
            ltSpeed = 1000.0 / 269,
            workoutName = "Threshold 4 × 8′",
            splits = listOf(
                FakeGarminConnect.Split("INTERVAL_ACTIVE", 4, 6400.0, 1920.0, 6400.0 / 1920, 166.0, 172.0),
                FakeGarminConnect.Split("INTERVAL_WARMUP", 1, 2000.0, 720.0, 2000.0 / 720, 132.0, 145.0),
                FakeGarminConnect.Split("RWD_RUN", 1, 9000.0, 3000.0, 3.0, 150.0, 172.0),
            ),
        )
        FakeGarminConnect.account(key).activities += activity

        val read = checkNotNull(garmin.activity(GarminApiKey(key), activity.id))

        assertEquals(
            GarminActivity(
                id = activity.id,
                running = true,
                name = "Aarhus Run",
                activityType = "Running",
                start = LocalDateTime.of(2026, 11, 10, 17, 30),
                workoutName = "Threshold 4 × 8′",
                distance = BigDecimal("8.00"),
                duration = 2700,
                movingTime = 2650,
                averagePace = 339,
                averageHr = 148,
                maxHr = 171,
                cadence = 172,
                trainingLoad = BigDecimal("98.4"),
                aerobicEffect = BigDecimal("3.2"),
                anaerobicEffect = BigDecimal("1.1"),
                effort = 7,
                feel = 75,
                compliance = 92,
                ltHr = 169,
                ltPace = 269,
                intervals = listOf(
                    GarminInterval(IntervalKind.WARM_UP, 1, BigDecimal("2.00"), 720, 360, 132, 145),
                    GarminInterval(IntervalKind.RUN, 4, BigDecimal("6.40"), 1920, 300, 166, 172),
                ),
            ),
            read,
        )
    }

    @Test
    fun `Fields Garmin does not provide are left empty - AGG-03`() {
        val key = FakeGarminConnect.newKey()
        val activity = FakeGarminConnect.Activity(
            start = LocalDateTime.of(2026, 11, 10, 7, 0), name = null, movingSeconds = null, averageHr = null, maxHr = null, cadence = null,
            trainingLoad = null, aerobicEffect = null, anaerobicEffect = null, rpe = null, feel = null, compliance = null,
        )
        FakeGarminConnect.account(key).activities += activity

        val read = checkNotNull(garmin.activity(GarminApiKey(key), activity.id))

        assertEquals(GarminActivity(activity.id, true, activityType = "Running", start = LocalDateTime.of(2026, 11, 10, 7, 0), distance = BigDecimal("8.00"), duration = 2700, averagePace = 339), read)
    }

    @Test
    fun `An activity Garmin does not know is null`() {
        val key = FakeGarminConnect.newKey()

        assertNull(garmin.activity(GarminApiKey(key), FakeGarminConnect.activityId()))
    }
}
