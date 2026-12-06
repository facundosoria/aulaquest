package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Challenge;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.ChallengeQuestion;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Material;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Quiz;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Section;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Unit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Expected steps of an import, derived from its document in document order.
 * Courses completes {@code material:} and {@code quiz:} inside its transaction;
 * the frontend orchestrator reports the others with {@code PUT steps/{key}}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseImportPlan {

    /** Material type whose step key uses the github namespace. */
    private static final String GITHUB_REPO_TYPE = "GITHUB_REPO";
    /** Challenge type that has theoretical substeps. */
    private static final String THEORETICAL_TYPE = "THEORETICAL";

    /** Step statuses accepted by {@code PUT steps/{key}}. */
    public static final Set<String> STATUSES = Set.of("PENDING", "COMPLETED", "FAILED", "SKIPPED");

    /** Statuses that resolve a step for {@code complete}. */
    public static final Set<String> RESOLVED = Set.of("COMPLETED", "SKIPPED");

    /** Service name of the steps Courses runs itself. */
    public static final String COURSE = "course";

    /**
     * One expected step.
     * @param key step key
     * @param service service that runs it
     */
    public record Step(String key, String service) {
    }

    private CourseImportPlan() {
    }

    /**
     * Whether Courses completes the step itself, inside the import transaction, so the
     * frontend orchestrator may not report it with {@code PUT steps/{key}}.
     * @param key step key
     * @return true for {@code material:} and {@code quiz:} steps
     */
    public static boolean serverOwned(String key) {
        return key.startsWith("material:") || key.startsWith("quiz:");
    }

    /**
     * Derives the expected steps.
     * @param payload canonical document
     * @return steps in document order
     */
    public static List<Step> steps(CourseImportPayloadDto payload) {
        List<Step> steps = new ArrayList<>();
        for (Unit unit : list(payload.units())) {
            addSectionSteps(unit, steps);
            addChallengeSteps(unit, steps);
        }
        return steps;
    }

    private static void addSectionSteps(Unit unit, List<Step> steps) {
        for (Section section : list(unit.sections())) {
            for (Material material : list(section.materials())) {
                String prefix = GITHUB_REPO_TYPE.equals(material.type()) ? "github:" : "material:";
                steps.add(new Step(prefix + material.ref(), COURSE));
            }
            for (Quiz quiz : list(section.quizzes())) {
                steps.add(new Step("quiz:" + quiz.ref(), COURSE));
            }
        }
    }

    private static void addChallengeSteps(Unit unit, List<Step> steps) {
        for (Challenge challenge : list(unit.challenges())) {
            steps.add(new Step("challenge:" + challenge.ref(), "engine"));
            if (THEORETICAL_TYPE.equals(challenge.type())) {
                addTheorySteps(challenge, steps);
            } else {
                steps.add(new Step("practical:" + challenge.ref(), "practical"));
                if (challenge.template() != null) {
                    steps.add(new Step("template:" + challenge.ref(), "practical"));
                }
            }
            steps.add(new Step("roadmap-node:" + challenge.ref(), "roadmap"));
            // Runs in the engine, after the roadmap node; reported by the frontend like the others.
            steps.add(new Step("publish:" + challenge.ref(), "engine"));
        }
    }

    private static void addTheorySteps(Challenge challenge, List<Step> steps) {
        for (ChallengeQuestion question : list(challenge.questions())) {
            steps.add(new Step("theory-item:" + question.ref(), "theoretical"));
        }
        steps.add(new Step("theory-content:" + challenge.ref(), "theoretical"));
    }

    /**
     * Step keys only.
     * @param payload canonical document
     * @return keys in document order
     */
    public static List<String> keys(CourseImportPayloadDto payload) {
        return steps(payload).stream().map(Step::key).toList();
    }

    private static <T> List<T> list(List<T> values) {
        return values == null ? List.of() : values;
    }
}
