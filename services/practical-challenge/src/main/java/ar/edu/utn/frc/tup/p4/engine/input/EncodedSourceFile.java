package ar.edu.utn.frc.tup.p4.engine.input;

import lombok.Value;

/**
 * One source file with its content encoded in base64, the way it travels
 * to a sandbox that is reached through a message rather than a call.
 */
@Value
public class EncodedSourceFile {

    /**
     * Path of the file relative to the solution root.
     */
    private final String path;

    /**
     * Content of the file, UTF-8 bytes encoded in base64.
     */
    private final String contentBase64;
}
