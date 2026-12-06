package ar.edu.utn.frc.tup.p4.challenges.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Recovery tuning for copy-to-cohort operations.
 * @param enabled whether the recovery worker runs
 * @param intervalMs delay between recovery pages
 * @param initialDelayMs delay before the first recovery page
 * @param batchSize operations per recovery page
 * @param baseDelayMs first backoff delay after an unknown remote outcome
 * @param maxDelayMs backoff ceiling; later attempts keep this pace until the operation exhausts its attempts and fails
 */
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.challenge-copy")
public record ChallengeCopyProperties(
        boolean enabled,
        long intervalMs,
        long initialDelayMs,
        int batchSize,
        long baseDelayMs,
        long maxDelayMs) {
}
