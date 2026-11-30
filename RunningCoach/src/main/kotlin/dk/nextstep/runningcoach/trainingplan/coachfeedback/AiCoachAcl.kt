package dk.nextstep.runningcoach.trainingplan.coachfeedback

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteZonesCalculated
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.PlannedStepRef
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.TrainingPlan
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.Workout
import dk.nextstep.runningcoach.trainingplan.calculatetrainingplan.WorkoutType
import dk.nextstep.runningcoach.trainingplan.completeworkout.CompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.FileCompletedActivity
import dk.nextstep.runningcoach.trainingplan.completeworkout.GarminCompletedActivity
import dk.nextstep.runningcoach.trainingplan.viewathletestatistics.TrainingLoad
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

// Bounded context Coaching, use case "Coach feedback on completed workout":
// ProducktOwner/contexts/coaching/features/Feature-012-coach-feedback-on-completed-workout.md
// The rules are TrainingParadigme/Feedback-rules.md, section 7 (F-70 – F-79) and section 8 (the schemas).

/** An earlier workout of the same type, for the context (F-66); `W-1` is the latest. */
data class HistoryWorkout(
    val date: LocalDate,
    val type: WorkoutType,
    val definition: String?,
    val durationSec: Long?,
    val distanceM: Int?,
    val avgPaceSecPerKm: Int?,
    val avgHr: Int?,
    val effort: Int?,
)

/** Everything the coach may know about one completed workout; the ACL decides what of it reaches the AI. */
data class CoachContext(
    val workout: Workout,
    val steps: List<PlannedStepRef>,
    val plan: TrainingPlan,
    val date: LocalDate,
    val birthdate: LocalDate?,
    val zones: AthleteZonesCalculated?,
    val file: FileCompletedActivity?,
    val garmin: GarminCompletedActivity?,
    val entered: CompletedActivity?,
    val assessment: WorkoutAssessed,
    val history: List<HistoryWorkout>,
    val previousHeadlines: List<String>,
    val load: TrainingLoad?,
)

/**
 * The anti-corruption layer between Coach and the AI (Feedback-rules.md, section 7). Out: only the whitelisted fields,
 * without personal data, GPS or free text, with local references and fixed units (F-70 – F-75). In: the answer must follow
 * the feedback schema and is checked before it is used (F-76 – F-79); an answer that fails gives [AiFeedbackException].
 */
class AiCoachAcl(private val jsonMapper: JsonMapper) {

