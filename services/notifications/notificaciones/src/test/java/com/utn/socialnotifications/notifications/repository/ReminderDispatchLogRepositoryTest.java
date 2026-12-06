package com.utn.socialnotifications.notifications.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.model.ReminderDispatchLog;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class ReminderDispatchLogRepositoryTest {

    private final ReminderDispatchLogRepository repository;

    @Autowired
    ReminderDispatchLogRepositoryTest(final ReminderDispatchLogRepository repository) {
        this.repository = repository;
    }

    @Test
    void existsByStudentIdAndEventTypeReturnsCorrectStatus() {
        UUID studentId = UUID.randomUUID();

        assertFalse(repository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR));

        repository.register(studentId, ReminderEventType.PENDING_TOUR);

        assertTrue(repository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR));
        assertFalse(repository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE));
    }

    @Test
    void findsByStudentIdAndEventTypeSuccessfully() {
        UUID studentId = UUID.randomUUID();
        ReminderDispatchLog saved = repository.register(studentId, ReminderEventType.INCOMPLETE_PROFILE);

        Optional<ReminderDispatchLog> found = repository.findByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE);

        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());
        assertEquals(studentId, found.get().getStudentId());
        assertEquals(ReminderEventType.INCOMPLETE_PROFILE, found.get().getEventType());
        assertNotNull(found.get().getSentAt());
    }

    @Test
    void rejectsDuplicateStudentIdAndEventTypeDueToUniqueConstraint() {
        UUID studentId = UUID.randomUUID();

        repository.saveAndFlush(new ReminderDispatchLog(
                UUID.randomUUID(), studentId, ReminderEventType.PENDING_TOUR, Instant.now()));

        assertThrows(DataIntegrityViolationException.class, () ->
                repository.saveAndFlush(new ReminderDispatchLog(
                        UUID.randomUUID(), studentId, ReminderEventType.PENDING_TOUR, Instant.now())));
    }
}
