package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.RequestIdempotencyEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.IdempotentOperation;
import ar.edu.utn.frc.tup.p4.repositories.RequestIdempotencyRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Issue #180: makes {@code POST /items} and {@code POST /contents} safe to retry with an {@code Idempotency-Key}.
 *
 * <p>The key is claimed in the same transaction that creates the resource: if the creation fails, the claim goes
 * away with it. A concurrent request with the same key blocks on the primary key until the first one commits, then
 * collides and replays the stored response. Without a key nothing of this runs.</p>
 */
@Service
public class IdempotentCreation {

    /** The header name, as the clients send it. */
    public static final String HEADER = "Idempotency-Key";

    /** Shortest accepted key. */
    private static final int MIN_LENGTH = 8;
    /** Longest accepted key; the column holds the same amount. */
    private static final int MAX_LENGTH = 128;
    /** First visible ASCII character. */
    private static final char FIRST_VISIBLE = '!';
    /** Last visible ASCII character. */
    private static final char LAST_VISIBLE = '~';

    /** The claimed keys. */
    private final RequestIdempotencyRepository claims;
    /** Serializes the response to replay it, and the request to fingerprint it. */
    private final ObjectMapper mapper;
    /** The transaction of the claim plus the creation. */
    private final TransactionTemplate transactions;
    /** When a key is claimed. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param repository the claimed keys
     * @param jsonMapper the application JSON mapper
     * @param manager    the transaction manager
     * @param appClock   the application clock
     */
    public IdempotentCreation(final RequestIdempotencyRepository repository, final ObjectMapper jsonMapper,
                              final PlatformTransactionManager manager, final Clock appClock) {
        this.claims = repository;
        this.mapper = jsonMapper;
        this.transactions = new TransactionTemplate(manager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.clock = appClock;
    }

    /**
     * A creation result: the status and the body the endpoint answers with.
     *
     * @param status the HTTP status
     * @param body   the response body
     * @param <T>    the body type
     */
    public record Outcome<T>(HttpStatus status, T body) {
    }

    /**
     * The scope and content of a request with a key.
     *
     * @param organizationId HU112: the organization of the caller
     * @param principalId    the caller
     * @param operation      the endpoint
     * @param key            the {@code Idempotency-Key} header
     * @param request        what identifies the request: its body and, if any, the parameters that change it
     */
    public record Call(UUID organizationId, String principalId, IdempotentOperation operation, String key,
                       Map<String, Object> request) {
    }

    /**
     * Runs the creation once per key and replays its response afterwards.
     *
     * @param call     the scope and content of the request
     * @param bodyType the response body type, to read a stored response back
     * @param creation the creation; it joins the transaction of the claim
     * @param <T>      the body type
     * @return the response of this creation, or the original one when the key was already used
     * @throws TheoryException 400 when the key is not 8 to 128 visible ASCII characters, 409
     *                         ({@link TheoryErrorCode#THEORY_IDEMPOTENCY_KEY_REUSED}) when the key was used with a
     *                         different request
     */
    public <T> Outcome<T> create(final Call call, final Class<T> bodyType, final Supplier<Outcome<T>> creation) {
        validate(call.key());
        final RequestIdempotencyEntity.Key id = new RequestIdempotencyEntity.Key(call.organizationId(),
                call.principalId(), call.operation(), call.key());
        final String fingerprint = fingerprint(call);
        final Optional<Outcome<T>> previous = replay(id, fingerprint, bodyType);
        if (previous.isPresent()) {
            return previous.get();
        }
        try {
            return claimAndCreate(id, fingerprint, creation);
        } catch (DataAccessException | TransactionException failure) {
            // A concurrent request with the same key committed first: answer what it answered.
            final Optional<Outcome<T>> winner = replay(id, fingerprint, bodyType);
            if (winner.isPresent()) {
                return winner.get();
            }
            // Another request without this key won a different constraint, e.g. the same HU84 origin. The failed
            // transaction is already aborted in PostgreSQL and fully rolled back, so the creation runs once more in
            // a fresh one, where it sees the winner (an origin replay answers 200 with the existing item).
            return claimAndCreate(id, fingerprint, creation);
        }
    }

    private <T> Outcome<T> claimAndCreate(final RequestIdempotencyEntity.Key id, final String fingerprint,
                                          final Supplier<Outcome<T>> creation) {
        return transactions.execute(status -> {
            final RequestIdempotencyEntity claim = claims.saveAndFlush(
                    new RequestIdempotencyEntity(id, fingerprint, clock.instant()));
            final Outcome<T> outcome = creation.get();
            claim.complete(outcome.status().value(), mapper.writeValueAsString(outcome.body()));
            claims.save(claim);
            return outcome;
        });
    }

    /**
     * Rejects a key that is too short, too long or has characters outside visible ASCII.
     *
     * @param key the header value
     */
    static void validate(final String key) {
        if (key.length() < MIN_LENGTH || key.length() > MAX_LENGTH
                || key.chars().anyMatch(character -> character < FIRST_VISIBLE || character > LAST_VISIBLE)) {
            throw new TheoryException(TheoryErrorCode.VALIDATION_ERROR,
                    HEADER + ": request.idempotency_key.invalid; must contain 8 to 128 visible ASCII characters");
        }
    }

    private <T> Optional<Outcome<T>> replay(final RequestIdempotencyEntity.Key id, final String fingerprint,
                                            final Class<T> bodyType) {
        return claims.findById(id).map(stored -> {
            if (!stored.getRequestFingerprint().equals(fingerprint)) {
                throw new TheoryException(TheoryErrorCode.THEORY_IDEMPOTENCY_KEY_REUSED,
                        HEADER + ": request.idempotency_key.reused; the key was already used with a different request");
            }
            return new Outcome<>(HttpStatus.valueOf(stored.getResponseStatus()),
                    mapper.readValue(stored.getResponseBody(), bodyType));
        });
    }

    /**
     * SHA-256 of the request in canonical JSON: the object keys are sorted, so the order in which the client
     * sent them does not change it.
     *
     * @param call the request with its key
     * @return lowercase hexadecimal SHA-256
     */
    private String fingerprint(final Call call) {
        final Object canonical = canonical(mapper.convertValue(call.request(), Object.class));
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsString(canonical).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static Object canonical(final Object node) {
        if (node instanceof Map<?, ?> map) {
            final Map<String, Object> sorted = new TreeMap<>();
            map.forEach((name, value) -> sorted.put(String.valueOf(name), canonical(value)));
            return sorted;
        }
        if (node instanceof List<?> list) {
            return list.stream().map(IdempotentCreation::canonical).toList();
        }
        return node;
    }
}
