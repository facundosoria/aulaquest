package ar.edu.utn.frc.tup.p4.vpcr.services;

/** One indexed authoring validation problem or warning.
 * @param index file index, when applicable
 * @param field contract field
 * @param message validation message
 */
public record ReviewChallengeValidationProblem(Integer index, String field, String message) {
}
