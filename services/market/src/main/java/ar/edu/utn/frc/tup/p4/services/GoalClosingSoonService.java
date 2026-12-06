package ar.edu.utn.frc.tup.p4.services;

/**
 * Domain service evaluating and recording closing-soon notification intents
 * for collective goals (US-9479 T03 / Task-9561).
 */
public interface GoalClosingSoonService {

    /**
     * Identifies candidate open collective goals closing within the configured
     * time window and records a closing-soon notification intent for each in
     * an isolated transaction.
     */
    void notifyClosingSoon();
}
