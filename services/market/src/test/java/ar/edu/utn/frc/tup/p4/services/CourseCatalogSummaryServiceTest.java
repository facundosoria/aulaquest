package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogSummaryView;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.impl.CourseCatalogSummaryServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the batched catalog summary of {@link CourseCatalogSummaryServiceImpl}.
 */
@ExtendWith(MockitoExtension.class)
class CourseCatalogSummaryServiceTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-22T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);
    private static final String PROFESSOR_ID = "201";
    private static final String COURSE_A = "COURSE_A";
    private static final String COURSE_B = "COURSE_B";
    private static final String COURSE_C = "COURSE_C";

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private CourseCohortClient courseCohortClient;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @Mock
    private Clock clock;

    @InjectMocks
    private CourseCatalogSummaryServiceImpl catalogManageService;

    @BeforeEach
    void setUp() {
        lenient().when(clock.instant()).thenReturn(FIXED_INSTANT);
        lenient().when(clock.getZone()).thenReturn(UTC);
        lenient().when(courseMarketAvailabilityService.isEnabled(any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("ADMIN recibe todas las cohortes en el orden pedido, con ceros para las que no tienen ofertas")
    void adminShouldReceiveEveryCourseInRequestOrderWithZeroedMissingOnes() {
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_B, COURSE_A), FIXED_NOW))
                .thenReturn(List.of(view(COURSE_A, 3, 1, FIXED_NOW.minusDays(1))));

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_B, COURSE_A), "1", UserRole.fromHeader("ADMIN"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_B, COURSE_A);
        assertThat(result.get(0).getActiveOffers()).isZero();
        assertThat(result.get(0).getInactiveOffers()).isZero();
        assertThat(result.get(0).getLastUpdatedAt()).isNull();
        assertThat(result.get(1).getActiveOffers()).isEqualTo(3);
        assertThat(result.get(1).getInactiveOffers()).isEqualTo(1);
        assertThat(result.get(1).getLastUpdatedAt()).isEqualTo(FIXED_NOW.minusDays(1));
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("US-5214 T01: ROLE_GESTOR exacto ve todas las cohortes sin consultar asignaciones")
    void prefixedGestorShouldSeeEveryCourseWithoutAssignmentCheck() {
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_A, COURSE_B), FIXED_NOW)).thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A, COURSE_B), "gestor-01", UserRole.fromHeader("ROLE_GESTOR"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_A, COURSE_B);
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("Un docente solo recibe las cohortes que dicta; las demás quedan fuera del resultado")
    void professorShouldOnlyReceiveCoursesTheyTeach() {
        when(courseCohortClient.listProfessorCohorts(PROFESSOR_ID)).thenReturn(List.of(
                cohort(COURSE_A, "ACTIVE", "PROFESSOR"),
                cohort(COURSE_C, "ACTIVE", "PROFESSOR")
        ));
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_A, COURSE_C), FIXED_NOW)).thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A, COURSE_B, COURSE_C), PROFESSOR_ID, UserRole.fromHeader("ROLE_PROFESSOR"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_A, COURSE_C);
        verify(courseCohortClient).listProfessorCohorts(PROFESSOR_ID);
        verifyNoInteractions(courseMarketAvailabilityService);
    }

    @Test
    @DisplayName("Si el docente no dicta ninguna cohorte pedida, devuelve vacío sin consultar la base")
    void professorWithoutCoursesShouldGetEmptyListWithoutQuery() {
        when(courseCohortClient.listProfessorCohorts(PROFESSOR_ID)).thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR"));

        assertThat(result).isEmpty();
        verify(courseCohortClient).listProfessorCohorts(PROFESSOR_ID);
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("Sin userId y sin rol administrativo no devuelve ninguna cohorte (fail closed)")
    void missingUserWithoutAdministrativeRoleShouldSeeNothing() {
        assertThat(catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), null, UserRole.fromHeader("PROFESSOR"))).isEmpty();
        assertThat(catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), " ", UserRole.fromHeader("PROFESSOR"))).isEmpty();
        verifyNoInteractions(courseCohortClient);
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    @DisplayName("US-5214 T02: una cabecera de roles vacía ya no saltea el chequeo de lector")
    void getCatalogSummaries_shouldDenyBlankHeader(String rolesHeader) {
        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), "1", UserRole.fromHeader(rolesHeader)))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verifyNoInteractions(courseCohortClient);
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("Ignora ids en blanco, recorta espacios y elimina duplicados conservando el orden")
    void shouldNormalizeRequestedCourseIds() {
        when(offerRepository.summarizeByCourseIds(eq(TestOrganizations.ORG_A), eq(List.of(COURSE_A, COURSE_B)), eq(FIXED_NOW)))
                .thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                Arrays.asList(" COURSE_A ", "", null, COURSE_B, COURSE_A), "1", UserRole.fromHeader("GESTOR"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_A, COURSE_B);
    }

    @Test
    @DisplayName("Rechaza con InvalidRequestException una lista vacía o sin ids válidos")
    void shouldRejectEmptyCourseIds() {
        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(" "), "1", UserRole.fromHeader("ADMIN")))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, null, "1", UserRole.fromHeader("ADMIN")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("Rechaza con InvalidRequestException más de 50 cohortes distintas")
    void shouldRejectMoreThanFiftyCourseIds() {
        List<String> courseIds = IntStream.rangeClosed(1, 51).mapToObj(i -> "COURSE_" + i).toList();

        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, courseIds, "1", UserRole.fromHeader("ADMIN")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("50");
    }

    @Test
    @DisplayName("Un usuario sin rol de gestión recibe ProfessorNotAssignedToCourseException")
    void studentShouldBeRejected() {
        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), "9", UserRole.fromHeader("STUDENT")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("US-5214 T01: ADMINISTRATIVE no es un rol administrativo ni docente")
    void shouldRejectSubstringAdministrativeRole() {
        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), "9", UserRole.fromHeader("ADMINISTRATIVE")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("US-5214 T05: un servicio MS recibe todas las cohortes sin consultar asignaciones")
    void msServiceShouldSeeEveryCourseWithoutAssignmentCheck() {
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_A, COURSE_B), FIXED_NOW)).thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A, COURSE_B), "svc-caller", Set.of(UserRole.MS));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_A, COURSE_B);
        verifyNoInteractions(courseCohortClient);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    @DisplayName("US-5214 T05: con un rol administrativo, un id en blanco igual se rechaza")
    void administrativeRoleWithBlankUserIdShouldBeRejected(String userId) {
        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), userId,
                Set.of(UserRole.MS)))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verifyNoInteractions(courseCohortClient);
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("US-7362 T03: cohorte con mercado deshabilitado se excluye del resumen para ADMIN")
    void courseWithDisabledMarketShouldBeExcludedFromSummaryForAdmin() {
        when(courseMarketAvailabilityService.isEnabled(COURSE_B, "1")).thenReturn(false);
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_A), FIXED_NOW))
                .thenReturn(List.of(view(COURSE_A, 2, 0, FIXED_NOW)));

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_B, COURSE_A), "1", UserRole.fromHeader("ADMIN"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_A);
    }

    @Test
    @DisplayName("US-7373 T05: un docente con múltiples cursos pedidos realiza exactamente una llamada al listado")
    void professorWithMultipleCoursesShouldCallListingExactlyOnce() {
        when(courseCohortClient.listProfessorCohorts(PROFESSOR_ID)).thenReturn(List.of(
                cohort(COURSE_A, "ACTIVE", "PROFESSOR"),
                cohort(COURSE_B, "ACTIVE", "PROFESSOR")
        ));
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_A, COURSE_B), FIXED_NOW)).thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A, COURSE_B, COURSE_C), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId).containsExactly(COURSE_A, COURSE_B);
        verify(courseCohortClient, times(1)).listProfessorCohorts(PROFESSOR_ID);
        verifyNoInteractions(courseMarketAvailabilityService);
    }

    @Test
    @DisplayName("US-7362 T03: si todas las cohortes tienen mercado deshabilitado, devuelve lista vacía sin consultar BD")
    void whenAllRequestedCoursesDisabled_shouldReturnEmptyListWithoutQuery() {
        when(courseMarketAvailabilityService.isEnabled(COURSE_A, "1")).thenReturn(false);

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A), "1", UserRole.fromHeader("ADMIN"));

        assertThat(result).isEmpty();
        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("US-7373 T05: omite cohortes no ACTIVE, rol GESTOR y otros roles, e incluye PROFESSOR_READ_ONLY")
    void shouldFilterCohortsByStatusAndRole() {
        when(courseCohortClient.listProfessorCohorts(PROFESSOR_ID)).thenReturn(List.of(
                cohort("COURSE_ACTIVE", "ACTIVE", "PROFESSOR"),
                cohort("COURSE_DRAFT", "DRAFT", "PROFESSOR"),
                cohort("COURSE_ARCHIVED", "ARCHIVED", "PROFESSOR"),
                cohort("COURSE_GESTOR", "ACTIVE", "GESTOR"),
                cohort("COURSE_READ_ONLY", "active", "professor_read_only"),
                cohort("COURSE_STUDENT", "ACTIVE", "STUDENT"),
                cohort("", "ACTIVE", "PROFESSOR")
        ));
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of("COURSE_ACTIVE", "COURSE_READ_ONLY"), FIXED_NOW))
                .thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of("COURSE_ACTIVE", "COURSE_DRAFT", "COURSE_ARCHIVED", "COURSE_GESTOR",
                        "COURSE_READ_ONLY", "COURSE_STUDENT"),
                PROFESSOR_ID, UserRole.fromHeader("ROLE_PROFESSOR"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId)
                .containsExactly("COURSE_ACTIVE", "COURSE_READ_ONLY");
    }

    @Test
    @DisplayName("US-7373 T05: conserva el orden pedido y los duplicados en el listado no duplican la salida")
    void outputOrderShouldMatchRequestedOrderAndHandleDuplicates() {
        when(courseCohortClient.listProfessorCohorts(PROFESSOR_ID)).thenReturn(List.of(
                cohort(COURSE_A, "ACTIVE", "PROFESSOR"),
                cohort(COURSE_B, "ACTIVE", "PROFESSOR"),
                cohort(COURSE_A, "ACTIVE", "PROFESSOR"),
                cohort(COURSE_C, "ACTIVE", "PROFESSOR")
        ));
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_C, COURSE_A, COURSE_B), FIXED_NOW))
                .thenReturn(List.of());

        List<CourseCatalogSummaryDto> result = catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_C, COURSE_A, COURSE_B), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR"));

        assertThat(result).extracting(CourseCatalogSummaryDto::getCourseId)
                .containsExactly(COURSE_C, COURSE_A, COURSE_B);
    }

    @Test
    @DisplayName("US-7373 T05: caída de Cursos en listProfessorCohorts propaga 503 CourseServiceUnavailableException")
    void whenCursosFailsOnListing_shouldPropagateException() {
        when(courseCohortClient.listProfessorCohorts(PROFESSOR_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A), PROFESSOR_ID, UserRole.fromHeader("ROLE_PROFESSOR")))
                .isInstanceOf(CourseServiceUnavailableException.class);

        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
    }

    @Test
    @DisplayName("US-7362 T03: propaga 503 CourseServiceUnavailableException si Cursos cae en cohorte para ADMIN")
    void whenCursosUnavailableForAdminCourse_propagatesException() {
        when(courseMarketAvailabilityService.isEnabled(COURSE_A, "1"))
                .thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, 
                List.of(COURSE_A), "1", UserRole.fromHeader("ADMIN")))
                .isInstanceOf(CourseServiceUnavailableException.class);

        verify(offerRepository, never()).summarizeByCourseIds(eq(TestOrganizations.ORG_A), anyCollection(), any());
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("US-7373 T05: roles administrativos no llaman a listProfessorCohorts")
    void administrativeRolesShouldNotCallListing() {
        when(offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, List.of(COURSE_A), FIXED_NOW)).thenReturn(List.of());

        catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), "1", UserRole.fromHeader("ADMIN"));
        catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), "2", UserRole.fromHeader("ROLE_GESTOR"));
        catalogManageService.getCatalogSummaries(TestOrganizations.ORG_A, List.of(COURSE_A), "svc", Set.of(UserRole.MS));

        verifyNoInteractions(courseCohortClient);
    }

    private static CourseCohortItemResponseDto cohort(String id, String status, String role) {
        return new CourseCohortItemResponseDto(id, "Base " + id, status, null, null, role, null);
    }

    private static CourseCatalogSummaryView view(String courseId, long active, long inactive, LocalDateTime updatedAt) {
        return new CourseCatalogSummaryView() {
            @Override
            public String getCourseId() {
                return courseId;
            }

            @Override
            public Long getActiveOffers() {
                return active;
            }

            @Override
            public Long getInactiveOffers() {
                return inactive;
            }

            @Override
            public LocalDateTime getLastUpdatedAt() {
                return updatedAt;
            }
        };
    }
}
