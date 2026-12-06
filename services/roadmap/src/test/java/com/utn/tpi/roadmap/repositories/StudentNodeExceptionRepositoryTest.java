package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Batch queries keep cohort, student, requested-node and soft-delete boundaries. */
@SpringBootTest
@Transactional
class StudentNodeExceptionRepositoryTest {
    @Autowired
    private StudentNodeExceptionRepository exceptions;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void batchExcludesAnotherCohortStudentAndUnrequestedNode() {
        UUID course = UUID.randomUUID();
        UUID otherCourse = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID otherStudent = UUID.randomUUID();
        UUID included = node(course);
        UUID unrequested = node(course);
        UUID other = node(otherCourse);
        StudentNodeExceptionEntity expected = exception(course, included, student);
        exception(course, included, otherStudent);
        exception(course, unrequested, student);
        exception(otherCourse, other, student);

        assertThat(exceptions.findByCourseCohortIdAndStudentIdAndNodeIdIn(course, student, List.of(included, other)))
                .extracting(StudentNodeExceptionEntity::getId).containsExactly(expected.getId());
    }

    @Test
    void revocationDisappearsFromTheNextBatchWithoutDeletingHistory() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID nodeId = node(course);
        StudentNodeExceptionEntity row = exception(course, nodeId, student);
        row.revoke(UUID.randomUUID(), Instant.now());
        exceptions.saveAndFlush(row);

        assertThat(exceptions.findByCourseCohortIdAndStudentIdAndNodeIdIn(course, student, List.of(nodeId))).isEmpty();
        Long history = jdbc.queryForObject("SELECT COUNT(*) FROM student_node_exception WHERE id = ?", Long.class,
                row.getId());
        assertThat(history).isEqualTo(1L);
    }

    private StudentNodeExceptionEntity exception(UUID course, UUID nodeId, UUID student) {
        UUID professor = UUID.randomUUID();
        StudentNodeExceptionEntity row = StudentNodeExceptionEntity.create(course, nodeId, student, professor,
                Instant.now());
        row.update(null, 3, null, professor, Instant.now());
        return exceptions.saveAndFlush(row);
    }

    private UUID node(UUID course) {
        UUID roadmap = UUID.randomUUID();
        UUID section = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, FALSE, ?)",
                roadmap, course, TestOrganization.ID, "Exception scope " + roadmap);
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', 1, CURRENT_TIMESTAMP)", section, roadmap);
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, mandatory, lives_policy, created_at) "
                + "VALUES (?, ?, 'CONTENT', 'Reading', 1, FALSE, 'STANDARD', CURRENT_TIMESTAMP)", nodeId, section);
        return nodeId;
    }
}
