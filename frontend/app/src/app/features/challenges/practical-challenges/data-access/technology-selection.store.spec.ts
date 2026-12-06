import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { effect } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { fakeLanguageCatalog, provideFakeLanguageCatalog } from './language-catalog-testing';
import { JAVA_LANGUAGE } from './language-registry';
import { TechnologyOption, toChallengeComposition } from './technology-selection.models';
import { TechnologySelectionStore } from './technology-selection.store';

const URL = '/api/practical-challenge/technology-catalog/composition';
const STACKS_URL = '/api/practical-challenge/technology-catalog/composition-capabilities';

function option(id: string, overrides: Partial<TechnologyOption> = {}): TechnologyOption {
  return {
    id,
    name: id,
    language: null,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: [],
    ...overrides,
  };
}

function pair(
  challengeType: string,
  available: boolean,
  reason: string | null = null,
): TechnologyOption['combinations'][number] {
  return { challengeType, frontendKind: 'none', persistenceKind: 'none', available, reason };
}

const CATALOG = [
  option('java'),
  option('javascript', { language: 'JAVASCRIPT', kind: 'dual' }),
  option('typescript', { language: 'TYPESCRIPT', kind: 'dual' }),
  option('angular', { kind: 'frontend' }),
];

function resolved(selection: string[], extra: Record<string, unknown> = {}): object {
  return {
    catalog_version: 1,
    selection,
    status: 'RESOLVED',
    language: 'JAVA',
    frontend_kind: 'ANGULAR',
    composition_version: 1,
    components: [],
    ...extra,
  };
}

