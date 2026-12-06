# language: es
Característica: El roadmap avisa si tiene nodos sin camino o no tiene recuperación
  Como profesor dueño de la cohorte
  Quiero que el roadmap avise qué le falta antes de guardarlo
  Para que el alumno pueda completar todo lo que se le pide (HU-64, T-64.2)
  y recuperar una vida cuando se quede sin ninguna (v1.13)
  El inicio y el fin de una unidad son opcionales: el profesor puede borrarlos

  Escenario: Un roadmap armado con el editor no tiene problemas
    Dado la unidad "Fundamentos" con el tema "Variables"
    Y el tema "Bucles" en "Fundamentos" que pide "Variables"
    Y un nodo de recuperación en "Fundamentos"
    Cuando el profesor valida el roadmap
    Entonces la validación no encuentra problemas

  Escenario: Una unidad sin fin no es un problema
    Dado la unidad "Fundamentos" con el tema "Variables"
    Y un nodo de recuperación en "Fundamentos"
    Y el fin de "Fundamentos" se dio de baja por fuera del editor
    Cuando el profesor valida el roadmap
    Entonces la validación no encuentra problemas

  Escenario: Un roadmap sin nodo de recuperación se informa
    Dado la unidad "Fundamentos" con el tema "Variables"
    Cuando el profesor valida el roadmap
    Entonces la validación marca que falta un nodo de recuperación

  Escenario: Un nodo sin camino desde el inicio se informa por nombre
    Dado la unidad "Fundamentos" con el tema "Variables"
    Y un nodo de recuperación en "Fundamentos"
    Y el tema "Bucles" en "Fundamentos" que pide "Variables"
    Y el tema "Variables" se dio de baja por fuera del editor
    Cuando el profesor valida el roadmap
    Entonces la validación nombra el tema "Bucles" sin camino desde el inicio

  Escenario: Dar de baja un tema que otro exige lo saca de su regla
    Dado la unidad "Fundamentos" con el tema "Variables"
    Y un nodo de recuperación en "Fundamentos"
    Y el tema "Bucles" en "Fundamentos" que pide "Variables"
    Cuando el profesor intenta borrar el tema "Variables"
    Entonces la baja del tema "Variables" se acepta
    Y el tema "Bucles" ya no pide "Variables"
    Y la validación no encuentra problemas

  Escenario: Una unidad de antes del inicio y el fin se completa y pasa la validación
    Dado la unidad "Fundamentos" con el tema "Variables"
    Y un nodo de recuperación en "Fundamentos"
    Y la unidad vieja "Estructuras" con el tema "Arreglos", sin inicio ni fin
    Cuando el ADMIN completa el inicio y el fin de las unidades
    Entonces la unidad "Estructuras" empieza en "Bienvenidos" y termina en "Felicitaciones"
    Y la validación no encuentra problemas
