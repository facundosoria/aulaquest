package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Makes {@code POST /sections/{sectionId}/nodes} idempotent when the client sends an
 * {@code Idempotency-Key} (#413). The key row and the node are written in one transaction:
 * a failure releases the key too, and a concurrent twin waits on the key row until the
 * first request commits, then replays its response. Mirrors the challenge creation
 * idempotency of the engine service.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class NodeCreationIdempotencyService {

    /** Header that carries the key. */
    public static final String HEADER = "Idempotency-Key";

    /** Shortest accepted key. */
    private static final int MIN_LENGTH = 8;

    /** Longest accepted key; the column of the claim table holds the same amount. */
    private static final int MAX_LENGTH = 128;

    /** First visible ASCII character (the exclamation mark). */
    private static final int FIRST_VISIBLE = '!';

    /** Last visible ASCII character (the tilde). */
    private static final int LAST_VISIBLE = '~';

    /** Author used when the request carries no user (internal callers). */
    private static final UUID NO_AUTHOR = new UUID(0L, 0L);

    /** Claims the key unless a row already holds it; a concurrent claim waits for the first. */
    private static final String CLAIM_SQL = "INSERT INTO node_creation_idempotency "
            + "(organization_id, author_id, idempotency_key, request_fingerprint, section_id, created_at) "
            + "VALUES (:organizationId, :authorId, :key, :fingerprint, :sectionId, :createdAt) "
            + "ON CONFLICT DO NOTHING";

    /** Reads the claim holding its row lock until the transaction ends. */
    private static final String FIND_FOR_UPDATE_SQL = "SELECT request_fingerprint, response_body "
            + "FROM node_creation_idempotency WHERE organization_id = :organizationId "
            + "AND author_id = :authorId AND idempotency_key = :key FOR UPDATE";

    /** Stores the original response on the claim. */
    private static final String COMPLETE_SQL = "UPDATE node_creation_idempotency "
            + "SET node_id = :nodeId, response_body = :responseBody WHERE organization_id = :organizationId "
            + "AND author_id = :authorId AND idempotency_key = :key";

    /** Access to the claim table. */
    private final NamedParameterJdbcTemplate jdbc;

    /** Serializes the original response so a replay returns it as it was. */
    private final ObjectMapper mapper;

    /**
     * Rejects a key that is too short, too long or has characters outside visible ASCII.
     * @param key header value; null means the client did not ask for idempotency
     */
    public static void validate(String key) {
        if (key == null) {
            return;
        }
        if (key.length() < MIN_LENGTH || key.length() > MAX_LENGTH
                || key.chars().anyMatch(character -> character < FIRST_VISIBLE || character > LAST_VISIBLE)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.idempotency-key-invalid");
        }
    }

    /**
     * Stable digest of the request: the section and every field of the body, each one
     * after its own length so no value can be mistaken for the boundary between two.
     * @param sectionId section of the path
     * @param req body of the creation
     * @return lowercase hexadecimal SHA-256
     */
    public static String fingerprint(UUID sectionId, NodeRequest req) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
        for (String field : List.of(sectionId.toString(), Objects.toString(req, ""))) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Creates the node once per key and replays the original response afterwards.
     * @param sectionId section of the path
     * @param req body of the creation
     * @param authorId authenticated author the key belongs to; null for internal callers
     * @param key validated idempotency key
     * @param creation creates the node; it joins this transaction and runs at most once per key
     * @return the node just created, or the original response when the key was already used
     */
    @Transactional
    public NodeResponse create(UUID sectionId, NodeRequest req, UUID authorId, String key,
                               Supplier<NodeResponse> creation) {
        String fingerprint = fingerprint(sectionId, req);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organizationId", OrganizationContext.requireCurrent())
                .addValue("authorId", authorId != null ? authorId : NO_AUTHOR)
                .addValue("key", key)
                .addValue("fingerprint", fingerprint)
                .addValue("sectionId", sectionId)
                .addValue("createdAt", Timestamp.from(Instant.now()));
        int claimed = jdbc.update(CLAIM_SQL, params);
        Map<String, Object> row = jdbc.queryForMap(FIND_FOR_UPDATE_SQL, params);
        if (!fingerprint.equals(row.get("request_fingerprint"))) {
            throw new ApiException(HttpStatus.CONFLICT, "node.idempotency-key-conflict");
        }
        Object stored = row.get("response_body");
        if (claimed == 0) {
            if (stored == null) {
                throw new IllegalStateException("Idempotency claim has no stored response");
            }
            return read(stored.toString());
        }
        NodeResponse response = creation.get();
        params.addValue("nodeId", response.id()).addValue("responseBody", write(response));
        jdbc.update(COMPLETE_SQL, params);
        return response;
    }

    private NodeResponse read(String body) {
        try {
            return mapper.readValue(body, NodeResponse.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored node response is invalid", exception);
        }
    }

    private String write(NodeResponse response) {
        try {
            return mapper.writeValueAsString(response);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Node response cannot be serialized", exception);
        }
    }
}
