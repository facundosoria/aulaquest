# generic-markup-view

Muestra con formato un texto escrito en Markdown o en HTML, de forma segura: el texto nunca llega a la página como HTML. Se lee como árbol, se filtra con una lista de lo permitido y lo dibuja la plantilla del componente. Scripts, manejadores `on*`, estilos, iframes, formularios y links `javascript:` no pasan nunca.

## Cuándo usarlo

- Mostrar el cuerpo de un post, una respuesta o un comentario escrito en Markdown.
- Mostrar un enunciado o un contenido guardado como HTML.
- Como vista previa de [`generic-markdown-editor`](../markdown-editor/markdown-editor.md).

## Alternativas

- [`generic-code-block`](../code-block/code-block.md): un fragmento de código solo.
- [`generic-text`](../text/text.md): texto sin formato.
- Una página HTML completa, con su propio CSS: no va acá. Va en un `iframe` con `sandbox` sin `allow-scripts`.

## API

| Nombre            | Tipo                                         | Default                    |
| ----------------- | -------------------------------------------- | -------------------------- |
| `source`          | `string \| null \| undefined`                | `''`                       |
| `format`          | `'markdown' \| 'html' \| 'text'`             | `'markdown'`               |
| `topHeadingLevel` | `2 \| 3 \| 4 \| 5 \| 6`                      | `2`                        |
| `lineBreaks`      | `'hard' \| 'soft'` (solo Markdown)           | `'hard'`                   |
| `newTabLabel`     | `string`                                     | `'(abre en otra pestaña)'` |
| `tableLabel`      | `string`                                     | `'Tabla'`                  |
| `footnotesLabel`  | `string`                                     | `'Notas'`                  |
| `headingAnchors`  | `boolean`                                    | `false`                    |
| `anchorLabel`     | `(heading: string) => string`                | `'Enlace a la sección: …'` |
| `codeCopyButton`  | `boolean`                                    | `true`                     |
| `images`          | `'link' \| 'show'`                           | `'link'`                   |
| `imageSources`    | `readonly string[]`                          | `[]`                       |
| `(fallback)`      | `'too-long' \| 'too-costly' \| 'unparsable'` | —                          |

