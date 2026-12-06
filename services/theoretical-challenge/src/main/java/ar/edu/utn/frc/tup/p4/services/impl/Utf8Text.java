package ar.edu.utn.frc.tup.p4.services.impl;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * HU93, HU109 - El texto de un archivo que tiene que estar en UTF-8, con o sin el BOM que agrega Excel o el Bloc de
 * notas. Lo usan el CSV y el GIFT.
 *
 * <p>El decodificador es estricto: leido como UTF-8 sin avisar, un archivo en Windows-1252 dejaba un caracter de
 * reemplazo donde iba cada tilde, y el origin se calculaba del texto roto. Tampoco se prueba otra codificacion a
 * ciegas: si el archivo vino de otra herramienta con otra codificacion de 8 bits, las tildes volverian a romperse en
 * silencio.</p>
 */
final class Utf8Text {

    /** El BOM de UTF-8, ya decodificado. */
    private static final char BOM = '﻿';

    private Utf8Text() {
    }

    /**
     * El texto del archivo, sin el BOM.
     *
     * @param content el contenido del archivo
     * @return el texto decodificado
     * @throws org.springframework.web.server.ResponseStatusException 400 {@code item_import.file.encoding} si no
     *                                                                 es UTF-8 valido
     */
    static String decode(final byte[] content) {
        try {
            final String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
            return !text.isEmpty() && text.charAt(0) == BOM ? text.substring(1) : text;
        } catch (CharacterCodingException notUtf8) {
            throw FileRejections.of(FileRejections.ENCODING, notUtf8);
        }
    }
}
