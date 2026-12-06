package ar.edu.utn.frc.tup.p4.services.courseimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.dtos.CourseBaseResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseBase.CourseBaseService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class CourseImportSubjectResolverTest {

    private final UUID institutionId = UUID.randomUUID();

    private CourseBaseRepository bases;
    private InstitutionRepository institutions;
    private CourseBaseService baseService;
    private CurrentUserProvider users;
    private CourseImportSubjectResolver resolver;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        bases = mock(CourseBaseRepository.class);
        institutions = mock(InstitutionRepository.class);
        baseService = mock(CourseBaseService.class);
        users = mock(CurrentUserProvider.class);
        ObjectProvider<PermissionEvaluator> evaluator = mock(ObjectProvider.class);
        ObjectProvider<AuthzProperties> properties = mock(ObjectProvider.class);
        resolver = new CourseImportSubjectResolver(bases, institutions, baseService, users, evaluator, properties);
        Institution institution = mock(Institution.class);
        when(institution.getId()).thenReturn(institutionId);
        when(institutions.findLockedActiveById(institutionId)).thenReturn(Optional.of(institution));
        when(institutions.findByIdAndActiveTrue(institutionId)).thenReturn(Optional.of(institution));
    }

    private static CourseImportPayloadDto create(UUID institution, String name) {
        return new CourseImportPayloadDto("tpi.course-create/v1", null, new CourseImportPayloadDto.Subject(null,
                new CourseImportPayloadDto.SubjectCreate(institution, name, "P4", null, null)), null, null, null);
    }

    @Test
    void anExistingSubjectIsUsedById() {
        UUID id = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(base.getId()).thenReturn(id);
        when(bases.findByIdAndActiveTrue(id)).thenReturn(Optional.of(base));
        CourseImportPayloadDto payload = new CourseImportPayloadDto("tpi.course-create/v1", null,
                new CourseImportPayloadDto.Subject(id, null), null, null, null);

        assertThat(resolver.resolve(payload)).isEqualTo(id);
        verify(baseService, never()).create(any());
    }

    @Test
    void aMissingSubjectIdIsNotFound() {
        CourseImportPayloadDto payload = new CourseImportPayloadDto("tpi.course-create/v1", null, null,
                UUID.randomUUID(), null, null);
        CourseException missing = assertThrows(CourseException.class, () -> resolver.resolve(payload));
        assertThat(missing.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_SUBJECT_NOT_FOUND);
    }

    @Test
    void createReusesASubjectWithTheSameNormalizedName() {
        UUID id = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(base.getId()).thenReturn(id);
        when(base.getName()).thenReturn("Programación IV");
        when(bases.findAllByInstitutionIdAndActiveTrue(institutionId)).thenReturn(List.of(base));

        assertThat(resolver.resolve(create(institutionId, "PROGRAMACION iv"))).isEqualTo(id);
        verify(institutions).findLockedActiveById(institutionId);
        verify(baseService, never()).create(any());
    }

    @Test
    void createNeedsTheSubjectCreationPermission() {
        when(bases.findAllByInstitutionIdAndActiveTrue(institutionId)).thenReturn(List.of());
        when(users.isGestor()).thenReturn(false);

        CourseException denied = assertThrows(CourseException.class,
                () -> resolver.resolve(create(institutionId, "Nueva materia")));
        assertThat(denied.getCode()).isEqualTo(CourseErrorCodeDto.COURSE_IMPORT_SUBJECT_CREATE_FORBIDDEN);
        verify(baseService, never()).create(any());
    }

    @Test
    void theJobResolvesWithoutReevaluatingThePermissionAlreadyCheckedAtEnqueue() {
        UUID id = UUID.randomUUID();
        when(bases.findAllByInstitutionIdAndActiveTrue(institutionId)).thenReturn(List.of());
        when(users.isGestor()).thenReturn(false);
        when(baseService.create(any())).thenReturn(new CourseBaseResponseDto().id(id));

        assertThat(resolver.resolveForJob(create(institutionId, "Nueva materia"))).isEqualTo(id);
    }

    @Test
    void createCallsTheSubjectServiceWhenAllowed() {
        UUID id = UUID.randomUUID();
        when(bases.findAllByInstitutionIdAndActiveTrue(institutionId)).thenReturn(List.of());
        when(users.isGestor()).thenReturn(true);
        when(baseService.create(any())).thenReturn(new CourseBaseResponseDto().id(id));

        assertThat(resolver.resolve(create(institutionId, "Nueva materia"))).isEqualTo(id);
        assertThat(resolver.check(create(institutionId, "Nueva materia"))).isNull();
    }
}
