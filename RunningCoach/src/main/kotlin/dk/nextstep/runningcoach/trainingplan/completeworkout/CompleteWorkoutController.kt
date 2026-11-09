package dk.nextstep.runningcoach.trainingplan.completeworkout

import dk.nextstep.runningcoach.athleteprofile.managerunningprofile.AthleteNotFoundException
import dk.nextstep.runningcoach.usermanagement.Athletes
import java.math.BigDecimal
import java.security.Principal
import java.time.Clock
import java.time.LocalDate
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Body for CMD-04: Duration in seconds, Distance in km, and the optional Effort (RPE 1–10) and Feel (AGG-04 "Completed activity"). */
data class CompletedActivityDetails(val duration: Long? = null, val distance: BigDecimal? = null, val effort: Int? = null, val feel: Int? = null)

/** Body for CMD-03: the Garmin activity the athlete has chosen in the Garmin list. */
data class CompleteWithGarminActivity(val garminActivityId: Long? = null)

/** The commands in Feature-004 address the workout's ID (B1, B2). All answer 204 No Content. */
@RestController
@RequestMapping("/api/training-plans/{trainingPlan}/workouts/{workout}")
class CompleteWorkoutController(
    private val service: CompleteWorkoutService,
    private val athletes: Athletes,
    private val clock: Clock,
) {

    /** CMD-01 "Mark workout completed" → EVT-02 "Workout completed". */
    @PostMapping("/mark-workout-completed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun markWorkoutCompleted(@PathVariable trainingPlan: String, @PathVariable workout: String) {
        service.markWorkoutCompleted(trainingPlan, workout)
    }

    /**
     * CMD-03 "Complete with Garmin activity" → EXT-01 "Garmin Connect" → AGG-03 → EVT-04 "Workout completed with Garmin
     * activity". `date` is today's date for the athlete (the web app sends it, also with ?date=YYYY-MM-DD); without `date`
     * the server's date is used.
     */
    @PostMapping("/complete-with-garmin-activity")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun completeWithGarminActivity(
        principal: Principal,
        @PathVariable trainingPlan: String,
        @PathVariable workout: String,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) date: LocalDate?,
        @RequestBody body: CompleteWithGarminActivity,
    ) {
        val athlete = athletes.find(principal.name) ?: throw AthleteNotFoundException(principal.name)
        val garminActivityId = body.garminActivityId ?: throw InvalidGarminActivityException("Choose a Garmin activity.")
        service.completeWithGarminActivity(athlete, trainingPlan, workout, garminActivityId, date ?: LocalDate.now(clock))
    }

    /** CMD-02 "Undo workout completion" → EVT-03 "Workout completion undone". */
    @PostMapping("/undo-workout-completion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun undoWorkoutCompletion(@PathVariable trainingPlan: String, @PathVariable workout: String) {
        service.undoWorkoutCompletion(trainingPlan, workout)
    }

    /** CMD-04 "Set completed activity details" → EVT-05 "Workout completed manually". */
    @PostMapping("/set-completed-activity-details")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun setCompletedActivityDetails(
        @PathVariable trainingPlan: String,
        @PathVariable workout: String,
        @RequestBody details: CompletedActivityDetails,
    ) {
        val duration = details.duration ?: throw InvalidCompletedActivityException("Duration is missing")
        val distance = details.distance ?: throw InvalidCompletedActivityException("Distance is missing")
        service.setCompletedActivityDetails(trainingPlan, workout, CompletedActivity(duration, distance, details.effort, details.feel))
    }
}

/**
 * Errors from Feature-004's commands and views as Problem Details. CMD-03's rejections have the reason in English in
 * `detail`; "Connect Garmin again" also has `code` = `CONNECT_GARMIN_AGAIN`, so the web app can show the way to Athlete
 * Settings (Feature-008).
 */
@RestControllerAdvice
class CompleteWorkoutExceptionHandler {

    @ExceptionHandler(TrainingPlanNotFoundException::class, WorkoutNotFoundException::class)
    fun notFound(e: RuntimeException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message)

    @ExceptionHandler(
        WorkoutNotCompletedException::class,
        CompletedActivityAlreadySetException::class,
        WorkoutAlreadyCompletedException::class,
        GarminActivityAlreadyChosenException::class,
    )
    fun conflict(e: RuntimeException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message)

    @ExceptionHandler(ConnectGarminAgainException::class)
    fun connectGarminAgain(e: ConnectGarminAgainException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message).apply { setProperty("code", "CONNECT_GARMIN_AGAIN") }

    @ExceptionHandler(GarminConnectUnavailableException::class)
    fun unavailable(e: GarminConnectUnavailableException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.message)

    @ExceptionHandler(InvalidCompletedActivityException::class, InvalidGarminActivityException::class)
    fun badRequest(e: RuntimeException): ProblemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
}
