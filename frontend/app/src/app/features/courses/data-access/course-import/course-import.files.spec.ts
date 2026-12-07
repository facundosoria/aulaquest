import { Observable, Subject, of, throwError } from 'rxjs';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { MAX_CONTENT_FILE_BYTES } from '../course-content.models';
import type { CourseContent } from '../course-content.models';

import {
  IMPORT_FILE_SECTION_MISSING_KEY,
  IMPORT_FILE_UPLOAD_FAILED_KEY,
  ImportFileMatch,
  ImportFileUploadService,
  ImportFileUploadState,
  importFileTitle,
  importPlaceText,
  importPlacesOf,
  normalizeFileName,
  planImportFiles,
  uploadImportFiles,
} from './course-import.files';
import type { CourseImportDocument } from './course-import.schema';

function file(name: string, size = 10, type = 'application/pdf'): File {
  const created = new File(['x'], name, { type });
  if (size !== created.size) {
    Object.defineProperty(created, 'size', { value: size });
  }
  return created;
}

function documentWith(
  sections: readonly { ref: string; unitRef?: string; pending: readonly string[] }[],
  descriptions: Record<string, string> = {},
): CourseImportDocument {
  const units = new Map<
    string,
    {
      ref: string;
      name: string;
      materials: unknown[];
      pendingFiles: unknown[];
      sections: unknown[];
    }
  >();
  for (const section of sections) {
    const unitRef = section.unitRef ?? 'u1';
    const unit = units.get(unitRef) ?? {
      ref: unitRef,
      name: `Unidad ${unitRef}`,
      materials: [],
      pendingFiles: [],
      sections: [],
    };
    unit.sections.push({
      ref: section.ref,
      name: `Sección ${section.ref}`,
      isVisible: true,
      materials: [],
      quizzes: [],
      pendingFiles: section.pending.map(name => ({
        name,
        ...(descriptions[name] ? { description: descriptions[name] } : {}),
      })),
    });
    units.set(unitRef, unit);
  }
  return { units: [...units.values()] } as unknown as CourseImportDocument;
}

function content(title: string): CourseContent {
  return { id: `c-${title}`, title } as unknown as CourseContent;
}

describe('normalizeFileName', () => {
  it('ignores case, surrounding spaces and repeated spaces', () => {
    expect(normalizeFileName('  Diagrama  Clases.PDF ')).toBe('diagrama clases.pdf');
  });
});

describe('importFileTitle', () => {
  it('takes the name without its last extension', () => {
    expect(importFileTitle('Diagrama de clases.v2.pdf')).toBe('Diagrama de clases.v2');
  });

  it('keeps a name without extension or with a dot only at the start', () => {
    expect(importFileTitle('README')).toBe('README');
    expect(importFileTitle('.env')).toBe('.env');
  });
});

