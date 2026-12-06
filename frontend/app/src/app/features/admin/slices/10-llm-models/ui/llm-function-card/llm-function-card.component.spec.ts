import { ApplicationRef, Component, signal, TemplateRef, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { EMPTY, type Observable, of, throwError } from 'rxjs';

import { GenericChatMessage, GenericDrawer, GenericSelectOption } from '@2026-p4-fe/ui';

import { expect, type Mock, vi } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { FunctionModelsService } from '../../data-access/function-models.service';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  ANTHROPIC_CARD,
  GROQ_CARD,
  ONNX_CARD,
} from '../../../09-llm-providers/data-access/llm-provider.fixture';
import {
  CourseFunctionPolicy,
  choicesOf,
  FunctionDraft,
  FUNCTIONS,
  FunctionSpec,
} from '../../data-access/function-models.models';
import { FunctionChatState } from '../llm-chat-probe/llm-chat-probe.component';
import { LlmFunctionCardComponent } from './llm-function-card.component';
import { LlmFunctionPolicyComponent } from './llm-function-policy.component';

const CHOICES = choicesOf(
  [GROQ_CARD, ANTHROPIC_CARD, ONNX_CARD],
  { p1: [{ modelId: 'llama-3.1-8b-instant', kind: 'chat' }] },
  'platform',
);
@Component({
  template: '<ng-template #extra><p class="extra">Controles de tu key</p></ng-template>',
})
class ExtraHostComponent {
  readonly extra = viewChild.required<TemplateRef<unknown>>('extra');
}

const spec = (key: FunctionSpec['key']): FunctionSpec => FUNCTIONS.find(fn => fn.key === key)!;

/** The chat of a card, with its live state, as the panel hands it over. */
const chatState = (overrides: Partial<FunctionChatState> = {}): FunctionChatState => ({
  ref: 'p1|llama-3.3-70b-versatile',
  modelLabel: 'Groq · llama-3.3-70b-versatile',
  messages: signal<GenericChatMessage[]>([]),
  sending: signal(false),
  error: signal<string | null>(null),
  tokens: signal(null),
  ...overrides,
});

