import {
  HttpErrorResponse,
  HttpEventType,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { authInterceptor } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import {
  ChatStreamEvent,
  EmptyChatMessageError,
  LongChatMessageError,
  MAX_CHAT_MESSAGE_LENGTH,
} from './chat-stream';
import { FunctionPolicy } from './function-models.models';
import { FunctionModelsService } from './function-models.service';

describe('FunctionModelsService', () => {
  let service: FunctionModelsService;
  let http: HttpTestingController;
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        FunctionModelsService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: { url: '/courses/c1/settings', navigate: vi.fn(), navigateByUrl: vi.fn() },
        },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: ToastService, useValue: toast },
      ],
    });
    service = TestBed.inject(FunctionModelsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('platformResources_readTheAssignmentsTheEvaluatorAndTheOverrides', async () => {
    const tutor = TestBed.runInInjectionContext(() => service.tutorResource(() => true));
    const moderator = TestBed.runInInjectionContext(() =>
      service.singleResource('MODERATOR', () => true),
    );
    const active = TestBed.runInInjectionContext(() => service.activeEvaluatorResource(() => true));
    const candidate = TestBed.runInInjectionContext(() =>
      service.evaluatorCandidateResource(() => true),
    );
    const overrides = TestBed.runInInjectionContext(() => service.overridesResource(() => true));
    TestBed.tick();

    const tutorRequest = http.expectOne('/api/llm/model-assignments/tutor/candidates');
    const activeRequest = http.expectOne('/api/llm/admin/evaluator-models/active');
    const candidateRequest = http.expectOne('/api/llm/admin/evaluator-models/calibration-target');
    const overridesRequest = http.expectOne('/api/llm/admin/course-model-overrides');
    // The screen shows each failure itself (its load error, or the count left out): no toast.
    for (const request of [tutorRequest, activeRequest, candidateRequest, overridesRequest]) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    }
    tutorRequest.flush({
      function: 'TUTOR',
      enabled: true,
      principal_model_deployment_id: 'd1',
      backups: [{ model_deployment_id: 'd3', priority: 1 }],
    });
    http.expectOne('/api/llm/model-assignments/moderator').flush({ model_deployment_id: 'd2' });
    activeRequest.flush({ id: 'd3', model_id: 'claude', credential_name: 'Anthropic' });
    candidateRequest.flush(null);
    overridesRequest.flush({
      items: [{ function: 'TUTOR', course_cohort_id: 'c1', activation_state: 'ACTIVE' }],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(tutor.value()?.backups[0].modelDeploymentId).toBe('d3');
    expect(moderator.value()?.modelDeploymentId).toBe('d2');
    expect(active.value()?.credentialName).toBe('Anthropic');
    expect(candidate.value()).toBeNull();
    expect(overrides.value()[0].courseCohortId).toBe('c1');
  });

  it('bulkCoursePolicyCalls_useCourseIdsAndVersionsForTheDecisionFourEndpoints', () => {
    let result: unknown;
    service.bulkCoursePolicyImpact('TUTOR', ['c1', 'c2'], 'OFF').subscribe(r => (result = r));
    const impact = http.expectOne('/api/llm/function-policies/tutor/courses/impact');
    expect(impact.request.method).toBe('POST');
    expect(impact.request.body).toEqual({ course_ids: ['c1', 'c2'], mode: 'OFF' });
    impact.flush({
      total: { function: 'TUTOR', mode: 'OFF', courses_affected: 2 },
      per_course: [
        { course_id: 'c1', impact: { function: 'TUTOR', mode: 'OFF', courses_affected: 1 } },
      ],
    });
    expect(result).toEqual({
      function: 'TUTOR',
      mode: 'OFF',
      coursesAffected: 2,
      perCourse: [
        { courseId: 'c1', impact: { function: 'TUTOR', mode: 'OFF', coursesAffected: 1 } },
      ],
    });

    service
      .saveCoursePolicies(
        'TUTOR',
        {
          courseIds: ['c1', 'c2'],
          mode: 'OFF',
          reason: 'Pilot',
          fallbackToOrganization: true,
          versions: { c1: 2 },
        },
        'bulk-apply',
      )
      .subscribe();
    const update = http.expectOne('/api/llm/function-policies/tutor/courses');
    expect(update.request.method).toBe('PUT');
    expect(update.request.body).toMatchObject({
      course_ids: ['c1', 'c2'],
      versions: { c1: 2 },
      reason: 'Pilot',
    });
    update.flush({ items: [] });

    service
      .removeCoursePolicies(
        'TUTOR',
        {
          courseIds: ['c1'],
          reason: 'Restore rule',
          versions: { c1: 2 },
        },
        'bulk-remove',
      )
      .subscribe();
    const removal = http.expectOne('/api/llm/function-policies/tutor/courses/removals');
    expect(removal.request.method).toBe('POST');
    expect(removal.request.body).toMatchObject({
      course_ids: ['c1'],
      versions: { c1: 2 },
      reason: 'Restore rule',
    });
    removal.flush({ items: [] });
  });

  it('evaluatorPlaces_readTheListQuietly_andKeepOnlyItsItems', async () => {
    const places = TestBed.runInInjectionContext(() => service.evaluatorPlacesResource(() => true));
    TestBed.tick();

    const request = http.expectOne('/api/llm/admin/evaluator-models');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      items: [
        { id: 'd1', model_id: 'm1', credential_name: 'Groq', state: 'ACTIVE', candidate_slot: 1 },
        {
          id: 'd2',
          model_id: 'm2',
          credential_name: 'Groq',
          state: 'CANDIDATE',
          candidate_slot: 2,
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(places.value()?.map(item => [item.id, item.candidateSlot])).toEqual([
      ['d1', 1],
      ['d2', 2],
    ]);
  });

  it('generatorAndChatModeration_readTheirPlatformRoutes_withoutAnErrorToast', async () => {
    const generator = TestBed.runInInjectionContext(() =>
      service.singleResource('GENERATOR', () => true),
    );
    TestBed.tick();

    const assignment = http.expectOne('/api/llm/model-assignments/generator');
    expect(assignment.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    assignment.flush({ model_deployment_id: 'd5' });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(generator.value()?.modelDeploymentId).toBe('d5');
  });

  it('savingTheGenerator_putsItsSingleModel', () => {
    service.saveSingle('GENERATOR', 'd5', 'k1').subscribe();

    const put = http.expectOne('/api/llm/model-assignments/generator');
    expect(put.request.method).toBe('PUT');
    expect(put.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(put.request.headers.get('Idempotency-Key')).toBe('k1');
    expect(put.request.body).toEqual({ model_deployment_id: 'd5' });
    put.flush({ model_deployment_id: 'd5' });
  });

  it('chainResource_readsTheCodeAgentCandidatesQuietly', () => {
    TestBed.runInInjectionContext(() => service.chainResource('CODE_AGENT', () => true));
    TestBed.tick();

    const read = http.expectOne('/api/llm/model-assignments/code_agent/candidates');
    expect(read.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    read.flush({});
  });

  it('platformResources_doNothingInACourse', () => {
    TestBed.runInInjectionContext(() => service.tutorResource(() => false));
    TestBed.runInInjectionContext(() => service.overridesResource(() => false));
    TestBed.tick();

    http.expectNone(() => true);
  });

  it('saves_sendTheIdempotencyKeyAndSnakeCaseBodies', () => {
    service.saveTutor('d1', ['d3'], 'k-1').subscribe();
    const tutor = http.expectOne('/api/llm/model-assignments/tutor/candidates');
    expect(tutor.request.method).toBe('PUT');
    expect(tutor.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(tutor.request.headers.get('Idempotency-Key')).toBe('k-1');
    expect(tutor.request.body).toEqual({
      principal_model_deployment_id: 'd1',
      backups: [{ model_deployment_id: 'd3', priority: 1 }],
    });
    tutor.flush({});

    service.saveChain('CODE_AGENT', 'd1', ['d3'], 'k-2').subscribe();
    const agent = http.expectOne('/api/llm/model-assignments/code_agent/candidates');
    expect(agent.request.method).toBe('PUT');
    expect(agent.request.headers.get('Idempotency-Key')).toBe('k-2');
    expect(agent.request.body).toEqual({
      principal_model_deployment_id: 'd1',
      backups: [{ model_deployment_id: 'd3', priority: 1 }],
    });
    agent.flush({});

    service.saveChatModeration('d7', 'd8', 'k-3').subscribe();
    const moderation = http.expectOne('/api/llm/model-assignments/social_moderation/candidates');
    expect(moderation.request.method).toBe('PUT');
    expect(moderation.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(moderation.request.headers.get('Idempotency-Key')).toBe('k-3');
    expect(moderation.request.body).toEqual({
      principal_model_deployment_id: 'd7',
      backups: [{ model_deployment_id: 'd8', priority: 1 }],
    });
    moderation.flush({});

    service.saveChatModeration('d7', null, 'k-4').subscribe();
    const alone = http.expectOne('/api/llm/model-assignments/social_moderation/candidates');
    expect(alone.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(alone.request.body).toEqual({ principal_model_deployment_id: 'd7', backups: [] });
    alone.flush({});

    service.saveSingle('EMBEDDING', 'd4', 'k-2').subscribe();
    const single = http.expectOne('/api/llm/model-assignments/embedding');
    expect(single.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(single.request.body).toEqual({ model_deployment_id: 'd4' });
    expect(single.request.headers.get('Idempotency-Key')).toBe('k-2');
    single.flush({});
  });

  it('evaluatorCandidates_areListedQuietly_withTheirSlot', () => {
    let listed: readonly unknown[] = [];
    service.listEvaluatorCandidates().subscribe(items => (listed = items));
    const list = http.expectOne('/api/llm/admin/evaluator-models');
    expect(list.request.method).toBe('GET');
    expect(list.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    list.flush({
      items: [
        { id: 'd3', credential_id: 'p2', model_id: 'claude', candidate_slot: 3, state: 'ACTIVE' },
      ],
    });

    expect(listed).toEqual([
      { id: 'd3', credentialId: 'p2', modelId: 'claude', candidateSlot: 3, state: 'ACTIVE' },
    ]);
  });

  it('anEvaluatorCandidate_isCreatedInAnExplicitSlot', () => {
    let created: unknown;
    service.createEvaluatorCandidate('p 1', 'llama', 2).subscribe(item => (created = item));
    const request = http.expectOne('/api/llm/admin/provider-credentials/p%201/deployments');
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({ model_id: 'llama', slot: 2 });
    request.flush({ id: 'd10', model_id: 'llama', candidate_slot: 2, chat_verified_at: null });

    expect(created).toEqual({
      id: 'd10',
      modelId: 'llama',
      candidateSlot: 2,
      chatVerifiedAt: null,
    });
  });

  it('evaluatorCandidate_isProposedAndDropped', () => {
    service.proposeEvaluator('d9').subscribe();
    const proposed = http.expectOne('/api/llm/admin/evaluator-models/d9/select-for-calibration');
    expect(proposed.request.method).toBe('POST');
    expect(proposed.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    service.dropEvaluatorCandidate('d9').subscribe();
    const dropped = http.expectOne('/api/llm/admin/evaluator-models/d9');
    expect(dropped.request.method).toBe('DELETE');
    expect(dropped.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('chatStream_sendsTheMessageAndReadsTheDeltasAndTheEnd', () => {
    const events: ChatStreamEvent[] = [];
    let completed = false;
    service.chatStream('d 9', '  Hola  ').subscribe({
      next: event => events.push(event),
      complete: () => (completed = true),
    });

    const request = http.expectOne('/api/llm/admin/evaluator-models/d%209/chat/stream');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ message: 'Hola' });
    expect(request.request.responseType).toBe('text');
    expect(request.request.reportProgress).toBe(true);
    expect(request.request.headers.get('Accept')).toBe('text/event-stream');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush('event:delta\ndata:Hola\n\nevent:delta\ndata:  mundo\n\nevent:done\ndata:\n\n');

    expect(events).toEqual([
      { type: 'delta', text: 'Hola' },
      { type: 'delta', text: ' mundo' },
      { type: 'done' },
    ]);
    expect(completed).toBe(true);
  });

  it('chatStream_emitsTheDeltasWhileTheAnswerArrives', () => {
    const events: ChatStreamEvent[] = [];
    service.chatStream('d1', 'Hola').subscribe(event => events.push(event));
    const request = http.expectOne('/api/llm/admin/evaluator-models/d1/chat/stream');

    request.event({
      type: HttpEventType.DownloadProgress,
      loaded: 20,
      partialText: 'event:delta\ndata:Ho',
    });
    expect(events).toEqual([]);

    const streamed = 'event:delta\ndata:Hola\n\nevent:del';
    request.event({
      type: HttpEventType.DownloadProgress,
      loaded: streamed.length,
      partialText: streamed,
    });
    expect(events).toEqual([{ type: 'delta', text: 'Hola' }]);

    request.flush(`${streamed}ta\ndata:  mundo\n\nevent:done\ndata:\n\n`);
    expect(events).toEqual([
      { type: 'delta', text: 'Hola' },
      { type: 'delta', text: ' mundo' },
      { type: 'done' },
    ]);
  });

  it('chatStream_ignoresAProgressReportThatShrinks', () => {
    const events: ChatStreamEvent[] = [];
    service.chatStream('d1', 'Hola').subscribe(event => events.push(event));
    const request = http.expectOne('/api/llm/admin/evaluator-models/d1/chat/stream');
    const first = 'event:delta\ndata:Hola\n\n';

    request.event({
      type: HttpEventType.DownloadProgress,
      loaded: first.length,
      partialText: first,
    });
    // A shorter report must not move the offset backwards: the tail would be read twice.
    request.event({
      type: HttpEventType.DownloadProgress,
      loaded: 9,
      partialText: 'event:del',
    });
    const grown = `${first}event:delta\ndata:  mundo\n\n`;
    request.event({
      type: HttpEventType.DownloadProgress,
      loaded: grown.length,
      partialText: grown,
    });

    expect(events).toEqual([
      { type: 'delta', text: 'Hola' },
      { type: 'delta', text: ' mundo' },
    ]);
  });

  it('chatStream_readsTheTokenUsageWhenTheDoneEventCarriesIt', () => {
    const events: ChatStreamEvent[] = [];
    service.chatStream('d1', 'Hola').subscribe(event => events.push(event));

    http
      .expectOne('/api/llm/admin/evaluator-models/d1/chat/stream')
      .flush('event:done\ndata:{"input_tokens":3,"output_tokens":2}\n\n');

    expect(events).toEqual([{ type: 'done', tokens: { inputTokens: 3, outputTokens: 2 } }]);
  });

  it('chatStream_reportsTheProviderErrorEventWithoutThrowing', () => {
    const events: ChatStreamEvent[] = [];
    let failed = false;
    service.chatStream('d1', 'Hola').subscribe({
      next: event => events.push(event),
      error: () => (failed = true),
    });

    http
      .expectOne('/api/llm/admin/evaluator-models/d1/chat/stream')
      .flush('event:error\ndata:No se pudo completar la respuesta del proveedor.\n\n');

    expect(events).toEqual([
      { type: 'error', message: 'No se pudo completar la respuesta del proveedor.' },
    ]);
    expect(failed).toBe(false);
  });

  it('chatStream_surfacesAnHttpFailure', () => {
    let failure: unknown;
    service.chatStream('d1', 'Hola').subscribe({
      error: (error: unknown) => {
        failure = error;
      },
    });

    http
      .expectOne('/api/llm/admin/evaluator-models/d1/chat/stream')
      .flush('boom', { status: 500, statusText: 'Internal Server Error' });

    expect(failure).toBeInstanceOf(HttpErrorResponse);
  });

  it('chatStream_rejectsAnEmptyMessageWithoutCallingTheBackend', () => {
    let failure: unknown;
    service.chatStream('d1', '   ').subscribe({
      error: (error: unknown) => {
        failure = error;
      },
    });

    expect(failure).toBeInstanceOf(EmptyChatMessageError);
    http.expectNone(() => true);
  });

  it('chatStream_rejectsAMessageOverTheLimitWithoutCallingTheBackend', () => {
    let failure: unknown;
    service.chatStream('d1', 'x'.repeat(MAX_CHAT_MESSAGE_LENGTH + 1)).subscribe({
      error: (error: unknown) => {
        failure = error;
      },
    });

    expect(failure).toBeInstanceOf(LongChatMessageError);
    http.expectNone(() => true);
  });

  it('chatStream_stopsAtDone_andIgnoresWhatTheBodyCarriesAfterwards', () => {
    const events: ChatStreamEvent[] = [];
    let completed = false;
    service.chatStream('d1', 'Hola').subscribe({
      next: event => events.push(event),
      complete: () => (completed = true),
    });

    http
      .expectOne('/api/llm/admin/evaluator-models/d1/chat/stream')
      .flush('event:delta\ndata:a\n\nevent:done\ndata:\n\nevent:delta\ndata:b\n\n');

    expect(events).toEqual([{ type: 'delta', text: 'a' }, { type: 'done' }]);
    expect(completed).toBe(true);
  });

  it('chatStream_stopsAtTheProviderError_andIgnoresWhatTheBodyCarriesAfterwards', () => {
    const events: ChatStreamEvent[] = [];
    let completed = false;
    let failed = false;
    service.chatStream('d1', 'Hola').subscribe({
      next: event => events.push(event),
      complete: () => (completed = true),
      error: () => (failed = true),
    });

    http
      .expectOne('/api/llm/admin/evaluator-models/d1/chat/stream')
      .flush('event:delta\ndata:a\n\nevent:error\ndata:falló\n\nevent:delta\ndata:b\n\n');

    expect(events).toEqual([
      { type: 'delta', text: 'a' },
      { type: 'error', message: 'falló' },
    ]);
    expect(completed).toBe(true);
    expect(failed).toBe(false);
  });

  it('courseCalls_useTheCoursePath', async () => {
    const assignments = TestBed.runInInjectionContext(() =>
      service.courseAssignmentsResource(() => 'c 1'),
    );
    const deployments = TestBed.runInInjectionContext(() =>
      service.courseDeploymentsResource(() => 'c 1'),
    );
    TestBed.tick();
    const assignmentRequest = http.expectOne('/api/llm/courses/c%201/model-assignments');
    expect(assignmentRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    assignmentRequest.flush({
      items: [
        {
          function: 'EVALUATOR',
          source: 'COURSE',
          principal_model_deployment_id: 'd3',
          backups: [],
          activation_state: 'PENDING_CALIBRATION',
        },
      ],
    });
    const deploymentRequest = http.expectOne('/api/llm/courses/c%201/model-deployments');
    expect(deploymentRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    deploymentRequest.flush({ items: [] });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(assignments.value()[0].activationState).toBe('PENDING_CALIBRATION');
    expect(deployments.value()).toEqual([]);

    service.saveForCourse('c 1', 'TUTOR', 'd1', ['d3']).subscribe();
    const put = http.expectOne('/api/llm/courses/c%201/model-assignments/tutor');
    expect(put.request.method).toBe('PUT');
    expect(put.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(put.request.body).toEqual({
      principal_model_deployment_id: 'd1',
      backups: [{ model_deployment_id: 'd3', priority: 1 }],
    });
    put.flush({});

    service.saveForCourse('c 1', 'TUTOR', 'd1', []).subscribe();
    const putEmpty = http.expectOne('/api/llm/courses/c%201/model-assignments/tutor');
    expect(putEmpty.request.body).toEqual({ principal_model_deployment_id: 'd1', backups: [] });
    putEmpty.flush({});

    service.saveForCourse('c 1', 'AUTHORING', 'd2', []).subscribe();
    const putAuthoring = http.expectOne('/api/llm/courses/c%201/model-assignments/authoring');
    expect(putAuthoring.request.method).toBe('PUT');
    expect(putAuthoring.request.body).toEqual({
      principal_model_deployment_id: 'd2',
    });
    putAuthoring.flush({});

    service.saveForCourse('c 1', 'MODERATOR', 'd2', []).subscribe();
    const putModerator = http.expectOne('/api/llm/courses/c%201/model-assignments/moderator');
    expect(putModerator.request.body).toEqual({ principal_model_deployment_id: 'd2' });
    putModerator.flush({});

    service.resetForCourse('c 1', 'MODERATOR').subscribe();
    const reset = http.expectOne('/api/llm/courses/c%201/model-assignments/moderator');
    expect(reset.request.method).toBe('DELETE');
    expect(reset.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('theCodeAgentInACourse_savesItsBackupsAndResetsOnItsOwnPath', () => {
    service.saveForCourse('c1', 'CODE_AGENT', 'd1', ['d3', 'd4']).subscribe();
    const put = http.expectOne('/api/llm/courses/c1/model-assignments/code_agent');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({
      principal_model_deployment_id: 'd1',
      backups: [
        { model_deployment_id: 'd3', priority: 1 },
        { model_deployment_id: 'd4', priority: 2 },
      ],
    });
    put.flush({});

    service.resetForCourse('c1', 'CODE_AGENT').subscribe();
    const reset = http.expectOne('/api/llm/courses/c1/model-assignments/code_agent');
    expect(reset.request.method).toBe('DELETE');
    reset.flush({});
  });

  it('personalKeys_readActivateAndDeactivateOnTheCoursePath', async () => {
    const activations = TestBed.runInInjectionContext(() =>
      service.personalKeysResource(() => 'c 1'),
    );
    TestBed.tick();
    http.expectOne('/api/llm/courses/c%201/personal-keys').flush({
      items: [
        {
          function: 'tutor',
          owner_user_id: 'u2',
          mine: false,
          status: 'ACTIVE',
          updated_at: '2026-10-21T12:00:00Z',
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(activations.value()[0].ownerUserId).toBe('u2');

    service.activatePersonalKey('c 1', 'generator', 'd9', { acceptTermsVersion: 'v1' }).subscribe();
    const put = http.expectOne('/api/llm/courses/c%201/personal-keys/generator');
    expect(put.request.method).toBe('PUT');
    expect(put.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(put.request.body).toEqual({ model_deployment_id: 'd9', accept_terms_version: 'v1' });
    put.flush({});

    service.deactivatePersonalKey('c 1', 'tutor').subscribe();
    const deleted = http.expectOne('/api/llm/courses/c%201/personal-keys/tutor');
    expect(deleted.request.method).toBe('DELETE');
    expect(deleted.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    deleted.flush(null);

    service.probePersonalKey('c 1', 'agent').subscribe();
    const probe = http.expectOne('/api/llm/courses/c%201/personal-keys/agent/probe');
    expect(probe.request.method).toBe('POST');
    expect(probe.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    probe.flush({});
  });

  it('activatesWithTheAcceptedTermsAndTheReplaceFlag_andReadsTheTermsQuietly', () => {
    service
      .activatePersonalKey('c1', 'practical_grader', 'd9', {
        acceptTermsVersion: 'v2',
        replace: true,
      })
      .subscribe();
    const put = http.expectOne('/api/llm/courses/c1/personal-keys/practical_grader');
    expect(put.request.body).toEqual({
      model_deployment_id: 'd9',
      accept_terms_version: 'v2',
      replace: true,
    });
    put.flush({});

    let terms: unknown;
    service.personalKeyTerms().subscribe(value => (terms = value));
    const read = http.expectOne('/api/llm/personal-keys/terms');
    expect(read.request.method).toBe('GET');
    expect(read.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    read.flush({ version: 'v2', text: 'Terms' });
    expect(terms).toEqual({ version: 'v2', text: 'Terms' });
  });

  it('activatePersonalKey_sendsTheTermsVersionTheCapAndTheReplaceConfirmation', () => {
    service
      .activatePersonalKey('c1', 'tutor', 'd1', {
        acceptTermsVersion: 'v2',
        studentCapUsd: 5,
        studentCapPeriod: 'WEEK',
        replace: true,
      })
      .subscribe();
    const put = http.expectOne('/api/llm/courses/c1/personal-keys/tutor');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({
      model_deployment_id: 'd1',
      accept_terms_version: 'v2',
      student_cap_usd: 5,
      student_cap_period: 'WEEK',
      replace: true,
    });
    put.flush({});
  });

  it('updatePersonalKeyStudentCap_patchesTheCapQuietly_andANullAmountRemovesIt', () => {
    service
      .updatePersonalKeyStudentCap('c 1', 'tutor', { studentCapUsd: 3, studentCapPeriod: 'MONTH' })
      .subscribe();
    const patch = http.expectOne('/api/llm/courses/c%201/personal-keys/tutor/student-cap');
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(patch.request.body).toEqual({ student_cap_usd: 3, student_cap_period: 'MONTH' });
    patch.flush({});

    service
      .updatePersonalKeyStudentCap('c 1', 'tutor', { studentCapUsd: null, studentCapPeriod: null })
      .subscribe();
    const removed = http.expectOne('/api/llm/courses/c%201/personal-keys/tutor/student-cap');
    expect(removed.request.body).toEqual({ student_cap_usd: null, student_cap_period: null });
    removed.flush({});
  });

  it('personalKeyTermsResource_readsTheTermsQuietly_andNotWhenItIsNotAsked', async () => {
    const off = TestBed.runInInjectionContext(() => service.personalKeyTermsResource(() => false));
    const terms = TestBed.runInInjectionContext(() => service.personalKeyTermsResource(() => true));
    TestBed.tick();
    const request = http.expectOne('/api/llm/personal-keys/terms');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ version: 'v1', text: 'Terms' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(terms.value()).toEqual({ version: 'v1', text: 'Terms' });
    expect(off.value()).toBeUndefined();
  });

  it('embeddingReindexEstimateResource_readsTheEstimateQuietly_andOnlyWhenItIsAsked', async () => {
    const off = TestBed.runInInjectionContext(() =>
      service.embeddingReindexEstimateResource(
        () => 'c 1',
        () => false,
      ),
    );
    const estimate = TestBed.runInInjectionContext(() =>
      service.embeddingReindexEstimateResource(
        () => 'c 1',
        () => true,
      ),
    );
    TestBed.tick();
    const request = http.expectOne(
      '/api/llm/courses/c%201/personal-keys/embedding/reindex-estimate',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ chunksToReindex: 42, currentModel: 'onnx-local:bge' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(estimate.value()).toEqual({ chunksToReindex: 42, currentModel: 'onnx-local:bge' });
    expect(off.value()).toBeUndefined();
  });

  it('personalKeyMutations_doNotToastUnknownProblemDetails', () => {
    const secret = 'SECRET: worker stack trace and SQL detail';
    let activationFailure: unknown;
    service.activatePersonalKey('c1', 'generator', 'd1', { acceptTermsVersion: 'v1' }).subscribe({
      error: (failure: unknown) => (activationFailure = failure),
    });
    const activation = http.expectOne('/api/llm/courses/c1/personal-keys/generator');
    activation.flush(
      { type: 'about:blank', title: 'Unprocessable Entity', status: 422, detail: secret },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    let deactivationFailure: unknown;
    service.deactivatePersonalKey('c1', 'tutor').subscribe({
      error: (failure: unknown) => (deactivationFailure = failure),
    });
    const deactivation = http.expectOne('/api/llm/courses/c1/personal-keys/tutor');
    deactivation.flush(
      { type: 'about:blank', title: 'Internal Server Error', status: 500, detail: secret },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(activation.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(deactivation.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(activationFailure).toBeInstanceOf(ApiError);
    expect(deactivationFailure).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
    expect(JSON.stringify(toast.error.mock.calls)).not.toContain(secret);
  });

  it('readsTheChatModerationChainQuietly_andNotWhenItIsNotAsked', async () => {
    const chain = TestBed.runInInjectionContext(() =>
      service.chatModerationChainResource(() => true),
    );
    const off = TestBed.runInInjectionContext(() =>
      service.chatModerationChainResource(() => false),
    );
    TestBed.tick();

    const request = http.expectOne('/api/llm/model-assignments/social_moderation/candidates');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ principal_model_deployment_id: 'd7', backups: [] });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(chain.value()).toEqual({ principalModelDeploymentId: 'd7', backups: [] });
    expect(off.value()).toBeUndefined();
  });

  it('courseAgent_startsOffAndIsSwitchedOnTheCoursePath', async () => {
    const setting = TestBed.runInInjectionContext(() => service.courseAgentResource(() => 'c 1'));
    expect(setting.value()).toEqual({ enabled: false });
    TestBed.tick();
    const get = http.expectOne('/api/llm/courses/c%201/agent');
    expect(get.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    get.flush({ enabled: true, updated_at: '2026-10-22T12:00:00Z', updated_by: 'u1' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(setting.value()).toEqual({
      enabled: true,
      updatedAt: '2026-10-22T12:00:00Z',
      updatedBy: 'u1',
    });

    service.setCourseAgent('c 1', false).subscribe();
    const put = http.expectOne('/api/llm/courses/c%201/agent');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ enabled: false });
    put.flush({ enabled: false });
  });
  it('policies_readTheOrganizationPoliciesQuietly_andNotWhenItIsNotAsked', async () => {
    const policies = TestBed.runInInjectionContext(() => service.policiesResource(() => true));
    const off = TestBed.runInInjectionContext(() => service.policiesResource(() => false));
    TestBed.tick();

    const request = http.expectOne('/api/llm/function-policies');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      items: [
        {
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          fallback_to_organization: true,
          fallback_cap_usd: 12.5,
          fallback_cap_period: 'MONTH',
          ai_hold_hours: 72,
          pending_mode: 'OFF',
          pending_effective_at: '2026-11-20T00:00:00Z',
          version: 3,
          updated_at: '2026-11-09T12:00:00Z',
        },
        {
          function: 'AGENT',
          mode: null,
          fallback_to_organization: false,
          ai_hold_hours: 72,
          version: 1,
          updated_at: '2026-11-09T12:00:00Z',
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(policies.value().length).toBe(2);
    const tutor = policies.value()[0];
    expect([
      tutor.function,
      tutor.mode,
      tutor.fallbackToOrganization,
      tutor.fallbackCapUsd,
      tutor.fallbackCapPeriod,
      tutor.aiHoldHours,
      tutor.pendingMode,
      tutor.pendingEffectiveAt,
    ]).toEqual([
      'TUTOR',
      'TEACHER_KEY_ONLY',
      true,
      12.5,
      'MONTH',
      72,
      'OFF',
      '2026-11-20T00:00:00Z',
    ]);
    expect(policies.value()[1].mode).toBeNull();
    expect(off.value()).toEqual([]);
  });

  it('savePolicy_putsTheModeOnTheFunctionPathWithItsIdempotencyKey', () => {
    let saved: unknown;
    service
      .savePolicy(
        'EVALUATOR',
        {
          mode: 'TEACHER_KEY_ONLY',
          effectiveAt: '2026-11-20T00:00:00Z',
          fallbackToOrganization: true,
          fallbackCapUsd: 10,
          fallbackCapPeriod: 'COURSE',
          aiHoldHours: 48,
          acknowledgeDependents: true,
          reason: 'Pilot',
        },
        'key-1',
      )
      .subscribe(policy => (saved = policy));

    const put = http.expectOne('/api/llm/function-policies/evaluator');
    expect(put.request.method).toBe('PUT');
    expect(put.request.headers.get('Idempotency-Key')).toBe('key-1');
    expect(put.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(put.request.body).toEqual({
      mode: 'TEACHER_KEY_ONLY',
      effective_at: '2026-11-20T00:00:00Z',
      fallback_to_organization: true,
      fallback_cap_usd: 10,
      fallback_cap_period: 'COURSE',
      ai_hold_hours: 48,
      acknowledge_dependents: true,
      reason: 'Pilot',
    });
    put.flush({
      function: 'EVALUATOR',
      mode: 'ORGANIZATION',
      fallback_to_organization: true,
      ai_hold_hours: 48,
      pending_mode: 'TEACHER_KEY_ONLY',
      version: 4,
      updated_at: '2026-11-09T12:00:00Z',
    });
    const result = saved as FunctionPolicy;
    expect([result.function, result.pendingMode, result.version]).toEqual([
      'EVALUATOR',
      'TEACHER_KEY_ONLY',
      4,
    ]);
  });

  it('savePolicy_failuresAreShownByTheScreen_notToasted', () => {
    const secret = 'SECRET: policy stack trace';
    let failure: unknown;
    service
      .savePolicy('MODERATOR', { mode: 'OFF', fallbackToOrganization: false, reason: 'x' }, 'key-2')
      .subscribe({ error: (error: unknown) => (failure = error) });
    http.expectOne('/api/llm/function-policies/moderator').flush(
      {
        type: 'about:blank',
        title: 'Unprocessable Entity',
        status: 422,
        code: 'LLM_FUNCTION_POLICY_DEPENDENTS_UNACKNOWLEDGED',
        detail: secret,
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(failure).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('policyImpact_asksTheImpactOfTheModeOnTheFunctionPath', () => {
    let impact: unknown;
    service.policyImpact('MODERATOR', 'TEACHER_KEY_ONLY').subscribe(value => (impact = value));

    const get = http.expectOne(
      request =>
        request.url === '/api/llm/function-policies/moderator/impact' &&
        request.params.get('mode') === 'TEACHER_KEY_ONLY',
    );
    expect(get.request.method).toBe('GET');
    expect(get.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    get.flush({
      function: 'MODERATOR',
      mode: 'TEACHER_KEY_ONLY',
      courses_affected: 14,
      courses_without_tutor: 3,
      dependent_functions: [{ function: 'TUTOR', courses: 3 }],
      teacher_keys_affected: 5,
    });
    expect(impact).toEqual({
      function: 'MODERATOR',
      mode: 'TEACHER_KEY_ONLY',
      coursesAffected: 14,
      coursesWithoutTutor: 3,
      dependentFunctions: [{ function: 'TUTOR', courses: 3 }],
      teacherKeysAffected: 5,
    });
  });

  it('coursePolicies_useTheCourseExceptionEndpointsAndSendVersionedBodies', async () => {
    const policies = TestBed.runInInjectionContext(() =>
      service.coursePoliciesResource(() => 'TUTOR'),
    );
    TestBed.tick();
    const list = http.expectOne('/api/llm/function-policies/tutor/courses');
    list.flush({
      items: [
        {
          course_id: 'c1',
          function: 'TUTOR',
          mode: 'OFF',
          fallback_to_organization: false,
          ai_hold_hours: 72,
          pending_removal: true,
          pending_effective_at: '2026-11-20T00:00:00Z',
          version: 3,
          updated_at: '2026-11-13T12:00:00Z',
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(policies.value()[0]).toMatchObject({ courseId: 'c1', pendingRemoval: true, version: 3 });

    const detail = TestBed.runInInjectionContext(() =>
      service.coursePolicyResource(
        () => 'TUTOR',
        () => 'c1',
      ),
    );
    TestBed.tick();
    const getDetail = http.expectOne('/api/llm/function-policies/tutor/courses/c1');
    getDetail.flush({
      course_id: 'c1',
      function: 'TUTOR',
      mode: 'OFF',
      fallback_to_organization: false,
      ai_hold_hours: 72,
      pending_removal: true,
      version: 3,
      updated_at: '2026-11-13T12:00:00Z',
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(detail.value()?.courseId).toBe('c1');

    service
      .saveCoursePolicy(
        'TUTOR',
        'c1',
        {
          mode: 'OFF',
          fallbackToOrganization: false,
          reason: 'Pilot',
          version: 3,
        },
        'course-key',
      )
      .subscribe();
    const put = http.expectOne('/api/llm/function-policies/tutor/courses/c1');
    expect(put.request.method).toBe('PUT');
    expect(put.request.headers.get('Idempotency-Key')).toBe('course-key');
    expect(put.request.body).toMatchObject({ mode: 'OFF', reason: 'Pilot', version: 3 });
    put.flush({
      course_id: 'c1',
      function: 'TUTOR',
      mode: 'OFF',
      fallback_to_organization: false,
      ai_hold_hours: 72,
      pending_removal: false,
      version: 4,
      updated_at: '2026-11-13T12:00:00Z',
    });

    service.coursePolicyImpact('TUTOR', 'c1', 'OFF').subscribe();
    const impact = http.expectOne(
      request =>
        request.url === '/api/llm/function-policies/tutor/courses/c1/impact' &&
        request.params.get('mode') === 'OFF',
    );
    expect(impact.request.method).toBe('GET');
    impact.flush({ function: 'TUTOR', mode: 'OFF', courses_affected: 1 });

    service
      .removeCoursePolicy('TUTOR', 'c1', {
        reason: 'Restore org',
        version: 4,
        effectiveAt: '2026-11-21T00:00:00Z',
      })
      .subscribe();
    const remove = http.expectOne('/api/llm/function-policies/tutor/courses/c1');
    expect(remove.request.method).toBe('DELETE');
    expect(remove.request.body).toEqual({
      reason: 'Restore org',
      version: 4,
      effective_at: '2026-11-21T00:00:00Z',
    });
    remove.flush({
      course_id: 'c1',
      function: 'TUTOR',
      mode: 'OFF',
      fallback_to_organization: false,
      ai_hold_hours: 72,
      pending_removal: true,
      version: 5,
      updated_at: '2026-11-13T12:00:00Z',
    });

    const history = TestBed.runInInjectionContext(() =>
      service.policyHistoryResource(
        () => 'TUTOR',
        () => true,
        () => 'c1',
      ),
    );
    TestBed.tick();
    const historyRequest = http.expectOne('/api/llm/function-policies/tutor/courses/c1/history');
    expect(historyRequest.request.method).toBe('GET');
    historyRequest.flush({ items: [] });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(history.value()).toEqual([]);
  });

  it('cancelPendingPolicy_deletesOnlyThePendingChange', () => {
    let policy: unknown;
    service.cancelPendingPolicy('TUTOR').subscribe(value => (policy = value));

    const deleted = http.expectOne('/api/llm/function-policies/tutor/pending');
    expect(deleted.request.method).toBe('DELETE');
    expect(deleted.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    deleted.flush({
      function: 'TUTOR',
      mode: 'ORGANIZATION',
      fallback_to_organization: true,
      ai_hold_hours: 72,
      version: 5,
      updated_at: '2026-11-09T12:00:00Z',
    });
    expect([(policy as FunctionPolicy).function, (policy as FunctionPolicy).version]).toEqual([
      'TUTOR',
      5,
    ]);
    expect((policy as { pendingMode?: string }).pendingMode).toBeUndefined();
  });

  it('policyHistory_readsTheInsertOnlyHistoryOfTheFunction', async () => {
    const history = TestBed.runInInjectionContext(() =>
      service.policyHistoryResource(() => 'OPEN_ANSWER_GRADER'),
    );
    const none = TestBed.runInInjectionContext(() =>
      service.policyHistoryResource(() => undefined),
    );
    TestBed.tick();

    const request = http.expectOne('/api/llm/function-policies/open_answer_grader/history');
    expect(request.request.method).toBe('GET');
    request.flush({
      items: [
        {
          action: 'CANCELLED',
          mode: 'OFF',
          effective_at: '2026-11-20T00:00:00Z',
          fallback_to_organization: false,
          ai_hold_hours: 72,
          reason: 'Mistake',
          changed_by: 'u1',
          changed_at: '2026-11-10T12:00:00Z',
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(history.value()).toEqual([
      {
        action: 'CANCELLED',
        mode: 'OFF',
        effectiveAt: '2026-11-20T00:00:00Z',
        fallbackToOrganization: false,
        aiHoldHours: 72,
        reason: 'Mistake',
        changedBy: 'u1',
        changedAt: '2026-11-10T12:00:00Z',
      },
    ]);
    expect(none.value()).toEqual([]);
  });

  it('courseAiFunctions_readTheStatusOfTheCourseQuietly', async () => {
    const functions = TestBed.runInInjectionContext(() =>
      service.courseAiFunctionsResource(() => 'c 1'),
    );
    TestBed.tick();
    const request = http.expectOne('/api/llm/courses/c%201/ai-functions');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      items: [
        {
          function: 'TUTOR',
          effective_status: 'DEGRADED',
          effective_mode: 'TEACHER_KEY_ONLY',
          pending_change: { mode: 'OFF', effective_at: '2026-12-01T00:00:00Z' },
          fallback: { enabled: true, cap_usd: 10, cap_period: 'WEEK', remaining_usd: 4 },
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    const first = functions.value()[0];
    expect(first.effectiveStatus).toBe('DEGRADED');
    expect(first.effectiveMode).toBe('TEACHER_KEY_ONLY');
    expect(first.pendingChange).toEqual({ mode: 'OFF', effectiveAt: '2026-12-01T00:00:00Z' });
    expect(first.fallback).toEqual({
      enabled: true,
      capUsd: 10,
      capPeriod: 'WEEK',
      remainingUsd: 4,
    });
  });
});
