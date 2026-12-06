# generic-radio-group

Grupo de radios nativos con `[(value)]`, soporta descripción por opción y opciones deshabilitadas.

Cuando se define `label`, las opciones se agrupan dentro de un `<fieldset>`/`<legend>` para accesibilidad.

## Cuándo usarlo

- Una opción entre pocas en un formulario.

## Alternativas

- [`generic-select`](../select/select.md): muchas opciones.
- [`generic-option-cards`](../option-cards/option-cards.md): opciones con explicación.
- [`generic-segmented`](../segmented/segmented.md): filtros chicos.

## API

| Nombre        | Tipo                               | Default      |
| ------------- | ---------------------------------- | ------------ |
| `name`        | `string` (requerido)               | —            |
| `options`     | `GenericRadioOption[]` (requerido) | —            |
| `label`       | `string`                           | `''`         |
| `error`       | `string`                           | `''`         |
| `required`    | `boolean`                          | `false`      |
| `orientation` | `'vertical' \| 'horizontal'`       | `'vertical'` |
| `value`       | `string \| undefined` (model)      | `undefined`  |

## Uso

```html
<generic-radio-group
  name="plan"
  label="Elegí tu plan"
  [options]="[
    { value: 'free', label: 'Gratis' },
    { value: 'pro', label: 'Pro', description: 'Acceso completo' },
    { value: 'team', label: 'Equipo', disabled: true }
  ]"
  [(value)]="selectedPlan"
/>
```

## Orientación horizontal

`orientation="horizontal"` pone las opciones en fila, por ejemplo una pregunta de sí o no en una banda compacta. Cuando no entran en el ancho disponible bajan a la línea siguiente, así que no hay scroll horizontal a 320 px ni con zoom al 200 %. Las flechas siguen moviendo la selección como en cualquier grupo de radios nativos, y el error queda en su propia línea debajo.

```html
<generic-radio-group
  name="restart"
  label="¿Reiniciar la oferta?"
  orientation="horizontal"
  [options]="[
    { value: 'yes', label: 'Sí' },
    { value: 'no', label: 'No' }
  ]"
  [(value)]="restart"
/>
```

Cada opción puede incluir `icon` (`GenericIconName` o `{ kind: 'image'; src: string }`). El icono es decorativo. Las opciones deshabilitadas pueden incluir `disabledReason`, que se muestra debajo de la descripción y se asocia al radio mediante `aria-describedby`.
