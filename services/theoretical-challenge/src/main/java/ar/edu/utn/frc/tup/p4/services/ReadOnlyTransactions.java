package ar.edu.utn.frc.tup.p4.services;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * HU74 - Lecturas cortas de solo lectura, para partir una consulta en tramos alrededor de una llamada a otro servicio.
 *
 * <p>La revision y el resultado del alumno le preguntan al Motor si la correccion ya es visible. Esa llamada no corre
 * dentro de una transaccion: si el Motor tarda, retendria una conexion de la base durante toda la espera. Quien la
 * usa lee lo que necesita, suelta la conexion, consulta al Motor y vuelve a leer.</p>
 */
@Component
public class ReadOnlyTransactions {

    /** Transaccion de solo lectura con lectura repetible, como la de {@code result}. */
    private final TransactionTemplate template;

    /**
     * Crea el componente.
     *
     * @param manager el administrador de transacciones de la aplicacion
     */
    public ReadOnlyTransactions(final PlatformTransactionManager manager) {
        this.template = new TransactionTemplate(manager);
        this.template.setReadOnly(true);
        this.template.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /**
     * Corre una lectura en su propia transaccion de solo lectura.
     *
     * @param read la lectura
     * @param <T>  lo que devuelve
     * @return lo que devolvio la lectura
     */
    public <T> T execute(final TransactionCallback<T> read) {
        return template.execute(read);
    }
}
