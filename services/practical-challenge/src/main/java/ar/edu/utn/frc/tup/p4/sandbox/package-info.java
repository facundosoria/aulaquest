/**
 * Outbound client to the external sandbox execution service.
 *
 * <p>{@link StubSandboxExecutionClient} runs outside {@code kafka} mode; the
 * real dispatch, {@code RestSandboxExecutionClient} of the {@code engine.kafka}
 * package, is registered only in {@code kafka} mode, mirroring the way this
 * package's own {@link SandboxExecutionClient} is consumed.
 */
package ar.edu.utn.frc.tup.p4.sandbox;
