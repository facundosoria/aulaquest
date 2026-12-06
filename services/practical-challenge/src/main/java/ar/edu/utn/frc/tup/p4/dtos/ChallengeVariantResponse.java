package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * One row of the pool of a practical challenge: the pool base or one of
 * its variants.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ChallengeVariantResponse {

    /**
     * The id of the row (the variant id, or the id of the pool base).
     */
    private String id;

    /**
     * The Motor challenge id the row belongs to, shared by every row of the pool.
     */
    @JsonProperty("challenge_id")
    private String challengeId;

    /**
     * The name the teacher gave the variant, or null for the base and for a
     * variant added without one.
     */
    private String name;

    /**
     * Where the template repository of the row stands.
     */
    @JsonProperty("provisioning_status")
    private ProvisioningStatus provisioningStatus;

    /**
     * The instant the row was created.
     */
    @JsonProperty("creation_datetime")
    private Instant creationDatetime;
}
