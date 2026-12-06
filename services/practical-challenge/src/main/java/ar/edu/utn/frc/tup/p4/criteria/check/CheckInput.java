package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.Map;

/**
 * What a criterion receives to evaluate one solution.
 *
 * @param language language of the solution
 * @param files every file of the solution, as delivered
 * @param params the parameters of the criterion, already validated and with the defaults filled in
 */
@SuppressWarnings("PMD.CommentSize")
public record CheckInput(ProgrammingLanguage language, List<SourceFile> files, Map<String, Object> params) {

    /**
     * Integer parameter.
     * @param id the id of the parameter
     * @return its value
     */
    public int integer(String id) {
        return ((Number) params.get(id)).intValue();
    }

    /**
     * Boolean parameter.
     * @param id the id of the parameter
     * @return its value
     */
    public boolean bool(String id) {
        return Boolean.TRUE.equals(params.get(id));
    }

    /**
     * Text parameter.
     * @param id the id of the parameter
     * @return its value
     */
    public String text(String id) {
        return String.valueOf(params.get(id));
    }

    /**
     * List-of-texts parameter.
     * @param id the id of the parameter
     * @return its items
     */
    @SuppressWarnings("unchecked")
    public List<String> list(String id) {
        return (List<String>) params.get(id);
    }
}
