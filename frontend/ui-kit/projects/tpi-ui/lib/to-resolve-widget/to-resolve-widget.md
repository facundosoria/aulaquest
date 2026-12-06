# generic-to-resolve-widget

Widget del home docente con lo que espera una decisión del docente en todos sus cursos: las apelaciones de notas y las solicitudes de inscripción.

Arma `generic-widget` con filas `generic-widget-row`. No tiene datos propios ni llama a ningún servicio: recibe las apelaciones ya ordenadas por urgencia y las solicitudes agrupadas por curso, y avisa lo que pidió la persona usuaria. Tampoco calcula fechas: llegan escritas como se tienen que leer.

Lo que muestra depende del tamaño:

- `mini`: subtítulo «En todos tus cursos»; el bloque «Apelaciones · N anónimas» con las dos primeras (pregunta, curso, nota y cuándo) y «Resolver» como acción de texto; y una fila resumen de las solicitudes («En 2 cursos · la más vieja, hace 2 días») cuya cantidad («3 pendientes») es el link que las abre todas (`reviewAllRequests`). La edad de la más vieja llega aparte en `oldestRequestLabel`: el widget no la adivina por el orden de los cursos; sin ella, el resumen solo cuenta los cursos.
- `medium`: el subtítulo cuenta las dos colas («2 apelaciones · 3 solicitudes de inscripción») y el encabezado suma «Ver apelaciones». Lista las dos primeras apelaciones con la pregunta completa y «nota apelada», «+ N apelaciones más» abre la vista completa, y las solicitudes van en una línea con un link por curso («2 en Programación 5 · 1 en Base de Datos I»), que emite `reviewRequests`. Entra sin desplazarse, como en el diseño.
- `large`: las dos colas lado a lado. Lista hasta cinco apelaciones (el resto, con «+ N apelaciones más»), cada una con la cita del argumento del alumno (una línea) y un botón «Resolver»; cada curso con solicitudes tiene su fila con cuántas hay, la edad de la más vieja y «Revisar».

Si una de las dos colas está vacía, su bloque no aparece y la otra ocupa todo el ancho. «Ver apelaciones» solo se muestra si hay apelaciones; las solicitudes tienen su propia acción en cada tamaño, así que nunca quedan sin salida. Sin ninguna de las dos, el widget muestra «No hay nada por resolver». Los cursos con `count` en `0` se ignoran.

Corresponde a `Widget docente / Por resolver` de la página «Sistema» del Figma.

## Cuándo usarlo

- En la grilla del home docente, para atender apelaciones y solicitudes de inscripción sin entrar a cada curso.

## Alternativas

- `generic-pending-corrections-widget`: las entregas que esperan corrección, agrupadas por desafío.
- `generic-widget` + `generic-widget-row`: si la cola no son apelaciones ni solicitudes.

## API

| Input                | Tipo                                    | Default             | Descripción                                                                                                          |
| -------------------- | --------------------------------------- | ------------------- | -------------------------------------------------------------------------------------------------------------------- |
| `appeals`            | `GenericPendingAppeal[]`                | `[]`                | Apelaciones pendientes, la más urgente primero.                                                                      |
| `requests`           | `GenericPendingEnrollmentGroup[]`       | `[]`                | Solicitudes de inscripción agrupadas por curso, en el orden en que se listan.                                        |
| `oldestRequestLabel` | `string`                                | `''`                | Edad de la solicitud más vieja entre todos los cursos («hace 2 días»), para el resumen de `mini`.                    |
| `size`               | `'mini' \| 'medium' \| 'large'`         | `'mini'`            | Tamaño del widget.                                                                                                   |
| `title`              | `string`                                | `'Por resolver'`    | Título del widget.                                                                                                   |
| `actionLabel`        | `string`                                | `'Ver apelaciones'` | Texto de la acción «ver todo».                                                                                       |
| `showAction`         | `boolean`                               | `true`              | Muestra la acción «ver todo» mientras haya apelaciones (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`           | `boolean`                               | `true`              | Muestra el menú ⋮.                                                                                                   |
| `loading`            | `boolean`                               | `false`             | Muestra un esqueleto en lugar del contenido.                                                                         |
| `labels`             | `Partial<GenericToResolveWidgetLabels>` | `{}`                | Textos del widget (subtítulos, bloques, filas, botones, vacío y carga).                                              |
| `widgetLabels`       | `Partial<GenericWidgetLabels>`          | `{}`                | Textos del menú del widget.                                                                                          |

`GenericPendingAppeal`: `id`, `question` (la pregunta o ítem apelado), `course`, `gradeLabel` («60 / 100»), `whenLabel` («hace 3 días») y `excerpt?` (el argumento del alumno; solo en `large`). No tiene campo para el alumno: las apelaciones son anónimas.

`GenericPendingEnrollmentGroup`: `courseId`, `course`, `count` y `oldestLabel` («hace 2 días», «hoy»).

| Output              | Tipo                            | Descripción                                                     |
| ------------------- | ------------------------------- | --------------------------------------------------------------- |
| `resolveAppeal`     | `GenericPendingAppeal`          | Se apretó «Resolver» en una apelación.                          |
| `reviewRequests`    | `GenericPendingEnrollmentGroup` | Se apretó el link de un curso (`medium`) o «Revisar» (`large`). |
| `reviewAllRequests` | `void`                          | Se apretó la cantidad de solicitudes del resumen de `mini`.     |
| `actionClicked`     | `void`                          | Se activó la acción «ver todo» o «+ N apelaciones más».         |
| `sizeChange`        | `GenericWidgetSize`             | Se eligió un tamaño en «Cambiar tamaño».                        |
| `removed`           | `void`                          | Se eligió «Quitar widget».                                      |

## Uso

```html
<generic-to-resolve-widget
  [appeals]="appeals()"
  [requests]="requests()"
  [oldestRequestLabel]="oldestRequest()"
  size="large"
  (resolveAppeal)="openAppeal($event)"
  (reviewRequests)="openRequests($event)"
  (reviewAllRequests)="openAllRequests()"
  (actionClicked)="openAppeals()"
/>
```

## Accesibilidad

- Las apelaciones son anónimas también en el marcado: el widget no recibe ni muestra al alumno, ni en texto ni en `aria-*`.
- Cada cola es una región con nombre: una `<section>` con `aria-labelledby` y un encabezado `h4`, un nivel debajo del título del widget, para que el lector de pantalla salte entre las dos.
- En todos los tamaños con contenido el cuerpo es una región desplazable que toma foco, así que con zoom de texto o el espaciado de WCAG 1.4.12 se llega con teclado a lo que queda abajo.
- Cada «Resolver» lleva la pregunta en su nombre accesible («Resolver la apelación: ¿Qué devuelve un LEFT JOIN…?») y cada «Revisar» el curso («Revisar las solicitudes de Programación 5»). Los nombres accesibles empiezan con el texto visible, para que el control por voz los encuentre (WCAG 2.5.3).
- Las cantidades se leen como frases («3 pendientes», «2 en Programación 5»), no como números sueltos. En `medium`, el encabezado de las solicitudes termina en dos puntos solo para lectores de pantalla y el «·» entre cursos es decorativo, así que la línea no se lee de corrido.
- «Resolver» y los links de solicitudes usan `generic-button` (variante `link` en `mini` y `medium`, `primary` en `large`), así que reciben el foco y el hover del kit.
- La cita del argumento es un `blockquote` cortado a una línea con puntos suspensivos; el texto completo queda en el DOM (el lector de pantalla lo lee entero) y en su `title` (quien usa el mouse lo ve al pasar por encima).
