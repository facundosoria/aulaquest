package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ItemExportFilter;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryLinkRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemExportRepository;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** BAN-07 HU114 - Exportar filtrando por una categoria del curso: la usa cualquier docente del curso. */
class ItemExportCategoryAccessTest {

    private static final UUID ORG = TestOrganizations.PRIMARY;
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final String COLLEAGUE = "colleague-ban07";
    private static final Long CATEGORY = 7L;

    private final ItemCategoryRepository categories = mock(ItemCategoryRepository.class);
    private final ItemExportRepository repository = mock(ItemExportRepository.class);
    private final CourseBankGuard guard = mock(CourseBankGuard.class);
    private ItemExportServiceImpl service;

    @BeforeEach
    void setUp() {
        final ItemFileExporter json = mock(ItemFileExporter.class);
        when(json.format()).thenReturn("json");
        when(json.contentType()).thenReturn("application/json");
        when(json.export(any())).thenReturn(new byte[0]);
        service = new ItemExportServiceImpl(List.of(json), repository, categories, mock(ItemCategoryLinkRepository.class),
                guard, JsonMapper.builder().build(),
                Clock.fixed(Instant.parse("2026-11-04T12:00:00Z"), ZoneOffset.UTC));
        final ItemCategoryEntity category = new ItemCategoryEntity(ORG, COURSE, "author-ban07", "Signals",
                Instant.parse("2026-11-04T12:00:00Z"));
        category.setId(CATEGORY);
        when(categories.findById(CATEGORY)).thenReturn(Optional.of(category));
    }

    @Test
    @DisplayName("BAN-07 - un colega docente del curso exporta por la categoria del curso que creo otro")
    void courseTeacherCanExportByCourseCategory() {
        when(repository.findForExport(any(), any(), any(), any(), any(), any())).thenReturn(List.of());

        assertThat(service.export(ORG, "json", filter(), COLLEAGUE, false)).isNotNull();
    }

    @Test
    @DisplayName("BAN-07 - quien no es docente del curso recibe el 404 de categoria, no el 403 de Cursos")
    void nonTeacherGetsCategoryNotFound() {
        doThrow(new TheoryException(TheoryErrorCode.FORBIDDEN, CourseBankGuard.REJECTION))
                .when(guard).requireReader(ORG, COURSE, COLLEAGUE);

        assertThatThrownBy(() -> service.export(ORG, "json", filter(), COLLEAGUE, false))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("categoryId: item.category.not_found");
                });
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("BAN-07 - si Cursos no responde, el 503 sale tal cual y no se disfraza de 404")
    void coursesOutageIsNotHidden() {
        final TheoryException outage = new TheoryException(TheoryErrorCode.SERVICE_UNAVAILABLE, "cursos caido");
        doThrow(outage).when(guard).requireReader(ORG, COURSE, COLLEAGUE);

        assertThatThrownBy(() -> service.export(ORG, "json", filter(), COLLEAGUE, false)).isSameAs(outage);
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("BAN-07 - el auditor de la organizacion no pasa por Cursos para la categoria del curso")
    void auditorSkipsTheCourseCheck() {
        when(repository.findForExport(any(), any(), any(), any(), any(), any())).thenReturn(List.of());

        assertThat(service.export(ORG, "json", filter(), "auditor", true)).isNotNull();
        verifyNoInteractions(guard);
    }

    @Test
    @DisplayName("BAN-07 - una categoria personal anterior da 404 aun a su autor y sin consultar a Cursos")
    void legacyPersonalCategoryIsNotFound() {
        final ItemCategoryEntity legacy = new ItemCategoryEntity(ORG, COLLEAGUE, "Vieja",
                Instant.parse("2026-11-04T12:00:00Z"));
        legacy.setId(CATEGORY);
        when(categories.findById(CATEGORY)).thenReturn(Optional.of(legacy));

        assertThatThrownBy(() -> service.export(ORG, "json", filter(), COLLEAGUE, false))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(guard, repository);
    }

    private static ItemExportFilter filter() {
        return new ItemExportFilter(CATEGORY, null, null);
    }
}
