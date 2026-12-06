import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ApplicationRef, signal } from '@angular/core';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';

import { LanguageCatalogService, parseTechnologyCatalog } from './language-catalog.service';

const URL = '/api/practical-challenge/technology-catalog';

/** Wire shape of one technology (snake_case, as the backend serializes it). */
function wireEntry(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    id: 'java',
    version: '1',
    technology: 'java',
    framework: null,
    runtime: 'java',
    supported_roles: ['PROFESSOR', 'STUDENT'],
    execution_roles: ['BACKEND'],
    capabilities: [],
    available: true,
    availability_reason: null,
    language: 'JAVA',
    display_name: 'Java',
    extensions: ['java'],
    default_file: 'Main.java',
    available_frontend_kinds: ['none', 'angular'],
    evaluation: {
      applicable_dimensions: ['correctness', 'performance', 'complexity', 'style'],
      available_style_checks: ['NAMING', 'LONG_METHOD'],
      default_style_checks: ['NAMING'],
    },
    ...overrides,
  };
}

function wireCatalog(technologies: unknown[]): Record<string, unknown> {
  return { catalog_version: 1, technologies };
}

const JAVASCRIPT = wireEntry({
  id: 'javascript',
  language: 'JAVASCRIPT',
  display_name: 'JavaScript',
  extensions: ['cjs', 'js', 'mjs'],
  default_file: 'src/index.js',
  available_frontend_kinds: ['none'],
  evaluation: {
    applicable_dimensions: ['correctness'],
    available_style_checks: [],
    default_style_checks: [],
  },
});
const SQL = wireEntry({
  id: 'sql-query',
  language: 'SQL',
  display_name: 'SQL',
  extensions: ['sql'],
  default_file: 'starter.sql',
  available_frontend_kinds: ['none'],
});
const TYPESCRIPT_UNAVAILABLE = wireEntry({
  id: 'typescript',
  language: 'TYPESCRIPT',
  display_name: 'TypeScript',
  available: false,
  availability_reason: 'No toolchain installed',
  extensions: [],
  default_file: null,
  available_frontend_kinds: [],
  evaluation: null,
});
const CSHARP = wireEntry({
  id: 'csharp',
  language: 'CSHARP',
  display_name: 'C#',
  extensions: ['cs'],
  default_file: 'Program.cs',
  available_frontend_kinds: ['none'],
});
const ANGULAR = wireEntry({
  id: 'angular',
  framework: 'angular',
  language: null,
  display_name: 'Angular',
  available: true,
  extensions: [],
  default_file: null,
  available_frontend_kinds: [],
  evaluation: null,
});

