# generic-file-upload

Zona de arrastrar y soltar con lista de archivos, límites de tipo, tamaño y cantidad, progreso por archivo y vista previa de imágenes. Solo reúne objetos `File` y los emite: no hace HTTP. El host sube los archivos y devuelve `progress` y `fileErrors`.

## Cuándo usarlo

- Cargar archivos en un formulario con feedback de progreso.

## Alternativas

- [`generic-import-button`](../import-button/import-button.md): un botón que abre el selector nativo.
- [`generic-file-modal`](../file-modal/file-modal.md): el mismo flujo dentro de un modal.

## API

| Nombre             | Tipo                                            | Default                    |
| ------------------ | ----------------------------------------------- | -------------------------- |
| `files`            | `model<File[]>`                                 | `[]`                       |
| `accept`           | `string`                                        | `''` (cualquiera)          |
| `multiple`         | `boolean`                                       | `true`                     |
| `maxSizeMb`        | `number` (`0` sin límite)                       | `10`                       |
| `maxFiles`         | `number` (`0` sin límite)                       | `0`                        |
| `disabled`         | `boolean`                                       | `false`                    |
| `previews`         | `boolean`                                       | `false`                    |
| `progress`         | `Record<string, number>` por nombre             | `{}`                       |
| `fileErrors`       | `Record<string, string>` por nombre             | `{}`                       |
| `ariaLabel`        | `string`                                        | `'Subir archivos'`         |
| `dropzoneLabel`    | `string`                                        | `'Soltá los archivos acá'` |
| `dropzoneHint`     | `string`                                        | `'o tocá para elegirlos'`  |
| `limitsHint`       | `(maxSizeMb, maxFiles) => string`               | `Hasta N MB cada uno, ...` |
| `rejectionMessage` | `(file, reason, maxSizeMb, maxFiles) => string` | mensaje en español         |
| `removeLabel`      | `(name) => string`                              | `Quitar {name}`            |
| `filesAdded`       | output `File[]`                                 | —                          |
| `fileRemoved`      | output `File`                                   | —                          |
| `rejected`         | output `GenericFileUploadRejection[]`           | —                          |

Los archivos que cumplen los límites se agregan aunque otros de la misma selección sean rechazados (`reason`: `type`, `size` o `count`). Altas, bajas y rechazos se anuncian a lectores de pantalla.

## Uso

```html
<generic-file-upload
  accept="image/*,.pdf"
  [maxSizeMb]="5"
  [previews]="true"
  [(files)]="files"
  [progress]="progress()"
  (filesAdded)="upload($event)"
/>
```

Límites conocidos: `progress` y `fileErrors` se indexan por nombre de archivo, por lo que dos archivos con el mismo nombre comparten estado (evitá nombres repetidos en la lista). Con `multiple` en `false`, los archivos soltados de más se informan por `rejected` con el motivo `count`.
