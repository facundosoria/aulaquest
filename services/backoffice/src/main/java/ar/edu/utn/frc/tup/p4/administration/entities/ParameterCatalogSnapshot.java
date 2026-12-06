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

/** Stores the last processed catalog version and its rejected entries. */
@Entity
@Table(name = "parameter_catalog_snapshot", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@SuppressWarnings("checkstyle:MagicNumber")
public class ParameterCatalogSnapshot {
    /** Maximum length for the owner identifier. */
    private static final int OWNER_LENGTH = 50;
    /** Stores or describes @Id. */
    @Id
    @Column(name = "owner_microservice", length = OWNER_LENGTH, nullable = false)
    private String ownerMicroservice;
    /** Stores or describes @Column(name. */
    @Column(name = "catalog_version", nullable = false)
    private long catalogVersion;
    /** Stores or describes @JdbcTypeCode(SqlTypes.JSON). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Convert(converter = JsonValueConverter.class)
    @Column(name = "rejected", nullable = false)
    private Object rejected;
}
