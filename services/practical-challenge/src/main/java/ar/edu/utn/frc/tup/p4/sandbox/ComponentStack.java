package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * The web stack one component of a frozen composition runs as, sent to the Sandbox next to the publication so it
 * can run that component with the commands of the stack contract.
 * @param componentId id of the component in the composition
 * @param stackId id of the stack of the stack contract
 */
@SuppressWarnings("PMD.CommentSize")
public record ComponentStack(String componentId, String stackId) {
}
