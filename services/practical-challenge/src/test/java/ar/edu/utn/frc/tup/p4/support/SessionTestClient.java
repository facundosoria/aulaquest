package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives the public assessment routes the way the desktop app does, so the tests of
 * the session lifecycle do not repeat the pairing steps.
 */
public class SessionTestClient {

    private static final String BASE = "/api/practical-challenge/public/assessment/sessions";
    private static final String PRIVATE_BASE = "/api/practical-challenge/assessment/sessions";

    private static final String TEST_ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";
    private static final java.util.Map<String, String> ATTEMPTS_BY_TEST_TOKEN = new ConcurrentHashMap<>();

    private final MockMvc mockMvc;

    private final PairingCodeService pairingCodes;

    private final ConsentCatalog catalog;

    private final Supplier<Instant> now;

    public SessionTestClient(MockMvc mockMvc, PairingCodeService pairingCodes, ConsentCatalog catalog,
            Supplier<Instant> now) {
        this.mockMvc = mockMvc;
        this.pairingCodes = pairingCodes;
        this.catalog = catalog;
        this.now = now;
    }

    /**
     * A session the exchange opened.
     * @param sessionId the session
     * @param token its token
     */
    public record Paired(String sessionId, String token, String attemptId) {
        public Paired(String sessionId, String token) {
            this(sessionId, token, null);
        }
    }

    private static final java.util.Map<String, DeviceKeyFixture> DEVICES_BY_SESSION = new ConcurrentHashMap<>();

    public String logoutSignature(Paired session, Instant signedAt) {
        DeviceKeyFixture device = DEVICES_BY_SESSION.get(session.sessionId());
        return device.sign("tpi-assessment-logout\n" + session.sessionId() + "\n" + signedAt);
    }

    /**
     * Signs a token refresh request with the device key paired to the session.
     * @param session paired session
     * @param signedAt signing timestamp
     * @return base64 Ed25519 signature
     */
    public String refreshSignature(Paired session, Instant signedAt) {
        DeviceKeyFixture device = DEVICES_BY_SESSION.get(session.sessionId());
        return device.sign("tpi-assessment-refresh\n" + session.sessionId() + "\n" + signedAt);
    }

    /**
     * Signs a submit with the device key paired to the session (S3-HU16).
     * @param session paired session
     * @param signedAt signing timestamp
     * @return base64 Ed25519 signature
     */
    public String submitSignature(Paired session, Instant signedAt) {
        DeviceKeyFixture device = DEVICES_BY_SESSION.get(session.sessionId());
        return device.sign("tpi-assessment-submit\n" + session.sessionId() + "\n" + signedAt);
    }

    /**
     * The body of a submit signed by the device of the session, the way the desktop app sends it.
     * @param session paired session
     * @param signedAt signing timestamp
     * @return the JSON body
     */
    public String submitBody(Paired session, Instant signedAt) {
        return "{\"session_id\":\"" + session.sessionId() + "\",\"signed_at\":\"" + signedAt
                + "\",\"signature\":\"" + submitSignature(session, signedAt) + "\"}";
    }

    /**
     * Signs a deadline upload claim with the device key paired to the session (SES-019).
     * @param session paired session
     * @param attemptId the attempt of the path
     * @param commitSha the commit the desktop sealed
     * @param signedAt signing timestamp
     * @return base64 Ed25519 signature
     */
    public String deadlineUploadSignature(Paired session, String attemptId, String commitSha, Instant signedAt) {
        DeviceKeyFixture device = DEVICES_BY_SESSION.get(session.sessionId());
        return device.sign("tpi-assessment-deadline-upload\n" + attemptId + "\n" + session.sessionId() + "\n"
                + commitSha + "\n" + signedAt);
    }

    /**
     * The body of a deadline upload signed by the device of the session, the way the desktop app sends it.
     * @param session paired session
     * @param attemptId the attempt of the path
     * @param commitSha the commit the desktop sealed
     * @param signedAt signing timestamp
     * @return the JSON body
     */
    public String deadlineUploadBody(Paired session, String attemptId, String commitSha, Instant signedAt) {
        return "{\"session_id\":\"" + session.sessionId() + "\",\"commit_sha\":\"" + commitSha
                + "\",\"signed_at\":\"" + signedAt + "\",\"signature\":\""
                + deadlineUploadSignature(session, attemptId, commitSha, signedAt) + "\"}";
    }

    /**
     * Issues a pairing code for the attempt, as its student.
     * @param attempt the attempt
     * @return the code
     */
    public String issueCode(AttemptEntity attempt) {
        try (var identity = TestRequestIdentity.service(attempt.getOrganizationId())) {
            return pairingCodes.issue(attempt.getId(), attempt.getStudentId()).code();
        }
    }

    /**
     * Calls the exchange.
     * @param code the pairing code
     * @param installId the installation id
     * @param device the device key
     * @return the response
     * @throws Exception when the call fails
     */
    public ResultActions exchange(String code, String installId, DeviceKeyFixture device) throws Exception {
        return exchangeFrom(null, code, installId, device);
    }

    /**
     * Calls the exchange of a desktop that can seal and upload its workspace at the academic deadline.
     * @param code the pairing code
     * @param installId the installation id
     * @param device the device key
     * @return the response
     * @throws Exception when the call fails
     */
    public ResultActions exchangeWithDeadlineUpload(String code, String installId, DeviceKeyFixture device)
            throws Exception {
        return exchangeFrom(null, code, installId, device, true);
    }

