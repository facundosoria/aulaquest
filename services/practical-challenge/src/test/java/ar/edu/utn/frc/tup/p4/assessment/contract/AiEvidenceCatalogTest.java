package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contract 08: the client AI events are catalogued and need consent version 6. */
class AiEvidenceCatalogTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String HASH = "0".repeat(64);
    private static final String CLIENT_TS = "2026-11-09T12:00:00.000Z";
    private static final int CONSENT_V5 = 5;
    private static final int CONSENT_V6 = 6;

    @Test
    void settingsChangedIsRejectedUnderConsentV5AndAcceptedUnderV6() {
        ClientEventEnvelope event = event("IDE_AI_SETTINGS_CHANGED", AssessmentEventSource.IDE, settings());

        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(event, CONSENT_V5))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("consent version 6");
        assertThatCode(() -> AssessmentClientEventCatalog.validate(event, CONSENT_V6)).doesNotThrowAnyException();
    }

    @Test
    void agentEditRevertedIsRejectedUnderConsentV5AndAcceptedUnderV6() {
        ClientEventEnvelope event = event("AGENT_EDIT_REVERTED", AssessmentEventSource.AGENT, revert("undo"));

        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(event, CONSENT_V5))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("requires consent version 6");
        assertThatCode(() -> AssessmentClientEventCatalog.validate(event, CONSENT_V6)).doesNotThrowAnyException();
    }

    @Test
    void runStartedWithALauncherNeedsConsentV6ButARunWithoutOneDoesNot() {
        ObjectNode plain = run();
        ObjectNode launched = run().put("launchedBy", "AGENT");

        assertThatCode(() -> AssessmentClientEventCatalog.validate(
                event("RUN_STARTED", AssessmentEventSource.RUNNER, plain), CONSENT_V5)).doesNotThrowAnyException();
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("RUN_STARTED", AssessmentEventSource.RUNNER, launched), CONSENT_V5))
                .hasMessageContaining("consent version 6");
        assertThatCode(() -> AssessmentClientEventCatalog.validate(
                event("RUN_STARTED", AssessmentEventSource.RUNNER, launched), CONSENT_V6)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROBOT", "", "student"})
    void runStartedRejectsAnUnknownLauncher(String launcher) {
        ClientEventEnvelope event = event("RUN_STARTED", AssessmentEventSource.RUNNER,
                run().put("launchedBy", launcher));

        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(event, CONSENT_V6))
                .hasMessageContaining("launchedBy");
    }

    @Test
    void revertRejectsAnUnknownWayANegativeCountAndAMissingFingerprint() {
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("AGENT_EDIT_REVERTED", AssessmentEventSource.AGENT, revert("magic")), CONSENT_V6))
                .hasMessageContaining("via");
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("AGENT_EDIT_REVERTED", AssessmentEventSource.AGENT,
                        revert("manual").put("linesRemoved", -1)), CONSENT_V6))
                .hasMessageContaining("linesRemoved");
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("AGENT_EDIT_REVERTED", AssessmentEventSource.AGENT,
                        revert("manual").put("fingerprint", " ")), CONSENT_V6))
                .hasMessageContaining("fingerprint");
    }

    @Test
    void settingsChangedNeedsItsMinimumFieldsAndAKnownSource() {
        ObjectNode missing = settings();
        missing.remove("newValueHash");
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("IDE_AI_SETTINGS_CHANGED", AssessmentEventSource.IDE, missing), CONSENT_V6))
                .hasMessageContaining("newValueHash");
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("IDE_AI_SETTINGS_CHANGED", AssessmentEventSource.RUNNER, settings()), CONSENT_V6))
                .hasMessageContaining("source");
        assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                event("IDE_AI_SETTINGS_CHANGED", AssessmentEventSource.IDE, settings().put("settingKey", " ")),
                CONSENT_V6)).hasMessageContaining("settingKey");
    }

    @Test
    void theOneArgumentValidationStaysConsentAgnosticAndOtherTypesNeedNoConsent() {
        ClientEventEnvelope heartbeat = event("HEARTBEAT", AssessmentEventSource.AGENT,
                MAPPER.createObjectNode().put("intervalSec", 20).put("bufferedEvents", 0));

        assertThatCode(() -> AssessmentClientEventCatalog.validate(heartbeat, 1)).doesNotThrowAnyException();
        assertThat(AssessmentClientEventCatalog.minimumConsentVersion(heartbeat)).isEqualTo(1);
        assertThatCode(() -> AssessmentClientEventCatalog.validate(
                event("AGENT_EDIT_REVERTED", AssessmentEventSource.AGENT, revert("undo")))).doesNotThrowAnyException();
    }

    @Test
    void serverOnlyAiTypesAreNotClientTypes() {
        for (String type : AiEvidenceTypes.NEW_SERVER_TYPES) {
            assertThatThrownBy(() -> AssessmentClientEventCatalog.validate(
                    event(type, AssessmentEventSource.APP, MAPPER.createObjectNode())))
                    .hasMessageContaining("Unknown client event type");
        }
    }

    private ObjectNode settings() {
        return MAPPER.createObjectNode().put("settingKey", "chat.agent.enabled")
                .put("oldValueHash", "sha256:" + HASH).put("newValueHash", "sha256:" + HASH).put("scope", "user");
    }

    private ObjectNode revert(String via) {
        return MAPPER.createObjectNode().put("path", "src/Main.java").put("fingerprint", "sha256:" + HASH)
                .put("linesRemoved", 4).put("via", via);
    }

    private ObjectNode run() {
        return MAPPER.createObjectNode().put("runId", "r-1").put("kind", "TEST").put("toolchainAlias", "java")
                .put("imageDigest", "sha256:" + HASH).put("command", "tpi-run test");
    }

    private ClientEventEnvelope event(String type, AssessmentEventSource source, ObjectNode payload) {
        return new ClientEventEnvelope(UUID.randomUUID(), UUID.randomUUID(), AssessmentStream.CLIENT, 1, CLIENT_TS,
                type, 1, payload, HASH, HASH, HASH, source);
    }
}
