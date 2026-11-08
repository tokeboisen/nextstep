package dk.nextstep.runningcoach.eventstore

import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Answers 409 Conflict when a Command loses the race to write to a stream. */
@RestControllerAdvice
class ConcurrencyConflictHandler {

    @ExceptionHandler(WrongExpectedVersionException::class)
    fun conflict(e: WrongExpectedVersionException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message)
}
