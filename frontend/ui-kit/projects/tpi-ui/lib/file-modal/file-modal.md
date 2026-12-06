# generic-file-modal

Modal con dropzone. No sube archivos: emite `File[]` para que el grupo haga el POST.

## Cuándo usarlo

- Subir archivos arrastrando y soltando.

## Alternativas

- [`generic-import-button`](../import-button/import-button.md): solo el selector de archivos.
- [`generic-modal`](../modal/modal.md): un diálogo sin archivos.

## API

| Nombre      | Tipo              | Default                                                             |
| ----------- | ----------------- | ------------------------------------------------------------------- |
| `open`      | `boolean` (model) | `false`                                                             |
| `title`     | `string`          | `'Subir archivos'`                                                  |
| `subtitle`  | `string`          | `'Arrastrá o elegí archivos. Ninguno se sube hasta que confirmes.'` |
| `accept`    | `string`          | `'*/*'`                                                             |
| `multiple`  | `boolean`         | `true`                                                              |
| `maxSizeMb` | `number`          | `10`                                                                |
| `files`     | `File[]` (model)  | `[]`                                                                |

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults
están en español para no cambiar el render actual.

| Nombre             | Tipo                                   | Default                         |
| ------------------ | -------------------------------------- | ------------------------------- |
| `dropzoneLabel`    | `string`                               | `'Soltá los archivos acá'`      |
| `dropzoneHint`     | `string`                               | `'o tocá para elegirlos'`       |
| `maxSizeHint`      | `(mb: number) => string`               | `` `Hasta ${mb} MB cada uno` `` |
| `rejectionMessage` | `(name: string, mb: number) => string` | `` `${name} supera ${mb} MB` `` |

## Archivos rechazados

Una selección con algún archivo mayor que `maxSizeMb` no se agrega (igual que antes). Cada archivo
rechazado muestra su propio mensaje, armado con `rejectionMessage`, y la salida `rejected` emite
`GenericFileRejection[]` (`{ file, reason: 'size' }`) para que el host recalcule su cola.

```html
<generic-file-modal
  [(open)]="open"
  [rejectionMessage]="tooBig"
  (rejected)="skipped = $event"
  (filesChange)="queue = $event"
/>
```

## Uso

```html
<generic-file-modal [(open)]="open" accept=".pdf,.png" (filesChange)="queue = $event">
  <div footer>
    <generic-button (click)="upload(queue)">Subir</generic-button>
  </div>
</generic-file-modal>
```
