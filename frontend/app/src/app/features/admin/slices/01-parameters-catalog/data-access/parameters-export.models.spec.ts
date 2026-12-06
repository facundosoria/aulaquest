import { GlobalParameter } from './global-parameter.model';
import {
  PARAMETER_CSV_COLUMNS,
  parameterExportFilename,
  toExportedParameter,
} from './parameters-export.models';

describe('parameterExportFilename', () => {
  it('should name the file with the day of the admin, not the UTC day', () => {
    // GIVEN 23:30 on the 9th in the local time of the admin; in UTC-3 it is already the 10th in UTC
    const lateEvening = new Date(2026, 9, 9, 23, 30);

    // WHEN
    const filename = parameterExportFilename(lateEvening);

    // THEN
    expect(filename).toBe('parametros-globales-2026-10-09');
  });

  it('should pad the month and the day with a zero', () => {
    // GIVEN just after midnight on the 5th of January, local time
    const earlyMorning = new Date(2026, 0, 5, 0, 5);

    // WHEN
    const filename = parameterExportFilename(earlyMorning);

    // THEN
    expect(filename).toBe('parametros-globales-2026-01-05');
  });

  it('should use today when no day is given', () => {
    // GIVEN the current day, read from the local calendar
    const today = new Date();
    const expected = parameterExportFilename(today);

    // WHEN
    const filename = parameterExportFilename();

    // THEN
    expect(filename).toBe(expected);
  });
});

describe('toExportedParameter', () => {
  it('should keep the key, the name, the value and the version', () => {
    // GIVEN
    const parameter: GlobalParameter = {
      key: 'PAR-01',
      name: 'Intentos diarios',
      description: 'Límite de envíos',
      value: 10,
      version: 3,
      status: 'CONFIRMED',
    };

    // WHEN
    const row = toExportedParameter(parameter);

    // THEN
    expect(row).toEqual({ key: 'PAR-01', name: 'Intentos diarios', value: 10, version: 3 });
  });

  it('should export an empty name when the backend sends none', () => {
    // GIVEN a backend row without descriptive metadata
    const bare: GlobalParameter = { key: 'PAR-19', value: 5, version: 2, status: 'CANDIDATE' };

    // WHEN
    const row = toExportedParameter(bare);

    // THEN
    expect(row.name).toBe('');
  });
});

describe('PARAMETER_CSV_COLUMNS', () => {
  it('should read the headers the admin expects, in order', () => {
    // GIVEN the columns of the catalog CSV
    // WHEN
    const headers = PARAMETER_CSV_COLUMNS.map(column => column.header);

    // THEN
    expect(headers).toEqual(['Clave', 'Nombre', 'Valor', 'Versión']);
    expect(PARAMETER_CSV_COLUMNS.map(column => column.key)).toEqual([
      'key',
      'name',
      'value',
      'version',
    ]);
  });
});
