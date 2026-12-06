package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

/** The bridge reads both sources, never trusts an unowned skin and takes the student from the session. */
class RobotSkinServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final String ATTEMPT = "attempt-1";
    private static final SessionPrincipal PRINCIPAL = new SessionPrincipal(UUID.randomUUID(), ATTEMPT, "student-1",
            "key", "spki", Set.of(SessionScope.INGEST));

    private final RobotSkinRoadmapPort roadmap = mock(RobotSkinRoadmapPort.class);
    private final RobotSkinMarketPort market = mock(RobotSkinMarketPort.class);
    private final PersistedOrganizationLookup organizations = mock(PersistedOrganizationLookup.class);
    private RobotSkinService service;

    @BeforeEach
    void setUp() {
        service = new RobotSkinService(roadmap, market, organizations);
        when(organizations.ofAttempt(ATTEMPT)).thenReturn(Optional.of(ORGANIZATION));
    }

    @Test
    void showsTheEquippedAndTheOwnedSkins() {
        when(roadmap.equipped("student-1", ORGANIZATION)).thenReturn("ROBOT_SKIN_RED");
        when(market.owned("student-1", ORGANIZATION)).thenReturn(List.of("ROBOT_SKIN_RED", "ROBOT_SKIN_GOLD"));

        RobotSkinSelection selection = service.selection(PRINCIPAL);

        assertThat(selection.equipped()).isEqualTo(RobotSkin.ROBOT_SKIN_RED);
        assertThat(selection.owned()).containsExactly(RobotSkin.ROBOT_SKIN_RED, RobotSkin.ROBOT_SKIN_GOLD);
        assertThat(selection.defaultSkin()).isEqualTo(RobotSkin.ROBOT_SKIN_BLUE);
    }

    @Test
    void aLostSkinFallsBackToBlueWithoutWritingAnything() {
        when(roadmap.equipped("student-1", ORGANIZATION)).thenReturn("ROBOT_SKIN_GOLD");
        when(market.owned("student-1", ORGANIZATION)).thenReturn(List.of("ROBOT_SKIN_RED"));

        assertThat(service.selection(PRINCIPAL).equipped()).isEqualTo(RobotSkin.ROBOT_SKIN_BLUE);
        verify(roadmap, never()).equip(any(), any(), any());
    }

    @Test
    void blueIsEquippedWithoutBeingOwned() {
        when(roadmap.equipped("student-1", ORGANIZATION)).thenReturn("ROBOT_SKIN_BLUE");
        when(market.owned("student-1", ORGANIZATION)).thenReturn(List.of());

        assertThat(service.selection(PRINCIPAL).equipped()).isEqualTo(RobotSkin.ROBOT_SKIN_BLUE);
    }

    @Test
    void unknownIdentifiersFromThePeersAreIgnored() {
        when(roadmap.equipped("student-1", ORGANIZATION)).thenReturn("SOMETHING_NEW");
        when(market.owned("student-1", ORGANIZATION)).thenReturn(List.of("SOMETHING_NEW", "ROBOT_SKIN_BLUE",
                "ROBOT_SKIN_SILVER", "ROBOT_SKIN_SILVER"));

        RobotSkinSelection selection = service.selection(PRINCIPAL);

        assertThat(selection.equipped()).isEqualTo(RobotSkin.ROBOT_SKIN_BLUE);
        assertThat(selection.owned()).containsExactly(RobotSkin.ROBOT_SKIN_SILVER);
    }

    @Test
    void aFailingRoadmapMakesTheReadUnavailable() {
        when(market.owned("student-1", ORGANIZATION)).thenReturn(List.of());
        when(roadmap.equipped("student-1", ORGANIZATION))
                .thenThrow(new RobotSkinUnavailableException("down", null));

        assertThatThrownBy(() -> service.selection(PRINCIPAL)).isInstanceOf(RobotSkinUnavailableException.class);
    }

    @Test
    void aFailingMarketMakesTheReadUnavailable() {
        when(market.owned("student-1", ORGANIZATION)).thenThrow(new RobotSkinUnavailableException("down", null));

        assertThatThrownBy(() -> service.selection(PRINCIPAL)).isInstanceOf(RobotSkinUnavailableException.class);
    }

    @Test
    void equipsThroughTheRoadmapWithTheStudentOfTheSession() {
        assertThat(service.equip(PRINCIPAL, "ROBOT_SKIN_GOLD")).isEqualTo(RobotSkin.ROBOT_SKIN_GOLD);

        verify(roadmap).equip("student-1", ORGANIZATION, RobotSkin.ROBOT_SKIN_GOLD);
    }

    @Test
    void anUnknownSkinIsRefusedBeforeCallingTheRoadmap() {
        assertThatThrownBy(() -> service.equip(PRINCIPAL, "ROBOT_SKIN_PINK"))
                .isInstanceOf(UnknownRobotSkinException.class);
        assertThatThrownBy(() -> service.equip(PRINCIPAL, null)).isInstanceOf(UnknownRobotSkinException.class);
        verify(roadmap, never()).equip(any(), any(), any());
    }

    @Test
    void anAttemptWithoutOrganizationIsUnavailableAndCallsNothing() {
        when(organizations.ofAttempt(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.selection(PRINCIPAL)).isInstanceOf(RobotSkinUnavailableException.class);
        assertThatThrownBy(() -> service.equip(PRINCIPAL, "ROBOT_SKIN_RED"))
                .isInstanceOf(RobotSkinUnavailableException.class);
        verify(roadmap, never()).equip(any(), any(), any());
    }
}
