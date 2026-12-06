package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

import lombok.NoArgsConstructor;

import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
/**
 * Replaces the default {@code /error} page for the failures that never reach a handler: a
 * servlet-container error, a rejected request, a filter that sends an error status. It answers
 * with the same common body as the global advice, built from the error attributes of the
 * servlet container, and never shows the exception that caused it.
 */
@RestController
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ErrorApiController implements ErrorController {

    /**
     * Answers the error dispatch of any HTTP method.
     * @param request the error dispatch, which carries the original status and URI
     * @return the problem+json response with the status of the original failure
     */
    @RequestMapping("/error")
    public ResponseEntity<ErrorApi> error(HttpServletRequest request) {
        Object attribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = attribute instanceof Integer value && HttpStatus.resolve(value) != null
                ? value : HttpStatus.INTERNAL_SERVER_ERROR.value();
        ResponseEntity<ErrorApi> problem = GenericErrors.forStatus(HttpStatus.valueOf(status), HttpHeaders.EMPTY);
        if (problem.getBody() != null && request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri) {
            problem.getBody().setInstance(uri);
        }
        return problem;
    }
}
