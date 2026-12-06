import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../core/i18n';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../core/services/permissions.service';
import {
  fakeLanguageCatalog,
  provideFakeLanguageCatalog,
} from '../practical-challenges/data-access/language-catalog-testing';
import { TechnologyOption } from '../practical-challenges/data-access/technology-selection.models';
import { JAVA_LANGUAGE } from '../practical-challenges/data-access/language-registry';
import { FORM_PRACTICAL_TYPES } from '../practical-challenges/data-access/practical-challenges.models';
import { TechnologySelectionStore } from '../practical-challenges/data-access/technology-selection.store';
import { CHALLENGE_SETTINGS_DEFAULTS } from '../types/challenge-settings';
import { createChallengeDraftForm } from './challenge-draft-form';

const URL = '/api/practical-challenge/technology-catalog/composition';

function option(
  id: string,
  language: string | null,
  published: readonly string[],
  overrides: Partial<TechnologyOption> = {},
): TechnologyOption {
  return {
    id,
    name: id,
    language,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: published.map(challengeType => ({
      challengeType,
      frontendKind: 'none',
      persistenceKind: 'none',
      available: true,
      reason: null,
    })),
    ...overrides,
  };
}

const ALGORITHMS = 'ALGORITHMS_WITH_AUTOMATIC_TESTS';
const ALL_JAVA = [ALGORITHMS, 'BUG_FIXING', 'REFACTORING', 'BUG_HUNTING', 'CODE_COMPLETION'];

const CATALOG = [
  option('java', 'JAVA', ALL_JAVA),
  option('csharp', 'CSHARP', [ALGORITHMS, 'BUG_HUNTING', 'CODE_COMPLETION']),
  option('typescript', 'TYPESCRIPT', [ALGORITHMS, 'BUG_HUNTING', 'CODE_COMPLETION']),
  option('sql-query', 'SQL', ['SQL_QUERY', 'BUG_HUNTING', 'CODE_COMPLETION'], { kind: 'neutral' }),
  option('h2', null, [], { kind: 'persistence' }),
];

