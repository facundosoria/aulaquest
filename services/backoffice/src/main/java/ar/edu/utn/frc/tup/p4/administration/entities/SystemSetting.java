package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Platform-wide system setting (HU19, SYS-01..07): language, time zone, date
 * and number formats and the report limits. Unlike the global parameters, no
 * other theme consumes them and they publish no event.
 * Stored in the administration logical schema (V36).
 */
@Entity
@Table(name = "system_setting", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SystemSetting {

    /** Value type of a setting returned as plain text. */
    public static final String TYPE_TEXT = "TEXT";

    /** Value type of a setting whose text holds a JSON object. */
    public static final String TYPE_JSON = "JSON";

    /** Column length of the setting key and of the value type. */
    private static final int CODE_LENGTH = 10;

    /** Column length of the setting name and of the author. */
    private static final int NAME_LENGTH = 100;

    /** Setting key, e.g. SYS-03. */
    @Id
    @Column(name = "setting_key", nullable = false, updatable = false, length = CODE_LENGTH)
    private String settingKey;

    /** Human readable name. */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /** What the setting controls. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    // Backticks quote the identifier: "value" is a reserved word on H2 2.x, the
    // database the context tests generate the schema on (see GlobalParameter).
    /** Current value as text; a JSON object when the value type is JSON. */
    @Column(name = "`value`", nullable = false, columnDefinition = "TEXT")
    private String value;

    /** How the value is returned: TEXT or JSON. */
    @Column(name = "value_type", nullable = false, length = CODE_LENGTH)
    private String valueType;

    /** Current version, incremented on every change. */
    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    /** Author of the last change. */
    @Column(name = "updated_by", length = NAME_LENGTH)
    private String updatedBy;

    /** Instant of the last change. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
