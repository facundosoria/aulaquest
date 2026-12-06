package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseValidationServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class PurchaseValidationServiceTest {

    @Mock
    private CourseMembershipService courseMembershipService;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @InjectMocks
    private PurchaseValidationServiceImpl purchaseValidationService;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String ENROLLED_STUDENT_ID = "usr-student-001";
    private static final String UNENROLLED_STUDENT_ID = "student-not-enrolled";

    @Test
    @DisplayName("validateStudentCanPurchase - Permite compra cuando el alumno está matriculado y el mercado habilitado")
    void validateStudentCanPurchaseWhenStudentIsEnrolledShouldCompleteSuccessfully() {

        assertDoesNotThrow(() -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, ENROLLED_STUDENT_ID));

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, ENROLLED_STUDENT_ID);
        verify(courseMembershipService).requireStudent(COURSE_ID, ENROLLED_STUDENT_ID);
    }

    @Test
    @DisplayName("validateStudentCanPurchase - Rechaza la compra en un mercado deshabilitado sin consultar la matrícula")
    void validateStudentCanPurchaseWhenMarketDisabledShouldThrowCourseMarketDisabledException() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, ENROLLED_STUDENT_ID);

        assertThrows(CourseMarketDisabledException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, ENROLLED_STUDENT_ID));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("validateStudentCanPurchase - Propaga CourseServiceUnavailableException si falla disponibilidad")
    void validateStudentCanPurchaseWhenAvailabilityUnavailableShouldPropagate() {
        doThrow(new CourseServiceUnavailableException())
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, ENROLLED_STUDENT_ID);

        assertThrows(CourseServiceUnavailableException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, ENROLLED_STUDENT_ID));

        verifyNoInteractions(courseMembershipService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "   "})
    @DisplayName("validateStudentCanPurchase - Rechaza studentId vacío sin llamar a disponibilidad ni a Cursos")
    void validateStudentCanPurchaseWhenBlankStudentIdShouldThrowStudentNotEnrolled(String blankStudentId) {
        StudentNotEnrolledException ex = assertThrows(
                StudentNotEnrolledException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, blankStudentId)
        );

        assertEquals(String.format("El alumno con id '%s' no está matriculado en el curso '%s'.",
                blankStudentId, COURSE_ID), ex.getMessage());
        verifyNoInteractions(courseMarketAvailabilityService);
        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("validateStudentCanPurchase - Orden: mercado deshabilitado gana sobre no inscripto")
    void validateStudentCanPurchaseWhenMarketDisabledPrecedesNotEnrolled() {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(courseMarketAvailabilityService).requireEnabled(COURSE_ID, UNENROLLED_STUDENT_ID);

        assertThrows(CourseMarketDisabledException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, UNENROLLED_STUDENT_ID));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("validateStudentCanPurchase - Lanza StudentNotEnrolledException cuando el alumno no cursa la materia")
    void validateStudentCanPurchaseWhenStudentIsNotEnrolledShouldThrowException() {
        doThrow(new StudentNotEnrolledException(UNENROLLED_STUDENT_ID, COURSE_ID))
                .when(courseMembershipService).requireStudent(COURSE_ID, UNENROLLED_STUDENT_ID);

        StudentNotEnrolledException ex = assertThrows(
                StudentNotEnrolledException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, UNENROLLED_STUDENT_ID)
        );

        String expectedMessage = String.format("El alumno con id '%s' no está matriculado en el curso '%s'.",
                UNENROLLED_STUDENT_ID, COURSE_ID);
        assertEquals(expectedMessage, ex.getMessage());

        verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, UNENROLLED_STUDENT_ID);
        verify(courseMembershipService).requireStudent(COURSE_ID, UNENROLLED_STUDENT_ID);
    }

    @Test
    @DisplayName("validateStudentCanPurchase - Lanza CourseServiceUnavailableException cuando Cursos no responde")
    void validateStudentCanPurchaseWhenCourseServiceTimesOutShouldThrowException() {
        doThrow(new CourseServiceUnavailableException())
                .when(courseMembershipService).requireStudent(COURSE_ID, "student-timeout");

        CourseServiceUnavailableException ex = assertThrows(
                CourseServiceUnavailableException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, "student-timeout")
        );

        assertEquals(CourseServiceUnavailableException.DEFAULT_MESSAGE, ex.getMessage());
    }

    @Test
    @DisplayName("validateStudentCanPurchase - Envuelve excepciones genéricas en CourseServiceUnavailableException")
    void validateStudentCanPurchaseWhenUnexpectedExceptionOccursShouldWrapInCourseServiceUnavailable() {
        doThrow(new RuntimeException("Connection timed out"))
                .when(courseMembershipService).requireStudent(COURSE_ID, ENROLLED_STUDENT_ID);

        CourseServiceUnavailableException ex = assertThrows(
                CourseServiceUnavailableException.class,
                () -> purchaseValidationService.validateStudentCanPurchase(COURSE_ID, ENROLLED_STUDENT_ID)
        );

        assertEquals(CourseServiceUnavailableException.DEFAULT_MESSAGE, ex.getMessage());
        assertNotNull(ex.getCause());
    }

    @Test
    @DisplayName("validateCapacityPool - Permite venta cuando el item no es AI_CREDITS")
    void validateCapacityPoolWhenNotAiCreditsShouldCompleteSuccessfully() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(1L)
                .itemType(ItemType.SHIELD)
                .capacityPoolId(null)
                .build();

        assertDoesNotThrow(() -> purchaseValidationService.validateCapacityPool(offer));
    }

    @Test
    @DisplayName("validateCapacityPool - Permite venta de AI_CREDITS con cupo aprovisionado")
    void validateCapacityPoolWhenAiCreditsWithPoolIdShouldCompleteSuccessfully() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(2L)
                .itemType(ItemType.AI_CREDITS)
                .capacityPoolId(UUID.randomUUID())
                .build();

        assertDoesNotThrow(() -> purchaseValidationService.validateCapacityPool(offer));
    }

    @Test
    @DisplayName("validateCapacityPool - Rechaza venta de AI_CREDITS sin cupo aprovisionado con 409")
    void validateCapacityPoolWhenAiCreditsWithoutPoolIdShouldThrowCatalogOfferInactiveException() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(3L)
                .itemType(ItemType.AI_CREDITS)
                .capacityPoolId(null)
                .build();

        CatalogOfferInactiveException ex = assertThrows(CatalogOfferInactiveException.class,
                () -> purchaseValidationService.validateCapacityPool(offer));

        assertEquals("La oferta de créditos de IA con id '3' no tiene cupo asignado.", ex.getMessage());
    }
}