    /**
     * Calls the exchange from a given source address, the way the gateway forwards it.
     * @param source the caller address in {@code X-Forwarded-For}, or null for none
     * @param code the pairing code
     * @param installId the installation id
     * @param device the device key
     * @return the response
     * @throws Exception when the call fails
     */
    public ResultActions exchangeFrom(String source, String code, String installId, DeviceKeyFixture device)
            throws Exception {
        return exchangeFrom(source, code, installId, device, false);
    }

    private ResultActions exchangeFrom(String source, String code, String installId, DeviceKeyFixture device,
            boolean supportsDeadlineUpload) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"device_public_key\":\"" + spki(device)
                + "\",\"install_id\":\"" + installId + "\",\"app_version\":\"1.0.0\",\"os\":\"Windows 11\","
                + (supportsDeadlineUpload ? "\"supports_deadline_upload\":true," : "")
                + "\"consent\":" + ConsentFixture.json(catalog, now.get().minusSeconds(60)) + "}";
        var request = post(BASE).header("X-Principal-Type", "user")
                .header("X-User-Id", "session-test-user").header("X-User-Roles", "STUDENT")
                .header("X-Organization-Id", "7e570000-0000-4000-8000-000000000001")
                .header("X-Assessment-Contract", "1.0")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (source != null) {
            request.header("X-Forwarded-For", source);
        }
        return mockMvc.perform(request);
    }

    private static String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }

    /**
     * Issues a code and pairs with it, expecting success.
     * @param attempt the attempt
     * @param installId the installation id
     * @param device the device key
     * @return the new session
     * @throws Exception when the call fails
     */
    public Paired pair(AttemptEntity attempt, String installId, DeviceKeyFixture device) throws Exception {
        String json = exchange(issueCode(attempt), installId, device).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return register(attempt, device, json);
    }

    /**
     * Pairs from a new installation with a new device key.
     * @param attempt the attempt
     * @return the new session
     * @throws Exception when the call fails
     */
    public Paired pair(AttemptEntity attempt) throws Exception {
        return pair(attempt, UUID.randomUUID().toString(), new DeviceKeyFixture());
    }

    /**
     * Pairs a desktop that says at the exchange it can seal and upload its workspace at the deadline.
     * @param attempt the attempt
     * @return the new session
     * @throws Exception when the call fails
     */
    public Paired pairWithDeadlineUpload(AttemptEntity attempt) throws Exception {
        DeviceKeyFixture device = new DeviceKeyFixture();
        String json = exchangeWithDeadlineUpload(issueCode(attempt), UUID.randomUUID().toString(), device)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return register(attempt, device, json);
    }

    private static Paired register(AttemptEntity attempt, DeviceKeyFixture device, String json) {
        String token = json.replaceAll(".*\"session_token\":\"([^\"]+)\".*", "$1");
        ATTEMPTS_BY_TEST_TOKEN.put(token, attempt.getId());
        String sessionId = json.replaceAll(".*\"session_id\":\"([^\"]+)\".*", "$1");
        DEVICES_BY_SESSION.put(sessionId, device);
        return new Paired(sessionId, token, attempt.getId());
    }

    /**
     * Calls the dev ping, which stands in for the routes of the other epics.
     * @param session the session in the path
     * @param token the token, or null for none
     * @param scope the scope the call requires, or null for none
     * @return the response
     * @throws Exception when the call fails
     */
    public ResultActions ping(String session, String token, String scope) throws Exception {
        String attemptId = token == null ? null : ATTEMPTS_BY_TEST_TOKEN.get(token);
        var request = get(PRIVATE_BASE + "/" + session + "/dev/ping" + (scope == null ? "" : "?scope=" + scope))
                .header("X-Assessment-Contract", "1.0")
                .header("X-Organization-Id", TEST_ORGANIZATION_ID);
        if (attemptId != null) {
            request.header("Authorization", "Bearer " + token)
                    .header("X-Principal-Type", "assessment")
                    .header("X-Attempt-Id", attemptId)
                    .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        }
        return mockMvc.perform(request);
    }

    /**
     * Sends the mocked connection signal (M7) of the dev profile.
     * @param session the session in the path
     * @param token the session token
     * @return the response
     * @throws Exception when the call fails
     */
    public ResultActions heartbeat(String session, String token) throws Exception {
        String attemptId = ATTEMPTS_BY_TEST_TOKEN.get(token);
        var request = post(PRIVATE_BASE + "/" + session + "/dev/heartbeat")
                .header("X-Assessment-Contract", "1.0")
                .header("X-Organization-Id", TEST_ORGANIZATION_ID);
        if (attemptId != null) {
            request.header("Authorization", "Bearer " + token)
                    .header("X-Principal-Type", "assessment")
                    .header("X-Attempt-Id", attemptId)
                    .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        }
        return mockMvc.perform(request);
    }

    /**
     * Sends the signal that the paired desktop finished preparing and is ready to clone, as the
     * desktop app does when it reaches the activation wait.
     * @param session the paired session
     * @return the response
     * @throws Exception when the call fails
     */
    public ResultActions ready(Paired session) throws Exception {
        return mockMvc.perform(post(PRIVATE_BASE + "/" + session.sessionId() + "/ready")
                .header("X-Assessment-Contract", "1.0")
                .header("X-Organization-Id", TEST_ORGANIZATION_ID)
                .header("Authorization", "Bearer " + session.token())
                .header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", session.attemptId())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit"));
    }
}
