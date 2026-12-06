# language: es
Característica: Relaciones con tipo guardadas en el roadmap
  Como profesor dueño de la cohorte
  Quiero relacionar temas y unidades con los tipos del catálogo y elegir cuáles se muestran
  Para que el mapa muestre cómo se conectan los temas, no solo qué bloquea a qué (HU-65, T-65.5)

  Esquema del escenario: Una relación informativa entre temas no bloquea al alumno
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Y un alumno inscripto en el curso de los temas
    Cuando el profesor relaciona "Variables" con "Bucles" como <tipo>
    Entonces la relación queda guardada como <tipo> sin afectar el desbloqueo
    Y el alumno puede empezar "Bucles" sin haber completado "Variables"

    Ejemplos:
      | tipo       |
      | recommends |
      | belongs_to |
      | related_to |
      | part_of    |

  # El alumno se inscribe después de la regla: a quien ya tenía el tema habilitado, una regla
  # nueva no se lo vuelve a bloquear (HU-13 CA4).
  Escenario: Un requires deja el tema bloqueado hasta completar el anterior
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Cuando el profesor arma la regla de "Bucles" pidiendo "Variables"
    Y un alumno inscripto en el curso de los temas
    Entonces las relaciones del roadmap muestran "Variables" requires "Bucles"
    Y el alumno ve "Bucles" bloqueado

  Escenario: Un requires no se crea como relación suelta
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Cuando el profesor relaciona "Variables" con "Bucles" como requires
    Entonces la relación se rechaza con el código ROADMAP_RELATION_REQUIRES_USES_RULES
    Y el roadmap no tiene relaciones

  Escenario: Dos unidades se relacionan entre sí
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Y una segunda unidad "Estructuras" en el roadmap
    Cuando el profesor relaciona la primera unidad con "Estructuras" como part_of
    Entonces la relación queda guardada como part_of entre unidades

  Escenario: Un tipo de relación fuera del catálogo se rechaza
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Cuando el profesor relaciona "Variables" con "Bucles" como causes
    Entonces la relación se rechaza con el código ROADMAP_RELATION_TYPE_UNKNOWN

  Escenario: Ocultar un tipo lo guarda en el roadmap y se puede volver a mostrar
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Cuando el profesor oculta el tipo belongs_to
    Entonces los tipos ocultos del roadmap son belongs_to
    Cuando el profesor vuelve a mostrar todos los tipos
    Entonces el roadmap no tiene tipos ocultos

  Escenario: Borrar una relación la saca del roadmap
    Dado un profesor dueño de la cohorte
    Y los temas "Variables" y "Bucles" en una unidad del roadmap
    Y el profesor relacionó "Variables" con "Bucles" como related_to
    Cuando el profesor borra esa relación
    Entonces el roadmap no tiene relaciones
