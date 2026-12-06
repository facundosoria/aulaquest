package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU60 - Pruebas unitarias de {@link JpaContentCatalog} para el listado propio y paginado.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("JpaContentCatalog Unit Tests")
class JpaContentCatalogTest {

    private static final String TEACHER_ID = "prof-42";

    @Mock
    private ContentRepository contentRepository;

    @InjectMocks
    private JpaContentCatalog jpaContentCatalog;

    @Nested
    @DisplayName("Validations on pagination parameters")
    class PaginationValidationTests {

        @ParameterizedTest(name = "Page {0} is negative and should be rejected")
        @ValueSource(ints = {-1, -2, -10})
        @DisplayName("listOwn should throw BadRequest when page is negative")
        void listOwn_should_throwBadRequest_when_pageIsNegative(final int negativePage) {
            // Arrange & Act
            final ResponseStatusException exception = assertThrows(
                    ResponseStatusException.class,
                    () -> jpaContentCatalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ID, negativePage, 10)
            );

            // Assert
            assertAll(
                    () -> assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode()),
                    () -> assertTrue(exception.getReason() != null && exception.getReason().contains("pagina no puede ser negativa"))
            );
            verifyNoInteractions(contentRepository);
        }

        @ParameterizedTest(name = "Size {0} is less than minimum (1) and should be rejected")
        @ValueSource(ints = {0, -1, -5})
        @DisplayName("listOwn should throw BadRequest when size is less than 1")
        void listOwn_should_throwBadRequest_when_sizeIsLessThanOne(final int invalidSize) {
            // Arrange & Act
            final ResponseStatusException exception = assertThrows(
                    ResponseStatusException.class,
                    () -> jpaContentCatalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ID, 0, invalidSize)
            );

            // Assert
            assertAll(
                    () -> assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode()),
                    () -> assertTrue(exception.getReason() != null
                            && exception.getReason().contains("tamano de pagina tiene que estar entre 1 y 100"))
            );
            verifyNoInteractions(contentRepository);
        }

        @ParameterizedTest(name = "Size {0} is greater than maximum (100) and should be rejected")
        @ValueSource(ints = {101, 150, 500})
        @DisplayName("listOwn should throw BadRequest when size is greater than 100")
        void listOwn_should_throwBadRequest_when_sizeIsGreaterThanOneHundred(final int invalidSize) {
            // Arrange & Act
            final ResponseStatusException exception = assertThrows(
                    ResponseStatusException.class,
                    () -> jpaContentCatalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ID, 0, invalidSize)
            );

            // Assert
            assertAll(
                    () -> assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode()),
                    () -> assertTrue(exception.getReason() != null
                            && exception.getReason().contains("tamano de pagina tiene que estar entre 1 y 100"))
            );
            verifyNoInteractions(contentRepository);
        }
    }

    @Nested
    @DisplayName("Successful queries and mapping")
    class SuccessfulQueryTests {

        @Test
        @DisplayName("listOwn should return ContentPageResponse with mapped items when parameters are valid")
        void listOwn_should_returnContentPageResponse_when_validParameters() {
            // Arrange
            final int page = 0;
            final int size = 10;
            final PageRequest expectedPageRequest = PageRequest.of(page, size);

            final ContentSummaryResponse summary = new ContentSummaryResponse(
                    UUID.randomUUID(),
                    new BigDecimal("100.00"),
                    CorrectionMode.IMMEDIATE,
                    4L,
                    Instant.now(),
                    100,
                    QuizMode.STANDARD,
                    PresentationMode.CLASSIC,
                    NavigationMode.FREE,
                    LevelKind.WALKWAY,
                    false
            );
            final Page<ContentSummaryResponse> pageResult = new PageImpl<>(List.of(summary), expectedPageRequest, 1L);

            when(contentRepository.findSummariesByCourse(TestOrganizations.PRIMARY, TEACHER_ID, null, expectedPageRequest))
                    .thenReturn(pageResult);

            // Act
            final ContentPageResponse response = jpaContentCatalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ID, page, size);

            // Assert
            assertNotNull(response);
            assertAll(
                    () -> assertEquals(1, response.items().size()),
                    () -> assertEquals(summary.contentId(), response.items().get(0).contentId()),
                    () -> assertEquals(summary.totalPoints(), response.items().get(0).totalPoints()),
                    () -> assertEquals(summary.correction(), response.items().get(0).correction()),
                    () -> assertEquals(4L, response.items().get(0).itemCount()),
                    () -> assertEquals(page, response.page()),
                    () -> assertEquals(size, response.size()),
                    () -> assertEquals(1L, response.totalElements()),
                    () -> assertEquals(1, response.totalPages())
            );
            verify(contentRepository).findSummariesByCourse(TestOrganizations.PRIMARY, TEACHER_ID, null, expectedPageRequest);
        }

        @Test
        @DisplayName("listOwn should return empty page when author has no contents")
        void listOwn_should_returnEmptyPage_when_authorHasNoContents() {
            // Arrange
            final int page = 0;
            final int size = 20;
            final PageRequest expectedPageRequest = PageRequest.of(page, size);
            final Page<ContentSummaryResponse> emptyPage = new PageImpl<>(List.of(), expectedPageRequest, 0L);

            when(contentRepository.findSummariesByCourse(TestOrganizations.PRIMARY, TEACHER_ID, null, expectedPageRequest))
                    .thenReturn(emptyPage);

            // Act
            final ContentPageResponse response = jpaContentCatalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ID, page, size);

            // Assert
            assertNotNull(response);
            assertAll(
                    () -> assertTrue(response.items().isEmpty()),
                    () -> assertEquals(page, response.page()),
                    () -> assertEquals(size, response.size()),
                    () -> assertEquals(0L, response.totalElements()),
                    () -> assertEquals(0, response.totalPages())
            );
            verify(contentRepository).findSummariesByCourse(TestOrganizations.PRIMARY, TEACHER_ID, null, expectedPageRequest);
        }
    }
}
