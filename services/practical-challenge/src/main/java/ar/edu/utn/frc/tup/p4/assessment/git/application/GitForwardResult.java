package ar.edu.utn.frc.tup.p4.assessment.git.application;

import java.io.InputStream;

/**
 * The streaming answer the proxy relays to the client. The body belongs to the
 * upstream connection and the controller closes it after copying.
 *
 * @param status the upstream status
 * @param contentType the content type, may be null
 * @param body the streaming body
 */
public record GitForwardResult(int status, String contentType, InputStream body) {
}
