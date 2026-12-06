package ar.edu.utn.frc.tup.p4.reporting.entities.contracts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Read contract the Backoffice holds with one source theme (S8, HT01): which
 * data it sends, how, and how far the agreement went. One row per theme.
 */
@Entity
@Table(name = "source_contract", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
public class SourceContract {

    /** Column length of the source team code. */
    private static final int SOURCE_TEAM_LENGTH = 50;

    /** Column length of the theme name. */
    private static final int SOURCE_NAME_LENGTH = 100;

    /** Column length of the topic or REST route. */
    private static final int TOPIC_LENGTH = 150;

    /** Column length of the enum columns. */
    private static final int ENUM_LENGTH = 20;

    /** Column length of the comma separated event types. */
    private static final int EVENT_TYPES_LENGTH = 500;

    /** Column length of the contract version. */
    private static final int CONTRACT_VERSION_LENGTH = 20;

    /** Team that owns the data, e.g. T02 or T03. */
    @Id
    @Column(name = "source_team", nullable = false, updatable = false, length = SOURCE_TEAM_LENGTH)
    private String sourceTeam;

    /** Human readable name of the theme, e.g. Cursos. */
    @Column(name = "source_name", nullable = false, length = SOURCE_NAME_LENGTH)
    private String sourceName;

    /** Topic the events arrive on; null while it is not defined. */
    @Column(name = "topic", length = TOPIC_LENGTH)
    private String topic;

    /** How the theme delivers its data. */
    @Enumerated(EnumType.STRING)
    @Column(name = "mechanism", nullable = false, length = ENUM_LENGTH)
    private ContractMechanism mechanism;

    /** Agreed event types, comma separated; null or blank when none is agreed yet. */
    @Column(name = "event_types", length = EVENT_TYPES_LENGTH)
    private String eventTypes;

    /** How far the agreement went. */
    @Enumerated(EnumType.STRING)
    @Column(name = "contract_status", nullable = false, length = ENUM_LENGTH)
    private ContractStatus contractStatus;

    /** Version of the agreed contract; null while nothing is agreed. */
    @Column(name = "contract_version", length = CONTRACT_VERSION_LENGTH)
    private String contractVersion;
}
