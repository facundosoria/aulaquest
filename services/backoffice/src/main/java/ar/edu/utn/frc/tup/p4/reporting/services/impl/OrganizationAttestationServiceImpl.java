package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationAttestationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registers the organizations the Gateway attests for people. A bounded
 * cache skips the database for an organization already stored (until its
 * entry expires) or that just failed (until the backoff ends).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OrganizationAttestationServiceImpl implements OrganizationAttestationService {

    /**
     * How long a stored organization is skipped. The expiry also
     * re-registers a row deleted by hand.
     */
    static final Duration ATTESTED_TTL = Duration.ofHours(1);

    /** How long a failed organization waits before the next insert attempt. */
    static final Duration FAILURE_BACKOFF = Duration.ofMinutes(1);

    /**
     * Cache cap. Reaching it empties the cache, which only repeats an
     * idempotent insert.
     */
    static final int MAX_TRACKED = 10_000;

    /** Principal type the Gateway sends for a person. */
    private static final String PRINCIPAL_TYPE_USER = "user";

    /** Durable organization status snapshot. */
    private final OrganizationStatusRepository organizationStatusRepository;

    /** Clock that dates the cache entries. */
    private final Clock clock;

    /** Organization to the instant until which it is skipped. */
    private final Map<UUID, Instant> skipUntil = new ConcurrentHashMap<>();

    /**
     * {@inheritDoc}
     */
    @Override
    public void attest(String principalType, String organizationHeader) {
        if (principalType == null || !PRINCIPAL_TYPE_USER.equals(principalType.trim().toLowerCase(Locale.ROOT))
                || organizationHeader == null || organizationHeader.isBlank()) {
            return;
        }
        UUID organizationId;
        try {
            organizationId = UUID.fromString(organizationHeader.trim());
        } catch (IllegalArgumentException invalidUuid) {
            return;
        }
        Instant now = clock.instant();
        Instant skippedUntil = skipUntil.get(organizationId);
        if (skippedUntil != null && now.isBefore(skippedUntil)) {
            return;
        }
        try {
            organizationStatusRepository.registerIfAbsent(organizationId);
            remember(organizationId, now.plus(ATTESTED_TTL));
        } catch (RuntimeException failure) {
            remember(organizationId, now.plus(FAILURE_BACKOFF));
            log.warn("Could not register attested organization {} ({})", organizationId,
                    failure.getClass().getSimpleName());
        }
    }

    private void remember(UUID organizationId, Instant until) {
        if (skipUntil.size() >= MAX_TRACKED && !skipUntil.containsKey(organizationId)) {
            skipUntil.clear();
        }
        skipUntil.put(organizationId, until);
    }
}
