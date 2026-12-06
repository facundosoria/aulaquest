package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CourseMentorDtos.CourseMentorView;
import com.utn.tpi.roadmap.entities.CourseMentorEntity;
import com.utn.tpi.roadmap.repositories.CourseMentorRepository;
import com.utn.tpi.roadmap.services.CourseMentorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T-69.2 (HU-69): personaje guía del curso. Unitario con Mockito.
 */
@ExtendWith(MockitoExtension.class)
class CourseMentorServiceTest {

    /** Personajes persistidos. */
    @Mock
    private CourseMentorRepository mentors;

    /** Servicio bajo prueba, con serialización real. */
    private CourseMentorService service;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Profesor que guarda. */
    private final UUID professorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new CourseMentorService(mentors, new ObjectMapper());
    }

    @Test
    void courseWithoutMentorIsAllDefaults() {
        when(mentors.findByCourseCohortId(courseId)).thenReturn(Optional.empty());

        assertSame(CourseMentorView.DEFAULT, service.mentorOf(courseId));
    }

    @Test
    void savesTheNameStrippedAndTheLookAsIs() {
        givenNoMentorYet();

        CourseMentorView saved = service.save(courseId, "  Hernán  ", Map.of("beardStyle", "long"), professorId);

        assertEquals("Hernán", saved.name());
        assertEquals("long", saved.look().get("beardStyle"));
        CourseMentorEntity row = savedRow();
        assertEquals(courseId, row.getCourseCohortId());
        assertEquals(professorId, row.getUpdatedBy());
    }

    @Test
    void blankNameAndNullLookGoBackToTheDefaults() {
        givenNoMentorYet();

        CourseMentorView saved = service.save(courseId, "   ", null, professorId);

        assertNull(saved.name());
        assertNull(saved.look());
        assertNull(savedRow().getLook());
    }

    @Test
    void replacesTheMentorTheCourseAlreadyHas() {
        CourseMentorEntity existing = CourseMentorEntity.builder().courseCohortId(courseId).build();
        existing.replace("Hernán", "{\"hairColor\":\"#ffffff\"}", professorId, Instant.now());
        when(mentors.findByCourseCohortId(courseId)).thenReturn(Optional.of(existing));
        when(mentors.save(any())).thenAnswer(call -> call.getArgument(0));

        CourseMentorView saved = service.save(courseId, "Hernán", Map.of("hairColor", "#9ca3af"), professorId);

        assertEquals("Hernán", saved.name());
        assertEquals("#9ca3af", saved.look().get("hairColor"));
        verify(mentors, never()).restore(any());
    }

    @Test
    void restoresTheSoftDeletedRowInsteadOfInsertingAnother() {
        CourseMentorEntity restored = CourseMentorEntity.builder().courseCohortId(courseId).build();
        when(mentors.findByCourseCohortId(courseId)).thenReturn(Optional.empty(), Optional.of(restored));
        when(mentors.restore(courseId)).thenReturn(1);
        when(mentors.save(any())).thenAnswer(call -> call.getArgument(0));

        service.save(courseId, "Hernán", null, professorId);

        assertSame(restored, savedRow());
    }

    @Test
    void readsTheSavedLookBack() {
        CourseMentorEntity existing = CourseMentorEntity.builder().courseCohortId(courseId).build();
        existing.replace("Hernán", "{\"beardColor\":\"#d4d4d8\"}", professorId, Instant.now());
        when(mentors.findByCourseCohortId(courseId)).thenReturn(Optional.of(existing));

        CourseMentorView view = service.mentorOf(courseId);

        assertEquals("Hernán", view.name());
        assertEquals("#d4d4d8", view.look().get("beardColor"));
    }

    @Test
    void rejectsANameLongerThanTheLimitAfterStripping() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.save(courseId, "y".repeat(CourseMentorEntity.NAME_MAX_LENGTH + 1), null, professorId));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(mentors, never()).save(any());
    }

    @Test
    void rejectsALookLargerThanTheColumn() {
        Map<String, Object> huge = Map.of("notes", "z".repeat(CourseMentorEntity.LOOK_MAX_LENGTH));

        ApiException ex = assertThrows(ApiException.class, () -> service.save(courseId, "Hernán", huge, professorId));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(mentors, never()).save(any());
    }

    private void givenNoMentorYet() {
        when(mentors.findByCourseCohortId(courseId)).thenReturn(Optional.empty());
        when(mentors.restore(courseId)).thenReturn(0);
        when(mentors.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private CourseMentorEntity savedRow() {
        ArgumentCaptor<CourseMentorEntity> row = ArgumentCaptor.forClass(CourseMentorEntity.class);
        verify(mentors).save(row.capture());
        return row.getValue();
    }
}
