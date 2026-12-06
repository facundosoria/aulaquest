package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * HU93 (spike) - Lee las preguntas de un formato de archivo (patron Strategy).
 *
 * <p>Cada formato tiene su lector y la importacion no sabe de que formato vino el archivo: recibe
 * pedidos de alta ya armados y los pasa por las reglas del alta manual y por el alta sin duplicados de
 * HU84. Sumar un formato es agregar un {@code @Component} que implemente esta interfaz: Spring lo
 * inyecta en {@link ItemFileImportService} junto a los demas y su extension pasa a ser admitida, sin
 * tocar el servicio ni el controller.</p>
 *
 * <p>La interfaz no supone columnas: un formato de planilla (CSV, XLSX, ODS) extiende
 * {@code TabularItemFileReader}, y uno de texto con su propia sintaxis (GIFT o Aiken de Moodle) arma
 * cada pedido a su manera.</p>
 */
public interface ItemFileReader {

    /**
     * Las extensiones que lee este formato.
     *
     * @return las extensiones en minuscula y sin punto ({@code csv})
     */
    Set<String> extensions();

    /**
     * Lee el archivo entero y arma una entrada por pregunta, en el orden en que aparecen.
     *
     * <p>Una pregunta que no se puede armar vuelve como entrada con sus problemas: la importacion es
     * parcial. Lo que impide leer el archivo entero (mal formado, sin el encabezado esperado) se rechaza
     * con una excepcion, antes de importar nada.</p>
     *
     * <p>HU108: cada pedido armado lleva su {@code origin}, derivado del contenido de la pregunta: es lo que
     * evita importarla dos veces (HU84) y lo que agrupa en lotes a las nuevas. {@code ItemRowMapper.requestOf}
     * lo pone siempre, asi que un lector que arma el pedido con el no tiene que hacer nada mas.</p>
     *
     * @param content el contenido del archivo
     * @return las entradas del archivo, sin las filas vacias
     * @throws org.springframework.web.server.ResponseStatusException 400 si el archivo entero no se puede leer
     */
    List<FileEntry> read(byte[] content);

    /**
     * El nombre con el que el profesor reconoce un campo del alta en su archivo, para los errores.
     *
     * <p>Por defecto es el mismo campo del alta ({@code criterion.correct_index}); un formato de planilla
     * lo cambia por la columna ({@code correct_option}).</p>
     *
     * @param requestField el campo como lo nombra el validador del alta
     * @return el nombre que se informa en el error
     */
    default String fieldName(final String requestField) {
        return requestField;
    }

