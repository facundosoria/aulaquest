-- Cola durable de creación de cursos: los índices parciales cubren solo las filas que el
-- worker mira (QUEUED y CREATING), no los imports ya terminados. Mantienen el claim barato
-- cuando la tabla acumula imports históricos y permiten que varias réplicas reclamen sin
-- recorrer filas terminales.
CREATE INDEX IF NOT EXISTS idx_cohort_import_queued_due
    ON cohort_import (next_attempt_at)
    WHERE status = 'QUEUED';

CREATE INDEX IF NOT EXISTS idx_cohort_import_creating_lease
    ON cohort_import (locked_until)
    WHERE status = 'CREATING';
