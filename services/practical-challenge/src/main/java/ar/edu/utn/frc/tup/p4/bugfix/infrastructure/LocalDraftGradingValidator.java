package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.DraftGradingValidator;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Simulates grading acceptance for local development without contacting Sandbox. */
@Slf4j
@Component
@NoArgsConstructor
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "local", matchIfMissing = true)
public class LocalDraftGradingValidator implements DraftGradingValidator {

    /** {@inheritDoc} */
    @Override
    public void validate(String gradingConfig) {
        log.warn("Simulating draft grading validation locally; grading.yml was not checked by Sandbox");
    }
}
