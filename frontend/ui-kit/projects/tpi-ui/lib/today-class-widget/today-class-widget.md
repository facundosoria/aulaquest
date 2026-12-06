# generic-today-class-widget

Widget del home docente para tomar asistencia de las clases del día y seguir en vivo la clase que está abierta.

Arma `generic-widget` con filas `generic-widget-row`. No tiene datos propios ni llama a ningún servicio: recibe las clases ya ordenadas por horario y la clase abierta, y avisa lo que pidió la persona usuaria. Tampoco calcula horas ni fechas: los horarios y las fechas llegan escritos como se tienen que leer. Lo único que calcula es el porcentaje de asistencia de la clase abierta.

Tiene tres estados:

- **Sin clase abierta** (`openClass` en `null`):
  - `mini`: la próxima clase (horario, lugar y alumnos), el botón «Tomar asistencia» como acción principal de la tarjeta y una línea con la clase que sigue.
  - `medium`: título «Tomar asistencia» y las tres primeras clases, cada una con su botón «Tomar» y la última asistencia tomada; «+ N cursos más» abre la vista completa.
  - `large`: todas las clases, con el mismo formato. La lista se desplaza.
- **Clase abierta** (`openClass` con datos): título «Clase en curso», «En vivo · abierta 08:05», los presentes en grande («8 de 12 presentes») y «Cerrar clase».
  - `mini`: suma cuántos faltan confirmar.
  - `medium` y `large`: suman la barra y el porcentaje de asistencia, los últimos en confirmar (3 en mediano, 5 en grande; «Todavía nadie confirmó.» mientras no hay ninguno) y «Mostrar QR» si la clase se toma con QR.
  - En `mini` no está «Mostrar QR», como en el diseño de Figma: la tarjeta solo deja cerrar la clase. Para volver a proyectar el código hay que agrandar el widget o abrir la vista completa desde el menú.
- **Sin horario** (sin clases ni clase abierta): «Tus cursos no tienen horario» y dónde cargarlo. No muestra la acción «ver todo».

Los botones de tarea («Tomar», «Mostrar QR», «Cerrar clase») van en el cuerpo; la acción del encabezado solo abre la vista de asistencias («Ver asistencias», o «Ver lista completa» con una clase abierta).

Corresponde a `Widget docente / Clase de hoy` de la página «Sistema» del Figma.

## Cuándo usarlo

- En la grilla del home docente, para tomar asistencia sin entrar a cada curso y seguir la clase abierta.

## Alternativas

- `generic-attendance-widget`: la vista del alumno, con su porcentaje de asistencia por materia.
- `generic-widget` + `generic-widget-row`: si el contenido no es la asistencia del día.

## API

| Input          | Tipo                                     | Default             | Descripción                                                                                                                                          |
| -------------- | ---------------------------------------- | ------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| `classes`      | `GenericScheduledClass[]`                | `[]`                | Clases del día, en orden de horario.                                                                                                                 |
| `openClass`    | `GenericOpenClass \| null`               | `null`              | Clase con la asistencia abierta.                                                                                                                     |
| `size`         | `'mini' \| 'medium' \| 'large'`          | `'mini'`            | Tamaño del widget.                                                                                                                                   |
| `title`        | `string`                                 | `'Clase de hoy'`    | Título en `mini` y sin horario. Los otros títulos están en `labels`.                                                                                 |
| `actionLabel`  | `string`                                 | `'Ver asistencias'` | Texto de la acción «ver todo» sin clase abierta.                                                                                                     |
| `showAction`   | `boolean`                                | `true`              | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`).                                                           |
| `showMenu`     | `boolean`                                | `true`              | Muestra el menú ⋮.                                                                                                                                   |
| `showCourse`   | `boolean`                                | `true`              | Muestra el selector de curso del encabezado. Apagalo cuando la página ya elige el curso (un filtro en la barra superior), para no repetir el nombre. |
| `loading`      | `boolean`                                | `false`             | Muestra un esqueleto en lugar del contenido.                                                                                                         |
| `labels`       | `Partial<GenericTodayClassWidgetLabels>` | `{}`                | Textos del widget (títulos, subtítulos, estados, botones, vacío y carga).                                                                            |
| `widgetLabels` | `Partial<GenericWidgetLabels>`           | `{}`                | Textos del menú del widget.                                                                                                                          |

`GenericScheduledClass`: `id`, `course`, `scheduleLabel` («08:00 a 14:00»), `place` («Virtual», «Aula 204»), `students`, `lastTakenLabel?` («4 nov»; sin él se lee «Sin clases») y `category?` (color del curso, de `1` a `8`; es solo un punto decorativo).

`GenericOpenClass`: `id`, `course`, `method` (`'qr' | 'manual'`), `openedAtLabel` («08:05»), `present` (se muestra acotado a `total`), `total`, `pending?` (por defecto `total - present`; pasalo solo si el curso cuenta aparte otros estados, como ausentes justificados) y `recent?` (`GenericClassCheckIn[]`: `id`, `name`, `detail?`, `timeLabel`, el más reciente primero).

| Output          | Tipo                    | Descripción                                                                      |
| --------------- | ----------------------- | -------------------------------------------------------------------------------- |
| `take`          | `GenericScheduledClass` | Se apretó «Tomar» o «Tomar asistencia». La app elige si se toma con QR o a mano. |
| `showQr`        | `GenericOpenClass`      | Se apretó «Mostrar QR».                                                          |
| `closeClass`    | `GenericOpenClass`      | Se apretó «Cerrar clase». La app tiene que pedir confirmación.                   |
| `actionClicked` | `void`                  | Se activó la acción «ver todo» o «+ N cursos más».                               |
| `sizeChange`    | `GenericWidgetSize`     | Se eligió un tamaño en «Cambiar tamaño».                                         |
| `removed`       | `void`                  | Se eligió «Quitar widget».                                                       |

## Uso

```html
<generic-today-class-widget
  [classes]="classes()"
  [openClass]="openClass()"
  size="medium"
  (take)="startAttendance($event)"
  (showQr)="showQr($event)"
  (closeClass)="confirmClose($event)"
/>
```

## Accesibilidad

- «En vivo» está escrito; el punto que late es decorativo y deja de animarse con `prefers-reduced-motion`.
- Los presentes se leen como una frase («8 de 12 presentes») y se anuncian sin interrumpir (`aria-live="polite"`, `aria-atomic`) cuando cambian.
- Cada «Tomar» lleva el curso en su nombre accesible («Tomar asistencia de Programación 5»), y «Cerrar clase» también («Cerrar clase de Programación 5»). Los nombres accesibles empiezan con el texto visible, para que el control por voz los encuentre (WCAG 2.5.3).
- La barra de asistencia es decorativa (`aria-hidden`): el porcentaje está escrito debajo.