    /** The input to the AI (F-66, F-70 – F-74). */
    fun input(context: CoachContext): ObjectNode = jsonMapper.createObjectNode().apply {
        val c = context
        set("athlete", obj {
            c.birthdate?.let { put("ageGroup", ageGroup(Period.between(it, c.date).years)) }
            c.zones?.let { z ->
                put("ltHr", z.ltHr); put("ltPaceSecPerKm", z.ltPace); put("maxHr", z.maxHr)
                set("zones", arr(z.zones.map { zone ->
                    obj {
                        put("zone", zone.zone.name)
                        zone.hr?.from?.let { put("hrFrom", it) }; zone.hr?.to?.let { put("hrTo", it) }
                        zone.pace?.fastest?.let { put("paceFastestSecPerKm", it) }; zone.pace?.slowest?.let { put("paceSlowestSecPerKm", it) }
                    }
                }))
            }
        })
        set("plan", obj {
            val week = c.plan.weeks.firstOrNull { it.number == c.workout.week }
            week?.let { w ->
                c.plan.blocks.firstOrNull { it.number == w.block }?.let { put("block", it.name) }
                w.phase?.let { put("phase", it.name) }
                w.role?.let { put("weekRole", it.name) }
            }
            c.plan.primaryGoal?.let { g ->
                set("goal", obj {
                    put("distance", g.distance.name)
                    g.distanceInKm?.let { put("distanceKm", it) }
                    put("weeksToGoal", ChronoUnit.WEEKS.between(c.date, g.date))
                })
            }
            set("next7Days", arr(c.plan.workouts
                .filter { val d = c.plan.dateOf(it.week, it.day); d.isAfter(c.date) && !d.isAfter(c.date.plusDays(7)) }
                .sortedBy { c.plan.dateOf(it.week, it.day) }
                .map { w -> obj { put("inDays", ChronoUnit.DAYS.between(c.date, c.plan.dateOf(w.week, w.day))); put("type", w.type.name); w.definition?.let { put("definition", it.removeSuffix(".md")) } } }))
        })
        set("planned", obj {
            put("ref", "W0")
            put("type", c.workout.type.name)
            c.workout.definition?.let { put("definition", it.removeSuffix(".md")) }
            c.workout.variant?.let { put("variant", it) }
            put("purpose", c.workout.purpose)
            c.workout.totalTime?.let { put("totalTimeSec", it * 60) }
            c.workout.distance?.let { put("distanceM", it.multiply(BigDecimal(1000)).toInt()) }
            set("steps", arr(c.steps.map { s ->
                obj {
                    put("ref", s.ref); put("kind", s.kind.name)
                    s.durationSec?.let { put("durationSec", it) }; s.distanceM?.let { put("distanceM", it) }
                    s.pace?.let { put("paceFromSecPerKm", it.first); put("paceToSecPerKm", it.last) }
                    s.hrLow?.let { put("hrFrom", it) }; s.hrHigh?.let { put("hrTo", it) }
                }
            }))
        })
        set("performed", performed(c))
        set("measurements", arr(c.assessment.measurements.map { m -> obj { put("key", m.key); put("value", m.value) } }))
        set("findings", arr(c.assessment.findings.map { f ->
            obj { put("rule", f.rule); put("criterion", f.criterion); f.planned?.let { put("planned", it) }; f.actual?.let { put("actual", it) }; put("assessment", f.assessment.name); put("text", f.text) }
        }))
        put("proposedVerdict", c.assessment.verdict.name)
        set("notAssessed", arr(c.assessment.notAssessed.map { jsonMapper.nodeFactory.textNode(it) }))
        set("history", arr(c.history.take(HISTORY).mapIndexed { i, h ->
            obj {
                put("ref", "W-${i + 1}"); put("daysAgo", ChronoUnit.DAYS.between(h.date, c.date)); put("type", h.type.name)
                h.definition?.let { put("definition", it.removeSuffix(".md")) }
                h.durationSec?.let { put("durationSec", it) }; h.distanceM?.let { put("distanceM", it) }
                h.avgPaceSecPerKm?.let { put("paceSecPerKm", it) }; h.avgHr?.let { put("avgHr", it) }; h.effort?.let { put("effort", it) }
            }
        }))
        set("previousFeedback", arr(c.previousHeadlines.take(2).map { jsonMapper.nodeFactory.textNode(it) }))
        c.load?.let { l -> set("load", obj { put("last7Days", l.last7Days); put("avgPer7DaysOf28", l.average28Days); put("overloadWarning", l.warning) }) }
        put("recoveryWindowHours", 48)
    }

