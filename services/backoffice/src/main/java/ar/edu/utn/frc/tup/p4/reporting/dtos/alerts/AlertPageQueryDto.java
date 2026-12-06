package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/** Bounded query parameters; translated labels are resolved by the client. */
@Getter
@Setter
@NoArgsConstructor
public class AlertPageQueryDto {
    /** Largest course identifier accepted by history filters. */
    private static final int MAX_COURSE_ID_LENGTH = 64;
    /** Largest free-text search accepted by history filters. */
    private static final int MAX_SEARCH_LENGTH = 200;
    /** Number of supported alert indicators. */
    private static final int MAX_INDICATORS = 6;
    /** Largest translated course candidate set. */
    private static final int MAX_COURSES = 100;
    /** First page is zero. */
    @Min(0)
    private int page;
    /** Largest supported window. */
    public static final int MAX_SIZE = 100;
    /** Default window size. */
    private static final int DEFAULT_SIZE = 10;
    /** Requested window size. */
    @Min(1)
    @Max(MAX_SIZE)
    private int size = DEFAULT_SIZE;
    /** Optional lifecycle filter. */
    private AlertStatus status;
    /** Optional exact course filter. */
    @Size(max = MAX_COURSE_ID_LENGTH)
    @JsonProperty("course_id")
    private String courseId;
    /** Restricts results to platform alerts. */
    private boolean platform;
    /** Search in stored descriptions, with literal wildcard handling. */
    @Size(max = MAX_SEARCH_LENGTH)
    private String q;
    /** Indicators whose translated names match the search. */
    @Size(max = MAX_INDICATORS)
    private List<AlertIndicator> indicators = List.of();
    /** Known course names matching the search. */
    @Size(max = MAX_COURSES)
    private List<@Size(max = MAX_COURSE_ID_LENGTH) String> courses = List.of();
    /** Whether the translated global label matches the search. */
    @JsonProperty("global_match")
    private boolean globalMatch;
    /**
     * Requested order: wire field and optional direction. Each history declares
     * the fields it allows in its own subclass; blank keeps the current order.
     */
    private String sort;
}
