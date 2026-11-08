package dk.nextstep.runningcoach

import java.time.Clock
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean

@SpringBootApplication
class RunningCoachApplication {

    /** Serverens ur, f.eks. til atletens alder (Feature-001: alderen beregnes altid fra Birthdate). */
    @Bean
    fun clock(): Clock = Clock.systemDefaultZone()
}

fun main(args: Array<String>) {
    runApplication<RunningCoachApplication>(*args)
}
