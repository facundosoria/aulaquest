package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards history content and legacy items across constructor variants. */
@Tag("unit")
class AlertPageDtoTest {

    @Test
    void pageConstructor_contentPresent_preservesAliasesAndMetadata() {
        // GIVEN
        final List<String> rows = List.of("alert");

        // WHEN
        final AlertPageDto<String> page = new AlertPageDto<>(rows, 1, 2, 5);

        // THEN
        assertSame(rows, page.getContent());
        assertSame(rows, page.getItems());
        assertEquals(1, page.getPage());
        assertEquals(2, page.getSize());
        assertEquals(5, page.getTotalElements());
        assertEquals(3, page.getTotalPages());
    }

    @Test
    void pageConstructor_nullContentAndZeroSize_returnsEmptyAliases() {
        // GIVEN / WHEN
        final AlertPageDto<String> page = new AlertPageDto<>(null, 0, 0, 0);

        // THEN
        assertTrue(page.getContent().isEmpty());
        assertTrue(page.getItems().isEmpty());
        assertEquals(0, page.getTotalPages());
    }

    @Test
    void constructors_legacyBuilderAndEmptyDefaults_preserveContent() {
        // GIVEN
        final List<String> rows = List.of("legacy");

        // WHEN
        final AlertPageDto<String> legacy = AlertPageDto.<String>builder().items(rows).build();
        final AlertPageDto<String> empty = AlertPageDto.<String>builder().build();
        final AlertPageDto<String> noArgs = new AlertPageDto<>();

        // THEN
        assertSame(rows, legacy.getContent());
        assertSame(rows, legacy.getItems());
        assertTrue(empty.getContent().isEmpty());
        assertTrue(empty.getItems().isEmpty());
        assertTrue(noArgs.getContent().isEmpty());
        assertTrue(noArgs.getItems().isEmpty());
    }
}
