package ar.edu.utn.frc.tup.p4.services;

import java.util.Set;

/**
 * HU108 - La plantilla descargable de la importacion de preguntas, en CSV, XLSX, JSON, Moodle XML o GIFT (#8206).
 *
 * <p>Tiene las columnas que lee la importacion y un ejemplo de cada tipo admitido. Todos los formatos salen de la
 * misma plantilla, asi que no pueden quedar distintos, y un test importa cada uno en cada build.</p>
 */
public interface ItemImportTemplateService {

    /** El campo de los errores del pedido de plantilla: el formato. */
    String FORMAT_FIELD = "format";

    /**
     * Los formatos en que se ofrece la plantilla, en minuscula: los mismos que lee la importacion.
     *
     * @return {@code csv}, {@code gift}, {@code json}, {@code xlsx} y {@code xml}
     */
    Set<String> formats();

    /**
     * La plantilla en un formato.
     *
     * @param format {@code csv}, {@code xlsx}, {@code json}, {@code xml} o {@code gift}, en minuscula
     * @return el archivo listo para descargar
     * @throws org.springframework.web.server.ResponseStatusException 400 {@code format: item_import.format.unsupported}
     *                                                                 si el formato no se ofrece
     */
    TemplateFile template(String format);

    /**
     * Una plantilla lista para descargar.
     *
     * @param fileName    el nombre con el que se guarda
     * @param contentType el tipo de contenido
     * @param content     los bytes del archivo
     */
    record TemplateFile(String fileName, String contentType, byte[] content) {

        /**
         * Conserva una copia de los bytes, para que el archivo no cambie desde afuera.
         */
        public TemplateFile {
            content = content.clone();
        }

        /**
         * Los bytes del archivo, en una copia.
         *
         * @return el contenido
         */
        @Override
        public byte[] content() {
            return content.clone();
        }
    }
}
