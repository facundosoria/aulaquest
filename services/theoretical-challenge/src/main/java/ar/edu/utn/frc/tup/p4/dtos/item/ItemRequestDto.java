package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.validation.ItemPayloadConsistent;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * DTO para la creacion y edicion de una pregunta en el banco (HU10, HU12, HU59).
 *
 * <p>CI-67 (HU48): no tiene ni va a tener un campo que declare si la edicion es una errata o un
 * recalculo. Lo decide el servicio comparando versiones; si el cliente manda algo asi
 * ({@code edit_classification}, {@code errata}...), {@code ignoreUnknown} lo descarta sin leerlo.
 * Si el front pudiera declararlo, un bug dejaria notas injustas sin recalcular (CI-17).</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ItemPayloadConsistent
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemRequestDto {

    /** Largo maximo del motivo de la edicion (HU48). */
    public static final int MAX_REASON_LENGTH = 500;

    /**
     * Enunciado o texto de la consigna de la pregunta.
     */
    @Schema(description = "Enunciado: maximo ${app.items.max-statement-chars} caracteres (app.items.max-statement-chars)")
    @NotBlank(message = "item.statement.required")
    private String statement;

    /**
     * Uno de los tipos del banco (HU12, HU37, HU13). RANDOM_MATCHING nunca se
     * crea por este endpoint: lo arma el servicio de generacion (HU37). Los tipos
     * diferidos (CONVERSATION, STRUCTURED_DEBATE) se rechazan con 422 (HU13).
     */
    @Schema(description = "Tipo de pregunta. OPEN_ANSWER la corrige un profesor y hace DEFERRED la composicion "
            + "que la incluya (HU13). CONVERSATION y STRUCTURED_DEBATE son tipos diferidos: se rechazan con 422 y "
            + "message \"type: item.type.deferred\".")
    @NotNull(message = "item.type.required")
    private ItemType type;

    /**
     * Lo que ve el alumno: la forma depende del {@link #type} (HU12, HU37).
     */
    @Schema(implementation = Object.class, description = "Lo que ve el alumno; su forma depende de type. "
            + "Maximo total de payload y criterion serializados: "
            + "${app.items.max-json-chars} caracteres (app.items.max-json-chars). "
            + "MULTIPLE_CHOICE: { \"options\": [\"a\",\"b\",...] } (al menos 2). "
            + "TRUE_FALSE: {} (sin campos propios). "
            + "MATCHING: { \"left\": [\"A\",...], \"right\": [\"1\",...] }. "
            + "ORDERING: { \"items\": [\"x\",\"y\",...] } (al menos 2). "
            + "SHORT_ANSWER: {} (sin campos propios, o con metadata opcional de El Rosco HU75: { \"letter\": \"A\", "
            + "\"mode\": \"STARTS_WITH\" | \"CONTAINS\" }). "
            + "NUMERIC: {} (sin campos propios). "
            + "MISSING_WORD: { \"text\": \"...___...\", \"gaps\": [{ \"options\": [\"a\",\"b\"] }, ...] } "
            + "(un marcador ___ por hueco). "
            + "RANDOM_MATCHING: no se crea por este endpoint (HU37). "
            + "DRAG_AND_DROP_MARKERS: { \"markers\": [\"a\",\"b\"], \"zones\": [{ \"id\": \"z1\", \"shape\": \"point\", "
            + "\"x\": 10, \"y\": 20 }, ...] } (zonas siempre puntuales). "
            + "DRAG_AND_DROP_IMAGE: igual que marcadores, mas \"image_url\" (URL externa, nunca se resuelve ni se descarga) "
            + "y zonas que tambien pueden ser \"shape\": \"polygon\" con \"points\": [{\"x\",\"y\"}, ...]. "
            + "MISSING_WORD admite \"interaction\": \"drag\" para arrastrar palabras (HU39), sin cambiar su correccion. "
            + "OPEN_ANSWER: { \"instructions\": \"...\" } (la consigna, opcional; si falta o esta en blanco, se usa el enunciado; HU13). "
            + "CLOZE (HU40): { \"text\": \"...___...___...\", \"blanks\": [{ \"payload\": <payload del subtipo del hueco> }, ...] }, "
            + "un elemento por hueco y en su orden. Ejemplo con huecos mixtos: { \"text\": \"Java corre sobre la ___ y escribe su "
            + "nombre: ___\", \"blanks\": [{ \"payload\": { \"options\": [\"JVM\",\"CLR\",\"V8\"] } }, { \"payload\": {} }] }. "
            + "Cada hueco reutiliza el payload de su subtipo ya descripto arriba; un hueco no puede ser CLOZE ni OPEN_ANSWER. "
            + "HU48: MULTIPLE_CHOICE, MATCHING y ORDERING aceptan un id estable por opcion en un arreglo paralelo "
            + "(option_ids; left_ids y right_ids; item_ids), en el mismo orden, sin repetir. El id es la identidad de "
            + "la opcion: cambiar su texto es una errata, cambiar si es correcta recalcula, y cambiar las dos cosas se "
            + "rechaza con 409. Si no vienen, el servicio los asigna y los devuelve.",
            example = "{\"options\":[\"Paris\",\"Londres\",\"Roma\"]}")
    @NotNull(message = "item.payload.required")
    private JsonNode payload;

    /**
     * La clave de correccion: la forma depende del {@link #type} (HU12, HU37).
     */
    @Schema(implementation = Object.class, requiredMode = Schema.RequiredMode.NOT_REQUIRED,
            description = "La clave de correccion; su forma depende de type. Obligatoria salvo en OPEN_ANSWER. "
            + "MULTIPLE_CHOICE: { \"correct_index\": 0 }. "
            + "TRUE_FALSE: { \"correct_value\": true }. "
            + "MATCHING: { \"pairs\": [{ \"left\": \"A\", \"right\": \"1\" }, ...] }. "
            + "ORDERING: { \"order\": [\"x\",\"y\",...] }. "
            + "SHORT_ANSWER: { \"answers\": [\"Madrid\", ...] } (al menos 1; opcionalmente \"fuzzy_tolerance\": true, HU75). "
            + "NUMERIC: { \"expected_value\": 10, \"tolerance\": 0.5 }. "
            + "MISSING_WORD: { \"gaps\": [{ \"correct_index\": 0 }, ...] }, mismo orden que payload.gaps. "
            + "RANDOM_MATCHING: no se crea por este endpoint (HU37). "
            + "DRAG_AND_DROP_MARKERS y DRAG_AND_DROP_IMAGE: { \"matches\": [{ \"marker_index\": 0, \"zone_id\": \"z1\", "
            + "\"shape\": \"point\", \"x\": 10, \"y\": 20, \"tolerance\": 5 }, ...] }, misma geometria que la zona que referencia "
            + "(el corrector no recibe el payload). "
            + "OPEN_ANSWER: { \"rubric\": \"...\" } o ausente: la rubrica es opcional y nunca llega al alumno (HU13). "
            + "Opcionalmente, para el corrector con IA del Tema 07 (D19): \"grading_instructions\" (rubrica o "
            + "instruccion del docente, hasta 4000 caracteres) y \"rubric_ref\": { \"id\": \"...\" (texto de 1 a 100 "
            + "caracteres), \"version\": entero >= 1 } (de que rubrica predefinida salio el texto; si viene, completo). "
            + "D24: \"criteria\": hasta 10 [{ \"key\": minusculas, digitos y _ (1 a 40, unica), \"name\": 1 a 100 "
            + "caracteres, \"description\": 1 a 1000 caracteres, \"weight\": mayor que 0 y hasta 100, con decimales }] "
            + "(ausente, null o vacia: sin criterios), con pesos que suman 100 con una tolerancia de 0,05 (tres 33,33 "
            + "suman 99,99 y se aceptan) y nombres, descripciones y "
            + "grading_instructions que juntos no pasan "
            + "de 4000 caracteres; con criterios, grading_instructions es la instruccion general. \"saved_rubric_ref\": "
            + "{ \"id\": uuid, \"version\": entero >= 1 } (de que rubrica guardada se copiaron). "
            + "Ninguna llega al alumno. "
            + "CLOZE (HU40): { \"total_points\": 100, \"blanks\": [{ \"type\": <subtipo>, \"points\": <peso>, "
            + "\"criterion\": <criterion del subtipo> }, ...] }, mismo orden que payload.blanks; los points son positivos y "
            + "suman total_points con una tolerancia de 0,05 (tres 33,33 suman 99,99 y se aceptan). "
            + "Ejemplo con huecos mixtos: { \"total_points\": 100, \"blanks\": [{ \"type\": "
            + "\"MULTIPLE_CHOICE\", \"points\": 60, \"criterion\": { \"correct_index\": 0 } }, { \"type\": \"SHORT_ANSWER\", "
            + "\"points\": 40, \"criterion\": { \"answers\": [\"Madrid\"] } }] }. Cada hueco reutiliza el criterion de su "
            + "subtipo (HU12, HU37). La respuesta del alumno tiene la forma { \"blanks\": [{ \"index\": 0, \"response\": "
            + "<respuesta del subtipo> }, ...] } y cada hueco se corrige con el corrector de su subtipo, ponderado por points. "
            + "Las claves se guardan y devuelven en snake_case; camelCase se normaliza al ingresar.",
            example = "{\"correct_index\":0}")
    // Sin @NotNull: lo exige ItemPayloadConsistentValidator segun el tipo, porque
    // la respuesta abierta lo acepta ausente (HU13, CA3).
    private JsonNode criterion;

    /**
     * HU48: por que se edita la pregunta. Viaja con el pedido de recalculo (HU53).
     *
     * <p>Opcional: HU51 lo pide en el modal de confirmacion pero no lo exige, porque la HU solo
     * hace obligatoria la confirmacion ({@link #recalculationConfirmed}).</p>
     */
    @Schema(description = "HU48: motivo de la edicion, opcional. El modal de confirmacion de HU51 lo ofrece. "
            + "La clasificacion errata/recalculo no se declara: la calcula el servicio.",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED, maxLength = MAX_REASON_LENGTH)
    @Size(max = MAX_REASON_LENGTH, message = "item.reason.too_long")
    private String reason;

    /**
     * HU51 (CI-66): el profesor vio el impacto y confirma que la edicion recalcule.
     *
     * <p>Solo autoriza: no clasifica (CI-17). Si la edicion es un recalculo y no viene en
     * {@code true}, el {@code PUT} responde 428. En una errata, en el alta y en la vista del impacto
     * se ignora.</p>
     */
    @JsonProperty("recalculation_confirmed")
    @Schema(description = "HU51: true si el profesor confirmo el impacto. Obligatorio en true para guardar una edicion "
            + "que recalcula (si no, 428 \"recalculation_confirmed: item.edit.recalculation_confirmation_required\"). "
            + "Se ignora en una errata y en POST /items.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private Boolean recalculationConfirmed;

    /**
     * HU123: si se pide la sugerencia de correccion con IA de las respuestas a esta pregunta abierta.
     *
     * <p>Opcional y {@code Boolean}, no {@code boolean}: ausente en el alta es {@code true} si viene del
     * generador ({@code origin} sin {@code source}; antes de HU123 todas sus abiertas tenian sugerencia) y
     * {@code false} si es de un archivo o escrita a mano, y ausente en la edicion conserva el valor de la version
     * anterior, para que un cliente que no conoce el campo no apague la marca sin querer. En los tipos que no son
     * {@code OPEN_ANSWER} se ignora y se guarda {@code false}. No es parte de la clave: cambiarlo no recalcula ninguna
     * nota (HU48).</p>
     */
    @JsonProperty("ai_correction")
    @Schema(description = "HU123: true para que, al cerrar la entrega, se pida la sugerencia de correccion con IA de "
            + "las respuestas a esta pregunta. Solo tiene efecto en OPEN_ANSWER; en los demas tipos se ignora y se "
            + "guarda false. Ausente: en POST /items es true si la pregunta viene del generador (origin) y false si "
            + "es de un archivo o escrita a mano, y en PUT /items/{itemId} se conserva el valor de la version "
            + "anterior. No cambia la clasificacion de la edicion.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private Boolean aiCorrection;

    /**
     * HU84: la pregunta del generador de Tema 07 de la que sale el item, solo en el alta.
     *
     * <p>Con origen, el alta no duplica: si el profesor ya tiene un item vivo con ese origen, se
     * devuelve ese. En la edicion se ignora: el origen de un item no cambia.</p>
     */
    @Schema(description = "HU84: origen del item si se importa del generador de Tema 07. Solo en POST /items: "
            + "si el profesor ya tiene un item no borrado con ese origen, responde 200 con ese item y no crea otro. "
            + "En PUT se ignora.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    @Valid
    private ItemOriginDto origin;

    /**
     * HU110: las categorias del profesor en las que queda la pregunta, solo en el alta.
     *
     * <p>En la edicion se ignoran: cambiar las categorias no crea una version, asi que va por
     * {@code PUT /items/{itemId}/categories}. El DTO es el mismo para el alta y la edicion, asi que la
     * forma del campo se valida en los dos: un elemento nulo da 400 tambien en el PUT, que no lo usa.
     * Es opcional en todos los caminos; ausente o vacio, la pregunta queda sin categoria.</p>
     */
    @Schema(description = "HU110: categorias del profesor para la pregunta nueva, hasta 20; las repetidas se toman "
            + "una vez. Solo en POST /items: en PUT /items/{itemId} se ignora y se usa PUT /items/{itemId}/categories, "
            + "que no crea una version.", requiredMode = Schema.RequiredMode.NOT_REQUIRED, example = "[1, 2]")
    @JsonProperty("category_ids")
    private List<@NotNull(message = "item.category_ids.required") Long> categoryIds;

    /**
     * Pregunta unica: {@code false} crea la pregunta sin listarla en el banco. Solo la creacion lo lee.
     */
    @JsonProperty("in_bank")
    @Schema(description = "false crea una pregunta unica, que no se lista en el banco y solo sirve en el cuestionario "
            + "que se compone con ella. Ausente o true: es una pregunta del banco. Solo en POST /items: en "
            + "PUT /items/{itemId} se ignora.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private Boolean inBank;
}
