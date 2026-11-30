package dk.nextstep.runningcoach.garminconnect

import org.springframework.context.annotation.Profile
import dk.nextstep.runningcoach.platform.Apps
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * [GarminConnect] over HTTP against the Garmin Connect Personal API. The base URL is configurable
 * (`runningcoach.garmin.base-url`, the environment variable RUNNINGCOACH_GARMIN_BASE_URL), so the tests and manual testing
 * can use a fake Garmin; the default is https://personal.connectapi.garmin.com.
 *
 * The key is exchanged for an access token with `POST /personalapitoken-service/personal-api/personal-api-key/token`
 * and the header `Authorization: ApiKey <the key>`. The token is valid for 24 hours and cannot be renewed, so a new one
 * is fetched with the key when it is about to expire, or when Garmin rejects it. Tokens are only kept in memory, under
 * a SHA-256 of the key.
 *
 * The paths and parameters are in Garmin's official Python client (github.com/garmin/connect-personal-api-python). The
 * fields in Garmin's JSON are not documented there; they are read according to Garmin Connect's known format, and a field
 * that is missing is left empty (Feature-004: "Fields that Garmin does not provide are left empty").
 *
 * The key and the token never appear in a log or an error message.
 */
@Component
@Profile(Apps.ATHLETE)
class HttpGarminConnect(
    @Value("\${runningcoach.garmin.base-url}") baseUrl: String,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
) : GarminConnect {

    private val baseUrl = baseUrl.trimEnd('/')
    private val httpClient: HttpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
    private val tokens = ConcurrentHashMap<String, AccessToken>()

    private data class AccessToken(val value: String, val expiresAt: Instant)

    override fun getUserProfileSettings(key: GarminApiKey) {
        get(key, USER_PROFILE_SETTINGS)
    }

    override fun activities(key: GarminApiKey, from: LocalDate, to: LocalDate): List<GarminActivity> {
        val activities = mutableListOf<GarminActivity>()
        for (page in 0 until MAX_PAGES) {
            val query = mapOf("start" to "${page * PAGE_SIZE}", "limit" to "$PAGE_SIZE", "startDate" to "$from", "endDate" to "$to")
            val body = get(key, SEARCH_ACTIVITIES, query) ?: break
            val items = json(body).takeIf { it.isArray } ?: throw unreadable()
            items.mapNotNullTo(activities, ::activityFromList)
            if (items.size() < PAGE_SIZE) break
        }
        return activities.sortedByDescending { it.start }
    }

    override fun activity(key: GarminApiKey, id: Long): GarminActivity? {
        val body = get(key, "$ACTIVITY/$id", notFoundIsNull = true) ?: return null
        val activity = activityFromDetails(json(body)) ?: throw unreadable()
        return activity.copy(workoutName = workoutName(key, id))
    }

    /**
     * The original FIT file from `/download-service/files/activity/{id}`, which Garmin sends as a zip with the .fit file.
     * Any failure gives null: the run is then completed from the summary alone. (To be verified against the Personal API.)
     */
    override fun activityFile(key: GarminApiKey, id: Long): ByteArray? = try {
        val request = HttpRequest.newBuilder(URI.create("$baseUrl$DOWNLOAD/$id"))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "*/*")
            .header("Authorization", "Bearer ${accessToken(key).value}")
            .GET()
            .build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() != 200) {
            log.info("Garmin gave no activity file for {}: {}", id, response.statusCode())
            null
        } else {
            unzipFit(response.body())
        }
    } catch (e: Exception) {
        log.info("Garmin gave no activity file for {}: {}", id, e.javaClass.simpleName)
        null
    }

    /** The first .fit file in a zip, or the bytes themselves when they already are a FIT file. */
    private fun unzipFit(bytes: ByteArray): ByteArray? {
        if (bytes.size >= 12 && String(bytes, 8, 4, Charsets.US_ASCII) == ".FIT") return bytes
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                if (entry.name.endsWith(".fit", ignoreCase = true)) return zip.readNBytes(MAX_FILE_BYTES)
            }
        }
        return null
    }

    /** The name of the workout performed in the activity; null for an activity without a structured workout. */
    private fun workoutName(key: GarminApiKey, id: Long): String? {
        val body = get(key, "$ACTIVITY/$id/workouts", notFoundIsNull = true) ?: return null
        val node = json(body)
        val workouts = if (node.isArray) node else node.path("workouts")
        if (!workouts.isArray || workouts.size() == 0) return null
        val workout = workouts.get(0)
        return workout.text("workoutName") ?: workout.text("name")
    }

    /**
     * GET against Garmin with a valid access token. If Garmin rejects the token (401/403), a new one is fetched with the
     * key, and the call is tried once more. Returns the response, or null for an empty response and for 404 when
     * [notFoundIsNull].
     */
    private fun get(key: GarminApiKey, path: String, query: Map<String, String> = emptyMap(), notFoundIsNull: Boolean = false): String? {
        val uri = URI.create(baseUrl + path + queryString(query))
        repeat(2) { attempt ->
            val token = accessToken(key)
            val request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer ${token.value}")
                .GET()
                .build()
            val response = send(request)
            when (response.statusCode()) {
                200 -> return response.body().takeIf { it.isNotBlank() }
                204 -> return null
                401, 403 -> {
                    tokens.remove(fingerprint(key), token)
                    if (attempt == 1) throw GarminKeyRejectedException()
                }
                404 -> if (notFoundIsNull) return null else throw GarminUnavailableException("Garmin Connect answered 404 to $path")
                else -> throw GarminUnavailableException("Garmin Connect answered ${response.statusCode()} to $path")
            }
        }
        throw GarminKeyRejectedException()
    }

    /** An access token for [key]: the stored one if it is valid for at least 5 more minutes, otherwise a new one. */
    private fun accessToken(key: GarminApiKey): AccessToken {
        val fingerprint = fingerprint(key)
        val now = clock.instant()
        tokens[fingerprint]?.takeIf { it.expiresAt.isAfter(now.plus(TOKEN_MARGIN)) }?.let { return it }
        val request = try {
            HttpRequest.newBuilder(URI.create(baseUrl + TOKEN))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "*/*")
                .header("Authorization", "ApiKey ${key.value}")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build()
        } catch (e: IllegalArgumentException) {
            // A key that cannot be in a header. The exception may contain the key, so it is not passed on.
            throw GarminKeyRejectedException()
        }
        val response = send(request)
        when (response.statusCode()) {
            200 -> {}
            400, 401, 403 -> throw GarminKeyRejectedException()
            else -> throw GarminUnavailableException("Garmin Connect answered ${response.statusCode()} to the token call")
        }
        val value = tokenValue(response.body()) ?: throw unreadable()
        val token = AccessToken(value, expiry(value, now))
        tokens[fingerprint] = token
        return token
    }

    private fun send(request: HttpRequest): HttpResponse<String> =
        try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (e: IOException) {
            throw GarminUnavailableException("Garmin Connect could not be reached: ${e.javaClass.simpleName}", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw GarminUnavailableException("The call to Garmin Connect was interrupted", e)
        }

    /** Garmin answers with the token as text; a JSON response with `access_token` is also read. */
    private fun tokenValue(body: String): String? {
        val text = body.trim()
        if (!text.startsWith("{")) return text.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
        return runCatching { jsonMapper.readTree(text).text("access_token") }.getOrNull()
    }

    /** The token's expiry from the JWT's `exp`, otherwise 24 hours from now. */
    private fun expiry(token: String, now: Instant): Instant {
        val exp = runCatching {
            val payload = Base64.getUrlDecoder().decode(token.split('.')[1])
            jsonMapper.readTree(payload).get("exp")?.takeIf { it.isNumber }?.longValue()
        }.getOrNull()
        return exp?.let(Instant::ofEpochSecond) ?: now.plus(TOKEN_LIFETIME)
    }

    private fun json(body: String): JsonNode =
        try {
            jsonMapper.readTree(body)
        } catch (e: RuntimeException) {
            throw unreadable()
        }

    private fun unreadable() = GarminUnavailableException("Garmin Connect answered with something that could not be read")

    // ---------- Garmin's JSON → GarminActivity ----------

    /** An activity in the activity list (activitylist-service): the fields are directly on the object. */
    private fun activityFromList(node: JsonNode): GarminActivity? {
        val id = node.long("activityId") ?: return null
        val type = node.path("activityType")
        return GarminActivity(
            id = id,
            running = running(type),
            name = node.text("activityName"),
            activityType = typeName(type),
            start = dateTime(node.text("startTimeLocal")),
            distance = km(node.double("distance")),
            duration = seconds(node.double("duration")),
            movingTime = seconds(node.double("movingDuration")),
            averagePace = pace(node.double("averageSpeed")),
            averageHr = whole(node.double("averageHR")),
            maxHr = whole(node.double("maxHR")),
            cadence = whole(node.double("averageRunningCadenceInStepsPerMinute")),
            trainingLoad = decimal(node.double("activityTrainingLoad"), 1),
            aerobicEffect = decimal(node.double("aerobicTrainingEffect"), 1),
            anaerobicEffect = decimal(node.double("anaerobicTrainingEffect"), 1),
        )
    }

    /**
     * A single activity (activity-service): the type in `activityTypeDTO`, the numbers in `summaryDTO` and the intervals in
     * `splitSummaries`. If one of the objects is missing, the fields are read from the activity itself as in the list.
     */
    private fun activityFromDetails(node: JsonNode): GarminActivity? {
        val id = node.long("activityId") ?: return null
        val type = node.get("activityTypeDTO") ?: node.path("activityType")
        val summary = node.get("summaryDTO")?.takeIf { it.isObject } ?: node
        fun number(vararg fields: String): Double? = fields.firstNotNullOfOrNull { summary.double(it) ?: node.double(it) }
        return GarminActivity(
            id = id,
            running = running(type),
            name = node.text("activityName"),
            activityType = typeName(type),
            start = dateTime(summary.text("startTimeLocal") ?: node.text("startTimeLocal")),
            distance = km(number("distance")),
            duration = seconds(number("duration")),
            movingTime = seconds(number("movingDuration")),
            averagePace = pace(number("averageSpeed")),
            averageHr = whole(number("averageHR")),
            maxHr = whole(number("maxHR")),
            cadence = whole(number("averageRunCadence", "averageRunningCadenceInStepsPerMinute")),
            trainingLoad = decimal(number("activityTrainingLoad"), 1),
            aerobicEffect = decimal(number("trainingEffect", "aerobicTrainingEffect"), 1),
            anaerobicEffect = decimal(number("anaerobicTrainingEffect"), 1),
            // Garmin stores RPE as 10–100 (1–10 times 10).
            effort = number("directWorkoutRpe")?.let { whole(it / 10) },
            feel = whole(number("directWorkoutFeel")),
            compliance = whole(number("directWorkoutComplianceScore")),
            ltHr = whole(number("lactateThresholdBpm")),
            ltPace = pace(number("lactateThresholdSpeed")),
            intervals = intervals(node.path("splitSummaries")),
        )
    }

    /** Garmin's split summaries of type INTERVAL_*; other summaries (e.g. run/walk detection) are not intervals. */
    private fun intervals(splits: JsonNode): List<GarminInterval> {
        if (!splits.isArray) return emptyList()
        return splits.values().mapNotNull { split ->
            val kind = INTERVAL_KINDS[split.text("splitType")] ?: return@mapNotNull null
            GarminInterval(
                kind = kind,
                count = whole(split.double("noOfSplits")),
                distance = km(split.double("distance")),
                duration = seconds(split.double("duration")),
                averagePace = pace(split.double("averageSpeed")),
                averageHr = whole(split.double("averageHR")),
                maxHr = whole(split.double("maxHR")),
            )
        }.sortedBy { it.kind.ordinal }
    }

    /** Running and Garmin's subtypes of it: typeKey "running", "…_running" or "…_run", or running as parent type (1). */
    private fun running(type: JsonNode): Boolean {
        val key = type.text("typeKey") ?: return false
        return key == "running" || key.endsWith("_running") || key.endsWith("_run") || type.long("parentTypeId") == RUNNING_TYPE_ID
    }

    /** "treadmill_running" → "Treadmill running". */
    private fun typeName(type: JsonNode): String? =
        type.text("typeKey")?.replace('_', ' ')?.replaceFirstChar(Char::uppercase)

    private fun dateTime(value: String?): LocalDateTime? =
        value?.let { runCatching { LocalDateTime.parse(it.trim().replace(' ', 'T')).truncatedTo(ChronoUnit.SECONDS) }.getOrNull() }

    private fun km(meters: Double?): BigDecimal? =
        meters?.takeIf { it >= 0 }?.let { BigDecimal.valueOf(it).divide(BigDecimal(1000)).setScale(2, RoundingMode.HALF_UP) }

    private fun seconds(value: Double?): Long? = value?.takeIf { it >= 0 }?.roundToLong()

    /** Seconds per km from metres per second. */
    private fun pace(speed: Double?): Int? = speed?.takeIf { it > 0 }?.let { (1000 / it).roundToInt() }

    private fun whole(value: Double?): Int? = value?.takeIf { it.isFinite() }?.roundToInt()

    private fun decimal(value: Double?, scale: Int): BigDecimal? =
        value?.takeIf { it.isFinite() }?.let { BigDecimal.valueOf(it).setScale(scale, RoundingMode.HALF_UP) }

    private fun JsonNode.text(field: String): String? = get(field)?.takeIf { it.isString }?.stringValue()?.takeIf { it.isNotBlank() }

    private fun JsonNode.double(field: String): Double? = get(field)?.takeIf { it.isNumber }?.doubleValue()

    private fun JsonNode.long(field: String): Long? = get(field)?.takeIf { it.isIntegralNumber }?.longValue()

    private fun queryString(query: Map<String, String>): String =
        if (query.isEmpty()) "" else query.entries.joinToString("&", "?") { (k, v) -> k + "=" + URLEncoder.encode(v, StandardCharsets.UTF_8) }

    private fun fingerprint(key: GarminApiKey): String =
        MessageDigest.getInstance("SHA-256").digest(key.value.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private companion object {
        const val TOKEN = "/personalapitoken-service/personal-api/personal-api-key/token"
        const val USER_PROFILE_SETTINGS = "/userprofile-service/userprofile/settings"
        const val SEARCH_ACTIVITIES = "/activitylist-service/activities/search/activities"
        const val ACTIVITY = "/activity-service/activity"
        const val DOWNLOAD = "/download-service/files/activity"
        private val log = org.slf4j.LoggerFactory.getLogger(HttpGarminConnect::class.java)
        const val MAX_FILE_BYTES = 10 * 1024 * 1024

        const val PAGE_SIZE = 100
        const val MAX_PAGES = 5
        const val RUNNING_TYPE_ID = 1L

        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)
        val REQUEST_TIMEOUT: Duration = Duration.ofSeconds(30)
        val TOKEN_LIFETIME: Duration = Duration.ofHours(24)
        val TOKEN_MARGIN: Duration = Duration.ofMinutes(5)

        val INTERVAL_KINDS = mapOf(
            "INTERVAL_WARMUP" to IntervalKind.WARM_UP,
            "INTERVAL_ACTIVE" to IntervalKind.RUN,
            "INTERVAL_RECOVERY" to IntervalKind.RECOVERY,
            "INTERVAL_REST" to IntervalKind.REST,
            "INTERVAL_COOLDOWN" to IntervalKind.COOL_DOWN,
        )
    }
}