describe('planImportFiles', () => {
  it('matches a delivered file to the pending file with the same name, in its section', () => {
    const doc = documentWith([{ ref: 's1', pending: ['diagrama.pdf'] }]);
    const delivered = file('diagrama.pdf');

    const plan = planImportFiles(doc, [delivered]);

    expect(plan.matched).toEqual([
      {
        level: 'SECTION',
        unitRef: 'u1',
        sectionRef: 's1',
        pending: { name: 'diagrama.pdf' },
        file: delivered,
      },
    ]);
    expect(plan.missing).toEqual([]);
    expect(plan.extra).toEqual([]);
    expect(plan.rejected).toEqual([]);
  });

  it('matches names with different case and spaces', () => {
    const doc = documentWith([{ ref: 's1', pending: ['Guía  Práctica.pdf'] }]);

    const plan = planImportFiles(doc, [file('guía práctica.PDF')]);

    expect(plan.matched).toHaveLength(1);
    expect(plan.missing).toEqual([]);
  });

  it('reports the pending files without a delivered file as missing', () => {
    const doc = documentWith([{ ref: 's1', pending: ['a.pdf', 'b.pdf'] }]);

    const plan = planImportFiles(doc, [file('b.pdf')]);

    expect(plan.matched.map(match => match.pending.name)).toEqual(['b.pdf']);
    expect(plan.missing.map(item => item.pending.name)).toEqual(['a.pdf']);
  });

  it('reports the delivered files that match nothing as extra', () => {
    const doc = documentWith([{ ref: 's1', pending: ['a.pdf'] }]);
    const stray = file('otro.pdf');

    const plan = planImportFiles(doc, [file('a.pdf'), stray]);

    expect(plan.matched).toHaveLength(1);
    expect(plan.extra).toEqual([stray]);
  });

  it('rejects a file that is too large, of a type not accepted or empty, and leaves its pending file missing', () => {
    const doc = documentWith([{ ref: 's1', pending: ['big.pdf', 'tipo.exe', 'vacio.pdf'] }]);

    const plan = planImportFiles(doc, [
      file('big.pdf', MAX_CONTENT_FILE_BYTES + 1),
      file('tipo.exe', 10, 'application/octet-stream'),
      file('vacio.pdf', 0),
    ]);

    expect(plan.matched).toEqual([]);
    expect(plan.missing.map(item => item.pending.name)).toEqual([
      'big.pdf',
      'tipo.exe',
      'vacio.pdf',
    ]);
    expect(plan.rejected.map(item => item.reason)).toEqual([
      'TOO_LARGE',
      'TYPE_NOT_ALLOWED',
      'EMPTY',
    ]);
    expect(plan.extra).toEqual([]);
  });

  it('gives the first of several delivered files with the same name and the rest as extra', () => {
    const doc = documentWith([{ ref: 's1', pending: ['a.pdf'] }]);
    const first = file('a.pdf');
    const second = file('A.pdf');

    const plan = planImportFiles(doc, [first, second]);

    expect(plan.matched.map(match => match.file)).toEqual([first]);
    expect(plan.extra).toEqual([second]);
  });

  it('gives one delivered file to each pending file with the same name, in document order', () => {
    const doc = documentWith([
      { ref: 's1', pending: ['guia.pdf'] },
      { ref: 's2', pending: ['guia.pdf'] },
    ]);
    const first = file('guia.pdf');
    const second = file('guia.pdf');

    const plan = planImportFiles(doc, [first, second]);

    expect(plan.matched.map(match => [match.sectionRef, match.file])).toEqual([
      ['s1', first],
      ['s2', second],
    ]);
    expect(plan.missing).toEqual([]);
    expect(plan.extra).toEqual([]);
  });

  it('leaves the pending files without a file left when there are fewer files than pending files', () => {
    const doc = documentWith([
      { ref: 's1', pending: ['guia.pdf'] },
      { ref: 's2', pending: ['guia.pdf'] },
    ]);

    const plan = planImportFiles(doc, [file('guia.pdf')]);

    expect(plan.matched.map(match => match.sectionRef)).toEqual(['s1']);
    expect(plan.missing.map(item => item.sectionRef)).toEqual(['s2']);
  });

  it('keeps the pending files of several units apart by their unit', () => {
    const doc = documentWith([
      { ref: 's1', unitRef: 'u1', pending: ['x.pdf'] },
      { ref: 's2', unitRef: 'u2', pending: ['y.pdf'] },
    ]);

    const plan = planImportFiles(doc, [file('y.pdf')]);

    expect(plan.matched.map(match => [match.unitRef, match.sectionRef])).toEqual([['u2', 's2']]);
    expect(plan.missing.map(item => [item.unitRef, item.sectionRef])).toEqual([['u1', 's1']]);
  });

  it('matches a pending file of the unit itself, with the unit ref as its section ref', () => {
    const doc = {
      units: [
        {
          ref: 'u1',
          name: 'Unidad 1',
          materials: [],
          pendingFiles: [{ name: 'programa.pdf' }],
          sections: [],
        },
      ],
    } as unknown as CourseImportDocument;

    const plan = planImportFiles(doc, [file('programa.pdf')]);

    expect(plan.matched.map(match => [match.level, match.unitRef, match.sectionRef])).toEqual([
      ['UNIT', 'u1', 'u1'],
    ]);
    expect(plan.missing).toEqual([]);
  });

  it('reports a pending file of the unit without a delivered file as missing, at the unit level', () => {
    const doc = {
      units: [
        {
          ref: 'u1',
          name: 'Unidad 1',
          materials: [],
          pendingFiles: [{ name: 'programa.pdf' }],
          sections: [
            {
              ref: 's1',
              name: 'Identidad',
              isVisible: true,
              materials: [],
              quizzes: [],
              pendingFiles: [],
            },
          ],
        },
      ],
    } as unknown as CourseImportDocument;

    const plan = planImportFiles(doc, []);

    expect(plan.missing.map(item => [item.level, item.unitRef, item.sectionRef])).toEqual([
      ['UNIT', 'u1', 'u1'],
    ]);
  });

  it('gives a file of the unit before the subsections files with the same name', () => {
    const doc = {
      units: [
        {
          ref: 'u1',
          name: 'Unidad 1',
          materials: [],
          pendingFiles: [{ name: 'a.pdf' }],
          sections: [
            {
              ref: 's1',
              name: 'Identidad',
              isVisible: true,
              materials: [],
              quizzes: [],
              pendingFiles: [{ name: 'a.pdf' }],
            },
          ],
        },
      ],
    } as unknown as CourseImportDocument;

    const plan = planImportFiles(doc, [file('a.pdf'), file('a.pdf')]);

    expect(plan.matched.map(match => [match.level, match.sectionRef])).toEqual([
      ['UNIT', 'u1'],
      ['SECTION', 's1'],
    ]);
    expect(plan.extra).toEqual([]);
  });

  it('plans nothing for a document without pending files', () => {
    const plan = planImportFiles(documentWith([{ ref: 's1', pending: [] }]), [file('a.pdf')]);

    expect(plan.matched).toEqual([]);
    expect(plan.missing).toEqual([]);
    expect(plan.extra.map(item => item.name)).toEqual(['a.pdf']);
  });
});

