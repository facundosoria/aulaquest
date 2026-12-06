# generic-course-attendance-widget

Widget del home docente con la asistencia promedio de cada curso, comparada con el mínimo para regularizar.

Arma `generic-widget` con una barra por curso y, en grande, filas `generic-widget-row` con los alumnos bajo el mínimo. No tiene datos propios ni llama a ningún servicio: recibe los promedios ya calculados y avisa lo que pidió la persona usuaria.

Lo que muestra depende del tamaño:

- `mini`: una barra por curso con el porcentaje y, abajo, «Mínimo para regularizar: 70 %».
- `medium`: las barras con la cantidad de clases y, a la derecha, cuántos alumnos de cada curso están bajo el mínimo («2 bajo el mínimo»).
- `large`: las barras en una columna y «Alumnos bajo el mínimo» en la otra, con el curso, un dato opcional («4 ausencias seguidas») y el porcentaje.

Un curso con promedio por debajo del mínimo se pinta en rojo (barra y porcentaje), y la barra lo dice para lectores de pantalla: «61 %, por debajo del mínimo de 70 %». El color nunca es lo único que informa. El badge de «N bajo el mínimo» es rojo si el curso entero está bajo el mínimo y amarillo si no.

Sin cursos, muestra «Todavía no hay clases» con el botón «Tomar asistencia».

Es la variante docente de [`generic-attendance-widget`](../attendance-widget/attendance-widget.md) y corresponde a `Widget docente / Asistencia por curso` de la página «Sistema» del Figma.

## Cuándo usarlo

- En la grilla del home docente, para ver qué cursos y qué alumnos están cerca de perder la regularidad por asistencia.

## Alternativas

- [`generic-attendance-widget`](../attendance-widget/attendance-widget.md): la asistencia de un alumno en sus materias (home de alumnos).
- [`generic-today-class-widget`](../today-class-widget/today-class-widget.md): tomar asistencia de las clases del día.

## API

| Input              | Tipo                                           | Default              | Descripción                                                                                |
| ------------------ | ---------------------------------------------- | -------------------- | ------------------------------------------------------------------------------------------ |
| `courses`          | `GenericCourseAttendance[]`                    | `[]`                 | Cursos, en el orden en que se muestran.                                                    |
| `students`         | `GenericAttendanceStudent[]`                   | `[]`                 | Alumnos bajo el mínimo, para `large`. Conviene mandarlos del más bajo al más alto.         |
| `minimum`          | `number`                                       | `70`                 | Asistencia mínima para regularizar, de `0` a `100`.                                        |
| `size`             | `'mini' \| 'medium' \| 'large'`                | `'mini'`             | Tamaño del widget.                                                                         |
| `title`            | `string`                                       | `'Asistencia'`       | Título del widget.                                                                         |
| `actionLabel`      | `string`                                       | `'Ver asistencias'`  | Texto de la acción «ver todo». No se muestra en el estado vacío.                           |
| `emptyActionLabel` | `string`                                       | `'Tomar asistencia'` | Texto del botón del estado vacío. Vacío oculta el botón.                                   |
| `showAction`       | `boolean`                                      | `true`               | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`         | `boolean`                                      | `true`               | Muestra el menú ⋮.                                                                         |
| `loading`          | `boolean`                                      | `false`              | Muestra un esqueleto en lugar del contenido.                                               |
| `labels`           | `Partial<GenericCourseAttendanceWidgetLabels>` | `{}`                 | Textos del widget (subtítulos, clases, «bajo el mínimo», barras, lista, vacío, carga).     |
| `widgetLabels`     | `Partial<GenericWidgetLabels>`                 | `{}`                 | Textos del menú del widget.                                                                |

`GenericCourseAttendance`: `id`, `course`, `average` (de `0` a `100`; fuera de rango se recorta y se redondea), `classes?` («9 clases») y `belowMinimum?` (con `0` o sin valor no hay badge).

`GenericAttendanceStudent`: `id`, `name`, `course`, `average` y `detail?` (se escribe después del curso, por ejemplo «4 ausencias seguidas»).

| Output               | Tipo                | Descripción                                      |
| -------------------- | ------------------- | ------------------------------------------------ |
| `actionClicked`      | `void`              | Se activó la acción «ver todo».                  |
| `emptyActionClicked` | `void`              | Se apretó «Tomar asistencia» en el estado vacío. |
| `sizeChange`         | `GenericWidgetSize` | Se eligió un tamaño en «Cambiar tamaño».         |
| `removed`            | `void`              | Se eligió «Quitar widget».                       |

## Uso

```html
<generic-course-attendance-widget
  [courses]="courses()"
  [students]="belowMinimum()"
  [minimum]="70"
  size="large"
  (actionClicked)="openAttendance()"
  (emptyActionClicked)="takeAttendance()"
/>
```

## Accesibilidad

- Cada barra es un `progressbar` con nombre («Asistencia promedio en Programación 5») y un valor que dice si está por debajo del mínimo («61 %, por debajo del mínimo de 70 %»).
- El porcentaje siempre está escrito; el color de la barra solo lo repite.
- En grande, la lista de alumnos es una región con su encabezado («Alumnos bajo el mínimo»), un nivel debajo del título del widget, para poder saltar a ella.
- El mínimo está escrito en el subtítulo (`medium`, `large`) o en la nota de abajo (`mini`).
- Con contenido, el cuerpo del widget se puede desplazar con el teclado, como en los otros widgets.
