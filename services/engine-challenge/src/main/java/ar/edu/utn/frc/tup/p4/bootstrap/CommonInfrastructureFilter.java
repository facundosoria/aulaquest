package ar.edu.utn.frc.tup.p4.bootstrap;

import ar.edu.utn.frc.tup.p4.platform.config.ClockConfig;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.DevCorsConfig;
import ar.edu.utn.frc.tup.p4.platform.config.DevStubServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.platform.config.MappersConfig;
import ar.edu.utn.frc.tup.p4.platform.config.OrganizationContextInterceptor;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.platform.config.ProductionRuntimeConfigurationValidator;
import ar.edu.utn.frc.tup.p4.platform.config.SchedulingConfig;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.config.SpringDocConfig;
import ar.edu.utn.frc.tup.p4.platform.diagnostics.GatewayDiagnosticsController;
import ar.edu.utn.frc.tup.p4.platform.diagnostics.JwksStatusController;
import ar.edu.utn.frc.tup.p4.platform.diagnostics.PingController;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.platform.web.RoadmapEligibilityExceptionHandler;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.AdministrationParametersEventConsumer;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCache;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalogPublisher;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseParametersClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseStreakSettingsClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayChallengeLifeOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayEconomicOutcomeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptFinalizationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptProvisioningClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptStatusClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.GatewayRoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.GatewayRoadmapEligibilityClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapOpeningClients;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.platform.stubs.CourseParametersStubController;
import ar.edu.utn.frc.tup.p4.platform.stubs.BusEventsDevListener;
import ar.edu.utn.frc.tup.p4.platform.stubs.CorrectionStubController;
import ar.edu.utn.frc.tup.p4.platform.stubs.EventosBusStubController;
import ar.edu.utn.frc.tup.p4.platform.stubs.RoadmapAuthorizationStubController;
import ar.edu.utn.frc.tup.p4.platform.web.AgentRequestGuardFilter;
import ar.edu.utn.frc.tup.p4.platform.web.ApiErrorController;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.RequestLogFilter;
import java.util.Set;
import lombok.NoArgsConstructor;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.core.type.filter.TypeFilter;

/** Selects exact shared classes, preserving their conventional bean names. */
@NoArgsConstructor
public final class CommonInfrastructureFilter implements TypeFilter {

    /** Existing infrastructure registrations; additions require an ownership review. */
    private static final Set<String> COMMON_TYPES = Set.of(
            AgentRequestGuardFilter.class.getName(),
            ClockConfig.class.getName(), CorrectionSignatureFilter.class.getName(), DevCorsConfig.class.getName(),
            DevStubServiceTokenProvider.class.getName(), GatewayIdentityFilter.class.getName(),
            GatewayServiceTokenProvider.class.getName(), OrganizationContextInterceptor.class.getName(),
            HttpClientConfig.class.getName(), MappersConfig.class.getName(),
            PracticalContentConsumerConfig.class.getName(), ProductionRuntimeConfigurationValidator.class.getName(),
            SchedulingConfig.class.getName(), SecurityConfig.class.getName(),
            SpringDocConfig.class.getName(), GatewayDiagnosticsController.class.getName(), JwksStatusController.class.getName(),
            PingController.class.getName(), GlobalExceptionHandler.class.getName(), ProblemDetailsFactory.class.getName(),
            RoadmapEligibilityExceptionHandler.class.getName(),
            AdministrationParametersEventConsumer.class.getName(),
            ParameterCache.class.getName(), ParameterCatalog.class.getName(),
            ParameterCatalogPublisher.class.getName(),
            CourseParametersProvider.class.getName(), GatewayCourseParametersClient.class.getName(),
            GatewayCourseAccessClient.class.getName(), GatewayCourseAiClient.class.getName(),
            GatewayCourseStreakSettingsClient.class.getName(), CourseStreakSettingsProvider.class.getName(),
            GatewayChallengeLifeOutcomeClient.class.getName(),
            GatewayChallengeReservationClient.class.getName(),
            GatewayEconomicOutcomeClient.class.getName(),
            GatewayPracticalAttemptFinalizationClient.class.getName(), GatewayPracticalAttemptProvisioningClient.class.getName(),
            GatewayPracticalAttemptStatusClient.class.getName(), GatewayPracticalChallengeClient.class.getName(),
            GatewayPracticalCorrectionClient.class.getName(),
            GatewayRoadmapChallengeWindowClient.class.getName(), GatewayRoadmapEligibilityClient.class.getName(),
            RoadmapOpeningClients.class.getName(),
            GatewayTheoreticalChallengeClient.class.getName(),
            JwksRefreshJob.class.getName(), CourseParametersStubController.class.getName(),
            CorrectionStubController.class.getName(), EventosBusStubController.class.getName(),
            BusEventsDevListener.class.getName(), RoadmapAuthorizationStubController.class.getName(),
            ApiErrorController.class.getName(), RequestLogFilter.class.getName(),
            EngineAuthzProblemFactory.class.getName());

    /** Matches one explicitly approved component.
     * @param metadataReader scanned class metadata
     * @param metadataReaderFactory related metadata factory
     * @return whether common wiring owns this class
     */
    @Override
    public boolean match(MetadataReader metadataReader, MetadataReaderFactory metadataReaderFactory) {
        return COMMON_TYPES.contains(metadataReader.getClassMetadata().getClassName());
    }
}
