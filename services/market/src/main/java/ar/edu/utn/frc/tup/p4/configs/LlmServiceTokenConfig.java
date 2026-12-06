package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.clients.impl.ServiceTokenBearerInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestInterceptor;

/**
 * Service token interceptor configuration for calling LLM credit market
 * (contract {@code b8-candidate-1}). Follows {@link ServiceTokenConfig}.
 */
@Configuration
public class LlmServiceTokenConfig {

    /**
     * Name of the interceptor bean for calls to LLM service, as a qualifier.
     */
    public static final String LLM_TOKEN_INTERCEPTOR = "llmServiceTokenInterceptor";

    /**
     * Interceptor that sends the service token for LLM credit market.
     *
     * @param provider source of tokens
     * @param audience audience of LLM service token (default empty)
     * @param scope scope of LLM service token (default empty)
     * @return the interceptor bound to LLM destination
     */
    @Bean(name = LLM_TOKEN_INTERCEPTOR)
    ClientHttpRequestInterceptor llmServiceTokenInterceptor(
            ServiceTokenProvider provider,
            @Value("${market.ai-credits.audience:}") String audience,
            @Value("${market.ai-credits.scope:}") String scope) {
        return new ServiceTokenBearerInterceptor(provider, audience, scope);
    }
}
