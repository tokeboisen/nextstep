package dk.nextstep.runningcoach

import java.time.Clock
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean

@SpringBootApplication
class RunningCoachApplication {

    /** The server's clock, e.g. for the athlete's age (Feature-001: the age is always calculated from Birthdate). */
    @Bean
    fun clock(): Clock = Clock.systemDefaultZone()
}

fun main(args: Array<String>) {
    runApplication<RunningCoachApplication>(*args)
}
