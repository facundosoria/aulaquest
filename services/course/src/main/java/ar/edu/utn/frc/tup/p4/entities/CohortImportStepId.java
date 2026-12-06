package ar.edu.utn.frc.tup.p4.entities;
import java.io.Serializable; import java.util.UUID;
public record CohortImportStepId(UUID importId, String stepKey) implements Serializable { }