    /**
     * Una pregunta leida del archivo: el pedido de alta, o los problemas que impidieron armarlo.
     *
     * @param rowNumber donde la encuentra el profesor: la fila de la planilla o la posicion de la pregunta
     * @param request   el pedido de alta, o {@code null} si no se pudo armar
     * @param problems  los problemas, vacio si se pudo armar
     * @param name      HU109: el nombre de la pregunta en su formato (el de Moodle), o {@code null} en una planilla
     * @param categories donde va la pregunta en el banco: ninguna, una (planilla, Moodle) o varias (el respaldo JSON)
     */
    record FileEntry(long rowNumber, ItemRequestDto request, List<RowProblem> problems, String name,
                     List<CategoryPath> categories) {

        /**
         * Una entrada sin categoria.
         *
         * @param number      donde la encuentra el profesor
         * @param itemRequest el pedido de alta, o {@code null}
         * @param rowProblems los problemas, vacio si se pudo armar
         * @param questionName el nombre de la pregunta en su formato, o {@code null}
         */
        public FileEntry(final long number, final ItemRequestDto itemRequest, final List<RowProblem> rowProblems,
                         final String questionName) {
            this(number, itemRequest, rowProblems, questionName, List.of());
        }

        /**
         * Una entrada sin nombre, como las de una planilla.
         *
         * @param number      donde la encuentra el profesor
         * @param itemRequest el pedido de alta, o {@code null}
         * @param rowProblems los problemas, vacio si se pudo armar
         */
        public FileEntry(final long number, final ItemRequestDto itemRequest, final List<RowProblem> rowProblems) {
            this(number, itemRequest, rowProblems, null);
        }

        /**
         * Una pregunta armada, lista para validar.
         *
         * @param rowNumber donde la encuentra el profesor
         * @param request   el pedido de alta
         * @return la entrada sin problemas
         */
        public static FileEntry of(final long rowNumber, final ItemRequestDto request) {
            return new FileEntry(rowNumber, request, List.of());
        }

        /**
         * HU109 - Una pregunta armada y con nombre, lista para validar.
         *
         * @param rowNumber donde la encuentra el profesor
         * @param request   el pedido de alta
         * @param name      el nombre de la pregunta en su formato
         * @return la entrada sin problemas
         */
        public static FileEntry named(final long rowNumber, final ItemRequestDto request, final String name) {
            return new FileEntry(rowNumber, request, List.of(), name);
        }

        /**
         * Una pregunta que no se pudo armar.
         *
         * @param rowNumber donde la encuentra el profesor
         * @param problems  por que no se pudo armar
         * @return la entrada sin pedido
         */
        public static FileEntry rejected(final long rowNumber, final List<RowProblem> problems) {
            return new FileEntry(rowNumber, null, List.copyOf(problems));
        }

        /**
         * Una entrada rechazada con el tipo y el enunciado que trae el archivo, solo para mostrarla: sus problemas la
         * dejan INVALID, asi que ese pedido nunca se valida ni se importa.
         *
         * @param rawType   el tipo como esta en el archivo; uno que no existe queda en {@code null}
         * @param statement el enunciado como esta en el archivo
         * @return la misma entrada si se pudo armar; si no, con un pedido que solo tiene tipo y enunciado
         */
        public FileEntry shownAs(final String rawType, final String statement) {
            if (request != null) {
                return this;
            }
            final ItemType type = Arrays.stream(ItemType.values())
                    .filter(candidate -> candidate.name().equals(rawType))
                    .findFirst()
                    .orElse(null);
            return new FileEntry(rowNumber, ItemRequestDto.builder().type(type).statement(statement).build(),
                    problems, name, categories);
        }

        /**
         * La misma entrada, en la categoria y subcategoria que eligio el profesor en su archivo. Un texto en blanco
         * es "sin categoria": una celda vacia de una planilla no es una categoria sin nombre.
         *
         * @param categoryName    la categoria como esta en el archivo, o {@code null}
         * @param subcategoryName la subcategoria como esta en el archivo, o {@code null}
         * @return la entrada con las dos recortadas, o {@code null} las que estan en blanco
         */
        public FileEntry inCategory(final String categoryName, final String subcategoryName) {
            return inCategories(List.of(CategoryPath.of(categoryName, subcategoryName)));
        }

        /**
         * La misma entrada, en varias categorias: las del respaldo JSON. Las que quedan en blanco se descartan.
         *
         * @param paths las categorias como estan en el archivo
         * @return la entrada con las categorias que tienen algun nombre
         */
        public FileEntry inCategories(final List<CategoryPath> paths) {
            return new FileEntry(rowNumber, request, problems, name, paths.stream()
                    .map(path -> CategoryPath.of(path.category(), path.subcategory()))
                    .filter(path -> path.category() != null || path.subcategory() != null)
                    .toList());
        }

        /**
         * La primera categoria, la unica que muestran y escriben los formatos de una sola categoria por pregunta.
         *
         * @return la categoria, o {@code null} si no tiene
         */
        public String category() {
            return categories.isEmpty() ? null : categories.getFirst().category();
        }

        /**
         * La subcategoria de la primera categoria.
         *
         * @return la subcategoria, o {@code null} si no tiene
         */
        public String subcategory() {
            return categories.isEmpty() ? null : categories.getFirst().subcategory();
        }
    }

    /**
     * Una categoria del banco y, opcional, una subcategoria dentro de ella, recortadas.
     *
     * @param category    la categoria, o {@code null}
     * @param subcategory la subcategoria, o {@code null}
     */
    record CategoryPath(String category, String subcategory) {

        /**
         * Una ruta leida de un archivo. Un texto en blanco es "sin categoria": una celda vacia de una planilla no es
         * una categoria sin nombre.
         *
         * @param categoryName    la categoria como esta en el archivo, o {@code null}
         * @param subcategoryName la subcategoria como esta en el archivo, o {@code null}
         * @return la ruta con los dos nombres recortados, o {@code null} los que estan en blanco
         */
        public static CategoryPath of(final String categoryName, final String subcategoryName) {
            return new CategoryPath(trimmedOrNull(categoryName), trimmedOrNull(subcategoryName));
        }

        private static String trimmedOrNull(final String text) {
            return text == null || text.isBlank() ? null : text.strip();
        }
    }
}
