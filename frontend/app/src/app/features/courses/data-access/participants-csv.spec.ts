import { CohortParticipant } from './cohort-participant.models';
import {
  PARTICIPANT_CSV_COLUMNS,
  ParticipantCsvColumn,
  ParticipantCsvLabels,
  formatCsvDateTime,
  participantsCsv,
} from './participants-csv';

const LABELS: ParticipantCsvLabels = {
  header: {
    fullName: 'Nombre completo',
    email: 'Email',
    studentNumber: 'Legajo',
    role: 'Rol',
    groups: 'Grupos',
    status: 'Estado',
    enrolled: 'Fecha de inscripción',
    lastConnection: 'Última conexión',
  },
  role: role => ({ STUDENT: 'Estudiante', PROFESSOR: 'Profesor' })[role as string] ?? role,
  status: status => ({ VALIDATED: 'Activo', PENDING: 'Pendiente' })[status] ?? status,
};

function participant(overrides: Partial<CohortParticipant> = {}): CohortParticipant {
  return {
    id: 'p-1',
    userId: 'u-1',
    fullName: 'Román Riquelme',
    email: 'usuario70@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
    studentNumber: '12345',
    groups: [{ id: 'g-1', courseCohortId: 'c-1', name: 'Grupo Alpha' }],
    enrolledDatetime: '2026-03-01T08:30:00',
    lastConnectionDatetime: '2026-03-15T12:05:00',
    ...overrides,
  };
}

/** The lines of a CSV without its BOM and the empty line after the last CRLF. */
function lines(csv: string): string[] {
  return csv.replace('﻿', '').split('\r\n').slice(0, -1);
}

describe('participantsCsv', () => {
  it('writes every column in the order of the file, with the header first', () => {
    const csv = participantsCsv([participant()], PARTICIPANT_CSV_COLUMNS, LABELS, 'es-AR');

    expect(lines(csv)).toEqual([
      'Nombre completo;Email;Legajo;Rol;Grupos;Estado;Fecha de inscripción;Última conexión',
      `Román Riquelme;usuario70@example.com;12345;Estudiante;Grupo Alpha;Activo;${formatCsvDateTime(
        '2026-03-01T08:30:00',
        'es-AR',
      )};${formatCsvDateTime('2026-03-15T12:05:00', 'es-AR')}`,
    ]);
  });

  it('keeps only the chosen columns, always in the order of the file', () => {
    const chosen: ParticipantCsvColumn[] = ['status', 'email', 'fullName'];

    expect(lines(participantsCsv([participant()], chosen, LABELS, 'es-AR'))).toEqual([
      'Nombre completo;Email;Estado',
      'Román Riquelme;usuario70@example.com;Activo',
    ]);
  });

  it('keeps the order of the participants it receives, one row each', () => {
    const csv = participantsCsv(
      [participant({ fullName: 'Bea' }), participant({ id: 'p-2', fullName: 'Ana' })],
      ['fullName'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)).toEqual(['Nombre completo', 'Bea', 'Ana']);
  });

  it('builds the name from first and last name when there is no full name', () => {
    const csv = participantsCsv(
      [participant({ fullName: '  ', firstName: ' Lucía ', lastName: 'Gómez' })],
      ['fullName'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)[1]).toBe('Lucía Gómez');
  });

  it('joins every group and falls back to the single group of older responses', () => {
    const several = participant({
      groups: [
        { id: 'g-1', courseCohortId: 'c-1', name: 'Alpha' },
        { id: 'g-2', courseCohortId: 'c-1', name: 'Beta' },
      ],
    });
    const legacy = participant({ groups: undefined, groupName: 'Turno noche' });
    const none = participant({ groups: [], groupName: null });

    const csv = participantsCsv([several, legacy, none], ['groups'], LABELS, 'es-AR');

    expect(lines(csv)).toEqual(['Grupos', 'Alpha, Beta', 'Turno noche', '']);
  });

  it('names the role and the status the way the table shows them', () => {
    const csv = participantsCsv(
      [participant({ role: 'PROFESSOR', status: 'PENDING' })],
      ['role', 'status'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)[1]).toBe('Profesor;Pendiente');
  });

  it('leaves the dates and the student ID empty when the participant has none', () => {
    const csv = participantsCsv(
      [
        participant({
          studentNumber: undefined,
          enrolledDatetime: null,
          lastConnectionDatetime: null,
        }),
      ],
      ['studentNumber', 'enrolled', 'lastConnection'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)[1]).toBe(';;');
  });

  it('writes only a recorded connection, never the enrollment or the current time in its place', () => {
    const neverLoggedIn = participant({ lastConnectionDatetime: null });

    const csv = participantsCsv([neverLoggedIn], ['enrolled', 'lastConnection'], LABELS, 'es-AR');

    expect(lines(csv)[1]).toBe(`${formatCsvDateTime('2026-03-01T08:30:00', 'es-AR')};`);
  });

  it('quotes a value that holds the separator so the columns do not shift', () => {
    const csv = participantsCsv(
      [participant({ fullName: 'Pérez; Juan' })],
      ['fullName', 'email'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)[1]).toBe('"Pérez; Juan";usuario70@example.com');
  });

  it('writes only the header when no participant matches the filters', () => {
    expect(lines(participantsCsv([], ['email', 'role'], LABELS, 'es-AR'))).toEqual(['Email;Rol']);
  });

  it('neutralizes a name or an email that would run as a formula', () => {
    const csv = participantsCsv(
      [participant({ fullName: '=HYPERLINK("http://x","click")', email: '@cmd' })],
      ['fullName', 'email'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)).toEqual([
      'Nombre completo;Email',
      '"\'=HYPERLINK(""http://x"",""click"")";\'@cmd',
    ]);
  });

  it('neutralizes a group name that starts with a sign', () => {
    const csv = participantsCsv(
      [participant({ groups: [{ id: 'g-1', courseCohortId: 'c-1', name: '+Alpha' }] })],
      ['groups'],
      LABELS,
      'es-AR',
    );

    expect(lines(csv)).toEqual(['Grupos', "'+Alpha"]);
  });
});

describe('formatCsvDateTime', () => {
  it('writes day, month, year, hour and minute in the given locale', () => {
    const value = formatCsvDateTime('2026-03-15T12:05:00', 'es-AR');

    expect(value).toContain('15/03/2026');
    expect(value).toContain('12:05');
  });

  it('uses the 24-hour clock and no comma, so a spreadsheet reads it as a date', () => {
    const value = formatCsvDateTime('2026-03-15T20:05:00', 'es-AR');

    expect(value).toBe('15/03/2026 20:05');
    expect(value).not.toContain(',');
    expect(value).not.toMatch(/[ap]\.\s?m\./);
  });

  it('returns nothing for a missing or unreadable date', () => {
    expect(formatCsvDateTime(null, 'es-AR')).toBe('');
    expect(formatCsvDateTime(undefined, 'es-AR')).toBe('');
    expect(formatCsvDateTime('no es una fecha', 'es-AR')).toBe('');
  });
});
