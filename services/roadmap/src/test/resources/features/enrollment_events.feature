# language: es
Característica: Orden de los eventos de matrícula de Courses
  Una reinscripción crea otra matrícula con otra clave Kafka, así que una baja y un
  alta posterior pueden llegar desordenadas. Siempre gana el hecho más nuevo.

  Escenario: Una baja atrasada no deshace la reinscripción
    Dado un alumno inscripto por un evento de las 10:00
    Y Roadmap recibe el alta de su reinscripción de las 12:00
    Cuando llega tarde la baja de las 11:00
    Entonces el alumno sigue con matrícula activa

  Escenario: Repetir un alta vieja no reactiva a quien se dio de baja
    Dado un alumno inscripto por un evento de las 10:00
    Y Roadmap recibe la baja de las 11:00
    Cuando se repite el alta de las 10:00
    Entonces el alumno sigue sin matrícula activa

  Escenario: Un alta real después de la baja lo reactiva
    Dado un alumno inscripto por un evento de las 10:00
    Y Roadmap recibe la baja de las 11:00
    Cuando llega el alta de las 12:00
    Entonces el alumno sigue con matrícula activa

  Escenario: Una baja que llega antes que su alta no deja al alumno inscripto
    Dado Roadmap recibe primero la baja de las 11:00
    Cuando llega el alta atrasada de las 10:00
    Entonces el alumno sigue sin matrícula activa
    Cuando llega el alta de las 12:00
    Entonces el alumno sigue con matrícula activa
