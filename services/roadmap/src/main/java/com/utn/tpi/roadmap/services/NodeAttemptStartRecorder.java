package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeAttemptStartedEntity;
import com.utn.tpi.roadmap.repositories.NodeAttemptStartedRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Records that a student started an attempt on a node (freezes its AI).
 * Idempotent: the gate is called again on retries and recovery.
 * Best effort: a failed write is logged, the gate answer never depends on it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NodeAttemptStartRecorder {

    /** Started attempts per node and student. */
    private final NodeAttemptStartedRepository started;

    /** Opens the short write transaction (the gate itself runs outside one). */
    private final PlatformTransactionManager transactionManager;

    /**
     * Writes the (node, student) row if it is not there yet.
     * @param courseCohortId cohort of the node
     * @param nodeId node of the attempt
     * @param studentId student who gets the approval
     */
    public void record(UUID courseCohortId, UUID nodeId, UUID studentId) {
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                if (!started.existsByNodeIdAndStudentId(nodeId, studentId)) {
                    started.saveAndFlush(NodeAttemptStartedEntity.builder()
                            .courseCohortId(courseCohortId).nodeId(nodeId).studentId(studentId).build());
                }
            });
        } catch (DataIntegrityViolationException e) {
            log.debug("Attempt start of node {} already recorded for a student (concurrent insert)", nodeId);
        } catch (RuntimeException e) {
            log.warn("Could not record the attempt start of node {}: {}", nodeId, e.toString());
        }
    }
}
