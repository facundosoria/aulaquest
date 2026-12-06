package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import org.springframework.stereotype.Component;

/**
 * The two rule sets that turn the indicators of an attempt into its profile.
 *
 * @param patterns recognizes the usage patterns
 * @param feedback builds the formative feedback
 */
@Component
record ProfileRules(AiUsagePatternRules patterns, AiUsageFeedbackRules feedback) {
}
