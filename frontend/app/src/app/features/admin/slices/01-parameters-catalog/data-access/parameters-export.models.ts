import { CsvColumn } from '../../../../../core/services/export.service';

import { GlobalParameter } from './global-parameter.model';

/** Row of the catalog export. */
export type ExportedParameter = Record<string, unknown> & {
  key: string;
  name: string;
  value: unknown;
  version: number;
};

/** Columns of the catalog CSV, with the headers the admin reads. */
export const PARAMETER_CSV_COLUMNS: CsvColumn<ExportedParameter>[] = [
  { key: 'key', header: 'Clave' },
  { key: 'name', header: 'Nombre' },
  { key: 'value', header: 'Valor' },
  // i18n-exempt: Spanish fallback; the dictionaries hold the translation
  { key: 'version', header: 'Versión' },
];

/** Flattens a parameter into the row of the export; the name may be missing on backend rows. */
export function toExportedParameter(param: GlobalParameter): ExportedParameter {
  return {
    key: param.key,
    name: param.name ?? '',
    value: param.value,
    version: param.version,
  };
}

/**
 * File name, without extension, of the catalog export. It carries the day of
 * the admin: `toISOString()` would use the UTC day, which from UTC-3 is already
 * tomorrow after 21:00.
 */
export function parameterExportFilename(day: Date = new Date()): string {
  const month = String(day.getMonth() + 1).padStart(2, '0');
  const date = String(day.getDate()).padStart(2, '0');
  return `parametros-globales-${day.getFullYear()}-${month}-${date}`;
}
