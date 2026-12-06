package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.FileNames;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Chooses which files the validation reads, so the number of provider calls is bounded whatever the size of the
 * repository. Descriptors and files that usually hold secrets come first, then the tiny files (where a Git LFS
 * pointer or a small configuration lives), then source and configuration files from the smallest up. Files larger
 * than the read bound are never chosen.
 */
@SuppressWarnings("PMD.CommentSize")
final class BlobSelection {

    /** Size under which a file is read to look for an LFS pointer. */
    static final long TINY_BYTES = 512;

    /** Public manifest of a composition. */
    private static final String COMPOSITION_PATH = CompositionDocument.PATH;

    /** Private evaluation of a composition. */
    private static final String EVALUATION_PATH = EvaluationDocument.PATH;

    private BlobSelection() {
    }

    /**
     * A file chosen to be read, with the branch it belongs to.
     * @param tree the branch
     * @param entry the file
     */
    record Candidate(TemplateTree tree, GitTreeEntry entry) {
    }

    /**
     * Picks the files to read across the given branches.
     * @param trees the branches, most important first
     * @param limits the bounds of the validation
     * @return the chosen files, at most {@code maxBlobReads}
     */
    static List<Candidate> select(List<TemplateTree> trees, ValidationLimits limits) {
        List<Candidate> all = new ArrayList<>();
        for (TemplateTree tree : trees) {
            tree.entries().stream().filter(entry -> readable(entry, limits))
                    .forEach(entry -> all.add(new Candidate(tree, entry)));
        }
        List<Candidate> chosen = new ArrayList<>();
        add(chosen, all, candidate -> priority(candidate.entry()), limits.maxBlobReads());
        return List.copyOf(chosen);
    }

    private static boolean readable(GitTreeEntry entry, ValidationLimits limits) {
        if (!entry.isRegularFile() || entry.blobSha() == null) {
            return false;
        }
        return entry.sizeBytes() == null ? FileNames.isDescriptor(entry.path())
                : entry.sizeBytes() <= limits.maxReadBytes();
    }

    private static boolean priority(GitTreeEntry entry) {
        return FileNames.isDescriptor(entry.path()) || FileNames.isEnvFile(entry.path())
                || FileNames.isSecretFile(entry.path()) || isCompositionFile(entry.path());
    }

    // Composition files take priority when they fit the read bound.
    private static boolean isCompositionFile(String path) {
        return COMPOSITION_PATH.equals(path) || path.endsWith("/" + COMPOSITION_PATH)
                || EVALUATION_PATH.equals(path) || path.endsWith("/" + EVALUATION_PATH);
    }

    private static void add(List<Candidate> chosen, List<Candidate> all, Predicate<Candidate> first, int cap) {
        List<Candidate> urgent = all.stream().filter(first).toList();
        List<Candidate> tiny = all.stream().filter(first.negate()).filter(candidate -> size(candidate) <= TINY_BYTES)
                .sorted(Comparator.comparingLong(BlobSelection::size)).toList();
        List<Candidate> text = all.stream().filter(first.negate()).filter(candidate -> size(candidate) > TINY_BYTES)
                .filter(candidate -> FileNames.hasTextExtension(candidate.entry().path()))
                .sorted(Comparator.comparingLong(BlobSelection::size)).toList();
        for (List<Candidate> group : List.of(urgent, tiny, text)) {
            for (Candidate candidate : group) {
                if (chosen.size() >= cap) {
                    return;
                }
                chosen.add(candidate);
            }
        }
    }

    private static long size(Candidate candidate) {
        return candidate.entry().sizeBytes() == null ? Long.MAX_VALUE : candidate.entry().sizeBytes();
    }
}
