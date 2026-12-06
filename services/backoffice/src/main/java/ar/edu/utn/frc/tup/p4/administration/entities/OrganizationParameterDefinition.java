package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/** Metadata for one parameter owned by an organization. */
@Entity
@Table(name = "organization_parameter_definition", schema = "administration", uniqueConstraints = {
        @UniqueConstraint(name = "uq_organization_parameter_definition_org_key",
                columnNames = {"organization_id", "param_key"})
})
@Getter
@Setter
@NoArgsConstructor
public class OrganizationParameterDefinition {

    /** Maximum column length of parameter key. */
    private static final int KEY_LENGTH = 50;

    /** Maximum column length of parameter name and created_by. */
    private static final int NAME_LENGTH = 100;

    /** Maximum column length of classification and status codes. */
    private static final int CODE_LENGTH = 20;

    /** Technical identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Organization that owns this definition. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Parameter key, unique only inside the owning organization. */
    @Column(name = "param_key", nullable = false, length = KEY_LENGTH)
    private String paramKey;

    /** Human-readable name. */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /** Functional description. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Declared capability owner or Backoffice for a free org.* key. */
    @Column(name = "owner_microservice", nullable = false, length = KEY_LENGTH)
    private String ownerMicroservice;

    /** COURSE parameters can be overridden for a cohort by Courses. */
    @Column(name = "parameter_type", nullable = false, length = CODE_LENGTH)
    private String parameterType;

    /** Data type used by the validation strategy. */
    @Column(name = "value_type", nullable = false, length = CODE_LENGTH)
    private String valueType;

    /** Declarative validation rules. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "validation_rules")
    private Object validationRules;

    /** Initial value recorded when the organization creates the definition. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "default_value", nullable = false)
    private Object defaultValue;

    /** Lifecycle status. */
    @Column(name = "status", nullable = false, length = CODE_LENGTH)
    private String status;

    /** DECLARED when paired to a capability, otherwise MANUAL. */
    @Column(name = "origin", nullable = false, length = CODE_LENGTH)
    private String origin;

    /** Creation time in UTC. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Actor that created the definition. */
    @Column(name = "created_by", nullable = false, length = NAME_LENGTH)
    private String createdBy;
}
