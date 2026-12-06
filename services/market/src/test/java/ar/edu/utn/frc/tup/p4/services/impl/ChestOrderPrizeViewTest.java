package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * When the drawn prize of a chest order is shown (US-12004 T04 / Task #12019, CA6): to the student
 * only once the order is {@code CONFIRMED}, to a privileged reader always, and never for a direct
 * order.
 */
@ExtendWith(MockitoExtension.class)
class ChestOrderPrizeViewTest {

    @Mock
    private ChestOrderDrawRepository drawRepository;

    private ChestOrderPrizeView view;

    @BeforeEach
    void setUp() {
        view = new ChestOrderPrizeView(new ChestOrderPrizes(drawRepository));
        lenient().when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, 42L)).thenReturn(Optional.of(ChestOrderDrawEntity.builder()
                .id(9L).orderId(42L).chestId(7L).rewardId(31L).chestName("Cofre").rewardName("Escudo épico")
                .rarity(ChestRarity.EPIC).itemValue(40).itemSnapshot(AuctionItemSnapshot.builder()
                        .templateId("TPL").itemName("Escudo épico").itemType(ItemType.SHIELD).charges(3)
                        .iconShape(4).iconVariant("amber").build())
                .build()));
    }

    private static OrderEntity chestOrderAt(OrderStatus status) {
        return OrderEntity.builder().id(42L).organizationId(ORG_A).orderKind(OrderKind.CHEST).chestId(7L).status(status).build();
    }

    @Test
    @DisplayName("A CONFIRMED chest order shows its prize to the student")
    void confirmed_should_showThePrize() {
        OrderChestRewardDto prize = view.visiblePrize(chestOrderAt(OrderStatus.CONFIRMED), false);

        assertThat(prize).isNotNull();
        assertThat(prize.getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(prize.getRewardName()).isEqualTo("Escudo épico");
        assertThat(prize.getCharges()).isEqualTo(3);
        assertThat(prize.getIconShape()).isEqualTo(4);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "CONFIRMED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("In any other status the student sees no prize, and the draw is not even read")
    void notConfirmed_should_hideThePrizeFromTheStudent(OrderStatus status) {
        assertThat(view.visiblePrize(chestOrderAt(status), false)).isNull();
        verifyNoInteractions(drawRepository);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CREATED", "HOLD_GRANTED", "ITEM_PROVISION_REQUESTED",
            "CANCELLED", "CONFIRMED"})
    @DisplayName("A privileged reader sees the prize in every status")
    void privileged_should_alwaysSeeThePrize(OrderStatus status) {
        assertThat(view.visiblePrize(chestOrderAt(status), true)).isNotNull();
    }

    @Test
    @DisplayName("A direct order never has a drawn prize")
    void directOrder_should_haveNoPrize() {
        OrderEntity direct = OrderEntity.builder().id(42L).organizationId(ORG_A).offerId(5L).status(OrderStatus.CONFIRMED).build();

        assertThat(view.visiblePrize(direct, true)).isNull();
        verifyNoInteractions(drawRepository);
    }

    @Test
    @DisplayName("A chest order whose draw is missing shows no prize")
    void missingDraw_should_showNoPrize() {
        OrderEntity order = OrderEntity.builder().id(43L).organizationId(ORG_A).orderKind(OrderKind.CHEST).chestId(7L)
                .status(OrderStatus.CONFIRMED).build();

        assertThat(view.visiblePrize(order, false)).isNull();
    }
}
