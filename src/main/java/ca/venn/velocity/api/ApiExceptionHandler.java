package ca.venn.velocity.api;

import ca.venn.velocity.service.ConflictingLoadException;
import ca.venn.velocity.service.InvalidLoadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Tells the client whether to fix the request (4xx) or to send it again (503). */
@RestControllerAdvice
@Profile("api")
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail handleInvalidLoad(InvalidLoadException e) {
        log.warn("Invalid load rejected: {}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handleConflictingLoad(ConflictingLoadException e) {
        log.warn("Conflicting load rejected: {}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** Sending the same load again is safe, even if the failed attempt was saved. */
    @ExceptionHandler({TransactionException.class, TransientDataAccessException.class,
            DataAccessResourceFailureException.class})
    ProblemDetail handleUnavailableDatabase(Exception e) {
        log.error("Database is unavailable", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The load could not be processed now. Send the same request again.");
    }
}
