import { GlobalParameter } from './global-parameter.model';
import {
  PARAMETER_CSV_COLUMNS,
  PARAMETER_FILE_EXTENSIONS,
  parameterExportFilename,
  toExportRows,
} from './parameter-export';

describe('toExportRows', () => {
  it('keeps the key, name, value and version of every parameter', () => {
    const parameters: GlobalParameter[] = [
      { key: 'PAR-01', name: 'Intentos diarios', value: 10, version: 1, status: 'CONFIRMED' },
    ];

    expect(toExportRows(parameters)).toEqual([
      { key: 'PAR-01', name: 'Intentos diarios', value: 10, version: 1 },
    ]);
  });

  it('exports an empty name for a parameter the backend sent without one', () => {
    const rows = toExportRows([{ key: 'PAR-19', value: 5, version: 2, status: 'CANDIDATE' }]);

    expect(rows[0].name).toBe('');
  });

  it('does not leak descriptive metadata into the file', () => {
    const rows = toExportRows([
      {
        key: 'PAR-01',
        value: 1,
        version: 1,
        status: 'CONFIRMED',
        description: 'x',
        consumers: ['T03'],
      },
    ]);

    expect(Object.keys(rows[0]).sort()).toEqual(['key', 'name', 'value', 'version']);
  });

  it('returns no rows when there are no parameters', () => {
    expect(toExportRows([])).toEqual([]);
  });
});

describe('parameterExportFilename', () => {
  it('names the file after the tab and the day of the download', () => {
    const day = new Date(2026, 9, 9, 12, 0);

    expect(parameterExportFilename(day, 'system')).toBe('parametros-sistema-2026-10-09');
    expect(parameterExportFilename(day, 'course')).toBe('parametros-curso-2026-10-09');
  });

  it('uses the local day of the admin, not the UTC one, late in the evening', () => {
    // 23:30 local is already the next day in UTC for any zone west of Greenwich.
    const lateEvening = new Date(2026, 9, 9, 23, 30);

    expect(parameterExportFilename(lateEvening, 'course')).toBe('parametros-curso-2026-10-09');
  });

  it('pads the month and the day', () => {
    expect(parameterExportFilename(new Date(2026, 0, 5, 8, 0), 'system')).toBe(
      'parametros-sistema-2026-01-05',
    );
  });
});

describe('PARAMETER_FILE_EXTENSIONS', () => {
  it('gives each file format the extension of the saved file', () => {
    expect(PARAMETER_FILE_EXTENSIONS).toEqual({ PDF: 'pdf', XLSX: 'xlsx' });
  });
});

describe('PARAMETER_CSV_COLUMNS', () => {
  it('uses the headers the admin reads', () => {
    expect(PARAMETER_CSV_COLUMNS.map(column => column.header)).toEqual([
      'Clave',
      'Nombre',
      'Valor',
      'Versión',
    ]);
  });
});
