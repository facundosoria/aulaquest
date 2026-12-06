package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Separates generated private content before the provisioning job certifies main. */
@Component
@RequiredArgsConstructor
public class TemplateProvisioningSanitizer {

    /** Shared editor layout configuration. */
    private final WorkspaceGitProperties properties;

    /**
     * Preserves private files before cleanup, with CAS and claim renewal.
     * @param provider trusted course provider
     * @param config course configuration
     * @param repositoryUrl generated private repository
     * @param renew renews the current provisioning claim
     * @return observed main and tests commits, or null after losing the claim
     */
    public SanitizedTemplate sanitize(GitProviderPort provider, GitCourseConfig config,
            String repositoryUrl, BooleanSupplier renew) {
        String mainSha = provider.resolveRef(config, repositoryUrl, WorkspaceService.MAIN_BRANCH).commitSha();
        String testsSha = provider.resolveRef(config, repositoryUrl, WorkspaceService.TESTS_BRANCH).commitSha();
        List<WorkspaceFile> main = provider.getRepositoryFiles(config, repositoryUrl, mainSha);
        String editorRoot = EditorRootPath.resolve(properties);
        List<WorkspaceFile> protectedFiles = main.stream()
                .filter(file -> WorkspaceService.isHiddenTestPath(file.path(), editorRoot)
                        || "grading.yml".equals(file.path()) || "template/grading.yml".equals(file.path())).toList();
        if (protectedFiles.isEmpty()) {
            return new SanitizedTemplate(mainSha, testsSha);
        }
        if (!provider.supportsPreparedRefUpdate()) {
            throw new WorkspaceNotConfiguredException("Template sanitization requires compare-and-swap ref updates");
        }
        List<WorkspaceFile> preserved = canonicalFiles(protectedFiles, editorRoot);
        List<WorkspaceFile> existing = provider.getRepositoryFiles(config, repositoryUrl, testsSha);
        List<WorkspaceFile> additions = missingFiles(preserved, existing);
        String preservedSha = testsSha;
        if (!additions.isEmpty()) {
            preservedSha = commit(provider, config, repositoryUrl, testsSha,
                    command(WorkspaceService.TESTS_BRANCH, additions, List.of()), renew);
            if (preservedSha == null) {
                return null;
            }
        }
        List<WorkspaceFile> readback = provider.getRepositoryFiles(config, repositoryUrl, preservedSha);
        if (!missingFiles(preserved, readback).isEmpty()) {
            throw new WorkspaceNotConfiguredException("The tests branch did not preserve every protected main file");
        }
        if (!preservedSha.equals(provider.resolveRef(config, repositoryUrl, WorkspaceService.TESTS_BRANCH).commitSha())) {
            throw new RepositoryConflictException("The tests branch changed during template sanitization");
        }
        String sanitizedSha = commit(provider, config, repositoryUrl, mainSha,
                command(WorkspaceService.MAIN_BRANCH, List.of(), protectedFiles.stream().map(WorkspaceFile::path).toList()),
                renew);
        return sanitizedSha == null ? null : new SanitizedTemplate(sanitizedSha, preservedSha);
    }

    private static List<WorkspaceFile> canonicalFiles(List<WorkspaceFile> files, String editorRoot) {
        Map<String, WorkspaceFile> canonical = new LinkedHashMap<>();
        for (WorkspaceFile file : files) {
            WorkspaceFile mapped = canonicalFile(file, editorRoot);
            WorkspaceFile prior = canonical.putIfAbsent(mapped.path(), mapped);
            if (prior != null && !prior.equals(mapped)) {
                throw new WorkspaceNotConfiguredException("Conflicting protected template paths: " + mapped.path());
            }
        }
        return List.copyOf(canonical.values());
    }

    private static WorkspaceFile canonicalFile(WorkspaceFile file, String editorRoot) {
        String path = "grading.yml".equals(file.path()) || "template/grading.yml".equals(file.path()) ? "tests/grading.yml"
                : WorkspaceService.hiddenTestBranchPath(file.path(), editorRoot);
        return new WorkspaceFile(path, file.content());
    }

    private static List<WorkspaceFile> missingFiles(List<WorkspaceFile> required, List<WorkspaceFile> existing) {
        List<WorkspaceFile> missing = new ArrayList<>();
        for (WorkspaceFile file : required) {
            WorkspaceFile prior = existing.stream().filter(candidate -> file.path().equals(candidate.path()))
                    .findFirst().orElse(null);
            if (prior == null) {
                missing.add(file);
            } else if (!prior.equals(file)) {
                throw new WorkspaceNotConfiguredException("Conflicting private template file: " + file.path());
            }
        }
        return missing;
    }

    private static CommitCommand command(String branch, List<WorkspaceFile> files, List<String> deletions) {
        return new CommitCommand(branch, "Separate private challenge template content", "Platform",
                "platform@localhost", files, deletions);
    }

    private static String commit(GitProviderPort provider, GitCourseConfig config, String repositoryUrl,
            String expectedSha, CommitCommand command, BooleanSupplier renew) {
        if (!renew.getAsBoolean()) {
            return null;
        }
        PreparedCommit prepared = provider.prepareCommit(config, repositoryUrl, expectedSha, command);
        if (!renew.getAsBoolean()) {
            return null;
        }
        return provider.updateRefCas(config, repositoryUrl, command.branch(), expectedSha, prepared.commitSha()).commitSha();
    }

    /**
     * Immutable refs to persist together with READY after certification.
     * @param mainSha sanitized student tree commit
     * @param testsSha preserved instructor tests commit
     */
    public record SanitizedTemplate(String mainSha, String testsSha) {
    }
}
