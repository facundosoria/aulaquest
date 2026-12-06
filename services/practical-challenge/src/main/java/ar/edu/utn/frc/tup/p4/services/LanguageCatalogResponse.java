package ar.edu.utn.frc.tup.p4.services;

import java.util.List;

/**
 * Internal description of one programming language, read by the technology catalog to fill the authoring
 * metadata of its entries. It is never serialized: the wire contract is {@code PracticalTechnologyResponse} in the dtos package.
 * @param code the language code, the same value the {@code language} field of a challenge carries
 * @param name the name shown to a person
 * @param extensions file extensions, without the dot, that carry the sources of the language
 * @param defaultFile file a solution sent as one code string takes
 * @param applicableDimensions weight keys a rubric of the language can weigh
 * @param availableFrontendKinds frontend variants supported for the language
 * @param availableStyleChecks style criteria the language offers, in catalog order
 * @param defaultStyleChecks style criteria a rubric evaluates when it does not choose
 */
@SuppressWarnings("PMD.CommentSize")
record LanguageCatalogResponse(
        String code,
        String name,
        List<String> extensions,
        String defaultFile,
        List<String> applicableDimensions,
        List<String> availableFrontendKinds,
        List<String> availableStyleChecks,
        List<String> defaultStyleChecks) {
}
