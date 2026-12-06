package ar.edu.utn.frc.tup.p4.challenges.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePublicationTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeDraftTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCreationIdempotencyService;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeArchivedOutbox;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePublishedOutbox;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.TheoreticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Publication exposes dependency failures from real content adapters as a sanitized 503. */
class ContentConfirmationDependencyHttpTest {
    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void publicationMapsTokenOutageToDependencyProblem(ChallengeType type) throws Exception {
        UUID id = UUID.randomUUID();
        GatewayServiceTokenProvider tokens = mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor(any(), any(), any())).thenThrow(new ServiceTokenUnavailableException("offline"));
        RestClient http = RestClient.create();
        TheoreticalChallengeGatewayProperties theoreticalSettings = mock(TheoreticalChallengeGatewayProperties.class);
        when(theoreticalSettings.contentExistsPath()).thenReturn("/content/{id}");
        when(theoreticalSettings.serviceId()).thenReturn("theoretical");
        when(theoreticalSettings.scope()).thenReturn("content.read");
        GatewayTheoreticalChallengeClient theoretical = new GatewayTheoreticalChallengeClient(http, tokens, theoreticalSettings);
        GatewayPracticalChallengeClient practical = new GatewayPracticalChallengeClient(http, tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical", "content.read"),
                "/content/{id}", "/eligibility", "/student", "authoring");
        ChallengeEntity row = ChallengeEntity.builder().id(id).organizationId(TestOrganizations.TEST_ORGANIZATION)
                .type(type).status(ChallengeStatus.DRAFT).build();
        ChallengeAccess access = mock(ChallengeAccess.class);
        when(access.writableForUpdate(any(), any())).thenReturn(row);
        when(access.find(id)).thenReturn(row);
        ContentConfirmation content = new ContentConfirmation(access, mock(PracticalContentReceiptRepository.class),
                mock(ChallengeEditing.class), theoretical, practical);
        ChallengeRepository challenges = mock(ChallengeRepository.class);
        AcademicVersions versions = mock(AcademicVersions.class);
        ChallengePublicationTransactions transactions = new ChallengePublicationTransactions(challenges, versions,
                content, access, mock(ChallengeArchivedOutbox.class), mock(ChallengePublishedOutbox.class),
                theoretical, mock(PublicationRevisionGate.class), Clock.systemUTC());
        ChallengeLifecycle lifecycle = new ChallengeLifecycle(challenges, versions,
                mock(DefinitionValidation.class), practical, Clock.systemUTC(),
                mock(ChallengeDraftTransactions.class), mock(ChallengeCreationIdempotencyService.class),
                mock(CourseAccessClient.class), transactions);
        ChallengeController controller = new ChallengeController(lifecycle, mock(ChallengeEditing.class),
                mock(ChallengeAttemptQueries.class), mock(ChallengeReads.class), mock(ChallengePreview.class),
                mock(ChallengeAuthoringParameters.class));
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .addPlaceholderValue("app.api.private-path", "/api/engine-challenge")
                .setControllerAdvice(new GlobalExceptionHandler(new ProblemDetailsFactory(new ObjectMapper())))
                .build();
        Authentication identity = mock(Authentication.class);
        when(identity.getName()).thenReturn(UUID.randomUUID().toString());
        when(identity.getDetails()).thenReturn(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        mvc.perform(patch("/api/engine-challenge/challenges/" + id + "/estado").principal(identity)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value(type == ChallengeType.THEORETICAL ? "theoretical" : "practical"));
    }
}
