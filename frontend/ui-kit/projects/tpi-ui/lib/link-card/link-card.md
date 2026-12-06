# generic-link-card

Tarjeta compacta de navegación, un `<button type="button">` nativo: ícono, título, meta ("· Línea 12"), una pista que aparece al pasar el mouse o con el foco del teclado, e íconos al final. Emite `activate`; la navegación la resuelve quien la usa.

## Cuándo usarlo

- Enlazar a un archivo, línea o comentario desde un texto (por ejemplo, la explicación de una rúbrica que apunta a un comentario de código).

## Alternativas

- [`generic-list-item`](../list-item/list-item.md): filas de una lista.
- [`generic-button`](../button/button.md): acciones simples.

## API

| Nombre          | Tipo                 | Default                   |
| --------------- | -------------------- | ------------------------- |
| `title`         | `string` (requerido) | —                         |
| `meta`          | `string`             | `''`                      |
| `hint`          | `string`             | `''`                      |
| `icon`          | `GenericIconName`    | `'terminal'`              |
| `trailingIcons` | `GenericIconName[]`  | `['chat', 'arrow-right']` |
| `ariaLabel`     | `string`             | `''`                      |
| `maxWidth`      | `string`             | —                         |
| `disabled`      | `boolean`            | `false`                   |
| `(activate)`    | `void`               | —                         |

- Nombre accesible: `ariaLabel`; si está vacío, "título, meta, pista".
- La pista se muestra con `:hover` y `:focus-visible`, y queda siempre visible en pantallas táctiles (`hover: none`). Los íconos finales son decorativos.
- Foco con `--focus-ring-*`, área mínima de 44 px y flecha animada que respeta `prefers-reduced-motion`.
- Los nombres `file-code` y `message-square` del pedido original no existen en `GenericIconName`; se usan `terminal` y `chat`.

## Uso

```html
<generic-link-card
  title="main.ts"
  meta="Línea 12"
  hint="Abrir comentario de evaluación"
  ariaLabel="Abrir comentario en main.ts, línea 12"
  (activate)="openComment()"
/>
```
