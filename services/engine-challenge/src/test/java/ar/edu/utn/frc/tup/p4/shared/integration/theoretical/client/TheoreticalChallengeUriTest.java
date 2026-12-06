package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

/** Tema 04 URIs keep a template with the organization scope, so client metrics never carry ids. */
@DisplayName("TheoreticalChallengeUri")
class TheoreticalChallengeUriTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CHALLENGE = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @Test
    @DisplayName("the template keeps the route and adds the organization as a query variable")
    void templateAddsTheOrganizationVariable() {
        assertThat(TheoreticalChallengeUri.template("/content/{id}"))
                .isEqualTo("/content/{id}?organization_id={organizationId}");
    }

    @Test
    @DisplayName("a route that already has a query gets the organization appended")
    void templateAppendsToAnExistingQuery() {
        assertThat(TheoreticalChallengeUri.template("/attempts?mode={mode}"))
                .isEqualTo("/attempts?mode={mode}&organization_id={organizationId}");
    }

    @Test
    @DisplayName("the template itself never contains an id")
    void templateHasNoIds() {
        assertThat(TheoreticalChallengeUri.template("/content/{id}"))
                .doesNotContain(CHALLENGE.toString())
                .doesNotContain(ORGANIZATION.toString());
    }

    @Test
    @DisplayName("the variables keep the path ones first and the organization last")
    void variablesPutTheOrganizationLast() {
        assertThat(TheoreticalChallengeUri.variables(ORGANIZATION, CHALLENGE))
                .containsExactly(CHALLENGE, ORGANIZATION);
    }

    @Test
    @DisplayName("a route without path variables only carries the organization")
    void variablesWithoutPathVariables() {
        assertThat(TheoreticalChallengeUri.variables(ORGANIZATION)).containsExactly(ORGANIZATION);
    }

    @Test
    @DisplayName("template and variables expand to the same request Tema 04 already received")
    void expandsToTheScopedRequest() {
        URI uri = UriComponentsBuilder.fromUriString(TheoreticalChallengeUri.template("/content/{id}"))
                .buildAndExpand(TheoreticalChallengeUri.variables(ORGANIZATION, CHALLENGE))
                .toUri();

        assertThat(uri.getPath()).isEqualTo("/content/" + CHALLENGE);
        assertThat(uri.getQuery()).isEqualTo("organization_id=" + ORGANIZATION);
    }

    @Test
    @DisplayName("a call without organization is refused before any request")
    void missingOrganizationIsRefused() {
        assertThatThrownBy(() -> TheoreticalChallengeUri.variables(null, CHALLENGE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("organizationId");
    }
}
