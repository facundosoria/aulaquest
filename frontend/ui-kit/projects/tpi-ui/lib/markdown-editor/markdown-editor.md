# generic-markdown-editor

Editor de texto Markdown con dos variantes. `tabs` (por defecto) son las pestañas **Escribir / Vista previa**: un textarea con etiqueta visible, límite de caracteres opcional con contador, y un panel de vista previa que completa el host. `wysiwyg` es **una sola área editable que muestra el texto ya con formato**, con una barra de formato; el `value` sigue siendo Markdown. Las reglas de dominio (validación, HTTP) quedan afuera: el host pasa `error`.

## Cuándo usarlo

- Publicar una pregunta, una respuesta o un comentario en Markdown con vista previa (`tabs`).
- Que la persona escriba texto con formato sin ver Markdown, guardándolo como Markdown (`wysiwyg`).

## Alternativas

- [`generic-textarea`](../textarea/textarea.md): texto largo sin vista previa ni formato.
- [`generic-tabs`](../tabs/tabs.md): pestañas para otros paneles.

## API

| Nombre                              | Tipo                           | Default                            |
| ----------------------------------- | ------------------------------ | ---------------------------------- |
| `label`                             | `string` (requerido)           | —                                  |
| `value`                             | `string` (model, Markdown)     | `''`                               |
| `variant`                           | `'tabs' \| 'wysiwyg'`          | `'tabs'`                           |
| `mode`                              | `'write' \| 'preview'` (model) | `'write'`                          |
| `hint` / `error`                    | `string`                       | `''`                               |
| `required`, `disabled`, `showCount` | `boolean`                      | `false`                            |
| `maxLength`                         | `number \| undefined`          | `undefined` (sin límite)           |
| `placeholder`                       | `string`                       | `''`                               |
| `rows`                              | `number`                       | `10`                               |
| `toolbar`                           | `boolean`                      | `false` (barra en `tabs`)          |
| `toolbarHidden`                     | `boolean`                      | `false` (oculta botones de barra)  |
| `writeLabel` / `previewLabel`       | `string`                       | `'Escribir'` / `'Vista previa'`    |
| `emptyPreviewLabel`                 | `string`                       | `'No hay nada para previsualizar'` |
| `limitLabel` / `nearLimitLabel`     | `string`                       | textos en español, para i18n       |
| `countLabel`                        | `string` (`{used}` y `{max}`)  | `{used} de {max} caracteres`       |

`mode`, `rows`, `toolbar`, `toolbarHidden`, `writeLabel`, `previewLabel`, `emptyPreviewLabel` y el `ng-template genericMarkdownPreview` aplican a `tabs`.

Textos de la barra de herramientas (para `wysiwyg`, y para `tabs` cuando `toolbar` está activo; todos con default en español, para i18n):

| Nombre                               | Default                                    |
| ------------------------------------ | ------------------------------------------ |
| `toolbarLabel`                       | `'Formato del texto'`                      |
| `boldLabel` / `italicLabel`          | `'Negrita'` / `'Cursiva'`                  |
| `codeLabel` / `codeBlockLabel`       | `'Código en línea'` / `'Bloque de código'` |
| `linkLabel`                          | `'Enlace'`                                 |
| `bulletListLabel` / `headingLabel`   | `'Lista con viñetas'` / `'Título'`         |
| `quoteLabel`                         | `'Cita'`                                   |
| `linkUrlLabel`                       | `'Dirección del enlace'`                   |
| `linkApplyLabel` / `linkCancelLabel` | `'Aplicar'` / `'Cancelar'`                 |
| `linkInvalidLabel`                   | mensaje para una URL que no es válida      |

Método público `focus()`: lleva el foco al área editable (el textarea en `tabs`), por ejemplo para ir al campo cuando hay un error. En `wysiwyg`, si se llama antes de que el motor termine de cargar, el foco llega apenas está listo; si la carga falla, va al textarea que lo reemplaza. Si la variante cambia antes de que cargue, el pedido se descarta.

La vista previa de `tabs` se proyecta con `<ng-template genericMarkdownPreview let-markdown>`. Usá ahí [`generic-markup-view`](../markup-view/markup-view.md), que muestra el Markdown de forma segura. Sin plantilla se muestra el texto tal cual.

