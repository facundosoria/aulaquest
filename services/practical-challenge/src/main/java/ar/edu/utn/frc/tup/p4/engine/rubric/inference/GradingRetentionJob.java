package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.services.LlmGradingRetentionService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily bounded in-process cleanup. Multiple replicas are safe without a separate scheduler service. */
@Component
@EnableConfigurationProperties(GradingRetentionProperties.class)
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingRetentionJob {

    /** Transactional service is invoked through its Spring proxy, never by self-invocation. */
    private final LlmGradingRetentionService retention;

    /** Runs in UTC; cron may be disabled with '-' using the deployment property. */
    @Scheduled(cron = "${app.engine.grading.retention.cron}", zone = "UTC")
    public void eraseExpiredPayloads() {
        retention.eraseExpiredBatch();
    }
}
