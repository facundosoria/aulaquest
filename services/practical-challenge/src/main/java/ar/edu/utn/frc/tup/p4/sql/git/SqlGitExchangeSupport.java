package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.RuntimeImagePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What the pairing exchange needs to know about an SQL attempt whose answer lives in Git.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@RequiredArgsConstructor
public class SqlGitExchangeSupport {

    /**
     * Setting of the runner image delivered to the Desktop for its local SQL trial.
     */
    static final String SQL_IMAGE_SETTING = "app.assessment.stack.languages.sql.image";

    /**
     * An image pinned by digest: a Docker reference without whitespace or {@code @} (a registry port and a tag are
     * allowed), {@code @}, and a SHA-256. It matches the parser of the Desktop so both ends accept the same values.
     */
    private static final Pattern PINNED_IMAGE = Pattern.compile("^[^\\s@]+@sha256:[0-9a-f]{64}$");

    /**
     * Stack of an SQL attempt: the student only edits a file, no project toolchain is built on the machine, so it has
     * no toolchain, no service, no port and no network. The optional image of the local SQL runner is added as a
     * runner image, never as a toolchain: the Desktop pulls it to try queries and does not execute it as a build tool.
     */
    public static final Map<String, Object> NO_EXECUTION_STACK = Map.of(
            "schema_version", 1,
            "toolchains", List.of(),
            "services", List.of(),
            "ports", List.of(),
            "network", Map.of("egress", "NONE", "hosts", List.of()));

    /**
     * Grading versions: the answer path is the one of the version the attempt pinned.
     */
    private final InlineGradingVersionService gradingVersions;

    /** Image of the SQL runner in this deployment; absent in isolated tests. */
    private RuntimeImagePort runtimeImage;

    /**
     * Wires the image of the deployment. Optional so isolated tests can build this support without the whole context.
     * @param image the configured runtime image
     */
    @Autowired(required = false)
    public void setRuntimeImage(RuntimeImagePort image) {
        this.runtimeImage = image;
    }

    /**
     * Stack of an SQL attempt answered in Git, with the optional image of the local runner. The field is omitted when
     * the deployment declares no image, so an old Desktop keeps receiving a valid v1 stack.
     * @param attempt the SQL attempt being paired
     * @return the stack in the CON-400 snake_case wire shape
     */
    public Map<String, Object> stackOf(AttemptEntity attempt) {
        Objects.requireNonNull(attempt, "attempt");
        Map<String, Object> stack = new LinkedHashMap<>(NO_EXECUTION_STACK);
        Optional<String> image = runtimeImage == null
                ? Optional.empty()
                : runtimeImage.runtimeImage(ProgrammingLanguage.SQL);
        image.ifPresent(value -> stack.put("runner_images", List.of(runnerImage(value))));
        return stack;
    }

    private Map<String, Object> runnerImage(String image) {
        if (image.startsWith("-") || !PINNED_IMAGE.matcher(image).matches()) {
            throw new AssessmentMisconfiguredException(SQL_IMAGE_SETTING,
                    "must be pinned by digest as <repository>@sha256:<64 hex>");
        }
        return Map.of("name", "sql", "image", image);
    }

    /**
     * Gives the repository path of the answer of an attempt, fixed by the version it pinned. A key that names no
     * file uses the default one, because every SQL exercise is answered in the desktop app.
     * @param attempt an attempt that keeps its answer in Git
     * @return the validated path
     */
    public String answerPathOf(AttemptEntity attempt) {
        var version = gradingVersions.find(attempt.getInlineGradingVersionId());
        return SqlAnswerPath.of(gradingVersions.answerKey(version));
    }
}
