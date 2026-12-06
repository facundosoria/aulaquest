package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationCommand;
import ar.edu.utn.frc.tup.p4.composition.application.UnpublishedCompositionMigrationService;

import io.swagger.v3.oas.annotations.Operation;

import lombok.RequiredArgsConstructor;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative one-off command that rewrites the tests branch of the unpublished challenges that already carry a
 * composition, so they get the suite mapping and the source root. It is the only way to start it: nothing runs at
 * startup, and a dry run writes nothing.
 */
@RestController
@RequestMapping("${app.api.private-path}/composition/migration")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CompositionMigrationController {

    /** The batch command. */
    private final UnpublishedCompositionMigrationService service;

    /**
     * Runs the migration over a batch of challenges.
     * @param request the batch and whether to only report the changes; an empty body runs every challenge and writes
     * @return what happened to each challenge
     */
    @PostMapping
    @RequirePermission(value = "practical-challenge.challenge.write", legacyRoles = {"ADMIN"},
            sensitive = true)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Migrate the composition of the unpublished challenges",
            description = "ADMIN only. Skips a challenge with a publication, one without a composition, one without "
                    + "an evaluation or selected components, one whose attempts were graded with the current tests "
                    + "commit and one whose READY bug-fixing or refactoring baseline is bound to it. A dry run writes "
                    + "nothing. A second run creates no commit.")
    public CompositionMigrationRunResponse migrate(@RequestBody(required = false) CompositionMigrationRequest
            request) {
        CompositionMigrationCommand command = request == null
                ? new CompositionMigrationCommand(true, null) : request.toCommand();
        return CompositionMigrationRunResponse.of(service.migrate(command));
    }
}
