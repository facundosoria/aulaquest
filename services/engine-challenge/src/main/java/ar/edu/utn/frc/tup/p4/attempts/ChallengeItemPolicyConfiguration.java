package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.attempts.controller.ChallengeItemPolicyController;
import ar.edu.utn.frc.tup.p4.attempts.service.ChallengeItemPolicyQuery;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Wires the student's item-policy read (#489).
 * It needs the opening rules and the intro checks:
 * it joins the full composition only.
 */
@Configuration(proxyBeanMethods = false)
@Import({ChallengeItemPolicyController.class, ChallengeItemPolicyQuery.class})
public class ChallengeItemPolicyConfiguration {
}
