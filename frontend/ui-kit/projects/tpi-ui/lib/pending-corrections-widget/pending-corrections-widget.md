# generic-pending-corrections-widget

Widget del home docente con las entregas que esperan corrección, agrupadas por desafío.

Arma `generic-widget` con filas `generic-widget-row`. No tiene datos propios ni llama a ningún servicio: recibe los desafíos ya ordenados por vencimiento y avisa lo que pidió la persona usuaria. Tampoco calcula fechas: `dueLabel` llega escrito como se tiene que leer.

Lo que muestra depende del tamaño:

- `mini`: el total en grande, en cuántos desafíos se reparte y el vencimiento más cercano.
- `medium`: el total en una línea y los tres primeros desafíos como filas, con «+ N desafíos más».
- `large`: el total en una línea y todos los desafíos, cada uno con su botón «Corregir». La lista se desplaza.

La cantidad de cada fila se colorea según `urgency`: `soon` es `warning`, `overdue` es `danger` y `normal` no tiene color. El color nunca es lo único que informa: el vencimiento siempre está escrito. Los desafíos con `count: 0` no se listan.

## Cuándo usarlo

- En la grilla del home docente, para ver de un vistazo qué falta corregir en todos los cursos.

## Alternativas

- `generic-graded-work-widget`: si lo que se muestra son notas ya puestas.
- `generic-widget` + `generic-widget-row`: si el contenido no son correcciones.

## API

| Input          | Tipo                                             | Default           | Descripción                                                                                           |
| -------------- | ------------------------------------------------ | ----------------- | ----------------------------------------------------------------------------------------------------- |
| `items`        | `GenericPendingCorrection[]`                     | `[]`              | Desafíos con entregas para corregir, el vencimiento más cercano primero.                              |
| `size`         | `'mini' \| 'medium' \| 'large'`                  | `'mini'`          | Tamaño del widget.                                                                                    |
| `title`        | `string`                                         | `'Para corregir'` | Título del widget.                                                                                    |
| `actionLabel`  | `string`                                         | `'Ir a corregir'` | Texto de la acción «ver todo».                                                                        |
| `showAction`   | `boolean`                                        | `true`            | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`).            |
| `showMenu`     | `boolean`                                        | `true`            | Muestra el menú ⋮.                                                                                    |
| `maxRows`      | `number \| null`                                 | `2`               | Máximo de filas visibles en `2x1`. `null` o `Infinity` muestran todas; negativo es `0`; `NaN` es `2`. |
| `loading`      | `boolean`                                        | `false`           | Muestra un esqueleto en lugar del contenido.                                                          |
| `labels`       | `Partial<GenericPendingCorrectionsWidgetLabels>` | `{}`              | Textos del widget (`total`, `spread`, `count`, `correct`, `correctFor`, `more`, `empty`, `loading`).  |
| `widgetLabels` | `Partial<GenericWidgetLabels>`                   | `{}`              | Textos del menú del widget.                                                                           |

`GenericPendingCorrection`: `id`, `title`, `course`, `count`, `dueLabel`, `urgency?` (`'normal' | 'soon' | 'overdue'`) y `category?` (color del curso, de `1` a `8`; es solo un punto decorativo).

| Output          | Tipo                       | Descripción                                          |
| --------------- | -------------------------- | ---------------------------------------------------- |
| `correct`       | `GenericPendingCorrection` | Se apretó «Corregir» en una fila (`large`).          |
| `actionClicked` | `void`                     | Se activó la acción «ver todo» o «+ N desafíos más». |
| `sizeChange`    | `GenericWidgetSize`        | Se eligió un tamaño en «Cambiar tamaño».             |
| `removed`       | `void`                     | Se eligió «Quitar widget».                           |

## Uso

```html
<generic-pending-corrections-widget
  [items]="corrections()"
  size="large"
  (correct)="openCorrection($event)"
  (actionClicked)="openSubmissions()"
/>
```
