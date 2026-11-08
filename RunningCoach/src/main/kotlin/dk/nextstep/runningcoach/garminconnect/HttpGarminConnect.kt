package dk.nextstep.runningcoach.garminconnect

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
 * [GarminConnect] over HTTP mod Garmin Connect Personal API. Base-URL'en er konfigurerbar
 * (`runningcoach.garmin.base-url`, miljøvariablen RUNNINGCOACH_GARMIN_BASE_URL), så testene og afprøvningen kan bruge en
 * falsk Garmin; standarden er https://personal.connectapi.garmin.com.
 *
 * Nøglen byttes til et adgangstoken med `POST /personalapitoken-service/personal-api/personal-api-key/token` og headeren
 * `Authorization: ApiKey <nøglen>`. Tokenet gælder 24 timer og kan ikke fornyes, så der hentes et nyt med nøglen, når det
 * er ved at udløbe, eller når Garmin afviser det. Tokens holdes kun i hukommelsen, under en SHA-256 af nøglen.
 *
 * Stierne og parametrene står i Garmins officielle Python-klient (github.com/garmin/connect-personal-api-python). Felterne
 * i Garmins JSON er ikke dokumenteret dér; de læses efter Garmin Connects kendte format, og et felt, der mangler, bliver
 * tomt (Feature-004: "Fields that Garmin does not provide are left empty").
 *
 * Nøglen og tokenet står aldrig i en log eller en fejlbesked.
 */
@Component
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

    /** Navnet på den workout, der er udført i aktiviteten; null for en aktivitet uden struktureret workout. */
    private fun workoutName(key: GarminApiKey, id: Long): String? {
        val body = get(key, "$ACTIVITY/$id/workouts", notFoundIsNull = true) ?: return null
        val node = json(body)
        val workouts = if (node.isArray) node else node.path("workouts")
        if (!workouts.isArray || workouts.size() == 0) return null
        val workout = workouts.get(0)
        return workout.text("workoutName") ?: workout.text("name")
    }

    /**
     * GET mod Garmin med et gyldigt adgangstoken. Afviser Garmin tokenet (401/403), hentes et nyt med nøglen, og kaldet
     * prøves én gang til. Returnerer svaret, eller null for et tomt svar og for 404, når [notFoundIsNull].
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
                404 -> if (notFoundIsNull) return null else throw GarminUnavailableException("Garmin Connect svarede 404 på $path")
                else -> throw GarminUnavailableException("Garmin Connect svarede ${response.statusCode()} på $path")
            }
        }
        throw GarminKeyRejectedException()
    }

    /** Et adgangstoken til [key]: det gemte, hvis det gælder mindst 5 minutter endnu, ellers et nyt. */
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
            // En nøgle, der ikke kan stå i en header. Undtagelsen kan indeholde nøglen, så den videregives ikke.
            throw GarminKeyRejectedException()
        }
        val response = send(request)
        when (response.statusCode()) {
            200 -> {}
            400, 401, 403 -> throw GarminKeyRejectedException()
            else -> throw GarminUnavailableException("Garmin Connect svarede ${response.statusCode()} på token-kaldet")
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
            throw GarminUnavailableException("Garmin Connect kunne ikke nås: ${e.javaClass.simpleName}", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw GarminUnavailableException("Kaldet til Garmin Connect blev afbrudt", e)
        }

    /** Garmin svarer med tokenet som tekst; et JSON-svar med `access_token` læses også. */
    private fun tokenValue(body: String): String? {
        val text = body.trim()
        if (!text.startsWith("{")) return text.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
        return runCatching { jsonMapper.readTree(text).text("access_token") }.getOrNull()
    }

    /** Tokenets udløb fra JWT'ens `exp`, ellers 24 timer fra nu. */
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

    private fun unreadable() = GarminUnavailableException("Garmin Connect svarede med noget, der ikke kunne læses")

    // ---------- Garmins JSON → GarminActivity ----------

    /** En aktivitet i aktivitetslisten (activitylist-service): felterne står direkte på objektet. */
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
     * En enkelt aktivitet (activity-service): typen i `activityTypeDTO`, tallene i `summaryDTO` og intervallerne i
     * `splitSummaries`. Mangler et af objekterne, læses felterne fra selve aktiviteten som i listen.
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
            // Garmin gemmer RPE som 10–100 (1–10 gange 10).
            effort = number("directWorkoutRpe")?.let { whole(it / 10) },
            feel = whole(number("directWorkoutFeel")),
            compliance = whole(number("directWorkoutComplianceScore")),
            ltHr = whole(number("lactateThresholdBpm")),
            ltPace = pace(number("lactateThresholdSpeed")),
            intervals = intervals(node.path("splitSummaries")),
        )
    }

    /** Garmins split-opsummeringer af typen INTERVAL_*; andre opsummeringer (f.eks. løb/gang-detektion) er ikke intervaller. */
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

    /** Løb og Garmins undertyper af løb: typeKey "running", "…_running" eller "…_run", eller løb som overordnet type (1). */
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

    /** Sekunder pr. km ud fra meter pr. sekund. */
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
