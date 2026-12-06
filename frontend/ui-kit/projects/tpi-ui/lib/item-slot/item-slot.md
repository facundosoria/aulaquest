# generic-item-slot

Ranura de equipamiento con cuatro estados: libre, lista (acepta el ítem elegido), apagada (no lo acepta) y ocupada (con botón para sacar).

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Ranura de equipamiento.

## Alternativas

- [`generic-item-tile`](../item-tile/item-tile.md): un ítem del inventario.

## API

| Nombre      | Tipo                              | Default   |
| ----------- | --------------------------------- | --------- |
| `state`     | `empty \| ready \| off \| filled` | `'empty'` |
| `label`     | `string` (requerido)              | —         |
| `readonly`  | `boolean`                         | `false`   |
| `size`      | `'md' \| 'lg'`                    | `'md'`    |
| `removable` | `boolean`                         | `true`    |
| `placed`    | output `void`                     | —         |
| `removed`   | output `void`                     | —         |

`readonly` dibuja la ranura como elemento no interactivo (`role="img"` con el `label`): sin «+»,
sin botón de quitar y fuera del orden de Tab; en `filled` muestra el contenido proyectado. Sirve
para vistas de solo lectura de la mochila. `removable="false"` oculta el botón de quitar de una
ranura `filled` (la ranura conserva `role="group"` y su `label`) para que la acción de quitar viva
en el contenido proyectado; `removed` no se emite.

`size="lg"` dibuja la ranura de 72 px con borde de 2 px (y radio de 12 px en Sober, la apariencia del
diseño); `md`, el default, mide 60 px como siempre. Todo lo de adentro crece en la misma proporción
(×1,2): el «+», el botón de quitar y el arte proyectado. La clase va en el propio elemento de la
ranura, no en un ancestro, así una copia suya (por ejemplo la que flota al arrastrar con `cdkDrag`)
conserva el tamaño. El arte proyectado (`generic-item-icon`) se agranda con `zoom`: si su `size` ya
es 36 px, en `lg` se ve de unos 43 px.

Ojo con el nombre: `size` de la ranura y de la ficha es un tamaño con nombre (`'md' | 'lg'`), y no
tiene relación con el `size` en píxeles de `generic-item-icon`, que sigue decidiendo el tamaño del arte
proyectado (36 px es lo habitual en una ranura).

## Borde punteado y cursor

El marco de una ranura que no tiene nada (libre, lista o apagada, también en `readonly`) no lo dibuja
el navegador: el borde `dashed` nativo tiene guiones largos y huecos anchos. Lo dibuja un `<svg>`
sobre el borde con guiones de 6 px y huecos de 6 px a lo largo del marco, a 72 px (el tamaño del
diseño). Sigue el ancho y el radio del marco, y el color del estado: `ready` lo pinta con
`--border-highlight`. En un tamaño más chico los guiones se achican un poco, porque el patrón siempre
cierra parejo (22 guiones). En alto contraste el trazo usa `CanvasText` (y `Highlight` en `ready`), así
no desaparece. El `<svg>` es decorativo (`aria-hidden`): el nombre accesible no cambia.

El patrón arranca en la esquina superior izquierda y **no queda centrado en cada lado**: cada lado
con su esquina mide 5,5 períodos, así que el patrón se corre medio período de un lado al siguiente, y
si en un lado cae un guion o un hueco depende del tamaño y del radio (Sober, Arcade). A 72 px en Sober
es el mismo marco que hoy dibuja el front.

Un botón de ranura que no está deshabilitado muestra la mano; `off` (deshabilitado) muestra la flecha.
Ojo: en `empty` el kit no emite `placed` (solo lo hace en `ready`); la mano avisa que la ranura se
puede tocar, y quien la usa decide qué hace ese toque, por ejemplo desde un `(click)` en el host.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre        | Tipo     | Default    |
| ------------- | -------- | ---------- |
| `removeLabel` | `string` | `'Sacar:'` |

## Uso

```html
<generic-item-slot state="filled" label="Escudo rúnico" (removed)="unequip(0)">
  <generic-item-icon kind="shield" [tier]="2" />
</generic-item-slot>
<generic-item-slot
  [state]="picking ? 'ready' : 'empty'"
  label="Ranura libre de Prácticos"
  (placed)="equip(1)"
/>

<!-- vistazo de solo lectura -->
<generic-item-slot state="filled" label="Escudo rúnico" [readonly]="true">
  <generic-item-icon kind="shield" [tier]="2" />
</generic-item-slot>
<!-- quitar desde el contenido proyectado -->
<generic-item-slot state="filled" label="Escudo rúnico" [removable]="false">
  <generic-item-icon kind="shield" [tier]="2" />
</generic-item-slot>
```
