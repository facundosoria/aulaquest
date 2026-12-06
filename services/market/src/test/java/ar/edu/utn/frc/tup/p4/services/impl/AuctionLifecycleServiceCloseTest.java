package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit coverage of the manual close use case: authorization first, then body, then the closing (US-8397). */
@ExtendWith(MockitoExtension.class)
@DisplayName("Manual close of an auction (US-8397)")
class AuctionLifecycleServiceCloseTest {

    private static final Set<UserRole> ROLES = Set.of(UserRole.PROFESSOR);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Mock private AuctionLaunchService launchRules;
    @Mock private AuctionLifecycleWriter writer;
    @Mock private AuctionScheduleValidator scheduleRules;
    @Mock private AuctionClosureWriter closureWriter;
    @Mock private AuctionResponseDto response;

    private AuctionLifecycleService service() {
        return new AuctionLifecycleService(launchRules, writer, closureWriter, scheduleRules);
    }

    @Test
    void close_should_delegateTheClosingWithTheVersion_afterAuthorizing() {
        UUID id = UUID.randomUUID();
        when(closureWriter.closeManually(ORG_A, "c1", id, 3L)).thenReturn(response);

        assertThat(service().close(ORG_A, "c1", id, "prof-1", ROLES, body("{\"version\":3}"))).isSameAs(response);

        verify(launchRules).authorizeWrite("c1", "prof-1", ROLES);
    }

    @Test
    void close_should_notTouchTheAuction_when_writeAccessIsDenied() {
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(launchRules).authorizeWrite("c1", "prof-1", ROLES);

        assertThatThrownBy(() -> service().close(ORG_A, "c1", UUID.randomUUID(), "prof-1", ROLES,
                body("{\"version\":0}"))).isInstanceOf(ProfessorReadOnlyException.class);

        verifyNoInteractions(closureWriter);
    }

    @Test
    void close_should_rejectMissingVersion_andUnknownFields_withoutClosing() {
        assertThatThrownBy(() -> service().close(ORG_A, "c1", UUID.randomUUID(), "prof-1", ROLES, body("{}")))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service().close(ORG_A, "c1", UUID.randomUUID(), "prof-1", ROLES,
                body("{\"version\":1,\"status\":\"CLOSED\"}"))).isInstanceOf(InvalidRequestException.class);

        verifyNoInteractions(closureWriter);
    }

    private static JsonNode body(String json) {
        return JSON.readTree(json);
    }
}
