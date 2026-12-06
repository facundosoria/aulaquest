package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKey;

import java.util.UUID;

/**
 * An exchange whose fields were checked: the key is a usable Ed25519 key and the
 * installation id a UUID.
 *
 * @param code the pairing code as the app sent it
 * @param deviceKey the device key
 * @param installId stable id of the app installation
 * @param consent the consent that passed the validator
 * @param appVersion version of the app
 * @param os operating system of the device
 * @param supportsDeadlineUpload the desktop can seal its workspace and upload it at the academic deadline
 */
@SuppressWarnings("PMD.CommentSize")
public record ValidatedExchange(String code, DeviceKey deviceKey, UUID installId, ConsentRecord consent,
        String appVersion, String os, boolean supportsDeadlineUpload) {

    @Override
    public String toString() {
        return "ValidatedExchange[installId=" + installId + ", appVersion=" + appVersion + "]";
    }
}
