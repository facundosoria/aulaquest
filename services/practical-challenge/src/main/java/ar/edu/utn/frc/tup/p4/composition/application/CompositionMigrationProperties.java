package ar.edu.utn.frc.tup.p4.composition.application;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Operator settings of the unpublished composition migration, from {@code app.composition-migration}. The commit it
 * writes on a tests branch carries this identity instead of a professor, because the migration is not an authoring
 * edit.
 */
@SuppressWarnings("PMD.CommentSize")
@Data
@Component
@Validated
@ConfigurationProperties(prefix = "app.composition-migration")
public class CompositionMigrationProperties {

    /** Display name of the commit author. */
    @NotBlank
    private String authorName = "Practical Challenge Migration";

    /** Email of the commit author. */
    @NotBlank
    private String authorEmail = "practical-challenge-migration@localhost";
}
