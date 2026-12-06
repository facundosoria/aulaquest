# generic-terminal-view

Salida de terminal de solo lectura: colores y saltos de línea ANSI, botón de copiar e "ir al final". No ejecuta ni se comunica con ningún proceso: solo muestra texto.

## Cuándo usarlo

- Salida de tests, builds o desafíos prácticos.

## Alternativas

- [`generic-code-block`](../code-block/code-block.md): código fuente estático.

## API

| Nombre             | Tipo                 | Default                   |
| ------------------ | -------------------- | ------------------------- |
| `text`             | `string` (requerido) | —                         |
| `label`            | `string`             | `'Salida de la terminal'` |
| `showCopyButton`   | `boolean`            | `true`                    |
| `followOutput`     | `boolean`            | `true`                    |
| `maxHeight`        | `string`             | `'20rem'`                 |
| `copyLabel`        | `string`             | `'Copiar salida'`         |
| `scrollToEndLabel` | `string`             | `'Ir al final'`           |

Método público: `scrollToEnd()`.

## ANSI

- Atributos SGR: negrita, cursiva, subrayado; 8 colores y 8 brillantes, de texto y de fondo. Los colores salen de los tokens de acento (`--accent-*-fill`) mezclados con `--code-terminal-fg`; no hay hex.
- Los colores de 256 / truecolor no tienen token: se ignoran. El resto de las secuencias de escape (movimiento de cursor, títulos) se descartan.
- `\n` y `\r\n` abren una línea nueva; un `\r` suelto descarta lo impreso antes en esa línea (barras de progreso). El estilo continúa entre líneas hasta un reset.
- El texto se renderiza como texto, nunca como HTML.
- El botón de copiar copia la salida sin secuencias de escape.

## Accesibilidad

- Región `role="log"` con nombre accesible (`label`) y tab stop para poder desplazarla con el teclado.
- Los botones de copiar e "ir al final" son nativos, con nombre accesible y foco visible.
- Con `followOutput` la vista sigue el final mientras la persona no haya subido; si sube, aparece "Ir al final".
- El color nunca es la única señal: el texto de la salida siempre dice qué pasó.

## Uso

```html
<generic-terminal-view [text]="output()" label="Salida de los tests" />
```
