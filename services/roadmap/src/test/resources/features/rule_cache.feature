# language: es
Característica: La caché de reglas del gate respeta cada edición
  Como profesor
  Quiero que una regla que edito rija en la siguiente consulta
  Para que el gate nunca evalúe con una regla vieja (HT-18, T-18.4)

  Antecedentes:
    Dado la unidad "Fundamentos" con los temas "Variables" y "Bucles", sin requisitos
    Y un alumno inscripto que ya consultó su avance

  Escenario: Un prerrequisito nuevo rige para la siguiente consulta
    Cuando el profesor hace que "Bucles" pida completar "Variables"
    Y se inscribe otro alumno
    Entonces el otro alumno ve "Bucles" bloqueado por "prerequisite_pending"

  Escenario: Quitar el prerrequisito también rige enseguida
    Dado el profesor hizo que "Bucles" pida completar "Variables"
    Y se inscribe otro alumno
    Y el otro alumno ve "Bucles" bloqueado por "prerequisite_pending"
    Cuando el profesor deja a "Bucles" sin requisitos
    Entonces el otro alumno ve "Bucles" habilitado

  Escenario: Dar de baja la unidad exigida libera a la que la pedía
    Dado la unidad "Datos" con el tema "Arreglos", que pide completar "Fundamentos"
    Y se inscribe otro alumno
    Y el otro alumno ve "Arreglos" bloqueado por "unit_prerequisite_pending"
    Cuando el profesor da de baja la unidad "Fundamentos"
    Entonces el otro alumno ve "Arreglos" habilitado

  Escenario: El alumno que ya lo alcanzaba queda sujeto a la regla nueva
    Cuando el profesor hace que "Bucles" pida completar "Variables"
    Entonces el primer alumno ve "Bucles" bloqueado por "prerequisite_pending"
