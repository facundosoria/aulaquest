# generic-code-block

Bloque de código de solo texto, sin resaltado de sintaxis (esta librería evita dependencias externas). Incluye tira de cabecera con lenguaje/nombre de archivo y botón de copiado opcional.

El copiado usa `navigator.clipboard.writeText`. Si sale bien, el botón dice "Copiado" por ~1.5s y se emite `copied`. Si falla (permiso denegado, página servida por HTTP o navegador sin la API), aparece debajo de la cabecera un aviso con `role="alert"` (`copyFailedLabel`) durante ~6s, el código queda seleccionado para copiarlo a mano y se emite `copyFailed`. El aviso desaparece antes si una copia posterior sale bien.

Las líneas largas hacen scroll horizontal en lugar de cortarse. Para que se pueda desplazar con teclado, el `<pre>` es una región enfocable (`tabindex="0"`, `role="region"`) con nombre accesible "Código" seguido de `filename` o, si no hay, `language`.

## Cuándo usarlo

- Mostrar código o salida de consola.

## Alternativas

- [`generic-math-block`](../math-block/math-block.md): una expresión matemática.

## API

| Nombre            | Tipo                 | Default                                                                                                     |
| ----------------- | -------------------- | ----------------------------------------------------------------------------------------------------------- |
| `code`            | `string` (requerido) | —                                                                                                           |
| `appearance`      | `'default'           | 'terminal'`                                                                                                 | `'default'` |
| `language`        | `string`             | `''`                                                                                                        |
| `filename`        | `string`             | `''`                                                                                                        |
| `showCopyButton`  | `boolean`            | `true`                                                                                                      |
| `copyFailedLabel` | `string`             | `'No se pudo copiar el código al portapapeles. Revisá los permisos de tu navegador o copialo manualmente.'` |
| `copied`          | output `void`        | —                                                                                                           |
| `copyFailed`      | output `void`        | —                                                                                                           |

La etiqueta de `language` usa `--text-primary` sobre el encabezado (`--bg-surface-alt`), con al menos 4.5:1 de contraste en claro/oscuro y arcade/sober (verificado en `code-block-contrast.spec.ts`). El aviso de copia fallida usa `--urgent` sobre el mismo fondo, con el mismo mínimo.

Con `appearance="terminal"`, el bloque adopta una superficie oscura consistente en todos los temas (claro/oscuro, arcade/sober) con texto claro, nombre de archivo atenuado y foco accesible (>= 4.5:1 para texto, >= 3:1 para anillo de foco y botón de copiado). Los colores salen de los tokens `--code-terminal-bg`, `--code-terminal-hover`, `--code-terminal-border`, `--code-terminal-fg`, `--code-terminal-muted` y `--code-terminal-focus`, que podés sobrescribir.

## Uso

```html
<generic-code-block
  language="TypeScript"
  filename="app.component.ts"
  code="export class AppComponent {}"
  (copied)="onCopied()"
  (copyFailed)="onCopyFailed()"
/>

<!-- Bloque de terminal para comandos de consola -->
<generic-code-block
  appearance="terminal"
  language="bash"
  filename="PowerShell"
  code="docker run -it --rm ghcr.io/org/image"
/>
```
