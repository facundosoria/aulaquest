# generic-backpack-widget

Widget del home de alumnos con la mochila: la mochila como protagonista y, al lado, los ítems agrupados por materia.

Qué muestra cada tamaño:

- `mini`: solo la mochila y el total («7 ítems»).
- `medium`: la mochila y una lista corta de materias con su cantidad de ítems; lo que no entra se resume en un enlace «+ 2 materias más» que emite `actionClicked`.
- `large`: la mochila y, por cada materia, sus ítems como fichas («Escudo ×2»). La mochila queda fija y el resto hace scroll.

## El dibujo de la mochila

La librería no trae motor 3D. El dibujo es un espacio de proyección: cualquier elemento con el atributo `backpack` (por ejemplo un visor 3D de la app) reemplaza al ícono de mochila que se muestra por defecto.

```html
<generic-backpack-widget [groups]="backpack()" size="large">
  <mi-visor-mochila backpack />
</generic-backpack-widget>
```

El visor debe ser decorativo o traer su propio texto alternativo: el total de ítems siempre está escrito debajo.

## Cuándo usarlo

- En la grilla «Mi resumen» del home de alumnos.

## Alternativas

- [`generic-item-tile`](../item-tile/item-tile.md): un ítem del inventario con su dibujo y cantidad.

## API

| Input          | Tipo                                   | Default         | Descripción                                                                                |
| -------------- | -------------------------------------- | --------------- | ------------------------------------------------------------------------------------------ |
| `groups`       | `GenericBackpackGroup[]`               | `[]`            | Ítems agrupados por materia.                                                               |
| `size`         | `'mini' \| 'medium' \| 'large'`        | `'mini'`        | Tamaño del widget.                                                                         |
| `title`        | `string`                               | `'Mochila'`     | Título del widget.                                                                         |
| `actionLabel`  | `string`                               | `'Ver mochila'` | Texto de la acción «ver todo».                                                             |
| `showAction`   | `boolean`                              | `true`          | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`). |
| `showMenu`     | `boolean`                              | `true`          | Muestra el menú ⋮.                                                                         |
| `loading`      | `boolean`                              | `false`         | Muestra un esqueleto en lugar del contenido.                                               |
| `labels`       | `Partial<GenericBackpackWidgetLabels>` | `{}`            | Textos (total, «más», vacío, cargando).                                                    |
| `widgetLabels` | `Partial<GenericWidgetLabels>`         | `{}`            | Textos del menú del widget.                                                                |

`GenericBackpackGroup`: `id`, `course`, `category?` (1 a 8, punto de color) e `items`. `GenericBackpackItem`: `id`, `label` y `quantity?` (1 por defecto). Las materias sin ítems no se listan.

| Output            | Tipo                | Descripción                                            |
| ----------------- | ------------------- | ------------------------------------------------------ |
| `actionClicked`   | `void`              | Se activó la acción «ver todo».                        |
| `sizeChange`      | `GenericWidgetSize` | Se eligió un tamaño en «Cambiar tamaño».               |
| `resizeRequested` | `void`              | **Obsoleto**: usá `sizeChange`. Se emite junto con él. |
| `removed`         | `void`              | Se eligió «Quitar widget».                             |
