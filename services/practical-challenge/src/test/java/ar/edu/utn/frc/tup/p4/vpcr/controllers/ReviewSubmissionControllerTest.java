package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewSubmissionOutcome;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewSubmissionService;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewSubmissionControllerTest {
    @Mock
    private ReviewSubmissionService service;
    @Mock
    private Authentication authentication;
    @InjectMocks
    private ReviewSubmissionController controller;

    @Test
    void newSubmissionReturnsCreated() {
        when(authentication.getName()).thenReturn("student-1");
        when(service.submitReview(any(), eq("student-1"))).thenReturn(new ReviewSubmissionOutcome(entity(), false));

        var response = controller.submit("att-1", request(), "key-1", authentication);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals("SUBMITTED", response.getBody().getStatus());
        verify(service).submitReview(any(), eq("student-1"));
    }

    @Test
    void replayReturnsOk() {
        when(authentication.getName()).thenReturn("student-1");
        when(service.submitReview(any(), eq("student-1"))).thenReturn(new ReviewSubmissionOutcome(entity(), true));

        var response = controller.submit("att-1", request(), null, authentication);

        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void responseContainsPersistedCommentsAndPositions() {
        when(authentication.getName()).thenReturn("student-1");
        when(service.submitReview(any(), eq("student-1"))).thenReturn(new ReviewSubmissionOutcome(entity(), false));

        var response = controller.submit("att-1", request(), null, authentication);

        assertEquals(1, response.getBody().getComments().size());
        assertEquals("src/Main.java", response.getBody().getComments().getFirst().filePath());
        assertEquals(0, response.getBody().getComments().getFirst().position());
    }

    @Test
    void newSubmissionReturnsTheAutomaticGrade() {
        when(authentication.getName()).thenReturn("student-1");
        when(service.submitReview(any(), eq("student-1")))
                .thenReturn(new ReviewSubmissionOutcome(entity(), false, grade()));

        var response = controller.submit("att-1", request(), null, authentication);

        assertEquals(new BigDecimal("50.00"), response.getBody().getGrade().getQuality());
        assertEquals("AUTOMATIC", response.getBody().getGrade().getSource());
    }

    @Test
    void getReturnsTheStoredGrade() {
        when(authentication.getName()).thenReturn("student-1");
        when(service.findByAttemptId("att-1", "student-1")).thenReturn(Optional.of(entity()));
        when(service.findGradeForStudent("att-1", "student-1")).thenReturn(Optional.of(grade()));

        var response = controller.get("att-1", authentication);

        assertEquals(new BigDecimal("50.00"), response.getBody().getGrade().getQuality());
    }

    @Test
    void teacherReadReturnsTheStoredGrade() {
        when(authentication.getName()).thenReturn("prof-1");
        when(service.findByAttemptIdForTeacher("att-1", "prof-1")).thenReturn(Optional.of(entity()));
        when(service.findGradeForTeacher("att-1", "prof-1")).thenReturn(Optional.of(grade()));

        var response = controller.review("att-1", authentication);

        assertEquals(new BigDecimal("50.00"), response.getBody().getGrade().getQuality());
    }

    @Test
    void getReturnsTheAuthenticatedStudentsSubmission() {
        when(authentication.getName()).thenReturn("student-1");
        when(service.findByAttemptId("att-1", "student-1")).thenReturn(Optional.of(entity()));

        var response = controller.get("att-1", authentication);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("SUBMITTED", response.getBody().getStatus());
        assertEquals("src/Main.java", response.getBody().getComments().getFirst().filePath());
        verify(service).findByAttemptId("att-1", "student-1");
    }

    @Test
    void nullSubmissionBodyReturnsStructuredValidationError() {
        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> controller.submit("att-1", null, null, authentication));

        assertEquals("PRACTICAL_REVIEW_SUBMISSION_INVALID", exception.getErrorCode().name());
        verifyNoInteractions(service);
    }

    private ReviewSubmissionRequest request() {
        return ReviewSubmissionRequest.builder().attemptId("att-1").summary("OK").decision("APPROVE")
                .comments(List.of(ReviewCommentInput.builder().filePath("src/Main.java").targetType("FILE")
                        .startLine(1).endLine(1).side("NEW").severity("SUGGESTION").body("Looks good").build()))
                .build();
    }

    private ReviewSubmissionGradeEntity grade() {
        return ReviewSubmissionGradeEntity.builder()
                .attemptId("att-1").revision(1).source(ReviewSubmissionGradeEntity.AUTOMATIC)
                .quality(new BigDecimal("50.00")).algorithmVersion("vpcr-auto-v1")
                .gradedAt(Instant.now()).build();
    }

    private ReviewSubmissionEntity entity() {
        return ReviewSubmissionEntity.builder()
                .id(UUID.randomUUID()).attemptId("att-1").summary("OK").decision("APPROVE")
                .status("SUBMITTED").submittedAt(Instant.now())
                .comments(List.of(ReviewCommentEntity.builder().position(0)
                        .filePath("src/Main.java").targetType("FILE").startLine(1).endLine(1)
                        .side("NEW").severity("SUGGESTION").body("Looks good").build()))
                .build();
    }
}
