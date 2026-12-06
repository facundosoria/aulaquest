package com.utn.socialnotifications.notifications.integration.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.model.StudentProfileStatus;
import com.utn.socialnotifications.notifications.repository.StudentProfileStatusRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JpaPerfilStatusProviderTest {

    private StudentProfileStatusRepository repository;
    private JpaPerfilStatusProvider provider;

    @BeforeEach
    void setUp() {
        repository = mock(StudentProfileStatusRepository.class);
        provider = new JpaPerfilStatusProvider(repository);
    }

    @Test
    void returnsOnlyActiveStudentsMappedToDto() {
        UUID studentId1 = UUID.randomUUID();
        UUID studentId2 = UUID.randomUUID();
        Instant now = Instant.now();

        StudentProfileStatus active1 = new StudentProfileStatus(
                studentId1, Organizations.ORG_A, now, false, null, true, now);
        StudentProfileStatus active2 = new StudentProfileStatus(
                studentId2, Organizations.ORG_A, now, true, now, true, now);

        when(repository.findByActiveTrue()).thenReturn(List.of(active1, active2));

        List<StudentAccountStatus> result = provider.findActiveStudentsStatus();

        assertEquals(2, result.size());

        StudentAccountStatus dto1 = result.get(0);
        assertEquals(studentId1, dto1.studentId());
        assertEquals(now, dto1.firstLoginAt());
        assertFalse(dto1.profileCompleted());
        assertEquals(null, dto1.tourCompletedAt());

        StudentAccountStatus dto2 = result.get(1);
        assertEquals(studentId2, dto2.studentId());
        assertEquals(now, dto2.firstLoginAt());
        assertTrue(dto2.profileCompleted());
        assertEquals(now, dto2.tourCompletedAt());
    }

    @Test
    void propagatesDatabaseExceptionExplicitly() {
        when(repository.findByActiveTrue()).thenThrow(new RuntimeException("Database connection timeout"));

        assertThrows(RuntimeException.class, () -> provider.findActiveStudentsStatus());
    }
}
