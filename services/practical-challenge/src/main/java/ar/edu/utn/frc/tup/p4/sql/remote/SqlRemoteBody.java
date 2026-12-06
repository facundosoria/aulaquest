package ar.edu.utn.frc.tup.p4.sql.remote;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Purpose-specific filtered result, not the input key or hidden result tables.
 * @param problems teacher-only certification problems
 * @param run public visible trial result
 * @param tables visible catalog
 * @param items official verdicts
 */
public record SqlRemoteBody(@JsonProperty("problems") List<String> problems,
                             @JsonProperty("run") SqlRunResponse run,
                             @JsonProperty("tables") List<SqlTableView> tables,
                             @JsonProperty("items") List<Item> items) {
    /** Official dataset result.
     * @param datasetId authoritative dataset identity
     * @param correct comparison verdict
     * @param feedback filtered feedback
     */
    public record Item(@JsonProperty("dataset_id") String datasetId,
                        @JsonProperty("correct") boolean correct,
                        @JsonProperty("feedback") SqlDatasetFeedback feedback) {
    }
}
