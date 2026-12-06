package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.time.Clock;

/** Host adapters for the shared authorization starter. */
@Configuration
public class AuthzConfiguration {

    /** Host-owned provider shared by outbound clients and the authorization starter.
     * @param gatewayRestClient instrumented Gateway client
     * @param properties service-token configuration
     * @param clock optional time source
     * @param meters optional meter registry
     * @return the evictable provider */
    @Bean
    @ConditionalOnProperty(prefix = "authz.service-token", name = "url")
    RefreshingServiceTokenProvider authzServiceTokenProvider(
            @Qualifier("gatewayRestClient") RestClient gatewayRestClient, AuthzProperties properties,
            ObjectProvider<Clock> clock, ObjectProvider<MeterRegistry> meters) {
        return new RefreshingServiceTokenProvider(gatewayRestClient, properties.getServiceToken(),
                clock.getIfAvailable(Clock::systemUTC), meters.getIfAvailable());
    }

    /**
     * Adapts legacy gateway roles for person authorization.
     * A host may override this bean to retain its existing role policy.
     * @return the legacy gateway authorization adapter
     */
    @Bean
    LegacyAuthorization authzLegacyAuthorization() {
        return new GatewayLegacyAuthorization();
    }

    /**
     * Maps starter authorization failures to this service's Problem Details.
     * A host may override this bean to preserve a service-specific error shape.
     * @return the service authorization error responder
     */
    @Bean
    AuthzErrorResponder authzErrorResponder() {
        return new AuthzErrorResponder() {
            @Override
            public ResponseEntity<?> notFound() {
                return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.ROUTE_NOT_FOUND,
                        "route-not-found", "The requested resource does not exist.");
            }

            @Override
            public ResponseEntity<?> denied() {
                return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN,
                        "access-denied", "You do not have permission to access this resource.");
            }
        };
    }
}