describe('TechnologySelectionStore', () => {
  let store: TechnologySelectionStore;
  let http: HttpTestingController;

  async function settle(): Promise<void> {
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeLanguageCatalog([], { options: CATALOG }),
        TechnologySelectionStore,
      ],
    });
    store = TestBed.inject(TechnologySelectionStore);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks nothing until something is picked', async () => {
    await settle();
    http.expectNone(URL);
    expect(store.state()).toBe('idle');
    expect(store.resolved()).toBe(false);
  });

  it('sends the same set whatever order the boxes were ticked in', async () => {
    store.toggle('angular', true);
    store.toggle('java', true);
    await settle();
    const first = http.expectOne(URL);
    expect(first.request.body).toEqual({ technologies: ['java', 'angular'] });
    first.flush(resolved(['java', 'angular']));
    await settle();
    const firstAnswer = store.result();

    store.toggle('angular', false);
    store.toggle('java', false);
    await settle();
    store.toggle('java', true);
    store.toggle('angular', true);
    await settle();
    const second = http.expectOne(URL);
    expect(second.request.body).toEqual({ technologies: ['java', 'angular'] });
    second.flush(resolved(['java', 'angular']));
    await settle();

    expect(store.selection()).toEqual(['java', 'angular']);
    expect(store.result()).toEqual(firstAnswer);
    expect(store.resolved()).toBe(true);
  });

  it('asks again when the challenge type changes and sends it', async () => {
    store.toggle('java', true);
    await settle();
    http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
    await settle();

    store.challengeType.set('BUG_FIXING');
    await settle();
    const again = http.expectOne(URL);
    expect(again.request.body).toEqual({ technologies: ['java'], challenge_type: 'BUG_FIXING' });
    again.flush({
      catalog_version: 1,
      selection: ['java'],
      status: 'UNSUPPORTED',
      unsupported_reason: 'combination_unavailable',
      message: 'No template',
    });
    await settle();
    expect(store.resolved()).toBe(false);
    expect(store.result()?.unsupportedReason).toBe('combination_unavailable');
  });

  it('ignores the answer of a request a newer pick replaced', async () => {
    store.toggle('java', true);
    await settle();
    const stale = http.expectOne(URL);

    store.toggle('angular', true);
    await settle();
    const current = http.expectOne(URL);
    current.flush(resolved(['java', 'angular']));
    await settle();
    expect(stale.cancelled).toBe(true);
    expect(store.result()?.selection).toEqual(['java', 'angular']);
    expect(store.resolved()).toBe(true);
  });

  it('is not resolved while the answer belongs to another pick', async () => {
    store.toggle('java', true);
    await settle();
    http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
    await settle();
    expect(store.resolved()).toBe(true);

    store.toggle('angular', true);
    await settle();
    expect(store.state()).toBe('loading');
    expect(store.resolved()).toBe(false);
    http.expectOne(URL);
  });

  it('shows the clarification of a standalone JavaScript pick and sends the answer', async () => {
    store.toggle('javascript', true);
    await settle();
    http.expectOne(URL).flush({
      catalog_version: 1,
      selection: ['javascript'],
      status: 'NEEDS_CLARIFICATION',
      questions: [
        {
          id: 'execution_function',
          technologies: ['javascript'],
          options: ['BACKEND', 'FRONTEND'],
          reason: 'Either',
        },
      ],
      message: 'Say whether it executes as BACKEND or FRONTEND',
    });
    await settle();
    expect(store.asksFunction()).toBe(true);
    expect(store.questions().map(question => question.options)).toEqual([['BACKEND', 'FRONTEND']]);
    expect(store.resolved()).toBe(false);

    store.chooseFunction('FRONTEND');
    await settle();
    const answered = http.expectOne(URL);
    expect(answered.request.body).toEqual({
      technologies: ['javascript'],
      execution_function: 'FRONTEND',
    });
    answered.flush(
      resolved(['javascript'], {
        language: 'JAVASCRIPT',
        frontend_kind: 'NONE',
        execution_function: 'FRONTEND',
      }),
    );
    await settle();
    expect(store.resolved()).toBe(true);
    expect(store.asksFunction()).toBe(true);
    expect(store.result()?.executionFunction).toBe('FRONTEND');

    store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
    await settle();
    expect(http.expectOne(URL).request.body).toEqual({
      technologies: ['javascript'],
      challenge_type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      execution_function: 'FRONTEND',
    });
  });

  it('exposes every question the backend asks and answers a technology one by ticking it', async () => {
    store.toggle('angular', true);
    await settle();
    http.expectOne(URL).flush({
      catalog_version: 1,
      selection: ['angular'],
      status: 'NEEDS_CLARIFICATION',
      questions: [
        { id: 'backend', technologies: ['angular'], options: ['java'], reason: 'Needs a backend' },
        { id: 'other', technologies: ['angular'], options: ['X'], reason: 'Another one' },
      ],
      message: 'Pick the backend that goes with Angular',
    });
    await settle();
    expect(store.questions().map(question => question.id)).toEqual(['backend', 'other']);
    expect(store.asksFunction()).toBe(false);
    expect(store.resolved()).toBe(false);

    store.answerWithTechnology('java');
    await settle();
    const answered = http.expectOne(URL);
    expect(answered.request.body).toEqual({ technologies: ['java', 'angular'] });
    answered.flush(resolved(['java', 'angular'], { frontend_kind: 'ANGULAR' }));
    await settle();
    expect(store.questions()).toEqual([]);
    expect(store.resolved()).toBe(true);
  });

  it('drops the function answer when the pick changes', async () => {
    store.toggle('javascript', true);
    store.chooseFunction('BACKEND');
    await settle();
    http.expectOne(URL);
    store.toggle('java', true);
    await settle();
    expect(http.expectOne(URL).request.body).toEqual({ technologies: ['java', 'javascript'] });
    expect(store.chosenFunction()).toBeNull();
  });

  it('reports a failed request as retryable and never as resolved', async () => {
    store.toggle('java', true);
    await settle();
    http.expectOne(URL).flush({}, { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(store.state()).toBe('error');
    expect(store.resolved()).toBe(false);

    store.retry();
    await settle();
    http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
    await settle();
    expect(store.resolved()).toBe(true);
  });

  it('explains why a technology cannot be ticked, whatever the current type', () => {
    const unavailable = option('angular', {
      available: false,
      reason: 'Angular frontend stack is not configured for composition',
    });
    expect(store.disabledReason(unavailable)).toBe(
      'Angular frontend stack is not configured for composition',
    );
    const limited = option('java', {
      combinations: [pair('BUG_FIXING', false, 'No template')],
    });
    expect(store.disabledReason(limited)).toBe('No template');
    store.challengeType.set('SQL_QUERY');
    expect(store.disabledReason(limited)).toBe('No template');
  });

  it('offers every entry under a VPCR challenge so the incompatible ones read as disabled', () => {
    fakeLanguageCatalog().options.set([
      option('java', { language: 'JAVA' }),
      option('sql', { language: 'SQL', kind: 'neutral' }),
      option('angular', { kind: 'frontend' }),
      option('h2', { kind: 'persistence' }),
    ]);
    store.challengeType.set('VIRTUAL_PEER_CODE_REVIEW');

    expect(store.offeredOptions().map(entry => entry.id)).toEqual(['java', 'sql', 'angular', 'h2']);
    const [java, sql, angular, h2] = store.options();
    expect(store.disabledReason(java)).toBeNull();
    expect(store.disabledReason(sql)).toBeNull();
    expect(store.disabledReason(angular)).toBe('technologySelector.vpcrNotAllowed');
    expect(store.disabledReason(h2)).toBe('technologySelector.vpcrNotAllowed');
  });

  it('keeps the catalog reason of an unavailable entry over the VPCR one', () => {
    const unavailableJava = option('java', {
      language: 'JAVA',
      available: false,
      reason: 'The base image is not published',
    });
    store.challengeType.set('VIRTUAL_PEER_CODE_REVIEW');

    expect(store.disabledReason(unavailableJava)).toBe('The base image is not published');
  });

  describe('under a VPCR challenge', () => {
    const LANGUAGES = [
      option('java', { language: 'JAVA' }),
      option('javascript', { language: 'JAVASCRIPT', kind: 'dual' }),
      option('angular', { language: 'TYPESCRIPT', framework: 'angular', kind: 'frontend' }),
    ];

    beforeEach(() => fakeLanguageCatalog().options.set(LANGUAGES));

    it('replaces the pick instead of adding a second base language', async () => {
      store.challengeType.set('VIRTUAL_PEER_CODE_REVIEW');
      store.toggle('java', true);
      await settle();
      http.match(URL);

      store.toggle('javascript', true);
      await settle();

      expect(store.selection()).toEqual(['javascript']);
      const request = http.expectOne(URL);
      expect(request.request.body).toEqual({
        technologies: ['javascript'],
        challenge_type: 'VIRTUAL_PEER_CODE_REVIEW',
      });
    });

    it('keeps the first standalone language when the type becomes VPCR', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('angular', true);
      await settle();
      http.match(URL);
      expect(store.selection()).toEqual(['java', 'angular']);

      store.challengeType.set('VIRTUAL_PEER_CODE_REVIEW');
      await settle();
      http.match(URL);

      expect(store.selection()).toEqual(['java']);
      expect(store.dropped()).toEqual(['angular']);
    });
  });

  describe('technology and modality picked together', () => {
    const JAVA = option('java', {
      language: 'JAVA',
      combinations: [pair('ALGORITHMS', true), pair('SQL_QUERY', false, 'Java has no SQL')],
    });
    const SQL = option('sql', {
      language: 'SQL',
      kind: 'neutral',
      combinations: [
        pair('ALGORITHMS', false, 'SQL only supports SQL_QUERY'),
        pair('SQL_QUERY', true),
      ],
    });

    beforeEach(() => {
      fakeLanguageCatalog().options.set([JAVA, SQL]);
    });

    it('keeps SQL selectable under the initial modality', () => {
      store.challengeType.set('ALGORITHMS');
      expect(store.disabledReason(SQL)).toBeNull();
      expect(store.disabledReason(JAVA)).toBeNull();
    });

    it('keeps the modality when SQL is picked and asks the resolver about that pair', async () => {
      store.challengeType.set('ALGORITHMS');
      store.toggle('sql', true);
      expect(store.challengeType()).toBe('ALGORITHMS');
      await settle();
      expect(http.expectOne(URL).request.body).toEqual({
        technologies: ['sql'],
        challenge_type: 'ALGORITHMS',
      });
    });

    it('keeps the modality when the picked technology already accepts it', () => {
      store.challengeType.set('ALGORITHMS');
      store.toggle('java', true);
      expect(store.challengeType()).toBe('ALGORITHMS');
    });

    it('never moves the modality when a technology that does not take it is ticked', () => {
      store.challengeType.set('ALGORITHMS');
      store.toggle('sql', true);
      expect(store.challengeType()).toBe('ALGORITHMS');
      expect(store.typeMoved()).toBeNull();
    });

    it('reports nothing when the picked technology accepts the current modality', () => {
      store.challengeType.set('ALGORITHMS');
      store.toggle('java', true);
      expect(store.typeMoved()).toBeNull();
    });

    it('reports nothing when no modality was chosen yet', () => {
      store.toggle('sql', true);
      expect(store.typeMoved()).toBeNull();
    });

    it('does not send an SQL query together with another technology', async () => {
      store.challengeType.set('SQL_QUERY');
      store.toggle('sql', true);
      store.toggle('java', true);
      await settle();
      expect(store.selection()).toEqual(['sql']);
      expect(http.expectOne(URL).request.body).toEqual({
        technologies: ['sql'],
        challenge_type: 'SQL_QUERY',
      });
    });

    it('does not move the modality for a technology that accepts none', () => {
      const none = option('legacy', { combinations: [pair('ALGORITHMS', false, 'Off')] });
      fakeLanguageCatalog().options.set([none]);
      store.challengeType.set('SQL_QUERY');
      store.toggle('legacy', true);
      expect(store.challengeType()).toBe('SQL_QUERY');
      http.match(URL);
    });
  });
  // B1: the modality belongs to the author. These are the B0 characterization cases, flipped on purpose.
  describe('the store never rewrites the modality', () => {
    const JAVA = option('java', {
      language: 'JAVA',
      combinations: [pair('BUG_FIXING', true), pair('ALGORITHMS', true)],
    });
    const CSHARP = option('csharp', {
      language: 'CSHARP',
      combinations: [pair('BUG_FIXING', false, 'Not for C#'), pair('ALGORITHMS', true)],
    });
    const SQL = option('sql', {
      language: 'SQL',
      kind: 'neutral',
      combinations: [pair('BUG_FIXING', false), pair('ALGORITHMS', false), pair('SQL_QUERY', true)],
    });

    beforeEach(() => fakeLanguageCatalog().options.set([JAVA, CSHARP, SQL]));

    it('keeps a chosen BUG_FIXING when C# is ticked, even though C# does not offer it', () => {
      store.challengeType.set('BUG_FIXING');
      store.toggle('csharp', true);
      expect(store.challengeType()).toBe('BUG_FIXING');
      http.match(URL);
    });

    it('keeps the modality whatever the order the technologies are ticked and unticked in', () => {
      for (const sequence of [
        ['csharp', 'java'],
        ['java', 'csharp'],
        ['java', 'java', 'csharp'],
      ]) {
        store.replace([]);
        store.challengeType.set('BUG_FIXING');
        for (const id of sequence) store.toggle(id, !store.selection().includes(id));
        expect(store.challengeType()).toBe('BUG_FIXING');
      }
      http.match(URL);
    });

    it('leaves BUG_FIXING alone when Java is ticked', () => {
      store.challengeType.set('BUG_FIXING');
      store.toggle('java', true);
      expect(store.challengeType()).toBe('BUG_FIXING');
      http.match(URL);
    });

    it('leaves the modality alone when SQL is ticked and unticked, so SQL can be removed directly', () => {
      store.challengeType.set('BUG_FIXING');
      store.toggle('sql', true);
      expect(store.challengeType()).toBe('BUG_FIXING');
      store.toggle('sql', false);
      expect(store.selection()).toEqual([]);
      expect(store.challengeType()).toBe('BUG_FIXING');
      http.match(URL);
    });

    it('does not bring back the modality of an earlier SQL pick', () => {
      store.challengeType.set('SQL_QUERY');
      store.toggle('sql', true);
      store.challengeType.set('BUG_FIXING');
      store.toggle('sql', false);
      store.toggle('java', true);
      expect(store.challengeType()).toBe('BUG_FIXING');
      http.match(URL);
    });
  });

  describe('SQL query and H2 transitions', () => {
    const OPTIONS = [
      option('java', { language: 'JAVA' }),
      option('csharp', { language: 'CSHARP' }),
      option('javascript', { language: 'JAVASCRIPT', kind: 'dual' }),
      option('angular', { kind: 'frontend' }),
      option('sql-query', {
        language: 'SQL',
        kind: 'neutral',
        combinations: [pair('ALGORITHMS_WITH_AUTOMATIC_TESTS', false), pair('SQL_QUERY', true)],
      }),
      option('h2', { kind: 'persistence' }),
    ];

    beforeEach(() => fakeLanguageCatalog().options.set(OPTIONS));

    it('keeps the modality after SQL is unticked and permits a multi-technology pick', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('sql-query', true);
      expect(store.selection()).toEqual(['sql-query']);
      expect(store.challengeType()).toBe('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      await settle();
      expect(http.expectOne(URL).request.body).toEqual({
        technologies: ['sql-query'],
        challenge_type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      });

      store.toggle('sql-query', false);
      expect(store.selection()).toEqual([]);
      expect(store.challengeType()).toBe('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('angular', true);
      expect(store.selection()).toEqual(['java', 'angular']);
      await settle();
      expect(http.expectOne(URL).request.body).toEqual({
        technologies: ['java', 'angular'],
        challenge_type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      });
    });

    it('sends H2 persistence with Java without changing the modality', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('sql-query', true);
      expect(store.selection()).toEqual(['java', 'h2']);
      expect(store.challengeType()).toBe('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      await settle();
      const request = http.expectOne(URL);
      expect(request.request.body).toEqual({
        technologies: ['java', 'h2'],
        challenge_type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      });
      request.flush(resolved(['java', 'h2'], { persistence_kind: 'H2', frontend_kind: 'NONE' }));
      await settle();
      expect(store.result()?.persistenceKind).toBe('H2');
    });

    it('removes H2 with Java and exposes a brief notice', async () => {
      store.toggle('java', true);
      store.toggle('h2', true);
      store.toggle('java', false);
      expect(store.selection()).toEqual([]);
      expect(store.h2RemovedWithJava()).toBe(true);
      await settle();
      http.expectNone(URL);
    });

    it('removes the H2 persistence when the SQL row that stood for it is unticked', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      await settle();
      http.expectOne(URL);

      store.toggle('sql-query', true);
      expect(store.selection()).toEqual(['java', 'h2']);
      await settle();
      http.expectOne(URL);

      store.toggle('sql-query', false);
      expect(store.selection()).toEqual(['java']);
      expect(store.challengeType()).toBe('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      expect(store.h2RemovedWithJava()).toBe(false);
      await settle();
      http.expectOne(URL);
    });

    it('does not combine SQL with C# or let another technology join SQL', async () => {
      store.challengeType.set('SQL_QUERY');
      store.toggle('csharp', true);
      store.toggle('sql-query', true);
      expect(store.selection()).toEqual(['csharp']);
      store.toggle('csharp', false);
      store.toggle('sql-query', true);
      store.toggle('java', true);
      expect(store.selection()).toEqual(['sql-query']);
      await settle();
      expect(http.expectOne(URL).request.body).toEqual({
        technologies: ['sql-query'],
        challenge_type: 'SQL_QUERY',
      });
    });

    it('does not pick H2 when the catalog marks it unavailable', () => {
      fakeLanguageCatalog().options.set(
        OPTIONS.map(entry =>
          entry.id === 'h2'
            ? { ...entry, available: false, reason: 'Base template missing' }
            : entry,
        ),
      );
      store.toggle('java', true);
      store.toggle('sql-query', true);
      expect(store.selection()).toEqual(['java']);
    });
  });
  it('invalidates a resolved answer synchronously when the type changes', async () => {
    store.toggle('java', true);
    await settle();
    http.expectOne(URL).flush(resolved(['java']));
    await settle();
    expect(store.resolved()).toBe(true);
    store.challengeType.set('BUG_FIXING');
    expect(store.resolved()).toBe(false);
    expect(store.result()).toBeUndefined();
    await settle();
    http.expectOne(URL);
  });

  it('keeps unknown ids for rejection instead of resolving the known subset', async () => {
    store.replace(['java', 'unknown']);
    await settle();
    const request = http.expectOne(URL);
    expect(request.request.body).toEqual({ technologies: ['java', 'unknown'] });
    request.flush(resolved(['java', 'unknown']));
    await settle();
    expect(store.selection()).toEqual(['java', 'unknown']);
    expect(store.resolved()).toBe(false);
  });

  describe('under a type that shows one file', () => {
    const LANGUAGES = [
      option('java', { language: 'JAVA' }),
      option('javascript', { language: 'JAVASCRIPT', kind: 'dual' }),
      option('angular', { language: 'TYPESCRIPT', framework: 'angular', kind: 'frontend' }),
      option('h2', { kind: 'persistence' }),
      // The catalog publishes SQL as a SQL query language only, as the preview mock does.
      option('sql-query', {
        language: 'SQL',
        kind: 'neutral',
        combinations: [pair('SQL_QUERY', true), pair('BUG_HUNTING', false, 'No template')],
      }),
    ];

    beforeEach(() => fakeLanguageCatalog().options.set(LANGUAGES));

    it('keeps the inline type when SQL is picked: SQL is the language of the file', async () => {
      store.challengeType.set('CODE_COMPLETION');
      store.toggle('sql-query', true);
      await settle();

      expect(store.challengeType()).toBe('CODE_COMPLETION');
      expect(store.selection()).toEqual(['sql-query']);
      const request = http.expectOne(URL);
      expect(request.request.body).toEqual({
        technologies: ['sql-query'],
        challenge_type: 'CODE_COMPLETION',
      });
    });

    it('never sends how JavaScript executes once the type shows one file', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('javascript', true);
      store.chooseFunction('BACKEND');
      await settle();
      http.match(URL);

      store.challengeType.set('BUG_HUNTING');
      await settle();

      const request = http.expectOne(URL);
      expect(request.request.body).toEqual({
        technologies: ['javascript'],
        challenge_type: 'BUG_HUNTING',
      });
    });

    it('no longer moves another type to SQL_QUERY when SQL is picked', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('sql-query', true);
      await settle();

      expect(store.challengeType()).toBe('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      http.match(URL);
    });

    it('replaces the pick instead of adding to it', async () => {
      store.challengeType.set('BUG_HUNTING');
      store.toggle('java', true);
      store.toggle('javascript', true);
      await settle();

      expect(store.singleTechnology()).toBe(true);
      expect(store.selection()).toEqual(['javascript']);
      http.match(URL);
    });

    it('keeps the first standalone language when the type changes and says what it dropped', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('angular', true);
      await settle();
      expect(store.selection()).toEqual(['java', 'angular']);

      store.challengeType.set('CODE_COMPLETION');
      await settle();

      expect(store.selection()).toEqual(['java']);
      expect(store.dropped()).toEqual(['angular']);
      store.toggle('javascript', true);
      expect(store.dropped()).toEqual([]);
      http.match(URL);
    });

    it('forgets what it dropped once the type takes several technologies again', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('angular', true);
      store.challengeType.set('BUG_HUNTING');
      await settle();
      expect(store.dropped()).toEqual(['angular']);

      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      await settle();

      expect(store.dropped()).toEqual([]);
      http.match(URL);
    });

    it('forgets what it dropped when the pick is replaced for another challenge', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('angular', true);
      store.challengeType.set('CODE_COMPLETION');
      await settle();
      expect(store.dropped()).toEqual(['angular']);

      store.replace([]);

      expect(store.dropped()).toEqual([]);
      http.match(URL);
    });

    it('marks a framework or a persistence as not standalone only for that type', () => {
      const [java, , angular, h2] = LANGUAGES;
      expect(store.notStandaloneForType(angular)).toBe(false);

      store.challengeType.set('BUG_HUNTING');

      expect(store.notStandaloneForType(angular)).toBe(true);
      expect(store.notStandaloneForType(h2)).toBe(true);
      expect(store.notStandaloneForType(java)).toBe(false);
    });

    it('replaces SQL with another language instead of locking the pick', async () => {
      store.challengeType.set('BUG_HUNTING');
      store.toggle('sql-query', true);
      store.toggle('java', true);
      await settle();

      expect(store.selection()).toEqual(['java']);
      expect(store.challengeType()).toBe('BUG_HUNTING');
      store.toggle('sql-query', true);
      store.toggle('javascript', true);
      await settle();

      expect(store.selection()).toEqual(['javascript']);
      http.match(URL);
    });

    it('picks SQL as the file language after Java, never as its H2 database', async () => {
      store.challengeType.set('CODE_COMPLETION');
      store.toggle('java', true);
      store.toggle('sql-query', true);
      await settle();

      expect(store.selection()).toEqual(['sql-query']);
      http.match(URL);
    });

    it('never blocks one language with another: the pick holds a single one', () => {
      fakeLanguageCatalog().options.set([...LANGUAGES, option('csharp', { language: 'CSHARP' })]);
      store.challengeType.set('BUG_HUNTING');
      store.toggle('csharp', true);

      expect(Object.values(store.technologyBlocks()).every(code => code === null)).toBe(true);
      store.toggle('sql-query', true);
      expect(Object.values(store.technologyBlocks()).every(code => code === null)).toBe(true);
      http.match(URL);
    });

    it('never asks how JavaScript executes: the challenge is never run', async () => {
      store.challengeType.set('BUG_HUNTING');
      store.toggle('javascript', true);
      await settle();
      http.expectOne(URL).flush(
        resolved(['javascript'], {
          language: 'JAVASCRIPT',
          execution_function: 'BACKEND',
          questions: [
            { id: 'execution_function', selection: ['javascript'], options: ['BACKEND'] },
          ],
        }),
      );
      await settle();

      expect(store.asksFunction()).toBe(false);
      expect(store.functionBlocks()).toEqual([]);
      store.chooseFunction('FRONTEND');
      expect(store.chosenFunction()).toBeNull();
    });

    it('leaves the other types combinable', async () => {
      store.challengeType.set('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      store.toggle('java', true);
      store.toggle('angular', true);
      await settle();

      expect(store.singleTechnology()).toBe(false);
      expect(store.selection()).toEqual(['java', 'angular']);
      expect(store.dropped()).toEqual([]);
      http.match(URL);
    });
  });

  describe('web stacks of the backend', () => {
    const STACKS = {
      max_components: 3,
      capabilities: [],
      web_stacks: [
        {
          stack_id: 'java-spring-boot-h2',
          technology_id: 'java',
          framework: 'spring-boot',
          persistence: 'h2',
          mode: 'server',
          available: true,
        },
        {
          stack_id: 'java-javalin-h2',
          technology_id: 'java',
          framework: 'javalin',
          persistence: 'h2',
          mode: 'server',
          available: false,
          unavailable_reason: 'The base image is not published',
        },
      ],
    };

    async function readStacks(answer: object = STACKS): Promise<void> {
      store.openStacks();
      await settle();
      http.expectOne(STACKS_URL).flush(answer);
      await settle();
    }

    describe('which stacks a screen draws', () => {
      const BOTH = {
        max_components: 3,
        capabilities: [],
        web_stacks: [
          {
            stack_id: 'spring-boot',
            technology_id: 'java',
            framework: 'spring-boot',
            persistence: 'none',
            mode: 'server',
            available: true,
          },
          {
            stack_id: 'aspnet-core',
            technology_id: 'csharp',
            framework: 'aspnet-core',
            persistence: 'none',
            mode: 'server',
            available: true,
          },
          {
            stack_id: 'aspnet-core-efcore-sqlite',
            technology_id: 'csharp',
            framework: 'aspnet-core',
            persistence: 'sqlite',
            mode: 'server',
            available: false,
            unavailable_reason: 'The base image is not published',
          },
        ],
      };
      const ids = (): string[] => store.offeredStacks().map(stack => stack.id);

      beforeEach(() => {
        fakeLanguageCatalog().options.set([
          option('java', {
            language: 'JAVA',
            combinations: [pair('ALGORITHMS', true), pair('BUG_FIXING', true)],
          }),
          option('csharp', {
            language: 'CSHARP',
            combinations: [pair('ALGORITHMS', true), pair('BUG_HUNTING', true)],
          }),
        ]);
      });

      it('offers the stacks of every technology while nothing is ticked, so the stack can lead', async () => {
        store.challengeType.set('ALGORITHMS');
        await readStacks(BOTH);

        expect(ids()).toEqual(['spring-boot', 'aspnet-core', 'aspnet-core-efcore-sqlite']);
      });

      it('leaves out the stacks of another technology once Java is ticked, ASP.NET included', async () => {
        store.challengeType.set('ALGORITHMS');
        await readStacks(BOTH);

        store.toggle('java', true);

        expect(ids()).toEqual(['spring-boot']);
        expect(store.stackOptions().map(stack => stack.id)).toContain('aspnet-core');
        http.match(URL);
      });

      it('leaves out the stacks of a technology the chosen modality does not offer', async () => {
        store.challengeType.set('BUG_FIXING');
        await readStacks(BOTH);

        expect(ids()).toEqual(['spring-boot']);

        store.challengeType.set('BUG_HUNTING');
        expect(ids()).toEqual(['aspnet-core', 'aspnet-core-efcore-sqlite']);
        http.match(URL);
      });

      it('draws no stack for a VPCR challenge and drops one a previous modality chose', async () => {
        store.challengeType.set('ALGORITHMS');
        await readStacks(BOTH);
        store.toggle('java', true);
        await settle();
        http.match(URL);
        store.chooseStack('spring-boot');
        expect(store.chosenStackId()).toBe('spring-boot');

        store.challengeType.set('VIRTUAL_PEER_CODE_REVIEW');
        await settle();
        http.match(URL);

        expect(ids()).toEqual([]);
        expect(store.chosenStackId()).toBeNull();
        // The selector still draws, with only its "no specific stack" card.
        expect(store.stackSelectorVisible()).toBe(true);
      });

      it('shows the stack selector only when a stack can be offered or the challenge is VPCR', async () => {
        // Nothing read yet and not a VPCR challenge: there is nothing to draw.
        store.challengeType.set('ALGORITHMS');
        await settle();
        http.match(URL);
        expect(store.stackSelectorVisible()).toBe(false);

        store.challengeType.set('VIRTUAL_PEER_CODE_REVIEW');
        await settle();
        http.match(URL);
        expect(store.stackSelectorVisible()).toBe(true);
      });

      it('hides every stack of another technology under refactoring once C# is ticked', async () => {
        fakeLanguageCatalog().options.set([
          option('java', {
            language: 'JAVA',
            combinations: [pair('REFACTORING', true), pair('BUG_FIXING', true)],
          }),
          option('csharp', {
            language: 'CSHARP',
            combinations: [pair('REFACTORING', true), pair('BUG_FIXING', true)],
          }),
        ]);
        store.challengeType.set('REFACTORING');
        await readStacks({
          max_components: 3,
          capabilities: [],
          web_stacks: [
            {
              stack_id: 'spring-boot-h2',
              technology_id: 'java',
              persistence: 'jpa_h2',
              available: true,
            },
            {
              stack_id: 'spring-boot',
              technology_id: 'java',
              persistence: 'none',
              available: true,
            },
            {
              stack_id: 'aspnet-core',
              technology_id: 'csharp',
              persistence: 'none',
              available: true,
            },
          ],
        });

        store.toggle('csharp', true);

        expect(ids()).toEqual([]);
        http.match(URL);
      });

      it('hides the ASP.NET stacks for bug fixing and refactoring even with nothing ticked', async () => {
        store.challengeType.set('BUG_FIXING');
        await readStacks(BOTH);
        expect(ids()).toEqual(['spring-boot']);

        store.challengeType.set('REFACTORING');
        expect(ids()).not.toContain('aspnet-core');
        expect(ids()).not.toContain('aspnet-core-efcore-sqlite');
        http.match(URL);
      });

      it('hides what the backend publishes as unsupported for the type', async () => {
        store.challengeType.set('ALGORITHMS');
        await readStacks({
          ...BOTH,
          web_stacks: [
            { ...BOTH.web_stacks[0], unsupported_challenge_types: ['ALGORITHMS'] },
            { ...BOTH.web_stacks[1], unsupported_challenge_types: [] },
          ],
        });

        expect(ids()).toEqual(['aspnet-core']);
        http.match(URL);
      });

      describe('the final check before creation', () => {
        const check = async (answer: object): Promise<boolean | undefined> => {
          let outcome: boolean | undefined;
          store.revalidate().subscribe(value => (outcome = value));
          const request = http.expectOne(URL);
          pending = request.request.body as Record<string, unknown>;
          request.flush(answer);
          await settle();
          return outcome;
        };
        let pending: Record<string, unknown> = {};

        it('asks the resolver again with the chosen stack and accepts a resolved answer', async () => {
          store.challengeType.set('ALGORITHMS');
          await readStacks(BOTH);
          store.toggle('java', true);
          store.chooseStack('spring-boot');
          await settle();
          http.match(URL);

          expect(await check(resolved(['java']))).toBe(true);
          expect(pending).toEqual({
            technologies: ['java'],
            challenge_type: 'ALGORITHMS',
            stack_id: 'spring-boot',
          });
        });

        it('sends no stack when none was chosen', async () => {
          store.toggle('java', true);
          await settle();
          http.match(URL);

          expect(await check(resolved(['java']))).toBe(true);
          expect('stack_id' in pending).toBe(false);
        });

        it('refuses what the resolver does not resolve', async () => {
          store.toggle('java', true);
          await settle();
          http.match(URL);

          expect(
            await check({
              catalog_version: 1,
              selection: ['java'],
              status: 'UNSUPPORTED',
              unsupported_reason: 'stack_mismatch',
              message: 'No',
            }),
          ).toBe(false);
        });

        it('refuses when the check itself fails', async () => {
          store.toggle('java', true);
          await settle();
          http.match(URL);
          let outcome: boolean | undefined;
          store.revalidate().subscribe(value => (outcome = value));
          http.expectOne(URL).flush('boom', { status: 500, statusText: 'Server error' });
          await settle();

          expect(outcome).toBe(false);
        });
      });

      it('keeps the stack that is chosen, so it can be changed', async () => {
        store.challengeType.set('ALGORITHMS');
        await readStacks(BOTH);

        store.chooseStack('spring-boot');

        expect(store.chosenStackId()).toBe('spring-boot');
        expect(ids()).toContain('spring-boot');
        http.match(URL);
      });

      it('keeps an unavailable stack of an offered technology, with its reason, instead of hiding it', async () => {
        store.challengeType.set('BUG_HUNTING');
        await readStacks(BOTH);

        const unavailable = store
          .offeredStacks()
          .find(stack => stack.id === 'aspnet-core-efcore-sqlite');

        expect(unavailable?.available).toBe(false);
        expect(unavailable?.reasonCode).toBe('The base image is not published');
      });

      it('offers none when the platform published none, as before', async () => {
        await readStacks({ max_components: 3, capabilities: [], web_stacks: [] });

        expect(ids()).toEqual([]);
      });
    });

    it('reads nothing about stacks until a screen offers them', async () => {
      await settle();

      http.expectNone(STACKS_URL);
      expect(store.stackOptions()).toEqual([]);
      expect(store.chosenStackId()).toBeNull();
    });

    it('reads the stacks the capability model publishes, with the catalog name of each technology', async () => {
      fakeLanguageCatalog().options.set([option('java', { name: 'Java' })]);

      await readStacks();

      expect(store.stackOptions()).toEqual([
        {
          id: 'java-spring-boot-h2',
          technologyId: 'java',
          technology: 'Java',
          framework: 'spring-boot',
          persistence: 'h2',
          available: true,
          reasonCode: null,
        },
        {
          id: 'java-javalin-h2',
          technologyId: 'java',
          technology: 'Java',
          framework: 'javalin',
          persistence: 'h2',
          available: false,
          reasonCode: 'The base image is not published',
        },
      ]);
    });

    it('offers no stack when the answer carries none', async () => {
      await readStacks({ max_components: 3, capabilities: [] });

      expect(store.stackOptions()).toEqual([]);
    });

    /** Picks Java, so the stack of its backend has a technology to back. */
    async function pickJava(): Promise<void> {
      store.replace(['java']);
      await settle();
      http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
      await settle();
    }

    it('keeps one stack and forgets an id the platform does not offer', async () => {
      await readStacks();
      await pickJava();

      store.chooseStack('java-spring-boot-h2');
      expect(store.chosenStackId()).toBe('java-spring-boot-h2');

      store.chooseStack('gone');
      expect(store.chosenStackId()).toBeNull();
    });

    it('names no stack while the catalog was not read', () => {
      store.chooseStack('java-spring-boot-h2');

      expect(store.chosenStackId()).toBeNull();
    });

    it('does not ask again on its own when the read fails', async () => {
      // The card reads the stacks from an effect that tracks the fields it offers, like this one.
      TestBed.runInInjectionContext(() => {
        effect(() => {
          store.openStacks();
        });
      });
      await settle();
      http.expectOne(STACKS_URL).flush('boom', { status: 500, statusText: 'Server error' });
      await settle();

      // Reading the failure while the caller's effect tracked it would ask again and fail again.
      http.expectNone(STACKS_URL);
      expect(store.stacksState()).toBe('error');
    });

    it('forgets a stack whose technology is no longer picked', async () => {
      await readStacks();
      await pickJava();
      store.chooseStack('java-spring-boot-h2');
      expect(store.chosenStackId()).toBe('java-spring-boot-h2');

      store.replace(['javascript']);
      await settle();
      expect(store.chosenStackId()).toBeNull();
      http.expectOne(URL).flush(resolved(['javascript'], { language: 'JAVASCRIPT' }));
      await settle();

      // The pick is forgotten, not just hidden: picking Java again does not revive a Java stack.
      await pickJava();
      expect(store.chosenStackId()).toBeNull();
    });

    it('names no stack while the challenge takes a single file, which has no backend', async () => {
      await readStacks();
      await pickJava();
      store.chooseStack('java-spring-boot-h2');

      store.challengeType.set('BUG_HUNTING');
      await settle();
      http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
      await settle();

      expect(store.chosenStackId()).toBeNull();
    });

    it('reports the read of the stacks as loading, ready or failed', async () => {
      expect(store.stacksState()).toBe('idle');

      store.openStacks();
      await settle();
      expect(store.stacksState()).toBe('loading');

      http.expectOne(STACKS_URL).flush(STACKS);
      await settle();
      expect(store.stacksState()).toBe('ready');
    });
  });

  it('blocks a previous resolution when the catalog fails or removes availability', async () => {
    store.toggle('java', true);
    await settle();
    http.expectOne(URL).flush(resolved(['java']));
    await settle();
    const catalog = fakeLanguageCatalog();
    catalog.state.set('error');
    expect(store.resolved()).toBe(false);
    catalog.state.set('ready');
    catalog.options.set([option('java', { available: false, reason: 'No verified template' })]);
    expect(store.resolved()).toBe(false);
  });

  describe('technologies and stacks that cannot go together', () => {
    const JAVA = option('java', {
      language: 'JAVA',
      name: 'Java',
      combinations: [pair('ALGORITHMS_WITH_AUTOMATIC_TESTS', true)],
    });
    const CSHARP = option('csharp', {
      language: 'CSHARP',
      name: 'C#',
      combinations: [pair('ALGORITHMS_WITH_AUTOMATIC_TESTS', true)],
    });
    const H2 = option('h2', {
      language: 'JAVA',
      kind: 'persistence',
      name: 'H2',
      combinations: [pair('ALGORITHMS_WITH_AUTOMATIC_TESTS', true)],
    });
    const ANGULAR = option('angular', {
      language: 'TYPESCRIPT',
      framework: 'angular',
      kind: 'frontend',
      name: 'Angular',
      combinations: [pair('ALGORITHMS_WITH_AUTOMATIC_TESTS', true)],
    });
    const STACKS = {
      max_components: 3,
      capabilities: [],
      web_stacks: [
        {
          stack_id: 'spring-boot',
          technology_id: 'java',
          framework: 'spring_boot',
          persistence: 'none',
          mode: 'HTTP_SERVICE',
          available: true,
        },
        {
          stack_id: 'spring-boot-jpa-h2',
          technology_id: 'java',
          framework: 'spring_boot',
          persistence: 'jpa_h2',
          mode: 'HTTP_SERVICE',
          available: true,
        },
        {
          stack_id: 'aspnet-core',
          technology_id: 'csharp',
          framework: 'aspnet_core',
          persistence: 'none',
          mode: 'HTTP_SERVICE',
          available: true,
        },
      ],
    };

    async function readStacks(): Promise<void> {
      store.openStacks();
      await settle();
      http.expectOne(STACKS_URL).flush(STACKS);
      await settle();
    }

    /** Lets the resolver ask again and consumes the request, so the spec does not leave one open. */
    async function settlePick(): Promise<void> {
      await settle();
      http.match(URL);
    }

    beforeEach(() => {
      fakeLanguageCatalog().options.set([JAVA, CSHARP, H2, ANGULAR]);
    });

    it('offers a stack of another technology disabled with its reason, without replacing the pick', async () => {
      await readStacks();
      store.toggle('csharp', true);
      await settlePick();

      expect(store.stackBlocks()['spring-boot']).toBe('TECHNOLOGY_REQUIRED');
      expect(store.stackBlocks()['aspnet-core']).toBeNull();
      expect(store.selection()).toEqual(['csharp']);
    });

    it('keeps a stack selectable next to the frontend of its own language', async () => {
      await readStacks();
      store.toggle('java', true);
      store.toggle('angular', true);
      await settlePick();

      expect(store.stackBlocks()['spring-boot']).toBeNull();
    });

    it('chooses a stack as one decision: it ticks its technology and its database', async () => {
      await readStacks();

      store.chooseStack('spring-boot-jpa-h2');
      await settlePick();

      expect(store.chosenStackId()).toBe('spring-boot-jpa-h2');
      expect(store.selection()).toEqual(['java', 'h2']);
    });

    it('ticks only the technology of a stack that carries no database', async () => {
      await readStacks();

      store.chooseStack('spring-boot');
      await settlePick();

      expect(store.selection()).toEqual(['java']);
    });

    it('blocks the in-memory Spring stack for refactoring without ticking anything', async () => {
      store.challengeType.set('REFACTORING');
      await readStacks();

      expect(store.stackBlocks()['spring-boot-jpa-h2']).toBe('CHALLENGE_TYPE_UNSUPPORTED');
      store.chooseStack('spring-boot-jpa-h2');

      expect(store.chosenStackId()).toBeNull();
      expect(store.selection()).toEqual([]);
    });

    it('drops a previously chosen in-memory Spring stack when the type becomes refactoring', async () => {
      await readStacks();
      store.chooseStack('spring-boot-jpa-h2');
      await settlePick();
      expect(store.chosenStackId()).toBe('spring-boot-jpa-h2');

      store.challengeType.set('REFACTORING');
      await settlePick();

      expect(store.chosenStackId()).toBeNull();
      expect(store.stackBlocks()['spring-boot-jpa-h2']).toBe('CHALLENGE_TYPE_UNSUPPORTED');
    });

    it('restores the Spring stack without H2 for refactoring', async () => {
      store.challengeType.set('REFACTORING');
      await readStacks();

      store.chooseStack('spring-boot');
      await settlePick();

      expect(store.chosenStackId()).toBe('spring-boot');
    });

    it('unticks the database when a stack without it is chosen, straight from the one with it', async () => {
      await readStacks();
      store.chooseStack('spring-boot-jpa-h2');
      await settlePick();
      expect(store.selection()).toEqual(['java', 'h2']);
      expect(store.stackBlocks()['spring-boot']).toBeNull();

      store.chooseStack('spring-boot');
      await settlePick();

      expect(store.chosenStackId()).toBe('spring-boot');
      expect(store.selection()).toEqual(['java']);
    });

    it('moves to the stack without the database when the database row is unticked', async () => {
      await readStacks();
      store.chooseStack('spring-boot-jpa-h2');
      await settlePick();

      store.toggle('h2', false);
      await settlePick();

      expect(store.chosenStackId()).toBe('spring-boot');
      expect(store.selection()).toEqual(['java']);
    });

    it('moves to the stack with the database when the database row is ticked', async () => {
      await readStacks();
      store.chooseStack('spring-boot');
      await settlePick();
      expect(store.technologyBlocks()['h2']).toBeNull();

      store.toggle('h2', true);
      await settlePick();

      expect(store.chosenStackId()).toBe('spring-boot-jpa-h2');
      expect(store.selection()).toEqual(['java', 'h2']);
    });

    it('keeps the database row off for refactoring, which refuses Spring Boot with JPA/H2', async () => {
      store.challengeType.set('REFACTORING');
      await readStacks();
      store.chooseStack('spring-boot');
      await settlePick();

      expect(store.technologyBlocks()['h2']).toBe('CHALLENGE_TYPE_UNSUPPORTED');
      store.toggle('h2', true);
      await settlePick();

      expect(store.chosenStackId()).toBe('spring-boot');
      expect(store.selection()).toEqual(['java']);
    });

    it('blocks a technology that stands alone once another one is picked', async () => {
      store.toggle('java', true);
      expect(store.technologyBlocks()['csharp']).toBe('STANDS_ALONE');
      await settlePick();
    });

    it('blocks every other technology once the technology that stands alone is picked', async () => {
      store.toggle('csharp', true);

      expect(store.technologyBlocks()['java']).toBe('STANDS_ALONE');
      expect(store.technologyBlocks()['angular']).toBe('STANDS_ALONE');
      await settlePick();
    });

    it('lets the frontend join C# once the catalog publishes frontends for it', async () => {
      fakeLanguageCatalog().languages.set([
        {
          ...JAVA_LANGUAGE,
          code: 'CSHARP',
          name: 'C#',
          availableFrontendKinds: ['none', 'angular'],
        },
      ]);
      store.toggle('csharp', true);

      expect(store.technologyBlocks()['angular']).toBeNull();
      expect(store.technologyBlocks()['java']).toBe('STANDS_ALONE');
      await settlePick();
    });

    it('offers both Spring stacks once the database is ticked without a stack', async () => {
      await readStacks();
      store.toggle('java', true);
      store.toggle('h2', true);
      await settlePick();

      expect(store.stackBlocks()['spring-boot']).toBeNull();
      expect(store.stackBlocks()['spring-boot-jpa-h2']).toBeNull();

      store.chooseStack('spring-boot');
      await settlePick();
      expect(store.selection()).toEqual(['java']);
    });

    describe('the database a stack carries', () => {
      const ANSWER = { language: 'JAVA', frontend_kind: 'ANGULAR' };

      const sentTechnologies = (body: unknown): unknown =>
        (body as { technologies: unknown }).technologies;

      async function pickWithStack(stackId: string | null): Promise<void> {
        await readStacks();
        store.toggle('java', true);
        store.toggle('angular', true);
        if (stackId) store.chooseStack(stackId);
        await settle();
      }

      it('leaves the database out of the request of a stack that carries it, and resolves', async () => {
        await pickWithStack('spring-boot-jpa-h2');

        const request = http.expectOne(URL);
        expect(sentTechnologies(request.request.body)).toEqual(['java', 'angular']);
        request.flush(resolved(['java', 'angular'], ANSWER));
        await settle();

        expect(store.resolved()).toBe(true);
      });

      it('still shows the database as part of the stack and sends the stack at creation', async () => {
        await pickWithStack('spring-boot-jpa-h2');
        http.expectOne(URL).flush(resolved(['java', 'angular'], ANSWER));
        await settle();

        expect(store.selection()).toEqual(['java', 'h2', 'angular']);
        expect(store.resolved()).toBe(true);
        expect(store.technologyBlocks()['h2']).toBeNull();
        const composition = toChallengeComposition(store.result()!, store.chosenStackId());
        expect(composition.technologies).toEqual(['java', 'angular']);
        expect(composition.stackId).toBe('spring-boot-jpa-h2');
      });

      it('lets the database row of a stack that carries none switch it to its twin', async () => {
        await pickWithStack('spring-boot');
        http.match(URL);

        expect(store.technologyBlocks()['h2']).toBeNull();
      });

      it('keeps sending the database when no stack carries it', async () => {
        await pickWithStack(null);
        http.match(URL);
        store.toggle('h2', true);
        await settle();

        const request = http.expectOne(URL);
        expect(sentTechnologies(request.request.body)).toEqual(['java', 'h2', 'angular']);
        request.flush({ ...resolved(['java', 'h2', 'angular'], ANSWER), status: 'UNSUPPORTED' });
        await settle();

        expect(store.resolved()).toBe(false);
      });
    });
  });

  describe('SQL under a project modality', () => {
    const PROJECT = 'ALGORITHMS_WITH_AUTOMATIC_TESTS';
    const JAVA = option('java', { language: 'JAVA', combinations: [pair(PROJECT, true)] });
    const CSHARP = option('csharp', { language: 'CSHARP', combinations: [pair(PROJECT, true)] });
    const SQL = option('sql-query', {
      language: 'SQL',
      kind: 'neutral',
      combinations: [pair('SQL_QUERY', true)],
    });
    const H2 = option('h2', {
      language: 'JAVA',
      kind: 'persistence',
      combinations: [pair(PROJECT, true)],
    });

    beforeEach(() => {
      fakeLanguageCatalog().options.set([JAVA, CSHARP, SQL, H2]);
      store.challengeType.set(PROJECT);
    });

    it('offers SQL while nothing is picked, so SQL alone can be chosen from the modality', () => {
      expect(store.offeredOptions().map(entry => entry.id)).toContain('sql-query');
    });

    it('stops offering SQL once another technology that carries no database is picked', async () => {
      store.toggle('csharp', true);
      await settle();
      http.match(URL);

      expect(store.offeredOptions().map(entry => entry.id)).not.toContain('sql-query');
    });

    it('offers SQL, as the database of the stack, while a stack that carries SQLite is chosen', async () => {
      store.openStacks();
      await settle();
      http.expectOne(STACKS_URL).flush({
        max_components: 3,
        capabilities: [],
        web_stacks: [
          {
            stack_id: 'aspnet-core-efcore-sqlite',
            technology_id: 'csharp',
            framework: 'aspnet_core',
            persistence: 'efcore_sqlite',
            mode: 'HTTP_SERVICE',
            available: true,
          },
        ],
      });
      await settle();
      store.chooseStack('aspnet-core-efcore-sqlite');
      await settle();
      http.match(URL);

      expect(store.chosenStackId()).toBe('aspnet-core-efcore-sqlite');
      expect(store.offeredOptions().map(entry => entry.id)).toContain('sql-query');
    });
  });

  describe('a language with no combination to create', () => {
    const javascript = (combinations: TechnologyOption['combinations']): TechnologyOption =>
      option('javascript', { language: 'JAVASCRIPT', kind: 'dual', combinations });

    it('is not offered under a type for which the catalog publishes no pair for it', () => {
      fakeLanguageCatalog().options.set([
        option('java', { language: 'JAVA', combinations: [pair('REFACTORING', true)] }),
        javascript([pair('ALGORITHMS', true)]),
      ]);
      store.challengeType.set('REFACTORING');

      expect(store.offeredOptions().map(entry => entry.id)).toEqual(['java']);
    });

    it('is not offered when the catalog publishes it no pair at all', () => {
      fakeLanguageCatalog().options.set([
        option('java', { language: 'JAVA', combinations: [pair('REFACTORING', true)] }),
        javascript([]),
      ]);
      store.challengeType.set('REFACTORING');

      expect(store.offeredOptions().map(entry => entry.id)).toEqual(['java']);
    });

    it('is offered under a type for which the catalog publishes an available pair', () => {
      fakeLanguageCatalog().options.set([
        option('java', { language: 'JAVA', combinations: [pair('REFACTORING', true)] }),
        javascript([pair('REFACTORING', true)]),
      ]);
      store.challengeType.set('REFACTORING');

      expect(store.offeredOptions().map(entry => entry.id)).toEqual(['java', 'javascript']);
    });

    // The backend accepts a standalone JavaScript refactoring as either function: the Java frontend
    // pairs say nothing about the function of a language written alone.
    it('keeps both functions when the Java pairs of the type take no frontend', async () => {
      fakeLanguageCatalog().options.set([
        option('java', {
          language: 'JAVA',
          combinations: [
            pair('REFACTORING', true),
            { ...pair('REFACTORING', false, 'no frontend'), frontendKind: 'angular' },
          ],
        }),
        javascript([pair('REFACTORING', true)]),
      ]);
      store.challengeType.set('REFACTORING');
      store.toggle('javascript', true);
      await settle();
      http.match(URL);

      expect(store.functionBlocks()).toEqual([]);
      await settle();
      http.match(URL);
    });
  });

  describe('the execution function travels only when the resolver accepts it', () => {
    it('sends it for a challenge written in that language alone', async () => {
      store.toggle('javascript', true);
      await settle();
      http.expectOne(URL).flush(resolved(['javascript'], { frontend_kind: 'NONE' }));
      await settle();

      store.chooseFunction('BACKEND');
      await settle();
      const request = http.expectOne(URL);

      expect(request.request.body).toEqual({
        technologies: ['javascript'],
        execution_function: 'BACKEND',
      });
      request.flush(resolved(['javascript'], { execution_function: 'BACKEND' }));
      await settle();
    });

    it('leaves it out next to another technology, where the resolver refuses it', async () => {
      store.toggle('java', true);
      await settle();
      http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
      await settle();

      store.toggle('javascript', true);
      await settle();
      const request = http.expectOne(URL);

      expect(request.request.body).toEqual({ technologies: ['java', 'javascript'] });
      request.flush(resolved(['java', 'javascript'], { frontend_kind: 'JAVASCRIPT' }));
      await settle();
    });

    it('leaves it out for TypeScript alone, which the catalog also publishes as dual', async () => {
      store.replace(['typescript']);
      await settle();
      http.expectOne(URL).flush(resolved(['typescript'], { frontend_kind: 'NONE' }));
      await settle();

      store.chooseFunction('BACKEND');
      await settle();

      expect(store.chosenFunction()).toBeNull();
      http.expectNone(URL);
    });

    it('does not send a function kept in a draft saved while TypeScript alone offered it', async () => {
      // The page restores a draft by replacing the pick and then answering with the saved function.
      store.replace(['typescript']);
      store.chooseFunction('BACKEND');
      await settle();

      const request = http.expectOne(URL);
      expect(request.request.body).toEqual({ technologies: ['typescript'] });
      request.flush(resolved(['typescript'], { frontend_kind: 'NONE' }));
      await settle();

      expect(store.chosenFunction()).toBeNull();
      expect(store.asksFunction()).toBe(false);
    });

    it('keeps the answer of a JavaScript draft restored the same way', async () => {
      store.replace(['javascript']);
      store.chooseFunction('FRONTEND');
      await settle();

      const request = http.expectOne(URL);
      expect(request.request.body).toEqual({
        technologies: ['javascript'],
        execution_function: 'FRONTEND',
      });
      request.flush(resolved(['javascript'], { execution_function: 'FRONTEND' }));
      await settle();

      expect(store.chosenFunction()).toBe('FRONTEND');
    });

    it('refuses a function whose half the pick already fills', async () => {
      store.toggle('java', true);
      await settle();
      http.expectOne(URL).flush(resolved(['java'], { frontend_kind: 'NONE' }));
      await settle();

      store.toggle('javascript', true);
      await settle();
      http.expectOne(URL).flush(resolved(['java', 'javascript'], { frontend_kind: 'JAVASCRIPT' }));
      await settle();

      store.chooseFunction('BACKEND');
      await settle();

      expect(store.chosenFunction()).toBeNull();
      http.expectNone(URL);
    });
  });
});
