package com.utn.tpi.roadmap.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * En producción Neo4j no hereda la URI local ni la contraseña de desarrollo de
 * {@code application.properties}: sin {@code NEO4J_URI} y {@code NEO4J_PASSWORD}
 * la configuración no se puede resolver y la aplicación no arranca.
 */
class ProdNeo4jCredentialsTest {

    private static final String URI = "spring.neo4j.uri";

    private static final String PASSWORD = "spring.neo4j.authentication.password";

    private static Properties prod;

    @BeforeAll
    static void loadProdProfile() throws IOException {
        prod = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-prod.properties"));
    }

    private static MockEnvironment environmentWith(String... variables) {
        MockEnvironment environment = new MockEnvironment();
        for (int i = 0; i < variables.length; i += 2) {
            environment.setProperty(variables[i], variables[i + 1]);
        }
        return environment;
    }

    @Test
    @DisplayName("el perfil prod pisa la URI y la contraseña de Neo4j sin valores por defecto")
    void prodOverridesBothValuesWithoutDefaults() {
        assertThat(prod.getProperty(URI)).isEqualTo("${NEO4J_URI}");
        assertThat(prod.getProperty(PASSWORD)).isEqualTo("${NEO4J_PASSWORD}");
    }

    @Test
    @DisplayName("sin NEO4J_PASSWORD la contraseña no se resuelve")
    void aMissingPasswordCannotBeResolved() {
        MockEnvironment environment = environmentWith("NEO4J_URI", "bolt://neo4j:7687");

        assertThatThrownBy(() -> environment.resolveRequiredPlaceholders(prod.getProperty(PASSWORD)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NEO4J_PASSWORD");
    }

    @Test
    @DisplayName("sin NEO4J_URI no cae en localhost")
    void aMissingUriCannotBeResolved() {
        MockEnvironment environment = environmentWith("NEO4J_PASSWORD", "secreta");

        assertThatThrownBy(() -> environment.resolveRequiredPlaceholders(prod.getProperty(URI)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NEO4J_URI");
    }

    @Test
    @DisplayName("con las dos variables se usan los valores del entorno")
    void bothVariablesAreUsed() {
        MockEnvironment environment = environmentWith("NEO4J_URI", "bolt://neo4j:7687",
                "NEO4J_PASSWORD", "secreta");

        assertThat(environment.resolveRequiredPlaceholders(prod.getProperty(URI))).isEqualTo("bolt://neo4j:7687");
        assertThat(environment.resolveRequiredPlaceholders(prod.getProperty(PASSWORD))).isEqualTo("secreta");
    }
}
