# language: es
Característica: La estructura del roadmap se lee desde Neo4j
  Como equipo de desarrollo
  Quiero que el editor y las relaciones se lean de Neo4j cuando la copia está al día
  Para sacar las lecturas de Postgres sin mostrar nunca un dato viejo (HT-18, T-18.6, DEC-021)

  Escenario: El profesor ve el roadmap copiado en Neo4j
    Dado una unidad "Fundamentos" con los temas "Variables" y "Bucles" armada por el profesor
    Y los cambios ya copiados a Neo4j
    Cuando alguien borra a mano el tema "Bucles" sólo en Neo4j
    Y el profesor pide el roadmap
    Entonces ve la unidad "Fundamentos" con el tema "Variables"
    Y no ve el tema "Bucles"

  Escenario: Una edición se ve enseguida aunque la copia no haya terminado
    Dado una unidad "Fundamentos" con los temas "Variables" y "Bucles" armada por el profesor
    Y los cambios ya copiados a Neo4j
    Cuando el profesor deja sin publicar el tema "Bucles"
    Y el profesor pide el roadmap antes de que se copie el cambio
    Entonces ve el tema "Bucles" sin publicar
    Y en Neo4j el tema "Bucles" sigue publicado

  Escenario: Si Neo4j no tiene el roadmap se lee de Postgres
    Dado una unidad "Fundamentos" con los temas "Variables" y "Bucles" armada por el profesor
    Y los cambios ya copiados a Neo4j
    Cuando Neo4j queda vacío
    Y el profesor pide el roadmap
    Entonces ve la unidad "Fundamentos" con el tema "Variables"
    Y ve la unidad "Fundamentos" con el tema "Bucles"

  Escenario: Las relaciones se leen de Neo4j
    Dado una unidad "Fundamentos" con los temas "Variables" y "Bucles" armada por el profesor
    Y el tema "Variables" está relacionado con "Bucles"
    Y los cambios ya copiados a Neo4j
    Cuando alguien borra a mano en Neo4j la relación entre los temas
    Y el profesor pide las relaciones del roadmap
    Entonces no ve ninguna relación informativa