    private fun performed(c: CoachContext): ObjectNode = obj {
        put("dataBasis", c.assessment.dataBasis.name)
        val f = c.file
        val g = c.garmin
        val e = c.entered
        set("summary", obj {
            when {
                f != null -> {
                    put("durationSec", f.duration); f.movingTime?.let { put("movingTimeSec", it) }
                    put("distanceM", f.distance.multiply(BigDecimal(1000)).toInt())
                    f.averagePace?.let { put("paceSecPerKm", it) }; f.averageHr?.let { put("avgHr", it) }; f.maxHr?.let { put("maxHr", it) }
                    f.cadence?.let { put("cadenceSpm", it) }; f.elevationGain?.let { put("elevationGainM", it) }
                    f.aerobicEffect?.let { put("aerobicEffect", it) }; f.anaerobicEffect?.let { put("anaerobicEffect", it) }
                    f.effort?.let { put("effort", it) }; f.feel?.let { put("feel", it) }
                }
                g != null -> {
                    g.duration?.let { put("durationSec", it) }; g.movingTime?.let { put("movingTimeSec", it) }
                    g.distance?.let { put("distanceM", it.multiply(BigDecimal(1000)).toInt()) }
                    g.averagePace?.let { put("paceSecPerKm", it) }; g.averageHr?.let { put("avgHr", it) }; g.maxHr?.let { put("maxHr", it) }
                    g.cadence?.let { put("cadenceSpm", it) }; g.aerobicEffect?.let { put("aerobicEffect", it) }; g.anaerobicEffect?.let { put("anaerobicEffect", it) }
                    g.effort?.let { put("effort", it) }; g.feel?.let { put("feel", it) }
                }
                e != null -> {
                    put("durationSec", e.duration); put("distanceM", e.distance.multiply(BigDecimal(1000)).toInt())
                    e.effort?.let { put("effort", it) }; e.feel?.let { put("feel", it) }
                }
            }
        })
        f?.let { file ->
            set("periods", arr(file.periods.take(MAX_PERIODS).mapIndexed { i, p ->
                obj {
                    put("ref", PeriodAssessor.periodRef(i)); p.plannedStep?.let { put("stepRef", it) }; p.kind?.let { put("kind", it.name) }
                    put("durationSec", p.duration); put("distanceM", p.distance)
                    p.averagePace?.let { put("paceSecPerKm", it) }; p.averageHr?.let { put("avgHr", it) }; p.maxHr?.let { put("maxHr", it) }
                    p.cadence?.let { put("cadenceSpm", it) }; p.strideLength?.let { put("strideLengthM", it) }
                    p.groundContactTime?.let { put("groundContactMs", it) }; p.groundContactBalance?.let { put("groundContactBalancePct", it) }
                    p.verticalOscillation?.let { put("verticalOscillationCm", it) }; p.verticalRatio?.let { put("verticalRatioPct", it) }
                    p.elevationGain?.let { put("elevationGainM", it) }; p.elevationLoss?.let { put("elevationLossM", it) }
                }
            }))
        }
        g?.intervals?.takeIf { f == null && it.isNotEmpty() }?.let { intervals ->
            set("intervals", arr(intervals.map { i ->
                obj {
                    put("kind", i.kind.name); i.count?.let { put("count", it) }; i.duration?.let { put("durationSec", it) }
                    i.distance?.let { put("distanceM", it.multiply(BigDecimal(1000)).toInt()) }
                    i.averagePace?.let { put("paceSecPerKm", it) }; i.averageHr?.let { put("avgHr", it) }; i.maxHr?.let { put("maxHr", it) }
                }
            }))
        }
    }

    /**
     * Reads and checks the AI's [answer] against the [input] it was given (F-76 – F-79) and returns the feedback.
     * Throws [AiFeedbackException] with "the AI answer was not valid" when it fails.
     */
    fun read(answer: String, input: ObjectNode, context: CoachContext): CoachText {
        val node = try {
            jsonMapper.readTree(answer)
        } catch (e: RuntimeException) {
            invalid("not JSON")
        }
        if (!node.isObject) invalid("not an object")
        val overall = node.path("overall")
        val verdict = enumOf<Verdict>(overall.path("verdict")) ?: invalid("verdict")
        val proposed = context.assessment.verdict
        val reason = text(overall.path("verdictReason"), 300, optional = true)
        if (verdict != proposed && reason.isNullOrBlank()) invalid("a changed verdict without a reason")
        val headline = text(overall.path("headline"), 80) ?: invalid("headline")
        val summary = text(overall.path("summary"), 600) ?: invalid("summary")
        val wentWell = list(node.path("wentWell"))
        val adjust = list(node.path("adjust"))

        val stepRefs = context.steps.map { it.ref }.toSet()
        val periodRefs = context.file?.periods?.indices?.map { PeriodAssessor.periodRef(it) }?.toSet().orEmpty()
        val q = node.path("quality")
        val quality = if (q.isNull || q.isMissingNode) null else {
            if (context.workout.type !in QUALITY) invalid("a quality section on a ${context.workout.type} workout")
            FeedbackQuality(
                stimulusAchieved = enumOf<StimulusAchieved>(q.path("stimulusAchieved")) ?: invalid("stimulusAchieved"),
                pacing = enumOf<Pacing>(q.path("pacing")) ?: invalid("pacing"),
                repetitions = q.path("repetitions").values().map { r ->
                    val stepRef = r.path("stepRef").asString()
                    if (stepRef !in stepRefs) invalid("unknown step $stepRef")
                    val periodRef = r.path("periodRef").takeUnless { it.isNull || it.isMissingNode }?.asString()
                    if (periodRef != null && periodRef !in periodRefs) invalid("unknown period $periodRef")
                    FeedbackRepetition(stepRef, periodRef, enumOf<RepetitionAssessment>(r.path("assessment")) ?: invalid("repetition assessment"), text(r.path("comment"), 200, optional = true))
                },
                recoveries = enumOf<RecoveryAssessment>(q.path("recoveries").path("assessment")) ?: invalid("recoveries"),
                recoveriesComment = text(q.path("recoveries").path("comment"), 200, optional = true),
                comment = text(q.path("comment"), 300, optional = true),
            )
        }
        val rf = node.path("runningForm")
        val runningForm = if (rf.isNull || rf.isMissingNode) null else FeedbackRunningForm(list(rf.path("observations")), text(rf.path("advice"), 200, optional = true))
        val rec = node.path("recovery")
        val recovery = FeedbackRecovery(enumOf<Readiness>(rec.path("readyForNextQuality")) ?: invalid("readiness"), text(rec.path("advice"), 300) ?: invalid("recovery advice"))
        val nextWorkouts = text(node.path("nextWorkouts"), 300) ?: invalid("nextWorkouts")
        val notAssessed = list(node.path("notAssessed"), max = 10)
        val known = knownKeys(input)
        val evidence = node.path("evidence").values().map { e ->
            val measurement = e.path("measurement").asString()
            if (measurement !in known) invalid("evidence for an unknown measurement $measurement")
            Evidence(text(e.path("claim"), 200) ?: invalid("evidence claim"), measurement)
        }

        // F-78 and F-79: numbers, LT and zones, and diagnoses in every text.
        val texts = listOfNotNull(headline, summary, reason, nextWorkouts, recovery.advice, quality?.comment, quality?.recoveriesComment, runningForm?.advice) +
            wentWell + adjust + runningForm?.observations.orEmpty() + quality?.repetitions?.mapNotNull { it.comment }.orEmpty()
        val numbers = numbersIn(input)
        texts.forEach { t ->
            if (LT_CHANGE.containsMatchIn(t)) invalid("a change of LT or zones")
            if (DIAGNOSIS.containsMatchIn(t)) invalid("a diagnosis")
            numbersInText(t).forEach { n -> if (!known(n, numbers)) invalid("the number $n is not in the input") }
        }
        return CoachText(verdict, reason, headline, summary, wentWell, adjust, quality, runningForm, recovery, nextWorkouts, notAssessed, evidence)
    }

