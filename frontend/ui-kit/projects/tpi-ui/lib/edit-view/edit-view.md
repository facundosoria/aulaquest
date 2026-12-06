# generic-edit-view

Vista para editar **un registro de una lista**, que se muestra en lugar de la lista. Tiene tres partes:

- **Encabezado:** el nombre del registro en grande con un badge (slot `[badge]`) y una línea de resumen.
- **Cuerpo en dos columnas:** el formulario (contenido por defecto) y, si hace falta, una tarjeta de datos (slot `[aside]`; sin contenido, el formulario usa todo el ancho). Si la vista mide menos de 720 px, pasa a una sola columna.
- **Pie fijo abajo:** "Cambios sin guardar" cuando corresponde, Cancelar y Guardar. Guardar queda deshabilitado mientras no haya cambios o mientras `saveDisabled` esté activo.

Enlazá `dirty` al estado sin guardar del formulario. Con cambios, Cancelar pide confirmación en un modal chico ("¿Descartar los cambios?"), porque perder una corrección es importante.

Si el formulario tiene un valor inválido, enlazá `saveDisabled` para que no se pueda guardar. Cancelar sigue pidiendo confirmación si hay cambios. Mostrá el motivo junto al campo (por ejemplo, con `error` del input), porque el botón deshabilitado no lo explica. Para que un lector de pantalla lo anuncie al recorrer la página, pasá en `saveDescribedBy` el id de ese mensaje; el componente lo aplica solo mientras Guardar está deshabilitado por `saveDisabled`. Ojo: el botón sigue siendo `disabled` nativo, así que quien navega solo con Tab no llega a él y no escucha la descripción. El componente solo emite: guardar y moverse entre registros queda a cargo de la app.

Al abrirse, el foco va al título, como en un cambio de página. Si la vista pasa a otro registro sin cerrarse, enlazá `recordKey` (por ejemplo, el id): el foco vuelve al título solo cuando cambia esa clave, no cuando cambia `title`.

## Cuándo usarlo

- Editar un registro de una tabla o lista sin cambiar de ruta.
- Formularios cortos o medianos con datos de contexto al costado.

## Alternativas

- [`generic-table`](../table/table.md) con fila expandible: ver el detalle sin editar.
- [`generic-modal`](../modal/modal.md): una confirmación o una tarea corta y bloqueante.
- [`generic-drawer`](../drawer/drawer.md): contenido largo o edición lateral que no entra en esta vista.
- Una página propia con [`generic-back-link`](../back-link/back-link.md): formularios largos o que se comparten por URL.

## API

| Nombre            | Tipo                 | Default |
| ----------------- | -------------------- | ------- |
| `title`           | `string` (requerido) | —       |
| `summary`         | `string`             | `''`    |
| `recordKey`       | `unknown`            | —       |
| `dirty`           | `boolean`            | `false` |
| `saveDisabled`    | `boolean`            | `false` |
| `saveDescribedBy` | `string \| null`     | `null`  |
| `cancelled`       | output `void`        | —       |
| `save`            | output `void`        | —       |

Textos configurables: `cancelLabel`, `saveLabel`, `dirtyLabel`, `discardTitle`, `discardMessage`, `discardLabel` y `keepEditingLabel`.

`cancelled` se emite después de confirmar si había cambios; `save`, al tocar Guardar.

## Uso

```html
@if (editing(); as row) {
<generic-edit-view
  [title]="row.student"
  [recordKey]="row.id"
  [summary]="'Entregó el ' + row.submitted + ' · Intento ' + row.attempt"
  [dirty]="dirty()"
  (cancelled)="close()"
  (save)="save(); close()"
>
  <generic-badge badge tone="gold">Por corregir</generic-badge>
  <generic-select label="Estado" [options]="statuses" [(value)]="status" />
  <generic-textarea label="Devolución" [(value)]="feedback" />
  <dl aside>…</dl>
</generic-edit-view>
} @else {
<generic-table … />
}
```
