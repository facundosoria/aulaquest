# Helpers de diff

Funciones puras que devuelven entradas de diff tipadas (`added`, `removed`, `changed`) para registros planos y conjuntos de filas. No hacen I/O, nunca mutan sus entradas y tratan los conjuntos `null` y `undefined` como vacíos. Los valores se comparan estructuralmente: se ignora el orden de las claves, y `Date`, `Map`, `Set`, arrays y objetos anidados se comparan por contenido.

Complementan a `GenericDataDiff`, que renderiza un único par antes/después: usá `diffRecords` o `diffRows` cuando necesites la lista de diferencias en sí (conteos, filtrado, renderizado propio, o elegir qué filas merecen un `GenericDataDiff`).

## diffRecords

```ts
import { diffRecords } from '@2026-p4-fe/ui';

diffRecords({ a: 1, b: 2, c: 3 }, { a: 1, b: 9, d: 4 });
// [ { key: 'b', type: 'changed', before: 2, after: 9 },
//   { key: 'c', type: 'removed', before: 3 },
//   { key: 'd', type: 'added', after: 4 } ]
```

Orden: las claves `removed` y `changed` en el orden de `before`, luego las `added` en el orden de `after`. Una clave presente con valor `undefined` cuenta como presente. Usá `{ ignoreKeys: ['updatedAt'] }` para omitir claves ruidosas.

## diffRows

```ts
import { diffRows } from '@2026-p4-fe/ui';

diffRows(oldResult, newResult, { key: 'id', ignoreColumns: ['ts'] });
// [ { key: '1', type: 'changed', before, after, changes: [...] },
//   { key: '2', type: 'removed', before },
//   { key: '4', type: 'added', after } ]
```

- `key` es un nombre de columna o `(row, index) => string`. Sin ella las filas se emparejan por posición, así que una fila insertada desplaza al resto.
- Las claves repetidas se emparejan por orden de aparición (la primera con la primera, la segunda con la segunda).
- Las filas sin cambios se omiten. Las entradas `changed` incluyen los `changes` a nivel de celda.

## diffLines

`diffLines(before, after)` compara dos textos línea por línea (subsecuencia común más larga) y devuelve cada línea en orden como `{ type: 'unchanged' | 'removed' | 'added', text, beforeLine?, afterLine? }` (números base 1; `removed` no tiene `afterLine`, `added` no tiene `beforeLine`). Tanto `\r\n` como `\n` separan líneas, y `null`/`undefined`/`''` son un texto vacío. Una región diferente muy grande recurre a un reemplazo simple en lugar de un diff mínimo exacto. `GenericDataDiff` lo usa para `kind="text"`.

## countDiff

`countDiff(entries)` devuelve `{ added, removed, changed }` para el resultado de cualquiera de los dos helpers.

Nota: `diffLines` ignora un único salto de línea final, por lo que `"a"` y `"a\n"` se consideran iguales.
