package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Port to the immutable templates a component may be scaffolded from. A source exists only when a repository
 * is configured at a full commit SHA; anything else is reported as unavailable with a reason, never replaced
 * by a floating branch or by another technology's template.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ComponentTemplateSources {

    /**
     * Finds the template for a technology and function without knowing the backend language of the challenge, so a
     * frontend gets the language-neutral default (the Java composite).
     * @param technologyId catalog technology id
     * @param function the function of the component
     * @return a verified source, or an unavailable one with its code and reason
     */
    default TemplateSource resolve(String technologyId, ExecutionFunction function) {
        return resolve(technologyId, function, null);
    }

    /**
     * Finds the template for a technology and function. A FRONTEND is read from the frontend section of the backend
     * language of its challenge; a language without such a section keeps the language-neutral default (the Java
     * composite). A BACKEND is the template of its own technology and ignores the language.
     * @param technologyId catalog technology id
     * @param function the function of the component
     * @param backendLanguage language of the backend the component belongs to, null when unknown
     * @return a verified source, or an unavailable one with its code and reason
     */
    TemplateSource resolve(String technologyId, ExecutionFunction function, ProgrammingLanguage backendLanguage);

    /**
     * The backend language a composition says its frontends belong to: the language of its Java or C# BACKEND
     * components when they all share one. Any other composition (none, both languages, or only a JavaScript backend)
     * says nothing, and the caller falls back to what else it knows.
     * @param document the composition, may be null
     * @return the language, empty when the composition does not name exactly one
     */
    static Optional<ProgrammingLanguage> backendLanguageOf(CompositionDocument document) {
        if (document == null || document.components() == null) {
            return Optional.empty();
        }
        Set<ProgrammingLanguage> languages = EnumSet.noneOf(ProgrammingLanguage.class);
        for (CompositionDocument.Component component : document.components()) {
            if (component != null && component.function() == ExecutionFunction.BACKEND) {
                languageOfTechnology(component.technologyId()).ifPresent(languages::add);
            }
        }
        return languages.size() == 1 ? Optional.of(languages.iterator().next()) : Optional.empty();
    }

    private static Optional<ProgrammingLanguage> languageOfTechnology(String technologyId) {
        return switch (String.valueOf(technologyId)) {
            case "java" -> Optional.of(ProgrammingLanguage.JAVA);
            case "csharp" -> Optional.of(ProgrammingLanguage.CSHARP);
            default -> Optional.empty();
        };
    }

    /**
     * The backend language the frontends of a composition are read for: the one the composition names
     * ({@link #backendLanguageOf}), else the language the challenge was created with. The single rule shared by the
     * scaffold and the publication evidence, so both pin the same frontend template.
     * @param document the composition, may be null
     * @param challengeLanguage the language of the challenge entity, consulted only when the composition names none
     * @return the language, null when neither source names one
     */
    static ProgrammingLanguage backendLanguage(CompositionDocument document,
            Supplier<ProgrammingLanguage> challengeLanguage) {
        return backendLanguageOf(document).orElseGet(challengeLanguage);
    }

    /**
     * The language a challenge was created with.
     * @param challenge the challenge
     * @return the language, null when its catalog entry names none
     */
    static ProgrammingLanguage languageOf(PracticalChallengeEntity challenge) {
        return ChallengeLanguage.of(challenge).orElse(null);
    }

    /**
     * Reads the public files of a verified source at its pinned commit.
     * @param source a source that {@link TemplateSource#verified()}
     * @param organizationId persisted organization of the challenge the source is read for
     * @return the files, paths relative to the repository
     * @throws IllegalArgumentException when the source is not verified
     */
    List<WorkspaceFile> read(TemplateSource source, UUID organizationId);

    /** Reads the files of a repository at a commit. */
    @FunctionalInterface
    interface FilesAtCommit {

        /**
         * Reads the files.
         * @param repository the repository slug
         * @param commitSha the pinned commit
         * @param organizationId persisted organization the read is scoped to
         * @return the files
         */
        List<WorkspaceFile> read(String repository, String commitSha, UUID organizationId);
    }

    /**
     * A template repository pinned to one commit, or the reason there is none.
     * @param repository the {@code owner/name} slug
     * @param commitSha the full commit SHA
     * @param subtree folder of the repository the component lives in, empty for the whole repository
     * @param unavailableCode code of the problem when there is no verified source
     * @param reason human readable problem, never a secret
     */
    record TemplateSource(String repository, String commitSha, String subtree, String unavailableCode,
            String reason) {

        /**
         * A verified source.
         * @param repository the repository
         * @param commitSha the full commit SHA
         * @param subtree the folder, empty for all
         * @return the source
         */
        public static TemplateSource of(String repository, String commitSha, String subtree) {
            return new TemplateSource(repository, commitSha, subtree, null, null);
        }

        /**
         * No source.
         * @param code the problem code
         * @param reason the problem
         * @return the unavailable source
         */
        public static TemplateSource unavailable(String code, String reason) {
            return new TemplateSource(null, null, "", code, reason);
        }

        /**
         * Tells whether this is a pinned source.
         * @return {@code true} when there is a repository and a commit
         */
        public boolean verified() {
            return unavailableCode == null;
        }
    }
}
