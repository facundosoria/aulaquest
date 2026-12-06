package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertHistoryPageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertPageQueryDto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the sort parameter of the alert histories becomes the order of the query. */
@Tag("unit")
@DisplayName("AlertSortResolver: wire sort of the alert histories to the query order")
class AlertSortResolverTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static List<String> describe(final Sort sort) {
        return sort.stream().map(order -> order.getProperty() + ":" + order.getDirection()
                + (order.getNullHandling() == Sort.NullHandling.NATIVE ? "" : ":" + order.getNullHandling()))
                .toList();
    }

    @Test
    @DisplayName("alerts without sort keeps status asc, triggeredAt desc, id desc")
    void resolveAlerts_nullOrBlank_returnsCurrentOrder() {
        // GIVEN / WHEN / THEN
        assertEquals(AlertSortResolver.ALERTS_DEFAULT, AlertSortResolver.resolveAlerts(null));
        assertEquals(AlertSortResolver.ALERTS_DEFAULT, AlertSortResolver.resolveAlerts("  "));
        assertEquals(List.of("status:ASC", "triggeredAt:DESC", "id:DESC"),
                describe(AlertSortResolver.ALERTS_DEFAULT));
    }

    @ParameterizedTest
    @CsvSource({
            "indicator,asc,indicator:ASC",
            "indicator,desc,indicator:DESC",
            "status,asc,status:ASC",
            "status,desc,status:DESC",
            "current_value,asc,currentValue:ASC",
            "current_value,desc,currentValue:DESC"})
    @DisplayName("alerts sorts by each field and direction, then triggeredAt desc and id desc")
    void resolveAlerts_eachField_requestedFieldThenTieBreak(final String field, final String direction,
                                                            final String expectedFirst) {
        // GIVEN / WHEN
        final Sort sort = AlertSortResolver.resolveAlerts(field + "," + direction);

        // THEN
        assertEquals(List.of(expectedFirst, "triggeredAt:DESC", "id:DESC"), describe(sort));
    }

    @ParameterizedTest
    @CsvSource({"triggered_at,asc,triggeredAt:ASC", "triggered_at,desc,triggeredAt:DESC"})
    @DisplayName("alerts sorted by triggered_at does not repeat it as a tie-break")
    void resolveAlerts_triggeredAt_doesNotRepeatTheInstant(final String field, final String direction,
                                                           final String expectedFirst) {
        // GIVEN / WHEN
        final Sort sort = AlertSortResolver.resolveAlerts(field + "," + direction);

        // THEN
        assertEquals(List.of(expectedFirst, "id:DESC"), describe(sort));
    }

    @ParameterizedTest
    @CsvSource({"asc,notifiedAt:ASC:NULLS_LAST", "desc,notifiedAt:DESC:NULLS_FIRST"})
    @DisplayName("alerts sorted by notified_at follows PostgreSQL: nulls last ascending, first descending")
    void resolveAlerts_notifiedAt_nullsFollowTheDirection(final String direction, final String expectedFirst) {
        // GIVEN / WHEN
        final Sort sort = AlertSortResolver.resolveAlerts("notified_at," + direction);

        // THEN
        assertEquals(List.of(expectedFirst, "triggeredAt:DESC", "id:DESC"), describe(sort));
    }

    @Test
    @DisplayName("a field without direction is ascending and case is ignored")
    void resolveAlerts_fieldOnlyAndCapitals_isAscendingAndCaseInsensitive() {
        // GIVEN / WHEN
        final Sort plain = AlertSortResolver.resolveAlerts("current_value");
        final Sort capitals = AlertSortResolver.resolveAlerts("CURRENT_VALUE,DESC");

        // THEN
        assertEquals(Sort.Direction.ASC, plain.getOrderFor("currentValue").getDirection());
        assertEquals(Sort.Direction.DESC, capitals.getOrderFor("currentValue").getDirection());
    }

    @Test
    @DisplayName("manual without sort keeps createdAt desc, id desc")
    void resolveManual_nullOrBlank_returnsCurrentOrder() {
        // GIVEN / WHEN / THEN
        assertEquals(AlertSortResolver.MANUAL_DEFAULT, AlertSortResolver.resolveManual(null));
        assertEquals(AlertSortResolver.MANUAL_DEFAULT, AlertSortResolver.resolveManual(""));
        assertEquals(List.of("createdAt:DESC", "id:DESC"), describe(AlertSortResolver.MANUAL_DEFAULT));
    }

    @ParameterizedTest
    @CsvSource({
            "title,asc,title:ASC",
            "title,desc,title:DESC",
            "notices_count,asc,noticesCount:ASC",
            "NOTICES_COUNT,DESC,noticesCount:DESC"})
    @DisplayName("manual sorts by each field and direction, then createdAt desc and id desc")
    void resolveManual_eachField_requestedFieldThenTieBreak(final String field, final String direction,
                                                            final String expectedFirst) {
        // GIVEN / WHEN
        final Sort sort = AlertSortResolver.resolveManual(field + "," + direction);

        // THEN
        assertEquals(List.of(expectedFirst, "createdAt:DESC", "id:DESC"), describe(sort));
    }

    @ParameterizedTest
    @CsvSource({"created_at,asc,createdAt:ASC", "created_at,desc,createdAt:DESC"})
    @DisplayName("manual sorted by created_at does not repeat it as a tie-break")
    void resolveManual_createdAt_doesNotRepeatTheInstant(final String field, final String direction,
                                                         final String expectedFirst) {
        // GIVEN / WHEN
        final Sort sort = AlertSortResolver.resolveManual(field + "," + direction);

        // THEN
        assertEquals(List.of(expectedFirst, "id:DESC"), describe(sort));
    }

    @ParameterizedTest
    @ValueSource(strings = {"indicator", "STATUS,DESC", "current_value,asc", "triggered_at", "notified_at,desc"})
    @DisplayName("the alerts query accepts every allowed field, in any case")
    void alertsQuery_allowedValues_pass(final String sort) {
        // GIVEN
        final AlertHistoryPageQueryDto query = new AlertHistoryPageQueryDto();
        query.setSort(sort);

        // WHEN / THEN
        assertTrue(validator.validate(query).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "notices_count", "course_id", "status,up", "status,asc,desc", "status;desc"})
    @DisplayName("the alerts query rejects any other field or direction")
    void alertsQuery_otherValues_fail(final String sort) {
        // GIVEN
        final AlertHistoryPageQueryDto query = new AlertHistoryPageQueryDto();
        query.setSort(sort);

        // WHEN / THEN
        assertFalse(validator.validate(query).isEmpty());
    }

    @Test
    @DisplayName("the alerts query without sort or with a blank sort is valid")
    void alertsQuery_noSort_passes() {
        // GIVEN
        final AlertHistoryPageQueryDto query = new AlertHistoryPageQueryDto();

        // WHEN / THEN
        assertTrue(validator.validate(query).isEmpty());
        query.setSort("");
        assertTrue(validator.validate(query).isEmpty());
        query.setSort("  ");
        assertTrue(validator.validate(query).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "NOTICES_COUNT,desc", "created_at,asc"})
    @DisplayName("the manual query accepts every allowed field, in any case")
    void manualQuery_allowedValues_pass(final String sort) {
        // GIVEN
        final ManualAlertPageQueryDto query = new ManualAlertPageQueryDto();
        query.setSort(sort);

        // WHEN / THEN
        assertTrue(validator.validate(query).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"indicator", "status", "current_value", "notified_at", "title,sideways"})
    @DisplayName("the manual query rejects the fields of the other history and bad directions")
    void manualQuery_otherValues_fail(final String sort) {
        // GIVEN
        final ManualAlertPageQueryDto query = new ManualAlertPageQueryDto();
        query.setSort(sort);

        // WHEN / THEN
        assertFalse(validator.validate(query).isEmpty());
    }
}

