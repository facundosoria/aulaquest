package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.models.ItemType;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * HU93 (spike) - Importa al banco del profesor las preguntas de un archivo.
 *
 * <p>Cada fila se importa por su cuenta: una fila invalida se informa con su motivo y las demas
 * se importan igual (escenario 2). Cada alta pasa por {@link ItemImportService} (HU84), asi que una
 * pregunta que ya se importo antes no se repite: se informa como existente (escenario 1).</p>
 *
 * <p>El formato lo resuelve un {@link ItemFileReader} por extension; esta interfaz no cambia al sumar uno.</p>
 */
public interface ItemFileImportService {

    /** El campo de los errores que son del archivo entero y no de una fila, y el del multipart. */
    String FILE_FIELD = "file";

    /** El parametro con las filas elegidas en la previsualizacion, y el campo de sus errores. */
    String ROWS_FIELD = "rows";

    /**
     * Importa todas las preguntas de un archivo al banco del profesor.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param fileName el nombre del archivo; su extension elige el formato
     * @param content  el contenido del archivo
     * @param authorId el profesor que importa, de la identidad del gateway
     * @param cohortId HU111: el curso del banco al que se importa, ya validado como del profesor
     * @return lo que paso con cada fila
     * @throws org.springframework.web.server.ResponseStatusException 400 si el archivo entero no
     *                                                                 se puede leer (vacio, formato
     *                                                                 no admitido, demasiado grande,
     *                                                                 encabezado, demasiadas filas)
     */
    default FileImport importFile(UUID organizationId, String fileName, byte[] content, String authorId, UUID cohortId) {
        return importFile(organizationId, fileName, content, authorId, cohortId, null);
    }

    /**
     * Importa solo las preguntas que el profesor eligio en la previsualizacion.
     *
     * <p>El archivo se vuelve a leer y a validar entero: viene otra vez del cliente, y lo que dijo la
     * previsualizacion no se toma como cierto. La fila es la misma que mostro la previsualizacion.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param fileName el nombre del archivo; su extension elige el formato
     * @param content  el contenido del archivo
     * @param authorId el profesor que importa, de la identidad del gateway
     * @param cohortId HU111: el curso del banco al que se importa, ya validado como del profesor
     * @param rows     las filas elegidas, o {@code null} para importar todas
     * @return lo que paso con cada fila elegida
     * @throws org.springframework.web.server.ResponseStatusException 400 si el archivo entero no se puede leer, si
     *                                                                 no se eligio ninguna fila o si alguna no esta
     *                                                                 en el archivo
     */
    FileImport importFile(UUID organizationId, String fileName, byte[] content, String authorId, UUID cohortId,
                          Set<Long> rows);

    /**
     * Lee y valida el archivo como la importacion, sin crear preguntas ni categorias: lo que el profesor ve antes de
     * elegir que preguntas importar.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param fileName el nombre del archivo; su extension elige el formato
     * @param content  el contenido del archivo
     * @param authorId el profesor que importa, de la identidad del gateway
     * @param cohortId HU111: el curso del banco al que se importaria, ya validado como del profesor
     * @return cada pregunta del archivo con su estado
     * @throws org.springframework.web.server.ResponseStatusException 400 si el archivo entero no se puede leer
     */
    List<PreviewRow> preview(UUID organizationId, String fileName, byte[] content, String authorId, UUID cohortId);

    /**
     * Los formatos de archivo que se pueden importar y exportar, con sus extensiones y sus tipos de pregunta. Cada
     * formato importa y exporta los mismos tipos.
     *
     * @return un formato por nombre, en el orden en que se ofrecen
     */
    List<FileFormat> formats();

    /**
     * Un formato de archivo.
     *
     * @param format     el nombre con el que se exporta ({@code csv}, {@code xlsx}, {@code json}, {@code xml},
     *                   {@code gift})
     * @param extensions las extensiones con las que se importa
     * @param types      los tipos de pregunta que importa y exporta
     */
    record FileFormat(String format, List<String> extensions, List<ItemType> types) {
    }

