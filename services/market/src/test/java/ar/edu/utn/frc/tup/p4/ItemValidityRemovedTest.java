package ar.edu.utn.frc.tup.p4;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-5225 T04 (Task #5229): guard so the discarded item validity field does not come back to
 * the entity or to the publish and management DTOs.
 */
@DisplayName("US-5225 T04: itemValidityDays no existe en la entidad ni en los DTO de gestión")
class ItemValidityRemovedTest {

    @ParameterizedTest(name = "{0}")
    @ValueSource(classes = {
            CourseCatalogOfferEntity.class,
            CatalogOfferPublishDto.class,
            CourseCatalogManageDto.class
    })
    @DisplayName("la clase no declara ningún campo itemValidityDays")
    void classDeclaresNoItemValidityField(Class<?> type) {
        List<String> fieldNames = Arrays.stream(type.getDeclaredFields()).map(Field::getName).toList();

        assertThat(fieldNames).doesNotContain("itemValidityDays");
    }
}