describe('importPlacesOf and importPlaceText', () => {
  const translate = (key: string, params: Record<string, string>): string =>
    `${key}|${Object.entries(params)
      .map(([name, value]) => `${name}=${value}`)
      .join(',')}`;

  it('places a unit ref in its unit and a subsection ref in its unit and subsection', () => {
    const doc = {
      units: [
        {
          ref: 'u1',
          name: 'Unidad 1',
          materials: [],
          pendingFiles: [],
          sections: [
            {
              ref: 's1',
              name: 'Identidad',
              isVisible: true,
              materials: [],
              quizzes: [],
              pendingFiles: [],
            },
          ],
        },
      ],
    } as unknown as CourseImportDocument;

    const places = importPlacesOf(doc);

    expect(importPlaceText(places.get('u1'), translate)).toBe(
      'courses.import.run.files.place.unit|unit=Unidad 1',
    );
    expect(importPlaceText(places.get('s1'), translate)).toBe(
      'courses.import.run.files.place.section|unit=Unidad 1,section=Identidad',
    );
  });

  it('gives an empty text for a ref the document does not have', () => {
    expect(importPlaceText(undefined, translate)).toBe('');
  });
});

describe('uploadImportFiles', () => {
  interface ServiceStub {
    readonly service: ImportFileUploadService;
    readonly publish: Mock;
    readonly updateContent: Mock;
    readonly readContentsBySection: Mock;
  }

  function serviceStub(
    options: {
      existing?: Record<string, CourseContent[]>;
      failFor?: string;
      rowVersion?: number;
    } = {},
  ): ServiceStub {
    const publish = vi.fn(
      (_cohortId: string, draft: { title: string; file?: File }): Observable<CourseContent> => {
        if (draft.title === options.failFor) {
          return throwError(() => new Error('boom'));
        }
        return of({
          id: `new-${draft.title}`,
          title: draft.title,
          ...(options.rowVersion !== undefined ? { rowVersion: options.rowVersion } : {}),
        } as unknown as CourseContent);
      },
    );
    const updateContent = vi.fn(() => of({} as CourseContent));
    const readContentsBySection = vi.fn(() => of(options.existing ?? {}));
    const service = { publish, updateContent, readContentsBySection };
    return {
      service: service,
      publish,
      updateContent,
      readContentsBySection,
    };
  }

  function matchOf(name: string, sectionRef: string, description?: string): ImportFileMatch {
    return {
      level: 'SECTION',
      unitRef: 'u1',
      sectionRef,
      pending: { name, ...(description ? { description } : {}) },
      file: file(name),
    };
  }

  /** Runs the upload to its end and returns every state it emitted. */
  function collect(source: Observable<ImportFileUploadState>): ImportFileUploadState[] {
    const states: ImportFileUploadState[] = [];
    source.subscribe(state => states.push(state));
    return states;
  }

  it('uploads each file as a FILE content titled after the name, into its section', () => {
    const stub = serviceStub();
    const matched = [matchOf('diagrama.pdf', 's1'), matchOf('guia.docx', 's2')];

    const states = collect(
      uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1', s2: 'sec-2' }, matched),
    );

    expect(stub.publish).toHaveBeenNthCalledWith(
      1,
      'cohort-1',
      { type: 'FILE', title: 'diagrama', file: matched[0]?.file },
      'sec-1',
    );
    expect(stub.publish).toHaveBeenNthCalledWith(
      2,
      'cohort-1',
      { type: 'FILE', title: 'guia', file: matched[1]?.file },
      'sec-2',
    );
    const last = states[states.length - 1];
    expect(last).toMatchObject({ total: 2, done: 2, failed: [] });
    expect(last?.uploaded).toEqual(matched);
  });

  it('uploads one file at a time and emits the state before and after each one', () => {
    const pending = new Subject<CourseContent>();
    const publish = vi.fn(() => pending.asObservable());
    const service = {
      publish,
      updateContent: vi.fn(),
      readContentsBySection: vi.fn(() => of({})),
    } as unknown as ImportFileUploadService;
    const matched = [matchOf('a.pdf', 's1'), matchOf('b.pdf', 's1')];

    const states: ImportFileUploadState[] = [];
    uploadImportFiles(service, 'cohort-1', { s1: 'sec-1' }, matched).subscribe(state =>
      states.push(state),
    );

    expect(publish).toHaveBeenCalledTimes(1);
    expect(states.at(-1)).toMatchObject({ done: 0, current: 'a.pdf' });

    pending.next({ id: 'c-a', title: 'a' } as unknown as CourseContent);
    pending.complete();

    expect(publish).toHaveBeenCalledTimes(2);
    expect(states.at(-1)).toMatchObject({ done: 1, current: 'b.pdf' });
  });

  it('keeps going after a file fails and reports the failure with its section', () => {
    const stub = serviceStub({ failFor: 'mal' });
    const matched = [matchOf('mal.pdf', 's1'), matchOf('bien.pdf', 's1')];

    const states = collect(uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, matched));

    expect(stub.publish).toHaveBeenCalledTimes(2);
    expect(states.at(-1)).toMatchObject({
      total: 2,
      done: 1,
      failed: [{ file: 'mal.pdf', sectionRef: 's1', messageKey: IMPORT_FILE_UPLOAD_FAILED_KEY }],
    });
    expect(states.at(-1)?.uploaded.map(match => match.file.name)).toEqual(['bien.pdf']);
  });

  it('fails a file whose section is not in the course instead of uploading it', () => {
    const stub = serviceStub();

    const states = collect(
      uploadImportFiles(stub.service, 'cohort-1', {}, [matchOf('a.pdf', 's9')]),
    );

    expect(stub.publish).not.toHaveBeenCalled();
    expect(states.at(-1)?.failed).toEqual([
      { file: 'a.pdf', sectionRef: 's9', messageKey: IMPORT_FILE_SECTION_MISSING_KEY },
    ]);
  });

  it('does not upload again a file whose section already has a content with the same title', () => {
    const stub = serviceStub({ existing: { 'sec-1': [content('Diagrama')] } });
    const matched = [matchOf('diagrama.pdf', 's1')];

    const states = collect(uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, matched));

    expect(stub.readContentsBySection).toHaveBeenCalledWith('cohort-1', ['sec-1']);
    expect(stub.publish).not.toHaveBeenCalled();
    expect(states.at(-1)).toMatchObject({ done: 1, failed: [] });
    expect(states.at(-1)?.uploaded).toEqual(matched);
  });

  it('uploads anyway when the contents of the section cannot be read', () => {
    const stub = serviceStub();
    stub.readContentsBySection.mockReturnValueOnce(throwError(() => new Error('down')));

    const states = collect(
      uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, [matchOf('a.pdf', 's1')]),
    );

    expect(stub.publish).toHaveBeenCalledTimes(1);
    expect(states.at(-1)).toMatchObject({ done: 1, failed: [] });
  });

  it('sets the description of the pending file on the uploaded content when it has one', () => {
    const stub = serviceStub({ rowVersion: 3 });

    collect(
      uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, [
        matchOf('a.pdf', 's1', 'Diagrama de clases'),
      ]),
    );

    expect(stub.updateContent).toHaveBeenCalledWith(
      'new-a',
      { description: 'Diagrama de clases' },
      3,
    );
  });

  it('counts the file as uploaded when only its description cannot be set', () => {
    const stub = serviceStub({ rowVersion: 3 });
    stub.updateContent.mockReturnValueOnce(throwError(() => new Error('412')));

    const states = collect(
      uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, [
        matchOf('a.pdf', 's1', 'Diagrama'),
      ]),
    );

    expect(states.at(-1)).toMatchObject({ done: 1, failed: [] });
  });

  it('emits a single state with nothing to do when there are no matched files', () => {
    const stub = serviceStub();

    const states = collect(uploadImportFiles(stub.service, 'cohort-1', {}, []));

    expect(states).toEqual([{ total: 0, done: 0, failed: [], uploaded: [], contents: [] }]);
    expect(stub.publish).not.toHaveBeenCalled();
  });

  describe('retry of a file that failed on the network or with a gateway error', () => {
    beforeEach(() => {
      vi.useFakeTimers();
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    it('retries once after 1500 ms when the first attempt fails on the network, and uploads it', () => {
      const stub = serviceStub();
      stub.publish.mockReturnValueOnce(throwError(() => ({ status: 0 })));
      const matched = [matchOf('a.pdf', 's1')];

      const states = collect(uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, matched));

      expect(stub.publish).toHaveBeenCalledTimes(1);
      vi.advanceTimersByTime(1499);
      expect(stub.publish).toHaveBeenCalledTimes(1);
      vi.advanceTimersByTime(1);
      expect(stub.publish).toHaveBeenCalledTimes(2);
      expect(stub.publish).toHaveBeenNthCalledWith(
        2,
        'cohort-1',
        { type: 'FILE', title: 'a', file: matched[0]?.file },
        'sec-1',
      );
      expect(states.at(-1)).toMatchObject({ done: 1, failed: [] });
      expect(states.at(-1)?.uploaded).toEqual(matched);
    });

    it('retries a 503 the same way', () => {
      const stub = serviceStub();
      stub.publish.mockReturnValueOnce(throwError(() => ({ status: 503 })));

      const states = collect(
        uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, [matchOf('a.pdf', 's1')]),
      );
      vi.advanceTimersByTime(1500);

      expect(stub.publish).toHaveBeenCalledTimes(2);
      expect(states.at(-1)).toMatchObject({ done: 1, failed: [] });
    });

    it('does not retry a 400', () => {
      const stub = serviceStub();
      stub.publish.mockReturnValueOnce(throwError(() => ({ status: 400 })));

      const states = collect(
        uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, [matchOf('a.pdf', 's1')]),
      );
      vi.advanceTimersByTime(10_000);

      expect(stub.publish).toHaveBeenCalledTimes(1);
      expect(states.at(-1)).toMatchObject({
        done: 0,
        failed: [{ file: 'a.pdf', sectionRef: 's1', messageKey: IMPORT_FILE_UPLOAD_FAILED_KEY }],
      });
    });

    it('fails the file after the second failure, with the same key, and does not retry again', () => {
      const stub = serviceStub();
      stub.publish
        .mockReturnValueOnce(throwError(() => ({ status: 0 })))
        .mockReturnValueOnce(throwError(() => ({ status: 0 })));

      const states = collect(
        uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, [matchOf('a.pdf', 's1')]),
      );
      vi.advanceTimersByTime(10_000);

      expect(stub.publish).toHaveBeenCalledTimes(2);
      expect(states.at(-1)).toMatchObject({
        done: 0,
        failed: [{ file: 'a.pdf', sectionRef: 's1', messageKey: IMPORT_FILE_UPLOAD_FAILED_KEY }],
      });
    });

    it('a file that fails twice does not stop the next files', () => {
      const stub = serviceStub();
      stub.publish
        .mockReturnValueOnce(throwError(() => ({ status: 0 })))
        .mockReturnValueOnce(throwError(() => ({ status: 504 })));
      const matched = [matchOf('a.pdf', 's1'), matchOf('b.pdf', 's1')];

      const states = collect(uploadImportFiles(stub.service, 'cohort-1', { s1: 'sec-1' }, matched));
      vi.advanceTimersByTime(10_000);

      expect(stub.publish).toHaveBeenCalledTimes(3);
      expect(states.at(-1)).toMatchObject({
        total: 2,
        done: 1,
        failed: [{ file: 'a.pdf', sectionRef: 's1', messageKey: IMPORT_FILE_UPLOAD_FAILED_KEY }],
      });
      expect(states.at(-1)?.uploaded.map(match => match.file.name)).toEqual(['b.pdf']);
    });
  });
});
