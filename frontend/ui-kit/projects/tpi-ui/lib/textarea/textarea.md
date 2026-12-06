# generic-textarea

Área de texto genérica con `[(value)]` y contador de caracteres opcional.

El contador `{usado}/{maxLength}` solo se muestra cuando `showCount` está en `true` y `maxLength` tiene un valor definido.

El texto que lee el lector de pantalla se puede traducir con `countLabel`: `{used}` se reemplaza por los caracteres usados y `{max}` por `maxLength` (si falta un marcador, no se agrega). El texto visible `usado/max` es numérico y no cambia.

`resize` define en qué direcciones se puede arrastrar la esquina. Con `'none'` el alto queda fijo, útil dentro de un drawer o de un panel con acciones al pie. El default `'vertical'` viene de la hoja de estilos (no es un estilo inline), así que una regla del consumidor sobre el textarea sigue funcionando hasta que migre a este input. Con `'both'` el control no pasa de `max-width: 100%`.

## Cuándo usarlo

- Texto largo en un formulario.

## Alternativas

- [`generic-input`](../input/input.md): una línea.

## API

| Nombre           | Tipo                             | Default                        |
| ---------------- | -------------------------------- | ------------------------------ |
| `label`          | `string`                         | `''`                           |
| `hint`           | `string`                         | `''`                           |
| `labelInfo`      | `string`                         | `''`                           |
| `labelInfoLabel` | `string`                         | `'Más información sobre'`      |
| `error`          | `string`                         | `''`                           |
| `required`       | `boolean`                        | `false`                        |
| `showCount`      | `boolean`                        | `false`                        |
| `maxLength`      | `number \| undefined`            | `undefined`                    |
| `placeholder`    | `string`                         | `''`                           |
| `disabled`       | `boolean`                        | `false`                        |
| `rows`           | `number`                         | `4`                            |
| `resize`         | `'none' \| 'vertical' \| 'both'` | `'vertical'`                   |
| `value`          | `string` (model)                 | `''`                           |
| `countLabel`     | `string`                         | `'{used} de {max} caracteres'` |

## Uso

```html
<!-- Alto fijo dentro de un drawer o un panel con acciones al pie -->
<generic-textarea label="Consigna" resize="none" [(value)]="brief" />

<generic-textarea
  label="Comentario"
  placeholder="Escribí tu opinión..."
  [showCount]="true"
  [maxLength]="280"
  [(value)]="comment"
/>

<generic-textarea
  [showCount]="true"
  [maxLength]="280"
  countLabel="{used} of {max} characters"
  [(value)]="comment"
/>
```

## Información junto a la etiqueta

Con `labelInfo` aparece un ícono de información pegado a la etiqueta; su texto se muestra en un tooltip y queda enlazado al control con `aria-describedby`. `hint` sigue siendo el texto fijo debajo del campo. Detalles en [`generic-label-info`](../label-info/label-info.md).

```html
<generic-textarea label="Puntaje" labelInfo="Puntos que suma el desafío." />
```
