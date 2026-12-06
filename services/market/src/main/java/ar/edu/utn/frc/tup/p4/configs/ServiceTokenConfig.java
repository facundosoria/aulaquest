package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.HttpServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.clients.impl.ServiceTokenBearerInterceptor;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.Collection;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bearer interceptors that attach the service token of one destination:
 * Cursos (US-5202 T02, design AD9) and Accounting (US-5193 T09, design AD2).
 * Separate from {@link HttpClientConfig}: transport to the Gateway there,
 * which destination gets which token here.
 *
 * <p>An interceptor declared here MUST NEVER be added to
 * {@code gatewayRestClient} nor registered globally (for example through a
 * {@code RestClientCustomizer}): the provider's own token call would recurse
 * and other services would get a token for another audience
 * ({@code 403 invalid-audience}). Each client derives its own copy and
 * appends the interceptor of its destination LAST (nothing after it can
 * replace the header; Spring 7 runs later interceptors again on the retry),
 * injected by its bean name below:</p>
 * <pre>{@code
 * gatewayRestClient.mutate().requestFactory(f)
 *     .requestInterceptor(i).build()
 * }</pre>
 */
@Configuration
public class ServiceTokenConfig {

    /**
     * Name of the interceptor bean for calls to Cursos, to be used as a
     * {@code @Qualifier}.
     */
    public static final String COURSE_TOKEN_INTERCEPTOR = "courseServiceTokenInterceptor";

    /** Interceptor for effective cohort parameters, separate from enrollment reads. */
    public static final String COURSE_PARAMETERS_TOKEN_INTERCEPTOR = "courseParametersServiceTokenInterceptor";

    /** Scope required by Courses for the effective PAR-12 endpoint. */
    public static final String COURSE_PARAMETERS_SCOPE = "course.parameters.read";

    /**
     * Name of the interceptor bean for calls to Accounting, to be used as a
     * {@code @Qualifier}.
     */
    public static final String ACCOUNTING_TOKEN_INTERCEPTOR = "accountingServiceTokenInterceptor";

    /**
     * Name of the interceptor bean for write calls to Accounting (order holds),
     * to be used as a {@code @Qualifier}.
     */
    public static final String ACCOUNTING_WRITE_TOKEN_INTERCEPTOR = "accountingWriteServiceTokenInterceptor";

    /**
     * Shared service-token provider of the authz starter (0.2.0), the only
     * one Mercado uses for the Cursos and Accounting interceptors below and
     * for the permission reads of the starter. It is built on first use, so a
     * deployment without client credentials (the mock transports) starts and
     * fails only when a token is actually needed, as before. The credentials
     * and the token URL are the {@code authz.service-token.*} properties.
     *
     * @param properties authz starter properties, with the token endpoint
     * @param builders builder of the HTTP client of the token call
     * @param meters registry of the provider metrics, which carry no token
     * @param clocks time source
     * @return the provider
     */
    @Bean
    ServiceTokenProvider serviceTokenProvider(AuthzProperties properties, ObjectProvider<RestClient.Builder> builders,
            ObjectProvider<MeterRegistry> meters, ObjectProvider<Clock> clocks) {
        return new LazyServiceTokenProvider(() -> {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(properties.getConnectTimeout());
            factory.setReadTimeout(properties.getReadTimeout());
            RestClient client = builders.getIfAvailable(RestClient::builder).clone().requestFactory(factory).build();
            return new HttpServiceTokenProvider(client, properties.getServiceToken(),
                    clocks.getIfAvailable(Clock::systemUTC), meters.getObject());
        });
    }

    /**
     * Defers building the real provider until the first token, and reports a
     * missing URL or credentials as an unavailable token instead of failing
     * the start of the application.
     */
    static final class LazyServiceTokenProvider implements ServiceTokenProvider {

        /**
         * Builds the real provider.
         */
        private final Supplier<ServiceTokenProvider> factory;

