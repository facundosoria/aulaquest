package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeAttemptStartedEntity;
import com.utn.tpi.roadmap.repositories.NodeAttemptStartedRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The recorder is idempotent and never breaks the gate. */
class NodeAttemptStartRecorderTest {

    private final NodeAttemptStartedRepository repository = mock(NodeAttemptStartedRepository.class);

    private NodeAttemptStartRecorder recorder;

    private final UUID course = UUID.randomUUID();

    private final UUID node = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        recorder = new NodeAttemptStartRecorder(repository, mock(PlatformTransactionManager.class));
    }

    @Test
    @DisplayName("writes the row when it is not there")
    void writesWhenAbsent() {
        recorder.record(course, node, student);

        verify(repository).saveAndFlush(any(NodeAttemptStartedEntity.class));
    }

    @Test
    @DisplayName("does not write again when the start is already recorded")
    void skipsWhenPresent() {
        when(repository.existsByNodeIdAndStudentId(node, student)).thenReturn(true);

        recorder.record(course, node, student);

        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("a concurrent insert or a storage failure never reaches the gate")
    void failuresAreSwallowed() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));
        assertThatCode(() -> recorder.record(course, node, student)).doesNotThrowAnyException();

        when(repository.existsByNodeIdAndStudentId(node, student)).thenThrow(new IllegalStateException("db down"));
        assertThatCode(() -> recorder.record(course, node, student)).doesNotThrowAnyException();
    }
}
