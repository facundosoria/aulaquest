package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CodeProvenanceService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CodeReplayService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.DefensePointsService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptSimilarityResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeProvenanceResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeReplayResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.DefensePointsResponse;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityQueryService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Each integrity read checks, reads and audits with its own action, and carries the evidence permission. */
class IntegrityEvidenceControllerTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";

    private final IntegrityReadSupport support = mock(IntegrityReadSupport.class);
    private final SimilarityQueryService similarity = mock(SimilarityQueryService.class);
    private final CodeProvenanceService provenance = mock(CodeProvenanceService.class);
    private final CodeReplayService replay = mock(CodeReplayService.class);
    private final DefensePointsService defense = mock(DefensePointsService.class);
    private final AiUsageService aiUsage = mock(AiUsageService.class);
    private final ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService aiUsageProfiles =
            mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService.class);
    private final IntegrityEvidenceController controller = new IntegrityEvidenceController(support, similarity,
            provenance, replay, defense, aiUsage, aiUsageProfiles);
    private final Authentication authentication = new TestingAuthenticationToken("prof-1", "n", "ROLE_PROFESSOR");
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @Test
    void similarityIsAuthorizedReadAndAudited() {
        AttemptSimilarityResponse body = new AttemptSimilarityResponse(ATTEMPT, "DONE", "winnow-v1", List.of());
        when(similarity.read(ATTEMPT)).thenReturn(body);

        ResponseEntity<AttemptSimilarityResponse> response = controller.similarity(ATTEMPT, "prof-1", authentication,
                request);

        assertThat(response.getBody()).isSameAs(body);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("private, no-store");
        verify(support).authorize(ATTEMPT, "prof-1", authentication, request, "SIMILARITY");
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "SIMILARITY", 0);
    }

    @Test
    void provenanceIsAuthorizedReadAndAudited() {
        CodeProvenanceResponse body = new CodeProvenanceResponse(ATTEMPT, true, 1, 2, 3, 4, 0, 10);
        when(provenance.estimate(ATTEMPT)).thenReturn(body);

        assertThat(controller.provenance(ATTEMPT, "prof-1", authentication, request).getBody()).isSameAs(body);

        verify(support).authorize(ATTEMPT, "prof-1", authentication, request, "PROVENANCE");
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "PROVENANCE", 1);
    }

    @Test
    void replayCountsTheStepsOfThePageInTheAudit() {
        CodeReplayResponse.Step step = new CodeReplayResponse.Step("e", null, "MODIFY", 1, 0, "x", false, false);
        CodeReplayResponse body = new CodeReplayResponse(ATTEMPT, 5, "2", List.of(
                new CodeReplayResponse.FileReplay("A.java", List.of(step, step))));
        when(replay.read(ATTEMPT, "0", 2)).thenReturn(body);

        assertThat(controller.replay(ATTEMPT, "0", 2, "prof-1", authentication, request).getBody()).isSameAs(body);

        verify(support).authorize(ATTEMPT, "prof-1", authentication, request, "REPLAY");
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "REPLAY", 2);
    }

    @Test
    void defensePointsAreAuthorizedReadAndAudited() {
        DefensePointsResponse body = new DefensePointsResponse(ATTEMPT, List.of());
        when(defense.points(ATTEMPT)).thenReturn(body);

        assertThat(controller.defensePoints(ATTEMPT, "prof-1", authentication, request).getBody()).isSameAs(body);

        verify(support).authorize(eq(ATTEMPT), anyString(), any(), any(), eq("DEFENSE_POINTS"));
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "DEFENSE_POINTS", 0);
    }

    @Test
    void everyHandlerNeedsTheEvidencePermissionForProfessorsAndIsNeverFinal() {
        assertThat(Modifier.isFinal(IntegrityEvidenceController.class.getModifiers())).isFalse();
        int handlers = 0;
        for (Method method : IntegrityEvidenceController.class.getDeclaredMethods()) {
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            if (permission != null) {
                handlers++;
                assertThat(permission.value()).isEqualTo("practical-challenge.assessment-evidence.read");
                assertThat(permission.legacyRoles()).containsExactly("PROFESSOR");
                assertThat(Modifier.isFinal(method.getModifiers())).isFalse();
            }
        }
        assertThat(handlers).isEqualTo(7);
    }

    @Test
    void aiUsageIsAuthorizedReadAndAudited() {
        AiUsageResponse body = new AiUsageResponse(ATTEMPT, null, null,
                new AiUsageResponse.MessagesByProfile(0, 0, 0), 0, 0, 0, null,
                new AiUsageResponse.Interleaving(0, 0, 0), 0, 0, new AiUsageResponse.CodeOrigin(0, 0, 0, 0, 0), null,
                List.of());
        when(aiUsage.usage(ATTEMPT)).thenReturn(body);

        var response = controller.aiUsage(ATTEMPT, "prof-1", authentication, request);

        assertThat(response.getBody()).isSameAs(body);
        verify(support).authorize(ATTEMPT, "prof-1", authentication, request, "AI_USAGE");
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "AI_USAGE", 1);
    }

    @Test
    void aiUsageProfileIsAuthorizedReadAndAuditedLikeAiUsage() {
        var body = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse(ATTEMPT, "NONE",
                "aiu-v1", java.time.Instant.EPOCH, false, null, List.of(), List.of());
        when(aiUsageProfiles.profile(ATTEMPT)).thenReturn(body);

        var response = controller.aiUsageProfile(ATTEMPT, "prof-1", authentication, request);

        assertThat(response.getBody()).isSameAs(body);
        assertThat(response.getHeaders().getFirst("Cache-Control")).isEqualTo("private, no-store");
        verify(support).authorize(ATTEMPT, "prof-1", authentication, request, "AI_USAGE");
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "AI_USAGE", 1);
    }

    @Test
    void aiTurnIsAuditedAndAnUnknownTurnIsNotFound() {
        AiTurnResponse body = new AiTurnResponse("t1", "2026-11-09T12:00:00Z", null, null, 0, 0, List.of(), null, null,
                null, null, null, null, null, null);
        when(aiUsage.turn(ATTEMPT, "t1")).thenReturn(java.util.Optional.of(body));
        when(aiUsage.turn(ATTEMPT, "nope")).thenReturn(java.util.Optional.empty());

        assertThat(controller.aiTurn(ATTEMPT, "t1", "prof-1", authentication, request).getBody()).isSameAs(body);
        verify(support).granted(ATTEMPT, "prof-1", authentication, request, "AI_TURN", 0);
        org.junit.jupiter.api.Assertions.assertThrows(
                ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException.class,
                () -> controller.aiTurn(ATTEMPT, "nope", "prof-1", authentication, request));
    }
}
