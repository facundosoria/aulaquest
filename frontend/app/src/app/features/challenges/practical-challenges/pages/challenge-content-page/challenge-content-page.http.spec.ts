import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';

import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { emptySqlAnswerKey } from '../../data-access/sql-answer-key';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ChallengeAuthoringService } from '../../data-access/challenge-authoring.service';
import { ChallengeProvisioningPoller } from '../../data-access/challenge-provisioning.poller';
import { TeachingOptionsService } from '../../../data-access/teaching-options.service';
import { provideFakeLanguageCatalog } from '../../data-access/language-catalog-testing';
import { provideFakeTechnologySelection } from '../../data-access/technology-selection-testing';
import { DRAFT_STORAGE, MemoryDraftStorage } from '../../data-access/workspace-draft.store';
import { MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';
import { ChallengeContentPageComponent } from './challenge-content-page.component';

describe('SQL setup HTTP lifecycle', () => {
  const ID = 'b90bf3db-a786-42e8-ac0e-d23c8c0a3881';
  const NEXT_ID = 'b90bf3db-a786-42e8-ac0e-d23c8c0a3882';
  const endpoint = (id: string): string => '/api/practical-challenge/challenges/' + id;
  const engine = (id: string): string => '/api/engine-challenge/challenges/' + id;
  let fixture: ComponentFixture<ChallengeContentPageComponent>;
  let http: HttpTestingController;

  const tick = async (): Promise<void> => {
    fixture.detectChanges();
    TestBed.tick();
    for (const request of http.match(
      '/api/practical-challenge/technology-catalog/composition-capabilities',
    )) {
      request.flush({ max_components: 3, capabilities: [], web_stacks: [] });
    }
    await Promise.resolve();
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
  };

  beforeEach(async () => {
    const queryParamMap = convertToParamMap({
      origin: 'course',
      courseCohortId: 'cohort-1',
      sectionId: 'section-1',
    });
    TestBed.configureTestingModule({
      imports: [ChallengeContentPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        provideFakeLanguageCatalog(),
        { provide: DRAFT_STORAGE, useFactory: (): MemoryDraftStorage => new MemoryDraftStorage() },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap }, queryParamMap: of(queryParamMap) },
        },
        {
          provide: TeachingOptionsService,
          useValue: {
            enabled: signal(false),
            options: signal({ courses: [], cohorts: [] }),
            loading: signal(false),
            error: signal(undefined),
            load: vi.fn(),
            reload: vi.fn(),
          },
        },
      ],
    });
    TestBed.overrideComponent(ChallengeContentPageComponent, {
      set: {
        providers: [
          ChallengeAuthoringService,
          ChallengeProvisioningPoller,
          provideFakeTechnologySelection(),
        ],
      },
    });
    // These specs cover the HTTP flow; the real editor would boot Monaco, which jsdom cannot host.
    TestBed.overrideComponent(MonacoEditorComponent, { set: { template: '', imports: [] } });
    await TestBed.compileComponents();
    http = TestBed.inject(HttpTestingController);
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(ChallengeContentPageComponent);
    fixture.componentRef.setInput('challengeId', ID);
  });

  afterEach(async () => {
    fixture.destroy();
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  const respondSql = async (files: { path: string; content: string }[] = []): Promise<void> => {
    await tick();
    http.expectOne(endpoint(ID)).flush({
      id: ID,
      title: 'SQL example',
      statement: 'Select the rows',
      type: 'SQL_QUERY',
      language: 'SQL',
      provisioningStatus: 'READY',
    });
    http.expectOne(endpoint(ID) + '/template/files').flush(files);
    await tick();
    http.expectOne(endpoint(ID) + '/content/status').flush({ complete: false, missing: [] });
    await tick();
  };

  /** The SQL setup edits the name, which the engine keeps: it reads the definition once. */
  const respondEngine = async (): Promise<void> => {
    await tick();
    http.expectOne(engine(ID)).flush({ id: ID, status: 'DRAFT', currentVersion: 1 });
    http.expectOne(engine(ID) + '/versiones').flush([
      {
        id: 'version-1',
        versionNumber: 1,
        title: 'SQL example',
        description: null,
        difficulty: 'BASIC',
        mandatory: false,
        retries: 1,
        approvalThreshold: 60,
        changedFields: [],
        createdBy: 'professor-1',
        createdAt: '2026-10-01T00:00:00',
      },
    ]);
    http.expectOne(engine(ID) + '/opening').flush({ opensAt: null });
    await tick();
  };

  it('loads detail, files and readiness once and renders SQL without navigating or polling Git', async () => {
    await respondSql();
    await respondEngine();
    for (let index = 0; index < 20; index++) await tick();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-sql-setup-wizard'),
    ).not.toBeNull();
    expect(fixture.componentInstance.pageLoading()).toBe(false);
    expect(fixture.componentInstance.repositoryPending()).toBe(false);
    expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
    http.expectNone(() => true);
  });

  it('leaves loading and renders recovery when the detail fails instead of offering course setup', async () => {
    await tick();
    http.expectOne(endpoint(ID)).flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne(endpoint(ID) + '/template/files').flush([], {
      status: 503,
      statusText: 'Unavailable',
    });
    await tick();

    expect(fixture.componentInstance.pageLoading()).toBe(false);
    expect(fixture.componentInstance.needsCourse()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Reintentar');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).not.toBeNull();
    http.expectNone(() => true);
  });

  it('leaves SQL loading when the files fail and retries only on an explicit reload', async () => {
    await tick();
    http.expectOne(endpoint(ID)).flush({
      id: ID,
      title: 'SQL example',
      statement: 'Select rows',
      type: 'SQL_QUERY',
      language: 'SQL',
    });
    http.expectOne(endpoint(ID) + '/template/files').flush(
      {},
      {
        status: 500,
        statusText: 'Failed',
      },
    );
    await tick();
    http.expectOne(endpoint(ID) + '/content/status').flush({ complete: false, missing: [] });
    await respondEngine();

    expect(fixture.componentInstance.pageLoading()).toBe(false);
    expect(fixture.componentInstance.loadFailed()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Reintentar');
    http.expectNone(() => true);
    fixture.componentInstance.service.reload();
    await tick();
    expect(http.match(() => true).length).toBeGreaterThan(0);
  });

  it('cancels pending detail and file requests on ID change and on destruction', async () => {
    await tick();
    const previousDetail = http.expectOne(endpoint(ID));
    const previousFiles = http.expectOne(endpoint(ID) + '/template/files');

    fixture.componentRef.setInput('challengeId', NEXT_ID);
    await tick();
    expect(previousDetail.cancelled).toBe(true);
    expect(previousFiles.cancelled).toBe(true);

    const nextDetail = http.expectOne(endpoint(NEXT_ID));
    const nextFiles = http.expectOne(endpoint(NEXT_ID) + '/template/files');
    fixture.destroy();
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
    expect(nextDetail.cancelled).toBe(true);
    expect(nextFiles.cancelled).toBe(true);
    http.expectNone(request => request.url.includes('provisioning'));
  });
  const answerSavedReads = async (files: { path: string; content: string }[]): Promise<void> => {
    await tick();
    http.match(endpoint(ID) + '/template/files').forEach(request => request.flush(files));
    http
      .match(endpoint(ID) + '/content/status')
      .forEach(request => request.flush({ complete: true, missing: [] }));
    await tick();
  };

  it.each(['QUERY', 'DML', 'DDL'] as const)(
    'saves and reopens %s with the exact wire key and no Git polling',
    async kind => {
      await respondSql();
      await respondEngine();
      const page = fixture.componentInstance;
      const key = {
        ...emptySqlAnswerKey(),
        kind,
        schema: 'CREATE TABLE source (id INT);',
        datasets: [{ id: 'visible', seed: 'INSERT INTO source VALUES (1);' }],
        reference:
          kind === 'QUERY'
            ? 'SELECT id FROM source'
            : kind === 'DML'
              ? 'UPDATE source SET id = 2;'
              : 'CREATE TABLE target (id INT);',
        verifyQuery:
          kind === 'QUERY'
            ? ''
            : kind === 'DML'
              ? 'SELECT id FROM source'
              : "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'target'",
      };
      page.onSqlKey(key);
      page.onSqlStarter('-- Student starter');
      page.saveSqlSetup();
      page.saveSqlSetup();
      const write = http.expectOne(endpoint(ID) + '/template/sync');
      expect(write.request.method).toBe('POST');
      const body = write.request.body as {
        files: { path: string; content: string }[];
        deleted_paths: string[];
        expected_refs: unknown;
      };
      expect(body.deleted_paths).toEqual([]);
      expect(body.expected_refs).toBeDefined();
      const sent = JSON.parse(
        body.files.find(file => file.path === 'tests/answer-key.yml')!.content,
      ) as Record<string, unknown>;
      expect(sent['type']).toBe('SQL_QUERY');
      expect(sent['kind']).toBe(kind);
      expect(sent['schema']).toBe(key.schema);
      expect(sent['datasets']).toEqual(key.datasets);
      expect(sent['reference']).toBe(key.reference);
      expect(sent['verify_query']).toBe(kind === 'QUERY' ? undefined : key.verifyQuery);
      write.flush({ commit_sha: 'saved-1', branch: 'main', committed_at: '2026-10-26T00:00:00Z' });
      await answerSavedReads(body.files);
      expect(page.savingContent()).toBe(false);
      fixture.destroy();
      fixture = TestBed.createComponent(ChallengeContentPageComponent);
      fixture.componentRef.setInput('challengeId', ID);
      await respondSql(body.files);
      await respondEngine();
      expect(fixture.componentInstance.sqlKey()).toEqual(key);
      expect(fixture.componentInstance.sqlStarter()).toBe('-- Student starter');
      fixture.componentInstance.onSqlKey({ ...key, ordered: true });
      fixture.componentInstance.saveSqlSetup();
      const second = http.expectOne(endpoint(ID) + '/template/sync');
      const files = (second.request.body as { files: { path: string; content: string }[] }).files;
      const edited = JSON.parse(
        files.find(file => file.path === 'tests/answer-key.yml')!.content,
      ) as Record<string, unknown>;
      expect(edited['kind']).toBe(kind);
      expect(edited['schema']).toBe(key.schema);
      expect(edited['datasets']).toEqual(key.datasets);
      second.flush({ commit_sha: 'saved-2', branch: 'main', committed_at: '2026-10-26T00:00:01Z' });
      await answerSavedReads(files);
      http.expectNone(request => /provisioning|bug-fix|refactoring/.test(request.url));
    },
  );

  it.each([400])(
    'keeps content and leaves loading after HTTP %s, then allows a retry',
    async status => {
      await respondSql();
      await respondEngine();
      const page = fixture.componentInstance;
      const key = {
        ...emptySqlAnswerKey(),
        kind: 'DDL' as const,
        schema: 'CREATE TABLE source (id INT);',
        reference: 'CREATE TABLE target (id INT);',
        verifyQuery:
          "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'target'",
      };
      page.onSqlKey(key);
      page.saveSqlSetup();
      http.expectOne(endpoint(ID) + '/template/sync').flush(
        status === 400
          ? {
              code: 'PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE',
              type: 'https://tpi.utn.frc/errors/incomplete-challenge-content',
              detail:
                'it is missing: tests/answer-key.yml: schema is required, tests/answer-key.yml: verify_query is required for DDL exercises',
            }
          : {},
        { status, statusText: 'Rejected' },
      );
      await tick();
      expect(page.savingContent()).toBe(false);
      expect(page.contentSaved()).toBe(false);
      expect(page.contentError()).toBeTruthy();
      expect(page.sqlKey()).toEqual(key);
      expect(page.sqlRemoteIssues().map(issue => issue.field)).toEqual(
        status === 400 ? ['schema', 'verifyQuery'] : [],
      );
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'verify_query is required',
      );
      page.saveSqlSetup();
      const retry = http.expectOne(endpoint(ID) + '/template/sync');
      const files = (retry.request.body as { files: { path: string; content: string }[] }).files;
      retry.flush({ commit_sha: 'retry', branch: 'main', committed_at: '2026-10-26T00:00:00Z' });
      await answerSavedReads(files);
      expect(page.savingContent()).toBe(false);
      expect(page.contentSaved()).toBe(true);
    },
  );

  describe('HTTP 503 on the save', () => {
    const key = {
      ...emptySqlAnswerKey(),
      kind: 'DDL' as const,
      schema: 'CREATE TABLE source (id INT);',
      reference: 'CREATE TABLE target (id INT);',
      verifyQuery: "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'target'",
    };
    interface Sent {
      files: { path: string; content: string }[];
      operation_id: string;
    }

    beforeEach(() => vi.useFakeTimers());
    afterEach(() => vi.useRealTimers());

    it('repeats the identical save and ends saved with loading false', async () => {
      await respondSql();
      await respondEngine();
      const page = fixture.componentInstance;
      page.onSqlKey(key);
      page.saveSqlSetup();
      const first = http.expectOne(endpoint(ID) + '/template/sync');
      const firstBody = first.request.body as Sent;
      first.flush({}, { status: 503, statusText: 'Unavailable' });
      await vi.advanceTimersByTimeAsync(1_500);
      const repeat = http.expectOne(endpoint(ID) + '/template/sync');
      expect(repeat.request.body).toEqual(firstBody);
      const sent = repeat.request.body as Sent;
      repeat.flush({ commit_sha: 'landed', branch: 'main', committed_at: '2026-10-26T00:00:00Z' });
      await vi.advanceTimersByTimeAsync(0);
      await answerSavedReads(sent.files);
      expect(page.savingContent()).toBe(false);
      expect(page.contentSaved()).toBe(true);
    });

    it('keeps content and leaves loading once the retry budget is spent, then a manual retry works', async () => {
      await respondSql();
      await respondEngine();
      const page = fixture.componentInstance;
      page.onSqlKey(key);
      page.saveSqlSetup();
      const operationIds = new Set<string>();
      for (let attempt = 0; attempt < 12; attempt++) {
        const [pending] = http.match(endpoint(ID) + '/template/sync');
        if (!pending) break;
        operationIds.add((pending.request.body as Sent).operation_id);
        pending.flush({}, { status: 503, statusText: 'Unavailable' });
        await vi.advanceTimersByTimeAsync(16_000);
      }
      await tick();
      // Every attempt of this save carried the same key.
      expect(operationIds.size).toBe(1);
      http.expectNone(endpoint(ID) + '/template/sync');
      expect(page.savingContent()).toBe(false);
      expect(page.contentSaved()).toBe(false);
      expect(page.contentError()).toBeTruthy();
      expect(page.sqlKey()).toEqual(key);

      page.saveSqlSetup();
      const retry = http.expectOne(endpoint(ID) + '/template/sync');
      const sent = retry.request.body as Sent;
      // A manual repeat of the very same save keeps its operation, so the backend replays it
      // instead of committing twice.
      expect(sent.operation_id).toBe([...operationIds][0]);
      retry.flush({ commit_sha: 'retry', branch: 'main', committed_at: '2026-10-26T00:00:00Z' });
      await vi.advanceTimersByTimeAsync(0);
      await answerSavedReads(sent.files);
      expect(page.savingContent()).toBe(false);
      expect(page.contentSaved()).toBe(true);
    });
  });

  it('does not mark newer edits saved or navigate away when an in-flight save completes', async () => {
    await respondSql();
    await respondEngine();
    const page = fixture.componentInstance;
    const key = {
      ...emptySqlAnswerKey(),
      schema: 'CREATE TABLE source (id INT);',
      reference: 'SELECT id FROM source',
    };
    page.onSqlKey(key);
    page.saveSqlSetup();
    const write = http.expectOne(endpoint(ID) + '/template/sync');
    const sentFiles = (write.request.body as { files: { path: string; content: string }[] }).files;
    page.onSqlKey({ ...key, reference: 'SELECT id FROM source ORDER BY id' });
    write.flush({ commit_sha: 'saved', branch: 'main', committed_at: '2026-10-26T00:00:00Z' });
    await answerSavedReads(sentFiles);
    expect(page.sqlKey().reference).toBe('SELECT id FROM source ORDER BY id');
    expect(page.contentSaved()).toBe(false);
    expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
  });
});
