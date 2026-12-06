package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;

/**
 * What the app sends to exchange a pairing code for a session (CON-205), before
 * any validation.
 *
 * @param code the pairing code, with or without the dash
 * @param devicePublicKey Ed25519 public key of the device, canonical SPKI DER in base64
 * @param installId stable id of the app installation, a UUID
 * @param consent the consent the student accepted, null when missing
 * @param appVersion version of the app
 * @param os operating system of the device
 * @param supportsDeadlineUpload the desktop can seal its workspace and upload it at the academic deadline
 */
@SuppressWarnings("PMD.CommentSize")
public record ExchangeCommand(String code, String devicePublicKey, String installId, ConsentRecord consent,
        String appVersion, String os, boolean supportsDeadlineUpload) {

    @Override
    public String toString() {
        return "ExchangeCommand[appVersion=" + appVersion + ", os=" + os + "]";
    }
}
