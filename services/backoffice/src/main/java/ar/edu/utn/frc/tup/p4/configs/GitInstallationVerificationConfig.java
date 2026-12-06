package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.administration.services.impl.GatewayGitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import lombok.NoArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Wires the Practical Challenges installation verifier through the Gateway,
 * with the existing trace propagation, timeouts and service token. No secret
 * and no GitHub credential is read here.
 */
@Configuration(proxyBeanMethods = false)
@NoArgsConstructor
public class GitInstallationVerificationConfig {

    /** Name of the RestClient bean of the installation verifier. */
    public static final String GIT_INSTALLATION_VERIFICATION_REST_CLIENT =
            "gitInstallationVerificationRestClient";

    /**
     * Declares the RestClient to the verification route through the Gateway.
     *
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL and timeouts of the Gateway
     * @param tokenProvider source of the Backoffice service token
     * @return the client to the Practical Challenges verification route
     */
    @Bean(GIT_INSTALLATION_VERIFICATION_REST_CLIENT)
    public RestClient gitInstallationVerificationRestClient(ManagedRestClientBuilders builders,
            T01ClientProperties gateway, ServiceTokenProvider tokenProvider) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(gateway.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(gateway.getReadTimeoutMs()));
        return builders.create()
                .baseUrl(gateway.getBaseUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .requestInterceptor(new ServiceTokenInterceptor(tokenProvider,
                        GatewayGitInstallationVerifier.TARGET_AUDIENCE,
                        GatewayGitInstallationVerifier.VERIFY_SCOPE))
                .build();
    }

    /**
     * Declares the only installation verifier implementation.
     *
     * @param restClient client to the verification route through the Gateway
     * @return the verifier used by the installation flow
     */
    @Bean
    public GitInstallationVerifier gitInstallationVerifier(
            @Qualifier(GIT_INSTALLATION_VERIFICATION_REST_CLIENT) RestClient restClient) {
        return new GatewayGitInstallationVerifier(restClient);
    }
}
