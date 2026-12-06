package ar.edu.utn.frc.tup.p4.sql.git;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Snapshots of the SQL answers kept in Git, one per attempt.
 */
public interface AttemptSqlAnswerSnapshotJpaRepository extends JpaRepository<AttemptSqlAnswerSnapshotEntity, String> {
}