    /** The feedback schema the AI must answer by (section 8, strict). */
    fun schema(): Map<String, Any?> {
        fun str() = mapOf("type" to "string")
        fun nullableStr() = mapOf("type" to listOf("string", "null"))
        fun enumOf(values: List<String>) = mapOf("type" to "string", "enum" to values)
        fun strList() = mapOf("type" to "array", "items" to str())
        fun objOf(props: Map<String, Any?>, nullable: Boolean = false) = mapOf(
            "type" to if (nullable) listOf("object", "null") else "object",
            "properties" to props,
            "required" to props.keys.toList(),
            "additionalProperties" to false,
        )
        return objOf(
            mapOf(
                "schemaVersion" to mapOf("type" to "integer"),
                "overall" to objOf(mapOf("verdict" to enumOf(Verdict.entries.map { it.name }), "verdictReason" to nullableStr(), "headline" to str(), "summary" to str())),
                "wentWell" to strList(),
                "adjust" to strList(),
                "quality" to objOf(
                    mapOf(
                        "stimulusAchieved" to enumOf(StimulusAchieved.entries.map { it.name }),
                        "pacing" to enumOf(Pacing.entries.map { it.name }),
                        "repetitions" to mapOf("type" to "array", "items" to objOf(mapOf(
                            "stepRef" to str(), "periodRef" to nullableStr(),
                            "assessment" to enumOf(RepetitionAssessment.entries.map { it.name }), "comment" to nullableStr(),
                        ))),
                        "recoveries" to objOf(mapOf("assessment" to enumOf(RecoveryAssessment.entries.map { it.name }), "comment" to nullableStr())),
                        "comment" to nullableStr(),
                    ),
                    nullable = true,
                ),
                "runningForm" to objOf(mapOf("observations" to strList(), "advice" to nullableStr()), nullable = true),
                "recovery" to objOf(mapOf("readyForNextQuality" to enumOf(Readiness.entries.map { it.name }), "advice" to str())),
                "nextWorkouts" to str(),
                "notAssessed" to strList(),
                "evidence" to mapOf("type" to "array", "items" to objOf(mapOf("claim" to str(), "measurement" to str()))),
            ),
        )
    }

    private fun knownKeys(input: ObjectNode): Set<String> = buildSet {
        input.path("measurements").values().forEach { add(it.path("key").asString()) }
        input.path("performed").path("summary").propertyNames().forEach { add("summary.$it") }
        input.path("performed").path("periods").values().forEach { p -> p.propertyNames().forEach { add("${p.path("ref").asString()}.$it") } }
    }

