package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingProfileLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** Aligns grading.yml when an added component changes the dispatch profile. */
final class ScaffoldGradingProfile {

    /** Warning code emitted when the grading profile is rewritten. */
    static final String GRADING_PROFILE_CHANGED = "GRADING_PROFILE_CHANGED";

    private ScaffoldGradingProfile() {
    }

    static String dispatchProfileOf(PracticalChallengeEntity challenge, GradingContractService contract, String json) {
        if (contract == null || challenge == null) {
            return null;
        }
        ProgrammingLanguage language;
        try {
            language = AttemptStackLanguage.ofChallenge(challenge);
        } catch (RuntimeException unknown) {
            return null;
        }
        Optional<String> profile = contract.dispatchProfile(language, challenge.getStackId(), json);
        return profile == null ? null : profile.orElse(null);
    }

    static RootComponentMove.Applied aligned(RootComponentMove.Applied applied, String addedId,
            List<WorkspaceFile> drafted, String draftComposition, UnaryOperator<String> dispatchProfileOf) {
        if (!applied.diagnostics().isEmpty() || applied.files().isEmpty()) {
            return applied;
        }

        String text = gradingText(applied.files(), drafted);
        if (text == null) {
            return applied;
        }

        GradingDescriptor.Readout readout = GradingDescriptor.read(text);
        String declared = readout.descriptor().map(GradingDescriptor::profile).orElse(null);
        if (declared == null) {
            return applied;
        }

        String before = dispatchProfileOf.apply(draftComposition);
        String after = dispatchProfileOf.apply(applied.files().get(0).content());

        if (after == null || before == null || !declared.equals(before) || after.equals(declared)) {
            return applied;
        }

        Optional<String> replaced = GradingProfileLine.replace(text, after);
        if (replaced.isEmpty()) {
            return applied;
        }

        List<WorkspaceFile> newFiles = withGrading(applied.files(), replaced.get());
        List<ScaffoldDiagnostic> warnings = new ArrayList<>(applied.warnings());
        String warningMsg = "Practical will dispatch this challenge with profile '" + after
                + "' instead of '" + declared + "' because of the added service stack. "
                + "Ensure descriptor limits fit profile '" + after + "'.";
        warnings.add(new ScaffoldDiagnostic(GRADING_PROFILE_CHANGED, null, addedId, warningMsg, true));

        return new RootComponentMove.Applied(newFiles, applied.deletedPaths(), applied.diagnostics(), warnings);
    }

    private static String gradingText(List<WorkspaceFile> proposed, List<WorkspaceFile> drafted) {
        WorkspaceFile proposedGrading = proposed.stream()
                .filter(f -> f != null && GradingDescriptor.PATH.equals(f.path()))
                .findFirst().orElse(null);
        if (proposedGrading != null) {
            return proposedGrading.content();
        }
        return drafted == null ? null : drafted.stream()
                .filter(f -> f != null && GradingDescriptor.PATH.equals(f.path()))
                .map(WorkspaceFile::content).findFirst().orElse(null);
    }

    private static List<WorkspaceFile> withGrading(List<WorkspaceFile> proposed, String rewritten) {
        List<WorkspaceFile> newFiles = new ArrayList<>();
        boolean replacedExisting = false;
        for (WorkspaceFile file : proposed) {
            if (GradingDescriptor.PATH.equals(file.path())) {
                newFiles.add(new WorkspaceFile(GradingDescriptor.PATH, rewritten));
                replacedExisting = true;
            } else {
                newFiles.add(file);
            }
        }
        if (!replacedExisting) {
            newFiles.add(new WorkspaceFile(GradingDescriptor.PATH, rewritten));
        }
        return newFiles;
    }
}
