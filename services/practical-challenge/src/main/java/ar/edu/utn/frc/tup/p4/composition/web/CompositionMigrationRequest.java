package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationCommand;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Body of the administrative migration request. Every member is optional, and an absent {@code dry_run} only
 * reports: writing is an explicit decision, so an empty body never moves a branch.
 *
 * @param dryRun whether to only report the changes; absent means yes
 * @param challengeIds the challenges to process, or null/empty for every challenge
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionMigrationRequest(@JsonProperty("dry_run") Boolean dryRun,
        @JsonProperty("challenge_ids") List<String> challengeIds) {

    /**
     * Converts the wire request into the application command.
     * @return the command, which only reports when {@code dry_run} is absent
     */
    public CompositionMigrationCommand toCommand() {
        return new CompositionMigrationCommand(dryRun == null || dryRun, challengeIds);
    }
}
