# generic-icon-picker

Grilla para elegir una opción de un conjunto cerrado, cada una con una vista previa grande propia (un render 3D, un sprite de ítem, un ícono). Es un grupo de radios de WAI-ARIA: un solo tab stop, las flechas mueven y seleccionan.

## Cuándo usarlo

- Elegir el ícono o la ilustración de un nodo, una oferta o un desafío entre pocas opciones visuales.

## Alternativas

- [`generic-option-cards`](../option-cards/option-cards.md): opciones con título y descripción.
- [`generic-segmented`](../segmented/segmented.md): pocas opciones de texto en una fila.

## API

| Nombre     | Tipo                        | Default |
| ---------- | --------------------------- | ------- |
| `label`    | `string` (requerido)        | —       |
| `options`  | `GenericIconPickerOption[]` | `[]`    |
| `value`    | `string` (model)            | `''`    |
| `disabled` | `boolean`                   | `false` |

`GenericIconPickerOption` es `{ value: string; label: string; disabled?: boolean }`. La vista previa se proyecta con `<ng-template genericIconPickerPreview let-option let-selected="selected">`; sin plantilla se dibuja el `label` como texto. El tamaño mínimo de cada celda se ajusta con `--icon-picker-size` (88px por defecto).

## Accesibilidad

- `role="radiogroup"` con el nombre de `label`; cada opción es un `role="radio"` con `aria-checked` y su `label` como nombre accesible y `title`. La vista previa es decorativa (`aria-hidden`).
- Un solo tab stop (la opción elegida o, si no hay, la primera habilitada). Flechas mueven foco y selección (con vuelta al inicio/fin), `Inicio`/`Fin` saltan a los extremos, las deshabilitadas se saltean.
- La selección no depende solo del color: borde más grueso, fondo teñido y una marca de check.
- Foco visible con el anillo del kit. Una opción `disabled` queda visible pero no seleccionable.

## Uso

```html
<generic-icon-picker label="Ícono del desafío" [options]="icons" [(value)]="icon">
  <ng-template genericIconPickerPreview let-option>
    <generic-item-icon [kind]="option.value" [size]="48" />
  </ng-template>
</generic-icon-picker>
```

```ts
icons: GenericIconPickerOption[] = [
  { value: 'trophy', label: 'Trofeo' },
  { value: 'shield', label: 'Escudo' },
  { value: 'fire', label: 'Fuego' },
];
```
