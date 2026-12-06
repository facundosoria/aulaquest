# generic-switch

Interruptor on/off. Ideal para tema, flags y preferencias.

## Cuándo usarlo

- Sí/no que se aplica al instante (tema, preferencias).

## Alternativas

- [`generic-checkbox`](../checkbox/checkbox.md): una opción que se confirma al enviar.

## API

| Nombre     | Tipo              | Default |
| ---------- | ----------------- | ------- |
| `label`    | `string`          | `''`    |
| `hint`     | `string`          | `''`    |
| `disabled` | `boolean`         | `false` |
| `checked`  | `boolean` (model) | `false` |

## Uso

```html
<generic-switch label="Tema oscuro" [(checked)]="dark" />
```
