# generic-import-button

Botón que abre el selector nativo de archivos y emite `File[]`. No sube nada: el grupo consumidor decide qué hacer con los archivos.

## Cuándo usarlo

- Abrir el selector nativo de archivos.

## Alternativas

- [`generic-file-modal`](../file-modal/file-modal.md): arrastrar y soltar.
- [`generic-button`](../button/button.md): otra acción.

## API

| Nombre          | Tipo                                                                  | Default       |
| --------------- | --------------------------------------------------------------------- | ------------- |
| `accept`        | `string`                                                              | `'*/*'`       |
| `multiple`      | `boolean`                                                             | `false`       |
| `variant`       | `primary \| secondary \| gold \| success \| danger \| ghost \| quiet` | `'secondary'` |
| `size`          | `sm \| md \| lg`                                                      | `'md'`        |
| `disabled`      | `boolean`                                                             | `false`       |
| `label`         | `string`                                                              | `'Importar'`  |
| `filesSelected` | output `File[]`                                                       | —             |

## Uso

```html
<generic-import-button accept=".csv,.xlsx" [multiple]="true" (filesSelected)="onImport($event)">
  Importar CSV
</generic-import-button>
```
