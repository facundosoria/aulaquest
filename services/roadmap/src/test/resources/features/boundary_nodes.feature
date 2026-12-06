# language: es
Característica: Inicio y fin de cada unidad
  Como profesor dueño de la cohorte
  Quiero que cada unidad empiece en «Bienvenidos» y termine en «Felicitaciones»
  Para que el alumno vea dónde arranca y dónde termina cada parte del recorrido (HU-64, T-64.1)

  Escenario: Una unidad nueva trae su inicio y su fin
    Cuando el profesor crea la unidad "Fundamentos"
    Entonces la unidad "Fundamentos" empieza en "Bienvenidos" y termina en "Felicitaciones"

  Escenario: Los temas del profesor quedan entre el inicio y el fin
    Dado la unidad "Fundamentos" con el tema "Variables"
    Cuando el profesor agrega el tema "Bucles" al principio de "Fundamentos"
    Entonces la unidad "Fundamentos" se ve en este orden:
      | Bienvenidos    |
      | Bucles         |
      | Variables      |
      | Felicitaciones |

  Escenario: El profesor borra el inicio y lo restaura
    Dado la unidad "Fundamentos" con el tema "Variables"
    Cuando el profesor intenta borrar el inicio de "Fundamentos"
    Entonces la unidad "Fundamentos" se queda sin inicio
    Cuando el profesor restaura el inicio y el fin de "Fundamentos"
    Entonces la unidad "Fundamentos" empieza en "Bienvenidos" y termina en "Felicitaciones"

  Escenario: El fin no se crea a mano
    Dado la unidad "Fundamentos" con el tema "Variables"
    Cuando el profesor intenta crear otro fin en "Fundamentos"
    Entonces el pedido se rechaza con 400 y el código ROADMAP_NODE_BOUNDARY_RESERVED

  Escenario: El profesor le cambia el nombre al inicio
    Dado la unidad "Fundamentos" con el tema "Variables"
    Cuando el profesor renombra el inicio de "Fundamentos" a "Arranquemos"
    Entonces la unidad "Fundamentos" empieza en "Arranquemos" y termina en "Felicitaciones"

  Escenario: El alumno completa la unidad sin pasar por el inicio ni el fin
    Dado la unidad "Fundamentos" con el tema "Variables"
    Y la unidad "Estructuras" con el tema "Bucles" que pide completar "Fundamentos"
    Y un alumno inscripto en la cohorte de las unidades
    Cuando el alumno lee "Variables"
    Entonces el alumno puede empezar "Bucles"
    Y el alumno no tiene el inicio ni el fin bloqueados
