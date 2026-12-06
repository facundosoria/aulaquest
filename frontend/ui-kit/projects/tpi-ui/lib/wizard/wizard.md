# generic-wizard

Flujo de varios pasos sobre [`generic-stepper`](../stepper/stepper.md). Cada paso es un `generic-wizard-step` con contenido proyectado; solo se renderiza el paso activo. El wizard no envía nada: emite `next`, `back` y `finish` para que el host guarde o envíe.

## Cuándo usarlo

- Altas o configuraciones largas partidas en pasos con validación por paso.

## Alternativas

- [`generic-stepper`](../stepper/stepper.md): solo muestra dónde está la persona.
- [`generic-tabs`](../tabs/tabs.md): vistas sin orden.

## API

### generic-wizard

| Nombre         | Tipo                                 | Default                        |
| -------------- | ------------------------------------ | ------------------------------ |
| `currentIndex` | `model<number>`                      | `0`                            |
| `linear`       | `boolean`                            | `true`                         |
| `orientation`  | `'horizontal' \| 'vertical'`         | `'horizontal'`                 |
| `ariaLabel`    | `string`                             | `'Asistente'`                  |
| `backLabel`    | `string`                             | `'Atrás'`                      |
| `nextLabel`    | `string`                             | `'Siguiente'`                  |
| `finishLabel`  | `string`                             | `'Finalizar'`                  |
| `announce`     | `(position, total, label) => string` | `Paso {n} de {total}: {label}` |
| `next`         | output `GenericWizardEvent`          | —                              |
| `back`         | output `GenericWizardEvent`          | —                              |
| `finish`       | output `GenericWizardEvent`          | —                              |

### generic-wizard-step

| Nombre        | Tipo      | Default   |
| ------------- | --------- | --------- |
| `id`          | `string`  | requerido |
| `label`       | `string`  | requerido |
| `description` | `string`  | `''`      |
| `valid`       | `boolean` | `true`    |

En modo `linear`, un paso inválido deshabilita Siguiente y bloquea los pasos posteriores en el stepper. `finish` solo se emite desde el último paso si es válido. Al cambiar de paso se anuncia el cambio y el foco pasa al panel.

## Uso

```html
<generic-wizard [(currentIndex)]="step" (finish)="save()">
  <generic-wizard-step id="account" label="Cuenta" [valid]="accountForm.valid">
    ...
  </generic-wizard-step>
  <generic-wizard-step id="review" label="Revisión">...</generic-wizard-step>
</generic-wizard>
```
