package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionValidationService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationContentGate;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationEvidenceSource;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.application.RuntimeDigests;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Wires the publication services, which are plain classes so the domain stays free of Spring. */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class PublicationConfiguration {

    /**
     * The idempotent freeze.
     * @param store the durable publications
     * @param clock the time source
     * @return the service
     */
    @Bean
    PublicationService publicationService(PublicationStore store, Clock clock) {
        return new PublicationService(store, clock);
    }

    /**
     * Observes the canonical state of a challenge.
     * @param canonical the canonical template
     * @param validation the composition verdict
     * @param templates the immutable template sources
     * @param digests the verified runtime digests
     * @param challenges the persisted challenges, the language fallback of the frontend template pin
     * @return the source
     */
    @Bean
    PublicationEvidenceSource publicationEvidenceSource(CanonicalTemplateSource canonical,
            CompositionValidationService validation, ComponentTemplateSources templates, RuntimeDigests digests,
            PracticalChallengeJpaRepository challenges) {
        return new PublicationEvidenceSource(canonical, validation, templates, digests,
                challengeId -> challenges.findByIdWithCatalog(challengeId)
                        .map(ComponentTemplateSources::languageOf).orElse(null));
    }

    /**
     * The content gate of a publication.
     * @param challenges the persisted challenges
     * @param workspace reads what a challenge template lacks
     * @param snapshots reads the starter template a new challenge is generated from
     * @param bugFix baselines of bug-fixing challenges
     * @param refactoring baselines of refactoring challenges
     * @return the gate
     */
    @Bean
    PublicationContentGate publicationContentGate(PracticalChallengeJpaRepository challenges,
            WorkspaceService workspace, TemplateSnapshotService snapshots, ObjectProvider<BugFixBaselineService> bugFix,
            ObjectProvider<RefactoringBaselineService> refactoring) {
        return new ChallengeContentPublicationGate(challenges, workspace, snapshots, bugFix, refactoring);
    }

    /**
     * The Motor-facing freeze, switched by {@code app.publication.freeze-enabled}.
     * @param properties the settings
     * @param evidence the evidence source
     * @param service the idempotent freeze
     * @param store the durable publications
     * @param challenges the persisted challenges, which decide who owns a challenge
     * @param contentGate judges the content that would be published
     * @return the facade
     */
    @Bean
    PublicationFreezeService publicationFreezeService(PublicationProperties properties,
            PublicationEvidenceSource evidence, PublicationService service, PublicationStore store,
            PracticalChallengeJpaRepository challenges, PublicationContentGate contentGate) {
        return new PublicationFreezeService(properties::isFreezeEnabled, evidence, service, store,
                challenges::existsByIdAndOrganizationId, contentGate);
    }
}
