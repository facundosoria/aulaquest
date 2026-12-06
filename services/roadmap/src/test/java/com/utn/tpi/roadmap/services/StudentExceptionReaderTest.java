package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The reader scopes each exception batch to one student and cohort. */
class StudentExceptionReaderTest {
    private final StudentNodeExceptionRepository repository = mock(StudentNodeExceptionRepository.class);
    private final StudentExceptionReader reader = new StudentExceptionReader(repository);

    @Test
    void emptyBatchDoesNotQueryTheDatabase() {
        assertThat(reader.forNodes(UUID.randomUUID(), UUID.randomUUID(), List.of())).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void distinctAuthorizedNodesAreReadWithExplicitStudentAndCohort() {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder()
                .courseCohortId(course).studentId(student).nodeId(first).allowedRetries(7).build();
        when(repository.findByCourseCohortIdAndStudentIdAndNodeIdIn(course, student, Set.of(first, second)))
                .thenReturn(List.of(exception));
        assertThat(reader.forNodes(course, student, List.of(first, second, first)))
                .containsExactlyEntriesOf(Map.of(first, exception));
        verify(repository).findByCourseCohortIdAndStudentIdAndNodeIdIn(course, student, Set.of(first, second));
    }
}
