package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushDelta;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import com.fasterxml.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Pure projection of an observed push into the signed SERVER event payload. */
final class GitPushEventPayload {
    private GitPushEventPayload() {
    }

    /**
     * Preserves the signed payload field names and observed facts.
     * @param update accepted reference update
     * @param delta provider comparison facts
     * @param receipt durable upstream receipt
     * @return payload for the SERVER evidence stream
     */
    static ObjectNode build(RefUpdate update, GitPushDelta delta, JsonNode receipt) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("ref", update.refName())
                .put("oldSha", update.oldSha())
                .put("newSha", update.newSha())
                .put("commitCount", delta.commitCount())
                .put("packBytes", receipt.path("pack_bytes").asLong())
                .put("addedLines", delta.addedLines())
                .put("removedLines", delta.removedLines())
                .put("diffComplete", delta.complete());
        delta.changedFiles().forEach(payload.putArray("changedFiles")::add);
        ArrayNode fileDeltas = payload.putArray("fileDeltas");
        for (GitPushDelta.FileDelta file : delta.fileDeltas()) {
            fileDeltas.addObject()
                    .put("path", file.path())
                    .put("addedLines", file.addedLines())
                    .put("removedLines", file.removedLines());
        }
        String trigger = receipt.path("client_trigger").asText("");
        if (!trigger.isBlank()) {
            payload.put("clientTrigger", trigger);
        }
        return payload;
    }
}
