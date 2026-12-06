import { CsvColumn } from '../../../../../core/services/export.service';
import { GlobalParameter } from './global-parameter.model';

/** Row of the parameters export: what the admin reads, not the whole registry entry. */
export type ExportedParameter = Record<string, unknown> & {
  key: string;
  name: string;
  value: unknown;
  version: number;
};

/** Columns of the parameters CSV, with the headers the admin reads. */
export const PARAMETER_CSV_COLUMNS: CsvColumn<ExportedParameter>[] = [
  { key: 'key', header: 'Clave' },
  { key: 'name', header: 'Nombre' },
  { key: 'value', header: 'Valor' },
  { key: 'version', header: 'Versión' },
];

/**
 * Flattens the registry the Backoffice returns for the JSON and CSV downloads.
 *
 * @param parameters parameters as the backend sent them.
 * @returns one row per parameter; a parameter without a name exports an empty one.
 */
export function toExportRows(parameters: readonly GlobalParameter[]): ExportedParameter[] {
  return parameters.map(parameter => ({
    key: parameter.key,
    name: parameter.name ?? '',
    value: parameter.value,
    version: parameter.version,
  }));
}

/** Tab of the catalog a download belongs to: the parameters of one tab, never both. */
export type ParameterExportTab = 'course' | 'system';

/** Formats the Backoffice builds; JSON and CSV are built in the browser. */
export type ParameterFileFormat = 'PDF' | 'XLSX';

/** Extension of the saved file per format; a new format adds its entry here. */
export const PARAMETER_FILE_EXTENSIONS: Readonly<Record<ParameterFileFormat, string>> = {
  PDF: 'pdf',
  XLSX: 'xlsx',
};

/** Name of each tab inside a file name. */
const TAB_FILE_NAMES: Readonly<Record<ParameterExportTab, string>> = {
  course: 'curso',
  system: 'sistema',
};

/**
 * Name of the downloaded file, without extension. It carries the day of the admin:
 * `toISOString()` would use the UTC day, which from UTC-3 is already tomorrow after 21:00.
 *
 * @param now moment of the download.
 * @param tab tab of the catalog the file holds.
 */
export function parameterExportFilename(now: Date, tab: ParameterExportTab): string {
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `parametros-${TAB_FILE_NAMES[tab]}-${now.getFullYear()}-${month}-${day}`;
}
