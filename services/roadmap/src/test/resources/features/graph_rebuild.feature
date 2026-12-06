# language: es
Característica: Neo4j se rearma desde Postgres
  Como equipo de desarrollo
  Quiero reconstruir Neo4j desde Postgres y comparar las dos bases
  Para cargarlo por primera vez, rearmarlo si se pierde y encontrar lo desfasado (HT-18, T-18.2, DEC-021)

  Antecedentes:
    Dado una unidad "Fundamentos" con el tema "Variables" armada por el profesor
    Y el tema "Bucles" en "Fundamentos" que pide "Variables"
    Y los cambios ya copiados a Neo4j

  Escenario: Un Neo4j vacío se rearma con los mismos ids
    Dado Neo4j quedó vacío
    Cuando el ADMIN reconstruye Neo4j desde Postgres
    Entonces en Neo4j la unidad "Fundamentos" tiene el tema "Variables" con el mismo id
    Y en Neo4j "Bucles" exige "Variables"
    Y el reporte no muestra diferencias para el roadmap

  Escenario: Reconstruir dos veces no duplica nada
    Cuando el ADMIN reconstruye Neo4j desde Postgres
    Y el ADMIN reconstruye Neo4j desde Postgres
    Entonces en Neo4j el roadmap tiene 2 temas
    Y el reporte no muestra diferencias para el roadmap

  Escenario: La reconciliación encuentra un tema que falta en Neo4j
    Dado alguien borra a mano el tema "Bucles" de Neo4j
    Cuando el ADMIN reconcilia Neo4j con Postgres
    Entonces el reporte dice que en Neo4j falta el tema "Bucles"
    Y el roadmap queda marcado para copiarse otra vez

  Escenario: La copia siguiente arregla lo que encontró la reconciliación
    Dado alguien borra a mano el tema "Bucles" de Neo4j
    Y el ADMIN reconcilia Neo4j con Postgres
    Cuando se copian los cambios pendientes a Neo4j
    Entonces en Neo4j la unidad "Fundamentos" tiene el tema "Bucles" con el mismo id
    Y el roadmap ya no tiene cambios pendientes de copiar
