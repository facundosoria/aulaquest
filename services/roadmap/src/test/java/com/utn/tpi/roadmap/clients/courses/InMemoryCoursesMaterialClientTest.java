package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** Doble en memoria del material de Courses (P-11.6, HT-09). */
class InMemoryCoursesMaterialClientTest {

    private static final UUID COHORT = UUID.randomUUID();

    private static final UUID SECTION = UUID.randomUUID();

    @Test
    @DisplayName("es determinista por sección y devuelve material publicado con URL")
    void deterministicBySection() {
        InMemoryCoursesMaterialClient client = new InMemoryCoursesMaterialClient(properties(false));

        List<CourseMaterial> first = client.materialOf(COHORT, List.of(SECTION));
        List<CourseMaterial> second = client.materialOf(COHORT, List.of(SECTION));

        assertThat(first).singleElement().satisfies(material -> {
            assertThat(material.contentId()).isEqualTo(second.get(0).contentId());
            assertThat(material.courseSectionId()).isEqualTo(SECTION);
            assertThat(material.status()).isEqualTo(MaterialPublicationStatus.PUBLISHED);
            assertThat(material.isOpenable()).isTrue();
        });
    }

    @Test
    @DisplayName("stub-unavailable simula la caída con indisponibilidad explícita")
    void stubUnavailableThrows() {
        InMemoryCoursesMaterialClient client = new InMemoryCoursesMaterialClient(properties(true));

        assertThatExceptionOfType(MaterialUnavailableException.class)
                .isThrownBy(() -> client.materialOf(COHORT, List.of(SECTION)));
    }

    /**
     * Configuración del doble.
     * @param unavailable si simula la caída
     * @return las propiedades
     */
    private static CoursesMaterialProperties properties(boolean unavailable) {
        return new CoursesMaterialProperties("http://gateway", "/activities", "/contents", Duration.ofSeconds(2),
                "audience", "scope", "contents-scope", ClientMode.STUB, unavailable);
    }
}