// B1 acceptance, driven through the REAL store and the REAL form (no fake store): no technology
// event may rewrite the modality, SQL has a direct way out, and the options come from what is
// ticked now.
describe('createChallengeDraftForm with the real selection store', () => {
  let form: ReturnType<typeof createChallengeDraftForm>;
  let http: HttpTestingController;

  const settle = (): void => {
    TestBed.tick();
    TestBed.tick();
  };
  const tick = (...ids: string[]): void => {
    for (const id of ids) form.selection.toggle(id, true);
    settle();
  };
  const untick = (...ids: string[]): void => {
    for (const id of ids) form.selection.toggle(id, false);
    settle();
  };
  const offered = (): string[] => form.practicalTypeOptions().map(entry => String(entry.value));

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeLanguageCatalog([], { options: CATALOG }),
        TechnologySelectionStore,
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        {
          provide: I18nPort,
          useValue: { lang: signal('es'), t: (key: string): string => key },
        },
      ],
    });
    form = TestBed.runInInjectionContext((): ReturnType<typeof createChallengeDraftForm> =>
      createChallengeDraftForm(),
    );
    http = TestBed.inject(HttpTestingController);
    settle();
  });

  afterEach(() => {
    http.match(() => true);
    http.verify();
  });

  describe('the IDE tutorial mark', () => {
    const request = (): ReturnType<typeof form.createRequest> => form.createRequest(false);

    it('is off by default and a normal request carries no mark', () => {
      expect(form.ideTutorial()).toBe(false);
      expect(Object.keys(request())).not.toContain('ideTutorial');
    });

    it('goes into the Motor request for a practical workspace challenge', () => {
      form.ideTutorialChosen.set(true);
      expect(form.offersIdeTutorial()).toBe(true);
      expect(request().ideTutorial).toBe(true);
    });

    it('is dropped, not just hidden, when the type becomes theoretical', () => {
      form.ideTutorialChosen.set(true);
      form.type.set('THEORETICAL');

      expect(form.offersIdeTutorial()).toBe(false);
      expect(form.ideTutorial()).toBe(false);
      expect(Object.keys(request())).not.toContain('ideTutorial');
      // and it comes back with the choice if the author goes back to practical
      form.type.set('PRACTICAL');
      expect(request().ideTutorial).toBe(true);
    });

    it('is dropped for an inline modality, which opens no IDE', () => {
      form.ideTutorialChosen.set(true);
      for (const inline of ['BUG_HUNTING', 'CODE_COMPLETION', 'SQL_QUERY']) {
        form.practicalType.set(inline);
        expect(form.offersIdeTutorial()).toBe(false);
        expect(Object.keys(request())).not.toContain('ideTutorial');
      }
    });
  });

  describe('what the IDE tutorial switches off', () => {
    const request = (): ReturnType<typeof form.createRequest> => form.createRequest(true);

    it('sends no AI even when the page allows it, and neutral rules', () => {
      form.settings.update(s => ({
        ...s,
        itemsAllowed: true,
        allowedItemEffects: ['X'],
        timeLimitMinutes: 30,
        cooldownMinutes: 5,
      }));
      form.retries.set('3');
      form.approvalThreshold.set('80');
      form.chooseIdeTutorial(true);

      const sent = request();
      expect(sent.ideTutorial).toBe(true);
      expect(sent.settings?.llmAllowed).toBe(false);
      expect(sent.settings?.tutorMode).toBeNull();
      expect(sent.settings?.aiAdjustmentEnabled).toBe(false);
      expect(sent.settings?.itemsAllowed).toBe(false);
      expect(sent.settings?.allowedItemEffects).toEqual([]);
      expect(sent.settings?.timeLimitMinutes).toBeNull();
      expect(sent.settings?.onTimeLimit).toBeNull();
      expect(sent.settings?.cooldownMinutes).toBe(0);
      expect(sent.retries).toBe(0);
      expect(sent.approvalThreshold).toBe(0);
      expect(form.aiEvaluator()).toBe(false);
    });

    it('still sends no AI if the author turns it on again after choosing the tutorial', () => {
      form.chooseIdeTutorial(true);
      form.settings.update(s => ({ ...s, llmAllowed: true, tutorMode: 'SOCRATIC_TUTOR' }));
      expect(request().settings?.llmAllowed).toBe(false);
      expect(request().settings?.tutorMode).toBeNull();
    });

    it('leaves a normal challenge exactly as the author set it', () => {
      form.retries.set('3');
      form.approvalThreshold.set('80');
      const sent = request();
      expect(sent.settings?.llmAllowed).toBe(true);
      expect(sent.retries).toBe(3);
      expect(sent.approvalThreshold).toBe(80);
    });

    it('changes nothing when the tutorial is not offered (inline modality)', () => {
      form.practicalType.set('SQL_QUERY');
      form.retries.set('3');
      form.chooseIdeTutorial(true);
      expect(form.ideTutorial()).toBe(false);
      expect(form.retries()).toBe('3');
      expect(request().settings?.llmAllowed).toBe(true);
    });

    it('keeps the rules valid, so «Reglas» never blocks a tutorial', () => {
      form.chooseIdeTutorial(true);
      expect(form.rulesValid()).toBe(true);
      expect(form.approvalThresholdError()).toBe('');
      expect(form.retriesError()).toBe('');
    });
  });

  it('never changes a chosen modality when technologies are ticked in any order', () => {
    for (const sequence of [
      ['csharp'],
      ['typescript'],
      ['java', 'csharp'],
      ['csharp', 'java'],
      ['typescript', 'java', 'csharp'],
    ]) {
      form.selection.replace([]);
      form.practicalType.set('BUG_FIXING');
      settle();
      for (const id of sequence) tick(id);
      expect(form.practicalType()).toBe('BUG_FIXING');
      expect(form.selection.challengeType()).toBe('BUG_FIXING');
    }
  });

  it('keeps the modality when SQL is ticked and lets SQL be removed directly', () => {
    form.practicalType.set('BUG_FIXING');
    settle();

    tick('sql-query');
    expect(form.practicalType()).toBe('BUG_FIXING');
    untick('sql-query');

    expect(form.selection.selection()).toEqual([]);
    expect(form.practicalType()).toBe('BUG_FIXING');
    tick('java');
    expect(form.practicalType()).toBe('BUG_FIXING');
  });

  it('does not bring back the modality of an earlier SQL pick', () => {
    tick('sql-query');
    form.practicalType.set('SQL_QUERY');
    settle();
    untick('sql-query');
    form.practicalType.set('REFACTORING');
    settle();
    tick('java');

    expect(form.practicalType()).toBe('REFACTORING');
  });

  it('derives the offered modalities from the current pick, not from the order it was made in', () => {
    const finals: string[][] = [];
    for (const sequence of [
      ['csharp', 'java', 'java'],
      ['java', 'csharp', 'csharp'],
      ['typescript', 'java', 'typescript'],
    ]) {
      form.selection.replace([]);
      form.practicalType.set(ALGORITHMS);
      settle();
      for (const id of sequence)
        form.selection.toggle(id, !form.selection.selection().includes(id));
      settle();
      if (form.selection.selection().join() === 'java') finals.push(offered());
    }

    expect(finals.length).toBeGreaterThan(1);
    for (const options of finals) expect(options).toEqual(finals[0]);
  });

  it('refuses to submit a modality the pick does not take, until the author changes one of them', () => {
    form.practicalType.set('REFACTORING');
    settle();
    tick('csharp');

    form.selection.replace(['csharp']);
    settle();
    const request = http.match(URL).at(-1);
    request?.flush({
      catalog_version: 1,
      selection: ['csharp'],
      status: 'RESOLVED',
      language: 'CSHARP',
      frontend_kind: 'NONE',
      composition_version: 1,
      components: [],
    });
    settle();

    expect(form.practicalType()).toBe('REFACTORING');
    expect(form.practicalChoiceValid()).toBe(false);
    expect(offered()).toContain('REFACTORING');

    form.practicalType.set(ALGORITHMS);
    settle();
    expect(form.practicalType()).toBe(ALGORITHMS);
    http.match(URL);
  });

  describe('B2: options and eligibility follow the current state, not the history', () => {
    const answer = (selection: string[], language: string): object => ({
      catalog_version: 1,
      selection,
      status: 'RESOLVED',
      language,
      frontend_kind: 'NONE',
      composition_version: 1,
      components: [],
    });
    const settleAnswer = async (): Promise<void> => {
      TestBed.tick();
      await Promise.resolve();
      TestBed.tick();
    };
    const flushLast = async (selection: string[], language: string): Promise<void> => {
      const request = http.match(URL).at(-1);
      request?.flush(answer(selection, language));
      await settleAnswer();
    };

    it('offers the same modalities with nothing ticked, whatever was ticked before', async () => {
      const initial = offered();
      expect(initial).toContain('REFACTORING');

      tick('csharp');
      await flushLast(['csharp'], 'CSHARP');
      expect(offered()).toEqual(initial);

      untick('csharp');
      expect(offered()).toEqual(initial);
    });

    it('restores the full list when Java is removed instead of keeping a narrower one', async () => {
      const initial = offered();
      tick('java');
      await flushLast(['java'], 'JAVA');
      untick('java');

      expect(offered()).toEqual(initial);
    });

    it('gives the same options, reasons and eligibility for the same final pick in any order', async () => {
      fakeLanguageCatalog().languages.set([JAVA_LANGUAGE]);
      const snapshots: string[] = [];
      for (const sequence of [
        ['java', 'sql-query'],
        ['java', 'sql-query', 'sql-query', 'sql-query'],
        ['csharp', 'csharp', 'java', 'sql-query'],
      ]) {
        form.selection.replace([]);
        form.practicalType.set(ALGORITHMS);
        settle();
        for (const id of sequence)
          form.selection.toggle(id, !form.selection.selection().includes(id));
        settle();
        await flushLast([...form.selection.selection()], 'JAVA');
        snapshots.push(
          JSON.stringify({
            picked: form.selection.selection(),
            offered: offered(),
            blocks: form.selection.technologyBlocks(),
            valid: form.practicalChoiceValid(),
          }),
        );
      }

      const first = JSON.parse(snapshots[0] ?? '{}') as { picked: string[]; valid: boolean };
      expect(first.picked).toEqual(['java', 'h2']);
      expect(first.valid).toBe(true);
      expect(new Set(snapshots).size).toBe(1);
    });

    it('drops the answer of an older pick and never lets it decide the language or the eligibility', async () => {
      form.selection.replace(['java']);
      settle();
      const older = http.match(URL).at(-1);
      form.selection.replace(['csharp']);
      settle();
      const newer = http.match(URL).at(-1);

      expect(older?.cancelled).toBe(true);
      newer?.flush(answer(['csharp'], 'CSHARP'));
      await settleAnswer();

      expect(form.selection.selection()).toEqual(['csharp']);
      expect(form.programmingLanguage()).toBe('CSHARP');
      expect(form.selection.result()?.selection).toEqual(['csharp']);
    });

    it('treats a failed request as unavailable, never as permission to submit', async () => {
      form.selection.replace(['csharp']);
      settle();
      http.match(URL).at(-1)?.flush('boom', { status: 500, statusText: 'Server Error' });
      await settleAnswer();

      expect(form.selection.state()).toBe('error');
      expect(form.practicalChoiceValid()).toBe(false);
    });

    it('does not submit a technology the catalogue marks unavailable, even if it resolved', async () => {
      fakeLanguageCatalog().options.set([
        ...CATALOG.filter(entry => entry.id !== 'csharp'),
        option('csharp', 'CSHARP', [ALGORITHMS], { available: false, reason: 'Off' }),
      ]);
      settle();
      form.selection.replace(['csharp']);
      settle();
      await flushLast(['csharp'], 'CSHARP');

      expect(form.practicalChoiceValid()).toBe(false);
    });
  });

  describe('B3: what the author sees and what can be submitted', () => {
    const settleAnswer = async (): Promise<void> => {
      TestBed.tick();
      await Promise.resolve();
      TestBed.tick();
    };
    const labels = (): Record<string, string> =>
      Object.fromEntries(form.practicalTypeOptions().map(entry => [entry.value, entry.label]));

    it('says in words that a retained modality is not available with the pick, and only that one', () => {
      form.practicalType.set('REFACTORING');
      form.selection.replace(['sql-query']);
      settle();

      const shown = labels();
      expect(shown['REFACTORING']).toBe('technologySelector.modalityUnavailable');
      expect(shown['SQL_QUERY']).toBe('contentPage.type.SQL_QUERY');
      expect(shown['BUG_HUNTING']).toBe('contentPage.type.BUG_HUNTING');
    });

    it('shows no unavailable mark when the modality is one the pick takes', () => {
      form.practicalType.set('REFACTORING');
      form.selection.replace(['java']);
      settle();

      expect(labels()['REFACTORING']).toBe('contentPage.type.REFACTORING');
    });

    it('builds no composition to submit while the pick is unresolved, failed or unavailable', async () => {
      form.selection.replace(['java']);
      settle();
      expect(form.composition()).toBeUndefined();

      http.match(URL).at(-1)?.flush('boom', { status: 500, statusText: 'Server Error' });
      await settleAnswer();
      expect(form.selection.state()).toBe('error');
      expect(form.composition()).toBeUndefined();
      expect(form.practicalChoiceValid()).toBe(false);
    });

    it('refuses everything while the catalogue is loading, failed or empty', () => {
      fakeLanguageCatalog().languages.set([JAVA_LANGUAGE]);
      form.selection.replace(['java']);
      settle();

      for (const state of ['loading', 'error'] as const) {
        fakeLanguageCatalog().state.set(state);
        settle();
        expect(form.practicalChoiceValid()).toBe(false);
        expect(form.composition()).toBeUndefined();
      }

      fakeLanguageCatalog().state.set('ready');
      fakeLanguageCatalog().options.set([]);
      settle();
      expect(form.selection.selection()).toEqual(['java']);
      expect(form.practicalChoiceValid()).toBe(false);
    });

    it('asks the resolver without raising a global error toast, so a failure is told once by the screen', () => {
      form.selection.replace(['java']);
      settle();

      const request = http.match(URL).at(-1);
      expect(request?.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });
  });

  describe('the modality comes first and the technologies follow from it', () => {
    const offeredIds = (): string[] => form.selection.offeredOptions().map(option => option.id);
    const choose = (type: string): void => {
      form.chooseModality(type);
      settle();
    };

    it('starts on «Código base + tests» with every modality in the select', () => {
      expect(form.practicalType()).toBe(ALGORITHMS);
      expect(offered()).toEqual([...FORM_PRACTICAL_TYPES].map(String));
    });

    it('keeps every modality in the select whatever is chosen or ticked', () => {
      const all = [...FORM_PRACTICAL_TYPES].map(String);
      for (const type of ['SQL_QUERY', 'BUG_HUNTING', 'BUG_FIXING', ALGORITHMS]) {
        choose(type);
        expect(offered()).toEqual(all);
        tick(offeredIds()[0] ?? 'java');
        expect(offered()).toEqual(all);
      }
    });

    it('clears the ticked technologies when the author picks another modality', () => {
      tick('java');
      expect(form.selection.selection()).toEqual(['java']);

      choose('BUG_HUNTING');

      expect(form.practicalType()).toBe('BUG_HUNTING');
      expect(form.selection.selection()).toEqual([]);
    });

    it('keeps the pick when the author picks the modality that is already chosen', () => {
      tick('java');

      choose(ALGORITHMS);

      expect(form.selection.selection()).toEqual(['java']);
    });

    it('forgets the stack and the proposal together with the pick', () => {
      tick('java');
      form.pendingType.set('SQL_QUERY');

      choose('BUG_FIXING');

      expect(form.pendingType()).toBeNull();
      expect(form.selection.chosenStackId()).toBeNull();
      expect(form.selection.selection()).toEqual([]);
    });

    it('offers only the technologies the chosen modality takes, as the catalogue publishes it', () => {
      // SQL alone is a choice the author can make from any modality while nothing is ticked.
      choose('REFACTORING');
      expect(offeredIds()).toEqual(['java', 'sql-query']);

      choose('SQL_QUERY');
      expect(offeredIds()).toEqual(['sql-query']);

      choose('BUG_HUNTING');
      expect(offeredIds()).toEqual(['java', 'csharp', 'typescript', 'sql-query']);

      choose(ALGORITHMS);
      expect(offeredIds()).toEqual(['java', 'csharp', 'typescript', 'sql-query']);
    });

    it('treats SQL as the technology of the query and of the inline modalities, not of the rest', () => {
      // A project modality offers SQL only alone (or as the H2 of Java): once another language is
      // ticked, it goes away.
      choose(ALGORITHMS);
      tick('csharp');
      expect(offeredIds()).not.toContain('sql-query');
      untick('csharp');
      for (const type of ['SQL_QUERY', 'BUG_HUNTING', 'CODE_COMPLETION']) {
        choose(type);
        expect(offeredIds()).toContain('sql-query');
      }
    });

    describe('a frontend framework, which publishes no pairs of its own', () => {
      const pair = (
        challengeType: string,
        frontendKind: string,
      ): TechnologyOption['combinations'][number] => ({
        challengeType,
        frontendKind,
        persistenceKind: 'none',
        available: true,
        reason: null,
      });
      const withAngular = (): TechnologyOption[] => [
        {
          ...option('java', 'JAVA', []),
          combinations: [
            pair(ALGORITHMS, 'none'),
            pair(ALGORITHMS, 'angular'),
            pair('BUG_FIXING', 'none'),
          ],
        },
        option('angular', null, [], { kind: 'frontend' }),
        option('sql-query', 'SQL', ['SQL_QUERY'], { kind: 'neutral' }),
      ];

      it('is offered only for the modalities some language publishes with that frontend', () => {
        fakeLanguageCatalog().options.set(withAngular());

        choose(ALGORITHMS);
        expect(offeredIds()).toEqual(['java', 'angular', 'sql-query']);

        choose('BUG_FIXING');
        expect(offeredIds()).toEqual(['java', 'sql-query']);

        choose('SQL_QUERY');
        expect(offeredIds()).toEqual(['sql-query']);
      });

      it('never shows under the SQL query, where nothing can serve it', () => {
        fakeLanguageCatalog().options.set(withAngular());

        choose('SQL_QUERY');

        expect(offeredIds()).not.toContain('angular');
      });

      it('is not hidden by a catalogue that publishes no pair with that frontend at all', () => {
        fakeLanguageCatalog().options.set([
          option('java', 'JAVA', [ALGORITHMS]),
          option('angular', null, [], { kind: 'frontend' }),
        ]);

        choose(ALGORITHMS);

        expect(offeredIds()).toEqual(['java', 'angular']);
      });

      it('stays in the list while it is ticked, so it can be unticked', () => {
        fakeLanguageCatalog().options.set(withAngular());
        form.selection.replace(['angular']);
        choose('BUG_FIXING');
        form.selection.replace(['angular']);
        settle();

        expect(offeredIds()).toContain('angular');
      });
    });

    it('brings the H2 database in only next to Java, where the SQL entry stands for it', () => {
      choose(ALGORITHMS);
      tick('csharp');
      expect(offeredIds()).not.toContain('sql-query');
      expect(offeredIds()).not.toContain('h2');

      untick('csharp');
      tick('java');

      expect(offeredIds()).toContain('sql-query');
      expect(offeredIds()).toContain('h2');
    });

    it('never hides what is ticked, so it can always be unticked, and keeps a platform-unavailable one', () => {
      choose(ALGORITHMS);
      fakeLanguageCatalog().options.set([
        ...CATALOG,
        option('legacy', 'COBOL', [], { available: false, reason: 'Off' }),
      ]);
      settle();
      form.selection.replace(['sql-query']);
      settle();

      expect(offeredIds()).toContain('sql-query');
      expect(offeredIds()).toContain('legacy');
    });

    it('a saved challenge or a route keeps its technologies with a modality set directly', () => {
      form.practicalType.set('REFACTORING');
      form.selection.replace(['java']);
      settle();

      expect(form.selection.selection()).toEqual(['java']);
      // Java is ticked, so its database entry is offered next to it.
      expect(offeredIds()).toEqual(['java', 'sql-query', 'h2']);
    });

    it('offers every entry while no modality is chosen', () => {
      form.selection.challengeType.set(undefined);
      settle();

      expect(offeredIds()).toEqual(CATALOG.map(entry => entry.id));
    });
  });

  it('still lets a route or an edit start from a modality', () => {
    form.practicalType.set('REFACTORING');
    form.selection.replace(['java']);
    settle();

    expect(form.practicalType()).toBe('REFACTORING');
    expect(form.selection.selection()).toEqual(['java']);
    expect(fakeLanguageCatalog().options().length).toBeGreaterThan(0);
  });
});

