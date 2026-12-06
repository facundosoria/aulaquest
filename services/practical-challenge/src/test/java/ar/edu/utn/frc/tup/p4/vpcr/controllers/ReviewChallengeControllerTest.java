package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengePreviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReviewChallengeControllerTest {
    @Mock
    private ReviewChallengeService service;
    @Mock
    private ReviewChallengePreviewService previewService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Mock
    private Authentication authentication;
    @InjectMocks
    private ReviewChallengeController controller;

    @Test
    void saveDraftAndReadyForwardPathAndAuthenticatedProfessor() throws Exception {
        when(authentication.getName()).thenReturn("prof-1");
        ReviewChallengeAuthoringResponse readyResponse = new ReviewChallengeAuthoringResponse(
                "T", "D", "JAVA", null, java.util.List.of(), java.util.List.of(), null,
                1, 0L, "READY", "hash", null, java.util.List.of(), java.util.List.of(), java.util.List.of());
        ReviewChallengeAuthoringResponse draftResponse = new ReviewChallengeAuthoringResponse(
                "T", "D", null, null, java.util.List.of(), java.util.List.of(), null,
                1, 0L, "DRAFT", null, null, java.util.List.of(), java.util.List.of(), java.util.List.of());
        when(service.saveDraft(eq("challenge-1"), eq("prof-1"), any())).thenReturn(draftResponse);
        when(service.markReady("challenge-1", "prof-1", "es")).thenReturn(readyResponse);
        ReviewChallengeRequest request = ReviewChallengeRequest.builder().title("T").statement("D")
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder().path("a.java")
                        .originalContent("a").modifiedContent("b").build())).build();
        ResponseEntity<ReviewChallengeAuthoringResponse> response =
                controller.saveDraft("challenge-1", request, authentication);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("T", response.getBody().title());
        var json = objectMapper.readTree(objectMapper.writeValueAsString(response.getBody()));
        assertEquals("DRAFT", json.get("status").asText());
        assertTrue(json.has("version_number"));
        assertFalse(json.has("lockVersion"));
        assertFalse(json.has("diff"));
        assertFalse(json.has("description"));
        assertEquals(HttpStatus.OK, controller.ready("challenge-1", null, authentication).getStatusCode());
        verify(service).saveDraft("challenge-1", "prof-1", request);
        verify(service).markReady("challenge-1", "prof-1", "es");
    }

    @Test
    void readyResolvesTheAuthoringLanguageFromTheAcceptLanguageHeader() {
        when(authentication.getName()).thenReturn("prof-1");
        ReviewChallengeAuthoringResponse response = new ReviewChallengeAuthoringResponse(
                "T", "D", "JAVA", null, java.util.List.of(), java.util.List.of(), null,
                1, 0L, "READY", "hash", null, java.util.List.of(), java.util.List.of(), java.util.List.of());
        when(service.markReady("challenge-1", "prof-1", "pt")).thenReturn(response);

        assertEquals(HttpStatus.OK,
                controller.ready("challenge-1", "pt-BR,pt;q=0.9", authentication).getStatusCode());

        verify(service).markReady("challenge-1", "prof-1", "pt");
    }

    @Test
    void readyFallsBackToSpanishWhenTheRequestCarriesNoAcceptedLanguage() {
        when(authentication.getName()).thenReturn("prof-1");
        ReviewChallengeAuthoringResponse response = new ReviewChallengeAuthoringResponse(
                "T", "D", "JAVA", null, java.util.List.of(), java.util.List.of(), null,
                1, 0L, "READY", "hash", null, java.util.List.of(), java.util.List.of(), java.util.List.of());
        when(service.markReady("challenge-1", "prof-1", "es")).thenReturn(response);

        assertEquals(HttpStatus.OK,
                controller.ready("challenge-1", "de-DE", authentication).getStatusCode());

        verify(service).markReady("challenge-1", "prof-1", "es");
    }

    @Test
    void getUsesOwnerCheckedService() {        when(authentication.getName()).thenReturn("prof-1");
        ReviewChallengeAuthoringResponse response = new ReviewChallengeAuthoringResponse(
                "T", "D", "JAVA", null, java.util.List.of(), java.util.List.of(), null,
                1, 0L, "DRAFT", null, null, java.util.List.of(), java.util.List.of(), java.util.List.of());
        when(service.findAuthoringByChallengeId("challenge-1", "prof-1", null)).thenReturn(Optional.of(response));
        assertEquals(HttpStatus.OK, controller.get("challenge-1", null, authentication).getStatusCode());
        verify(service).findAuthoringByChallengeId("challenge-1", "prof-1", null);
    }

    @Test
    void previewReturnsTypedStructuredDiffWithoutDoubleSerialization() {
        ReviewChallengePreviewResponse.DiffFile preview = new ReviewChallengePreviewResponse.DiffFile(
                "a.java", DiffStatus.MODIFIED, 1, 1, java.util.List.of());
        when(previewService.previewAuthoring(eq("challenge-1"), eq(null), any()))
                .thenReturn(new ReviewChallengePreviewResponse(
                        java.util.List.of(preview), java.util.List.of(), null));
        ResponseEntity<ReviewChallengePreviewResponse> response = controller.preview(
                "challenge-1", ReviewChallengeRequest.builder().title("T").statement("D")
                        .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder().path("a.java")
                                .originalContent("a").modifiedContent("b").build())).build(), authentication);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(DiffStatus.MODIFIED, response.getBody().files().get(0).status());
        verify(previewService).previewAuthoring(eq("challenge-1"), eq(null), any());
    }
}
