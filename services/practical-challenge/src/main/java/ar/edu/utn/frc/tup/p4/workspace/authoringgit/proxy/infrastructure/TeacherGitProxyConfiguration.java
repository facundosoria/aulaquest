package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccessPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitCredentialPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitProxyService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive.TeacherGitPreReceiveValidator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitAuthenticationFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitRouteValidator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the teacher Git Smart HTTP proxy. The authentication filter is a
 * bean but is kept out of the servlet container; the shared security chain
 * places it after the gateway identity filter exactly once.
 */
@Configuration
@EnableConfigurationProperties(TeacherGitProperties.class)
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitProxyConfiguration {

    /**
     * Builds the strict route validator.
     * @param privatePath configured private route prefix
     * @return the validator
     */
    @Bean
    TeacherGitRouteValidator teacherGitRouteValidator(@Value("${app.api.private-path}") String privatePath) {
        return new TeacherGitRouteValidator(privatePath);
    }

    /**
     * Builds the bounded staging store.
     * @param properties teacher Git configuration
     * @return the staging store
     */
    @Bean
    TeacherGitStagingStore teacherGitStagingStore(TeacherGitProperties properties) {
        return new FileTeacherGitStagingStore(properties.spoolPath(), properties.maxRequestBytes());
    }

    /**
     * Builds the upstream transport.
     * @param properties teacher Git configuration
     * @return the upstream port
     */
    @Bean
    TeacherGitUpstreamPort teacherGitUpstreamPort(TeacherGitProperties properties) {
        return new HttpTeacherGitUpstreamAdapter(properties);
    }

    /**
     * Builds the canonical upstream resolver.
     * @param challenges challenge rows
     * @param organizationGitRepositoryConfig institutional template Git configuration source
     * @param tokenProvider server-side token provider
     * @param provisioningGuard challenge readiness guard
     * @param properties teacher Git configuration
     * @return the resolver
     */
    @Bean
    TeacherGitUpstreamResolver teacherGitUpstreamResolver(PracticalChallengeJpaRepository challenges,
            OrganizationGitRepositoryConfigPort organizationGitRepositoryConfig, GitHubInstallationTokenProvider tokenProvider,
            ChallengeProvisioningGuard provisioningGuard, TeacherGitProperties properties) {
        return new TeacherGitUpstreamResolver(challenges, organizationGitRepositoryConfig, tokenProvider,
                provisioningGuard, properties);
    }

    /**
     * Builds the proxy service.
     * @param properties teacher Git configuration
     * @param resolver canonical upstream resolver
     * @param stagingStore bounded staging store
     * @param upstreamPort upstream transport
     * @param coordinator shared template write coordinator
     * @param refReader authoritative ref reader
     * @param preReceive validates the template a push would produce before it is forwarded
     * @return the service
     */
    @Bean
    TeacherGitProxyService teacherGitProxyService(TeacherGitProperties properties, TeacherGitUpstreamResolver resolver,
            TeacherGitStagingStore stagingStore, TeacherGitUpstreamPort upstreamPort,
            TemplateWriteCoordinator coordinator, TemplateRefReader refReader,
            TeacherGitPreReceiveValidator preReceive) {
        return new TeacherGitProxyService(properties, resolver, stagingStore, upstreamPort, coordinator, refReader,
                preReceive);
    }

    /**
     * Builds the authentication filter.
     * @param validator strict route validator
     * @param credentials A's credential authenticator
     * @param challenges A's challenge access resolver
     * @param recorder A's operation history recorder
     * @return the filter
     */
    @Bean
    TeacherGitAuthenticationFilter teacherGitAuthenticationFilter(TeacherGitRouteValidator validator,
            TeacherGitCredentialPort credentials, TeacherGitChallengeAccessPort challenges,
            TeacherGitActivityRecorder recorder) {
        return new TeacherGitAuthenticationFilter(validator, credentials, challenges, recorder);
    }

    /**
     * Keeps the teacher Git filter out of the servlet container: the shared
     * security chain places it exactly once.
     * @param filter the authentication filter
     * @return the disabled registration
     */
    @Bean
    FilterRegistrationBean<TeacherGitAuthenticationFilter> teacherGitAuthenticationFilterRegistration(
            TeacherGitAuthenticationFilter filter) {
        FilterRegistrationBean<TeacherGitAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
