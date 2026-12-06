# language: es
Característica: Procesamiento de eventos de resultado del motor de desafíos
  Como servicio de Roadmap
  Quiero procesar los eventos de resultado emitidos por el Motor de Desafíos
  Para registrar el progreso y experiencia del estudiante y habilitar nodos sucesores de forma idempotente

  Escenario: Evento válido aprobado registra experiencia, nodo superado y desbloquea el sucesor
    Dado un alumno inscripto en un curso con un nodo de desafío y un sucesor condicionado
    Cuando el motor emite un resultado aprobado con 250 XP
    Entonces se registra 1 fila en xp_movement para el evento
    Y el total_xp del alumno es 250
    Y existe 1 registro en completed_node para el alumno y nodo
    Y el nodo sucesor tiene un registro en node_unlock con origen "PROGRESS" y evento causante

  Escenario: El cierre del motor con nodeId resuelve el nodo correcto aunque el desafío se repita en dos nodos
    Dado un alumno inscripto en un curso con el mismo desafío repetido en dos nodos
    Cuando el motor cierra el primer nodo como aprobado con 250 XP
    Entonces se registra 1 fila en xp_movement para el evento
    Y el total_xp del alumno es 250
    Y se completa el nodo del evento y el otro nodo queda sin completar

  Escenario: Evento válido desaprobado registra experiencia sin completar ni desbloquear nodos
    Dado un alumno inscripto en un curso con un nodo de desafío y un sucesor condicionado
    Cuando el motor emite un resultado desaprobado con 50 XP
    Entonces se registra 1 fila en xp_movement para el evento
    Y el total_xp del alumno es 50
    Y no existe registro en completed_node para el alumno y nodo
    Y no existe registro en node_unlock para el sucesor

  Escenario: Evento duplicado por replay simple no genera inconsistencias ni excepciones
    Dado un alumno inscripto en un curso con un nodo de desafío y un sucesor condicionado
    Cuando el motor emite el mismo resultado aprobado 2 veces
    Entonces no se produce ninguna excepción
    Y se registra 1 sola fila en xp_movement para el evento
    Y se registra 1 sola fila en completed_node para el alumno y nodo
    Y no hay filas duplicadas en node_unlock para el sucesor
    Y el total_xp del alumno es igual a la suma del ledger de xp_movement

  Esquema del escenario: Replay tolerante a múltiples retransmisiones del mismo evento
    Dado un alumno inscripto en un curso con un nodo de desafío y un sucesor condicionado
    Cuando el motor emite el mismo resultado aprobado <repeticiones> veces
    Entonces no se produce ninguna excepción
    Y se registra 1 sola fila en xp_movement para el evento
    Y se registra 1 sola fila en completed_node para el alumno y nodo
    Y no hay filas duplicadas en node_unlock para el sucesor
    Y el total_xp del alumno es igual a la suma del ledger de xp_movement

    Ejemplos:
      | repeticiones |
      | 3            |
      | 5            |

  Escenario: Evento nuevo sobre nodo ya aprobado se registra con XP 0 sin repetir completado ni desbloqueo
    Dado un alumno inscripto en un curso con un nodo de desafío y un sucesor condicionado
    Y un resultado previo aprobado ya registrado para ese desafío
    Cuando el motor emite un nuevo resultado para el nodo ya superado
    Entonces no se produce ninguna excepción
    Y se registra el movimiento con XP 0 y el resto de las tablas no cambia

  Esquema del escenario: Eventos inválidos o malformados no alteran la base de datos
    Dado un alumno inscripto en un curso con un nodo de desafío
    Cuando el listener recibe un evento con el defecto "<defecto>"
    Entonces el procesamiento resulta en el comportamiento esperado "<comportamiento>"
    Y no se registran filas nuevas en xp_movement, completed_node ni node_unlock

    Ejemplos:
      | defecto                | comportamiento            |
      | json ilegible          | excepcion no reintentable |
      | envelope incompleto    | excepcion no reintentable |
      | event_type desconocido | sin excepcion             |
      | falta status           | excepcion no reintentable |
      | falta xp               | excepcion no reintentable |
      | xp string              | excepcion no reintentable |
      | xp float               | excepcion no reintentable |
      | id_user tipo erroneo   | excepcion no reintentable |
      | timestamp epoch        | excepcion no reintentable |
      | timestamp sin offset   | excepcion no reintentable |
      | alumno no inscripto    | excepcion no reintentable |
      | challenge sin nodo     | excepcion no reintentable |

  Escenario: Constraint UNIQUE de la base de datos impide duplicar event_id directamente por JDBC
    Dado un evento de resultado ya registrado en la base de datos
    Cuando se intenta insertar directamente por JDBC otra fila en xp_movement con el mismo event_id
    Entonces la inserción falla con una violación de integridad de datos
    Y la cantidad de filas en xp_movement para ese event_id sigue siendo 1
