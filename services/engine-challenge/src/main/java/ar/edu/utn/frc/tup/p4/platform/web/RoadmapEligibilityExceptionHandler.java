package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps Roadmap eligibility refusals to HTTP problem details. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RoadmapEligibilityExceptionHandler {
    /** Shared RFC 9457 response factory. */
    private final ProblemDetailsFactory problems;

    /** Creates the eligibility error translator.
     * @param factory shared problem response factory
     */
    public RoadmapEligibilityExceptionHandler(ProblemDetailsFactory factory) {
        problems = factory;
    }

    /** Returns the raw rejection code without restricting its vocabulary.
     * @param exception Roadmap eligibility refusal
     * @param request original client request
     * @return forbidden problem with a reason when supplied
     */
    @ExceptionHandler(StudentNotEligibleException.class)
    public ResponseEntity<ProblemDetail> handleStudentNotEligible(
            StudentNotEligibleException exception, HttpServletRequest request) {
        ProblemDetail problem = problems.create(exception.getStatus(), "student-not-eligible",
                "Student not eligible", "The student is not eligible to start this challenge.", request,
                EngineErrorCode.ENGINE_STUDENT_NOT_ELIGIBLE,
                GlobalExceptionHandler.optional("reason", exception.getReason()));
        String reason = exception.getReason();
        if (reason != null && !reason.isBlank()) {
            problem.setProperty("reason", reason);
        }
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
