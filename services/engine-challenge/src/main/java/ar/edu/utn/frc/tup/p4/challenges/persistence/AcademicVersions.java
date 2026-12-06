package ar.edu.utn.frc.tup.p4.challenges.persistence;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

/** Stores complete academic snapshots within the caller's transaction. */
@Repository
@RequiredArgsConstructor
public class AcademicVersions {
    /** Existing mapped version repository. */
    private final ChallengeVersionRepository rows;

    /** Creates the initial snapshot.
     * @param challenge identity
     * @param definition academic values
     * @param author creator
     * @param at creation time
     * @return saved version one
     */
    public ChallengeVersionEntity initial(UUID challenge, AcademicDefinition definition, UUID author, LocalDateTime at) {
        return rows.save(snapshot(challenge, 1, definition, EnumSet.noneOf(VersionedField.class), author, at));
    }

    /** @param previous previous snapshot
     * @param definition proposed values
     * @param changed changed fields
     * @param editor editor identity
     * @param at edit time
     * @return saved next snapshot */
    public ChallengeVersionEntity next(ChallengeVersionEntity previous, AcademicDefinition definition,
            Set<VersionedField> changed, UUID editor, LocalDateTime at) {
        int number = previous.getVersionNumber() + 1;
        try {
            return rows.saveAndFlush(snapshot(previous.getChallengeId(), number, definition, changed, editor, at));
        } catch (DataIntegrityViolationException conflict) {
            throw new StaleVersionException(
                    "Otra edición ya creó la versión " + number + " del desafío " + previous.getChallengeId()
                            + ": hay que recargar el desafío y volver a editar", conflict);
        }
    }

    /**
     * Renumbers a draft's single snapshot in place: no new row is
     * created, but the number moves so a stale base_version gets 409.
     * @param row draft snapshot to renumber
     * @param definition replacement values
     * @return saved snapshot carrying the advanced number
     */
    public ChallengeVersionEntity advance(ChallengeVersionEntity row, AcademicDefinition definition) {
        write(row, definition);
        row.setVersionNumber(row.getVersionNumber() + 1);
        try {
            return rows.saveAndFlush(row);
        } catch (DataIntegrityViolationException conflict) {
            throw new StaleVersionException(
                    "A concurrent edit already created version " + row.getVersionNumber()
                            + " of challenge " + row.getChallengeId()
                            + ": reload the challenge and edit again", conflict);
        }
    }

    /** Replaces only a draft's academic values.
     * @param row draft snapshot
     * @param definition replacement values
     * @return saved existing snapshot
     */
    public ChallengeVersionEntity overwrite(ChallengeVersionEntity row, AcademicDefinition definition) {
        write(row, definition);
        return rows.save(row);
    }

    /** Resolves the currently selected snapshot.
     * @param challenge identity and current number
     * @return current snapshot
     */
    public ChallengeVersionEntity current(ChallengeEntity challenge) {
        return numbered(challenge.getId(), challenge.getCurrentVersion());
    }

    /** Resolves a numbered historical snapshot.
     * @param challenge identity
     * @param number academic version
     * @return requested snapshot
     */
    public ChallengeVersionEntity numbered(UUID challenge, Integer number) {
        return rows.findByChallengeIdAndVersionNumber(challenge, number)
                .orElseThrow(() -> new ChallengeVersionNotFoundException(
                        "No existe la versión " + number + " del desafío " + challenge));
    }

    /** Resolves the immutable version pinned by an attempt.
     * @param attempt stored attempt
     * @return pinned snapshot
     */
    public ChallengeVersionEntity pinned(AttemptEntity attempt) {
        return rows.findById(attempt.getChallengeVersionId())
                .orElseThrow(() -> new ChallengeVersionNotFoundException(
                        "No existe la versión " + attempt.getChallengeVersionId() + " del intento " + attempt.getId()));
    }

    /** Reads snapshots newest first.
     * @param challenge identity
     * @return historical snapshots
     */
    public List<ChallengeVersionEntity> history(UUID challenge) {
        return rows.findByChallengeIdOrderByVersionNumberDesc(challenge);
    }

    /** Reads academic values without applying write-time validation.
     * Legacy obligatoriness stays on the row for history; the due date remains
     * part of the attempt deadline definition.
     * @param row stored snapshot
     * @return immutable academic values
     */
    public static AcademicDefinition definition(ChallengeVersionEntity row) {
        return new AcademicDefinition(row.getTitle(), row.getDescription(), row.getDifficulty(),
                row.getRetries(), row.getApprovalThreshold(), row.getContentReference(), row.getDueDate(),
                VersionSettingsColumns.read(row), XpSemantics.fromStored(row.getXpSemantics()));
    }

    private ChallengeVersionEntity snapshot(UUID challenge, int number, AcademicDefinition definition,
            Set<VersionedField> changed, UUID editor, LocalDateTime at) {
        ChallengeVersionEntity row = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(challenge)
                .versionNumber(number).changedFields(changed).createdBy(editor).createdAt(at).build();
        write(row, definition);
        return row;
    }

    private static void write(ChallengeVersionEntity row, AcademicDefinition definition) {
        row.setTitle(definition.title());
        row.setDescription(definition.description());
        row.setDifficulty(definition.difficulty());
        row.setMandatory(null);
        row.setRetries(definition.retries());
        row.setApprovalThreshold(definition.approvalThreshold());
        row.setContentReference(definition.contentReference());
        row.setDueDate(definition.dueDate());
        row.setXpSemantics(definition.xpSemantics());
        VersionSettingsColumns.write(row, definition.settings());
    }
}
