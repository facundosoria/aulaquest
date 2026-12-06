# generic-at-risk-students-widget

Widget del home docente con los alumnos en riesgo académico alto o medio de todos los cursos del docente, ordenados por urgencia.

Arma `generic-widget` con filas `generic-widget-row` y, en grande, una tabla. No tiene datos propios ni llama a ningún servicio: recibe los alumnos ya ordenados por urgencia y avisa lo que pidió la persona usuaria. Tampoco calcula fechas: `lastActivityLabel` llega escrito como se tiene que leer.

Lo que muestra depende del tamaño:

- `mini`: los tres alumnos más urgentes, una fila cada uno.
- `medium`: los cuatro más urgentes y «+ N alumnos más», que abre el panel docente.
- `large`: una tabla con todos: curso, riesgo, tendencia, última actividad, vidas y un botón «Avisar» por fila. La lista se desplaza.

En las filas, el riesgo es el valor de la derecha: «Riesgo alto» en `danger` y «Riesgo medio» en `warning`. La segunda línea dice la inactividad y suma las vidas cuando no le queda ninguna y «empeoró» cuando la tendencia es `worse`, los dos datos que lo vuelven urgente. El color nunca es lo único que informa: el riesgo y la tendencia siempre están escritos, y la flecha de la tendencia es decorativa.

Corresponde a `Widget docente / Alumnos en riesgo` de la página «Sistema» del Figma.

## Cuándo usarlo

- En la grilla del home docente, para ver de un vistazo qué alumnos necesitan atención en todos los cursos.

## Alternativas

- `generic-pending-corrections-widget`: si lo que se muestra son entregas para corregir.
- `generic-widget` + `generic-widget-row`: si el contenido no son alumnos en riesgo.

## API

| Input          | Tipo                                         | Default               | Descripción                                                                                |
| -------------- | -------------------------------------------- | --------------------- | ------------------------------------------------------------------------------------------ |
| `items`        | `GenericAtRiskStudent[]`                     | `[]`                  | Alumnos en riesgo, el más urgente primero.                                                 |
| `size`         | `'mini' \| 'medium' \| 'large'`              | `'mini'`              | Tamaño del widget.                                                                         |
| `title`        | `string`                                     | `'Alumnos en riesgo'` | Título del widget.                                                                         |
| `actionLabel`  | `string`                                     | `'Ver panel docente'` | Texto de la acción «ver todo».                                                             |
| `showAction`   | `boolean`                                    | `true`                | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`     | `boolean`                                    | `true`                | Muestra el menú ⋮.                                                                         |
| `loading`      | `boolean`                                    | `false`               | Muestra un esqueleto en lugar del contenido.                                               |
| `labels`       | `Partial<GenericAtRiskStudentsWidgetLabels>` | `{}`                  | Textos del widget (subtítulos, riesgo, tendencia, columnas, «Avisar», vacío, carga).       |
| `widgetLabels` | `Partial<GenericWidgetLabels>`               | `{}`                  | Textos del menú del widget.                                                                |

`GenericAtRiskStudent`: `id`, `name`, `course`, `risk` (`'high' | 'medium'`), `trend?` (`'same' | 'worse' | 'better'`, por defecto `same`), `previousRisk?` (`'high' | 'medium' | 'low'`, se escribe como «(era medio)»), `lastActivityLabel`, `lives?` y `maxLives?` (sin ellos la columna muestra «—»), y `category?` (color del curso, de `1` a `8`; es solo un punto decorativo).

| Output          | Tipo                   | Descripción                                         |
| --------------- | ---------------------- | --------------------------------------------------- |
| `notify`        | `GenericAtRiskStudent` | Se apretó «Avisar» en una fila (`large`).           |
| `actionClicked` | `void`                 | Se activó la acción «ver todo» o «+ N alumnos más». |
| `sizeChange`    | `GenericWidgetSize`    | Se eligió un tamaño en «Cambiar tamaño».            |
| `removed`       | `void`                 | Se eligió «Quitar widget».                          |

## Uso

```html
<generic-at-risk-students-widget
  [items]="students()"
  size="large"
  (notify)="openReminder($event)"
  (actionClicked)="openTeacherPanel()"
/>
```

## Accesibilidad

- En grande, la tabla tiene un `caption` oculto («Alumnos en riesgo») y el nombre de cada alumno es el encabezado de su fila (`th scope="row"`).
- Cada botón «Avisar» tiene un nombre accesible con el alumno: «Avisar a Lucía Ferreyra».
- La columna de acciones tiene un encabezado solo para lectores de pantalla.
- En mediano y grande el contenido se puede desplazar con el teclado, como en los otros widgets.
