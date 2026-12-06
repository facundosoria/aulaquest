package ar.edu.utn.frc.tup.p4.dtos;

import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data to add a variant to the pool of a practical challenge. The whole
 * body is optional: a variant added without one is labelled by its number.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ChallengeVariantRequest {

    /**
     * Longest name a variant may have.
     */
    public static final int NAME_MAX_LENGTH = 60;

    /**
     * Name the teacher gives the variant to tell it apart. Blank means no name.
     */
    @Size(max = NAME_MAX_LENGTH)
    private String name;
}
