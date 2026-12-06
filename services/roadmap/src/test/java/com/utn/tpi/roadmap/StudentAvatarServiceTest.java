package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentPetDto;
import com.utn.tpi.roadmap.entities.StudentAvatarEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.StudentGlobalAvatarEntity;
import com.utn.tpi.roadmap.repositories.StudentAvatarRepository;
import com.utn.tpi.roadmap.repositories.StudentGlobalAvatarRepository;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.StudentAvatarService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #203: avatar 3D global del alumno. Unitario con Mockito.
 */
@ExtendWith(MockitoExtension.class)
class StudentAvatarServiceTest {

    /** Avatares globales persistidos. */
    @Mock
    private StudentGlobalAvatarRepository globalAvatars;

    /** Avatares por curso historicos. */
    @Mock
    private StudentAvatarRepository avatars;

    /** Matricula activa con fallback, simulada. */
    @Mock
    private EnrollmentResolver enrollmentResolver;

    /** Serializacion real de la estructura opaca. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Servicio bajo prueba. */
    private StudentAvatarService service;

    /** Cohorte de la URL. */
    private final UUID courseCohortId = UUID.randomUUID();

    /** Alumno autenticado. */
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new StudentAvatarService(globalAvatars, avatars, enrollmentResolver, objectMapper,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    @Test
    void globalAvatarOfReturnsSavedConfig() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"skin\":\"light\"}")));

        Map<String, Object> result = service.globalAvatarOf(studentId).orElseThrow();

        assertEquals("light", result.get("skin"));
    }

    @Test
    void globalAvatarOfWithoutSaveIsEmpty() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId)).thenReturn(Optional.empty());

        assertTrue(service.globalAvatarOf(studentId).isEmpty());
    }

    @Test
    void globalAvatarOfFallsBackToTheLatestCourseAvatarWithoutWriting() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId))
                .thenReturn(Optional.of(savedLegacy("{\"skin\":\"dark\"}")));

        Map<String, Object> result = service.globalAvatarOf(studentId).orElseThrow();

        assertEquals("dark", result.get("skin"));
        verify(globalAvatars, never()).save(any());
        verify(globalAvatars, never()).saveAndFlush(any());
        verify(globalAvatars, never()).restore(any());
    }

    @Test
    void globalAvatarOfPrefersTheGlobalOverTheCourseOne() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"skin\":\"light\"}")));

        Map<String, Object> result = service.globalAvatarOf(studentId).orElseThrow();

        assertEquals("light", result.get("skin"));
        verify(avatars, never()).findFirstByStudentIdOrderByUpdatedAtDesc(any());
    }

    @Test
    void saveGlobalCreatesWhenMissing() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(globalAvatars.restore(studentId)).thenReturn(0);
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = service.saveGlobal(studentId, Map.of("skin", "dark"));

        assertEquals("dark", result.get("skin"));
        verify(globalAvatars).saveAndFlush(any(StudentGlobalAvatarEntity.class));
    }

    @Test
    void saveGlobalAnswersConflictWhenTwoFirstSavesRace() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(globalAvatars.restore(studentId)).thenReturn(0);
        when(globalAvatars.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("uq_student_global_avatar_student"));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.saveGlobal(studentId, Map.of("skin", "dark")));

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void saveGlobalReplacesExisting() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"skin\":\"light\"}")));
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = service.saveGlobal(studentId, Map.of("skin", "violet"));

        assertEquals("violet", result.get("skin"));
    }

    @Test
    void saveGlobalRejectsAvatarLongerThanTheColumnWithoutSaving() {
        Map<String, Object> huge = Map.of("blob", "x".repeat(StudentGlobalAvatarEntity.AVATAR_MAX_LENGTH));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.saveGlobal(studentId, huge));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(globalAvatars, never()).saveAndFlush(any());
    }

    @Test
    void saveGlobalRestoresTheSoftDeletedAvatarInsteadOfInsertingAnother() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.empty(), Optional.of(savedGlobal("{\"skin\":\"light\"}")));
        when(globalAvatars.restore(studentId)).thenReturn(1);
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = service.saveGlobal(studentId, Map.of("skin", "dark"));

        assertEquals("dark", result.get("skin"));
        verify(globalAvatars).restore(studentId);
    }

    @Test
    void perCourseAvatarRequiresAnActiveEnrollment() {
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.avatarOf(courseCohortId, studentId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void perCourseAvatarReadsTheGlobalOne() {
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(new StudentCourseEntity());
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"skin\":\"light\"}")));

        Map<String, Object> result = service.avatarOf(courseCohortId, studentId).orElseThrow();

        assertEquals("light", result.get("skin"));
    }

    @Test
    void perCourseSaveWritesTheGlobalOne() {
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(new StudentCourseEntity());
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(globalAvatars.restore(studentId)).thenReturn(0);
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = service.save(courseCohortId, studentId, Map.of("skin", "dark"));

        assertEquals("dark", result.get("skin"));
    }

    @Test
    void petOfGlobalReturnsParsedPetAndColorForChicken() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"chicken\",\"chicken_variant\":\"B\"}")));

        StudentPetDto result = service.petOfGlobal(studentId);

        assertEquals("CHICKEN", result.pet());
        assertEquals("B", result.color());
    }

    @Test
    void petOfGlobalRobotReturnsRobotAndColor() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"robot\",\"robot_variant\":\"A\"}")));

        StudentPetDto result = service.petOfGlobal(studentId);

        assertEquals("ROBOT", result.pet());
        assertEquals("A", result.color());
    }

    @Test
    void petOfGlobalReadsTheVariantOfBothPetsFromSnakeCaseKeys() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"robot\",\"robot_variant\":\"B\"}")));

        assertEquals("B", service.petOfGlobal(studentId).color());
    }

    @Test
    void petOfGlobalReturnsTheMetallicVariantsAsStored() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"robot\",\"robot_variant\":\"gold\"}")));

        assertEquals("gold", service.petOfGlobal(studentId).color());
    }

    @Test
    void genericSaveCannotChangeTheStoredRobotVariant() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.of(
                savedGlobal("{\"pet\":\"robot\",\"robot_variant\":\"B\"}")));
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = service.saveGlobal(studentId,
                Map.of("pet", "robot", "robot_variant", "gold", "skin", "dark"));

        assertEquals("B", result.get("robot_variant"));
        assertEquals("dark", result.get("skin"));
    }

    @Test
    void genericSaveWithoutAStoredVariantDoesNotWriteTheClientOne() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(globalAvatars.restore(studentId)).thenReturn(0);
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> result = service.saveGlobal(studentId, Map.of("pet", "robot", "robot_variant", "gold"));

        assertFalse(result.containsKey("robot_variant"));
        assertEquals("robot", result.get("pet"));
    }

    @Test
    void writeRobotVariantMergesWithoutReplacingTheOtherKeys() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.of(
                savedGlobal("{\"pet\":\"robot\",\"skin\":\"light\",\"robot_variant\":\"A\"}")));
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.writeRobotVariant(studentId, "gold");

        Map<String, Object> saved = savedAvatar();
        assertEquals("gold", saved.get("robot_variant"));
        assertEquals("robot", saved.get("pet"));
        assertEquals("light", saved.get("skin"));
    }

    @Test
    void writeRobotVariantCreatesTheRowWithOnlyTheVariantWhenThereIsNoAvatar() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId)).thenReturn(Optional.empty());
        when(globalAvatars.restore(studentId)).thenReturn(0);
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.writeRobotVariant(studentId, "silver");

        assertEquals(Map.of("robot_variant", "silver"), savedAvatar());
    }

    @Test
    void writeRobotVariantKeepsTheLegacyCourseAvatarWhenCreatingTheGlobalRow() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId))
                .thenReturn(Optional.of(savedLegacy("{\"pet\":\"robot\",\"skin\":\"dark\"}")));
        when(globalAvatars.restore(studentId)).thenReturn(0);
        when(globalAvatars.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.writeRobotVariant(studentId, "gold");

        Map<String, Object> saved = savedAvatar();
        assertEquals("dark", saved.get("skin"));
        assertEquals("robot", saved.get("pet"));
        assertEquals("gold", saved.get("robot_variant"));
    }

    @Test
    void writeRobotVariantIsIdempotent() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.of(
                savedGlobal("{\"pet\":\"robot\",\"robot_variant\":\"gold\"}")));

        service.writeRobotVariant(studentId, "gold");

        verify(globalAvatars, never()).saveAndFlush(any());
    }

    @Test
    void robotVariantOfReadsTheStoredValueOrNull() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.of(
                savedGlobal("{\"pet\":\"chicken\",\"robot_variant\":\"silver\"}")), Optional.empty());
        when(avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId)).thenReturn(Optional.empty());

        assertEquals("silver", service.robotVariantOf(studentId));
        assertNull(service.robotVariantOf(studentId));
    }

    private Map<String, Object> savedAvatar() {
        ArgumentCaptor<StudentGlobalAvatarEntity> captor = ArgumentCaptor.forClass(StudentGlobalAvatarEntity.class);
        verify(globalAvatars).saveAndFlush(captor.capture());
        try {
            return objectMapper.readValue(captor.getValue().getAvatar(),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void petOfGlobalIgnoresCamelCaseVariantKeysBecauseTheWireIsSnakeCase() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"chicken\",\"chickenVariant\":\"B\"}")));

        StudentPetDto result = service.petOfGlobal(studentId);

        assertEquals("CHICKEN", result.pet());
        assertNull(result.color());
    }

    @Test
    void petOfGlobalNoneReturnsNullPet() {
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"none\"}")));

        StudentPetDto result = service.petOfGlobal(studentId);

        assertNull(result.pet());
        assertNull(result.color());
    }

    @Test
    void petOfGlobalWithoutAvatarReturnsNull() {
        when(globalAvatars.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(avatars.findFirstByStudentIdOrderByUpdatedAtDesc(studentId)).thenReturn(Optional.empty());

        StudentPetDto result = service.petOfGlobal(studentId);

        assertNull(result.pet());
        assertNull(result.color());
    }

    @Test
    void petOfCourseReadsTheGlobalPet() {
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenReturn(new StudentCourseEntity());
        when(globalAvatars.findByStudentId(studentId))
                .thenReturn(Optional.of(savedGlobal("{\"pet\":\"penguin\"}")));

        StudentPetDto result = service.petOf(courseCohortId, studentId);

        assertEquals("PENGUIN", result.pet());
        assertNull(result.color());
    }

    private StudentGlobalAvatarEntity savedGlobal(String json) {
        return StudentGlobalAvatarEntity.builder()
                .studentId(studentId)
                .avatar(json)
                .updatedAt(Instant.now())
                .build();
    }

    private StudentAvatarEntity savedLegacy(String json) {
        return StudentAvatarEntity.builder()
                .courseCohortId(courseCohortId)
                .studentId(studentId)
                .avatar(json)
                .updatedAt(Instant.now())
                .build();
    }
}
