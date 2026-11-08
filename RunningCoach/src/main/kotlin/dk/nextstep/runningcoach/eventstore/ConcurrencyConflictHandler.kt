package dk.nextstep.runningcoach.eventstore

import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Svarer 409 Conflict, når en Command taber kapløbet om at skrive til en stream. */
@RestControllerAdvice
class ConcurrencyConflictHandler {

    @ExceptionHandler(WrongExpectedVersionException::class)
    fun conflict(e: WrongExpectedVersionException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message)
}
