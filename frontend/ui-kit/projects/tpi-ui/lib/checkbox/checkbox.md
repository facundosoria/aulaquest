# generic-checkbox

Checkbox arcade. El tilde es CSS, sin íconos externos.

## Cuándo usarlo

- Marcar opciones independientes o aceptar algo antes de enviar.

## Alternativas

- [`generic-switch`](../switch/switch.md): un sí/no que se aplica al instante.
- [`generic-radio-group`](../radio-group/radio-group.md): una sola opción entre varias.

## API

| Nombre        | Tipo              | Default |
| ------------- | ----------------- | ------- |
| `label`       | `string`          | `''`    |
| `labelHidden` | `boolean`         | `false` |
| `description` | `string`          | `''`    |
| `error`       | `string`          | `''`    |
| `disabled`    | `boolean`         | `false` |
| `checked`     | `boolean` (model) | `false` |

## Uso

```html
<generic-checkbox label="Acepto el reglamento" [(checked)]="ok" />
```

## Etiqueta oculta

`labelHidden` oculta `label` solo visualmente: sigue disponible para lectores de pantalla como nombre accesible. Usalo cuando el texto visible ya lo da otro lado, por ejemplo una grilla de checkboxes con un encabezado de columna o la fila de una tabla que ya muestra el nombre.

`description` no se oculta con `labelHidden`: queda visible sin el título arriba. Con `labelHidden` evitá `description`, o usala solo si funciona como texto autónomo.

```html
<generic-checkbox label="Seleccionar a Ana" labelHidden [(checked)]="sel" />
```
