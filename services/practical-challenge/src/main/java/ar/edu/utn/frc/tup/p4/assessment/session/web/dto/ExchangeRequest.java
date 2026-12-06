package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Body of the exchange of a pairing code for a session (CON-205). Every field is
 * checked by the service, in the order of the exchange, so this record carries no
 * validation annotations.
 *
 * @param code the pairing code shown by the web page, with or without the dash
 * @param devicePublicKey Ed25519 public key of the device, canonical SPKI DER in base64
 * @param installId stable id of the app installation, a UUID
 * @param consent the consent the student accepted in the app
 * @param appVersion version of the app
 * @param os operating system of the device
 * @param supportsDeadlineUpload the desktop can seal its workspace and upload it at the academic deadline;
 *        absent or false for every older client
 */
@Schema(description = "Exchange of a pairing code for a session")
@SuppressWarnings("PMD.CommentSize")
public record ExchangeRequest(
        @Schema(example = "7KQ2-M9XP") String code,
        @JsonProperty("device_public_key")
        @Schema(description = "Canonical Ed25519 SubjectPublicKeyInfo DER, base64") String devicePublicKey,
        @JsonProperty("install_id")
        @Schema(example = "6f1c4b0e-6d0f-4a5e-9a8b-0a2c3d4e5f60") String installId,
        Consent consent,
        @JsonProperty("app_version")
        @Schema(example = "1.0.0") String appVersion,
        @Schema(example = "Windows 11") String os,
        @JsonProperty("supports_deadline_upload")
        @Schema(description = "The desktop can seal its workspace and upload the sealed commit at the academic "
                + "deadline; absent or false for older clients")
        Boolean supportsDeadlineUpload) {

    /**
     * The consent of the student.
     *
     * @param version version of the consent text
     * @param acceptedAt moment the student accepted it
     * @param textHash hash of the consent text the student saw
     */
    public record Consent(String version,
            @JsonProperty("accepted_at") Instant acceptedAt,
            @JsonProperty("text_hash") String textHash) {
    }
}
