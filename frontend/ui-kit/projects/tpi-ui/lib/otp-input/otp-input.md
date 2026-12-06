# GenericOtpInput

Use `<generic-otp-input>` for a numeric one-time verification code. The component is presentational and never verifies or transmits the code.

```html
<generic-otp-input
  label="Código de verificación"
  [length]="6"
  [(value)]="code"
  [disabled]="submitting"
  [error]="codeError"
  [success]="verified"
  (completed)="onCodeComplete($event)"
/>
```

`value` is a string model. `completed` emits when all digits are present and again only if the complete code changes. Empty boxes are not part of `value`: a code with gaps is emitted compacted (`1 _ 3 4` is `'134'`) and a value set from outside fills the boxes from the left. The first field accepts one-time-code autofill and full-code paste; arrow keys and Backspace move between fields. Error text is announced and referenced by all fields.

El nombre accesible de cada dígito es `Dígito N de M` por defecto; pasá `[digitLabel]="(n, total) => ..."` para traducirlo.

## Cuándo usarlo

- Código numérico de verificación.

## Alternativas

- [`generic-input`](../input/input.md): texto libre.
