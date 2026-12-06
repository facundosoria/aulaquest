package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * The actual upstream state read after a write attempt, plus whether the main
 * branch was certified by the provider readback of the authoring policy.
 *
 * @param actualRefs complete upstream branch map observed after the attempt
 * @param mainCertified whether the main branch content passed the authoring readback
 * @param refactoringSourceChanged whether the write changed files that identify the refactoring starter
 * @param result what the save answered with, recorded so a repeated operation id replays it; null for writes
 *        that are never replayed
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateWriteCompletion(TemplateRefMap actualRefs, boolean mainCertified,
        boolean refactoringSourceChanged, TemplateOperationResult result) {

    /**
     * Completes a write whose answer is not recorded.
     * @param refs complete upstream branch map observed after the attempt
     * @param certified whether the main branch content passed the authoring readback
     * @param sourceChanged whether the write changed files that identify the refactoring starter
     */
    public TemplateWriteCompletion(TemplateRefMap refs, boolean certified, boolean sourceChanged) {
        this(refs, certified, sourceChanged, null);
    }

    /**
     * Completes a write known to change the refactoring starter, unless its caller says otherwise.
     * @param refs complete upstream branch map observed after the attempt
     * @param certified whether the main branch content passed the authoring readback
     */
    public TemplateWriteCompletion(TemplateRefMap refs, boolean certified) {
        this(refs, certified, true, null);
    }
}
