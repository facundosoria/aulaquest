package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Seeds the template ledger of challenges that became READY before the provisioning job recorded a baseline.
 * Without a ledger version a publication freeze refuses them with TEMPLATE_VERSION_PENDING forever, and a
 * bug-fixing one never had its run of the original code requested. It runs once at startup and is idempotent:
 * the coordinator never duplicates an existing version and skips a challenge whose template is being written, so
 * concurrent replicas and later restarts find nothing left to do. A failure on one challenge is logged and never
 * stops the rest or the startup.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.template-ledger.baseline-backfill", name = "enabled", havingValue = "true",
        matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class ProvisionedBaselineBackfill implements ApplicationRunner {

    /** Challenges read per page. */
    static final int PAGE_SIZE = 100;

    /** Full ref name of the public template branch. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref name of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Lists the READY challenges without a ledger version. */
    private final PracticalChallengeJpaRepository challenges;

    /** Records the baseline under the same guard the provisioning job uses. */
    private final TemplateWriteCoordinator coordinator;

    /** Requests the bug-fixing and refactoring baselines, which ignore challenges of other types. */
    private final ApplicationEventPublisher events;

    /**
     * {@inheritDoc}
     */
    @Override
    public void run(ApplicationArguments args) {
        backfill();
    }

    /**
     * Records a baseline for every READY challenge without a ledger version.
     * @return how many challenges got a baseline
     */
    int backfill() {
        int seeded = 0;
        int failed = 0;
        String afterId = "";
        List<UnversionedTemplate> page;
        do {
            page = challenges.findReadyWithoutTemplateVersion(ProvisioningStatus.READY, afterId,
                    PageRequest.of(0, PAGE_SIZE));
            for (UnversionedTemplate template : page) {
                afterId = template.challengeId();
                try {
                    if (seed(template)) {
                        seeded++;
                    }
                } catch (RuntimeException failure) {
                    failed++;
                    log.warn("The template ledger baseline of challenge {} could not be backfilled: {}",
                            template.challengeId(), failure.getMessage());
                }
            }
        } while (page.size() == PAGE_SIZE);
        if (seeded > 0 || failed > 0) {
            log.info("Template ledger baseline backfill: {} seeded, {} failed", seeded, failed);
        }
        return seeded;
    }

    private boolean seed(UnversionedTemplate template) {
        Map<String, String> branches = new LinkedHashMap<>();
        branches.put(MAIN_REF, template.mainSha());
        if (template.testsSha() != null && !template.testsSha().isBlank()) {
            branches.put(TESTS_REF, template.testsSha());
        }
        Optional<TemplateVersion> recorded =
                coordinator.recordProvisionedBaseline(template.challengeId(), new TemplateRefMap(branches));
        if (recorded.isEmpty()) {
            return false;
        }
        events.publishEvent(new TemplateCommittedEvent(template.challengeId()));
        return true;
    }
}
