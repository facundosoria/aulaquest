# generic-cell-name

Celda de tabla de dos líneas: nombre en negrita y una línea secundaria atenuada (por ejemplo alumno y correo). Se usa dentro de un `genericTableCell` de `generic-table`.

## Cuándo usarlo

- Celda de tabla con nombre y una línea secundaria.

## Alternativas

- [`generic-avatar`](../avatar/avatar.md): mostrar también la foto.

## API

| Nombre | Tipo                 | Default |
| ------ | -------------------- | ------- |
| `name` | `string` (requerido) | —       |
| `sub`  | `string`             | `''`    |

Si `sub` está vacío no se dibuja la segunda línea.

## Uso

```html
<generic-table [columns]="columns" [rows]="rows">
  <ng-template genericTableCell="name" let-row>
    <generic-cell-name [name]="row['name']" [sub]="row['email']" />
  </ng-template>
</generic-table>
```
