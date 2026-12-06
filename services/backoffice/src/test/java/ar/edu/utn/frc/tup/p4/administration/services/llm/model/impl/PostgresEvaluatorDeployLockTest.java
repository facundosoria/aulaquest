package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of {@link PostgresEvaluatorDeployLock}: the advisory lock is
 * tried inside its own transaction before the action runs, a lock held by
 * another deploy fails fast, and the transaction ends, releasing the lock,
 * whether the action succeeds or fails.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class PostgresEvaluatorDeployLockTest {

    private static final String TRY_LOCK_SQL = "select pg_try_advisory_xact_lock(?)";

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private PostgresEvaluatorDeployLock lock;

    @Test
    @DisplayName("The advisory lock is taken before the action and the transaction commits after it")
    void runExclusively_actionSucceeds_locksRunsAndCommits() {
        // GIVEN
        TransactionStatus status = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        List<String> steps = new ArrayList<>();
        when(jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class,
                PostgresEvaluatorDeployLock.DEPLOY_LOCK_KEY)).thenAnswer(invocation -> {
                    steps.add("lock");
                    return true;
                });

        // WHEN
        String result = lock.runExclusively(() -> {
            steps.add("action");
            return "deployed";
        });

        // THEN
        assertEquals("deployed", result);
        assertEquals(List.of("lock", "action"), steps);
        InOrder order = inOrder(transactionManager, jdbcTemplate);
        order.verify(transactionManager).getTransaction(any());
        order.verify(jdbcTemplate).queryForObject(TRY_LOCK_SQL, Boolean.class,
                PostgresEvaluatorDeployLock.DEPLOY_LOCK_KEY);
        order.verify(transactionManager).commit(status);
    }

    @Test
    @DisplayName("The lock runs in a new transaction, so it is released when the deploy ends")
    void runExclusively_anyCaller_opensANewTransaction() {
        // GIVEN
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class,
                PostgresEvaluatorDeployLock.DEPLOY_LOCK_KEY)).thenReturn(true);
        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);

        // WHEN
        lock.runExclusively(() -> "deployed");

        // THEN
        verify(transactionManager).getTransaction(definition.capture());
        assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, definition.getValue().getPropagationBehavior());
    }

    @Test
    @DisplayName("A lock held by another deploy is a CONFLICT: the action never runs and the transaction ends")
    void runExclusively_lockHeldElsewhere_throwsConflictWithoutRunningTheAction() {
        // GIVEN
        TransactionStatus status = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        when(jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class,
                PostgresEvaluatorDeployLock.DEPLOY_LOCK_KEY)).thenReturn(false);
        List<String> steps = new ArrayList<>();

        // WHEN
        LlmModelException thrown = assertThrows(LlmModelException.class,
                () -> lock.runExclusively(() -> steps.add("action")));

        // THEN
        assertEquals(HttpStatus.CONFLICT, thrown.getStatusCode());
        assertEquals(PostgresEvaluatorDeployLock.DEPLOY_IN_PROGRESS_MESSAGE, thrown.getReason());
        assertEquals(List.of(), steps);
        verify(transactionManager).rollback(eq(status));
        verify(transactionManager, never()).commit(any());
    }

    @Test
    @DisplayName("A null answer to the lock statement is taken as not acquired")
    void runExclusively_lockAnswerNull_throwsConflict() {
        // GIVEN
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class,
                PostgresEvaluatorDeployLock.DEPLOY_LOCK_KEY)).thenReturn(null);

        // WHEN
        LlmModelException thrown = assertThrows(LlmModelException.class,
                () -> lock.runExclusively(() -> "deployed"));

        // THEN
        assertEquals(HttpStatus.CONFLICT, thrown.getStatusCode());
    }

    @Test
    @DisplayName("A failing action rolls the transaction back, which releases the lock")
    void runExclusively_actionFails_rollsBackAndRethrows() {
        // GIVEN
        TransactionStatus status = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(status);
        when(jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class,
                PostgresEvaluatorDeployLock.DEPLOY_LOCK_KEY)).thenReturn(true);
        IllegalStateException failure = new IllegalStateException("T07 rejected the deploy");

        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> lock.runExclusively(() -> {
                    throw failure;
                }));

        // THEN
        assertEquals(failure, thrown);
        verify(transactionManager).rollback(eq(status));
    }
}
