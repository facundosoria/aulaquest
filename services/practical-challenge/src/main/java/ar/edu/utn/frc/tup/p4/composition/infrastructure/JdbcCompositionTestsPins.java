package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionTestsPins;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads the tests commit an attempt was first dispatched with. The pin is the same row retest compares the current
 * tests of the challenge against, so this read answers exactly whether moving the tests branch would make an attempt
 * of the challenge look outdated.
 *
 * <p>It is not final on purpose: {@code @Repository} adds exception translation through a CGLIB subclass, which a
 * final class cannot have.
 */
@Repository
@SuppressWarnings({"PMD.CommentSize", "PMD.DesignForExtension"})
public class JdbcCompositionTestsPins implements CompositionTestsPins {

    /** Counts the pins of the challenge that name the exact tests commit. */
    private static final String COUNT_PINS = "SELECT COUNT(*) FROM sandbox_dispatch_pins p "
            + "JOIN attempts a ON a.attempt_id = p.attempt_id "
            + "WHERE a.practical_challenge_id = ? AND p.tests_sha = ?";

    /** Read-only database access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the reader.
     * @param jdbcTemplate read-only database access
     */
    public JdbcCompositionTestsPins(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /**
     * Answers whether any attempt of the challenge was dispatched with the given tests commit.
     * @param challengeId the challenge
     * @param testsSha the tests commit
     * @return true when at least one attempt of the challenge is pinned to it
     */
    @Override
    public boolean anyAttemptPinnedTo(String challengeId, String testsSha) {
        Long count = jdbc.queryForObject(COUNT_PINS, Long.class, challengeId, testsSha);
        return count != null && count > 0;
    }
}