describe('LlmFunctionCardComponent', () => {
  let fixture: ComponentFixture<LlmFunctionCardComponent>;
  let card: LlmFunctionCardComponent;
  const testData: {
    courseExceptions: readonly CourseFunctionPolicy[];
    catalogEntries: readonly { id: string; name: string }[];
  } = { courseExceptions: [], catalogEntries: [] };
  let removeCoursePolicy: Mock<FunctionModelsService['removeCoursePolicy']>;

  beforeEach(() => {
    testData.courseExceptions = [];
    testData.catalogEntries = [];
  });

  function render(key: FunctionSpec['key'], extra: Record<string, unknown> = {}): HTMLElement {
    removeCoursePolicy = vi.fn<FunctionModelsService['removeCoursePolicy']>(() => EMPTY);
    TestBed.configureTestingModule({
      imports: [LlmFunctionCardComponent, ExtraHostComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: (): readonly { id: string; name: string }[] => testData.catalogEntries,
            state: (): string => 'ready',
            ensureLoaded: vi.fn(),
          },
        },
        {
          provide: FunctionModelsService,
          useValue: {
            removeCoursePolicy,
            calibratedCourses: (): Observable<number> => of(0),
            coursePoliciesResource: (): {
              value: () => readonly CourseFunctionPolicy[];
              hasValue: () => boolean;
              error: () => undefined;
              isLoading: () => boolean;
              reload: Mock;
            } => ({
              value: (): readonly CourseFunctionPolicy[] => testData.courseExceptions,
              hasValue: (): boolean => true,
              error: (): undefined => undefined,
              isLoading: (): boolean => false,
              reload: vi.fn(),
            }),
            policyHistoryResource: (): {
              value: () => never[];
              error: () => undefined;
              isLoading: () => boolean;
              reload: Mock;
            } => ({
              value: (): never[] => [],
              error: (): undefined => undefined,
              isLoading: (): boolean => false,
              reload: vi.fn(),
            }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(LlmFunctionCardComponent);
    card = fixture.componentInstance;
    fixture.componentRef.setInput('spec', spec(key));
    fixture.componentRef.setInput('choices', CHOICES);
    for (const [name, value] of Object.entries(extra)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const text = (host: HTMLElement): string => host.textContent?.replace(/\s+/g, ' ') ?? '';

  it('cannot save while the chain is loading', () => {
    const host = render('CODE_AGENT', { loading: true });
    const saved: FunctionDraft[] = [];
    card.saveRequested.subscribe(value => saved.push(value));
    card.drawerOpen.set(true);
    card.pick(0, 'p1|llama-3.3-70b-versatile');
    fixture.detectChanges();
    const save = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Guardar'),
    );
    expect(save?.disabled).toBe(true);
    save?.click();
    card.save();
    expect(saved).toEqual([]);
  });

  it('tutorOffersChatModelsGroupedAsProviderAndModel', () => {
    const host = render('TUTOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
    });

    expect(text(host)).toContain('Tutor');
    expect(card.helpTopic().titleKey).toBe('admin.llm.functions.TUTOR.name');
    expect(card.helpTopic().stepKeys).toEqual(['admin.llm.functions.TUTOR.description']);
    expect(card.options().map(option => option.label)).toContain('Groq · llama-3.3-70b-versatile');
    expect(card.options().some(option => option.label.includes('all-MiniLM'))).toBe(false);
    expect(card.status().text).toBe('Activo');
  });

  it('globalEditableCardUsesAnAccessibleFunctionLink_andCourseCardsKeepTheDrawerTrigger', () => {
    const globalHost = render('TUTOR', { scopeKind: 'global', linkToFunctionPage: true });
    const link = globalHost.querySelector<HTMLAnchorElement>('a.title-btn');
    expect(link?.getAttribute('href')).toBe('/admin/llm/models/tutor');
    expect(link?.getAttribute('aria-label')).toBeTruthy();

    fixture.componentRef.setInput('scopeKind', 'course');
    fixture.detectChanges();
    expect(globalHost.querySelector('a.title-btn')).toBeNull();
    globalHost.querySelector<HTMLButtonElement>('button.title-btn')?.click();
    expect(card.drawerOpen()).toBe(true);

    fixture.componentRef.setInput('scopeKind', 'global');
    fixture.componentRef.setInput('readOnly', true);
    fixture.detectChanges();
    expect(globalHost.querySelector('a.title-btn')).toBeNull();
    expect(globalHost.querySelector('button.title-btn')).toBeTruthy();
  });

  it('showsTheModelChainInlineOnTheFunctionPageWithoutPolicyOrDrawer', () => {
    const host = render('TUTOR', {
      scopeKind: 'global',
      inlineModelEditor: true,
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: ['p2|llama-3.1-8b-instant'] },
    });

    expect(host.querySelector('.inline-model-editor')).toBeTruthy();
    expect(host.querySelector('.pipeline')).toBeTruthy();
    expect(host.querySelector('generic-drawer')).toBeNull();
    expect(host.querySelector('app-llm-function-policy')).toBeNull();
    expect(host.querySelector('a.title-btn, button.title-btn')).toBeNull();
  });

  it('showsTheCourseExceptionCountOnlyWhenItIsPositive', () => {
    const host = render('TUTOR', {
      policy: {
        function: 'TUTOR',
        mode: 'ORGANIZATION',
        fallbackToOrganization: true,
        aiHoldHours: 72,
        version: 1,
        updatedAt: '2026-11-13T12:00:00Z',
        isDefault: false,
        courseExceptions: 2,
      },
    });
    expect(text(host)).toContain('2 cursos personalizados');

    fixture.componentRef.setInput('policy', {
      function: 'TUTOR',
      mode: 'ORGANIZATION',
      fallbackToOrganization: true,
      aiHoldHours: 72,
      version: 1,
      updatedAt: '2026-11-13T12:00:00Z',
      isDefault: false,
      courseExceptions: 1,
    });
    fixture.detectChanges();
    expect(text(host)).toContain('1 curso personalizado');

    fixture.componentRef.setInput('policy', {
      function: 'TUTOR',
      mode: 'ORGANIZATION',
      fallbackToOrganization: true,
      aiHoldHours: 72,
      version: 1,
      updatedAt: '2026-11-13T12:00:00Z',
      isDefault: false,
      courseExceptions: 0,
    });
    fixture.detectChanges();
    expect(text(host)).not.toContain('cursos personalizados');
  });

  it('listsCourseExceptionsAndDoesNotOfferAnAlreadyExceptedCourse', () => {
    testData.courseExceptions = [
      {
        function: 'TUTOR',
        courseId: 'course-1',
        courseName: null,
        mode: 'OFF',
        fallbackToOrganization: false,
        aiHoldHours: 72,
        pendingRemoval: false,
        version: 1,
        updatedAt: '2026-11-13T12:00:00Z',
      },
    ];
    testData.catalogEntries = [
      { id: 'course-1', name: 'Curso uno' },
      { id: 'course-2', name: 'Curso dos' },
    ];
    render('TUTOR', {
      policy: {
        function: 'TUTOR',
        mode: 'ORGANIZATION',
        fallbackToOrganization: true,
        aiHoldHours: 72,
        version: 1,
        updatedAt: '2026-11-13T12:00:00Z',
        isDefault: false,
      },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    expect(card.availableExceptionCourses()).toEqual(['course-2']);
    expect(card.courseExceptionName(testData.courseExceptions[0])).toBe('Curso uno');
    expect(text(fixture.nativeElement as HTMLElement)).toContain('Cursos personalizados');
  });

  it('requiresAReasonAndSchedulesCourseExceptionRemovalWhenTheOrganizationModeNeedsIt', () => {
    const exception: CourseFunctionPolicy = {
      function: 'TUTOR',
      courseId: 'course-1',
      courseName: 'Curso uno',
      mode: 'OFF',
      fallbackToOrganization: false,
      aiHoldHours: 72,
      pendingRemoval: false,
      version: 4,
      updatedAt: '2026-11-13T12:00:00Z',
    };
    render('TUTOR', {
      policy: {
        function: 'TUTOR',
        mode: 'TEACHER_KEY_ONLY',
        fallbackToOrganization: false,
        aiHoldHours: 72,
        version: 2,
        updatedAt: '2026-11-13T12:00:00Z',
        isDefault: false,
      },
    });
    card.startRemovingCourseException(exception);
    card.removeCourseException();
    expect(removeCoursePolicy).not.toHaveBeenCalled();

    card.removalReason.set('Restaurar la política institucional');
    card.setRemovalChoice('scheduled');
    card.removeCourseException();
    expect(removeCoursePolicy).not.toHaveBeenCalled();

    card.removalEffectiveAt.set('2026-11-20T12:00');
    card.removeCourseException();
    const removal = removeCoursePolicy.mock.calls[0];
    expect(removal?.[0]).toBe('TUTOR');
    expect(removal?.[1]).toBe('course-1');
    expect(removal?.[2]).toMatchObject({
      reason: 'Restaurar la política institucional',
      version: 4,
    });
    expect(typeof removal?.[2].effectiveAt).toBe('string');
  });

  it('showsTheCourseExceptionRemovalFailure', () => {
    testData.courseExceptions = [
      {
        function: 'TUTOR',
        courseId: 'course-1',
        courseName: 'Curso uno',
        mode: 'OFF',
        fallbackToOrganization: false,
        aiHoldHours: 72,
        pendingRemoval: false,
        version: 1,
        updatedAt: '2026-11-13T12:00:00Z',
      },
    ];
    const host = render('TUTOR', {
      policy: {
        function: 'TUTOR',
        mode: 'ORGANIZATION',
        fallbackToOrganization: true,
        aiHoldHours: 72,
        version: 1,
        updatedAt: '2026-11-13T12:00:00Z',
        isDefault: false,
      },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    removeCoursePolicy.mockReturnValue(throwError(() => new Error('conflict')));
    card.startRemovingCourseException(testData.courseExceptions[0]);
    card.removalReason.set('Motivo');
    card.removeCourseException();
    fixture.detectChanges();
    expect(card.removalFailure()).toBe(true);
    expect(text(host)).toContain('No se pudo volver a la configuración general');
  });

  it('reloadsTheExceptionsOnAStaleVersionAndRetriesWithTheVersionJustRead', () => {
    testData.courseExceptions = [
      {
        function: 'AGENT',
        courseId: 'course-1',
        courseName: 'Curso uno',
        mode: 'OFF',
        fallbackToOrganization: false,
        aiHoldHours: 72,
        pendingRemoval: false,
        version: 1,
        updatedAt: '2026-11-19T12:00:00Z',
      },
    ];
    render('AGENT', {
      policy: {
        function: 'AGENT',
        mode: 'ORGANIZATION',
        fallbackToOrganization: false,
        aiHoldHours: 72,
        version: 1,
        updatedAt: '2026-11-19T12:00:00Z',
        isDefault: false,
      },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    const stale = testData.courseExceptions[0];
    removeCoursePolicy.mockReturnValueOnce(
      throwError(() => new ApiError({ status: 409, code: 'CONFLICT' } as ProblemDetails, null)),
    );
    card.startRemovingCourseException(stale);
    card.removalReason.set('Volver a la general');
    card.removeCourseException();
    expect(card.removalFailure()).toBe(true);
    expect(card.courseExceptions.reload).toHaveBeenCalled();

    // The worker applied the change meanwhile: the reload brings version 2.
    testData.courseExceptions = [{ ...stale, version: 2 }];
    removeCoursePolicy.mockReturnValueOnce(of({ ...stale, version: 3 }));
    card.removeCourseException();
    expect(removeCoursePolicy.mock.calls.at(-1)?.[2]).toMatchObject({ version: 2 });
  });

  it('closesTheRemovalWhenTheReloadAfterAConflictNoLongerListsTheException', () => {
    const stale: CourseFunctionPolicy = {
      function: 'AGENT',
      courseId: 'course-1',
      courseName: 'Curso uno',
      mode: 'OFF',
      fallbackToOrganization: false,
      aiHoldHours: 72,
      pendingRemoval: true,
      version: 1,
      updatedAt: '2026-11-19T12:00:00Z',
    };
    testData.courseExceptions = [stale];
    render('AGENT');
    removeCoursePolicy.mockReturnValueOnce(
      throwError(() => new ApiError({ status: 409, code: 'CONFLICT' } as ProblemDetails, null)),
    );
    card.startRemovingCourseException(stale);
    card.removalReason.set('Volver a la general');
    card.removeCourseException();
    const calls = removeCoursePolicy.mock.calls.length;

    // The worker removed it meanwhile: the reload no longer lists it.
    testData.courseExceptions = [];
    card.removeCourseException();
    expect(removeCoursePolicy.mock.calls.length).toBe(calls);
    expect(card.removingCourseException()).toBeNull();
    expect(card.removalFailure()).toBe(false);
  });

  it('keepsTheConfirmedVersionWhenTheListReloadsWithoutAConflict', () => {
    const confirmed: CourseFunctionPolicy = {
      function: 'AGENT',
      courseId: 'course-1',
      courseName: 'Curso uno',
      mode: 'OFF',
      fallbackToOrganization: false,
      aiHoldHours: 72,
      pendingRemoval: false,
      version: 1,
      updatedAt: '2026-11-19T12:00:00Z',
    };
    testData.courseExceptions = [confirmed];
    render('AGENT');
    card.startRemovingCourseException(confirmed);
    card.removalReason.set('Volver a la general');
    // Another administrator changed it: the background reload shows version 2.
    testData.courseExceptions = [{ ...confirmed, version: 2 }];
    removeCoursePolicy.mockReturnValueOnce(of({ ...confirmed, version: 2 }));
    card.removeCourseException();
    expect(removeCoursePolicy.mock.calls.at(-1)?.[2]).toMatchObject({ version: 1 });
  });

  it('aCourseFunctionSaysWhoAssignedItAndWhen', () => {
    const host = render('MODERATOR', {
      scopeKind: 'course',
      saved: { principal: null, backups: [] },
      course: {
        source: 'COURSE',
        pending: false,
        currentLabel: 'Groq personal · openai/gpt-oss-120b',
        assignedLabel: 'Asignado por vos el 16/10/2026',
      },
    });

    expect(text(host)).toContain('Asignado por vos el 16/10/2026');
  });

  it('embeddingsOnlyOffersEmbeddingModelsAndWarnsAboutReindexing', () => {
    const host = render('EMBEDDING', { saved: { principal: null, backups: [] } });

    expect(card.options().map(option => option.value)).toEqual(['p4|all-MiniLM-L6-v2']);
    card.drawerOpen.set(true);
    card.pick(0, 'p4|all-MiniLM-L6-v2');
    fixture.detectChanges();

    expect(text(host)).toContain('Hay que reindexar');
    expect(card.saveLabel()).toBe('Guardar y reindexar');
  });

  it('probarEnChatSitsBesideProbar_andEmitsTheModelOfTheSlot', () => {
    const host = render('GENERATOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    const refs: string[] = [];
    card.chatRequested.subscribe(ref => refs.push(ref));

    const chat = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Probar en chat'),
    );
    expect(chat).toBeTruthy();
    chat?.click();

    expect(refs).toEqual(['p1|llama-3.3-70b-versatile']);
  });

  it('embeddingsHaveNoChatProbe', () => {
    const host = render('EMBEDDING', {
      saved: { principal: 'p4|all-MiniLM-L6-v2', backups: [] },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    expect(text(host)).not.toContain('Probar en chat');
  });

  it('aCourseFunctionHasNoChatProbe', () => {
    const host = render('MODERATOR', {
      scopeKind: 'course',
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    // The test chat talks to the platform administration route, not to a course.
    expect(text(host)).not.toContain('Probar en chat');
  });

  it('closingTheDrawerEndsTheChat', () => {
    render('GENERATOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      chat: chatState({ sending: signal(true) }),
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    let closed = 0;
    card.chatClosed.subscribe(() => (closed += 1));

    card.closeDrawer();

    expect(closed).toBe(1);
  });

  it('closingTheDrawerWhileSavingKeepsTheConversation', () => {
    render('GENERATOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      chat: chatState({ sending: signal(true) }),
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    let closed = 0;
    card.chatClosed.subscribe(() => (closed += 1));

    card.saving.set(true);
    card.closeDrawer();

    // The drawer stays open until the save settles, so its conversation must stay with it.
    expect(closed).toBe(0);
    expect(card.drawerOpen()).toBe(true);
  });

  it('closingTheChatKeepsTheDrawerOpen', () => {
    render('GENERATOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      chat: chatState({ sending: signal(false) }),
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    const closed: string[] = [];
    card.chatClosed.subscribe(fn => closed.push(fn));

    card.closeChat();

    expect(closed).toEqual(['GENERATOR']);
    expect(card.drawerOpen()).toBe(true);
  });

  it('savingEndsTheChat_withoutLeavingItsStreamRunning', () => {
    render('GENERATOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      chat: chatState({ sending: signal(true) }),
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    let closed = 0;
    card.chatClosed.subscribe(() => (closed += 1));

    card.saving.set(true);
    fixture.detectChanges();

    expect(closed).toBe(1);
  });

  it('offers discovered models that are not registered yet', () => {
    render('TUTOR');

    const instant = card.options().find(option => option.value === 'p1|llama-3.1-8b-instant');
    const registered = card.options().find(option => option.value === 'p1|llama-3.3-70b-versatile');
    expect(instant?.disabled).toBe(false);
    expect(registered?.disabled).toBe(false);
  });

  it('tutorBackups_upToTwoFromDifferentProviders', () => {
    const host = render('TUTOR', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
    });
    card.drawerOpen.set(true);
    const saved: FunctionDraft[] = [];
    card.saveRequested.subscribe(draft => saved.push(draft));

    card.addBackup();
    card.addBackup();
    card.addBackup();
    expect(card.draft().backups.length).toBe(2);
    card.removeBackup(2);

    card.pick(1, 'p1|llama-3.1-8b-instant');
    fixture.detectChanges();
    expect(card.problem()).toBe('sameProvider');
    expect(text(host)).toContain(
      'El principal y los respaldos tienen que ser de proveedores distintos.',
    );
    card.save();
    expect(saved).toEqual([]);

    card.pick(1, 'p2|claude-haiku-5-5');
    card.save();
    expect(saved).toEqual([
      { principal: 'p1|llama-3.3-70b-versatile', backups: ['p2|claude-haiku-5-5'] },
    ]);
  });

  it('codeAgentBackups_upToTwoFromDifferentProviders_withoutAnyInheritanceNote', () => {
    const host = render('CODE_AGENT', {
      saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
    });
    card.drawerOpen.set(true);
    const saved: FunctionDraft[] = [];
    card.saveRequested.subscribe(draft => saved.push(draft));

    card.addBackup();
    card.addBackup();
    card.addBackup();
    expect(card.draft().backups.length).toBe(2);
    card.removeBackup(2);

    card.pick(1, 'p1|llama-3.1-8b-instant');
    fixture.detectChanges();
    expect(card.problem()).toBe('sameProvider');
    card.save();
    expect(saved).toEqual([]);

    card.pick(1, 'p2|claude-haiku-5-5');
    card.save();
    expect(saved).toEqual([
      { principal: 'p1|llama-3.3-70b-versatile', backups: ['p2|claude-haiku-5-5'] },
    ]);
    expect(card.helpTopic().titleKey).toBe('admin.llm.functions.CODE_AGENT.name');
    expect(text(host)).not.toContain('Tutor');
  });

  it('codeAgentWithoutModel_saysItIsDisabled', () => {
    const host = render('CODE_AGENT');

    expect(text(host)).toContain('Sin modelo asignado: el agente de código está deshabilitado');
  });

  for (const key of ['TUTOR', 'CODE_AGENT'] as const) {
    it(`${key}Chain_reordersByDragOrArrowKeys_andTheTopOneBecomesThePrincipal`, () => {
      const host = render(key, {
        saved: { principal: 'a', backups: ['b', 'c'] },
      });
      card.drawerOpen.set(true);
      fixture.detectChanges();

      const handles = (): HTMLButtonElement[] =>
        Array.from(document.querySelectorAll<HTMLButtonElement>('.drag-handle'));
      expect(handles().length).toBe(3);
      expect(handles()[0].getAttribute('aria-label')).toContain('Mover Principal');

      // The titles stay put: they are not inside the boxes that travel when dragged.
      const boxes = Array.from(document.querySelectorAll('.tier-card'));
      expect(boxes.length).toBe(3);
      expect(boxes.every(box => box.querySelector('.tier-label') === null)).toBe(true);
      expect(document.querySelectorAll('.tier-title .tier-label').length).toBe(3);

      // "Quitar" sits with the other actions of the box, and only the backups have it.
      expect(boxes[0].querySelector('.slot-actions .tier-remove-btn')).toBeNull();
      expect(boxes[1].querySelector('.slot-actions .tier-remove-btn')).not.toBeNull();
      expect(boxes[2].querySelector('.slot-actions .tier-remove-btn')).not.toBeNull();

      // Dropping the second backup on top makes it the principal; the rest keep their order.
      card.dropSlot({ previousIndex: 2, currentIndex: 0 } as never);
      expect(card.draft()).toEqual({ principal: 'c', backups: ['a', 'b'] });
      expect(card.dirty()).toBe(true);

      // Arrow down on the principal swaps it with the first backup; the ends do not move.
      handles()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
      expect(card.draft()).toEqual({ principal: 'a', backups: ['c', 'b'] });
      handles()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp' }));
      expect(card.draft()).toEqual({ principal: 'a', backups: ['c', 'b'] });

      // Two quick arrows, before any render, keep moving the same model: the focus follows it.
      handles()[0].focus();
      for (let press = 0; press < 2; press++) {
        document.activeElement?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
      }
      expect(card.draft()).toEqual({ principal: 'c', backups: ['b', 'a'] });
      expect(document.activeElement).toBe(handles()[2]);
      expect(host).toBeTruthy();
    });
  }

  it('tutorChain_withASingleModelHasNothingToReorder', () => {
    render('TUTOR', { saved: { principal: 'a', backups: [] } });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    expect(card.canReorder()).toBe(false);
    expect(document.querySelectorAll('.drag-handle').length).toBe(0);
  });

  it('discardGoesBackToWhatIsSaved', () => {
    render('MODERATOR', { saved: { principal: 'p1|meta-llama/llama-guard-4-12b', backups: [] } });
    card.pick(0, 'p2|claude-haiku-5-5');
    expect(card.dirty()).toBe(true);
    expect(card.status().text).toBe('Sin guardar');

    card.discard();

    expect(card.dirty()).toBe(false);
  });

  it('closingTheDrawerWithUnsavedChanges_asksFirstAndKeepsThemOnGoingBack', () => {
    render('MODERATOR', { saved: { principal: 'p1|meta-llama/llama-guard-4-12b', backups: [] } });
    card.drawerOpen.set(true);
    card.pick(0, 'p2|claude-haiku-5-5');
    fixture.detectChanges();

    // The kit drawer closes itself on X, Esc and the backdrop, then says so.
    card.drawerOpen.set(false);
    card.requestClose();
    fixture.detectChanges();

    expect(card.drawerOpen()).toBe(true);
    expect(card.confirmingDiscard()).toBe(true);
    expect(card.dirty()).toBe(true);

    card.keepEditing();
    expect(card.confirmingDiscard()).toBe(false);
    expect(card.dirty()).toBe(true);

    card.requestClose();
    card.confirmDiscard();
    expect(card.dirty()).toBe(false);
    expect(card.drawerOpen()).toBe(false);
  });

  it('closingTheDrawerWithoutChanges_closesAtOnce', () => {
    render('MODERATOR', { saved: { principal: 'p1|meta-llama/llama-guard-4-12b', backups: [] } });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    card.requestClose();

    expect(card.confirmingDiscard()).toBe(false);
    expect(card.drawerOpen()).toBe(false);
  });

  it('aNewSavedObjectWithTheSameModelsKeepsTheModelBeingPicked', () => {
    render('MODERATOR', { saved: { principal: 'p1|meta-llama/llama-guard-4-12b', backups: [] } });
    card.pick(0, 'p2|claude-haiku-5-5');

    fixture.componentRef.setInput('saved', {
      principal: 'p1|meta-llama/llama-guard-4-12b',
      backups: [],
    });
    fixture.detectChanges();

    expect(card.draft().principal).toBe('p2|claude-haiku-5-5');
    expect(card.dirty()).toBe(true);
  });

  it('platformEvaluatorShowsTheModelInUseAndItsCandidate', () => {
    const host = render('EVALUATOR', {
      evaluator: {
        activeLabel: 'claude-sonnet-5-5 · Anthropic',
        candidateId: 'd9',
        candidateLabel: 'gpt-4.1 · OpenAI',
      },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    const dropped: string[] = [];
    card.dropCandidate.subscribe(id => dropped.push(id));

    expect(text(host)).toContain('En uso');
    expect(text(host)).toContain('claude-sonnet-5-5 · Anthropic');
    expect(text(host)).toContain('Candidato: gpt-4.1 · OpenAI');
    expect(card.showSelectors()).toBe(false);
    expect(card.status().text).toBe('Candidato pendiente');

    const drop = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Descartar candidato'),
    );
    drop?.click();
    expect(dropped).toEqual(['d9']);
  });

  it('aReadOnlyViewerCannotDropTheCandidateOrSave', () => {
    const host = render('EVALUATOR', {
      evaluator: {
        activeLabel: 'claude-sonnet-5-5 · Anthropic',
        candidateId: 'd9',
        candidateLabel: 'gpt-4.1 · OpenAI',
      },
      editable: false,
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    const labels = Array.from(host.querySelectorAll('button')).map(button => button.textContent);

    expect(text(host)).toContain('Candidato: gpt-4.1 · OpenAI');
    expect(labels.some(label => label?.includes('Descartar candidato'))).toBe(false);
    expect(labels.some(label => label?.includes(card.saveLabel()))).toBe(false);
  });

  it('platformEvaluatorWithoutActiveModelShowsNone', () => {
    const host = render('EVALUATOR', {
      evaluator: { activeLabel: '', candidateId: null, candidateLabel: null },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    // Nothing in use: the select says so instead of offering a bare placeholder.
    expect(text(host)).toContain('Sin modelo asignado: elegí uno');
    expect(text(host)).not.toContain('Elegí un modelo…');
  });

  it('platformEvaluatorSelectShowsTheModelInUse', () => {
    const host = render('EVALUATOR', {
      evaluator: {
        activeLabel: 'claude-haiku-5-5 · Anthropic',
        activeRef: 'p2|claude-haiku-5-5',
        candidateId: null,
        candidateLabel: null,
      },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    expect(card.selectValue()).toBe('p2|claude-haiku-5-5');
    expect(card.dirty()).toBe(false);
    // Picking the model in use again is not a candidate.
    card.pick(0, 'p2|claude-haiku-5-5');
    expect(card.draft().principal).toBeNull();
    card.pick(0, 'p1|meta-llama/llama-guard-4-12b');
    expect(card.dirty()).toBe(true);
    expect(host.querySelector('.model-block h3.block-title')).toBeNull();
  });

  it('anAgentWithoutAModelOffersAnEmptySelector', () => {
    render('AGENT');
    expect(card.selectPlaceholder()).toBe('Sin modelo asignado: elegí uno…');
  });

  it('platformEvaluatorWithoutCandidateSavesAsCandidate', () => {
    render('EVALUATOR', {
      evaluator: { activeLabel: 'x', candidateId: null, candidateLabel: null },
    });
    card.pick(0, 'p2|claude-haiku-5-5');
    expect(card.saveLabel()).toBe('Guardar');
  });

  it('showsHowManyCoursesOverrideIt', () => {
    const host = render('TUTOR', { overrides: 2 });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    expect(text(host)).toContain('Cursos que la personalizan: 2');
  });

  it('courseVariant_inheritsUntilPersonalized', () => {
    const host = render('MODERATOR', {
      scopeKind: 'course',
      course: { source: 'GLOBAL', pending: false, currentLabel: 'Groq · llama-guard' },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    expect(text(host)).toContain('Usa la configuración de la organización');
    expect(text(host)).toContain('Groq · llama-guard');
    expect(card.showSelectors()).toBe(false);

    card.personalize();
    fixture.detectChanges();
    expect(card.showSelectors()).toBe(true);
    expect(card.label(CHOICES[0])).toBe('Organización · llama-3.3-70b-versatile');
    expect(card.label({ ...CHOICES[0], origin: 'course' })).toBe(
      'Este curso · Groq · llama-3.3-70b-versatile',
    );
  });

  it('courseVariant_canGoBackToTheGlobalAndShowsAPendingEvaluator', () => {
    const host = render('EVALUATOR', {
      scopeKind: 'course',
      saved: { principal: 'p2|claude-haiku-5-5', backups: [] },
      course: { source: 'COURSE', pending: true, currentLabel: 'Anthropic · claude-haiku-5-5' },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    let resets = 0;
    card.resetRequested.subscribe(() => resets++);

    expect(text(host)).toContain('Personalizado');
    expect(text(host)).toContain('Anthropic · claude-haiku-5-5');
    expect(text(host)).toContain('Pendiente de calibración del curso');
    const reset = Array.from(host.querySelectorAll('generic-button')).find(button =>
      button.textContent?.includes('Volver a la configuración de la organización'),
    );
    (reset as HTMLElement)?.click();
    expect(resets).toBe(1);
  });

  it('platformAgentWithoutAModelSaysItIsOff', () => {
    const host = render('AGENT');
    expect(text(host)).toContain('Sin modelo asignado: el asistente del cuaderno está apagado');
    expect(text(host)).not.toContain('Usa el modelo del Tutor');
  });

  it('platformAgentWithoutAModelShowsTheOffStateInTheDrawer', () => {
    const host = render('AGENT');
    card.drawerOpen.set(true);
    fixture.detectChanges();
    expect(text(host)).toContain('Sin modelo asignado');
  });

  it('platformAgentWithoutAModelHasNoRemovalAction', () => {
    const host = render('AGENT');
    card.drawerOpen.set(true);
    fixture.detectChanges();
    expect(text(host)).not.toContain('Quitar modelo');
  });

  it('platformAgentWithAModelCanRemoveIt', () => {
    const host = render('AGENT', {
      saved: { principal: 'p2|claude-haiku-5-5', backups: [] },
      canRemoveAgentModel: true,
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    let resets = 0;
    card.resetRequested.subscribe(() => resets++);

    const back = Array.from(host.querySelectorAll('generic-button')).find(button =>
      button.textContent?.includes('Quitar modelo'),
    );
    (back as HTMLElement)?.click();

    expect(resets).toBe(1);
    expect(text(host)).not.toContain('Volver a la configuración de la organización');
  });

  it('theOpenAnswerGraderIsAChatFunctionWithItsOwnNameAndHelp', () => {
    const host = render('OPEN_ANSWER_GRADER', {
      saved: { principal: 'p2|claude-haiku-5-5', backups: [] },
    });

    expect(text(host)).toContain('Evaluador Teórico');
    expect(text(host)).toContain('claude-haiku-5-5');
    expect(card.helpTopic().id).toBe('openAnswerGrader');
  });

  it('showsTheTestOfEachSlot', () => {
    const host = render('MODERATOR', {
      saved: { principal: 'p1|meta-llama/llama-guard-4-12b', backups: [] },
      tests: { 'p1|meta-llama/llama-guard-4-12b': { status: 'ok', latencyMs: 210 } },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();
    expect(text(host)).toContain('OK · 210 ms');
  });

  it('aSingleModelFunctionIsOneLabelledSelect_withItsProbarOnTheSameRow', () => {
    const probar = (host: HTMLElement): number =>
      Array.from(host.querySelectorAll('generic-button.tier-test-btn')).filter(button =>
        button.textContent?.includes('Probar'),
      ).length;
    const host = render('MODERATOR', {
      saved: { principal: 'p1|meta-llama/llama-guard-4-12b', backups: [] },
    });
    card.drawerOpen.set(true);
    fixture.detectChanges();

    // One "Modelo" label with the select under it, no framed box and no repeated heading.
    expect(document.querySelectorAll('.tier-card').length).toBe(0);
    expect(document.querySelector('.block-title')).toBeNull();
    expect(document.querySelector('.model-field generic-select label')?.textContent).toContain(
      'Modelo',
    );
    expect(document.querySelector('.active-card')).toBeNull();
    expect(probar(host)).toBe(1);

    // Picking another model keeps one set of tests, now for the one being picked.
    card.pick(0, 'p2|claude-haiku-5-5');
    fixture.detectChanges();

    expect(probar(host)).toBe(1);
  });

  describe('recommended models', () => {
    const RECOMMENDED = choicesOf(
      [GROQ_CARD, ANTHROPIC_CARD, ONNX_CARD],
      {
        p1: [
          { modelId: 'qwen/qwen3.8-27b', kind: 'chat', recommendedFor: ['evaluator'] },
          { modelId: 'openai/gpt-oss-120b', kind: 'chat', recommendedFor: ['tutor', 'generator'] },
        ],
      },
      'platform',
    );
    const option = (value: string): GenericSelectOption | undefined =>
      card.options().find(o => o.value === value);

    it('theTutorMarksAndListsFirstOnlyItsOwnRecommendedModel', () => {
      render('TUTOR', { choices: RECOMMENDED });

      expect(card.options()[0].value).toBe('p1|openai/gpt-oss-120b');
      expect(option('p1|openai/gpt-oss-120b')?.badge).toEqual({
        label: '☆ Recomendado',
        tone: 'primary',
        ariaLabel: 'Recomendado',
      });
      expect(option('p1|qwen/qwen3.8-27b')?.badge).toBeUndefined();
      expect(option('p1|openai/gpt-oss-120b')?.label).toBe('Groq · openai/gpt-oss-120b');
    });

    it('theEvaluatorMarksTheOtherOne', () => {
      render('EVALUATOR', { choices: RECOMMENDED });

      expect(card.options()[0].value).toBe('p1|qwen/qwen3.8-27b');
      expect(option('p1|qwen/qwen3.8-27b')?.badge?.ariaLabel).toBe('Recomendado');
      expect(option('p1|openai/gpt-oss-120b')?.badge).toBeUndefined();
    });

    it('embeddingsAndChoicesWithoutTheFieldMarkNothing', () => {
      render('EMBEDDING', { choices: RECOMMENDED });
      expect(card.options().some(o => o.badge)).toBe(false);

      TestBed.resetTestingModule();
      render('TUTOR');
      expect(card.options().some(o => o.badge)).toBe(false);
    });

    it('thePickedRowOfASelectorLosesItsBadge_soTheCheckKeepsTheListAligned', () => {
      render('TUTOR', {
        choices: RECOMMENDED,
        saved: { principal: 'p1|openai/gpt-oss-120b', backups: [] },
      });

      const picked = card.slots()[0].options.find(o => o.value === 'p1|openai/gpt-oss-120b');

      expect(picked?.badge).toBeUndefined();
      expect(option('p1|openai/gpt-oss-120b')?.badge).toBeDefined();
    });

    it('aDiscoveredRecommendedModelStaysAvailable', () => {
      render('TUTOR', { choices: RECOMMENDED });

      const blocked = option('p1|openai/gpt-oss-120b');
      expect(blocked?.disabled).toBe(false);
      expect(blocked?.badge?.ariaLabel).toBe('Recomendado');
    });
  });

  describe('readOnly: a teacher looking at the course AI', () => {
    const COURSE = {
      source: 'GLOBAL',
      pending: false,
      currentModel: 'gpt-oss-120b',
      currentProvider: 'Groq A',
      currentLabel: 'Groq A · gpt-oss-120b',
      currentRef: 'p1|gpt-oss-120b',
      assignedLabel: '',
    };

    function renderReadOnly(key: FunctionSpec['key'], course = COURSE): HTMLElement {
      const host = render(key, { scopeKind: 'course', course, readOnly: true });
      card.drawerOpen.set(true);
      fixture.detectChanges();
      return host;
    }

    it('showsTheModelInUseAndOnlyTheNote_withoutSelectorsTestOrSave', () => {
      const host = renderReadOnly('EVALUATOR');

      expect(text(host)).toContain('Groq A · gpt-oss-120b');
      expect(text(host)).toContain('Este modelo lo define la administración');
      expect(card.showSelectors()).toBe(false);
      expect(host.querySelector('generic-select')).toBeNull();
      expect(text(host)).not.toContain('Probar');
      expect(text(host)).not.toContain('Personalizar para este curso');
      expect(text(host)).not.toContain('Guardar');
    });

    it('theCardSaysOnlyWhoSetsTheModel_withoutTheGlobalSentenceAndItsDanglingDot', () => {
      const host = render('TUTOR', {
        scopeKind: 'course',
        readOnly: true,
        course: { ...COURSE, assignedLabel: 'Definido por la administración' },
      });

      expect(text(host)).toContain('Definido por la administración');
      expect(text(host)).not.toContain('Usa la configuración de la organización');
    });

    it('aCardWithTheKeyControlsOffersThemInItsDrawer_andSaysTheKeyCanBeUsed', () => {
      const host = render('TUTOR', { scopeKind: 'course', readOnly: true, course: COURSE });
      const hostFixture = TestBed.createComponent(ExtraHostComponent);
      hostFixture.detectChanges();
      fixture.componentRef.setInput('drawerExtra', hostFixture.componentInstance.extra());
      fixture.detectChanges();

      // The card is the button: its foot says who answers, not a second "Usar mi key" link.
      expect(text(host)).toContain('Organización');
      expect(text(host)).not.toContain('Usar mi key');
      expect(text(host)).not.toContain('Controles de tu key');
      card.drawerOpen.set(true);
      fixture.detectChanges();

      expect(text(host)).toContain('Controles de tu key');
      expect(text(host)).not.toContain('podés usar tu propia key en este curso');
      expect(text(host)).not.toContain('Por ahora no se puede cambiar desde el curso');
    });

    it('theFootSaysWhoseKeyAnswers', () => {
      const host = render('TUTOR', {
        scopeKind: 'course',
        readOnly: true,
        course: { ...COURSE, keyOwner: 'mine', assignedLabel: 'Con tu key personal' },
      });
      const hostFixture = TestBed.createComponent(ExtraHostComponent);
      hostFixture.detectChanges();
      fixture.componentRef.setInput('drawerExtra', hostFixture.componentInstance.extra());
      fixture.detectChanges();

      expect(text(host)).toContain('Tu key');
      expect(text(host)).not.toContain('Con tu key personal');

      fixture.componentRef.setInput('course', { ...COURSE, keyOwner: 'other' });
      fixture.detectChanges();
      expect(text(host)).toContain('Key de otro docente');
    });

    it('aCardWithoutTheKeyControlsHasNoKeyLink', () => {
      const host = render('EVALUATOR', { scopeKind: 'course', readOnly: true, course: COURSE });

      expect(text(host)).not.toContain('Usar mi key');
      expect(text(host)).not.toContain('›');
    });

    it('theTutorShowsItsModelToo_notThePipelineOfSelectors', () => {
      const host = renderReadOnly('TUTOR');

      expect(text(host)).toContain('Groq A · gpt-oss-120b');
      expect(host.querySelector('generic-select')).toBeNull();
      expect(text(host)).not.toContain('Añadir respaldo');
    });

    it('aCoursePickedFunctionHasNoWayBackToTheGlobalOne', () => {
      const host = renderReadOnly('MODERATOR', { ...COURSE, source: 'COURSE' });

      expect(text(host)).not.toContain('Volver a la configuración de la organización');
    });

    it('aPendingCalibrationIsExplainedWithoutOfferingTheCalibrationPage', () => {
      const host = renderReadOnly('EVALUATOR', { ...COURSE, pending: true });

      expect(text(host)).toContain('Pendiente de calibración del curso');
      expect(text(host)).not.toContain('Ir a Calibración');
    });
  });

  describe('mode policy', () => {
    const POLICY = {
      function: 'TUTOR',
      mode: 'ORGANIZATION',
      fallbackToOrganization: true,
      aiHoldHours: 72,
      version: 1,
      updatedAt: '2026-11-01T12:00:00Z',
      isDefault: false,
    } as const;
    const IMPACT = {
      function: 'MODERATOR',
      mode: 'OFF',
      coursesAffected: 12,
      coursesWithoutTutor: 7,
      dependentFunctions: [{ function: 'TUTOR', courses: 7 }],
      teacherKeysAffected: 3,
    };
    let savePolicy: ReturnType<typeof vi.fn>;

    function renderPolicy(
      extra: Record<string, unknown>,
      allowed = true,
      key: FunctionSpec['key'] = 'TUTOR',
    ): HTMLElement {
      savePolicy = vi.fn(() => of({ ...POLICY, function: key }));
      TestBed.configureTestingModule({
        imports: [LlmFunctionCardComponent],
        providers: [
          provideSpanishI18n(),
          {
            provide: FunctionModelsService,
            useValue: {
              savePolicy,
              policyImpact: vi.fn(() => of(IMPACT)),
              coursePoliciesResource: vi.fn(() => ({
                value: (): CourseFunctionPolicy[] => [],
                hasValue: (): boolean => true,
                error: (): undefined => undefined,
                isLoading: (): boolean => false,
                reload: vi.fn(),
              })),
              policyHistoryResource: vi.fn(() => ({
                value: (): never[] => [],
                error: (): undefined => undefined,
                isLoading: (): boolean => false,
                reload: vi.fn(),
              })),
            },
          },
          {
            provide: AdminCourseCatalogService,
            useValue: { entries: (): never[] => [], ensureLoaded: vi.fn() },
          },
          { provide: PermissionsService, useValue: { can: (): boolean => allowed } },
        ],
      });
      fixture = TestBed.createComponent(LlmFunctionCardComponent);
      card = fixture.componentInstance;
      fixture.componentRef.setInput('spec', spec(key));
      fixture.componentRef.setInput('choices', CHOICES);
      for (const [name, value] of Object.entries(extra)) {
        fixture.componentRef.setInput(name, value);
      }
      card.openDrawer();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    const body = (): string => document.body.textContent?.replace(/\s+/g, ' ') ?? '';
    const dialogButton = (label: string): HTMLButtonElement | undefined =>
      Array.from(document.body.querySelectorAll<HTMLButtonElement>('button')).find(b =>
        b.textContent?.includes(label),
      );
    const policySection = (): LlmFunctionPolicyComponent =>
      fixture.debugElement.query(By.directive(LlmFunctionPolicyComponent))
        .componentInstance as LlmFunctionPolicyComponent;

    it('showsThePolicySectionInTheDrawerWhenThePanelHandsOverThePolicy', () => {
      renderPolicy({ policy: POLICY });

      expect(body()).toContain('Credencial de API');
      expect(document.querySelector('app-llm-function-policy')).not.toBeNull();
    });

    it('hasNoPolicySectionWithoutAPolicy', () => {
      renderPolicy({});

      expect(document.querySelector('app-llm-function-policy')).toBeNull();
    });

    it('hasNoPolicySectionInACourse', () => {
      renderPolicy({ policy: POLICY, scopeKind: 'course' });

      expect(document.querySelector('app-llm-function-policy')).toBeNull();
    });

    it('hidesThePolicyWithoutManageAiModels', () => {
      renderPolicy({ policy: POLICY }, false);

      expect(body()).not.toContain('Credencial de API');
    });

    it('savingOpensTheImpactDialogAndSavesWithTheAcknowledgement', () => {
      renderPolicy({ policy: { ...POLICY, function: 'MODERATOR' } }, true, 'MODERATOR');
      const section = policySection();
      section.onMode('OFF');
      section.reason.set('Sin presupuesto');

      section.save();
      TestBed.inject(ApplicationRef).tick();

      expect(savePolicy).not.toHaveBeenCalled();
      expect(dialogButton('Guardar el cambio')).toBeDefined();
      Array.from(document.body.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'))
        .at(-1)!
        .click();
      TestBed.inject(ApplicationRef).tick();
      dialogButton('Guardar el cambio')!.click();

      expect(savePolicy).toHaveBeenCalledTimes(1);
      const [fn, change] = savePolicy.mock.calls[0] as [
        string,
        { acknowledgeDependents?: boolean },
      ];
      expect(fn).toBe('MODERATOR');
      expect(change.acknowledgeDependents).toBe(true);
      expect(dialogButton('Guardar el cambio')).toBeUndefined();
    });

    it('cancellingTheImpactDialogSavesNothing', () => {
      renderPolicy({ policy: POLICY });
      const section = policySection();
      section.onMode('OFF');
      section.reason.set('Motivo');

      section.save();
      TestBed.inject(ApplicationRef).tick();
      dialogButton('Volver')!.click();

      expect(savePolicy).not.toHaveBeenCalled();
      expect(section.saving()).toBe(false);
    });

    it('confirmChangeOpensTheDialogForTheFunctionAndMode', () => {
      renderPolicy({ policy: POLICY });
      const results: unknown[] = [];

      card.confirmChange('TUTOR', 'OFF').subscribe(value => results.push(value));
      TestBed.inject(ApplicationRef).tick();
      dialogButton('Guardar el cambio')!.click();

      expect(results).toEqual([{ confirmed: true, acknowledgeDependents: false }]);
    });

    it('theDrawerReadsModelThenWhoPaysWithNoStatusLine', () => {
      renderPolicy({ policy: POLICY });
      const model = document.querySelector('.model-block');
      const policy = document.querySelector('app-llm-function-policy');

      expect(document.querySelector('.policy-status-line')).toBeNull();
      expect(document.body.textContent).not.toContain('respaldo sí');
      expect(
        model && policy && model.compareDocumentPosition(policy) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('theAgentOffersHistoryAndCourseExceptionsLikeTheTutor', () => {
      renderPolicy({ policy: { ...POLICY, function: 'AGENT' } }, true, 'AGENT');
      expect(document.querySelector('.history-btn')).toBeTruthy();
      expect(document.querySelector('.course-exceptions')).toBeTruthy();
      const api = TestBed.inject(FunctionModelsService);
      const call = vi.mocked(api.coursePoliciesResource).mock.calls[0];
      expect(call[0]()).toBe('AGENT');
    });

    it('theHistoryButtonSitsOnTheDrawerTitle', () => {
      renderPolicy({ policy: POLICY });
      const button = document.querySelector('.history-btn');

      expect(button?.textContent?.trim()).toBe('Ver historial');
      expect(document.querySelector('.drawer-tools')?.contains(button ?? null)).toBe(true);
    });

    it('theSaveIsOffWithoutChangesAndOnWithOne', () => {
      renderPolicy({ policy: POLICY });
      const saveButton = (): HTMLButtonElement | undefined =>
        Array.from(document.body.querySelectorAll<HTMLButtonElement>('button')).find(
          b => b.textContent?.trim() === 'Guardar',
        );

      expect(saveButton()?.disabled).toBe(true);

      policySection().onMode('OFF');
      fixture.detectChanges();

      expect(saveButton()?.disabled).toBe(false);
    });

    it('theDrawerSavesThePolicyAndClosesWhenOnlyThePolicyChanged', () => {
      renderPolicy({ policy: POLICY });
      const section = policySection();
      section.onMode('OFF');
      section.reason.set('Sin presupuesto');

      card.save();
      TestBed.inject(ApplicationRef).tick();
      dialogButton('Guardar el cambio')!.click();

      expect(savePolicy).toHaveBeenCalledTimes(1);
      expect(card.drawerOpen()).toBe(false);
    });

    it('theModelWaitsForThePolicyWhenBothChanged', () => {
      renderPolicy({ policy: POLICY });
      const order: string[] = [];
      savePolicy.mockImplementation(() => {
        order.push('policy');
        return of({ ...POLICY });
      });
      card.saveRequested.subscribe(() => order.push('model'));
      card.pick(0, CHOICES[0].ref);
      const section = policySection();
      section.onMode('OFF');
      section.reason.set('Motivo');

      card.save();
      TestBed.inject(ApplicationRef).tick();
      expect(order).toEqual([]);

      dialogButton('Guardar el cambio')!.click();

      expect(order).toEqual(['policy', 'model']);
    });

    it('aCardSaysItsModeInWordsWithTheCapAndNoFallback', () => {
      const host = renderPolicy({
        saved: { principal: CHOICES[0].ref, backups: [] },
        policy: {
          ...POLICY,
          mode: 'TEACHER_KEY_ONLY',
          fallbackToOrganization: false,
          fallbackCapUsd: 50,
          fallbackCapPeriod: 'WEEK',
        },
      });

      expect(text(host)).toContain('API key del docente · sin respaldo · límite 50 USD/semana');
    });

    it('aCardWithoutAnOrganizationModelSaysThereIsNoFallback', () => {
      const host = renderPolicy({
        policy: { ...POLICY, mode: 'TEACHER_KEY_ONLY', fallbackToOrganization: true },
      });

      expect(host.querySelector('.policy-line')?.textContent).toContain('sin respaldo');
      expect(policySection().organizationServes()).toBe(false);
    });

    it('anOffFunctionSaysOffAndDimsItsModel', () => {
      const host = renderPolicy({
        policy: { ...POLICY, mode: 'OFF', fallbackToOrganization: false },
      });

      expect(host.querySelector('.policy-line')?.textContent).toContain('Desactivada');
      expect(host.querySelector('.model-row.dimmed')).not.toBeNull();
    });

    it('aScheduledChangeAddsAChipWithItsDate', () => {
      const host = renderPolicy({
        policy: {
          ...POLICY,
          pendingMode: 'OFF',
          pendingEffectiveAt: '2026-11-18T12:00:00Z',
        },
      });

      expect(text(host)).toContain('Pasa a Desactivada el 18/11');
    });

    it('theUsualOrganizationKeyIsNotRepeatedOnTheCard', () => {
      const host = render('TUTOR');

      expect(host.querySelector('.policy-line')).toBeNull();
    });
  });

  describe('evaluator places', () => {
    const places = [
      { id: 'a', label: 'm-a · Groq', role: 'inUse', slot: 1, chatVerified: true, chosen: false },
      {
        id: 'b',
        label: 'm-b · Groq',
        role: 'candidate',
        slot: 2,
        chatVerified: false,
        chosen: false,
      },
      {
        id: 'c',
        label: 'm-c · Groq',
        role: 'candidate',
        slot: 3,
        chatVerified: false,
        chosen: false,
      },
    ];
    const evaluator = { activeLabel: 'm-a · Groq', candidateId: null, candidateLabel: null };

    it('withThreePlacesTaken_theSelectorAndSaveWaitWithTheReason', () => {
      const host = render('EVALUATOR', { evaluator, places, placesFull: true });
      card.drawerOpen.set(true);
      card.pick(0, 'p2|claude-haiku-5-5');
      fixture.detectChanges();

      expect(card.proposalBlocked()).toBe(true);
      expect(text(host)).toContain('Candidatos (3 de 3)');
      expect(text(host)).toContain('Los 3 lugares están ocupados: descartá un candidato');
      const save = Array.from(host.querySelectorAll('generic-button')).find(
        button => button.textContent?.trim() === 'Guardar',
      );
      expect(save?.querySelector('button')?.disabled).toBe(true);
    });

    it('withAFreePlace_savingIsNotBlocked', () => {
      const host = render('EVALUATOR', {
        evaluator,
        places: places.slice(0, 2),
        placesFull: false,
      });
      card.drawerOpen.set(true);
      fixture.detectChanges();

      expect(card.proposalBlocked()).toBe(false);
      expect(text(host)).not.toContain('Los 3 lugares están ocupados');
    });

    it('whenAnotherAdministratorTakesTheLastPlace_theDrawerSaysSo', () => {
      const host = render('EVALUATOR', { evaluator, places, placesFull: true, slotRace: true });
      card.drawerOpen.set(true);
      fixture.detectChanges();

      expect(text(host)).toContain('Otro administrador ocupó el último lugar');
      expect(host.querySelector('generic-callout[role="alert"]')).not.toBeNull();
    });

    it('theTeacherSeesThePlacesReadOnly_withoutDiscardOrSelector', () => {
      const host = render('EVALUATOR', {
        scopeKind: 'course',
        readOnly: true,
        course: { source: 'GLOBAL', pending: false, currentLabel: 'Groq · m-a' },
        places,
      });
      card.drawerOpen.set(true);
      fixture.detectChanges();

      expect(text(host)).toContain('Candidatos (3 de 3)');
      expect(text(host)).toContain('Los cambia el administrador de la plataforma');
      expect(text(host)).not.toContain('Descartar');
      expect(card.proposalBlocked()).toBe(false);
    });
  });

  describe('models of the keys', () => {
    it('givenTheModelEditor_whenItRenders_thenThereIsNoStepToAskAKeyForItsModels', () => {
      const host = render('TUTOR', { scopeKind: 'global', inlineModelEditor: true });

      expect(text(host)).not.toContain('Buscar más modelos en una credencial');
    });
  });

  describe('modelSummary', () => {
    const NON_QUIET_POLICY = {
      function: 'TUTOR' as const,
      mode: 'TEACHER_KEY_ONLY' as const,
      fallbackToOrganization: false,
      aiHoldHours: 72,
      version: 1,
      updatedAt: '2026-11-13T12:00:00Z',
      isDefault: false,
      courseExceptions: 2,
    };

    const DRAWER_SUBTITLE =
      'El principal se usa primero; si falla o agota cuota, se prueba el siguiente.';

    it('rendersTutorSummaryWithPrincipalAndBackupsAndOpensDrawerWithModelsSubtitle', () => {
      const host = render('TUTOR', {
        modelSummary: true,
        saved: {
          principal: 'p1|llama-3.3-70b-versatile',
          backups: ['p2|claude-haiku-5-5', 'p1|llama-3.1-8b-instant'],
        },
        policy: NON_QUIET_POLICY,
        overrides: 2,
      });

      expect(host.querySelector('.summary-flat')).not.toBeNull();
      expect(host.querySelector('generic-card')).toBeNull();
      expect(host.querySelector('a.title-btn, button.title-btn')).toBeNull();
      expect(host.querySelector('generic-popover')).toBeNull();
      expect(host.querySelector('generic-badge')).toBeNull();
      expect(host.querySelector('h3')?.textContent?.trim()).toBe('Modelo');
      expect(host.querySelector('.summary-principal')?.textContent?.trim()).toBe(
        'Groq · llama-3.3-70b-versatile',
      );

      const backupLines = Array.from(host.querySelectorAll('.summary-backup-line'));
      expect(backupLines.map(line => line.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        '↳ Anthropic · claude-haiku-5-5',
        '↳ Groq · llama-3.1-8b-instant',
      ]);
      for (const line of backupLines) {
        const arrow = line.querySelector('span[aria-hidden="true"]');
        expect(arrow?.textContent?.trim()).toBe('↳');
      }

      expect(text(host)).not.toContain('respaldo');
      expect(host.querySelector('.policy-line')).toBeNull();
      expect(host.querySelector('.course-exception-count')).toBeNull();

      const editBtn = host.querySelector<HTMLButtonElement>('.summary-edit-btn button');
      expect(editBtn?.textContent?.trim()).toBe('Editar modelos');
      editBtn?.click();
      fixture.detectChanges();

      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;
      expect(card.drawerOpen()).toBe(true);
      expect(drawer.open()).toBe(true);
      expect(drawer.title()).toBe('Tutor');
      expect(drawer.subtitle()).toBe(DRAWER_SUBTITLE);
      expect(document.body.textContent).toContain(DRAWER_SUBTITLE);
    });

    it('saysTheBackupsAreUnassignedWhenOnlyThePrincipalIsSet', () => {
      const host = render('CODE_AGENT', {
        modelSummary: true,
        saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      });

      expect(host.querySelectorAll('.summary-backup-line').length).toBe(0);
      expect(host.querySelector('.summary-no-backups')?.textContent?.trim()).toBe(
        'Sin respaldos asignados (0 de 2)',
      );
    });

    it('rendersCodeAgentSummaryAndOpensDrawerWithModelsSubtitle', () => {
      const host = render('CODE_AGENT', {
        modelSummary: true,
        saved: {
          principal: 'p1|llama-3.3-70b-versatile',
          backups: ['p2|claude-haiku-5-5', null],
        },
      });

      expect(host.querySelector('.summary-principal')?.textContent?.trim()).toBe(
        'Groq · llama-3.3-70b-versatile',
      );
      const backupLines = Array.from(host.querySelectorAll('.summary-backup-line'));
      expect(backupLines.map(line => line.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        '↳ Anthropic · claude-haiku-5-5',
      ]);

      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();

      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;
      expect(card.drawerOpen()).toBe(true);
      expect(drawer.open()).toBe(true);
      expect(drawer.title()).toBe('Agente de código');
      expect(drawer.subtitle()).toBe(DRAWER_SUBTITLE);
    });

    it('hidesBackupsListWhenTutorSummaryHasNoBackups', () => {
      const host = render('TUTOR', {
        modelSummary: true,
        saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      });

      expect(host.querySelector('.summary-edit-btn')).not.toBeNull();
      expect(host.querySelector('.summary-backups')).toBeNull();
    });

    it('rendersNothingNewForSingleModelFunctionWhenModelSummaryIsTrue', () => {
      const host = render('AGENT', {
        modelSummary: true,
        saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
        policy: { ...NON_QUIET_POLICY, function: 'AGENT' },
      });

      expect(host.querySelector('.summary-flat')).toBeNull();
      expect(host.querySelector('.summary-edit-btn')).toBeNull();
      expect(host.querySelector('.summary-backups')).toBeNull();
      expect(host.querySelector('button.title-btn')).not.toBeNull();
      expect(host.querySelector('.policy-line')).not.toBeNull();

      host.querySelector<HTMLButtonElement>('button.title-btn')?.click();
      fixture.detectChanges();

      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;
      expect(drawer.open()).toBe(true);
      expect(drawer.subtitle()).toBe(card.description());
    });

    it('matchesExistingDomWhenModelSummaryIsFalse', () => {
      const host = render('TUTOR', {
        modelSummary: false,
        saved: {
          principal: 'p1|llama-3.3-70b-versatile',
          backups: ['p2|claude-haiku-5-5'],
        },
        policy: NON_QUIET_POLICY,
      });

      expect(host.querySelector('.summary-flat')).toBeNull();
      expect(host.querySelector('.summary-edit-btn')).toBeNull();
      expect(host.querySelector('.summary-backups')).toBeNull();
      expect(host.querySelector('button.title-btn')).not.toBeNull();
      expect(
        host.querySelector('.meta-row .meta-backup')?.textContent?.replace(/\s+/g, ' ').trim(),
      ).toBe('↳ 1 respaldo');
      expect(host.querySelector('.policy-line')).not.toBeNull();
      expect(host.querySelector('.course-exception-count')).not.toBeNull();

      card.openDrawer();
      fixture.detectChanges();
      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;
      expect(drawer.subtitle()).toBe(card.description());
    });

    it('leavesEvaluatorUnaffectedWhenModelSummaryIsTrue', () => {
      const places = [
        {
          id: 'a',
          label: 'Groq · m-a',
          role: 'inUse' as const,
          slot: 1,
          chatVerified: true,
          chosen: false,
        },
      ];
      const host = render('EVALUATOR', {
        modelSummary: true,
        evaluator: {
          activeLabel: 'Groq · llama-3.3-70b-versatile',
          activeModel: 'llama-3.3-70b-versatile',
          activeProvider: 'Groq',
          candidateId: 'c1',
          candidateLabel: 'Anthropic · claude-haiku-5-5',
        },
        places,
      });

      expect(host.querySelector('.summary-flat')).toBeNull();
      expect(host.querySelector('.summary-edit-btn')).toBeNull();
      expect(host.querySelector('.summary-backups')).toBeNull();
      expect(host.querySelector('.model-row .model-name')?.textContent?.trim()).toBe(
        'llama-3.3-70b-versatile',
      );
      expect(text(host)).toContain('Candidato pendiente');

      card.openDrawer();
      fixture.detectChanges();
      const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
        .componentInstance as GenericDrawer;
      expect(drawer.subtitle()).toBe(card.description());
    });

    const footerButton = (host: HTMLElement, label: string): HTMLButtonElement | undefined =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('.drawer-actions button')).find(
        button => button.textContent?.trim() === label,
      );

    const confirmDialogButton = (host: HTMLElement, label: string): HTMLButtonElement | undefined =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button')).find(
        button => button.textContent?.trim() === label,
      );

    const savedModel = {
      principal: 'p1|llama-3.3-70b-versatile',
      backups: ['p2|claude-haiku-5-5'],
    };
    const editedDraft = { principal: 'p2|claude-haiku-5-5', backups: ['p1|llama-3.1-8b-instant'] };

    const editInDrawer = (host: HTMLElement): void => {
      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();
      card.pick(1, 'p1|llama-3.1-8b-instant');
      card.pick(0, 'p2|claude-haiku-5-5');
      fixture.detectChanges();
    };

    it('aplicarSavesFromTheDrawer_showsSavingAndStaysDisabled', () => {
      const host = render('TUTOR', { modelSummary: true, saved: savedModel });
      const requested: FunctionDraft[] = [];
      card.saveRequested.subscribe(draft => {
        requested.push(draft);
        fixture.componentRef.setInput('busy', true);
      });

      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();
      expect(footerButton(host, 'Guardar')).toBeUndefined();
      expect(footerButton(host, 'Aplicar')?.disabled).toBe(true);

      // Invalid chain keeps Aplicar disabled.
      card.pick(1, 'p1|llama-3.1-8b-instant');
      fixture.detectChanges();
      expect(card.problem()).toBe('sameProvider');
      expect(footerButton(host, 'Aplicar')?.disabled).toBe(true);

      card.pick(0, 'p2|claude-haiku-5-5');
      fixture.detectChanges();
      expect(card.problem()).toBeNull();
      expect(footerButton(host, 'Aplicar')?.disabled).toBe(false);
      footerButton(host, 'Aplicar')?.click();
      fixture.detectChanges();

      expect(requested).toEqual([editedDraft]);
      expect(card.drawerOpen()).toBe(true);
      expect(footerButton(host, 'Guardando…')?.disabled).toBe(true);
    });

    it('closesTheDrawerAndShowsTheSavedModelWhenTheSavedInputMatches', () => {
      const host = render('TUTOR', { modelSummary: true, saved: savedModel });
      const results: boolean[] = [];
      card.modelSaved.subscribe(ok => results.push(ok));
      card.saveRequested.subscribe(() => fixture.componentRef.setInput('busy', true));
      editInDrawer(host);
      footerButton(host, 'Aplicar')?.click();
      fixture.detectChanges();

      fixture.componentRef.setInput('saved', editedDraft);
      fixture.detectChanges();

      expect(results).toEqual([true]);
      expect(card.drawerOpen()).toBe(false);
      expect(card.dirty()).toBe(false);
      expect(host.querySelector('.summary-principal')?.textContent?.trim()).toBe(
        'Anthropic · claude-haiku-5-5',
      );
      expect(
        Array.from(host.querySelectorAll('.summary-backup-line')).map(line =>
          line.textContent?.replace(/\s+/g, ' ').trim(),
        ),
      ).toEqual(['↳ Groq · llama-3.1-8b-instant']);
    });

    it('keepsTheDrawerOpenWhenTheSaveFails', () => {
      const host = render('TUTOR', { modelSummary: true, saved: savedModel });
      const results: boolean[] = [];
      card.modelSaved.subscribe(ok => results.push(ok));
      card.saveRequested.subscribe(() => fixture.componentRef.setInput('busy', true));
      editInDrawer(host);

      footerButton(host, 'Aplicar')?.click();
      fixture.detectChanges();
      fixture.componentRef.setInput('busy', false);
      fixture.detectChanges();

      expect(results).toEqual([false]);
      expect(card.drawerOpen()).toBe(true);
      expect(card.draft()).toEqual(editedDraft);
    });

    it('cancelWithChangesAsksToDiscard_andConfirmingRestoresTheSavedModel', () => {
      const host = render('TUTOR', { modelSummary: true, saved: savedModel });
      editInDrawer(host);

      footerButton(host, 'Cancelar')?.click();
      fixture.detectChanges();
      expect(card.confirmingDiscard()).toBe(true);
      expect(card.drawerOpen()).toBe(true);

      confirmDialogButton(host, 'Seguir editando')?.click();
      fixture.detectChanges();
      expect(card.confirmingDiscard()).toBe(false);
      expect(card.draft()).toEqual(editedDraft);

      footerButton(host, 'Cancelar')?.click();
      fixture.detectChanges();
      confirmDialogButton(host, 'Descartar')?.click();
      fixture.detectChanges();
      expect(card.drawerOpen()).toBe(false);
      expect(card.draft()).toEqual(savedModel);
      expect(card.dirty()).toBe(false);
      expect(host.querySelector('.summary-principal')?.textContent?.trim()).toBe(
        'Groq · llama-3.3-70b-versatile',
      );
    });

    it('closesAtOnceOnCancelAndEscapeWithoutChanges_andAsksOnXAndEscapeWithChanges', () => {
      const host = render('TUTOR', { modelSummary: true, saved: savedModel });

      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();
      footerButton(host, 'Cancelar')?.click();
      fixture.detectChanges();
      expect(card.confirmingDiscard()).toBe(false);
      expect(card.drawerOpen()).toBe(false);

      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(card.confirmingDiscard()).toBe(false);
      expect(card.drawerOpen()).toBe(false);

      editInDrawer(host);
      host.querySelector<HTMLButtonElement>('generic-drawer button[aria-label="Cerrar"]')?.click();
      fixture.detectChanges();
      expect(card.confirmingDiscard()).toBe(true);
      confirmDialogButton(host, 'Descartar')?.click();
      fixture.detectChanges();
      expect(card.drawerOpen()).toBe(false);
      expect(card.draft()).toEqual(savedModel);

      editInDrawer(host);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(card.confirmingDiscard()).toBe(true);
      confirmDialogButton(host, 'Descartar')?.click();
      fixture.detectChanges();
      expect(card.drawerOpen()).toBe(false);
      expect(card.draft()).toEqual(savedModel);
    });

    it('keepsOverviewDrawerSavingDirectlyWhenModelSummaryIsFalse', () => {
      const host = render('TUTOR', {
        modelSummary: false,
        saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      });
      const saved: FunctionDraft[] = [];
      card.saveRequested.subscribe(draft => saved.push(draft));

      card.openDrawer();
      card.pick(0, 'p2|claude-haiku-5-5');
      fixture.detectChanges();

      expect(footerButton(host, 'Aplicar')).toBeUndefined();
      const saveBtn = footerButton(host, 'Guardar');
      expect(saveBtn?.disabled).toBe(false);
      saveBtn?.click();

      expect(saved).toEqual([{ principal: 'p2|claude-haiku-5-5', backups: [] }]);
    });

    it('rendersFlatSummaryWithModeloHeadingButtonPrincipalAndBackupLinesAndNoCard', () => {
      const host = render('TUTOR', {
        modelSummary: true,
        saved: {
          principal: 'p1|llama-3.3-70b-versatile',
          backups: ['p2|claude-haiku-5-5'],
        },
      });

      expect(host.querySelector('generic-card')).toBeNull();
      expect(host.querySelector('.summary-head h3')?.textContent?.trim()).toBe('Modelo');
      expect(host.querySelector('.summary-edit-btn button')?.textContent?.trim()).toBe(
        'Editar modelos',
      );
      expect(host.querySelector('.summary-principal')?.textContent?.trim()).toBe(
        'Groq · llama-3.3-70b-versatile',
      );
      expect(host.querySelectorAll('.summary-backup-line').length).toBe(1);
    });

    it('rendersModelsDrawerLikeFigmaForSummary_withoutConnectorChips', () => {
      const host = render('TUTOR', {
        modelSummary: true,
        saved: {
          principal: 'p1|llama-3.3-70b-versatile',
          backups: ['p2|claude-haiku-5-5', null],
        },
      });

      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();

      const drawerText = host.querySelector('.summary-drawer')?.textContent ?? '';
      expect(drawerText).toContain('Modelo principal');
      expect(drawerText).toContain('Respaldos');
      expect(drawerText).toContain('Primer respaldo');
      expect(drawerText).toContain('Segundo respaldo');
      expect(host.querySelectorAll('.summary-drawer .backup-card').length).toBe(2);
      expect(host.querySelectorAll('.summary-drawer .backup-handle').length).toBe(2);
      expect(host.querySelectorAll('.summary-drawer .tier-remove-btn').length).toBe(2);
      expect(host.querySelector('.summary-drawer .tier-add-btn')).toBeNull();
      expect(host.querySelector('.tier-connector')).toBeNull();
      expect(host.querySelector('.connector-badge')).toBeNull();
      expect(host.querySelector('.pipeline-title')).toBeNull();
    });

    it('putsTestChatAndRemoveOnOneInlineRowForSingleModelEditor', () => {
      const host = render('AGENT', {
        scopeKind: 'global',
        inlineModelEditor: true,
        saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
      });

      const row = host.querySelector('.inline-actions');
      expect(row).not.toBeNull();
      expect(row?.querySelector('.tier-test-btn')).not.toBeNull();
      expect(host.querySelectorAll('.slot-actions').length).toBe(0);
    });

    it('keepsOverviewDrawerPipelineWithConnectorsWhenModelSummaryIsFalse', () => {
      const host = render('TUTOR', {
        modelSummary: false,
        saved: {
          principal: 'p1|llama-3.3-70b-versatile',
          backups: ['p2|claude-haiku-5-5'],
        },
      });

      card.openDrawer();
      fixture.detectChanges();

      expect(host.querySelector('.summary-drawer')).toBeNull();
      expect(host.querySelector('.pipeline-title')).not.toBeNull();
      expect(host.querySelector('.tier-connector')).not.toBeNull();
      expect(host.querySelector('.backup-card')).toBeNull();
    });

    it('hidesPolicySectionInSummaryDrawerEvenWhenPolicyIsProvided', () => {
      const host = render('TUTOR', {
        modelSummary: true,
        saved: { principal: 'p1|llama-3.3-70b-versatile', backups: [] },
        policy: NON_QUIET_POLICY,
      });

      host.querySelector<HTMLButtonElement>('.summary-edit-btn button')?.click();
      fixture.detectChanges();

      expect(card.drawerOpen()).toBe(true);
      expect(host.querySelector('app-llm-function-policy')).toBeNull();
      expect(host.querySelector('.course-exceptions')).toBeNull();
      expect(host.querySelector('.history-btn')).toBeNull();
    });
  });
});
