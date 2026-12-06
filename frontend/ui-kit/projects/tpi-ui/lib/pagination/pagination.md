# generic-pagination

Paginador numerado con flechas, resumen "Mostrando 1–10 de 38" y saltos colapsados (primera, última y la actual ±1 siempre visibles). Los botones van centrados y el resumen a la izquierda, en la misma fila; cuando el paginador mide menos de 640px (celular, drawer, modal o card angosta) los botones quedan arriba y el resumen debajo, ambos centrados. Por defecto muestra 10 por página, igual que `generic-table`.

## Cuándo usarlo

- Paginar una lista o tabla.

## Alternativas

- [`generic-stepper`](../stepper/stepper.md): pasos de un flujo.

## API

| Nombre                       | Tipo                                               | Default                               |
| ---------------------------- | -------------------------------------------------- | ------------------------------------- |
| `page`                       | `number` (model)                                   | `0`                                   |
| `total`                      | `number` (requerido)                               | —                                     |
| `pageSize`                   | `number` (model)                                   | `10`                                  |
| `pageSizeOptions`            | `number[]`                                         | `[]`                                  |
| `noun`                       | `string`                                           | `'registros'`                         |
| `tone`                       | `GenericPaginationTone` (`'neutral' \| 'primary'`) | `'neutral'`                           |
| `showSummary`                | `boolean`                                          | `true`                                |
| `keepSummaryOnOneLine`       | `boolean`                                          | `false`                               |
| `allowCustomPageSize`        | `boolean` (deprecado)                              | `true`                                |
| `minPageSize`                | `number`                                           | `1`                                   |
| `maxPageSize`                | `number`                                           | `100`                                 |
| `customPageSizeLabel`        | `string`                                           | `'Cantidad por página'`               |
| `customPageSizeInvalidLabel` | `string`                                           | `''` (mensaje neutro con los límites) |
| `customPageSizeOptionLabel`  | `string`                                           | `'Otro…'`                             |
| `decreaseSizeLabel`          | `string`                                           | `'Menos filas'`                       |
| `increaseSizeLabel`          | `string`                                           | `'Más filas'`                         |

Al final del selector de filas por página siempre aparece "Otro…" (`customPageSizeOptionLabel`). Al elegirlo, el selector se cambia por un campo numérico con botones − y + (el `generic-input` estándar) para escribir una cantidad exacta (15, 35, 75…). Reglas: el valor tiene que ser un entero entre `minPageSize` y `maxPageSize` (sin coerción: `1.5`, `1e2` o `abc` se rechazan); si no, se conserva el tamaño anterior y se muestra el mensaje en texto debajo del campo (`aria-invalid` y `aria-describedby`), nunca solo con color. Enter o salir del campo aplica; Escape descarta y devuelve el foco al selector; vacío cierra sin cambios. Aplicar emite igual que elegir una opción (vuelve a la página 1) y el valor pasa a figurar en las opciones. Necesita `pageSizeOptions`: sin opciones el selector completo sigue oculto.

`allowCustomPageSize` está **deprecado**: `false` deja el selector viejo de lista fija, sin "Otro…", y se va a quitar en una versión próxima. No lo uses en pantallas nuevas.

`tone="primary"` dibuja la página actual con el acento primario en vez del secundario. Es opcional: el default no cambia, y `aria-current="page"` se mantiene en el número actual. El tipo `GenericPaginationTone` se exporta desde la librería. En modo de alto contraste (`forced-colors`) la página actual se pinta con `Highlight` / `HighlightText` en ambos tonos, para que siga distinguiéndose aunque el sistema descarte el fondo.

`showSummary="false"` oculta el resumen "Mostrando X–Y de Z" y deja solo los botones, para pies angostos (un drawer, por ejemplo) donde el texto sobra. El `aria-label` de la navegación se conserva. Si hay `pageSizeOptions`, el selector sigue visible.

`keepSummaryOnOneLine` evita que la primera columna sea más angosta que el resumen, así no se parte en dos líneas: los botones siguen centrados mientras hay lugar y, si no, quedan al lado del resumen. Debajo de 640px el paginador se apila igual. El orden de lectura no cambia.

`pageSizeOptions` muestra un `generic-select` (variante `listbox`, que abre hacia arriba) de filas por página a la derecha del paginador, sin texto visible (`pageSizeLabel` es su nombre accesible). Si `pageSize` no está entre las opciones, se agrega en orden para que el selector muestre el tamaño real. Al elegir un valor se vuelve a la página 1 (primero emite `page`, después `pageSize`) y se actualiza `pageSize`, así la pantalla puede pedirle al backend `page` y `size`. Vacío (default) no muestra selector y el tamaño lo define la pantalla con `pageSize`.

```html
<generic-pagination
  [(page)]="page"
  [(pageSize)]="pageSize"
  [pageSizeOptions]="[10, 20, 30, 50, 100]"
  [total]="480"
/>
```

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español para no cambiar el render actual; una app en otro idioma debe pasar estos inputs.

| Nombre          | Tipo     | Default              |
| --------------- | -------- | -------------------- |
| `showingLabel`  | `string` | `'Mostrando'`        |
| `ofLabel`       | `string` | `'de'`               |
| `summaryText`   | `string` | `''`                 |
| `pageSizeLabel` | `string` | `'Por página:'`      |
| `navLabel`      | `string` | `'Paginación de'`    |
| `previousLabel` | `string` | `'Página anterior'`  |
| `nextLabel`     | `string` | `'Página siguiente'` |
| `pageLabel`     | `string` | `'Página'`           |

## Uso

```html
<generic-pagination [(page)]="page" [total]="38" [pageSize]="8" noun="desafíos" />
```

## Additional presentation APIs (0.10.0)

`GenericFitPage` measures a bounded result area and reserves footer space independently of pager visibility. Import it from the same public entry point. See [measurement API](fit-page.md). The pager summary now uses the primary text token.
