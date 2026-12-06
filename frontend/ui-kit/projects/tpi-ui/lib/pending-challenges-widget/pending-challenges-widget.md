# generic-pending-challenges-widget

Widget del home de alumnos con los desafíos que siguen abiertos. El primer ítem y todos los marcados con `urgent` se destacan en un carrusel; el resto se lista por fecha de cierre.

Qué muestra según el tamaño:

- `mini`: el desafío destacado, una fila y un enlace con la cuenta de los que no entran («+ 3 desafíos más»).
- `medium`: el destacado, dos filas y el enlace con la cuenta del resto.
- `large`: el destacado y debajo todos los demás como filas. La lista hace scroll.

Las filas llevan un punto del color de la materia, el título, la materia y la fecha de cierre a la derecha. El enlace «+ N desafíos más» emite `actionClicked`, igual que «Ver desafíos».

## Carrusel

La tarjeta destacada es el botón para empezar el desafío, en todos los tamaños: toda la tarjeta es clickeable (cambia de color al pasar el mouse y muestra el anillo de foco con teclado). Su nombre accesible empieza con «Empezar».

Si hay más de un desafío destacado, las flechas y la posición («2 / 3») aparecen dentro de la tarjeta, en la esquina inferior derecha, y no empiezan el desafío. El carrusel nunca avanza solo y da la vuelta al llegar al final. Es un grupo `carousel` con diapositivas nombradas («1 de 3») que se anuncian al cambiar, y las flechas son botones con nombre accesible. La tarjeta siempre corresponde al desafío que se ve.

Es presentacional: no tiene datos propios, no calcula fechas y solo avisa lo que pidió la persona usuaria. Quien lo usa decide cómo se lee cada fecha (`closesLabel`, `dueLabel`). La tarjeta se tiñe de rojo solo si el desafío tiene `urgent: true`.

## Cuándo usarlo

- En la grilla «Mi resumen» del home de alumnos.

## Alternativas

- `generic-widget` + `generic-widget-row`: si el contenido no son desafíos.

## API

| Input          | Tipo                                            | Default                 | Descripción                                                                                |
| -------------- | ----------------------------------------------- | ----------------------- | ------------------------------------------------------------------------------------------ |
| `items`        | `GenericPendingChallenge[]`                     | `[]`                    | Desafíos abiertos; el primero se destaca.                                                  |
| `size`         | `'mini' \| 'medium' \| 'large'`                 | `'mini'`                | Tamaño del widget.                                                                         |
| `title`        | `string`                                        | `'Desafíos pendientes'` | Título del widget.                                                                         |
| `actionLabel`  | `string`                                        | `'Ver desafíos'`        | Texto de la acción «ver todo».                                                             |
| `showAction`   | `boolean`                                       | `true`                  | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`     | `boolean`                                       | `true`                  | Muestra el menú ⋮.                                                                         |
| `loading`      | `boolean`                                       | `false`                 | Muestra un esqueleto en lugar de la lista.                                                 |
| `labels`       | `Partial<GenericPendingChallengesWidgetLabels>` | `{}`                    | Textos propios (empezar —solo lo lee el lector de pantalla—, más, carrusel, vacío).        |
| `widgetLabels` | `Partial<GenericWidgetLabels>`                  | `{}`                    | Textos del menú del widget.                                                                |

`GenericPendingChallenge`: `id`, `title`, `course`, `dueLabel`, `closesLabel?`, `category?` (1 a 8, color de la materia) y `urgent?` (`false` por defecto: entra al carrusel y tiñe la tarjeta de rojo; el primer ítem siempre entra).

| Output            | Tipo                      | Descripción                                            |
| ----------------- | ------------------------- | ------------------------------------------------------ |
| `start`           | `GenericPendingChallenge` | Se pulsó la tarjeta destacada (todos los tamaños).     |
| `actionClicked`   | `void`                    | Se activó la acción «ver todo».                        |
| `sizeChange`      | `GenericWidgetSize`       | Se eligió un tamaño en «Cambiar tamaño».               |
| `resizeRequested` | `void`                    | **Obsoleto**: usá `sizeChange`. Se emite junto con él. |
| `removed`         | `void`                    | Se eligió «Quitar widget».                             |

El punto de color es decorativo: la materia siempre está escrita en el texto.

## Uso

```html
<generic-pending-challenges-widget
  [items]="challenges()"
  size="large"
  (start)="openChallenge($event)"
  (actionClicked)="openChallenges()"
/>
```
