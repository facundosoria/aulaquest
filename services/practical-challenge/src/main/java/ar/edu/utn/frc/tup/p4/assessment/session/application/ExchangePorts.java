package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import org.springframework.stereotype.Component;

/**
 * The ports of the dependencies the exchange uses, grouped so the step that opens a
 * session takes them as one.
 *
 * @param eligibility eligibility rule of the environment (HU-24)
 * @param deadlines deadline of the attempts (T03)
 * @param closes close of the attempts (HU-25, HU-26)
 * @param environment stack and AI policy of the challenge (T02)
 * @param gitRemote Git remote of a session (E04)
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public record ExchangePorts(EnvironmentEligibilityPort eligibility, AttemptDeadlinePort deadlines,
        AttemptClosePort closes, ChallengeEnvironmentPort environment, GitRemotePort gitRemote) {
}
