# language: es
Característica: Ícono del nodo
  Como profesor dueño de la cohorte
  Quiero elegirle un ícono a un nodo de desafío
  Para que el alumno lo distinga en el recorrido, sin afectar su progreso

  Escenario: Elegir un ícono del catálogo lo guarda
    Dado un profesor dueño de la cohorte
    Y un nodo de desafío sin ícono elegido
    Cuando le elijo el ícono generic_gem
    Entonces el nodo queda con el ícono generic_gem

  Escenario: Un ícono fuera del catálogo se rechaza
    Dado un profesor dueño de la cohorte
    Y un nodo de desafío sin ícono elegido
    Cuando le elijo el ícono no_existe
    Entonces se rechaza con 400
    Y el nodo sigue sin ícono elegido

  Escenario: Cambiar el ícono no revierte el superado
    Dado un profesor dueño de la cohorte
    Y un alumno que ya superó el desafío de ese nodo con 500 XP
    Cuando le elijo el ícono generic_skull
    Entonces el nodo queda con el ícono generic_skull
    Y el alumno conserva sus 500 XP
    Y el nodo sigue superado para el alumno

  Esquema del escenario: El ícono solo se acepta en desafíos y exámenes
    Dado un profesor dueño de la cohorte
    Y un nodo de tipo <tipo> sin ícono elegido
    Cuando le elijo el ícono generic_star
    Entonces elegir el ícono responde <estado>

    Ejemplos:
      | tipo                  | estado |
      | UNIT                  | 400    |
      | CONTENT               | 400    |
      | THEORETICAL_CHALLENGE | 200    |
      | PRACTICAL_CHALLENGE   | 200    |
      | EXAM                  | 200    |

  Escenario: Un nodo que deja de ser examen pierde el ícono
    Dado un profesor dueño de la cohorte
    Y un nodo de tipo EXAM sin ícono elegido
    Y le elijo el ícono generic_medal
    Cuando lo paso a tipo CONTENT
    Entonces el nodo queda sin ícono

  Escenario: Pasar a contenido y elegir un ícono en el mismo pedido se rechaza sin cambiar nada
    Dado un profesor dueño de la cohorte
    Y un nodo de tipo EXAM sin ícono elegido
    Y le elijo el ícono generic_medal
    Cuando lo paso a tipo CONTENT con el ícono generic_star
    Entonces se rechaza con 400
    Y el nodo sigue siendo EXAM con el ícono generic_medal
