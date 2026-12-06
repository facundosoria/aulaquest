# generic-card

Superficie con el borde, el radio y la sombra del rediseño; en arcade suma los remaches en las esquinas.

## Cuándo usarlo

- Superficie base para agrupar contenido.

## Alternativas

- [`generic-content-card`](../content-card/content-card.md): un ítem de listado ya armado.
- [`generic-disclosure`](../disclosure/disclosure.md): una sección plegable.

## API

| Nombre         | Tipo                                                                  | Default  |
| -------------- | --------------------------------------------------------------------- | -------- |
| `emphasis`     | `'none' \| 'danger'`                                                  | `'none'` |
| `padding`      | `'none' \| 'sm' \| 'md'`                                              | `'md'`   |
| `fill`         | `boolean`                                                             | `false`  |
| `outlineColor` | `'primary' \| 'secondary' \| 'gold' \| 'success' \| 'danger' \| null` | `null`   |
| `topAccent`    | `'primary' \| 'secondary' \| 'gold' \| 'success' \| 'danger' \| null` | `null`   |

`emphasis="danger"` pinta el borde con `--accent-danger` para las zonas destructivas
(cerrar sesión, desvincular una cuenta, borrar datos). Funciona en arcade y en sober,
en claro y en oscuro, y supera 3:1 de contraste no textual contra `--bg-surface` y
`--bg-app` en los cuatro casos.

El borde es solo decorativo: el riesgo lo comunican el título de la tarjeta y su botón
destructivo, así que la tarjeta no agrega `role="alert"` ni `aria-live`.

`fill` estira la tarjeta dibujada (borde, fondo y padding) hasta el alto de la celda de grid o
flex donde está, para que varias tarjetas lado a lado queden del mismo alto. Funciona en un grid
y en una fila flex, aunque el contenedor no tenga un alto fijo: la tarjeta se estira
(`align-self: stretch`) hasta la más alta de la fila, sin cambiar su ancho. Sin `fill` la tarjeta
mide lo que mide su contenido.

`stack` apila el contenido en columna (`display: flex; flex-direction: column`), de modo que un hijo puede ocupar el alto que sobra, como un [`generic-empty-state`](../empty-state/empty-state.md) con `appearance="plain"` dentro de una tarjeta con `fill`. Es opt-in (default `false`) porque cambia cómo fluye el contenido: lo que iba en línea deja de correr en una línea y los márgenes verticales dejan de colapsar. `fill` por sí solo no lo hace.

`outlineColor` pinta el borde con un acento del tema (`--accent-<nombre>-fill`) y `topAccent` agrega una franja gruesa arriba (`aria-hidden`). Solo admiten los nombres de acento del kit, no CSS arbitrario, así siguen los cuatro temas. Ambos son decorativos: no comunican nada por sí solos, así que el título de la tarjeta (p. ej. el de un post) sigue siendo su nombre accesible y el dato que representa el color (cohorte, estado) tiene que estar también en texto. `emphasis="danger"` tiene prioridad sobre `outlineColor`. Combinados con `fill`, la superficie interna llena el alto del host para layouts de igual altura; el foco de los controles internos no se recorta porque la tarjeta no usa `overflow: hidden`.

## Uso

```html
<generic-card padding="sm">
  <generic-title [level]="2">Métrica</generic-title>
</generic-card>

<generic-card fill outlineColor="success" topAccent="success">
  <generic-title [level]="2">Cohorte 2026</generic-title>
</generic-card>

<generic-card emphasis="danger">
  <generic-title [level]="2">Seguridad y sesión</generic-title>
  <generic-button tone="danger">Cerrar sesión</generic-button>
</generic-card>
```
