package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PracticalPublicationFreezeTest {

    private static final UUID CHALLENGE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID OPERATION = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000001");
    private static final CurrentUser EDITOR =
            new CurrentUser(UUID.fromString("cccccccc-0000-0000-0000-000000000001"), false,
                    TestOrganizations.TEST_ORGANIZATION);

    private final ChallengeAccess access = mock(ChallengeAccess.class);
    private final PublicationFreezeOrchestrator orchestrator = mock(PublicationFreezeOrchestrator.class);
    private final PracticalPublicationFreeze freezes = new PracticalPublicationFreeze(access, orchestrator);

    @Test
    void anOwnerFreezesAndReceivesTheOpaquePublicationIdentity() {
        when(orchestrator.freeze(CHALLENGE, OPERATION, EDITOR.id(), EDITOR.organizationId())).thenReturn(
                new PublicationFreezeOrchestrator.Result(PublicationRevisionStatus.CONFIRMED, "pub-1", "rev-1",
                        List.of()));

        PublicationFreezeResponse response = freezes.freeze(CHALLENGE, OPERATION, EDITOR);

        assertThat(response).isEqualTo(new PublicationFreezeResponse("CONFIRMED", "pub-1", "rev-1", List.of()));
        verify(access).writable(CHALLENGE, EDITOR);
    }

    @Test
    void aCallerWhoDoesNotOwnTheChallengeNeverReachesThePeer() {
        when(access.writable(CHALLENGE, EDITOR)).thenThrow(new ChallengeNotFoundException(CHALLENGE));

        assertThatThrownBy(() -> freezes.freeze(CHALLENGE, OPERATION, EDITOR))
                .isInstanceOf(ChallengeNotFoundException.class);
        verify(orchestrator, never()).freeze(CHALLENGE, OPERATION, EDITOR.id(), EDITOR.organizationId());
    }
}