Controles adicionales al final de la barra se proyectan con el selector `[genericMarkdownEditorBarEnd]` (por ejemplo un `generic-segmented` para alternar Markdown / HTML). El slot permanece visible tanto en la pestaña Escribir como en Vista previa. Con `[toolbarHidden]="true"` se ocultan los botones de formato sin ocultar los controles proyectados.

## Barra de formato en `tabs`

Con `[toolbar]="true"`, la variante `tabs` muestra la barra de herramientas sobre el textarea unida a él:

- Aplica formato Markdown directamente sobre la selección del textarea (`**negrita**`, `*cursiva*`, código en línea o bloque, `[enlace](https://)`, listas `- `, citas `> ` y títulos `## `) manteniendo la selección y devolviendo el foco al textarea.
- Atajos de teclado en el textarea: `Ctrl/Cmd+B` (negrita), `Ctrl/Cmd+I` (cursiva), `Ctrl/Cmd+K` (enlace), y `Alt+F10` para llevar el foco a la barra (`Escape` en la barra devuelve el foco al textarea).
- Los botones de la barra tienen roving tabindex (`ArrowLeft`, `ArrowRight`, `Home`, `End`).
- La barra de botones se muestra solo en la pestaña Escribir; en Vista previa se ocultan las herramientas y se preserva el slot `genericMarkdownEditorBarEnd`.

## Variante `wysiwyg`

- Motor: Milkdown (solo los paquetes sueltos, sin `crepe` ni `kit`), con CommonMark y GFM, el mismo dialecto que renderiza `generic-markup-view`: el tachado (`~~a~~`), las listas de tareas (`- [ ] a`) y las tablas sobreviven a una edición. Se carga recién cuando se usa la variante, así que `tabs` no lo descarga.
- Si el motor no puede cargarse (por ejemplo, un chunk que falla por la red), el componente muestra la variante `tabs` con el mismo `value`, en lugar de una caja vacía. El error se informa por el `ErrorHandler` de Angular, y al cambiar `variant` se vuelve a intentar la carga.
- `value` entra y sale como Markdown. Un cambio de `value` desde afuera reemplaza el contenido **sin** emitir `valueChange`, así un formulario que compara contra el original no queda "sucio" solo por cargarlo. Se emite únicamente cuando la persona edita (con una pequeña demora, y de inmediato al salir del campo, al usar la barra, con `Ctrl/Cmd+Enter` y al quitar el componente o cambiar de variante; así un envío por teclado o un cierre no pierde lo último escrito). El Markdown se normaliza al escribirlo (por ejemplo `*` en las listas).
- Pegar HTML (de una página o un documento) lo convierte a Markdown. El HTML crudo nunca se renderiza: el HTML escrito como texto se ve literal.
- Las tareas (`- [ ] a`) se dibujan con ☐ y ☑, las mismas marcas de `generic-markup-view`, y se marcan con un click sobre la casilla o con `Ctrl/Cmd+Shift+X` con el cursor en la tarea. Con el editor deshabilitado se ven pero no cambian. Las tablas se dibujan con bordes; la barra no las crea y el editor no cambia su estructura, solo el texto de las celdas.
- Las imágenes (`![alt](url)`) se conservan en el Markdown, pero el editor las dibuja como texto (la descripción, o la dirección si no tiene) y **nunca las carga**, venga la imagen de un pegado, de un arrastre o de un `value`: cargarla le avisaría a su servidor quién abre el documento y cuándo. Es la misma decisión de [`generic-markup-view`](../markup-view/markup-view.md). La barra no inserta imágenes.
- Los enlaces cargados o pegados con esquemas ejecutables (`javascript:`, `data:`, `vbscript:`) pierden el enlace y conservan el texto. Los esquemas seguros no se filtran: el control de enlace solo crea `http`, `https` y `mailto`, pero el contenido guardado puede conservar otros como `tel:` o `ftp:`. El host igual debe sanear el Markdown al mostrarlo.
- Barra: negrita, cursiva, código en línea, enlace, lista con viñetas, título (nivel 2), cita y bloque de código. Lista, cita, título y bloque de código se pueden volver a pulsar para sacar el bloque (la cita no se anida). Cada botón actúa sobre el bloque que nombra: Cita saca la cita aunque haya una lista adentro, y Lista con viñetas, dentro de una lista numerada, la convierte en lista con viñetas. Los botones usan los componentes del kit y no sacan el foco del área al usar el mouse.
- Enlace: el botón (o `Ctrl/Cmd+K`) abre un campo de dirección que acepta `http`, `https` y `mailto`; con otra cosa muestra `linkInvalidLabel`. Sin texto seleccionado inserta la dirección como enlace; con el cursor en un enlace edita la dirección del enlace completo, aunque el formato lo parta en varios tramos (vacía, lo quita). Con varios enlaces seleccionados, incluso en distintos párrafos, la dirección se aplica a todos, y vacía los quita a todos. Con `disabled` el campo se cierra y no aplica cambios.
- **Límite de caracteres**: un documento con formato no puede frenar la escritura como el `maxlength` del textarea. Con `maxLength` y `showCount` se mantienen el contador (largo del Markdown) y los anuncios cerca y en el límite, pero **el host valida el largo** y pasa `error`.

