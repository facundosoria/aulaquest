# generic-form-field

Envuelve un control de formulario con etiqueta, ayuda, error y marcador de obligatorio, y conecta por vos los atributos de accesibilidad.

```html
<generic-form-field label="Email" hint="We never share it" [error]="emailError()" [required]="true">
  <input class="tpi-control" type="email" />
</generic-form-field>
```

## Entradas

| Input      | Tipo      | Default | Descripción                                                                |
| ---------- | --------- | ------- | -------------------------------------------------------------------------- |
| `label`    | `string`  | `''`    | Etiqueta visible. Sin ella el control necesita su propio nombre accesible. |
| `hint`     | `string`  | `''`    | Texto de ayuda vinculado mediante `aria-describedby`.                      |
| `error`    | `string`  | `''`    | Texto de error; pone `aria-invalid="true"` en el control.                  |
| `required` | `boolean` | `false` | Agrega el marcador de obligatorio a la etiqueta y `aria-required`.         |

## Comportamiento

- Proyectá un solo control: un `input`, `select` o `textarea` nativo, o un elemento con el rol `combobox`, `textbox`, `spinbutton`, `slider` o `switch`. Se conecta la primera coincidencia.
- El control recibe un `id` si no tiene, y la etiqueta apunta a él con `for`.
- Los ids de la ayuda y del error se fusionan en el `aria-describedby` del control; los ids que definas vos se conservan.
- `aria-invalid` y `aria-required` solo se agregan cuando el control no los define, y se quitan de nuevo cuando ya no hacen falta. Un atributo `required` nativo no se toca.
- El área de mensajes es una región en vivo educada (`aria-live="polite"`), así un error nuevo se anuncia sin mover el foco. Combinalo con `focusFirstInvalid` al enviar.
- Los controles `generic-*` del kit ya incluyen etiqueta, ayuda y error; usá este wrapper para controles nativos y widgets propios.

Los estilos usan las clases compartidas `tpi-field`, `tpi-req`, `tpi-err` y `tpi-hint`, por lo que siguen los tokens del tema.
