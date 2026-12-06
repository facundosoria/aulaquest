package ar.edu.utn.frc.tup.p4.services;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;

import static org.mockito.Mockito.mock;

/**
 * Las lecturas de solo lectura de las pruebas unitarias: corren la lectura en el momento, sin base. Cuenta cuantas
 * transacciones abrio, para comprobar que la consulta al Motor quedo afuera.
 */
public final class InlineReadOnlyTransactions extends ReadOnlyTransactions {

    /** Cantidad de lecturas corridas. */
    private int executed;

    /** Si hay una lectura en curso, como si la transaccion estuviera abierta. */
    private boolean active;

    /** Crea el doble de prueba. */
    public InlineReadOnlyTransactions() {
        super(mock(PlatformTransactionManager.class));
    }

    @Override
    public <T> T execute(final TransactionCallback<T> read) {
        executed++;
        active = true;
        try {
            return read.doInTransaction(mock(TransactionStatus.class));
        } finally {
            active = false;
        }
    }

    /**
     * Si en este momento corre una lectura: lo usa una prueba para ver que la consulta al Motor queda afuera.
     *
     * @return true dentro de una lectura
     */
    public boolean active() {
        return active;
    }

    /**
     * Cuantas lecturas corrieron.
     *
     * @return la cantidad
     */
    public int executed() {
        return executed;
    }
}
