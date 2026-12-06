package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CourseMarketDisabledExceptionTest {

    @Test
    @DisplayName("Constructor sets message, courseId and constant CODE")
    void constructorSetsMessageAndCourseId() {
        String courseId = "COURSE_PROG4_2026";
        CourseMarketDisabledException exception = new CourseMarketDisabledException(courseId);

        assertThat(exception)
                .isInstanceOf(RuntimeException.class)
                .hasMessage("El Mercado del curso COURSE_PROG4_2026 no está habilitado: la cohorte no está activa. "
                        + "No se puede ver el catálogo, publicar, editar ni comprar.");
        assertThat(exception.getCourseId()).isEqualTo(courseId);
        assertThat(CourseMarketDisabledException.CODE).isEqualTo("COURSE_MARKET_DISABLED");
    }
}
