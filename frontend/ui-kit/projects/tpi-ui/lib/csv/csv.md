# Utilidades CSV

Funciones puras para leer y escribir CSV según RFC 4180. No hacen I/O: reciben y devuelven strings, así que el host decide cómo leer un archivo o disparar una descarga.

## parseCsv

```ts
import { parseCsv } from '@2026-p4-fe/ui';

parseCsv('name,age\r\nAda,36\r\n"Lin, ""L""",41');
// [['name', 'age'], ['Ada', '36'], ['Lin, "L"', '41']]

parseCsv(text, { header: true });
// [{ name: 'Ada', age: '36' }, ...]
```

| Opción           | Default | Notas                                                                                             |
| ---------------- | ------- | ------------------------------------------------------------------------------------------------- |
| `delimiter`      | `,`     | Un carácter; no puede ser comilla ni salto de línea (lanza `RangeError`).                         |
| `skipEmptyLines` | `true`  | Un campo entrecomillado vacío (`""`) es contenido, no una línea vacía.                            |
| `strict`         | `false` | Lanza `CsvParseError` (con la `line`) ante una comilla sin cerrar.                                |
| `header`         | `false` | La primera fila pasa a ser las claves. Las celdas faltantes son `''`; las sobrantes se descartan. |

Soporta: campos entrecomillados con delimitadores, saltos de línea y escapes `""`; `\r\n`, `\n` y `\r`; un BOM UTF-8 inicial (se elimina); la falta de salto de línea final. Una comilla dentro de un campo sin comillas se conserva literal. Todos los valores son strings: convertí vos los números y las fechas.

## toCsv

```ts
import { toCsv } from '@2026-p4-fe/ui';

toCsv(rows, ['id', { key: 'name', header: 'Full name' }], { bom: true });
```

Las columnas son claves o `{ key, header?, format?(value, row) }`. Las celdas que contienen el delimitador, una comilla o un salto de línea se entrecomillan duplicando las comillas. `null`, `undefined` y las propiedades faltantes pasan a celdas vacías, las fechas a strings ISO y los objetos a JSON (`csvCellText`).

| Option           | Default  | Notes                                                                                                                                                                                                 |
| ---------------- | -------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `delimiter`      | `,`      | Mismas reglas que al parsear.                                                                                                                                                                         |
| `bom`            | `false`  | Antepone `U+FEFF` para que Excel abra el archivo como UTF-8.                                                                                                                                          |
| `eol`            | `'\r\n'` | O `'\n'`.                                                                                                                                                                                             |
| `header`         | `true`   | Escribe la fila de encabezado.                                                                                                                                                                        |
| `trailingEol`    | `false`  | Termina la salida con un salto de línea.                                                                                                                                                              |
| `escapeFormulas` | `false`  | Antepone `'` a las celdas de texto que empiezan con `= + - @`, tabulación o CR (inyección CSV). Los números nunca se alteran. Activalo para datos no confiables que se abran en planillas de cálculo. |

## Ejemplo de descarga

```ts
const blob = new Blob([toCsv(rows, columns, { bom: true })], { type: 'text/csv;charset=utf-8' });
```

## No incluido

La acción opcional de exportación de `GenericTable` no forma parte de este cambio; se trata junto con el trabajo avanzado de la tabla.

## Advertencia: `escapeFormulas`

> **Atención:** `toCsv` tiene `escapeFormulas: false` por defecto. Si el CSV se abre en una planilla de cálculo y contiene datos no confiables (texto de usuarios), una celda como `=HYPERLINK(...)` se ejecuta como fórmula (inyección CSV). Pasá `escapeFormulas: true` siempre que exportes datos no confiables. La exportación de `GenericTable` ya lo activa por defecto.
