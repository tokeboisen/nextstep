package dk.nextstep.runningcoach.garminconnect

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ThreadLocalRandom
import tools.jackson.databind.json.JsonMapper

/**
 * A fake Garmin Connect Personal API for the tests: the JDK's HttpServer on a random port on 127.0.0.1. The tests never
 * call the real Garmin; IntegrationTest points `runningcoach.garmin.base-url` here.
 *
 * Each key has its own account ([account]) with activities, so the tests do not share data. A key without an account is
 * rejected (401) as at Garmin. The responses follow Garmin Connect's format as HttpGarminConnect reads it.
 */
object FakeGarminConnect {

    /** An activity at Garmin. Fields that are null are not included in Garmin's response. */
    data class Activity(
        val id: Long = activityId(),
        val start: LocalDateTime,
        val typeKey: String = "running",
        val name: String? = "Aarhus Run",
        val distanceMeters: Double? = 8000.0,
        val durationSeconds: Double? = 2700.4,
        val movingSeconds: Double? = 2650.0,
        val averageSpeed: Double? = 2.95,
        val averageHr: Double? = 148.0,
        val maxHr: Double? = 171.0,
        val cadence: Double? = 172.3,
        val trainingLoad: Double? = 98.44,
        val aerobicEffect: Double? = 3.2,
        val anaerobicEffect: Double? = 1.06,
        val rpe: Int? = 70,
        val feel: Int? = 75,
        val compliance: Int? = 92,
        val ltHr: Double? = null,
        val ltSpeed: Double? = null,
        val workoutName: String? = null,
        val splits: List<Split> = emptyList(),
    )

    /** A split summary, e.g. INTERVAL_ACTIVE. */
    data class Split(val type: String, val count: Int, val distanceMeters: Double, val durationSeconds: Double, val averageSpeed: Double, val averageHr: Double, val maxHr: Double)

    class Account {
        val activities = CopyOnWriteArrayList<Activity>()

        /** The key is deleted or expired at Garmin: the key and its tokens are rejected. */
        @Volatile
        var rejected = false

        /** Garmin answers 503 to everything for the key. */
        @Volatile
        var unavailable = false
    }

    /** A call Garmin has received: method, path with query and the Authorization header. */
    data class Request(val method: String, val path: String, val authorization: String?)

    private val accounts = ConcurrentHashMap<String, Account>()
    private val tokens = ConcurrentHashMap<String, String>()
    private val jsonMapper = JsonMapper.builder().build()

