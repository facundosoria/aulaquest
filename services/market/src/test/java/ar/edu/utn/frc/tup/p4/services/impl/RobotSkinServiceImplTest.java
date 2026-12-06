package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.RobotSkinAlreadyOwnedException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("RobotSkinServiceImpl: ownership of the robot skins")
class RobotSkinServiceImplTest {

    private static final String STUDENT = "usr-student-001";

    @Mock
    private OrderRepository orderRepository;

    private RobotSkinServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new RobotSkinServiceImpl(orderRepository);
    }

    @Test
    @DisplayName("Owned skins are those of CONFIRMED orders, listed cheapest first, and never include the blue one")
    void ownedSkinsOnlyConfirmedAndOrdered() {
        when(orderRepository.findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), any(), any()))
                .thenReturn(List.of("tpl-skin-robot-gold", "tpl-skin-robot-red"));

        List<String> owned = service.ownedSkins(TestOrganizations.ORG_A, STUDENT);

        assertThat(owned).containsExactly("ROBOT_SKIN_RED", "ROBOT_SKIN_GOLD");
        ArgumentCaptor<Collection<OrderStatus>> statuses = ArgumentCaptor.captor();
        verify(orderRepository).findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), statuses.capture(),
                any());
        assertThat(statuses.getValue()).containsExactly(OrderStatus.CONFIRMED);
    }


    @Test
    @DisplayName("The id is trimmed like the one stored with the order, so ' student ' finds the skins of 'student'")
    void ownedSkinsTrimTheStudentId() {
        when(orderRepository.findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), any(), any()))
                .thenReturn(List.of("tpl-skin-robot-red"));

        assertThat(service.ownedSkins(TestOrganizations.ORG_A, "  " + STUDENT + " ")).containsExactly("ROBOT_SKIN_RED");
    }

    @Test
    @DisplayName("A student without skin orders owns nothing")
    void ownsNothing() {
        when(orderRepository.findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), any(), any()))
                .thenReturn(List.of());

        assertThat(service.ownedSkins(TestOrganizations.ORG_A, STUDENT)).isEmpty();
    }

    @Test
    @DisplayName("Buying a skin already owned or in flight is rejected with the stable code and a clear message")
    void rejectsOwnedOrInFlight() {
        when(orderRepository.findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), any(),
                eq(List.of("tpl-skin-robot-silver")))).thenReturn(List.of("tpl-skin-robot-silver"));

        assertThatThrownBy(() -> service.requireNotOwnedNorInFlight(TestOrganizations.ORG_A, STUDENT,
                "tpl-skin-robot-silver"))
                .isInstanceOfSatisfying(RobotSkinAlreadyOwnedException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_ROBOT_SKIN_ALREADY_OWNED);
                    assertThat(ex.getMessage()).isEqualTo("Ya tenés esta skin.");
                    assertThat(ex.getParams()).containsEntry("skinId", "ROBOT_SKIN_SILVER");
                });

        ArgumentCaptor<Collection<OrderStatus>> statuses = ArgumentCaptor.captor();
        verify(orderRepository).findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), statuses.capture(),
                any());
        assertThat(statuses.getValue()).contains(OrderStatus.CONFIRMED, OrderStatus.CREATED,
                OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
                OrderStatus.ITEM_PROVISIONED).doesNotContain(OrderStatus.CANCELLED, OrderStatus.REJECTED);
    }

    @Test
    @DisplayName("A first purchase of the skin passes")
    void allowsAFirstPurchase() {
        when(orderRepository.findRobotSkinTemplateIds(eq(TestOrganizations.ORG_A), eq(STUDENT), any(), any()))
                .thenReturn(List.of());

        service.requireNotOwnedNorInFlight(TestOrganizations.ORG_A, STUDENT, "tpl-skin-robot-red");
    }

    @Test
    @DisplayName("Any other template (or none) is never looked up")
    void ignoresNonSkinTemplates() {
        service.requireNotOwnedNorInFlight(TestOrganizations.ORG_A, STUDENT, "tpl-shield-base");
        service.requireNotOwnedNorInFlight(TestOrganizations.ORG_A, STUDENT, null);

        verifyNoInteractions(orderRepository);
    }
}
