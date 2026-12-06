package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.model.StudentProfileStatus;
import com.utn.socialnotifications.notifications.repository.StudentProfileStatusRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class StudentProfileProjectionServiceTest {

    private StudentProfileStatusRepository repository;
    private StudentProfileProjectionService service;

    @BeforeEach
    void setUp() {
        repository = mock(StudentProfileStatusRepository.class);
        service = new StudentProfileProjectionService(repository);
    }

    @Test
    void onStudentRegisteredCreatesNewStudentProjection() {
        UUID studentId = UUID.randomUUID();
        Instant registeredAt = Instant.parse("2026-09-27T10:00:00Z");

        when(repository.findById(studentId)).thenReturn(Optional.empty());

        service.onStudentRegistered(studentId, Organizations.ORG_A, registeredAt);

        ArgumentCaptor<StudentProfileStatus> captor = ArgumentCaptor.forClass(StudentProfileStatus.class);
        verify(repository).save(captor.capture());

        StudentProfileStatus saved = captor.getValue();
        assertEquals(studentId, saved.getStudentId());
        assertEquals(registeredAt, saved.getFirstLoginAt());
        assertFalse(saved.isProfileCompleted());
        assertNull(saved.getTourCompletedAt());
        assertTrue(saved.isActive());
    }

    @Test
    void onProfileCompletedUpdatesExistingStudent() {
        UUID studentId = UUID.randomUUID();
        Instant registeredAt = Instant.parse("2026-09-27T10:00:00Z");
        Instant completedAt = Instant.parse("2026-09-27T11:00:00Z");

        StudentProfileStatus existing = new StudentProfileStatus(
                studentId, Organizations.ORG_A, registeredAt, false, null, true, registeredAt);
        when(repository.findById(studentId)).thenReturn(Optional.of(existing));

        service.onProfileCompleted(studentId, Organizations.ORG_A, completedAt);

        verify(repository).save(existing);
        assertTrue(existing.isProfileCompleted());
        assertEquals(completedAt, existing.getUpdatedAt());
    }

    @Test
    void onTourCompletedUpdatesExistingStudent() {
        UUID studentId = UUID.randomUUID();
        Instant registeredAt = Instant.parse("2026-09-27T10:00:00Z");
        Instant completedAt = Instant.parse("2026-09-27T12:00:00Z");

        StudentProfileStatus existing = new StudentProfileStatus(
                studentId, Organizations.ORG_A, registeredAt, false, null, true, registeredAt);
        when(repository.findById(studentId)).thenReturn(Optional.of(existing));

        service.onTourCompleted(studentId, Organizations.ORG_A, completedAt);

        verify(repository).save(existing);
        assertEquals(completedAt, existing.getTourCompletedAt());
        assertEquals(completedAt, existing.getUpdatedAt());
    }

    @Test
    void onAccountDeactivatedDeactivatesStudent() {
        UUID studentId = UUID.randomUUID();
        Instant registeredAt = Instant.parse("2026-09-27T10:00:00Z");
        Instant deactivatedAt = Instant.parse("2026-09-27T14:00:00Z");

        StudentProfileStatus existing = new StudentProfileStatus(
                studentId, Organizations.ORG_A, registeredAt, true, registeredAt, true, registeredAt);
        when(repository.findById(studentId)).thenReturn(Optional.of(existing));

        service.onAccountDeactivated(studentId, Organizations.ORG_A, deactivatedAt);

        verify(repository).save(existing);
        assertFalse(existing.isActive());
        assertEquals(deactivatedAt, existing.getUpdatedAt());
    }

    @Test
    void on_student_registered_updates_existing_projection_without_overwriting_first_login() {
        UUID studentId = UUID.randomUUID();
        Instant firstLoginAt = Instant.parse("2026-09-27T10:00:00Z");
        Instant registeredAt = Instant.parse("2026-09-28T10:00:00Z");
        StudentProfileStatus existing = new StudentProfileStatus(
                studentId, Organizations.ORG_A, firstLoginAt, true, firstLoginAt, false, firstLoginAt);
        when(repository.findById(studentId)).thenReturn(Optional.of(existing));

        service.onStudentRegistered(studentId, Organizations.ORG_A, registeredAt);

        ArgumentCaptor<StudentProfileStatus> captor = ArgumentCaptor.forClass(StudentProfileStatus.class);
        verify(repository).save(captor.capture());
        StudentProfileStatus saved = captor.getValue();
        assertEquals(firstLoginAt, saved.getFirstLoginAt());
        assertTrue(saved.isProfileCompleted());
        assertEquals(firstLoginAt, saved.getTourCompletedAt());
        assertTrue(saved.isActive());
        assertEquals(registeredAt, saved.getUpdatedAt());
    }

    @Test
    void on_profile_completed_creates_projection_when_missing() {
        UUID studentId = UUID.randomUUID();
        Instant completedAt = Instant.parse("2026-09-27T11:00:00Z");
        when(repository.findById(studentId)).thenReturn(Optional.empty());

        service.onProfileCompleted(studentId, Organizations.ORG_A, completedAt);

        ArgumentCaptor<StudentProfileStatus> captor = ArgumentCaptor.forClass(StudentProfileStatus.class);
        verify(repository).save(captor.capture());
        assertEquals(studentId, captor.getValue().getStudentId());
        assertEquals(completedAt, captor.getValue().getFirstLoginAt());
        assertTrue(captor.getValue().isProfileCompleted());
        assertTrue(captor.getValue().isActive());
    }

    @Test
    void on_tour_completed_creates_projection_when_missing() {
        UUID studentId = UUID.randomUUID();
        Instant completedAt = Instant.parse("2026-09-27T12:00:00Z");
        when(repository.findById(studentId)).thenReturn(Optional.empty());

        service.onTourCompleted(studentId, Organizations.ORG_A, completedAt);

        ArgumentCaptor<StudentProfileStatus> captor = ArgumentCaptor.forClass(StudentProfileStatus.class);
        verify(repository).save(captor.capture());
        assertEquals(studentId, captor.getValue().getStudentId());
        assertEquals(completedAt, captor.getValue().getFirstLoginAt());
        assertFalse(captor.getValue().isProfileCompleted());
        assertEquals(completedAt, captor.getValue().getTourCompletedAt());
        assertTrue(captor.getValue().isActive());
    }

    @Test
    void on_account_deactivated_creates_inactive_projection_when_missing() {
        UUID studentId = UUID.randomUUID();
        Instant deactivatedAt = Instant.parse("2026-09-27T14:00:00Z");
        when(repository.findById(studentId)).thenReturn(Optional.empty());

        service.onAccountDeactivated(studentId, Organizations.ORG_A, deactivatedAt);

        ArgumentCaptor<StudentProfileStatus> captor = ArgumentCaptor.forClass(StudentProfileStatus.class);
        verify(repository).save(captor.capture());
        assertEquals(studentId, captor.getValue().getStudentId());
        assertNull(captor.getValue().getFirstLoginAt());
        assertFalse(captor.getValue().isProfileCompleted());
        assertFalse(captor.getValue().isActive());
        assertEquals(deactivatedAt, captor.getValue().getUpdatedAt());
    }
}
