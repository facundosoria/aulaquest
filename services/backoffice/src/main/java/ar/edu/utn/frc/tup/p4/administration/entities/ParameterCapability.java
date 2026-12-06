package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Stores the latest declared capability and its reconciliation state. */
@Entity
@Table(name = "parameter_capability", schema = "administration")
@IdClass(ParameterCapabilityId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@SuppressWarnings("checkstyle:MagicNumber")
public class ParameterCapability {
    /** Maximum length for owner and parameter identifiers. */
    private static final int IDENTIFIER_LENGTH = 50;
    /** Maximum parameter name length. */
    private static final int NAME_LENGTH = 100;
    /** Maximum parameter description length. */
    private static final int DESCRIPTION_LENGTH = 500;
    /** Maximum length for catalog enum values. */
    private static final int ENUM_VALUE_LENGTH = 20;
    /** Stores or describes @Id. */
    @Id
    @Column(name = "owner_microservice", length = IDENTIFIER_LENGTH, nullable = false)
    private String ownerMicroservice;
    /** Stores or describes @Id. */
    @Id
    @Column(name = "param_key", length = IDENTIFIER_LENGTH, nullable = false)
    private String paramKey;
    /** Stores or describes @Column(name. */
    @Column(name = "name", length = NAME_LENGTH, nullable = false)
    private String name;
    /** Stores or describes @Column(name. */
    @Column(name = "description", length = DESCRIPTION_LENGTH)
    private String description;
    /** Stores or describes @Column(name. */
    @Column(name = "parameter_type", length = ENUM_VALUE_LENGTH, nullable = false)
    private String parameterType;
    /**
     * Scope declared by the capability owner; absent wire values default to
     * ORGANIZATION.
     */
    @Column(name = "scope", length = ENUM_VALUE_LENGTH, nullable = false)
    @Builder.Default
    private String scope = "ORGANIZATION";
    /** Stores or describes @Column(name. */
    @Column(name = "value_type", length = ENUM_VALUE_LENGTH, nullable = false)
    private String valueType;
    /** Stores or describes @JdbcTypeCode(SqlTypes.JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "default_value", nullable = false)
    private Object defaultValue;
    /** Stores or describes @JdbcTypeCode(SqlTypes.JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "validation_rules")
    private Object validationRules;
    /** Stores or describes @Column(name. */
    @Column(name = "readiness", length = ENUM_VALUE_LENGTH, nullable = false)
    private String readiness;
    /** Stores or describes @Column(name. */
    @Column(name = "status", length = ENUM_VALUE_LENGTH, nullable = false)
    private String status;
    /** Stores or describes @Column(name. */
    @Column(name = "drift", nullable = false)
    private boolean drift;
    /** Stores or describes @Column(name. */
    @Column(name = "catalog_version", nullable = false)
    private long catalogVersion;
}
