# generic-type-card

Tarjeta grande para elegir entre opciones que necesitan una explicación (por ejemplo el tipo de desafío antes de completar el formulario). Es un botón con `aria-pressed`; agrupala dentro de un contenedor con la clase `tpi-type-pick` para la grilla de dos columnas.

## Cuándo usarlo

- Versión anterior de las tarjetas de opción.

## Alternativas

- [`generic-option-cards`](../option-cards/option-cards.md): preferí este en código nuevo.

## API

| Nombre        | Tipo                 | Default    |
| ------------- | -------------------- | ---------- |
| `title`       | `string` (requerido) | —          |
| `description` | `string`             | `''`       |
| `selected`    | `boolean`            | `false`    |
| `disabled`    | `boolean`            | `false`    |
| `actionLabel` | `string`             | `'Elegir'` |
| `picked`      | output `void`        | —          |

## Slots

- `[icon]`: ícono de línea dentro de la caja (por ejemplo un `<svg class="tpi-icon">`).

## Uso

```html
<div class="tpi-type-pick">
  <generic-type-card
    title="Desafío práctico"
    description="Código corregido con pruebas automáticas."
    [selected]="type() === 'practice'"
    (picked)="type.set('practice')"
  >
    <svg icon class="tpi-icon" viewBox="0 0 24 24" aria-hidden="true">
      <path d="m16 18 6-6-6-6" />
      <path d="m8 6-6 6 6 6" />
    </svg>
  </generic-type-card>
</div>
```
