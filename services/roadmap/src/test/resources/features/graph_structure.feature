# language: es
Característica: Estructura del roadmap en Neo4j
  Como equipo de desarrollo
  Quiero guardar la estructura del roadmap en Neo4j con el modelo de T-16.4
  Para arrancar la migración sin sorpresas de infraestructura ni de modelo (HT-16)

  Escenario: Una sección con dos nodos unidos por REQUIRES se recupera igual
    Dado una sección "Unidad 1" con el contenido "Variables" y el desafío "Quiz de variables"
    Y que "Quiz de variables" requiere "Variables"
    Cuando guardo la sección en Neo4j y la vuelvo a leer
    Entonces la sección tiene 2 nodos con los mismos ids
    Y "Quiz de variables" requiere "Variables" con una relación HAS_OPERAND

  Escenario: Guardar la misma sección dos veces no duplica nada
    Dado una sección "Unidad 1" con el contenido "Variables" y el desafío "Quiz de variables"
    Y que "Quiz de variables" requiere "Variables"
    Cuando guardo la sección en Neo4j 2 veces
    Entonces Neo4j tiene 1 sección, 2 nodos y 1 regla

  Escenario: Una regla combinada se destraba con cualquiera de sus opciones
    Dado la unidad de ejemplo de T-16.4, donde el ejercicio requiere "Variables" y uno de los dos quizzes
    Cuando guardo la sección en Neo4j
    Entonces "Quiz con IA" destraba "Ejercicio integrador"
    Y "Ejercicio integrador" requiere "Variables", "Quiz de variables" y "Quiz con IA"

  Escenario: Un requisito dado de baja deja de contar
    Dado una sección "Unidad 1" con el contenido "Variables" y el desafío "Quiz de variables"
    Y que "Quiz de variables" requiere "Variables"
    Y que ese requisito está dado de baja
    Cuando guardo la sección en Neo4j
    Entonces "Quiz de variables" no requiere nada
    Y la relación sigue guardada en Neo4j

  Escenario: El esquema aplicado al arrancar rechaza un id de nodo repetido
    Dado que Neo4j ya tiene un nodo con un id dado
    Cuando creo otro nodo con el mismo id directamente en Neo4j
    Entonces Neo4j rechaza el segundo nodo

  Escenario: Una unidad del roadmap exige otra unidad
    Dado un roadmap con las unidades "Unidad 1" y "Unidad 2"
    Y que la unidad "Unidad 2" requiere la unidad "Unidad 1"
    Cuando guardo el roadmap en Neo4j
    Entonces la unidad "Unidad 2" requiere solo la unidad "Unidad 1"

  Escenario: Una relación informativa no bloquea
    Dado una sección "Unidad 1" con el contenido "Variables" y el desafío "Quiz de variables"
    Y que "Quiz de variables" está relacionado con "Variables"
    Cuando guardo la sección en Neo4j
    Entonces "Quiz de variables" no requiere nada
    Y "Quiz de variables" tiene 1 relación RELATED_TO en Neo4j
