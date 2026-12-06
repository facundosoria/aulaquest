package ar.edu.utn.frc.tup.p4.dtos.sales;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto.PageMetadataDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One page of the purchase history of a course, with the totals and the
 * facets of the whole filtered set.
 *
 * @param content confirmed orders of the page
 * @param page page metadata, as in {@code PageResponseDto}
 * @param totals totals of the whole filtered set
 * @param facets buyers and items of the period, for the filters
 */
@Schema(description = "Historial de compras confirmadas de un curso")
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // the wire names of the totals repeat across the nested records
public record CourseSalesHistoryDto(
        @JsonProperty("content") List<Order> content,
        @JsonProperty("page") PageMetadataDto page,
        @JsonProperty("totals") Totals totals,
        @JsonProperty("facets") Facets facets) {

    /**
     * One confirmed order.
     *
     * @param orderId order identifier
     * @param orderRef canonical order reference
     * @param studentId buyer
     * @param displayName buyer name from the Cursos roster, or {@code null}
     * @param orderKind direct or chest purchase
     * @param offerId offer bought, {@code null} for a chest order
     * @param chestId chest bought, {@code null} for a direct order
     * @param itemName name stored on the order
     * @param itemType item type, {@code null} for a chest order
     * @param units units bought
     * @param coinsSpent coins paid
     * @param purchasedAt moment the order was created, as an instant
     */
    @Schema(description = "Compra confirmada")
    public record Order(
            @JsonProperty("order_id") @Schema(example = "123") Long orderId,
            @JsonProperty("order_ref") @Schema(example = "9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77") UUID orderRef,
            @JsonProperty("student_id") @Schema(example = "u-123") String studentId,
            @JsonProperty("display_name") @Schema(example = "Ana Pérez", nullable = true) String displayName,
            @JsonProperty("order_kind") @Schema(example = "DIRECT") OrderKind orderKind,
            @JsonProperty("offer_id") @Schema(example = "5", nullable = true) Long offerId,
            @JsonProperty("chest_id") @Schema(example = "null", nullable = true) Long chestId,
            @JsonProperty("item_name") @Schema(example = "Poción duplicadora de monedas") String itemName,
            @JsonProperty("item_type") @Schema(example = "BOOST_COINS", nullable = true) ItemType itemType,
            @JsonProperty("units") @Schema(example = "1") long units,
            @JsonProperty("coins_spent") @Schema(example = "50.00") BigDecimal coinsSpent,
            @JsonProperty("purchased_at") @Schema(example = "2026-10-30T14:05:12Z") Instant purchasedAt) {
    }

    /**
     * Totals of a set of orders.
     *
     * @param orders number of orders
     * @param units sum of the units
     * @param coinsSpent sum of the coins paid
     */
    @Schema(description = "Totales del conjunto filtrado")
    public record Totals(
            @JsonProperty("orders") long orders,
            @JsonProperty("units") long units,
            @JsonProperty("coins_spent") BigDecimal coinsSpent) {
    }

    /**
     * Buyers and items of the period.
     *
     * @param students every buyer, ignoring the student filter
     * @param items every item bought, ignoring the offer and chest filters
     */
    @Schema(description = "Facetas para los filtros por persona y por ítem")
    public record Facets(
            @JsonProperty("students") List<StudentFacet> students,
            @JsonProperty("items") List<ItemFacet> items) {
    }

    /**
     * Totals of one buyer.
     *
     * @param studentId buyer
     * @param displayName buyer name, or {@code null}
     * @param orders number of orders
     * @param units sum of the units
     * @param coinsSpent sum of the coins paid
     */
    @Schema(description = "Totales de un comprador")
    public record StudentFacet(
            @JsonProperty("student_id") String studentId,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("orders") long orders,
            @JsonProperty("units") long units,
            @JsonProperty("coins_spent") BigDecimal coinsSpent) {
    }

    /**
     * Totals of one offer or chest.
     *
     * @param orderKind direct or chest purchase
     * @param offerId offer, {@code null} for a chest
     * @param chestId chest, {@code null} for an offer
     * @param itemName name stored on its latest order
     * @param orders number of orders
     * @param units sum of the units
     * @param coinsSpent sum of the coins paid
     */
    @Schema(description = "Totales de una oferta o un cofre")
    public record ItemFacet(
            @JsonProperty("order_kind") OrderKind orderKind,
            @JsonProperty("offer_id") Long offerId,
            @JsonProperty("chest_id") Long chestId,
            @JsonProperty("item_name") String itemName,
            @JsonProperty("orders") long orders,
            @JsonProperty("units") long units,
            @JsonProperty("coins_spent") BigDecimal coinsSpent) {
    }
}
