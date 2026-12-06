# generic-item-tile

Ítem del inventario: dibujo proyectado, cantidad y una marca según dónde se equipa. Con cantidad 0 queda apagado.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Ítem del inventario con cantidad.

## Alternativas

- [`generic-item-slot`](../item-slot/item-slot.md): dónde se equipa.

## API

| Nombre     | Tipo                                   | Default     |
| ---------- | -------------------------------------- | ----------- |
| `label`    | `string` (requerido)                   | —           |
| `quantity` | `number`                               | `1`         |
| `scope`    | `general \| practice \| theory \| llm` | `'general'` |
| `size`     | `'md' \| 'lg'`                         | `'md'`      |
| `selected` | `boolean`                              | `false`     |
| `picked`   | output `void`                          | —           |

`size="lg"` agranda la ficha una cuarta parte (de 52 a 65 px). El arte, la marca de alcance y la
insignia de cantidad crecen en la misma proporción (×1,25) y no se desbordan; `md`, el default, no
cambia. La clase va en el propio botón, no en un ancestro, así una copia de la ficha (por ejemplo
la que flota al arrastrar con `cdkDrag`, que cuelga de `<body>`) conserva el tamaño. El arte
proyectado (`generic-item-icon`) se agranda con `zoom`: si su `size` es 30 px, en `lg` se ve de
unos 37 px.

Ojo con el nombre: `size` de la ficha y de la ranura es un tamaño con nombre (`'md' | 'lg'`), y no
tiene relación con el `size` en píxeles de `generic-item-icon`, que sigue decidiendo el tamaño del arte
proyectado (30 px es lo habitual en una ficha).

## Marca de alcance

La marca de la esquina tiene un color y además una forma por alcance, así que no depende solo del color (WCAG 1.4.1) y
se distingue con cualquier tipo de daltonismo:

| `scope`    | Forma     | Color                   |
| ---------- | --------- | ----------------------- |
| `general`  | círculo   | `--accent-gold-fill`    |
| `practice` | cuadrado  | `--accent-danger-fill`  |
| `theory`   | triángulo | `--accent-primary`      |
| `llm`      | rombo     | `--accent-success-fill` |

Cada color llega a 3:1 o más contra `--bg-surface-alt` en arcade y sober, claro y oscuro, neon y modo daltónico. En `forced-colors: active` tanto la marca de la esquina como `.tpi-scope-dot` conservan su forma con relleno `CanvasText` (`forced-color-adjust: none`).
Para una leyenda con las mismas formas, usá `.tpi-scope-dot` con la clase del alcance:

```html
<ul class="tpi-scope-legend">
  <li><span class="tpi-scope-dot tpi-scope-general" aria-hidden="true"></span> General</li>
  <li><span class="tpi-scope-dot tpi-scope-practice" aria-hidden="true"></span> Práctica</li>
  <li><span class="tpi-scope-dot tpi-scope-theory" aria-hidden="true"></span> Teoría</li>
  <li><span class="tpi-scope-dot tpi-scope-llm" aria-hidden="true"></span> IA</li>
</ul>
```

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre          | Tipo     | Default         |
| --------------- | -------- | --------------- |
| `quantityLabel` | `string` | `'disponibles'` |
| `scopeLabel`    | `string` | `''`            |

`scopeLabel` es el nombre traducido del alcance y se lee entre el nombre y la cantidad: con
`scopeLabel="alcance práctica"` el lector anuncia "Escudo rúnico, alcance práctica, 2 disponibles". Vacío (el
default) no cambia el nombre accesible actual.

## Uso

```html
<generic-item-tile
  label="Escudo rúnico"
  [quantity]="2"
  scope="practice"
  [selected]="pick === 'lab'"
  (picked)="pick = 'lab'"
>
  <generic-item-icon kind="shield" [tier]="2" />
</generic-item-tile>
```