### Teclado

| Tecla                                    | Dónde           | Acción                                      |
| ---------------------------------------- | --------------- | ------------------------------------------- |
| `Ctrl/Cmd+B`, `Ctrl/Cmd+I`, `Ctrl/Cmd+E` | área editable   | Negrita, cursiva, código en línea           |
| `Ctrl/Cmd+K`                             | área editable   | Abre el campo de enlace                     |
| `Alt+F10`                                | área editable   | Lleva el foco a la barra                    |
| `Ctrl/Cmd+Shift+X`                       | área editable   | Marca o desmarca la tarea del cursor        |
| `Ctrl/Cmd+Enter`                         | área editable   | Emite lo escrito de inmediato (para enviar) |
| `←` / `→`                                | barra           | Botón anterior / siguiente (da la vuelta)   |
| `Inicio` / `Fin`                         | barra           | Primer / último botón                       |
| `Escape`                                 | barra           | Vuelve al área editable                     |
| `Enter` / `Escape`                       | campo de enlace | Aplica / cancela y vuelve al área editable  |

## Accesibilidad

### `tabs`

- Etiqueta visible ligada al textarea (`for`); `hint` y `error` lo describen (`aria-describedby`) y `error` marca `aria-invalid`.
- `role="tablist"` / `tab` / `tabpanel` con `aria-controls` y `aria-labelledby` consistentes; las flechas, `Inicio` y `Fin` mueven las pestañas (las resuelve `generic-tabs`).
- El borrador se conserva: el textarea solo se oculta (`hidden`) al pasar a la vista previa, nunca se destruye, así que el texto y su scroll siguen ahí. La vista previa solo se monta mientras está activa.
- El panel de vista previa es enfocable (`tabindex="0"`) para poder scrollearlo con el teclado.
- Con `disabled` el textarea no se puede editar pero la vista previa sigue disponible.

### `wysiwyg`

- El área editable tiene `role="textbox"`, `aria-multiline="true"` y su nombre sale de la etiqueta visible (`aria-labelledby`). `aria-describedby` apunta a error, ayuda y contador; además lleva `aria-invalid` con `error`, `aria-required`, `aria-disabled` y, deshabilitada, `aria-readonly`. El placeholder también se expone con `aria-placeholder`.
- La barra es `role="toolbar"` con nombre (`toolbarLabel`) y un solo tab stop (roving tabindex). Los formatos de la selección (negrita, cursiva, código, enlace) llevan `aria-pressed`.
- El foco visible sale de los tokens del kit. Con `disabled` el área es de solo lectura y los botones quedan deshabilitados.

### Ambas

- Con `maxLength` y `showCount` el contador se lee como descripción del campo ("N de M caracteres") y una región `role="status"` anuncia solo al acercarse (90 %) y al llegar al límite, no en cada tecla.
- Claro/oscuro y arcade/sober vienen de los tokens del kit (`tpi-control`, `--border-subtle`, …).

## Uso

```html
<generic-markdown-editor
  label="Pregunta"
  hint="Podés usar Markdown"
  [maxLength]="30000"
  showCount
  [error]="bodyError()"
  [(value)]="body"
>
  <ng-template genericMarkdownPreview let-markdown>
    <generic-markup-view [source]="markdown" />
  </ng-template>
</generic-markdown-editor>

<generic-markdown-editor
  label="Respuesta"
  variant="wysiwyg"
  placeholder="Escribí tu respuesta"
  [error]="answerError()"
  [(value)]="answer"
/>
```
