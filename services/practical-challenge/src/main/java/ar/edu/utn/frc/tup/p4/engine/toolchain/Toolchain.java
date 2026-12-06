package ar.edu.utn.frc.tup.p4.engine.toolchain;

/**
 * One toolchain as the engine sees it. Several languages may share a single
 * instance, which is how a runtime serving more than one language declares its
 * binding once instead of once per language.
 *
 * @param descriptor the data that binds the toolchain
 * @param projectLayout the slots an authored project must fill
 */
public record Toolchain(ToolchainDescriptor descriptor, ProjectLayout projectLayout) {
}
