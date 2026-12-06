package ar.edu.utn.frc.tup.p4.bootstrap;

import ar.edu.utn.frc.tup.p4.attempts.AttemptClosureConfiguration;
import ar.edu.utn.frc.tup.p4.attempts.AttemptConfiguration;
import ar.edu.utn.frc.tup.p4.attempts.AttemptQueryConfiguration;
import ar.edu.utn.frc.tup.p4.attempts.ChallengeItemPolicyConfiguration;
import ar.edu.utn.frc.tup.p4.attempts.IncomingFactsConfiguration;
import ar.edu.utn.frc.tup.p4.challenges.ChallengesConfiguration;
import ar.edu.utn.frc.tup.p4.outbox.OutboxConfiguration;
import ar.edu.utn.frc.tup.p4.progress.ProgressConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Explicit composition of every business capability. */
@Configuration(proxyBeanMethods = false)
@Import({ChallengesConfiguration.class, AttemptConfiguration.class, AttemptQueryConfiguration.class,
        AttemptClosureConfiguration.class, IncomingFactsConfiguration.class, ProgressConfiguration.class,
        OutboxConfiguration.class, ChallengeItemPolicyConfiguration.class, EngineBackground.class})
public class EngineComposition {
}
