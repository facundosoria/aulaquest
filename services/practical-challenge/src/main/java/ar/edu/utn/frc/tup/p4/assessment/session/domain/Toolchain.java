package ar.edu.utn.frc.tup.p4.assessment.session.domain;

/**
 * A toolchain selected from an assessment stack for a challenge build.
 * @param alias the stable stack alias
 * @param image the digest-pinned image the desktop receives for that alias
 */
public record Toolchain(String alias, String image) {
}