        /**
         * The real provider, once built.
         */
        private volatile ServiceTokenProvider delegate;

        /**
         * Binds the factory.
         *
         * @param providerFactory builds the real provider; may throw
         *     {@link IllegalArgumentException} when the properties are blank
         */
        LazyServiceTokenProvider(Supplier<ServiceTokenProvider> providerFactory) {
            this.factory = providerFactory;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public String token(String audience, Collection<String> scopes, UUID onBehalfOf, UUID organizationId) {
            return provider().token(audience, scopes, onBehalfOf, organizationId);
        }

        /**
         * Returns the real provider, building it once.
         *
         * @return the provider
         */
        @SuppressWarnings("PMD.PreserveStackTrace") // the token is unavailable; the blank property adds nothing
        private ServiceTokenProvider provider() {
            ServiceTokenProvider current = delegate;
            if (current == null) {
                synchronized (this) {
                    current = delegate;
                    if (current == null) {
                        try {
                            current = factory.get();
                        } catch (IllegalArgumentException ex) {
                            throw new ServiceTokenUnavailableException();
                        }
                        delegate = current;
                    }
                }
            }
            return current;
        }
    }

    /**
     * Interceptor that sends the service token for Cursos (configured
     * audience and scope) and retries once on a {@code 401}.
     *
     * @param provider source of the tokens
     * @param properties token configuration, for the Cursos audience and scope
     * @return the interceptor bound to the Cursos destination
     */
    @Bean(name = COURSE_TOKEN_INTERCEPTOR)
    ClientHttpRequestInterceptor courseServiceTokenInterceptor(ServiceTokenProvider provider,
            ServiceTokenProperties properties) {
        return new ServiceTokenBearerInterceptor(provider, properties.getCourseAudience(), properties.getCourseScope());
    }

    /**
     * Binds a dedicated service token to effective cohort parameter reads.
     * @param provider source of audience- and scope-specific tokens
     * @param properties configured Courses audience
     * @return parameter-read interceptor with the shared 401 renewal behavior
     */
    @Bean(name = COURSE_PARAMETERS_TOKEN_INTERCEPTOR)
    ClientHttpRequestInterceptor courseParametersServiceTokenInterceptor(ServiceTokenProvider provider,
            ServiceTokenProperties properties) {
        return new ServiceTokenBearerInterceptor(provider, properties.getCourseAudience(), COURSE_PARAMETERS_SCOPE);
    }

    /**
     * Interceptor that sends the service token for Accounting (configured
     * audience and scope, by default {@code accounting-service} and
     * {@code accounting.account.read}) and retries once on a {@code 401}.
     * Shared by the equip-summary and the hold status clients, so both reuse
     * the same cached token.
     *
     * @param provider source of the tokens
     * @param properties token configuration, for the Accounting audience and scope
     * @return the interceptor bound to the Accounting destination
     */
    @Bean(name = ACCOUNTING_TOKEN_INTERCEPTOR)
    ClientHttpRequestInterceptor accountingServiceTokenInterceptor(ServiceTokenProvider provider,
            ServiceTokenProperties properties) {
        return new ServiceTokenBearerInterceptor(provider, properties.getAccountingAudience(),
                properties.getAccountingScope());
    }

    /**
     * Interceptor that sends the service token for Accounting write calls
     * (order holds) with the configured audience and write scope (by default
     * {@code accounting-service} and {@code accounting.hold.write}).
     *
     * @param provider source of the tokens
     * @param properties token configuration, for audience and write scope
     * @return the interceptor bound to the Accounting write destination
     */
    @Bean(name = ACCOUNTING_WRITE_TOKEN_INTERCEPTOR)
    ClientHttpRequestInterceptor accountingWriteServiceTokenInterceptor(ServiceTokenProvider provider,
            ServiceTokenProperties properties) {
        return new ServiceTokenBearerInterceptor(provider, properties.getAccountingAudience(),
                properties.getAccountingWriteScope());
    }
}
