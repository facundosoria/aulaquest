# Soporte de Signal Forms

Los controles de valor del kit funcionan con los Signal Forms de Angular (`@angular/forms/signals`) mediante la directiva `FormField`. El contrato existente de `value` / `valueChange` (y `checked` / `checkedChange`) no cambia, así que los controles siguen funcionando sin ningún formulario.

```ts
import { form, FormField, required } from '@angular/forms/signals';

readonly model = signal({ name: '', accepted: false });
readonly f = form(this.model, path => required(path.name));
```

```html
<generic-input label="Name" [formField]="f.name" />
<generic-checkbox label="I accept" [formField]="f.accepted" />
```

## Controles soportados

| Control                                                                                                                | Modelo del campo         |
| ---------------------------------------------------------------------------------------------------------------------- | ------------------------ |
| `generic-input`, `generic-textarea`, `generic-select`, `generic-search-field`, `generic-mention-input`                 | `value` (texto)          |
| `generic-markdown-editor`, `generic-color-field`, `generic-otp-input`, `generic-icon-picker`, `generic-palette-picker` | `value` (texto)          |
| `generic-date-field`, `generic-time-field`, `generic-date-time-field`                                                  | `value` (texto ISO)      |
| `generic-radio-group`, `generic-segmented`, `generic-chip-select`, `generic-option-cards`, `generic-combobox` (simple) | `value` (texto)          |
| `generic-multiple-choice`                                                                                              | `value` (texto o `null`) |
| `generic-tag-input`, `generic-filter-chips` (con `multiple`)                                                           | `value` (`string[]`)     |
| `generic-star-rating`, `generic-slider`                                                                                | `value` (número)         |
| `generic-checkbox`, `generic-switch`                                                                                   | `checked` (booleano)     |

## Cómo funciona

Signal Forms vincula un control que expone un `model()` llamado `value` (o `checked` en un checkbox) y, opcionalmente, inputs con el nombre del estado del campo y un output `touch`. El soporte es aditivo:

- **`touch`**: todos los controles listados emiten `touch` cuando el foco sale del control completo (no cuando pasa entre sus partes, como las dos listas de `generic-time-field`). Eso marca el campo como touched.
- **`disabled`**: las reglas `disabled()` llegan al input `disabled` de cada control. `generic-radio-group`, `generic-segmented` y `generic-option-cards` ganaron ese input (por defecto `false`) y deshabilitan todas sus opciones.
- **`readonly`**: `generic-input` y `generic-textarea` ganaron el input `readonly` (por defecto `false`), que pone el atributo nativo. Las reglas `readonly()` llegan ahí.
- **`required`, `name`, `min`, `max`, `maxLength`**: llegan a los controles que ya tenían un input con ese nombre. `min` y `max` de `generic-date-field`, `generic-date-time-field`, `generic-star-rating` (`max`) y `generic-slider` (`min` y `max`, con 0 y 100 por defecto) aceptan `undefined` (se lee como sin límite), porque un campo sin esa regla envía `undefined`.
- **Estado del campo**: los controles con visualización de error (`generic-input`, `generic-textarea`, `generic-select`, `generic-checkbox`, `generic-date-field`, `generic-time-field`, `generic-date-time-field`, `generic-color-field`, `generic-otp-input`, `generic-tag-input`, `generic-markdown-editor` y `generic-radio-group`) ganaron los inputs `errors`, `invalid` y `touched`, que `[formField]` vincula solo:
  - Con el campo touched, el control muestra el primer `message` de `errors` y se marca inválido (`aria-invalid`, `aria-describedby`).
  - Si el error no tiene `message` (por ejemplo `required()` sin texto), el control igual se marca inválido pero no muestra texto.
  - Antes de que el campo sea touched no se muestra nada, así no aparecen errores sobre un formulario que el usuario todavía no tocó.
  - El input `error` existente sigue mandando: si lo pasás, gana sobre el mensaje del campo.
  - Fuera de un formulario, los tres inputs nuevos valen `[]`, `false` y `false`, así que no cambia nada.

Hay un tipo exportado, `GenericFieldError` (`{ message?: string }`), para quien necesite tiparlos.

## Notas

- El kit no importa `@angular/forms`: sigue siendo un peer opcional, usado solo por tu aplicación.
- `generic-radio-group`, `generic-option-cards` y `generic-multiple-choice` agrupan radios nativos. En un template con `[formField]` no se puede poner el atributo `name` (Angular lo rechaza, NG8022); el campo lo aporta solo.
- Para marcar todos los errores a la vez (por ejemplo al enviar) usá `markAsTouched()` del campo o `submit()`.

## Límites conocidos

- **`generic-combobox`** con `multiple` usa el modelo `values`, que no es el `value` que espera el contrato: solo funciona la selección simple.
- **`generic-date-range-picker`** (`start` / `end`), **`generic-file-upload`** y **`generic-file-modal`** (`files`), **`generic-filter`**, **`generic-filter-bar`**, **`generic-survey`** y **`generic-carousel`** no representan un valor único de un campo, así que no tienen sentido como control de `[formField]`.
- **`generic-form-field`** es un contenedor, no un control: el estado del campo se pasa al control que envuelve.
- **`readonly`** solo llega a `generic-input` y `generic-textarea` (y a `generic-star-rating`, que ya lo tenía). Los demás controles no tienen un modo de solo lectura.
- **`minLength`**: `generic-input` expone `minlength` / `maxlength` en minúsculas, así que las reglas `minLength()` / `maxLength()` no llegan solas; `generic-textarea` y `generic-markdown-editor` sí reciben `maxLength`.
- El estado del campo (`errors`, `invalid`, `touched`) solo se refleja en los controles listados arriba; los demás (`generic-switch`, `generic-segmented`, `generic-chip-select`, ...) no tienen un texto de error propio. Mostrá el error con `generic-form-field` o con un mensaje propio.
