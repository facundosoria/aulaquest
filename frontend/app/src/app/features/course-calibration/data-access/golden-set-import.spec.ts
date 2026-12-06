import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { CourseGoldenSetImportsService } from './course-calibration-api';
import {
  checkRow,
  csvTemplate,
  ImportRow,
  parseCsv,
  parseTranscript,
  rowsFromCsv,
  rowsFromJson,
} from './golden-set-import';

const SCORES = { AUTONOMY: 80, CLARITY: 70, PROGRESSION: 75, COMPLIANCE: 90, EFFICIENCY: 60 };

const ROW: ImportRow = {
  author: 'Docente',
  challengeContext: { statement: 'Sumar una lista' },
  transcript: [
    { role: 'STUDENT', content: 'No sé por dónde empezar', position: 0 },
    { role: 'TUTOR', content: '¿Qué datos tenés?', position: 1 },
  ],
  reference_scores: SCORES,
};

describe('golden set import parsing', () => {
  it('reads quoted CSV cells with commas, line breaks and doubled quotes', () => {
    const records = parseCsv('a,b\r\n"uno, dos","línea 1\nlínea 2"\n"dijo ""hola""",x\n\n');

    expect(records).toEqual([
      ['a', 'b'],
      ['uno, dos', 'línea 1\nlínea 2'],
      ['dijo "hola"', 'x'],
    ]);
  });

  it('reads a transcript with one message per line and rejects an unknown role', () => {
    expect(parseTranscript('STUDENT: hola\nalumno: sigo\nTUTOR: ¿qué probaste?')).toEqual([
      { role: 'STUDENT', content: 'hola', position: 0 },
      { role: 'STUDENT', content: 'sigo', position: 1 },
      { role: 'TUTOR', content: '¿qué probaste?', position: 2 },
    ]);
    expect(parseTranscript('PROFE: hola')).toBeNull();
  });

  it('turns the CSV template into one row that can be imported', () => {
    const rows = rowsFromCsv(csvTemplate());

    expect(rows).toHaveLength(1);
    expect(rows[0].issues).toEqual([]);
    expect(rows[0].row?.reference_scores).toEqual(SCORES);
    expect(rows[0].row?.transcript).toHaveLength(2);
  });

  it('says which CSV row fails and why', () => {
    const csv = [
      'author,statement,transcript,AUTONOMY,CLARITY,PROGRESSION,COMPLIANCE,EFFICIENCY',
      'Ana,Enunciado,"STUDENT: hola",80,70,75,90,60',
      ',Enunciado,"PROFE: hola",80,70,75,90,101',
    ].join('\n');

    const [ok, bad] = rowsFromCsv(csv);

    expect(ok.issues).toEqual([]);
    expect(bad.number).toBe(2);
    expect(bad.issues).toEqual(['transcript', 'context-or-author', 'referenceScores']);
  });

  it('reads JSON as a list or as { rows } and marks what cannot be read', () => {
    expect(rowsFromJson(JSON.stringify([ROW]))[0].issues).toEqual([]);
    expect(rowsFromJson(JSON.stringify({ rows: [ROW, 3] }))[1].issues).toEqual(['invalid-row']);
    expect(rowsFromJson('{no es json')[0].issues).toEqual(['invalid-row']);
    expect(rowsFromJson('{"otra":1}')[0].issues).toEqual(['invalid-row']);
  });

  it('applies the service rules to a row', () => {
    expect(checkRow(ROW)).toEqual([]);
    expect(
      checkRow({ ...ROW, transcript: [{ role: 'STUDENT', content: '  ', position: 0 }] }),
    ).toEqual(['transcript']);
    expect(checkRow({ ...ROW, reference_scores: { ...SCORES, CLARITY: 7.5 } })).toEqual([
      'referenceScores',
    ]);
  });

  it('flags an author or statement that is not text instead of throwing', () => {
    const odd = { ...ROW, author: 5, challengeContext: { statement: 7 } } as unknown as ImportRow;

    expect(checkRow(odd)).toEqual(['context-or-author']);
  });

  it('keeps a line without a role prefix as part of the previous message', () => {
    expect(parseTranscript('TUTOR: mirá este código\nconst a = 1;\nSTUDENT: gracias')).toEqual([
      { role: 'TUTOR', content: 'mirá este código\nconst a = 1;', position: 0 },
      { role: 'STUDENT', content: 'gracias', position: 1 },
    ]);
    expect(parseTranscript('sin rol')).toBeNull();
  });
});

describe('evaluation status and imports (wire contract)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('creates, validates, fixes a row and commits a batch', () => {
    const service = TestBed.inject(CourseGoldenSetImportsService);
    service.create('c1', 'gs1', 'CSV', [ROW], 'key-1').subscribe();
    service.validate('c1', 'b1').subscribe();
    service.replaceRow('c1', 'b1', 2, ROW).subscribe();
    service.commit('c1', 'b1').subscribe();

    const create = http.expectOne('/api/llm/courses/c1/golden-set-imports');
    expect(create.request.headers.get('Idempotency-Key')).toBe('key-1');
    expect(create.request.body).toEqual({
      golden_set_version_id: 'gs1',
      format: 'CSV',
      rows: [ROW],
    });
    expect(
      http.expectOne('/api/llm/courses/c1/golden-set-imports/b1/validate').request.method,
    ).toBe('POST');
    expect(http.expectOne('/api/llm/courses/c1/golden-set-imports/b1/rows/2').request.method).toBe(
      'PATCH',
    );
    expect(http.expectOne('/api/llm/courses/c1/golden-set-imports/b1/commit').request.method).toBe(
      'POST',
    );
    create.flush({ id: 'b1', state: 'PENDING', rows: 1 });
  });
});
