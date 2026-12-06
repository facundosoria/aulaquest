package ar.edu.utn.frc.tup.p4.administration.entities;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Composite database identifier for a catalog producer authorization. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class ParameterCatalogProducerId implements Serializable {
    /** Serialization identifier for the JPA key type. */
    private static final long serialVersionUID = 1L;
    /** Stores or describes ownerMicroservice. */
    private String ownerMicroservice;
    /** Stores or describes producer. */
    private String producer;
}
