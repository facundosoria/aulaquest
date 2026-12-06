# language: es
Característica: Alta de un nodo no disponible
  Como profesor que agrega a su curso un desafío que todavía está en borrador
  Quiero crear su nodo ya no disponible, en el mismo pedido que lo crea
  Para que ningún alumno pueda iniciarlo antes de que el desafío esté listo

  Antecedentes:
    Dado un profesor dueño de la cohorte
    Y una unidad del roadmap para agregar desafíos

  Escenario: Sin pedirlo, el nodo nace disponible
    Cuando agrego a la unidad el nodo "Variables" sin indicar su disponibilidad
    Entonces el alta responde 201
    Y el nodo "Variables" figura disponible en el roadmap

  Escenario: El nodo de un desafío en borrador nace no disponible
    Cuando agrego a la unidad el nodo "Bucles" pidiendo que nazca no disponible
    Entonces el alta responde 201
    Y el nodo "Bucles" figura no disponible en el roadmap

  Escenario: Nace no disponible y con sus prerrequisitos en el mismo pedido
    Dado la unidad ya tiene el nodo "Variables"
    Cuando agrego a la unidad el nodo "Funciones" que requiere "Variables", pidiendo que nazca no disponible
    Entonces el alta responde 201
    Y el nodo "Funciones" figura no disponible en el roadmap
    Y el nodo "Funciones" exige completar "Variables"

  Escenario: Editar el nodo no lo vuelve disponible
    Dado la unidad tiene el nodo no disponible "Arreglos"
    Cuando cambio el nombre del nodo "Arreglos" a "Arreglos y listas"
    Entonces el nodo "Arreglos y listas" figura no disponible en el roadmap

  Escenario: La edición ignora la disponibilidad del cuerpo
    Dado la unidad ya tiene el nodo "Matrices"
    Cuando edito el nodo "Matrices" mandando que no esté disponible
    Entonces el nodo "Matrices" figura disponible en el roadmap

  Escenario: El profesor lo habilita cuando el desafío está listo
    Dado la unidad tiene el nodo no disponible "Arreglos"
    Cuando habilito el nodo "Arreglos"
    Entonces el nodo "Arreglos" figura disponible en el roadmap

  Escenario: Una disponibilidad que no es verdadera ni falsa se rechaza
    Cuando agrego a la unidad el nodo "Errores" con la disponibilidad "quizas"
    Entonces el alta responde 400
    Y la unidad no tiene el nodo "Errores"
