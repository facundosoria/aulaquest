package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.UsersClientProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Pruebas del puerto de nombres públicos de Usuarios para HU115. */
class G01ClientTest {

    private static final String USER_ID = "student-hu115";
    private static final String TOKEN = "token-de-servicio";
    private static final String PROFILE_URL = "https://gateway.test/api/users/profile/" + USER_ID
            + "?organization_id=" + TestOrganizations.PRIMARY;
    private static final ServiceTokenGrant PROFILE_GRANT = new ServiceTokenGrant("users-service", "users.profile.read");
    /** Los valores del contrato users-service-http-contract v2, como en application.properties. */
    private static final UsersClientProperties PROPERTIES = new UsersClientProperties(URI.create("https://gateway.test"),
            Duration.ofMillis(300), Duration.ofSeconds(2), "/api/users/profile/{id}", "users-service",
            "users.profile.read", "/api/users/by-ids", "users.directory.by-ids");
    private static final ServiceTokenGrant BY_IDS_GRANT = new ServiceTokenGrant("users-service",
            "users.directory.by-ids");
    private static final UUID ORGANIZATION = UUID.fromString("0a000000-0000-4000-8000-000000000001");
    private static final String AUTHOR = "60000000-0000-4000-8000-000000000003";
    private static final String DEACTIVATED = "60000000-0000-4000-8000-000000000004";
    private static final String MISSING = "60000000-0000-4000-8000-000000000005";
    private static final String BY_IDS_URL = "https://gateway.test/api/users/by-ids?organization_id=" + ORGANIZATION;

