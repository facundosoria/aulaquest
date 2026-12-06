package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

/**
 * US-7697 T01: a {@code LIFE} order confirms its hold inside TX-A, so a failed
 * confirmation rolls back the {@code ITEM_PROVISIONED} transition against the
 * real transaction manager and H2, and the order stays at {@code HOLD_GRANTED}.
 */
@SpringBootTest
@DisplayName("item-provisioning: a failed LIFE confirmation rolls back TX-A")
class OrderItemProvisionLifeConfirmRollbackIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoSpyBean
    private OrderConfirmationService orderConfirmationService;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    @Test
    @DisplayName("requestProvision: confirmOrder throws for a LIFE order -> the order stays HOLD_GRANTED")
    void requestProvision_shouldLeaveLifeOrderAtHoldGranted_whenConfirmFails() {
        Long offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID).templateId("tmpl-life").itemType(ItemType.LIFE)
                .customName("Vida").coinPrice(100).active(true).deleted(false)
                .build()).getId();
        OrderEntity order = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID).studentId("usr-student-001").offerId(offerId)
                .appliedPrice(new BigDecimal("100.00")).status(OrderStatus.HOLD_GRANTED).holdId("hold-life-rollback")
                .idempotencyKey("idemp-life-rollback-" + System.nanoTime()).deleted(false)
                .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now())
                .build());
        doThrow(new IllegalStateException("forced confirm failure"))
                .when(orderConfirmationService).confirmOrder(anyLong());

        assertThatThrownBy(() -> orderItemProvisionService.requestProvision(order.getId()))
                .hasMessage("forced confirm failure");

        assertThat(orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.HOLD_GRANTED);
    }
}