describe('createChallengeDraftForm tutor type', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeLanguageCatalog([], { options: CATALOG }),
        TechnologySelectionStore,
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        {
          provide: I18nPort,
          useValue: { lang: signal('es'), t: (key: string): string => key },
        },
      ],
    });
  });

  const build = (): ReturnType<typeof createChallengeDraftForm> =>
    TestBed.runInInjectionContext(() => createChallengeDraftForm());

  it('sends the tutor type the engine applies when the AI is on and none was chosen', () => {
    const form = build();
    expect(form.settings().tutorMode).toBeUndefined();

    const sent = form.settingsToSend(true);
    expect(sent.llmAllowed).toBe(true);
    expect(sent.tutorMode).toBe('SOCRATIC_TUTOR');
  });

  it('sends the tutor type the docent chose with the AI on', () => {
    const form = build();

    form.settings.update(current => ({ ...current, tutorMode: 'ASSISTED' }));

    const sent = form.settingsToSend(true);
    expect(sent.llmAllowed).toBe(true);
    expect(sent.tutorMode).toBe('ASSISTED');
  });

  it('sends a null tutor type when the challenge does not allow the AI', () => {
    const form = build();
    form.settings.update(current => ({ ...current, tutorMode: 'AGENT' }));

    const sent = form.settingsToSend(false);
    expect(sent.llmAllowed).toBe(false);
    expect(sent.tutorMode).toBeNull();
  });

  it('starts with one hour per attempt and sends the action the rules step shows for its type', () => {
    const form = build();
    expect(form.settings().timeLimitMinutes).toBe(60);
    expect(form.settings().onTimeLimit).toBeNull();

    form.type.set('PRACTICAL');
    expect(form.settingsToSend(false).onTimeLimit).toBe('MARK_LATE');
    form.type.set('THEORETICAL');
    expect(form.settingsToSend(false).onTimeLimit).toBe('SUBMIT');

    form.settings.update(current => ({ ...current, onTimeLimit: 'CLOSE' }));
    expect(form.settingsToSend(false).onTimeLimit).toBe('CLOSE');
    form.settings.update(current => ({ ...current, timeLimitMinutes: null, onTimeLimit: null }));
    expect(form.settingsToSend(false).onTimeLimit).toBeNull();
  });

  describe('a challenge saved with the retired "no AI" ceiling', () => {
    it('loads with the AI off and no tutor type: the retired ceiling meant no AI', () => {
      const form = build();

      form.loadSettings({
        ...CHALLENGE_SETTINGS_DEFAULTS,
        llmAllowed: true,
        assessmentAiCeiling: 'NONE',
      });

      expect(form.settings().llmAllowed).toBe(false);
      expect(form.settings().tutorMode).toBeNull();
    });

    it('is saved that way: AI off and a null tutor type, which clears the stored one', () => {
      const form = build();
      form.loadSettings({
        ...CHALLENGE_SETTINGS_DEFAULTS,
        llmAllowed: true,
        assessmentAiCeiling: 'NONE',
      });

      const sent = form.settingsToSend(form.settings().llmAllowed);

      expect(sent.llmAllowed).toBe(false);
      expect(sent.tutorMode).toBeNull();
    });
  });

  it('loads a payload from before tutor_mode with its tutor from the deprecated ceiling', () => {
    const form = build();

    form.loadSettings({
      ...CHALLENGE_SETTINGS_DEFAULTS,
      llmAllowed: true,
      assessmentAiCeiling: 'ASSISTED',
    });

    expect(form.settings().tutorMode).toBe('ASSISTED');
    expect('assessmentAiCeiling' in form.settings()).toBe(false);
    expect(form.settingsToSend(true).tutorMode).toBe('ASSISTED');
  });

  it('loads any other saved challenge as it is, filling what the version lacks', () => {
    const form = build();

    form.loadSettings({
      ...CHALLENGE_SETTINGS_DEFAULTS,
      llmAllowed: true,
      tutorMode: 'AGENT',
      maxScore: 10,
    });
    expect(form.settings().llmAllowed).toBe(true);
    expect(form.settings().tutorMode).toBe('AGENT');
    expect(form.settings().maxScore).toBe(10);

    form.loadSettings(undefined);
    expect(form.settings()).toEqual(CHALLENGE_SETTINGS_DEFAULTS);
  });
});

