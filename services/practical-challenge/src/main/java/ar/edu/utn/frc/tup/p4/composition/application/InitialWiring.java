package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Wires the frontends of a planned composition to the HTTP backend they call. */
final class InitialWiring {

    /** Repository root of the primary project. */
    private static final String ROOT = ".";

    private InitialWiring() {
    }

    // The composition with each frontend wired to its one HTTP backend; the
    // proxy files go beside the document, which stays as planned if the
    // wiring would not validate.
    static ScaffoldProposal wired(CompositionDocument document, Set<String> draftPaths,
            InitialCompositionPlanner.StackChoice choice, CompositionLimits limits) {
        List<Component> components = new ArrayList<>(document.components());
        List<WorkspaceFile> changed = new ArrayList<>();
        for (int i = 0; i < components.size(); i++) {
            Component frontend = components.get(i);
            if (frontend.function() != ExecutionFunction.FRONTEND) {
                continue;
            }
            String prefix = ROOT.equals(frontend.root()) ? "" : frontend.root() + "/";
            List<WorkspaceFile> files = draftFiles(prefix, draftPaths, choice);
            List<Component> others = InitialParts.without(components, i);
            FrontendProxy.Wired wire = FrontendProxy.wire(frontend, others, prefix, files, choice.httpPorts());
            if (!wire.frontend().equals(frontend)) {
                components.set(i, wire.frontend());
                wire.files().stream().filter(file -> !files.contains(file)).forEach(changed::add);
            }
        }
        CompositionDocument result = new CompositionDocument(document.compositionVersion(),
                document.catalogVersion(), components);
        boolean valid = changed.isEmpty() && components.equals(document.components())
                || CompositionValidator.validate(result, limits).isEmpty();
        List<WorkspaceFile> proposed = new ArrayList<>();
        proposed.add(new WorkspaceFile(CompositionDocument.PATH,
                ComponentScaffoldPlanner.write(valid ? result : document)));
        if (valid) {
            proposed.addAll(changed);
        }
        return new ScaffoldProposal(true, proposed, List.of());
    }

    // The draft files directly below a folder, with the editor content.
    static List<WorkspaceFile> draftFiles(String prefix, Set<String> draftPaths,
            InitialCompositionPlanner.StackChoice choice) {
        List<WorkspaceFile> files = new ArrayList<>();
        for (String path : draftPaths.stream().sorted().toList()) {
            if (path.startsWith(prefix) && path.indexOf('/', prefix.length()) < 0) {
                choice.draftFile().apply(path).ifPresent(content -> files.add(new WorkspaceFile(path, content)));
            }
        }
        return files;
    }
}