    /**
     * Una pregunta del archivo en la previsualizacion.
     *
     * @param rowNumber         la fila o posicion de la pregunta, la misma que se manda para importarla
     * @param name              el nombre de la pregunta en su formato, o {@code null} en una planilla
     * @param request           la pregunta armada, o {@code null} si no se pudo armar
     * @param categories        donde iria la pregunta: una categoria por formato, varias en el respaldo JSON
     * @param status            si se puede importar, si ya esta en el banco o si tiene problemas
     * @param problems          los problemas, vacio si se puede importar
     * @param warnings          lo que haria fallar la importacion de una pregunta valida: una categoria nueva que ya no
     *                          entra en el curso si se importan todas las validas
     */
    record PreviewRow(long rowNumber, String name, ItemRequestDto request, List<PreviewCategory> categories,
                      PreviewStatus status, List<RowProblem> problems, List<RowProblem> warnings) {
    }

    /**
     * Una categoria de una pregunta en la previsualizacion.
     *
     * @param category          la categoria, o {@code null} si el archivo trae solo la subcategoria
     * @param subcategory       la subcategoria, o {@code null}
     * @param categoryStatus    si la categoria ya esta en el banco del curso o se va a crear, o {@code null} sin categoria
     * @param subcategoryStatus lo mismo para la subcategoria, o {@code null} sin subcategoria
     */
    record PreviewCategory(String category, String subcategory, CategoryStatus categoryStatus,
                           CategoryStatus subcategoryStatus) {
    }

    /** El estado de una pregunta en la previsualizacion. */
    enum PreviewStatus {

        /** Se puede importar. */
        VALID,

        /** Ya esta en el banco, o aparece antes en el mismo archivo: importarla no crea otra (HU84). */
        DUPLICATE,

        /** Tiene problemas y no se importa. */
        INVALID
    }

    /** Si la categoria o subcategoria de una pregunta ya existe en el banco del curso. */
    enum CategoryStatus {

        /** Ya existe: la pregunta va ahi. */
        EXISTING,

        /** No existe: se crea al importar. */
        NEW
    }

    /**
     * El resultado de una importacion.
     *
     * @param processed  cuantas filas se leyeron, sin contar las vacias
     * @param added      las filas que crearon una pregunta
     * @param duplicates las filas cuya pregunta ya estaba en el banco
     * @param problems   los problemas de las filas que no se importaron
     */
    record FileImport(int processed, List<ImportedRow> added, List<ImportedRow> duplicates,
                      List<RowProblem> problems) {

        /**
         * Cuantas filas se rechazaron: una fila puede tener mas de un problema.
         *
         * @return las filas distintas con algun problema
         */
        public long rejected() {
            return problems.stream().mapToLong(RowProblem::rowNumber).distinct().count();
        }
    }

    /**
     * Una fila que termino en una pregunta del banco.
     *
     * @param rowNumber el numero de fila en el archivo, contando el encabezado como 1
     * @param itemId    la pregunta creada, o la que ya estaba
     */
    record ImportedRow(long rowNumber, Long itemId) {
    }

    /**
     * Un problema de una fila.
     *
     * @param rowNumber el numero de fila en el archivo, contando el encabezado como 1, o la posicion de la pregunta
     * @param field     la columna con el problema, como la nombra el encabezado, o el campo del alta
     * @param rule      el codigo punteado de la regla ({@code item.payload.multiple_choice.options_min_size})
     * @param name      HU109: el nombre de la pregunta en su formato (el de Moodle), o {@code null} en una planilla
     */
    record RowProblem(long rowNumber, String field, String rule, String name) {

        /**
         * Un problema de una fila de planilla, sin nombre.
         *
         * @param number el numero de fila
         * @param column la columna
         * @param code   el codigo punteado de la regla
         */
        public RowProblem(final long number, final String column, final String code) {
            this(number, column, code, null);
        }
    }
}
