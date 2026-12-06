package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CatalogDataInitializer}.
 */
@ExtendWith(MockitoExtension.class)
class CatalogDataInitializerTest {

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Captor
    private ArgumentCaptor<List<CourseCatalogOfferEntity>> offersCaptor;

    private CatalogDataInitializer initializer;

    @BeforeEach
    void setUp() {
        initializer = new CatalogDataInitializer(offerRepository);
        ReflectionTestUtils.setField(initializer, "seedOrganizationId", TestOrganizations.ORG_A.toString());
    }

    @Test
    @DisplayName("When database is completely empty, seeds base and placeholder offers")
    void run_emptyDatabase_seedsBaseAndPlaceholderOffers() {
        when(offerRepository.count()).thenReturn(0L);
        when(offerRepository.existsByCourseIdAndTemplateId(CatalogDataInitializer.SAMPLE_COURSE_ID, "ITEM-PLACEHOLDER-1"))
                .thenReturn(false);

        initializer.run();

        verify(offerRepository, times(2)).saveAll(any());
    }

    @Test
    @DisplayName("When base offers exist but placeholders missing, seeds only placeholders")
    void run_baseOffersExist_seedsOnlyPlaceholders() {
        when(offerRepository.count()).thenReturn(6L);
        when(offerRepository.existsByCourseIdAndTemplateId(CatalogDataInitializer.SAMPLE_COURSE_ID, "ITEM-PLACEHOLDER-1"))
                .thenReturn(false);

        initializer.run();

        verify(offerRepository, times(1)).saveAll(offersCaptor.capture());
        assertThat(offersCaptor.getValue()).hasSize(3);
    }

    @Test
    @DisplayName("When base offers and placeholders exist, does not seed anything")
    void run_allExist_doesNotSeed() {
        when(offerRepository.count()).thenReturn(9L);
        when(offerRepository.existsByCourseIdAndTemplateId(CatalogDataInitializer.SAMPLE_COURSE_ID, "ITEM-PLACEHOLDER-1"))
                .thenReturn(true);

        initializer.run();

        verify(offerRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("An invalid development organization fails before seeding demo data")
    void run_withInvalidOrganization_failsBeforeSeeding() {
        ReflectionTestUtils.setField(initializer, "seedOrganizationId", " ");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> initializer.run())
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(offerRepository);
    }
}
