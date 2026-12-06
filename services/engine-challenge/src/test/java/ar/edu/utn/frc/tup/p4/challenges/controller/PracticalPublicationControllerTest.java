package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.service.PracticalPublicationFreeze;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class PracticalPublicationControllerTest {

    private static final UUID USER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OPERATION = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final PracticalPublicationFreeze freezes = mock(PracticalPublicationFreeze.class);
    private final PracticalPublicationController controller = new PracticalPublicationController(freezes);

    private ResponseEntity<PublicationFreezeResponse> answer(String status) {
        when(freezes.freeze(CHALLENGE, OPERATION, new CurrentUser(USER, false, TestOrganizations.TEST_ORGANIZATION)))
                .thenReturn(new PublicationFreezeResponse(status, null, null, List.of()));
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                USER.toString(), "n/a", List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR")));
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return controller.freeze(CHALLENGE, new PublicationFreezeRequest(OPERATION), authentication);
    }

    @Test
    void statusCodeFollowsTheJournalState() {
        assertThat(answer("CONFIRMED").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(answer("FROZEN_PENDING").getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(answer("REJECTED").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(answer("SUPERSEDED").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void wireNamesAreSnakeCase() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(
                new PublicationFreezeResponse("CONFIRMED", "pub-1", "rev-1", List.of()));

        assertThat(json).contains("\"publication_id\":\"pub-1\"", "\"publication_revision\":\"rev-1\"");
        assertThat(mapper.readValue("{\"operation_id\":\"" + OPERATION + "\"}", PublicationFreezeRequest.class)
                .operationId()).isEqualTo(OPERATION);
    }
}
