package com.utn.tpi.roadmap.clients.market;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.models.RobotSkin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de las skins de robot que posee un alumno en Market. */
class HttpMarketRobotSkinsClientTest {

    private static final UUID STUDENT = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final String URL = "http://gateway/api/market/students/" + STUDENT + "/robot-skins";

    private MockRestServiceServer server;

    private HttpMarketRobotSkinsClient client;

    /** Audience y scope con los que se pidió el último token. */
    private final String[] requestedToken = new String[2];

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpMarketRobotSkinsClient(builder.build(), properties(), target -> {
            requestedToken[0] = target.audience();
            requestedToken[1] = target.scope();
            return "technical-token";
        });
    }

    private static MarketRobotSkinsProperties properties() {
        return new MarketRobotSkinsProperties("http://gateway", "/api/market/students/{studentId}/robot-skins",
                Duration.ofSeconds(2), new MarketRobotSkinsProperties.Token("market-service",
                "market.robot-skins.read"));
    }

    @Test
    @DisplayName("lee las skins poseídas con el token técnico y sin mandar la organización por parámetro")
    void readsTheOwnedSkinsWithTheServiceToken() {
        server.expect(requestTo(URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("{\"owned\":[\"ROBOT_SKIN_RED\",\"ROBOT_SKIN_GOLD\"]}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.ownedBy(STUDENT)).containsExactlyInAnyOrder(RobotSkin.RED, RobotSkin.GOLD);
        assertThat(requestedToken).containsExactly("market-service", "market.robot-skins.read");
        server.verify();
    }

    @Test
    @DisplayName("una skin desconocida se ignora y la azul nunca cuenta como poseída")
    void unknownSkinsAndTheFreeOneAreIgnored() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess("{\"owned\":[\"ROBOT_SKIN_BLUE\",\"ROBOT_SKIN_PLATINUM\",\"ROBOT_SKIN_SILVER\"],"
                        + "\"extra\":1}", MediaType.APPLICATION_JSON));

        assertThat(client.ownedBy(STUDENT)).containsExactly(RobotSkin.SILVER);
    }

    @Test
    @DisplayName("una lista vacía es un alumno sin skins, no una falla")
    void anEmptyListIsAStudentWithoutSkins() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"owned\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.ownedBy(STUDENT)).isEmpty();
    }

    @Test
    @DisplayName("una respuesta sin el campo owned es indisponibilidad: nunca se asume que no posee")
    void aBodyWithoutOwnedIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(MarketRobotSkinsUnavailableException.class)
                .isThrownBy(() -> client.ownedBy(STUDENT));
    }

    @Test
    @DisplayName("un 5xx, un 403 y un 404 de Market son indisponibilidad")
    void everyErrorStatusIsUnavailable() {
        for (HttpStatus status : new HttpStatus[] {HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.FORBIDDEN,
            HttpStatus.NOT_FOUND}) {
            server.reset();
            server.expect(requestTo(URL)).andRespond(withStatus(status));

            assertThatExceptionOfType(MarketRobotSkinsUnavailableException.class)
                    .as(status.toString()).isThrownBy(() -> client.ownedBy(STUDENT));
        }
    }

    @Test
    @DisplayName("un corte de conexión es indisponibilidad")
    void aConnectionFailureIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withException(new IOException("timeout")));

        assertThatExceptionOfType(MarketRobotSkinsUnavailableException.class)
                .isThrownBy(() -> client.ownedBy(STUDENT));
    }

    @Test
    @DisplayName("sin token técnico no se llama a Market y es indisponibilidad")
    void withoutATokenMarketIsNotCalled() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer silent = MockRestServiceServer.bindTo(builder).build();
        HttpMarketRobotSkinsClient withoutToken = new HttpMarketRobotSkinsClient(builder.build(), properties(),
                target -> {
                    throw new TechnicalTokenUnavailableException("sin token");
                });

        assertThatExceptionOfType(MarketRobotSkinsUnavailableException.class)
                .isThrownBy(() -> withoutToken.ownedBy(STUDENT));
        silent.verify();
    }
}
