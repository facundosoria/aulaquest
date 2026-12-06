package ar.edu.utn.frc.tup.p4.engine.kafka;

import tools.jackson.databind.json.JsonMapper;

/**
 * Single JSON reader of the sandbox payloads. It exists so the tolerance to
 * fields this service does not model is defined in one place: a payload that
 * cannot be read is not retried, it is parked in the dead letter topic and the
 * correction never completes.
 */
final class SandboxPayloadJson {

    /**
     * Reader used for every sandbox payload, production and tests alike.
     */
    static final JsonMapper MAPPER = JsonMapper.builder().build();

    private SandboxPayloadJson() {
    }
}
