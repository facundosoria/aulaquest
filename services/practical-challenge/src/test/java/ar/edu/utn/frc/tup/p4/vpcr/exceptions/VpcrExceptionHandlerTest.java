package ar.edu.utn.frc.tup.p4.vpcr.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewChallengeController;
import ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewContentStudentController;
import ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewSubmissionController;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeValidationProblem;

import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VpcrExceptionHandlerTest {

    private final VpcrExceptionHandler handler = new VpcrExceptionHandler();

    @Test
    void mapsVpcrValidationToBadRequestAndStableCode() {
        ResponseEntity<ErrorApi> response = handler.invalidVpcrRequest(
                new VpcrValidationException("Review submission is invalid"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_REVIEW_SUBMISSION_INVALID");
        assertThat(response.getBody().getDetail()).isEqualTo("Review submission is invalid");
    }

    @Test
    void mapsVpcrAuthoringProblemsWithoutConcatenatingThem() {
        ResponseEntity<ErrorApi> response = handler.invalidVpcrRequest(new VpcrValidationException(
                PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID, "Review challenge is invalid",
                List.of(
                        new ReviewChallengeValidationProblem(2, "files[2].path", "must be safe"),
                        new ReviewChallengeValidationProblem(null, "statement", "is required"))));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getErrors()).hasSize(2);
        assertThat(response.getBody().getErrors())
                .anySatisfy(error -> {
                    assertThat(error.getIndex()).isEqualTo(2);
                    assertThat(error.getField()).isEqualTo("files[2].path");
                    assertThat(error.getMessage()).isEqualTo("must be safe");
                })
                .anySatisfy(error -> {
                    assertThat(error.getIndex()).isNull();
                    assertThat(error.getField()).isEqualTo("statement");
                    assertThat(error.getMessage()).isEqualTo("is required");
                });
    }

    @Test
    void mapsMissingVpcrContentVersionToNotFound() {
        ResponseEntity<ErrorApi> response = handler.invalidVpcrRequest(new VpcrValidationException(
                PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                "Review challenge content version not found"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND");
    }

    @Test
    void mapsVpcrStaleDraftConflictToConflict() {
        ResponseEntity<ErrorApi> response = handler.invalidVpcrRequest(new VpcrValidationException(
                PracticalErrorCode.CONFLICT, "The VPCR draft was modified after it was read"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("CONFLICT");
        assertThat(response.getBody().getDetail())
                .isEqualTo("The VPCR draft was modified after it was read");
    }

    @Test
    void mapsOptimisticLockingToVpcrConflict() {
        ResponseEntity<ErrorApi> response = handler.optimisticLockConflict();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/duplicate-resource");
        assertThat(response.getBody().getCode()).isEqualTo("CONFLICT");
        assertThat(response.getBody().getDetail())
                .isEqualTo("The resource was changed concurrently; reload before retrying");
    }

    @Test
    void onlyTheVpcrAdviceMapsOptimisticLocking() {
        assertThat(Arrays.stream(PracticalChallengeExceptionHandler.class.getDeclaredMethods())
                .noneMatch(VpcrExceptionHandlerTest::handlesOptimisticLocking)).isTrue();
        assertThat(Arrays.stream(VpcrExceptionHandler.class.getDeclaredMethods())
                .anyMatch(VpcrExceptionHandlerTest::handlesOptimisticLocking)).isTrue();
    }

    @Test
    void vpcrAdviceOnlyTargetsTheReviewControllers() {
        RestControllerAdvice advice = VpcrExceptionHandler.class.getAnnotation(RestControllerAdvice.class);
        Order order = VpcrExceptionHandler.class.getAnnotation(Order.class);

        assertThat(advice).isNotNull();
        assertThat(advice.assignableTypes()).containsExactlyInAnyOrder(
                ReviewChallengeController.class, ReviewContentStudentController.class,
                ReviewSubmissionController.class);
        assertThat(order).isNotNull();
        assertThat(order.value()).isEqualTo(GlobalExceptionHandler.SCOPED_ADVICE_ORDER);
    }

    private static boolean handlesOptimisticLocking(java.lang.reflect.Method method) {
        ExceptionHandler annotation = method.getAnnotation(ExceptionHandler.class);
        return annotation != null
                && Arrays.asList(annotation.value()).contains(OptimisticLockingFailureException.class);
    }
}
