# language: es
@group_access
Característica: Cada alumno recorre solo las unidades de sus comisiones
  HU-44: el roadmap es uno por cohorte y Courses restringe sus secciones a
  comisiones. Roadmap evalúa esas restricciones con las comisiones del alumno:
  una unidad de otra comisión no aparece en su recorrido y el gate y la lectura
  la rechazan con el motivo "unidad de otro grupo". El XP es de la cohorte.

  Antecedentes:
    Dado una cohorte con las comisiones "2W1" y "2W2"
    Y una unidad general "Introducción" con una lectura y un desafío
    Y una unidad "Herencia" restringida a la comisión "2W2" con una lectura y un desafío

  Escenario: Una unidad restringida a otra comisión no aparece en el recorrido
    Dado el alumno "Ana" matriculado en la comisión "2W1"
    Cuando el alumno "Ana" abre su recorrido
    Entonces su recorrido muestra solo las unidades "Introducción"
    Y su recorrido no muestra la unidad "Herencia"

  Escenario: El alumno de dos comisiones ve y puede intentar las unidades de ambas
    Dado una unidad "Polimorfismo" restringida a la comisión "2W1" con una lectura y un desafío
    Y el alumno "Ana" matriculado en las comisiones "2W1" y "2W2"
    Cuando el alumno "Ana" abre su recorrido de la comisión "2W1"
    Entonces su recorrido muestra solo las unidades "Introducción" y "Polimorfismo"
    Cuando el alumno "Ana" abre su recorrido de la comisión "2W2"
    Entonces su recorrido muestra solo las unidades "Introducción" y "Herencia"
    Y el gate habilita al alumno "Ana" en el desafío de "Polimorfismo"
    Y el gate habilita al alumno "Ana" en el desafío de "Herencia"

  Escenario: La entrega en una unidad de otra comisión se rechaza con su motivo
    Dado el alumno "Ana" matriculado en la comisión "2W1"
    Cuando el Motor consulta el gate del alumno "Ana" en el desafío de "Herencia"
    Entonces el gate rechaza al alumno con el motivo "group_restricted"
    Cuando el alumno "Ana" intenta registrar la lectura de "Herencia"
    Entonces la acción se rechaza con 403 porque la unidad es de otra comisión
    Y la lectura de "Herencia" no queda registrada para el alumno "Ana"

  Escenario: El mismo desafío en dos comisiones solo se habilita en la del alumno
    Dado una unidad "Polimorfismo" restringida a la comisión "2W1" con una lectura y un desafío
    Y el desafío de "Polimorfismo" usa el mismo desafío del Motor que el de "Herencia"
    Y el alumno "Ana" matriculado en la comisión "2W1"
    Y el alumno "Beto" matriculado en la comisión "2W2"
    Entonces el gate habilita al alumno "Ana" en el desafío de "Polimorfismo"
    Y el gate rechaza al alumno "Ana" en el desafío de "Herencia" con el motivo "group_restricted"
    Y el gate habilita al alumno "Beto" en el desafío de "Herencia"
    Y el gate rechaza al alumno "Beto" en el desafío de "Polimorfismo" con el motivo "group_restricted"

  Escenario: Un alumno sin comisión solo recorre las unidades generales
    Dado el alumno "Caro" matriculado sin comisión
    Cuando el alumno "Caro" abre su recorrido
    Entonces su recorrido muestra solo las unidades "Introducción"
    Y el gate habilita al alumno "Caro" en el desafío de "Introducción"
    Y el gate rechaza al alumno "Caro" en el desafío de "Herencia" con el motivo "group_restricted"

  Escenario: Si Courses no responde, el gate no habilita ni inventa el motivo
    Dado el alumno "Ana" matriculado en la comisión "2W1"
    Y las restricciones de Courses no responden
    Cuando el Motor consulta el gate del alumno "Ana" en el desafío de "Herencia"
    Entonces el gate rechaza al alumno con el motivo "origin_unavailable"
