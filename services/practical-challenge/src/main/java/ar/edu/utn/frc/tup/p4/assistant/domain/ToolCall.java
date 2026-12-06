package ar.edu.utn.frc.tup.p4.assistant.domain;

/**
 * A tool the model asked the client to run.
 *
 * @param id call id
 * @param name tool name
 * @param arguments arguments as a JSON string
 */
public record ToolCall(String id, String name, String arguments) {
}
