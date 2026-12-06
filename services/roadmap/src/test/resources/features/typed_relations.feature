# language: es
Característica: Relaciones con tipo
  Como profesor
  Quiero relacionar nodos con los tipos del catálogo
  Para que el mapa muestre cómo se conectan los temas, no solo qué bloquea a qué (HU-65)

  Esquema del escenario: Una relación informativa entre nodos no bloquea
    Dado los nodos "Quiz de variables" y "Ejercicio integrador" de una misma unidad
    Cuando el profesor une "Ejercicio integrador" con "Quiz de variables" mediante la relación <tipo>
    Entonces "Ejercicio integrador" no exige ningún nodo para desbloquearse
    Y la relación queda guardada en Neo4j como <tipo>

    Ejemplos:
      | tipo       |
      | recommends |
      | belongs_to |
      | related_to |
      | part_of    |

  Escenario: Una relación requires deja el destino bloqueado hasta completar el origen
    Dado los nodos "Quiz de variables" y "Ejercicio integrador" de una misma unidad
    Cuando el profesor une "Ejercicio integrador" con "Quiz de variables" mediante la relación requires
    Entonces "Ejercicio integrador" exige "Quiz de variables" para desbloquearse
    Y "Quiz de variables" destraba "Ejercicio integrador" al completarse

  Escenario: Un tipo de relación fuera del catálogo se rechaza
    Cuando el profesor pide una relación de tipo "causes"
    Entonces el tipo se rechaza por estar fuera del catálogo
