package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import org.springframework.core.io.Resource;

/**
 * Encapsulates the blob resource and its verified length.
 *
 * @param resource Spring resource providing stream access to the blob
 * @param contentLength size of the blob in bytes
 */
public record StackLayerBlob(Resource resource, long contentLength) {
}
