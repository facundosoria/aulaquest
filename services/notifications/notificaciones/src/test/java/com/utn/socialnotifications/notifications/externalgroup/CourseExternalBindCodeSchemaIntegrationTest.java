package com.utn.socialnotifications.notifications.externalgroup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Proves on PostgreSQL that the bind code entity matches the Flyway schema. The context only starts when
 * Hibernate's {@code validate} accepts every mapped column, so a column type that drifts from its
 * migration (for example {@code CHAR(64)} against {@code varchar(64)}) keeps the whole application from
 * booting; this test makes that failure show up here and not at deploy time.
 */
@SuppressWarnings("PMD.CommentSize")
class CourseExternalBindCodeSchemaIntegrationTest extends ChatPostgresIntegrationTest {

    /** A SHA-256 hex digest, the only value the column is meant to hold. */
    private static final String HASH = "a".repeat(CourseExternalBindCode.HASH_LENGTH);

    /** Repository under test. */
    @Autowired
    private CourseExternalBindCodeRepository repository;

    /** Courses, which give the code its organization through a trigger. */
    @Autowired
    private CourseProjectionRepository courses;

    /**
     * A code stored with a full-length hash is found again by that hash.
     */
    @Test
    void aStoredCodeIsFoundByItsFullLengthHash() {
        UUID id = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        courses.save(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        repository.saveAndFlush(new CourseExternalBindCode(
                id, courseId, UUID.randomUUID(), HASH, Instant.now().plusSeconds(600)));

        Optional<CourseExternalBindCode> found = repository.findByCodeHashAndUsedAtIsNull(HASH);

        assertTrue(found.isPresent());
        assertEquals(HASH, found.get().getCodeHash());
        repository.deleteById(id);
        courses.deleteById(courseId);
    }
}
