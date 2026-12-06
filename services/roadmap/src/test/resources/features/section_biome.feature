# language: es
Característica: Bioma de la sección
  Como profesor dueño de la cohorte
  Quiero elegirle un bioma a cada sección del roadmap
  Para que todos mis alumnos vean su mapa con ese mundo, en cualquier dispositivo

  Escenario: Elegir Luna lo guarda y sigue al reabrir el roadmap
    Dado un profesor dueño de la cohorte
    Y una sección sin bioma elegido
    Cuando le elijo el bioma space a la sección
    Entonces la sección queda con el bioma space
    Y al reabrir el roadmap la sección sigue con el bioma space

  Esquema del escenario: Elegir un mundo nuevo lo guarda y sigue al reabrir el roadmap
    Dado un profesor dueño de la cohorte
    Y una sección sin bioma elegido
    Cuando le elijo el bioma <bioma> a la sección
    Entonces la sección queda con el bioma <bioma>
    Y al reabrir el roadmap la sección sigue con el bioma <bioma>

    Ejemplos:
      | bioma         |
      | zombie        |
      | cyberpunk     |
      | cemetery      |
      | japan         |
      | pirate_island |

  Escenario: Un bioma fuera del catálogo se rechaza
    Dado un profesor dueño de la cohorte
    Y una sección sin bioma elegido
    Cuando le elijo el bioma marte a la sección
    Entonces el bioma se rechaza con 400
    Y la sección sigue sin bioma elegido

  Escenario: Renombrar la sección no le cambia el bioma
    Dado un profesor dueño de la cohorte
    Y una sección con el bioma lava
    Cuando renombro la sección a "Volcanes"
    Entonces la sección queda con el bioma lava

  Escenario: Cambiar el bioma a Cementerio no toca el progreso ni el XP del alumno
    Dado un profesor dueño de la cohorte
    Y una sección sin bioma elegido
    Y un alumno con 450 XP que ya leyó un contenido de la sección
    Cuando le elijo el bioma cemetery a la sección
    Entonces la sección queda con el bioma cemetery
    Y el alumno conserva el estado de cada nodo y su XP
