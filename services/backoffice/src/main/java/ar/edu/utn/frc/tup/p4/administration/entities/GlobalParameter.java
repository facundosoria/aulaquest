package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Global configuration parameter of the platform (US-01 / RF-CFG-04).
 * Stored in the administration logical schema.
 */
@Entity
@Table(name = "global_parameter", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GlobalParameter {

    /** Column length of the parameter key. */
    private static final int KEY_LENGTH = 50;

    /** Column length of the parameter name and of the author. */
    private static final int NAME_LENGTH = 100;

    /** Column length of the status and value type codes. */
    private static final int CODE_LENGTH = 20;

    /** Technical identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Registry key, e.g. PAR-13. */
    @Column(name = "param_key", nullable = false, unique = true, length = KEY_LENGTH)
    private String paramKey;

    /** Human readable name. */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /** What the parameter controls. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    // No columnDefinition: forcing "jsonb" here is Postgres-only SQL and breaks
    // schema generation on H2 in tests (Flyway is disabled there). JdbcTypeCode
    // already picks the right native type per dialect (jsonb on Postgres, JSON on H2).
    // Backticks force Hibernate to quote the identifier: H2 2.x reserved "value" as
    // a keyword (it wasn't reserved on Postgres nor on H2 1.4), so schema generation
    // fails on H2 unless the name is quoted. Quoting is a no-op for the real
    // Postgres table already created by V2__global_parameter.sql.
    /** Current value, free JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "`value`", nullable = false)
    private Object value;

    /** Current version, incremented on every change. */
    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    /** Registry status, CONFIRMED or CANDIDATE. */
    @Column(name = "status", nullable = false, length = CODE_LENGTH)
    private String status;

    /** Declared type of the value. */
    @Column(name = "value_type", nullable = false, length = CODE_LENGTH)
    private String valueType;

    /** Themes that consume the parameter. */
    @Column(name = "consumers", columnDefinition = "TEXT")
    private String consumers;

    /** Classification: COURSE or SYSTEM (added in V35). */
    @Builder.Default
    @Column(name = "parameter_type", nullable = false, length = CODE_LENGTH)
    private String parameterType = "SYSTEM";

    /** Author of the last change. */
    @Column(name = "updated_by", length = NAME_LENGTH)
    private String updatedBy;

    /** Instant of the last change. */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
