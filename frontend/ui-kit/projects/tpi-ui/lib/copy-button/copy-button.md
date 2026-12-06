# generic-copy-button

Botón de acción rápida para copiar un texto al portapapeles con feedback accesible transitorio (`aria-live="polite"`), cambio dinámico de ícono (`copy` → `check` / `alert`) y restauración automática al estado inicial.

## Cuándo usarlo

- Al lado de tokens de autenticación, hashes de commit, comandos CLI o snippets.
- En celdas de tablas, formularios y tarjetas donde se requiera copiar un valor al portapapeles.

## API

| Input              | Tipo                             | Default             | Descripción                                          |
| ------------------ | -------------------------------- | ------------------- | ---------------------------------------------------- |
| `value`            | `string` (requerido)             | —                   | Texto plano a copiar.                                |
| `variant`          | `Exclude<ButtonVariant, 'link'>` | `'ghost'`           | Variante visual según `GenericButton`, salvo `link`. |
| `size`             | `'sm' \| 'md' \| 'lg'`           | `'md'`              | Tamaño del botón.                                    |
| `iconOnly`         | `boolean`                        | `true`              | Si se muestra solo el ícono o también la label.      |
| `label`            | `string`                         | `'Copiar'`          | Texto en estado de reposo.                           |
| `copiedLabel`      | `string`                         | `'Copiado'`         | Texto anunciado y mostrado al copiar con éxito.      |
| `errorLabel`       | `string`                         | `'Error al copiar'` | Texto anunciado si falla la copia.                   |
| `feedbackDuration` | `number`                         | `2000`              | Duración en ms del estado copiado antes de idle.     |
| `disabled`         | `boolean`                        | `false`             | Deshabilita la interacción.                          |

| Output       | Tipo      | Descripción                                               |
| ------------ | --------- | --------------------------------------------------------- |
| `copyResult` | `boolean` | Emite `true` tras copiar exitosamente o `false` si falló. |

## Uso

```html
<generic-copy-button [value]="walletAddress" />

<generic-copy-button
  value="git clone https://github.com/..."
  [iconOnly]="false"
  label="Copiar comando"
  size="sm"
/>
```
