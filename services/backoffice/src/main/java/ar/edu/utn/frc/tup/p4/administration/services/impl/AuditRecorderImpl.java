package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSourceLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.regex.Pattern;

/** Persists an audit entry atomically with its caller's business mutation. */
@Service
@RequiredArgsConstructor
public class AuditRecorderImpl implements AuditRecorder, AuditSourceLookup {

    /** Stable default source used by local administrative actions. */
    private static final String DEFAULT_SOURCE = "backoffice-service";

    /** Event and entity type column limit. */
    private static final int TYPE_LENGTH = 64;

    /** Key, actor, source event and correlation identifier column limit. */
    private static final int IDENTIFIER_LENGTH = 100;

    /** Historical display name column limit. */
    private static final int DISPLAY_NAME_LENGTH = 200;

    /** Actor role column limit. */
    private static final int ROLE_LENGTH = 20;

    /** Source column limit. */
    private static final int SOURCE_LENGTH = 50;

    /** Uppercase words and digits separated by single underscores. */
    private static final Pattern TYPE_FORMAT = Pattern.compile("^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$");

    /** Local persistence, never a remote boundary. */
    private final AuditEntryRepository repository;

    /** Shared masking and plain-value policy. */
    private final AuditSnapshotSanitizer sanitizer;

    /** Trusted Gateway correlation context. */
    private final AuditCorrelationResolver correlationResolver;

    /** Pre-resolved identity; never performs directory work in a transaction. */
    private final AuditActorContext actorContext;

    /** Joins but never creates a transaction; the guard owns failure semantics.
     * @param record audit write contract
     */
    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public void record(AuditRecord record) {
        requireWritableTransaction();
        validate(record);
        String entityKey = stripNul(record.getEntityKey());
        String entityLabel = stripNul(record.getEntityLabel());
        String actorId = stripNul(record.getActorId());
        String actorRole = stripNul(record.getActorRole());
        String source = StringUtils.hasText(record.getSource()) ? stripNul(record.getSource()) : DEFAULT_SOURCE;
        String sourceEventId = stripNul(record.getSourceEventId());
        String correlationId = stripNul(
                record.getCorrelationId() == null ? correlationResolver.current() : record.getCorrelationId());
        String reason = stripNul(record.getReason());
        AuditEntry entry = new AuditEntry();
        entry.setOrganizationId(record.getOrganizationId());
        entry.setOccurredAt(record.getOccurredAt() == null ? Instant.now() : record.getOccurredAt());
        entry.setEventType(record.getEventType());
        entry.setEntityType(record.getEntityType());
        entry.setEntityKey(entityKey);
        entry.setEntityLabel(truncate(StringUtils.hasText(entityLabel) ? entityLabel : entityKey, DISPLAY_NAME_LENGTH));
        entry.setActorId(actorId);
        entry.setActorName(truncate(stripNul(resolveActorName(record, actorId)), DISPLAY_NAME_LENGTH));
        entry.setActorRole(actorRole);
        entry.setActorKind(record.getActorKind().name());
        entry.setOldValue(sanitizer.sanitize(record.getOldValue(), "oldValue", entityKey));
        entry.setNewValue(sanitizer.sanitize(record.getNewValue(), "newValue", entityKey));
        entry.setReason(StringUtils.hasText(reason) ? reason : null);
        entry.setCourseId(record.getCourseId());
        entry.setCorrelationId(truncate(correlationId, IDENTIFIER_LENGTH));
        entry.setSource(source);
        entry.setSourceEventId(sourceEventId);
        repository.save(entry);
    }

    /** Looks up an existing source event without accessing repositories directly.
     * @param source producing subsystem identifier
     * @param sourceEventId unique event identifier within that source
     * @return true when a row already exists
     */
    @Override
    @Transactional(readOnly = true)
    public boolean existsBySourceAndSourceEventId(String source, String sourceEventId) {
        return repository.existsBySourceAndSourceEventId(source, sourceEventId);
    }

    /** Applies explicit-name precedence and prevents cross-actor attribution.
     * @param record audit write contract
     * @param actorId normalized actor id from record
     * @return explicit or matching request name, otherwise null
     */
    private String resolveActorName(AuditRecord record, String actorId) {
        if (record.getActorName() != null) {
            return record.getActorName();
        }
        String contextActorId = stripNul(actorContext.getActorId());
        boolean sameActor = actorId != null && contextActorId != null
                && (actorId.equals(contextActorId)
                || actorId.trim().equals(contextActorId.trim()));
        return sameActor ? actorContext.getActorName() : null;
    }

    /** Rejects missing transactions before the repository can open its own. */
    private void requireWritableTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The audit entry requires an active transaction");
        }
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("The audit entry cannot be written inside a read-only transaction");
        }
    }

    /** Validates required routing, format and bounded database column widths.
     * @param record audit write contract
     */
    private void validate(AuditRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("The audit record must not be null");
        }
        if (record.getOrganizationId() == null) {
            throw new IllegalArgumentException("The audit record organizationId must not be null");
        }
        requireType(record.getEventType(), "eventType");
        requireType(record.getEntityType(), "entityType");
        String entityKey = stripNul(record.getEntityKey());
        if (!StringUtils.hasText(entityKey)) {
            throw new IllegalArgumentException("The audit record entityKey must not be blank");
        }
        requireMaxLength(entityKey, IDENTIFIER_LENGTH, "entityKey");
        if (record.getActorKind() == null) {
            throw new IllegalArgumentException("The audit record actorKind must not be null");
        }
        requireMaxLength(stripNul(record.getActorId()), IDENTIFIER_LENGTH, "actorId");
        requireMaxLength(stripNul(record.getActorRole()), ROLE_LENGTH, "actorRole");
        String source = StringUtils.hasText(record.getSource()) ? stripNul(record.getSource()) : DEFAULT_SOURCE;
        requireMaxLength(source, SOURCE_LENGTH, "source");
        requireMaxLength(stripNul(record.getSourceEventId()), IDENTIFIER_LENGTH, "sourceEventId");
    }

    /** Validates one SCREAMING_SNAKE_CASE type name and its storage width.
     * @param value type name
     * @param field field name for diagnostics
     */
    private void requireType(String value, String field) {
        if (!StringUtils.hasText(value) || !TYPE_FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("The audit record " + field + " must be in SCREAMING_SNAKE_CASE");
        }
        requireMaxLength(value, TYPE_LENGTH, field);
    }

    /** Enforces exact VARCHAR widths for fixed identifier and metadata columns.
     * @param value nullable normalized field value
     * @param maxLength database column width
     * @param field field name for diagnostics
     */
    private void requireMaxLength(String value, int maxLength, String field) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(
                    "The audit record " + field + " exceeds " + maxLength + " characters");
        }
    }

    /** Removes PostgreSQL-disallowed NUL bytes from persisted string fields.
     * @param value nullable text field
     * @return clean text without NUL characters
     */
    private String stripNul(String value) {
        return value == null || value.indexOf('\u0000') < 0 ? value : value.replace("\u0000", "");
    }

    /** Limits nullable text values to their target storage width.
     * @param value nullable string
     * @param maxLength column character limit
     * @return original text or its truncated prefix
     */
    private String truncate(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
