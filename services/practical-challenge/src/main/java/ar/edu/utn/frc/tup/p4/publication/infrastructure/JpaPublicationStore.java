package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.domain.FrozenComponent;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** JPA adapter of the append-only publication store. */
@Component
public final class JpaPublicationStore implements PublicationStore {

    /** Publication rows. */
    private final PublicationRepository repository;

    /**
     * Creates the adapter.
     * @param publications the rows
     */
    public JpaPublicationStore(PublicationRepository publications) {
        this.repository = publications;
    }

    @Override
    public Optional<StoredPublication> findByOperation(String challengeId, String operationId) {
        return repository.findByChallengeIdAndOperationId(challengeId, operationId)
                .map(JpaPublicationStore::toStored);
    }

    @Override
    public Optional<StoredPublication> findLatest(String challengeId) {
        return repository.findFirstByChallengeIdOrderByRevisionNumberDesc(challengeId)
                .map(JpaPublicationStore::toStored);
    }

    @Override
    public List<StoredPublication> findAll(String challengeId) {
        return repository.findByChallengeIdOrderByRevisionNumberAsc(challengeId).stream()
                .map(JpaPublicationStore::toStored).toList();
    }

    @Override
    public StoredPublication save(StoredPublication publication) {
        try {
            return toStored(repository.saveAndFlush(toEntity(publication)));
        } catch (DataIntegrityViolationException duplicate) {
            throw new DuplicatePublicationException(duplicate);
        }
    }

    private static PublicationEntity toEntity(StoredPublication stored) {
        PublicationSnapshot snapshot = stored.snapshot();
        return PublicationEntity.builder().challengeId(snapshot.challengeId()).operationId(stored.operationId())
                .fingerprint(stored.fingerprint()).draftRevision(snapshot.draftRevision())
                .mainSha(snapshot.mainSha()).testsSha(snapshot.testsSha())
                .ledgerVersionId(snapshot.ledgerVersionId()).compositionSha256(snapshot.compositionSha256())
                .compositionCanonicalSha256(snapshot.compositionCanonicalSha256())
                .evaluationSha256(snapshot.evaluationSha256()).revision(snapshot.revision())
                .compositionJson(snapshot.compositionJson())
                .declaredComponents(snapshot.declaredComponents())
                .createdAt(stored.createdAt()).revisionNumber(stored.revisionNumber())
                .components(snapshot.components().stream().map(JpaPublicationStore::toRow).toList()).build();
    }

    private static FrozenComponentRow toRow(FrozenComponent component) {
        return new FrozenComponentRow(component.id(), component.technologyId(), component.runtimeRef(),
                component.runtimeDigest(), component.function(), component.root(),
                component.templateRepository(), component.templateCommitSha());
    }

    private static StoredPublication toStored(PublicationEntity entity) {
        List<FrozenComponent> components = entity.getComponents().stream()
                .map(row -> new FrozenComponent(row.getComponentId(), row.getTechnologyId(), row.getRuntimeRef(),
                        row.getRuntimeDigest(), row.getFunction(), row.getRoot(), row.getTemplateRepository(),
                        row.getTemplateCommitSha()))
                .toList();
        PublicationSnapshot snapshot = new PublicationSnapshot(entity.getChallengeId(), entity.getDraftRevision(),
                entity.getMainSha(), entity.getTestsSha(), entity.getLedgerVersionId(),
                entity.getCompositionSha256(), entity.getCompositionCanonicalSha256(), entity.getEvaluationSha256(),
                components, entity.getRevision(), entity.getCompositionJson(),
                entity.getDeclaredComponents());
        return new StoredPublication(entity.getOperationId(), entity.getFingerprint(), snapshot,
                entity.getCreatedAt(), entity.getRevisionNumber());
    }
}