describe('createChallengeDraftForm title validation', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeLanguageCatalog([], { options: CATALOG }),
        TechnologySelectionStore,
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        {
          provide: I18nPort,
          useValue: { lang: signal('es'), t: (key: string): string => key },
        },
      ],
    });
  });

  const build = (): ReturnType<typeof createChallengeDraftForm> =>
    TestBed.runInInjectionContext(() => createChallengeDraftForm());

  it('rejects HTML tags in titleError and definitionValid', () => {
    for (const invalidTitle of [
      '<img src=x onerror=alert(1)><b>Saga</b>',
      '<b>Saga</b>',
      '  <script>alert(1)</script>  ',
      'Texto con <br> salto',
      '<div>Hola</div>',
      '<custom-tag attr=1>',
      'Hola </foo>',
      'Salto <br/> de línea',
      '<svg onload=alert(1)>',
      'Hola<img src=x onerror=alert(1)>',
      '<script async>',
      '<input disabled>',
    ]) {
      const form = build();
      form.title.set(invalidTitle);

      expect(form.definitionValid()).toBe(false);
      expect(form.titleError()).toBe('');

      form.hasSubmitted.set(true);
      expect(form.titleError()).toBe('challengeForm.validation.titleNoHtml');
    }
  });

  it('allows valid mathematical comparisons using < in the title', () => {
    for (const validTitle of [
      'Complejidad O(n) < O(n²)',
      'x < 10',
      'x < 10 y y > 5',
      'A < B',
      'Si a <b y c> d',
    ]) {
      const form = build();
      form.title.set(validTitle);
      form.hasSubmitted.set(true);

      expect(form.definitionValid()).toBe(true);
      expect(form.titleError()).toBe('');
    }
  });

  it('allows generic type syntax in the title', () => {
    for (const validTitle of [
      'List<T>',
      'Optional<String>',
      'Pila<T> genérica',
      'Map<K, V>',
      'Set<S>',
      'List<A>',
      'Array<number>',
      'Optional<Option>',
      'Ordenar con <T extends Comparable<T>>',
    ]) {
      const form = build();
      form.title.set(validTitle);
      form.hasSubmitted.set(true);

      expect(form.definitionValid()).toBe(true);
      expect(form.titleError()).toBe('');
    }
  });

  it('checks required and max length before HTML tag validation', () => {
    const form = build();
    form.hasSubmitted.set(true);

    form.title.set('   ');
    expect(form.titleError()).toBe('challengeCreate.ui.validation.titleRequired');

    form.title.set(`<b>${'a'.repeat(100)}</b>`);
    expect(form.titleError()).toBe('challengeForm.validation.titleTooLong');
  });
});
