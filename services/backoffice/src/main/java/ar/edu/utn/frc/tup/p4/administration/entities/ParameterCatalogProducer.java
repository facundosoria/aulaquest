package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Whitelist of services allowed to declare parameter catalogs. */
@Entity
@Table(name = "parameter_catalog_producer", schema = "administration")
@IdClass(ParameterCatalogProducerId.class)
@Getter
@Setter
@NoArgsConstructor
@SuppressWarnings("checkstyle:MagicNumber")
public class ParameterCatalogProducer {
    /** Maximum length for the producer owner identifier. */
    private static final int OWNER_LENGTH = 50;
    /** Maximum length for a producer identifier. */
    private static final int PRODUCER_LENGTH = 100;
    /** Stores or describes @Id. */
    @Id
    @Column(name = "owner_microservice", length = OWNER_LENGTH, nullable = false)
    private String ownerMicroservice;
    /** Stores or describes @Id. */
    @Id
    @Column(name = "producer", length = PRODUCER_LENGTH, nullable = false)
    private String producer;
}
