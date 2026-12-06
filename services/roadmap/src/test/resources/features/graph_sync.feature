# language: es
Característica: La estructura del roadmap se mantiene copiada en Neo4j
  Como equipo de desarrollo
  Quiero que toda edición se guarde en Postgres y se copie sola a Neo4j
  Para consultar el grafo en Neo4j sin perder datos si Neo4j falla (HT-18, T-18.3, DEC-021)

  Escenario: Un tema nuevo aparece en Neo4j con el mismo id
    Dado una unidad "Fundamentos" con el tema "Variables" armada por el profesor
    Cuando se copian los cambios pendientes a Neo4j
    Entonces en Neo4j la unidad "Fundamentos" tiene el tema "Variables" con el mismo id
    Y el roadmap ya no tiene cambios pendientes de copiar

  Escenario: Un requisito llega a Neo4j como regla
    Dado una unidad "Fundamentos" con el tema "Variables" armada por el profesor
    Y el tema "Bucles" en "Fundamentos" que pide "Variables"
    Cuando se copian los cambios pendientes a Neo4j
    Entonces en Neo4j "Bucles" exige "Variables"

  Escenario: Renombrar un tema actualiza la copia sin duplicarlo
    Dado una unidad "Fundamentos" con el tema "Variables" armada por el profesor
    Y los cambios ya copiados a Neo4j
    Cuando el profesor renombra el tema "Variables" a "Variables y tipos"
    Y se copian los cambios pendientes a Neo4j
    Entonces en Neo4j la unidad "Fundamentos" tiene el tema "Variables y tipos" con el mismo id
    Y en Neo4j hay un solo tema con el id de "Variables y tipos"

  Escenario: Borrar un tema lo da de baja en Neo4j sin borrarlo
    Dado una unidad "Fundamentos" con el tema "Variables" armada por el profesor
    Y los cambios ya copiados a Neo4j
    Cuando el profesor borra el tema "Variables"
    Y se copian los cambios pendientes a Neo4j
    Entonces en Neo4j el tema "Variables" queda dado de baja
