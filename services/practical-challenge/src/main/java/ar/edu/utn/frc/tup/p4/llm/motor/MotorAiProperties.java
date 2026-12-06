package ar.edu.utn.frc.tup.p4.llm.motor;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import lombok.Getter;
import lombok.Setter;

/** Explicit rollout gate for Motor's M2M contract. */
@Component
@ConfigurationProperties(prefix = "app.llm.motor")
@lombok.NoArgsConstructor
@Getter
@Setter
@SuppressWarnings("PMD.CommentSize")
public class MotorAiProperties {
    /** Explicit rollout switch. */
    private boolean enabled;
    /** Derives the NO_CHAT terminal result locally when the student never opened the tutor. */
    private boolean noChatTerminalEnabled;
    /** Confirmed Motor endpoint through Gateway. */
    private String path = "/api/engine-challenge/attempts/{attemptId}/ai-evaluation";
    /** Motor service-token audience. */
    private String audience = "engine-challenge-service";
    /** Dedicated AI evaluation permission. */
    private String scope = "practical-challenge.ai-evaluation.write";
}