- `format="text"` muestra el texto tal cual, con sus saltos de línea, sin leer ningún marcado.
- `topHeadingLevel`: nivel que toma un título de primer nivel (`#` o `<h1>`). Nunca hay `h1`, porque la página tiene uno solo. Usá el nivel que sigue a los títulos de la página: `2` bajo el título de la página, `3` bajo el de una sección.
- `lineBreaks="hard"` muestra cada salto de línea, como un post de chat. `soft` une las líneas cortadas a mano en un solo párrafo, como un documento.
- `footnotesLabel`: título de la sección de notas al pie de un texto en Markdown.
- `headingAnchors`: cada título recibe un `id` generado (`md-` más el texto sin acentos, con sufijo `-2`, `-3`… si se repite) y un link `#` con nombre accesible `anchorLabel`. Los `id` los genera la librería, nunca el autor: el filtro sigue quitando cualquier `id` del texto, y el prefijo evita pisar nombres globales. El link se ve al pasar el mouse o con el foco, y siempre en pantallas táctiles.
- `codeCopyButton`: muestra u oculta el botón de copiar de los bloques de código.
- `images="show"`: carga las imágenes, pero solo si su URL es `http` o `https` y su origen está explícitamente listado en `imageSources` (incluyendo `'self'` o la URL del sitio para habilitar el propio origen). No se carga el origen propio por defecto para evitar peticiones GET indeseadas a endpoints de la app (como deslogueo o acciones no idempotentes). Un `alt=""` en Markdown (`![](url)`) produce un `alt` vacío, sin distinguir una imagen puramente decorativa de una con descripción faltante. Con `[![alt](img)](href)` sale un `img` dentro del `a`.
- `imageSources`: orígenes (`https://cdn.example.com` o `'self'`) desde donde se permite cargar imágenes. Se compara el origen ya interpretado (esquema, host y puerto): el path se ignora, no hay comodines y una entrada inválida se descarta. El origen base de la página se obtiene de `document.baseURI` (afectado por `<base href>` si la aplicación lo define). Un origen permitido puede responder con una redirección HTTP (301/302) a otro host; para bloquear redirecciones no deseadas, configurá la política CSP `img-src` de la app. En servidor, sin URL real de la página, solo valen estos orígenes y las URLs deben ser absolutas.
- Bloques con plantilla: con `<ng-template genericMarkupFence="mermaid" let-code>` dentro del componente, los bloques ` ```mermaid ` se dibujan con esa plantilla en vez de `generic-code-block`. El idioma se compara sin distinguir mayúsculas; si hay dos plantillas para el mismo idioma gana la primera; un bloque sin idioma nunca la usa. La plantilla recibe el código como texto (`$implicit`) y `language`. La librería no incluye ningún motor de diagramas: lo pone la app. Las plantillas personalizadas dentro de listas (`li`) deben proveer su propio margen o espaciado si lo necesitan.
- `(fallback)`: se emite cuando el texto se muestra sin formato y dice por qué (pasó un límite o no se pudo leer). Sirve para avisarle al lector.

## Qué muestra

- **Markdown:** CommonMark más GFM: títulos, negrita, cursiva, tachado, código, citas, listas, tareas, tablas, links y notas al pie. Las notas se muestran al final con su número; los saltos `#…` entre la referencia y la nota no se conservan.
- **HTML:** las mismas etiquetas. El resto se quita y su texto queda.
- **Bloques de código** (` ``` ` o `<pre>`): siempre con `generic-code-block`, con botón de copiar, también dentro de listas y citas.
- **Tareas** (`- [x]`): como marcas ☑ / ☐ de solo lectura, no como casillas.
- **Tablas:** en una región con scroll horizontal que se puede enfocar con el teclado. En HTML se conservan `caption`, `tfoot`, `colspan`, `rowspan` y `scope`.

## Seguridad

- **Nunca se usa `innerHTML`.** Cada elemento sale de una rama de la plantilla y Angular sanea cada `href`.
- **HTML crudo dentro de Markdown** se muestra como texto: el lector ve lo que escribió el autor.
- **Links:** solo `http`, `https`, `mailto` y rutas relativas. Un link `javascript:`, `data:` o `vbscript:` pierde el `href` y queda su texto.
- **Links externos:** se abren en otra pestaña con `rel="noopener noreferrer nofollow ugc"`, y se les agrega `newTabLabel`.
- **Imágenes:** por defecto pasan a ser un link a la imagen. Cargarla le avisaría a su servidor quién lee y cuándo. Dentro de un link, o sin `src`, quedan como su descripción: nunca hay links anidados ni links vacíos.
- **Imágenes con `images="show"`:** solo cargan desde orígenes explícitamente listados en `imageSources` (o `'self'`), nunca desde uno no autorizado ni automáticamente desde el origen propio: un autor podría apuntar a un servidor propio y enterarse de quién lee y cuándo, o usar la imagen como pixel de rastreo, o disparar endpoints de la propia aplicación. Nunca `data:`, `blob:`, `javascript:` ni `file:`. Se leen solo `src`, `alt` y `title` (nunca `srcset`, `style`, `width`/`height` ni `on*`). El `img` lleva `referrerpolicy="no-referrer"` para no revelar la URL de la página al servidor de la imagen, más `loading="lazy"` y `decoding="async"`, y Angular sanea el `src`. Los límites de costo y largo cuentan las imágenes como cualquier otro nodo.
- **Bloques con plantilla:** el código llega a la plantilla como texto; es la app quien decide cómo dibujarlo, y es responsable de que su componente (por ejemplo un diagrama) trate esa entrada como no confiable.
- **Links `#fragmento`:** se quitan. Apuntarían a `id` que el filtro saca y, con el `<base href>` de la app, navegarían a otra página.
- **Sin `id`, `name`, `class` ni `style`** del autor: nada puede pisar variables globales (DOM clobbering), tomar clases del kit ni tapar la página.
- **Límites:** un texto de más de 50.000 caracteres, con anidamiento excesivo, o con más de 1.000 marcas de énfasis o corchetes `[` se muestra como texto y se emite `fallback`. Así un texto armado para colgar el parser no traba la pestaña. No cuentan las marcas dentro de bloques de código, código en línea o escapes, ni las viñetas, ni el `_` dentro de palabras (`snake_case`).
- **Trusted Types:** `format="html"` lee el texto con `DOMParser` mediante la política `generic-markup-view` (constante `GENERIC_MARKUP_TRUSTED_TYPES_POLICY`). El documento leído nunca se inserta en la página. Si la página exige Trusted Types, agregá ese nombre a `trusted-types` en su CSP; si no, el HTML se muestra como texto (en modo desarrollo, con un aviso en la consola). Markdown no la necesita.
- **Render en servidor (SSR):** sin `DOMParser`, `format="html"` se muestra como texto en el servidor y con formato en el navegador. Markdown funciona en los dos.

## Accesibilidad

- Los títulos respetan la jerarquía de la página con `topHeadingLevel`.
- Cada tabla está en una región (`role="region"`, `tabindex="0"`, nombre `tableLabel`) para poder scrollearla con el teclado.
- Los links que abren otra pestaña lo dicen en su texto (`newTabLabel`).
- Los bloques de código son regiones enfocables con nombre (los resuelve `generic-code-block`).

## Uso

```html
<generic-markup-view [source]="post().body" />

<generic-markup-view [source]="statement()" format="html" [topHeadingLevel]="3" />

<generic-markup-view
  [source]="statement()"
  images="show"
  [imageSources]="['https://cdn.example.com']"
>
  <ng-template genericMarkupFence="mermaid" let-code>
    <app-mermaid-diagram [source]="code" />
  </ng-template>
</generic-markup-view>

<generic-markdown-editor label="Respuesta" [(value)]="draft">
  <ng-template genericMarkdownPreview let-markdown>
    <generic-markup-view [source]="markdown" />
  </ng-template>
</generic-markdown-editor>
```