describe('LanguageCatalogService', () => {
  const user_id = signal<string | null>('professor');
  let http: HttpTestingController;
  let service: LanguageCatalogService;
  beforeEach(() => {
    user_id.set('professor');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: TokenStoreService, useValue: { userId: user_id } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(LanguageCatalogService);
  });
  afterEach(() => http.verify());

  it('shares the catalog within a session and maps the snake_case metadata', async () => {
    TestBed.tick();
    expect(service.state()).toBe('loading');
    http.expectOne(URL).flush(wireCatalog([wireEntry(), JAVASCRIPT, SQL, CSHARP, ANGULAR]));
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.state()).toBe('ready');
    expect(service.languages().map(language => language.code)).toEqual([
      'JAVA',
      'JAVASCRIPT',
      'SQL',
      'CSHARP',
    ]);
    expect(service.descriptor('JAVA')).toEqual({
      code: 'JAVA',
      name: 'Java',
      extensions: ['java'],
      defaultFile: 'Main.java',
      applicableDimensions: ['correctness', 'performance', 'complexity', 'style'],
      availableStyleChecks: ['NAMING', 'LONG_METHOD'],
      defaultStyleChecks: ['NAMING'],
      availableFrontendKinds: ['none', 'angular'],
    });
    expect(service.descriptor('JAVASCRIPT')?.defaultFile).toBe('src/index.js');
    expect(service.descriptor('JAVASCRIPT')?.availableFrontendKinds).toEqual(['none']);
    expect(service.descriptor('CSHARP')?.name).toBe('C#');
    expect(TestBed.inject(LanguageCatalogService)).toBe(service);
    http.expectNone(URL);
  });

  it('reads refactoring rubric metadata separately from the language metadata', async () => {
    TestBed.tick();
    http.expectOne(URL).flush(
      wireCatalog([
        wireEntry({
          evaluation: {
            applicable_dimensions: ['correctness', 'performance', 'complexity', 'style'],
            available_style_checks: ['NAMING', 'LONG_METHOD'],
            default_style_checks: ['NAMING'],
            refactoring: {
              applicable_dimensions: ['correctness', 'complexity', 'style'],
              available_style_checks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
              default_style_checks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
            },
          },
        }),
      ]),
    );
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();

    expect(service.descriptor('JAVA')?.refactoring).toEqual({
      applicableDimensions: ['correctness', 'complexity', 'style'],
      availableStyleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
      defaultStyleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
    });
  });

  it('reads the challenge language from the language field, never from the technology id', async () => {
    TestBed.tick();
    http.expectOne(URL).flush(wireCatalog([wireEntry(), SQL]));
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.descriptor('SQL')?.defaultFile).toBe('starter.sql');
    expect(service.descriptor('sql-query')).toBeUndefined();
    expect(service.definition('SQL').monacoId).toBe('sql');
  });

  it('lists unavailable languages with their reason but without authoring metadata', async () => {
    TestBed.tick();
    http.expectOne(URL).flush(wireCatalog([wireEntry(), TYPESCRIPT_UNAVAILABLE, ANGULAR]));
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.languages().map(language => language.code)).toEqual(['JAVA']);
    expect(service.unavailable()).toEqual([
      { code: 'TYPESCRIPT', name: 'TypeScript', reason: 'No toolchain installed' },
    ]);
    expect(service.descriptor('TYPESCRIPT')).toBeUndefined();
    // A published challenge keeps its immutable language readable.
    expect(service.definition('TYPESCRIPT').label).toBe('TypeScript');
  });

  it('exposes an explicit error and no languages when the catalog fails', async () => {
    TestBed.tick();
    http.expectOne(URL).flush({}, { status: 503, statusText: 'Unavailable' });
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.state()).toBe('error');
    expect(service.failed()).toBe(true);
    expect(service.languages()).toEqual([]);
    expect(service.descriptor('JAVA')).toBeUndefined();
  });

  it('treats a malformed payload as an error instead of falling back to Java', async () => {
    TestBed.tick();
    http.expectOne(URL).flush([{ code: 'JAVA', name: 'Java' }]);
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.state()).toBe('error');
    expect(service.languages()).toEqual([]);
  });

  it('retries the same request after a failure', async () => {
    TestBed.tick();
    http.expectOne(URL).flush({}, { status: 503, statusText: 'Unavailable' });
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    service.reload();
    TestBed.tick();
    http.expectOne(URL).flush(wireCatalog([wireEntry()]));
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.state()).toBe('ready');
    expect(service.languages().map(language => language.code)).toEqual(['JAVA']);
  });

  it('clears the cache on logout and reloads for a new session', async () => {
    TestBed.tick();
    http.expectOne(URL).flush(wireCatalog([wireEntry()]));
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    user_id.set(null);
    TestBed.tick();
    expect(service.languages()).toEqual([]);
    expect(service.state()).toBe('loading');
    user_id.set('student');
    TestBed.tick();
    http.expectOne(URL).flush(wireCatalog([wireEntry()]));
  });

  describe('parseTechnologyCatalog', () => {
    // The interceptor camel-cases the wire keys before the parser runs.
    const java = {
      id: 'java',
      available: true,
      framework: null,
      language: 'JAVA',
      displayName: 'Java',
      extensions: ['java'],
      defaultFile: 'Main.java',
      availableFrontendKinds: ['none'],
      evaluation: {
        applicableDimensions: ['correctness'],
        availableStyleChecks: [],
        defaultStyleChecks: [],
      },
    };
    const catalog = (...technologies: unknown[]): Record<string, unknown> => ({
      catalogVersion: 1,
      technologies,
    });

    it('defaults to none when availableFrontendKinds is missing', () => {
      const { availableFrontendKinds: _omitted, ...withoutKinds } = java;
      expect(
        parseTechnologyCatalog(catalog(withoutKinds)).languages[0].availableFrontendKinds,
      ).toEqual(['none']);
    });

    it('normalizes malformed or mal-typed availableFrontendKinds to none without invalidating the catalog', () => {
      const parsed = parseTechnologyCatalog(
        catalog(
          { ...java, availableFrontendKinds: 'not-an-array' },
          { ...java, language: 'A', availableFrontendKinds: [123, null] },
          { ...java, language: 'B', availableFrontendKinds: null },
        ),
      );
      expect(parsed.languages.map(language => language.availableFrontendKinds)).toEqual([
        ['none'],
        ['none'],
        ['none'],
      ]);
    });

    it('guarantees none is always included and without duplicates', () => {
      const parsed = parseTechnologyCatalog(
        catalog(
          { ...java, availableFrontendKinds: ['angular', 'typescript'] },
          { ...java, language: 'B', availableFrontendKinds: ['none', 'angular', 'none'] },
        ),
      );
      expect(parsed.languages[0].availableFrontendKinds).toEqual(['none', 'angular', 'typescript']);
      expect(parsed.languages[1].availableFrontendKinds).toEqual(['none', 'angular']);
    });

    it('skips framework entries and entries without a language', () => {
      const parsed = parseTechnologyCatalog(
        catalog(java, { ...java, id: 'java-spring', framework: 'spring', language: 'JAVA' }),
      );
      expect(parsed.languages.map(language => language.code)).toEqual(['JAVA']);
    });

    it('rejects a catalog that is not the versioned envelope', () => {
      expect(() => parseTechnologyCatalog(null)).toThrow('Invalid technology catalog');
      expect(() => parseTechnologyCatalog([java])).toThrow('Invalid technology catalog');
      expect(() => parseTechnologyCatalog({ technologies: [java] })).toThrow(
        'unsupported catalog version',
      );
      expect(() => parseTechnologyCatalog({ catalogVersion: 2, technologies: [java] })).toThrow(
        'unsupported catalog version',
      );
    });

    it('rejects malformed entries instead of dropping them', () => {
      expect(() => parseTechnologyCatalog(catalog({}))).toThrow('malformed entry');
      expect(() => parseTechnologyCatalog(catalog({ ...java, available: 'yes' }))).toThrow(
        'malformed entry',
      );
      expect(() => parseTechnologyCatalog(catalog({ ...java, displayName: undefined }))).toThrow(
        'no language code or display name',
      );
    });

    it('rejects an available language without authoring metadata', () => {
      expect(() => parseTechnologyCatalog(catalog({ ...java, defaultFile: null }))).toThrow(
        'lacks authoring metadata',
      );
      expect(() => parseTechnologyCatalog(catalog({ ...java, extensions: 'java' }))).toThrow(
        'lacks authoring metadata',
      );
      expect(() => parseTechnologyCatalog(catalog({ ...java, evaluation: null }))).toThrow(
        'lacks authoring metadata',
      );
      expect(() =>
        parseTechnologyCatalog(
          catalog({ ...java, evaluation: { ...java.evaluation, defaultStyleChecks: [1] } }),
        ),
      ).toThrow('lacks authoring metadata');
    });

    it('rejects duplicate language codes', () => {
      expect(() => parseTechnologyCatalog(catalog(java, { ...java, id: 'other' }))).toThrow(
        'duplicate language JAVA',
      );
    });

    it('accepts an unavailable language with empty metadata', () => {
      const parsed = parseTechnologyCatalog(
        catalog({
          id: 'csharp',
          available: false,
          language: 'CSHARP',
          displayName: 'C#',
          availabilityReason: 'Disabled',
          evaluation: null,
          defaultFile: null,
        }),
      );
      expect(parsed.languages).toEqual([]);
      expect(parsed.unavailable).toEqual([{ code: 'CSHARP', name: 'C#', reason: 'Disabled' }]);
    });
  });
});
