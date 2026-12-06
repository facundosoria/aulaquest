package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.utn.tpi.roadmap.clients.backoffice.HttpDynamicParameterClient;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogProperties;
import com.utn.tpi.roadmap.clients.resilience.OutboundDestination;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.client.RestClient;

/**
 * Configura la integración con parámetros dinámicos. El transporte solo existe
 * con Kafka habilitado; el resto de la funcionalidad está siempre activa.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class DynamicParameterConfiguration {

    /**
     * Crea el listener de administración.
     *
     * @param catalog declaraciones locales
     * @param cache valores versionados
     * @return listener con su propio grupo de Kafka
     */
    @Bean
    public DynamicParameterListener dynamicParameterListener(ParameterCatalog catalog, DynamicParameterCache cache) {
        return new DynamicParameterListener(catalog, cache);
    }

    /**
     * Crea el publicador del catálogo con la configuración de dominio existente.
     *
     * @param catalog declaración completa
     * @param mapper mapper del envelope
     * @param kafka productor existente
     * @param topic topic de dominio
     * @param producer identidad del productor
     * @param diagnostics diagnósticos localizados
     * @return publicador de arranque
     */
    @Bean
    public ParameterCatalogPublisher parameterCatalogPublisher(ParameterCatalog catalog, ObjectMapper mapper,
            KafkaTemplate<Object, Object> kafka, @Value("${app.parameters.catalog.topic:roadmap.events}") String topic,
            @Value("${app.parameters.catalog.producer:tema-10-roadmap-service}") String producer,
            ParameterDiagnostics diagnostics) {
        return new ParameterCatalogPublisher(catalog, mapper, kafka, topic, producer, diagnostics);
    }

    /**
     * Hilo propio para los reintentos del catálogo: el scheduler por defecto de
     * Spring tiene un solo hilo compartido con el outbox, y un envío puede
     * bloquearse mientras Kafka no responde. No es candidato por defecto.
     *
     * @return scheduler usado solo por el publicador del catálogo
     */
    @Bean(name = ParameterCatalogPublisher.SCHEDULER, defaultCandidate = false)
    public TaskScheduler parameterCatalogScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("parameter-catalog-");
        return scheduler;
    }

    /**
     * Crea el adaptador HTTP autenticado y acotado del arranque.
     *
     * @param builder builder HTTP
     * @param resilience breaker y reintento del destino
     * @param remote configuración de Backoffice
     * @param dynamic timeout de la integración
     * @param tokens tokens de servicio
     * @param mapper parser JSON
     * @return puerto HTTP de solo arranque
     */
    @Bean
    public DynamicParameterClient dynamicParameterClient(RestClient.Builder builder,
            OutboundResilience resilience, ParCatalogProperties remote,
            DynamicParameterProperties dynamic, ServiceTokenProvider tokens, ObjectMapper mapper) {
        return new HttpDynamicParameterClient(
                resilience.client(builder, dynamic.httpTimeout(), OutboundDestination.BACKOFFICE),
                remote, tokens, mapper);
    }

    /**
     * Crea el coordinador de arranque.
     *
     * @param client puerto HTTP de arranque en frío
     * @param catalog claves propias
     * @param cache valores versionados
     * @param diagnostics diagnósticos localizados
     * @return reconciliador de arranque
     */
    @Bean
    public DynamicParameterBootstrap dynamicParameterBootstrap(DynamicParameterClient client, ParameterCatalog catalog,
            DynamicParameterCache cache, ParameterDiagnostics diagnostics) {
        return new DynamicParameterBootstrap(client, catalog, cache, diagnostics);
    }
}
