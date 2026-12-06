package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Capacity pool in LLM credit market (contract {@code b8-candidate-1}).
 *
 * @param contractVersion technical contract version, e.g. {@code b8-candidate-1}
 * @param capacityPoolId opaque capacity pool identifier
 * @param state pool status: {@code OPEN}, {@code CLOSING}, or {@code CLOSED}
 * @param version optimistic locking version
 * @param creditsPolicy economic policy version, e.g. {@code CREDITS_V1}
 * @param allocatedCredits total credits allocated to the pool
 * @param availableCredits credits currently available to be reserved
 * @param reservedCredits credits currently held in active reservations
 * @param restrictedCredits backing credits temporarily restricted
 * @param deliveredCredits total historic credits delivered
 * @param packageCredits credits quantity per fixed commercial package
 * @param packagesAvailable packages available to purchase
 * @param releasedCredits credits released upon pool closure request
 * @param commitmentsPending pending commitments upon pool closure request
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmPoolDto(
        @JsonProperty("contract_version") String contractVersion,
        @JsonProperty("capacity_pool_id") UUID capacityPoolId,
        @JsonProperty("state") String state,
        @JsonProperty("version") Long version,
        @JsonProperty("credits_policy") String creditsPolicy,
        @JsonProperty("allocated_credits") Long allocatedCredits,
        @JsonProperty("available_credits") Long availableCredits,
        @JsonProperty("reserved_credits") Long reservedCredits,
        @JsonProperty("restricted_credits") Long restrictedCredits,
        @JsonProperty("delivered_credits") Long deliveredCredits,
        @JsonProperty("package_credits") Integer packageCredits,
        @JsonProperty("packages_available") Integer packagesAvailable,
        @JsonProperty("released_credits") Long releasedCredits,
        @JsonProperty("commitments_pending") Long commitmentsPending
) {

    /**
     * Packages of {@code creditsQuantity} credits that can be sold now. Only
     * the link response carries {@code packages_available}; the pool read
     * (contract §4.2) does not, so it is computed from the reservable credits.
     * A pool that is not {@code OPEN} or has restricted credits sells nothing.
     *
     * @param creditsQuantity credits per package of the offer
     * @return packages available, or {@code null} when the pool does not say
     */
    public Integer packagesFor(Integer creditsQuantity) {
        if (packagesAvailable != null) {
            return packagesAvailable;
        }
        if (availableCredits == null || creditsQuantity == null || creditsQuantity <= 0) {
            return null;
        }
        if (!"OPEN".equalsIgnoreCase(state) || restrictedCredits != null && restrictedCredits > 0) {
            return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, availableCredits / creditsQuantity);
    }
}
