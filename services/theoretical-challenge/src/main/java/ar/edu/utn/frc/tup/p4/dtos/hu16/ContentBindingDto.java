package ar.edu.utn.frc.tup.p4.dtos.hu16;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Binds a content identifier and its version in the closure dispatch (HU16).
 *
 * <p>Nested inside {@link ClosureDispatchRequest} and validated with {@code @Valid}.</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ContentBindingDto {

    /** Unique identifier of the theoretical content. */
    @NotNull
    @JsonProperty("content_id")
    private UUID contentId;

    /**
     * Version of the content at the time of the dispatch.
     * Must be at least 1.
     */
    @NotNull
    @Min(1)
    private Integer version;

}
