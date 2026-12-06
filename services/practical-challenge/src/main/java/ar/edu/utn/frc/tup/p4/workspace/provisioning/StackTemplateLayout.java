package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentStackPolicy;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Layout a challenge repository must have when it is generated from a web stack template: the stack tree under
 * the root of its BACKEND component and, when a frontend is selected, the {@code frontend/} subtree of the pinned
 * frontend template next to it.
 *
 * <p>The backend component id mirrors the {@code api} part the initial composition gives the backend of a Java or
 * C# challenge, so its root is {@code components/api}; the frontend folder is the one the composite templates
 * already keep their frontend in, which is also the root the composition declares.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StackTemplateLayout {

    /** Id the initial composition gives the backend component of a challenge. */
    public static final String BACKEND_COMPONENT_ID = "api";

    /** Root of the backend component, relative to the repository root. */
    public static final String BACKEND_ROOT = ComponentStackPolicy.rootOf(BACKEND_COMPONENT_ID);

    /** Folder a Java composite template keeps its frontend in. */
    public static final String FRONTEND_ROOT = "frontend";

    /** Member of a frontend pin that names its repository. */
    public static final String REPOSITORY_MEMBER = "base-template-repository";

    /** Member of a frontend pin that names its commit. */
    public static final String COMMIT_MEMBER = "base-template-commit-sha";

    /** Prefix of the frontend folder, separator included. */
    private static final String FRONTEND_PREFIX = FRONTEND_ROOT + "/";

    /** Folder of the private tests of a classic single-module template, separator included. */
    private static final String CLASSIC_HIDDEN_TESTS_PREFIX = "tests/src/";

    /** Folder the evaluation reads the hidden tests of the backend component from, separator included. */
    private static final String BACKEND_HIDDEN_TESTS_PREFIX = "tests/components/" + BACKEND_COMPONENT_ID + "/src/";

    /** Folder of the private MSTest project of a classic C# template, separator included. */
    private static final String CSHARP_HIDDEN_TESTS_PREFIX = "tests/hidden/";

    /** Folder the evaluation reads the private MSTest project of the backend component from, separator included. */
    private static final String CSHARP_BACKEND_HIDDEN_TESTS_PREFIX =
            "tests/components/" + BACKEND_COMPONENT_ID + "/hidden/";

    /** Prefix of every deployment pin of a frontend, before the backend language. */
    private static final String FRONTEND_PIN_PREFIX = "app.toolchain.";

    private StackTemplateLayout() {
    }

    /**
     * Names the member of the deployment pin of the frontend of a backend language, so a refusal names exactly
     * what is missing.
     * @param language the backend language of the challenge
     * @param frontendKind the frontend of the challenge
     * @param member {@link #REPOSITORY_MEMBER} or {@link #COMMIT_MEMBER}
     * @return the property that pins that member
     */
    public static String frontendPin(ProgrammingLanguage language, FrontendKind frontendKind, String member) {
        return FRONTEND_PIN_PREFIX + language.name().toLowerCase(Locale.ROOT) + ".frontend."
                + frontendKind.name().toLowerCase(Locale.ROOT) + "." + member;
    }

    /**
     * Names the member of the deployment pin of a Java frontend.
     * @param frontendKind the frontend of the challenge
     * @param member {@link #REPOSITORY_MEMBER} or {@link #COMMIT_MEMBER}
     * @return the property that pins that member
     */
    public static String frontendPin(FrontendKind frontendKind, String member) {
        return frontendPin(ProgrammingLanguage.JAVA, frontendKind, member);
    }

    /**
     * Relocates every movable file of the generated tree under the backend root. The private paths stay where the
     * template sanitizer finds and preserves them, the frontend subtree already lives at its final path, and a
     * path already under the backend root is left alone so a retried run never moves it twice. The root ignore
     * file is not backend content: it stays at the root, where the layouter writes the merged ignore rules of
     * the composed repository, and a copy of the stack template version is kept under the backend root.
     * @param files the files of the generated tree
     * @param isPrivate tells whether a path is private template content
     * @return the files to write at their new paths and the original paths to remove
     */
    public static Layout underBackendRoot(List<WorkspaceFile> files, Predicate<String> isPrivate) {
        List<WorkspaceFile> additions = new ArrayList<>();
        List<String> deletions = new ArrayList<>();
        for (WorkspaceFile file : files) {
            String path = file.path();
            if (path == null || path.isBlank() || GeneratedRepositoryGitignore.ROOT_PATH.equals(path)
                    || isUnderBackendRoot(path) || path.startsWith(FRONTEND_PREFIX) || isPrivate.test(path)) {
                continue;
            }
            additions.add(new WorkspaceFile(BACKEND_ROOT + "/" + path, file.content()));
            deletions.add(path);
        }
        return new Layout(additions, deletions);
    }

    /**
     * Relocates the private tests of a classic single-module template under the hidden folder of the backend
     * component. A stack template ships them at {@code tests/src/...}, but the Sandbox grades a composition one
     * component at a time and gives each component only the tests under {@code tests/components/<id>/}, so a
     * suite whose class stayed at the classic path would never run and the correction would end in an
     * infrastructure error. Everything else under {@code tests/} (the grading file, the reference solution) is
     * not a test source of the component and stays where the sanitizer finds it.
     * @param files the files of the generated tree
     * @return the files to write at their new paths and the original paths to remove
     */
    public static Layout hiddenTestsUnderBackendComponent(List<WorkspaceFile> files) {
        return hiddenTestsUnderBackendComponent(files, ProgrammingLanguage.JAVA);
    }

    /**
     * Relocates the private tests of a classic single-module template under the hidden folder of the backend
     * component, in the layout of its language. A Java template ships them at {@code tests/src/...}; a C#
     * template ships the whole private MSTest project (the tests, {@code HiddenTests.csproj} and its lock file)
     * at {@code tests/hidden/...}. The Sandbox gives each component only what is under
     * {@code tests/components/<id>/}, so both would never run where they were left. The project keeps its shape,
     * so its reference to the service project is unchanged.
     * @param files the files of the generated tree
     * @param language the backend language of the challenge
     * @return the files to write at their new paths and the original paths to remove
     */
    public static Layout hiddenTestsUnderBackendComponent(List<WorkspaceFile> files, ProgrammingLanguage language) {
        boolean csharp = language == ProgrammingLanguage.CSHARP;
        String classic = csharp ? CSHARP_HIDDEN_TESTS_PREFIX : CLASSIC_HIDDEN_TESTS_PREFIX;
        String component = csharp ? CSHARP_BACKEND_HIDDEN_TESTS_PREFIX : BACKEND_HIDDEN_TESTS_PREFIX;
        List<WorkspaceFile> additions = new ArrayList<>();
        List<String> deletions = new ArrayList<>();
        for (WorkspaceFile file : files) {
            String path = file.path();
            if (path != null && path.startsWith(classic)) {
                additions.add(new WorkspaceFile(component + path.substring(classic.length()), file.content()));
                deletions.add(path);
            }
        }
        return new Layout(additions, deletions);
    }

    /**
     * Relocates the classic private tests the {@code tests} branch of a stack challenge already holds under the
     * hidden folder of the backend component. The provider copies the {@code tests} branch of the stack template
     * into the generated repository as it is, so its hidden tests arrive at the classic path ({@code tests/src/...}
     * for Java, {@code tests/hidden/...} for C#) while the grading contract maps every suite to the backend
     * component: the Sandbox then copies no test into the component and every attempt ends in an infrastructure
     * error. Everything else on the branch (the grading file, the reference solution, the evaluation document)
     * stays where it is. A file the component already holds with the same bytes is only removed from the classic
     * path, so a retried run changes nothing. A file the component holds with other bytes is the copy the stack
     * layout already wrote there, so it wins: only the classic path is removed and nothing is overwritten. The
     * move is refused only when the component copy is blank while the classic one is not, because a blank file
     * cannot be the hidden test and dropping the classic copy would lose it.
     * @param testsFiles the files of the {@code tests} branch
     * @param language the backend language of the challenge
     * @return the files to write at their new paths and the classic paths to remove
     * @throws HiddenTestRelocationConflictException naming the component path that holds a blank file
     */
    public static Layout testsBranchHiddenTestsUnderBackendComponent(List<WorkspaceFile> testsFiles,
            ProgrammingLanguage language) {
        Layout relocation = hiddenTestsUnderBackendComponent(testsFiles, language);
        Map<String, String> existing = new HashMap<>();
        for (WorkspaceFile file : testsFiles) {
            if (file.path() != null) {
                existing.put(file.path(), file.content());
            }
        }
        List<WorkspaceFile> additions = new ArrayList<>();
        for (WorkspaceFile moved : relocation.additions()) {
            if (!existing.containsKey(moved.path())) {
                additions.add(moved);
            } else if (isBlank(existing.get(moved.path())) && !isBlank(moved.content())) {
                throw new HiddenTestRelocationConflictException(moved.path());
            }
        }
        return new Layout(additions, relocation.deletions());
    }

    /**
     * Reads the {@code frontend/} subtree of a frontend template, at the same paths it already has.
     * @param files the files of the frontend template
     * @return the files that belong to the frontend component
     */
    public static List<WorkspaceFile> frontendSubtree(List<WorkspaceFile> files) {
        return files.stream().filter(file -> file.path() != null && file.path().startsWith(FRONTEND_PREFIX))
                .map(file -> new WorkspaceFile(file.path(), file.content())).toList();
    }

    /**
     * Keeps the candidates the target tree does not hold yet, so a retried run commits nothing twice.
     * @param candidates the files the layout wants at their final path
     * @param existing the files the repository already has
     * @return the candidates missing from the repository
     */
    public static List<WorkspaceFile> absent(List<WorkspaceFile> candidates, List<WorkspaceFile> existing) {
        return candidates.stream().filter(candidate -> existing.stream().noneMatch(candidate::equals)).toList();
    }

    private static boolean isBlank(String content) {
        return content == null || content.isBlank();
    }

    private static boolean isUnderBackendRoot(String path) {
        return BACKEND_ROOT.equals(path) || path.startsWith(BACKEND_ROOT + "/");
    }

    /**
     * Files a layout writes and paths it moves away.
     * @param additions the files to write at their final paths
     * @param deletions the original paths to remove
     */
    public record Layout(List<WorkspaceFile> additions, List<String> deletions) {

        /**
         * Tells whether the layout changes nothing.
         * @return true when there is nothing to add and nothing to delete
         */
        public boolean isEmpty() {
            return additions.isEmpty() && deletions.isEmpty();
        }
    }
}
