package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU60 CA1 - Pruebas de integracion con base de datos para el catalogo de contenidos:
 * listado propio, paginado, orden descendente y aislamiento entre profesores.
 */
@SpringBootTest
@Transactional
@DisplayName("JpaContentCatalog Integration Tests")
class JpaContentCatalogIntegrationTest {

    private static final String TEACHER_ONE = "teacher-101";
    private static final String TEACHER_TWO = "teacher-202";
    private static final String TEACHER_WITHOUT_CONTENTS = "teacher-empty";

    @Autowired
    private JpaContentCatalog catalog;

    @Autowired
    private ContentRepository contentRepository;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private EntityManager entityManager;

    private ItemVersionEntity createVersion(final String authorId, final String statement) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, Instant.now());
        final ItemVersionEntity version = item.addVersion(
                statement,
                ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}",
                Instant.now()
        );
        itemRepository.save(item);
        entityManager.flush();
        return version;
    }

    private ContentEntity persistContent(final String authorId, final Instant createdAt,
                                         final CorrectionMode mode, final int questionCount) {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), authorId, createdAt);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.setCorrection(mode);

        if (questionCount > 0) {
            final BigDecimal pointsPerQuestion = new BigDecimal("100.00")
                    .divide(BigDecimal.valueOf(questionCount), 2, RoundingMode.HALF_UP);
            for (int i = 1; i <= questionCount; i++) {
                final ItemVersionEntity version = createVersion(authorId, "Pregunta " + UUID.randomUUID());
                content.addItem(version, i, pointsPerQuestion);
            }
        }

        final ContentEntity saved = contentRepository.save(content);
        entityManager.flush();
        return saved;
    }

    @Nested
    @DisplayName("Teacher isolation")
    class TeacherIsolationTests {

        @Test
        @DisplayName("listOwn should return only contents created by the authenticated teacher")
        void listOwn_should_returnOnlyContentsOfAuthenticatedTeacher() {
            // Arrange
            final Instant now = Instant.now();
            final ContentEntity teacherOneContent1 = persistContent(TEACHER_ONE, now.minus(2, ChronoUnit.HOURS), CorrectionMode.IMMEDIATE, 2);
            final ContentEntity teacherOneContent2 = persistContent(TEACHER_ONE, now.minus(1, ChronoUnit.HOURS), CorrectionMode.DEFERRED, 3);
            final ContentEntity teacherTwoContent = persistContent(TEACHER_TWO, now, CorrectionMode.IMMEDIATE, 1);

            entityManager.clear();

            // Act
            final ContentPageResponse teacherOnePage = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 0, 10);
            final ContentPageResponse teacherTwoPage = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_TWO, 0, 10);

            // Assert
            assertAll("Teacher One owns only their 2 contents",
                    () -> assertEquals(2, teacherOnePage.items().size()),
                    () -> assertEquals(2L, teacherOnePage.totalElements()),
                    () -> assertTrue(teacherOnePage.items().stream().anyMatch(c -> c.contentId().equals(teacherOneContent1.getId()))),
                    () -> assertTrue(teacherOnePage.items().stream().anyMatch(c -> c.contentId().equals(teacherOneContent2.getId()))),
                    () -> assertFalse(teacherOnePage.items().stream().anyMatch(c -> c.contentId().equals(teacherTwoContent.getId())))
            );

            assertAll("Teacher Two owns only their 1 content",
                    () -> assertEquals(1, teacherTwoPage.items().size()),
                    () -> assertEquals(1L, teacherTwoPage.totalElements()),
                    () -> assertEquals(teacherTwoContent.getId(), teacherTwoPage.items().get(0).contentId())
            );
        }

        @Test
        @DisplayName("F-01: listOwn no muestra contenido COHORT, aunque su autor sea el mismo profesor")
        void listOwn_should_excludeCohortOwnedContent() {
            // Arrange
            final String author = UUID.randomUUID().toString();
            final ContentEntity personal = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), author,
                    Instant.now());
            personal.setTotalPoints(new BigDecimal("100.00"));
            personal.setCorrection(CorrectionMode.IMMEDIATE);
            personal.assignOwnership(null, author);
            contentRepository.save(personal);

            final ContentEntity cohortOwned = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), author,
                    Instant.now());
            cohortOwned.setTotalPoints(new BigDecimal("100.00"));
            cohortOwned.setCorrection(CorrectionMode.IMMEDIATE);
            cohortOwned.assignOwnership(UUID.randomUUID(), author);
            contentRepository.save(cohortOwned);
            entityManager.flush();
            entityManager.clear();

            // Act
            final ContentPageResponse page = catalog.listOwn(TestOrganizations.PRIMARY, author, 0, 10);

            // Assert
            assertAll(
                    () -> assertEquals(1, page.items().size()),
                    () -> assertEquals(personal.getId(), page.items().get(0).contentId()),
                    () -> assertFalse(page.items().stream()
                            .anyMatch(item -> item.contentId().equals(cohortOwned.getId())))
            );
        }

        @Test
        @DisplayName("listOwn should return empty page when teacher has not composed any content")
        void listOwn_should_returnEmptyPage_when_teacherHasNoContents() {
            // Arrange
            persistContent(TEACHER_ONE, Instant.now(), CorrectionMode.IMMEDIATE, 1);
            entityManager.clear();

            // Act
            final ContentPageResponse response = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_WITHOUT_CONTENTS, 0, 10);

            // Assert
            assertAll(
                    () -> assertNotNull(response.items()),
                    () -> assertTrue(response.items().isEmpty()),
                    () -> assertEquals(0L, response.totalElements()),
                    () -> assertEquals(0, response.totalPages())
            );
        }
    }

    @Nested
    @DisplayName("HU74 presentation fields")
    class PresentationFieldsTests {

        @Test
        @DisplayName("HU74: la proyeccion paginada trae el modo de presentacion, la navegacion y la forma del nivel")
        void listOwn_should_carryPresentationNavigationAndLevel_when_contentIsArcade() {
            // Arrange
            final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER_ONE, Instant.now());
            content.setTotalPoints(new BigDecimal("100.00"));
            content.setCorrection(CorrectionMode.IMMEDIATE);
            content.setPresentationMode(PresentationMode.ARCADE);
            content.setNavigation(NavigationMode.FORWARD_ONLY);
            content.setLevelKind(LevelKind.TOWER);
            final ContentEntity saved = contentRepository.save(content);
            entityManager.flush();
            entityManager.clear();

            // Act
            final ContentPageResponse page = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 0, 10);

            // Assert
            final ContentSummaryResponse summary = page.items().stream()
                    .filter(item -> item.contentId().equals(saved.getId()))
                    .findFirst()
                    .orElseThrow();
            assertAll(
                    () -> assertEquals(PresentationMode.ARCADE, summary.presentationMode()),
                    () -> assertEquals(NavigationMode.FORWARD_ONLY, summary.navigation()),
                    () -> assertEquals(LevelKind.TOWER, summary.levelKind())
            );
        }
    }

    @Nested
    @DisplayName("Ordering by creation date")
    class OrderingTests {

        @Test
        @DisplayName("listOwn should return contents sorted descending by creation date (newest first)")
        void listOwn_should_returnContentsOrderedByCreatedAtDescending() {
            // Arrange
            final Instant now = Instant.now();
            final ContentEntity oldest = persistContent(TEACHER_ONE, now.minus(3, ChronoUnit.DAYS), CorrectionMode.IMMEDIATE, 1);
            final ContentEntity middle = persistContent(TEACHER_ONE, now.minus(1, ChronoUnit.DAYS), CorrectionMode.DEFERRED, 2);
            final ContentEntity newest = persistContent(TEACHER_ONE, now, CorrectionMode.IMMEDIATE, 3);

            entityManager.clear();

            // Act
            final ContentPageResponse response = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 0, 10);

            // Assert
            assertAll(
                    () -> assertEquals(3, response.items().size()),
                    () -> assertEquals(newest.getId(), response.items().get(0).contentId(), "First item must be the newest"),
                    () -> assertEquals(middle.getId(), response.items().get(1).contentId(), "Second item must be the middle"),
                    () -> assertEquals(oldest.getId(), response.items().get(2).contentId(), "Third item must be the oldest")
            );
        }
    }

    @Nested
    @DisplayName("Pagination")
    class PaginationTests {

        @Test
        @DisplayName("listOwn should paginate results correctly across multiple pages")
        void listOwn_should_paginateResultsCorrectly() {
            // Arrange: 5 contents for TEACHER_ONE
            final Instant base = Instant.now();
            final ContentEntity c5 = persistContent(TEACHER_ONE, base.plusSeconds(50), CorrectionMode.IMMEDIATE, 1);
            final ContentEntity c4 = persistContent(TEACHER_ONE, base.plusSeconds(40), CorrectionMode.IMMEDIATE, 1);
            final ContentEntity c3 = persistContent(TEACHER_ONE, base.plusSeconds(30), CorrectionMode.IMMEDIATE, 1);
            final ContentEntity c2 = persistContent(TEACHER_ONE, base.plusSeconds(20), CorrectionMode.IMMEDIATE, 1);
            final ContentEntity c1 = persistContent(TEACHER_ONE, base.plusSeconds(10), CorrectionMode.IMMEDIATE, 1);

            entityManager.clear();

            // Act & Assert Page 0 (size 2)
            final ContentPageResponse page0 = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 0, 2);
            assertAll("Page 0",
                    () -> assertEquals(2, page0.items().size()),
                    () -> assertEquals(0, page0.page()),
                    () -> assertEquals(2, page0.size()),
                    () -> assertEquals(5L, page0.totalElements()),
                    () -> assertEquals(3, page0.totalPages()),
                    () -> assertEquals(c5.getId(), page0.items().get(0).contentId()),
                    () -> assertEquals(c4.getId(), page0.items().get(1).contentId())
            );

            // Act & Assert Page 1 (size 2)
            final ContentPageResponse page1 = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 1, 2);
            assertAll("Page 1",
                    () -> assertEquals(2, page1.items().size()),
                    () -> assertEquals(1, page1.page()),
                    () -> assertEquals(c3.getId(), page1.items().get(0).contentId()),
                    () -> assertEquals(c2.getId(), page1.items().get(1).contentId())
            );

            // Act & Assert Page 2 (size 2)
            final ContentPageResponse page2 = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 2, 2);
            assertAll("Page 2",
                    () -> assertEquals(1, page2.items().size()),
                    () -> assertEquals(2, page2.page()),
                    () -> assertEquals(c1.getId(), page2.items().get(0).contentId())
            );

            // Act & Assert Page 3 (out of bounds)
            final ContentPageResponse page3 = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 3, 2);
            assertAll("Page 3 (empty)",
                    () -> assertTrue(page3.items().isEmpty()),
                    () -> assertEquals(3, page3.page()),
                    () -> assertEquals(5L, page3.totalElements())
            );
        }
    }

    @Nested
    @DisplayName("Aggregated question count (N+1 avoidance)")
    class QuestionCountTests {

        @Test
        @DisplayName("listOwn should accurately count items even when content has zero questions")
        void listOwn_should_accuratelyCountQuestionsWithoutNPlusOne() {
            // Arrange
            final Instant now = Instant.now();
            final ContentEntity contentWithThree = persistContent(TEACHER_ONE, now.minusSeconds(10), CorrectionMode.IMMEDIATE, 3);
            final ContentEntity contentWithZero = persistContent(TEACHER_ONE, now.minusSeconds(20), CorrectionMode.DEFERRED, 0);

            entityManager.clear();

            // Act
            final ContentPageResponse response = catalog.listOwn(TestOrganizations.PRIMARY, TEACHER_ONE, 0, 10);

            // Assert
            assertAll(
                    () -> assertEquals(2, response.items().size()),
                    () -> assertEquals(contentWithThree.getId(), response.items().get(0).contentId()),
                    () -> assertEquals(3L, response.items().get(0).itemCount(), "Content with 3 questions must have itemCount = 3"),
                    () -> assertEquals(new BigDecimal("100.00"), response.items().get(0).totalPoints()),
                    () -> assertEquals(CorrectionMode.IMMEDIATE, response.items().get(0).correction()),
                    () -> assertEquals(contentWithZero.getId(), response.items().get(1).contentId()),
                    () -> assertEquals(0L, response.items().get(1).itemCount(), "Content with 0 questions must have itemCount = 0"),
                    () -> assertEquals(CorrectionMode.DEFERRED, response.items().get(1).correction())
            );
        }
    }
}
