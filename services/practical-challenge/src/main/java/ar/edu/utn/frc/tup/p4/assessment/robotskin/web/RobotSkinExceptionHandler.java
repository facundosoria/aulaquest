package ar.edu.utn.frc.tup.p4.assessment.robotskin.web;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinNotOwnedException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.UnknownRobotSkinException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Error answers of the robot-skin bridge, as problem+json with stable codes. */
@RestControllerAdvice(assignableTypes = RobotSkinController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@Slf4j
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RobotSkinExceptionHandler {

    /**
     * Maps a skin that is not owned to 403 with its stable code.
     * @param exception the business refusal
     * @return the problem response
     */
    @ExceptionHandler(RobotSkinNotOwnedException.class)
    ResponseEntity<ErrorApi> notOwned(RobotSkinNotOwnedException exception) {
        return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.ROBOT_SKIN_NOT_OWNED,
                exception.getMessage());
    }

    /**
     * Maps an unknown skin identifier to 400.
     * @param exception the validation failure
     * @return the problem response
     */
    @ExceptionHandler(UnknownRobotSkinException.class)
    ResponseEntity<ErrorApi> unknown(UnknownRobotSkinException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.ROBOT_SKIN_UNKNOWN,
                exception.getMessage());
    }

    /**
     * Maps an unavailable Roadmap or Market to 503. Only the failure class is logged, never a token or
     * an identifier of the student.
     * @param exception the peer failure
     * @return the problem response
     */
    @ExceptionHandler(RobotSkinUnavailableException.class)
    ResponseEntity<ErrorApi> unavailable(RobotSkinUnavailableException exception) {
        log.warn("Robot skins unavailable: {} ({})", exception.getMessage(),
                exception.getCause() == null ? "no cause" : exception.getCause().getClass().getSimpleName());
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.ROBOT_SKIN_UNAVAILABLE,
                "The robot skins are temporarily unavailable");
    }
}
