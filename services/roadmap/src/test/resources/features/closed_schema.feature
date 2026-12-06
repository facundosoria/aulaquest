# language: es
Característica: Esquema cerrado de nodos y unidades
  Como equipo de desarrollo
  Quiero que el back rechace los campos libres y los tipos de nodo fuera del catálogo
  Para que la estructura del roadmap sea la misma en Postgres y en Neo4j (HT-18, T-18.7, DEC-018)

  Antecedentes:
    Dado la unidad "Fundamentos" con el tema "Variables" en el editor

  Escenario: El profesor personaliza el nombre y la descripción de un tema
    Cuando el profesor cambia el tema "Variables" a "Variables y tipos" con la descripción "Primer contacto"
    Entonces el editor acepta el cambio
    Y la unidad "Fundamentos" tiene el tema "Variables y tipos" con la descripción "Primer contacto"

  Escenario: Un campo libre en un tema se rechaza y no cambia nada
    Cuando el profesor manda el tema "Variables" con el campo libre "color"
    Entonces el editor rechaza el pedido con 400 y el código ROADMAP_PROPERTY_UNKNOWN
    Y el error nombra el campo "color"
    Y el tema "Variables" sigue igual

  Escenario: Un tipo de nodo fuera del catálogo se rechaza
    Cuando el profesor crea en "Fundamentos" un nodo de tipo "BOSS"
    Entonces el editor rechaza el pedido con 400 y el código ROADMAP_NODE_TYPE_UNKNOWN
    Y la unidad "Fundamentos" no suma nodos

  Escenario: Un campo libre en una unidad se rechaza
    Cuando el profesor renombra la unidad "Fundamentos" con el campo libre "tags"
    Entonces el editor rechaza el pedido con 400 y el código ROADMAP_PROPERTY_UNKNOWN
    Y la unidad "Fundamentos" conserva su nombre
