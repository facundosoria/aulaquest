package ar.edu.utn.frc.tup.p4.challenges;

import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeCopyController;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeIntroController;
import ar.edu.utn.frc.tup.p4.challenges.controller.PracticalAuthoringController;
import ar.edu.utn.frc.tup.p4.challenges.controller.PracticalPublicationController;
import ar.edu.utn.frc.tup.p4.challenges.controller.TheoreticalAuthoringController;
import ar.edu.utn.frc.tup.p4.challenges.integration.GatewayPracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.integration.UnavailablePracticalFreezePort;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.challenges.service.CohortRoleMemo;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeArchivedOutbox;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePublishedOutbox;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeDraftTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCreationIdempotencyService;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyPracticalStep;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyProperties;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeOpeningSweep;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePublicationTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeIntro;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.PracticalPublicationFreeze;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationFreezeOrchestrator;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationFreezeTransactions;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Composes challenge handlers with shared infrastructure. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({PublicationRevisionProperties.class, ChallengeCopyProperties.class})
@Import({ChallengeController.class, ChallengeCopyController.class, ChallengeIntroController.class, PracticalAuthoringController.class,
        TheoreticalAuthoringController.class,
        DefinitionValidation.class, AcademicVersions.class,
        ChallengeAccess.class, CohortRoleMemo.class, ChallengeWriteLock.class, ChallengeAttemptQueries.class,
        ChallengeEditing.class, ChallengeLifecycle.class,
        ChallengeCopyService.class, ChallengeCopyTransactions.class, ChallengeCopyPracticalStep.class,
        ChallengeDraftTransactions.class, ChallengePublicationTransactions.class,
        ChallengeCreationIdempotencyService.class,
        ChallengeReads.class, ChallengeAuthoringParameters.class, ChallengeOpeningSweep.class,
        ChallengePreview.class, ChallengeIntro.class,
        ContentConfirmation.class, ChallengeArchivedOutbox.class,
        ChallengePublishedOutbox.class,
        PublicationRevisionGate.class, PublicationFreezeTransactions.class,
        PublicationFreezeOrchestrator.class, PracticalPublicationFreeze.class, PracticalPublicationController.class,
        UnavailablePracticalFreezePort.class, GatewayPracticalFreezePort.class})
public class ChallengesConfiguration {
}