    val requests = CopyOnWriteArrayList<Request>()

    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange -> exchange.use(::handle) }
        start()
    }

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    /** A new key with its own account, which Garmin accepts. */
    fun newKey(): String = "test-key-${UUID.randomUUID()}".also { accounts[it] = Account() }

    /** A key Garmin does not know and therefore rejects. */
    fun unknownKey(): String = "unknown-key-${UUID.randomUUID()}"

    fun account(key: String): Account = checkNotNull(accounts[key]) { "The key has no account" }

    fun activityId(): Long = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L)

    /** The calls with a specific Authorization header, e.g. `ApiKey <the key>`. */
    fun requestsWith(authorization: String): List<Request> = requests.filter { it.authorization == authorization }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.rawPath
        val authorization = exchange.requestHeaders.getFirst("Authorization")
        requests += Request(exchange.requestMethod, path + (exchange.requestURI.rawQuery?.let { "?$it" } ?: ""), authorization)
        if (exchange.requestMethod == "POST" && path == "/personalapitoken-service/personal-api/personal-api-key/token") {
            val key = authorization?.removePrefix("ApiKey ")
            val account = key?.let { accounts[it] }
            when {
                account == null || account.rejected -> send(exchange, 401, "")
                account.unavailable -> send(exchange, 503, "")
                else -> send(exchange, 200, token(key), "text/plain")
            }
            return
        }
        val key = authorization?.removePrefix("Bearer ")?.let { tokens[it] }
        val account = key?.let { accounts[it] }
        when {
            exchange.requestMethod != "GET" -> send(exchange, 405, "")
            account == null || account.rejected -> send(exchange, 401, "")
            account.unavailable -> send(exchange, 503, "")
            path == "/userprofile-service/userprofile/settings" ->
                json(exchange, mapOf("id" to 1, "userData" to mapOf("gender" to "MALE", "measurementSystem" to "metric")))
            path == "/activitylist-service/activities/search/activities" -> json(exchange, search(account, query(exchange)))
            path.matches(Regex("/activity-service/activity/\\d+/workouts")) -> {
                val activity = account.activities.find { it.id == path.split('/')[3].toLong() }
                if (activity == null) send(exchange, 404, "") else json(exchange, listOfNotNull(activity.workoutName?.let { mapOf("workoutName" to it) }))
            }
            path.matches(Regex("/activity-service/activity/\\d+")) -> {
                val activity = account.activities.find { it.id == path.substringAfterLast('/').toLong() }
                if (activity == null) send(exchange, 404, "") else json(exchange, details(activity))
            }
            else -> send(exchange, 404, "")
        }
    }

    /** The activity list: from startDate up to and including endDate, newest first, with start and limit. */
    private fun search(account: Account, query: Map<String, String>): List<Map<String, Any>> {
        val from = query["startDate"]?.let(LocalDate::parse) ?: LocalDate.MIN
        val to = query["endDate"]?.let(LocalDate::parse) ?: LocalDate.MAX
        val start = query["start"]?.toInt() ?: 0
        val limit = query["limit"]?.toInt() ?: 20
        return account.activities.filter { it.start.toLocalDate() in from..to }
            .sortedByDescending { it.start }
            .drop(start)
            .take(limit)
            .map(::listItem)
    }

    private fun listItem(a: Activity): Map<String, Any> = compact(
        "activityId" to a.id,
        "activityName" to a.name,
        "startTimeLocal" to a.start.format(LIST_TIME),
        "activityType" to type(a.typeKey),
        "distance" to a.distanceMeters,
        "duration" to a.durationSeconds,
        "movingDuration" to a.movingSeconds,
        "averageSpeed" to a.averageSpeed,
        "averageHR" to a.averageHr,
        "maxHR" to a.maxHr,
        "averageRunningCadenceInStepsPerMinute" to a.cadence,
        "activityTrainingLoad" to a.trainingLoad,
        "aerobicTrainingEffect" to a.aerobicEffect,
        "anaerobicTrainingEffect" to a.anaerobicEffect,
    )

    private fun details(a: Activity): Map<String, Any> = compact(
        "activityId" to a.id,
        "activityName" to a.name,
        "activityTypeDTO" to type(a.typeKey),
        "summaryDTO" to compact(
            "startTimeLocal" to a.start.format(DETAILS_TIME),
            "distance" to a.distanceMeters,
            "duration" to a.durationSeconds,
            "movingDuration" to a.movingSeconds,
            "averageSpeed" to a.averageSpeed,
            "averageHR" to a.averageHr,
            "maxHR" to a.maxHr,
            "averageRunCadence" to a.cadence,
            "activityTrainingLoad" to a.trainingLoad,
            "trainingEffect" to a.aerobicEffect,
            "anaerobicTrainingEffect" to a.anaerobicEffect,
            "directWorkoutRpe" to a.rpe,
            "directWorkoutFeel" to a.feel,
            "directWorkoutComplianceScore" to a.compliance,
            "lactateThresholdBpm" to a.ltHr,
            "lactateThresholdSpeed" to a.ltSpeed,
        ),
        "splitSummaries" to a.splits.map {
            mapOf(
                "splitType" to it.type,
                "noOfSplits" to it.count,
                "distance" to it.distanceMeters,
                "duration" to it.durationSeconds,
                "averageSpeed" to it.averageSpeed,
                "averageHR" to it.averageHr,
                "maxHR" to it.maxHr,
            )
        },
    )

    private fun type(typeKey: String): Map<String, Any> = when (typeKey) {
        "running" -> mapOf("typeId" to 1, "typeKey" to typeKey, "parentTypeId" to 17)
        "treadmill_running" -> mapOf("typeId" to 18, "typeKey" to typeKey, "parentTypeId" to 1)
        "cycling" -> mapOf("typeId" to 2, "typeKey" to typeKey, "parentTypeId" to 17)
        else -> mapOf("typeId" to 999, "typeKey" to typeKey, "parentTypeId" to 4)
    }

    /** A token like Garmin's: a JWT with `exp` 24 hours ahead. */
    private fun token(key: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"none"}""".toByteArray())
        val payload = encoder.encodeToString("""{"exp":${Instant.now().plusSeconds(86_400).epochSecond}}""".toByteArray())
        val token = "$header.$payload.${UUID.randomUUID()}"
        tokens[token] = key
        return token
    }

    private fun compact(vararg fields: Pair<String, Any?>): Map<String, Any> =
        fields.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()

    private fun query(exchange: HttpExchange): Map<String, String> =
        exchange.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }.associate {
            val (k, v) = it.split('=', limit = 2)
            k to URLDecoder.decode(v, StandardCharsets.UTF_8)
        }

    private fun json(exchange: HttpExchange, body: Any) = send(exchange, 200, jsonMapper.writeValueAsString(body), "application/json")

    private fun send(exchange: HttpExchange, status: Int, body: String, contentType: String = "text/plain") {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", contentType)
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
    }

    private val LIST_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val DETAILS_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.S")
}
