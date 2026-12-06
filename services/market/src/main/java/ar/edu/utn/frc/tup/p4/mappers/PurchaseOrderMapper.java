package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Hand-written {@code @Component} mapper (mirrors
 * {@code OfferConfigurationMapper}; never {@code ModelMapper}) owning the
 * {@code Long id -> String orderId} conversion, the wire-status mapping
 * (AD11/N4), and the {@code sseStreamUrl} construction (AD2).
 */
@Component
public class PurchaseOrderMapper {

    /**
     * Wire-response label for a persisted {@code CREATED} order (P4).
     */
    private static final String WIRE_STATUS_PROCESSING = "PROCESSING";

    /**
     * Informational message returned on successful order creation.
     */
    private static final String CREATED_MESSAGE = "Orden creada correctamente.";

    /**
     * Configured private API base path, used to build {@code sseStreamUrl}.
     */
    private final String privatePath;

    /**
     * Constructs the mapper with the configured private API base path.
     *
     * @param apiPrivatePath value of {@code app.api.private-path}
     */
    public PurchaseOrderMapper(@Value("${app.api.private-path:/api/market}") String apiPrivatePath) {
        this.privatePath = apiPrivatePath;
    }

    /**
     * Maps a persisted order to its response DTO.
     *
     * @param order persisted order entity
     * @return the mapped response DTO, or {@code null} when {@code order} is
     *     {@code null}
     */
    public PurchaseOrderResponseDto toResponse(OrderEntity order) {
        if (order == null) {
            return null;
        }
        String orderId = String.valueOf(order.getId());
        return PurchaseOrderResponseDto.builder()
                .orderId(orderId)
                .orderRef(order.getOrderRef())
                .status(toWireStatus(order.getStatus()))
                .courseId(order.getCourseId())
                .offerId(order.getOfferId())
                .orderKind(order.getOrderKind())
                .chestId(order.getChestId())
                .message(CREATED_MESSAGE)
                .code(MarketErrorCode.MARKET_ORDER_CREATED)
                .sseStreamUrl(buildSseStreamUrl(orderId))
                .createdAt(order.getCreatedAt())
                .build();
    }

    /**
     * Maps a persisted {@link OrderStatus} to its wire-response label
     * (AD11/N4): {@code CREATED} becomes {@code "PROCESSING"}; every other
     * status is reported as its own {@link OrderStatus#name()}.
     *
     * @param status persisted order status
     * @return the wire-response label
     */
    public String toWireStatus(OrderStatus status) {
        if (status == OrderStatus.CREATED) {
            return WIRE_STATUS_PROCESSING;
        }
        return status.name();
    }

    /**
     * Builds the SSE progress-stream URL for the given persisted order id.
     *
     * @param orderId persisted order id as a string
     * @return the stream URL, rooted at the injected private API path
     */
    private String buildSseStreamUrl(String orderId) {
        return privatePath + "/orders/stream/" + orderId;
    }
}
