# generic-widget

Contenedor común de los widgets del home de alumnos: título, subtítulo opcional, menú ⋮ (solo el ícono, sin caja) con «Cambiar tamaño» y «Quitar widget», contenido proyectado y una acción opcional para ver el detalle («Ver calificaciones»).

La acción cambia con el tamaño: en `mini` es la primera entrada del menú ⋮; en `medium` y `large` es un botón en el encabezado, con el ⋮ a su derecha.

Es presentacional: solo informa lo que pidió la persona usuaria. Quien lo consume decide cómo se elige el nuevo tamaño y actualiza `size`.

## Cuándo usarlo

- Como base de cada widget de la grilla «Mi resumen» (`generic-widget-grid`).
- Para cualquier bloque de resumen que se pueda quitar o redimensionar.

## Alternativas

- `generic-card`: si no necesitás menú ni título propio.
- `generic-section-card`: para secciones fijas de una página.

## API

| Input         | Tipo                            | Default                       | Descripción                                                                                                                                               |
| ------------- | ------------------------------- | ----------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `title`       | `string` (requerido)            | —                             | Título visible; también nombra el botón ⋮.                                                                                                                |
| `subtitle`    | `string`                        | `''`                          | Línea opcional bajo el título.                                                                                                                            |
| `size`        | `'mini' \| 'medium' \| 'large'` | `'mini'`                      | Tamaño del widget; se refleja en `data-size`.                                                                                                             |
| `resizable`   | `boolean`                       | `true`                        | Muestra la entrada «Cambiar tamaño».                                                                                                                      |
| `sizes`       | `GenericWidgetSize[]`           | `['mini', 'medium', 'large']` | Tamaños que ofrece «Cambiar tamaño»; el actual lleva una tilde. Vacío oculta la entrada.                                                                  |
| `removable`   | `boolean`                       | `true`                        | Muestra la entrada «Quitar widget».                                                                                                                       |
| `actionLabel` | `string`                        | `''`                          | Texto de la acción («Ver calificaciones»). Vacío la oculta. En `mini` es la primera entrada del menú ⋮; en `medium` y `large`, un botón en el encabezado. |
| `showAction`  | `boolean`                       | `true`                        | Muestra la acción «ver todo» (botón del encabezado, o primera entrada del menú en `mini`).                                                                |
| `showMenu`    | `boolean`                       | `true`                        | Muestra el menú ⋮.                                                                                                                                        |
| `labels`      | `Partial<GenericWidgetLabels>`  | `{}`                          | Reemplaza los textos por defecto (menú, resize, remove).                                                                                                  |

| Output            | Tipo                | Descripción                                                                                            |
| ----------------- | ------------------- | ------------------------------------------------------------------------------------------------------ |
| `sizeChange`      | `GenericWidgetSize` | Se eligió un tamaño en «Cambiar tamaño». El widget no se redimensiona solo: la app lo aplica a `size`. |
| `resizeRequested` | `void`              | **Obsoleto**: usá `sizeChange`. Se emite junto con él, sin valor.                                      |
| `actionClicked`   | `void`              | Se activó la acción (entrada del menú o botón del encabezado).                                         |
| `removed`         | `void`              | Se eligió «Quitar widget».                                                                             |

Si `resizable` y `removable` son `false`, el menú no se renderiza.

## Uso

```html
<generic-widget
  title="Calificaciones"
  size="mini"
  actionLabel="Ver calificaciones"
  (actionClicked)="openGrades()"
  (sizeChange)="size.set($event)"
  (removed)="remove()"
>
  <p>Parcial de normalización · 95 / 100</p>
</generic-widget>
```

`headingLevel` define el nivel semántico del título (2–6). `scrollable` es `false` por defecto para evitar paradas de tabulación innecesarias; activalo cuando el contenido proyectado pueda desbordar y necesite desplazamiento con teclado.

El cuerpo conserva el límite de altura de `size` y el desplazamiento en todos los casos. `scrollable` solo agrega una parada de teclado y el nombre accesible de la región; activalo cuando el contenido pueda desbordar y necesite desplazamiento con teclado. El límite se puede personalizar con `--widget-body-max-height`.
