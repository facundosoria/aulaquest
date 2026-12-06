# generic-attendance-widget

Widget del home de alumnos con la asistencia por materia: nombre, porcentaje y una barra con el color de la materia. En `large` agrega una línea de detalle («3 faltas de 6 clases»).

No tiene datos propios ni calcula porcentajes: recibe cada materia con su porcentaje y el detalle ya redactado. El porcentaje siempre está escrito, así que el color de la barra es decorativo. Cada barra es un `progressbar` con nombre accesible.

## Cuándo usarlo

- En la grilla «Mi resumen» del home de alumnos.

## Alternativas

- `generic-progress`: una barra suelta fuera de un widget.

## API

| Input          | Tipo                                     | Default            | Descripción                                                                                |
| -------------- | ---------------------------------------- | ------------------ | ------------------------------------------------------------------------------------------ |
| `items`        | `GenericAttendanceItem[]`                | `[]`               | Materias a listar.                                                                         |
| `size`         | `'mini' \| 'medium' \| 'large'`          | `'mini'`           | Tamaño del widget.                                                                         |
| `title`        | `string`                                 | `'Asistencia'`     | Título del widget.                                                                         |
| `actionLabel`  | `string`                                 | `'Ver asistencia'` | Texto de la acción «ver todo».                                                             |
| `showAction`   | `boolean`                                | `true`             | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`     | `boolean`                                | `true`             | Muestra el menú ⋮.                                                                         |
| `loading`      | `boolean`                                | `false`            | Muestra un esqueleto en lugar de la lista.                                                 |
| `labels`       | `Partial<GenericAttendanceWidgetLabels>` | `{}`               | Textos (nombre de la barra, vacío, carga).                                                 |
| `widgetLabels` | `Partial<GenericWidgetLabels>`           | `{}`               | Textos del menú del widget.                                                                |

`GenericAttendanceItem`: `id`, `course`, `percent` (0 a 100, se recorta), `detail?` (solo se ve en `large`) y `category?` (1 a 8, color de la barra).

| Output            | Tipo                | Descripción                                            |
| ----------------- | ------------------- | ------------------------------------------------------ |
| `actionClicked`   | `void`              | Se activó la acción «ver todo».                        |
| `sizeChange`      | `GenericWidgetSize` | Se eligió un tamaño en «Cambiar tamaño».               |
| `resizeRequested` | `void`              | **Obsoleto**: usá `sizeChange`. Se emite junto con él. |
| `removed`         | `void`              | Se eligió «Quitar widget».                             |

## Uso

```html
<generic-attendance-widget [items]="attendance()" size="large" (actionClicked)="openAttendance()" />
```
