package ar.edu.utn.frc.tup.p4.engine.runner;

import jakarta.annotation.PostConstruct;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Makes the opt-in execution of untrusted code on the developer machine explicit. */
@Slf4j
@Component
@Profile("!prod")
@NoArgsConstructor
@ConditionalOnProperty(prefix = "app.engine.local-node-runner", name = "enabled", havingValue = "true")
public class LocalNodeRunnerWarning {
    /** Logs once when this opt-in component starts. */
    @PostConstruct
    void warn() {
        log.warn("Local Node runner ACTIVE: student code and npm lifecycle scripts execute on this developer "
                + "machine without isolation. Never enable this on a shared or production service.");
    }
}