    @Test
    @DisplayName("INF-04: descartar filas nulas sin perder los nombres validos")
    void ignoresNullBatchRows() {
        for (String rows : List.of("[null]", "[null,{\"user_id\":\"" + AUTHOR
                + "\",\"found\":true,\"first_names\":\"Ana\",\"last_names\":\"Perez\"},null]")) {
            final RestClient.Builder builder = RestClient.builder();
            final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
            final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
            when(tokens.token(BY_IDS_GRANT.audience(), List.of(BY_IDS_GRANT.scope()), null, ORGANIZATION)).thenReturn(TOKEN);
            server.expect(requestTo(BY_IDS_URL)).andRespond(withSuccess(rows, MediaType.APPLICATION_JSON));
            assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                    .displayNamesOf(ORGANIZATION, List.of(AUTHOR)))
                    .containsExactlyInAnyOrderEntriesOf(rows.equals("[null]") ? Map.of() : Map.of(AUTHOR, "Ana Perez"));
            server.verify();
        }
    }

    @Test
    @DisplayName("HU115 CA nombre ante sospecha / THE-001: el nombre sale de first_names y last_names del perfil")
    void returnsThePublicProfileName() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(PROFILE_GRANT.audience(), List.of(PROFILE_GRANT.scope()), null,
                TestOrganizations.PRIMARY)).thenReturn(TOKEN);
        server.expect(requestTo(PROFILE_URL)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(profileJson("\"Ana\"", "\"Pérez\""), MediaType.APPLICATION_JSON));

        assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                .displayNameOf(TestOrganizations.PRIMARY, USER_ID)).contains("Ana Pérez");
        server.verify();
    }

    @Test
    @DisplayName("THE-001: sin apellido, el nombre queda solo con los nombres")
    void returnsOnlyTheFirstNamesWhenThereIsNoLastName() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(PROFILE_GRANT.audience(), List.of(PROFILE_GRANT.scope()), null,
                TestOrganizations.PRIMARY)).thenReturn(TOKEN);
        server.expect(requestTo(PROFILE_URL))
                .andRespond(withSuccess(profileJson("\" Beto \"", "null"), MediaType.APPLICATION_JSON));

        assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                .displayNameOf(TestOrganizations.PRIMARY, USER_ID)).contains("Beto");
        server.verify();
    }

    @Test
    @DisplayName("THE-001: un perfil sin nombres ni apellidos deja el nombre vacio")
    void returnsEmptyWhenTheProfileHasNoNames() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(PROFILE_GRANT.audience(), List.of(PROFILE_GRANT.scope()), null,
                TestOrganizations.PRIMARY)).thenReturn(TOKEN);
        server.expect(requestTo(PROFILE_URL))
                .andRespond(withSuccess(profileJson("\"  \"", "null"), MediaType.APPLICATION_JSON));

        assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                .displayNameOf(TestOrganizations.PRIMARY, USER_ID)).isEmpty();
        server.verify();
    }

    /**
     * La forma real de {@code ProfileResponse} de Usuarios para un servicio: estan todos los campos, y los que
     * solo completa para un ADMIN ({@code email}, {@code legajo}, {@code account_status}, {@code role},
     * {@code created_at}) llegan en null. Fuente: {@code tpi-users}
     * {@code src/main/java/ar/edu/utn/frc/tup/p4/usersservice/users/dto/ProfileResponse.java} en {@code develop}
     * ({@code fd2001c74}).
     *
     * @param firstNames el valor JSON de first_names
     * @param lastNames  el valor JSON de last_names
     * @return el cuerpo de la respuesta
     */
    private static String profileJson(final String firstNames, final String lastNames) {
        return "{\"id\":\"" + USER_ID + "\",\"public_ref\":\"ref-hu115\",\"first_names\":" + firstNames
                + ",\"last_names\":" + lastNames + ",\"github_username\":null,\"avatar_ref\":null,"
                + "\"avatar_url\":null,\"email\":null,\"legajo\":null,\"account_status\":null,\"role\":null,"
                + "\"created_at\":null}";
    }

    @Test
    @DisplayName("HU115 CA nombre ante sospecha: si Usuarios falla el perfil queda nulo")
    void returnsEmptyWhenUsersIsUnavailable() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(PROFILE_GRANT.audience(), List.of(PROFILE_GRANT.scope()), null,
                TestOrganizations.PRIMARY)).thenReturn(TOKEN);
        server.expect(requestTo(PROFILE_URL)).andRespond(withServerError());

        assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                .displayNameOf(TestOrganizations.PRIMARY, USER_ID)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("Front #1840: los nombres de varias personas salen de un solo pedido, tambien la dada de baja")
    void resolvesSeveralNamesInOneCall() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(BY_IDS_GRANT.audience(), List.of(BY_IDS_GRANT.scope()), null, ORGANIZATION))
                .thenReturn(TOKEN);
        server.expect(requestTo(BY_IDS_URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(content().json("{\"user_ids\":[\"" + AUTHOR + "\",\"" + DEACTIVATED + "\",\"" + MISSING
                        + "\"]}", JsonCompareMode.STRICT))
                .andRespond(withSuccess("[{\"user_id\":\"" + AUTHOR + "\",\"found\":true,\"first_names\":\"Ana\","
                        + "\"last_names\":\"Perez\",\"role\":\"PROFESSOR\",\"account_status\":\"ACTIVE\"},"
                        + "{\"user_id\":\"" + DEACTIVATED + "\",\"found\":true,\"first_names\":\"Beto\","
                        + "\"last_names\":null,\"account_status\":\"DEACTIVATED\"},"
                        + "{\"user_id\":\"" + MISSING + "\",\"found\":false}]", MediaType.APPLICATION_JSON));

        assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                .displayNamesOf(ORGANIZATION, List.of(AUTHOR, DEACTIVATED, AUTHOR, MISSING, "no-es-uuid")))
                .containsExactlyInAnyOrderEntriesOf(Map.of(AUTHOR, "Ana Perez", DEACTIVATED, "Beto"));
        server.verify();
    }

    @Test
    @DisplayName("Front #1840: sin el scope en Usuarios (403) los nombres quedan vacios y no se rompe nada")
    void returnsNoNamesWhenTheBatchIsDenied() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token(BY_IDS_GRANT.audience(), List.of(BY_IDS_GRANT.scope()), null, ORGANIZATION))
                .thenReturn(TOKEN);
        server.expect(requestTo(BY_IDS_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(new G01Client(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES)
                .displayNamesOf(ORGANIZATION, List.of(AUTHOR))).isEmpty();
        server.verify();
    }
}
