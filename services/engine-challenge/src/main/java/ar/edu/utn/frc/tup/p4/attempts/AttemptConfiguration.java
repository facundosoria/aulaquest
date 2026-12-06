package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptOpeningController;
import ar.edu.utn.frc.tup.p4.attempts.integration.GatewayAttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptReversalEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationScheduler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningRules;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions;
import ar.edu.utn.frc.tup.p4.attempts.service.XpPenaltySourceRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.XpPenaltyPolicyResolver;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResumption;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.attempts.service.NodeOverrideProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotCapture;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.CohortRoleMemo;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalProvisioningProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Wires attempt opening with the challenge content receipt capability. */
@Configuration(proxyBeanMethods = false)
@Import({AttemptOpeningController.class, AttemptOpeningService.class, AttemptOpeningTransactions.class, XpPenaltySourceRecorder.class,
        AttemptOpeningRules.class, AttemptResumption.class, GatewayAttemptOpeningOperations.class,
        PracticalProvisioningProperties.class, NodeOverrideProperties.class, RewardSnapshotCapture.class, XpPenaltyPolicyResolver.class,
        AcademicVersions.class,
        ChallengeAccess.class, CohortRoleMemo.class, ChallengeWriteLock.class, ChallengeEditing.class, DefinitionValidation.class,
        ContentConfirmation.class, AttemptClosureOutbox.class, AttemptClosureEventAssembler.class,
        AttemptReversalEventAssembler.class, AttemptRewardRules.class,
        AttemptExpirationScheduler.class, PracticalProvisioningConfiguration.class,
        AttemptExceptionalClosure.class})
public class AttemptConfiguration {
}
