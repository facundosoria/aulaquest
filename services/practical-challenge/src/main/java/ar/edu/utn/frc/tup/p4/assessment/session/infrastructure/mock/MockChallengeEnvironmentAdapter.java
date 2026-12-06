package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.Toolchain;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Mock M4 of the challenge environment (T02): one fixed composed stack in the
 * CON-400 shape and the default AI policy of CON-403. Both public Maven and Node
 * images are pinned by digest, matching the shared Java + Node exchange fixture
 * of HU23-C. It declares the one frontend port that names the {@code node}
 * toolchain (HU24-A), as the fixture does; the stack declares no services.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class MockChallengeEnvironmentAdapter implements ChallengeEnvironmentPort {

    /** Policy every challenge has until it declares another (CON-404). */
    public static final String SOCRATIC_TUTOR = AiPolicy.SOCRATIC_TUTOR.name();

    /** AI policy when LLM assistance is disabled for the attempt (CON-403). */
    public static final String NONE = AiPolicy.NONE.name();

    /**
     * Maven toolchain image pinned by digest (CON-400): the tag
     * {@code maven:3.9-eclipse-temurin-21}, the same image as the example
     * stack of the desktop app ({@code example-stack.ts}). To bump it, pull
     * that tag, read its digest with {@code docker inspect} (RepoDigests)
     * and change both apps together.
     */
    public static final String MAVEN_IMAGE =
            "maven@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320";

    /** Real Node 22 digest shared with the Desktop development example. */
    public static final String NODE_IMAGE =
            "node@sha256:0e5f906573693feaa1e21057ebdcfdb5bd5021f050b2dc7c9deceb629c7da2a8";

    /** Dev server port of the mock frontend: Angular's {@code ng serve}. */
    private static final int FRONTEND_PORT = 4200;

    /** Alias of the Node toolchain. */
    private static final String NODE = "node";

    /** Working directory of the toolchain. */
    private static final String WORKDIR = "/workspace";

    /** CPUs of the toolchain. */
    private static final int CPUS = 2;

    /** Memory of the toolchain, in MB. */
    private static final int MEMORY_MB = 2048;

    /** Time limit of a toolchain run, in seconds. */
    private static final int TIMEOUT_SEC = 600;

    /** Process limit of the toolchain. */
    private static final int PIDS = 512;

    @Override
    public Map<String, Object> stackOf(AttemptEntity attempt) {
        if (ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage.of(attempt)
                == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.CSHARP) {
            throw new ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException(
                    "app.assessment.mock.enabled", "the development mock has no .NET environment");
        }
        return Map.of(
                "schema_version", 1,
                "toolchains", List.of(
                        toolchain("maven", MAVEN_IMAGE), toolchain(NODE, NODE_IMAGE)),
                "services", List.of(),
                "ports", List.of(Map.of("name", "frontend", "container_port", FRONTEND_PORT,
                        "host_port", FRONTEND_PORT, "protocol", "tcp", "toolchain", NODE)),
                "network", Map.of("egress", "ALLOWLIST", "hosts",
                        List.of("repo.maven.apache.org", "registry.npmjs.org")));
    }

    @Override
    public List<Toolchain> toolchainsOf(PracticalChallengeEntity challenge) {
        ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage language =
                ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage.ofChallenge(challenge);
        if (language == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.SQL) {
            return List.of();
        }
        if (language == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.CSHARP) {
            throw new ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException(
                    "app.assessment.mock.enabled", "the development mock has no .NET environment");
        }
        FrontendKind frontend = challenge == null || challenge.getChallengeType() == null
                || challenge.getChallengeType().getFrontendKind() == null
                ? FrontendKind.NONE : challenge.getChallengeType().getFrontendKind();
        if (language == ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA) {
            return frontend == FrontendKind.NONE ? List.of(new Toolchain("maven", MAVEN_IMAGE))
                    : List.of(new Toolchain("maven", MAVEN_IMAGE), new Toolchain(NODE, NODE_IMAGE));
        }
        return List.of(new Toolchain(NODE, NODE_IMAGE));
    }

    private static Map<String, Object> toolchain(String alias, String image) {
        return Map.of("alias", alias, "image", image, "workdir", WORKDIR,
                "kinds", List.of("BUILD", "RUN", "TEST"),
                "limits", Map.of("cpus", CPUS, "memory_mb", MEMORY_MB, "timeout_sec", TIMEOUT_SEC,
                        "pids", PIDS));
    }

    @Override
    public String aiPolicyOf(AttemptEntity attempt) {
        return AiPolicy.of(attempt);
    }
}
