package ar.edu.utn.frc.tup.p4.administration.audit;

import ar.edu.utn.frc.tup.p4.administration.controllers.audit.AdministrativeAuditController;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.services.audit.FacadeAuditWriter;
import ar.edu.utn.frc.tup.p4.administration.services.audit.llm.LlmCredentialAuditor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.llm.LlmModelAuditor;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AdministrativeAuditQueryServiceImpl;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditExportReadServiceImpl;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditRecorderImpl;
import ar.edu.utn.frc.tup.p4.administration.services.impl.ParameterExportServiceImpl;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl.LlmModelServiceImpl;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl.LlmProviderServiceImpl;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertThresholdRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertThresholdAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.ExportAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertThresholdServiceImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.AlertThresholdValidator;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CsatKpiExportServiceImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ExportReportMetaFactory;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ParameterAuditRows;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.Mockito;
import org.modelmapper.ModelMapper;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan.Filter;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import java.time.Clock;
import java.time.ZoneOffset;

/** Real audit components with only the two repositories used by this suite. */
@Configuration(proxyBeanMethods = false)
@Profile("audit-own-actions")
@EnableAutoConfiguration
@EntityScan(basePackageClasses = {AuditEntry.class, AlertThreshold.class})
@EnableJpaRepositories(basePackageClasses = {AuditEntryRepository.class, AlertThresholdRepository.class},
        excludeFilters = @Filter(type = FilterType.REGEX,
                pattern = ".*\\.(?!AuditEntryRepository$|AuditEntryRepositoryCustomImpl$|AlertThresholdRepository$)[^.]+"))
@Import({AdministrativeAuditController.class, AdministrativeAuditQueryServiceImpl.class,
        AuditEntryMapper.class, AuditExportReadServiceImpl.class, AuditRecorderImpl.class,
        AuditSnapshotSanitizer.class, AuditActorResolver.class, AuditActorContext.class,
        AuditCorrelationResolver.class, FacadeAuditWriter.class, LlmModelAuditor.class,
        LlmCredentialAuditor.class, LlmModelServiceImpl.class, LlmProviderServiceImpl.class,
        AlertThresholdServiceImpl.class, AlertThresholdValidator.class, AlertThresholdAuditor.class,
        ExportAuditor.class, ParameterExportServiceImpl.class, CsatKpiExportServiceImpl.class,
        ParameterAuditRows.class})
class OwnActionsTestConfiguration {

    /** The cover of a PDF export is not what this suite checks: a mock leaves the plain table.
     * @return mock factory
     */
    @Bean
    ExportReportMetaFactory exportReportMetaFactory() {
        return Mockito.mock(ExportReportMetaFactory.class);
    }

    /** Supplies instant-aware audit JSON.
     * @return independent mapper
     */
    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule());
    }

    /** Maps real threshold responses, without replacing the service.
     * @return production-compatible mapper
     */
    @Bean
    ModelMapper modelMapper() {
        return new ModelMapper();
    }

    /** Provides deterministic synchronous export filenames.
     * @return fixed UTC clock
     */
    @Bean
    Clock clock() {
        return Clock.fixed(OwnActionFixtures.BASE, ZoneOffset.UTC);
    }

    /** Supplies the facade's operational failure counter.
     * @return in-process metrics registry
     */
    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    /** Supplies the same export timezone defaults as the application.
     * @return report engine defaults
     */
    @Bean
    ReportEngineProperties engineProperties() {
        return new ReportEngineProperties();
    }
}
