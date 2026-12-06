package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Direct unit tests for {@link PurchaseOrderMapper}: the wire-status
 * mapping (AD11/N4) and the {@code Long id -> String orderId}/
 * {@code sseStreamUrl} conversions (AD2).
 */
class PurchaseOrderMapperTest {

    private static final String PRIVATE_PATH = "/api/market";

    private final PurchaseOrderMapper mapper = new PurchaseOrderMapper(PRIVATE_PATH);

    @Test
    @DisplayName("toWireStatus: CREATED maps to the wire label PROCESSING (AD11/N4)")
    void toWireStatus_shouldMapCreatedToProcessing() {
        assertEquals("PROCESSING", mapper.toWireStatus(OrderStatus.CREATED));
    }

    @Test
    @DisplayName("toWireStatus: every other status maps to its own name()")
    void toWireStatus_shouldMapOtherStatusesToTheirName() {
        for (OrderStatus status : OrderStatus.values()) {
            if (status == OrderStatus.CREATED) {
                continue;
            }
            assertEquals(status.name(), mapper.toWireStatus(status));
        }
    }

    @Test
    @DisplayName("toResponse: maps Long id -> String orderId and builds sseStreamUrl from the injected private path")
    void toResponse_shouldMapIdAndBuildSseStreamUrl() {
        LocalDateTime now = LocalDateTime.now();
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .courseId("COURSE_PROG4_2026")
                .studentId("usr-student-001")
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .idempotencyKey("idemp-1234")
                .status(OrderStatus.CREATED)
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();

        PurchaseOrderResponseDto dto = mapper.toResponse(order);

        assertEquals("42", dto.getOrderId());
        assertEquals("PROCESSING", dto.getStatus());
        assertEquals("COURSE_PROG4_2026", dto.getCourseId());
        assertEquals(7L, dto.getOfferId());
        assertEquals("/api/market/orders/stream/42", dto.getSseStreamUrl());
        assertEquals(now, dto.getCreatedAt());
    }

    @Test
    @DisplayName("toResponse: a direct order says DIRECT and has no chest (US-12004 T04)")
    void toResponse_shouldSayDirect_forADirectOrder() {
        OrderEntity order = OrderEntity.builder().id(42L).offerId(7L).status(OrderStatus.CREATED).build();

        PurchaseOrderResponseDto dto = mapper.toResponse(order);

        assertEquals(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.DIRECT, dto.getOrderKind());
        assertEquals(null, dto.getChestId());
    }

    @Test
    @DisplayName("toResponse: a chest order says CHEST with its chest and no offer (US-12004 T04)")
    void toResponse_shouldSayChest_forAChestOrder() {
        OrderEntity order = OrderEntity.builder().id(43L).orderKind(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST)
                .chestId(9L).status(OrderStatus.CREATED).build();

        PurchaseOrderResponseDto dto = mapper.toResponse(order);

        assertEquals(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST, dto.getOrderKind());
        assertEquals(9L, dto.getChestId());
        assertEquals(null, dto.getOfferId());
    }
}