    private fun numbersIn(node: JsonNode): List<Double> = buildList {
        fun walk(n: JsonNode) {
            when {
                n.isNumber -> add(n.asDouble())
                n.isString -> numbersInText(n.asString()).forEach { add(it) }
                n.isContainer -> n.values().forEach(::walk)
            }
        }
        walk(node)
    }

    private fun known(n: Double, numbers: List<Double>): Boolean =
        n <= SMALL_NUMBERS || numbers.any { abs(it - n) <= 1.0 || (it != 0.0 && abs(it - n) / abs(it) <= 0.01) }

    /** The numbers in a text; "4:22" is read as seconds (262), so paces and times compare with the input's seconds. */
    private fun numbersInText(text: String): List<Double> {
        val times = TIME.findAll(text).toList()
        val withoutTimes = TIME.replace(text, " ")
        return times.map { it.groupValues[1].toDouble() * 60 + it.groupValues[2].toDouble() } +
            NUMBER.findAll(withoutTimes).mapNotNull { it.value.replace(',', '.').toDoubleOrNull() }.map(::abs)
    }

    private fun text(node: JsonNode, max: Int, optional: Boolean = false): String? {
        if (node.isNull || node.isMissingNode) return if (optional) null else null
        if (!node.isString) invalid("a text that is not a string")
        val clean = clean(node.asString())
        if (clean.length > max) invalid("a text longer than $max characters")
        return clean.ifBlank { null }
    }

    private fun list(node: JsonNode, max: Int = 3): List<String> {
        if (node.isNull || node.isMissingNode) return emptyList()
        if (!node.isArray) invalid("a list that is not an array")
        if (node.size() > max) invalid("more than $max points")
        return node.values().mapNotNull { text(it, 200) }
    }

    /** F-79: markup, links and control characters are removed. */
    private fun clean(text: String): String =
        text.replace(MARKUP, "").replace(LINK, "").replace(CONTROL, " ").replace(Regex("""[*_`#]{1,3}"""), "").replace(Regex("""\s{2,}"""), " ").trim()

    private inline fun <reified E : Enum<E>> enumOf(node: JsonNode): E? =
        node.takeIf { it.isString }?.asString()?.let { v -> enumValues<E>().firstOrNull { it.name == v } }

    private fun obj(build: ObjectNode.() -> Unit): ObjectNode = jsonMapper.createObjectNode().apply(build)

    private fun arr(items: List<JsonNode>) = jsonMapper.createArrayNode().apply { items.forEach { add(it) } }

    private fun invalid(why: String): Nothing = throw AiFeedbackException("the AI answer was not valid").also { lastInvalidReason = why }

    companion object {
        const val ACL_VERSION = "ai-acl 1"
        const val SCHEMA_VERSION = 1

        /** FP-42 – FP-45. */
        private const val AGE_GROUP = 5
        private const val MAX_PERIODS = 60
        private const val HISTORY = 4

        /** Counts and ordinals up to 10 may be written freely ("the first 2 repetitions"). */
        private const val SMALL_NUMBERS = 10.0

        private val QUALITY = setOf(WorkoutType.SPEED, WorkoutType.THRESHOLD, WorkoutType.TEMPO)
        private val TIME = Regex("""(\d{1,2}):(\d{2})""")
        private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")
        private val MARKUP = Regex("""<[^>]{0,200}>""")
        private val LINK = Regex("""(?i)\b(?:https?://|www\.)\S+""")
        private val CONTROL = Regex("""[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]""")
        private val LT_CHANGE = Regex("""(?i)\b(?:new|update|updated|change|changed|raise|lower|adjust|set)\s+(?:your\s+)?(?:lt\b|lt\s*(?:hr|pace)|lactate threshold|zones?\b|heart rate zones)""")
        private val DIAGNOSIS = Regex(
            """(?i)\b(?:diagnos\w*|tendinitis|tendonitis|tendinopathy|fracture\w*|plantar fasciitis|shin splints|sprain\w*|inflammation|runner'?s knee|it ?band syndrome|itbs|bursitis|injured)\b""",
        )

        /** The latest reason an answer was invalid, for the log only; never shown. */
        @Volatile
        var lastInvalidReason: String? = null

        fun ageGroup(age: Int): String {
            val from = age / AGE_GROUP * AGE_GROUP
            return "$from-${from + AGE_GROUP - 1}"
        }
    }
}
