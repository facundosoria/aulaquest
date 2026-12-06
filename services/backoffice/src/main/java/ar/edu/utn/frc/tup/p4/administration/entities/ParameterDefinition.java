package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * Definition and governance metadata of a platform parameter (SL-02).
 * Stored in the administration schema catalog.
 */
@Entity
@Table(name = "parameter_definition", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParameterDefinition {

    /** Maximum column length of parameter key. */
    private static final int KEY_LENGTH = 50;

    /** Maximum column length of parameter name and created_by. */
    private static final int NAME_LENGTH = 100;

    /** Maximum column length of classification and status codes. */
    private static final int CODE_LENGTH = 20;

    /**
     * Unique parameter key (e.g. "PAR-01" or "t10.unit.characters_limit").
     */
    @Id
    @Column(name = "param_key", nullable = false, length = KEY_LENGTH)
    private String paramKey;

    /**
     * Human-readable descriptive name.
     */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /**
     * Description of what this parameter governs.
     */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /**
     * Owning / target microservice (e.g. "T03_CHALLENGES", "T10_ROADMAP").
     */
    @Column(name = "owner_microservice", nullable = false, length = KEY_LENGTH)
    private String ownerMicroservice;

    /** Ownership scope; existing platform definitions remain PLATFORM. */
    @Column(name = "scope", nullable = false, length = CODE_LENGTH)
    @Builder.Default
    private String scope = "PLATFORM";

    /**
     * Parameter classification: COURSE (overridable per cohort) or SYSTEM (global).
     */
    @Column(name = "parameter_type", nullable = false, length = CODE_LENGTH)
    private String parameterType;

    /**
     * Value data type: INTEGER, DECIMAL, BOOLEAN, STRING, OBJECT.
     */
    @Column(name = "value_type", nullable = false, length = CODE_LENGTH)
    private String valueType;

    /**
     * Declarative validation rules (ranges, allowed keys, schema) stored as JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "validation_rules")
    private Object validationRules;

    /**
     * Factory default value of the platform stored as JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "default_value", nullable = false)
    private Object defaultValue;

    /**
     * Lifecycle status: ACTIVE or DEPRECATED.
     */
    @Column(name = "status", nullable = false, length = CODE_LENGTH)
    private String status;

    /** Origin of this definition: DECLARED by a producer or MANUAL by an administrator. */
    @Column(name = "origin", nullable = false, length = CODE_LENGTH)
    @Builder.Default
    private String origin = "MANUAL";

    /**
     * Creation timestamp.
     */
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /**
     * User or actor who created the definition.
     */
    @Column(name = "created_by", nullable = false, length = NAME_LENGTH)
    private String createdBy;
}
