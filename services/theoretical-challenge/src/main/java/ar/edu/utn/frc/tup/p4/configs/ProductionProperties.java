package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.TrustedGatewayMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * Issue #94: exige configuracion completa al arrancar con prod, sin afectar dev ni test.
 *
 * <p>Los valores referencian las propiedades efectivas de cada cliente. SkillHub exige
 * validar al enlazar la configuracion y nombrar la propiedad, sin imprimir secretos.</p>
 *
 * @param gatewayUrl direccion del gateway
 * @param eurekaUrl direccion del registro
 * @param kafkaServers lista de brokers
 * @param databaseUrl conexion de PostgreSQL
 * @param databaseUser usuario limitado de la aplicacion
 * @param databasePassword clave del usuario limitado
 * @param migrationUser usuario de Flyway
 * @param migrationPassword clave del usuario de Flyway
 * @param clientId identidad del servicio
 * @param clientSecret secreto entregado por Vault
 * @param shuffleSecret secreto de mezcla de preguntas, de al menos {@value #MIN_SHUFFLE_SECRET_BYTES} bytes
 * @param trustedGatewayMode SEC-01: el filtro de origen, que en prod no puede estar apagado
 * @param serverPort el puerto de trafico
 * @param managementPort SEC-04: el de Actuator, que tiene que ser otro
 */
@Profile("prod")
@ConfigurationProperties(prefix = "app.production")
public record ProductionProperties(URI gatewayUrl, URI eurekaUrl, String kafkaServers,
                                   String databaseUrl, String databaseUser, String databasePassword,
                                   String migrationUser, String migrationPassword, String clientId, String clientSecret,
                                   String shuffleSecret, TrustedGatewayMode trustedGatewayMode, Integer serverPort,
                                   Integer managementPort) {

    /** Mayor puerto TCP valido. */
    private static final int MAX_PORT = 65535;

    /** Largo minimo del secreto de mezcla: el tamano de la salida de HMAC-SHA256. */
    static final int MIN_SHUFFLE_SECRET_BYTES = 32;

    /**
     * Valida los requisitos de produccion antes de completar el arranque.
     *
     * @param gatewayUrl direccion del gateway
     * @param eurekaUrl direccion del registro
     * @param kafkaServers lista de brokers
     * @param databaseUrl conexion de PostgreSQL
     * @param databaseUser usuario limitado
     * @param databasePassword clave del usuario limitado
     * @param migrationUser usuario de Flyway
     * @param migrationPassword clave de Flyway
     * @param clientId identidad del servicio
     * @param clientSecret secreto del servicio
     * @param shuffleSecret secreto de mezcla de preguntas
     * @param trustedGatewayMode modo del filtro de origen
     * @param serverPort puerto de trafico
     * @param managementPort puerto de Actuator
     */
    public ProductionProperties {
        CoursesClientProperties.requireHttpUrl(gatewayUrl, "app.gateway-url (GATEWAY_URL)");
        CoursesClientProperties.requireHttpUrl(eurekaUrl, "eureka.client.service-url.defaultZone (EUREKA_URL)");
        requireBrokers(kafkaServers);
        requireValue(databaseUrl, "spring.datasource.url (SPRING_DATASOURCE_URL / DB_URL)");
        if (!databaseUrl.startsWith("jdbc:postgresql:")) {
            throw new IllegalArgumentException("spring.datasource.url debe ser una conexion PostgreSQL en prod");
        }
        requireValue(databaseUser, "spring.datasource.username (SPRING_DATASOURCE_USERNAME)");
        requireValue(databasePassword, "spring.datasource.password (app-db-password / SPRING_DATASOURCE_PASSWORD / DB_PASSWORD)");
        requireValue(migrationUser, "spring.flyway.user (FLYWAY_USER / DB_USER)");
        requireValue(migrationPassword, "spring.flyway.password (flyway-password / FLYWAY_PASSWORD / DB_PASSWORD)");
        requireValue(shuffleSecret, "app.items.shuffle-secret (item-shuffle-secret / ITEM_SHUFFLE_SECRET)");
        if (shuffleSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SHUFFLE_SECRET_BYTES) {
            throw new IllegalArgumentException("app.items.shuffle-secret (item-shuffle-secret / ITEM_SHUFFLE_SECRET) debe tener al menos "
                    + MIN_SHUFFLE_SECRET_BYTES + " bytes en prod");
        }
        requireValue(clientId, "app.service-token.client-id (APP_CLIENT_ID)");
        requireValue(clientSecret, "app.service-token.client-secret (app-client-secret / APP_CLIENT_SECRET)");
        if (trustedGatewayMode == null || trustedGatewayMode == TrustedGatewayMode.OFF) {
            throw new IllegalArgumentException("app.security.trusted-gateway.mode (APP_TRUSTED_GATEWAY_MODE) tiene que ser "
                    + "report o enforce en prod: con off cualquiera que alcance el puerto escribe los headers de identidad");
        }
        // 0 pide un puerto libre al sistema: con los dos en 0 igual quedan separados.
        if (managementPort == null || managementPort != 0 && managementPort.equals(serverPort)) {
            throw new IllegalArgumentException("management.server.port (MANAGEMENT_PORT) tiene que ser distinto de "
                    + "server.port en prod: /actuator/** no pide identidad y no puede salir por el puerto de trafico");
        }
    }

    /**
     * Distingue un valor ausente o vacio de una configuracion explicita.
     *
     * @param value valor a validar
     * @param property propiedad que debe corregir quien despliega
     */
    private static void requireValue(final String value, final String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " es obligatorio y no puede estar vacio en prod");
        }
    }

    /**
     * Valida la lista sin resolver DNS ni intentar conectarse al bus.
     *
     * @param servers brokers separados por comas, cada uno con host y puerto
     */
    private static void requireBrokers(final String servers) {
        final String property = "spring.kafka.bootstrap-servers (KAFKA_SERVERS)";
        requireValue(servers, property);
        for (String server : servers.split(",", -1)) {
            final URI broker;
            try {
                broker = URI.create("kafka://" + server.trim());
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(property + " debe contener host:puerto separados por comas", exception);
            }
            if (broker.getHost() == null || broker.getPort() <= 0 || broker.getPort() > MAX_PORT
                    || broker.getUserInfo() != null || !broker.getPath().isEmpty()
                    || broker.getQuery() != null || broker.getFragment() != null) {
                throw new IllegalArgumentException(property + " debe contener host:puerto separados por comas");
            }
        }
    }

    /**
     * No permitir que el record exponga credenciales en un log incidental.
     *
     * @return descripcion sin valores de configuracion
     */
    @Override
    public String toString() {
        return "ProductionProperties[configuracion protegida]";
    }
}
