package dk.nextstep.runningcoach.athleteprofile.createathlete

import dk.nextstep.runningcoach.eventstore.EventStore
import dk.nextstep.runningcoach.eventstore.EventsAppended
import dk.nextstep.runningcoach.eventstore.NewEvent
import dk.nextstep.runningcoach.eventstore.WrongExpectedVersionException
import dk.nextstep.runningcoach.platform.Apps
import dk.nextstep.runningcoach.usermanagement.AthleteCreated
import dk.nextstep.runningcoach.usermanagement.UserCreated
import dk.nextstep.runningcoach.usermanagement.Users
import java.time.LocalDate
import org.springframework.context.annotation.Profile
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper

// Bounded context Athlete Profile, use case "Create athlete": ProducktOwner/contexts/athlete-profile/features/Feature-014-create-athlete.md

/**
 * SVC-01 "Create athlete": reacts to the stimulus EVT-01 "User created" (Feature-001 EVT-02) – in the same process or as a
 * copy from the event river – and performs CMD-01 "Create athlete" → AGG-01 Athlete → EVT-02 "Athlete created". An athlete
 * is not a user but has one: the athlete gets the user's username, name, gender and birthdate, never the password.
 */
@Service
@Profile(Apps.ATHLETE)
class CreateAthleteService(
    private val eventStore: EventStore,
    private val jsonMapper: JsonMapper,
) {

    @EventListener
    fun onEventsAppended(appended: EventsAppended) {
        if (appended.category != "user") return
        appended.events.filter { it.type == UserCreated.TYPE }.forEach { event ->
            val user = jsonMapper.readTree(event.data)
            createAthlete(
                AthleteCreated(
                    username = user.path("username").asString(),
                    name = user.path("name").asString(),
                    gender = user.path("gender").asString(),
                    birthdate = LocalDate.parse(user.path("birthdate").asString()),
                    healthDataConsent = user.path("healthDataConsent").asBoolean(false),
                ),
            )
        }
    }

    /** CMD-01 "Create athlete": EVT-02 as the first event in the athlete's stream; an athlete that exists is kept as it is. */
    fun createAthlete(event: AthleteCreated) {
        val stream = Users.athleteStream(event.username)
        if (eventStore.readStream(stream).isNotEmpty()) return
        try {
            eventStore.append(stream, 0L, listOf(NewEvent(AthleteCreated.TYPE, event)))
        } catch (e: WrongExpectedVersionException) {
            // The same User created arrived twice at the same time; the athlete has been created.
        }
    }
}
