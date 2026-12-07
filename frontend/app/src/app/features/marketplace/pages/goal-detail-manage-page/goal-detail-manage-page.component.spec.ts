import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { it, vi } from 'vitest';

import { RegionalFormatService } from '../../../../core/format';
import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { textOf } from '../../../../testing/dom.testing';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { GoalContributors, GoalProfessorView } from '../../data-access/course-goals-manage.models';
import { GoalDetailManagePageComponent } from './goal-detail-manage-page.component';

const GOAL_DETAIL_URL = '/api/market/courses/C1/goals/10';
const CONTRIBUTORS_URL = '/api/market/courses/C1/goals/10/contributors';

describe('GoalDetailManagePageComponent', () => {
  let fixture: ComponentFixture<GoalDetailManagePageComponent>;
  let http: HttpTestingController;
  const courseClosed = signal(false);
  const readOnlyProfessor = signal(false);
  const courseName = signal<string | null>('Programación IV');
  const contextResolved = signal(true);
  const contextFailed = signal(false);
  const retryCourse = vi.fn();

  beforeEach(() => {
    courseClosed.set(false);
    readOnlyProfessor.set(false);
    courseName.set('Programación IV');
    contextResolved.set(true);
    contextFailed.set(false);
    retryCourse.mockClear();
  });

  async function renderAs(role: Role): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [GoalDetailManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideHttpClient(),
        provideHttpClientTesting(),
        courseMarketContextDouble(courseClosed, {
          name: courseName,
          readOnly: readOnlyProfessor,
          resolved: contextResolved,
          failed: contextFailed,
          retry: retryCourse,
        }),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));
    http = TestBed.inject(HttpTestingController);

    fixture = TestBed.createComponent(GoalDetailManagePageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('goalId', '10');
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const sampleGoal: GoalProfessorView = {
    goalId: 10,
    title: 'Meta grupal de escudos',
    description: 'Juntamos monedas para el parcial',
    benefitType: 'ITEM',
    rewardItem: {
      templateId: 'shield',
      customName: 'Escudo Arcano',
      itemType: 'SHIELD',
      configuration: { charges: 2 },
    },
    status: 'OPEN',
    targetAmount: 500,
    confirmedAmount: 250,
    committedAmount: 50,
    progressPercent: 50,
    contributorsCount: 3,
    contributionMode: 'FREE',
    minContribution: 10,
    maxPerStudent: 100,
    onFailure: 'REFUND',
    closesAt: '2026-11-20T12:00:00Z',
    hasContributions: true,
    remainingSeconds: 3600,
  };

  const sampleContributors: GoalContributors = {
    goalId: 10,
    contributionMode: 'FREE',
    contributors: [
      { studentId: 'S1', displayName: 'Alice', confirmedAmount: 100, status: 'HELD' },
      { studentId: 'S2', displayName: 'Bob', confirmedAmount: 150, status: 'HELD' },
    ],
    nonContributors: [{ studentId: 'S3', displayName: 'Charlie' }],
    nonContributorsAvailable: true,
  };

  it('says the goal does not exist without printing the id the URL carried', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush(null);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    expect(textOf(fixture)).toContain('Meta no encontrada');
    expect(textOf(fixture)).toContain('La meta solicitada no existe');
    expect(textOf(fixture)).not.toContain('#10');
  });

  it('says why the goal actions are missing when the course lookup failed, and retries it', async () => {
    contextFailed.set(true);
    contextResolved.set(false);
    await renderAs('PROFESSOR');
    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    expect(textOf(fixture)).toContain('No pudimos cargar el curso');
    expect(textOf(fixture)).toContain('Sin eso no sabemos si podés editar metas acá.');
    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.course-failed button'),
    ).find(button => button.textContent?.includes('Reintentar')) as HTMLButtonElement | undefined;
    retry?.click();
    expect(retryCourse).toHaveBeenCalledTimes(1);
  });

  it('renders forbidden state for a STUDENT and makes no request', async () => {
    await renderAs('STUDENT');
    expect(textOf(fixture)).toContain('No tenés permisos para gestionar esta vitrina');
    http.expectNone(() => true);
  });

  it('loads goal detail and contributors for a PROFESSOR', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    expect(textOf(fixture)).toContain('Meta grupal de escudos');
    expect(textOf(fixture)).toContain('Escudo Arcano');
    expect(textOf(fixture)).toContain('250');
    expect(textOf(fixture)).toContain('500');
    expect(textOf(fixture)).toContain('Alice');
  });

  it('heads the benefit section one level under the page title', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    const root = fixture.nativeElement as HTMLElement;
    const benefit = Array.from(root.querySelectorAll('h2, h3, h4')).find(
      heading => heading.textContent?.trim() === 'Beneficio',
    );
    expect(benefit?.tagName).toBe('H2');
  });

  it('links Editar to the goal form instead of navigating from a button', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    const root = fixture.nativeElement as HTMLElement;
    const edit = Array.from(root.querySelectorAll('.head-tools a')).find(
      link => link.textContent?.trim() === 'Editar',
    );
    expect(edit?.getAttribute('href')).toBe('/courses/C1/market/goals/10/edit');
  });

  describe('in the side panel', () => {
    async function renderEmbedded(returnTo?: string): Promise<void> {
      await renderAs('PROFESSOR');
      fixture.componentRef.setInput('embedded', true);
      if (returnTo !== undefined) fixture.componentRef.setInput('returnTo', returnTo);
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'DRAFT' });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
    }

    it('drops the back link and the course subtitle but keeps the goal name and actions', async () => {
      await renderEmbedded('goals');

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('app-back-link')).toBeNull();
      expect(root.querySelector('.subtitle')).toBeNull();
      expect(root.querySelector('.detail-page')?.classList.contains('is-embedded')).toBe(true);
      expect(root.querySelector('generic-title')?.textContent).toContain('Meta grupal de escudos');
      const edit = Array.from(root.querySelectorAll('.head-tools a')).find(
        link => link.textContent?.trim() === 'Editar',
      );
      // Still inside the panel: the edit form is a sibling route of the detail.
      expect(edit?.getAttribute('href')).toBe('/courses/C1/market/goals/10/edit');
    });

    it('leaves the page layout on its own outside the panel', async () => {
      await renderAs('PROFESSOR');
      http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('app-back-link')).not.toBeNull();
      expect(root.querySelector('.detail-page')?.classList.contains('is-embedded')).toBe(false);
    });

    it('returns to the section it was opened from after discarding the draft', async () => {
      await renderEmbedded('goals');
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.componentInstance.confirmDiscard();
      http.expectOne(GOAL_DETAIL_URL).flush(null);
      fixture.detectChanges();

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
    });

    it('returns to the catalog when the route says so', async () => {
      await renderEmbedded('');
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.componentInstance.confirmDiscard();
      http.expectOne(GOAL_DETAIL_URL).flush(null);
      fixture.detectChanges();

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market']);
    });
  });

  it('names the goal, not the catalog, when the goal cannot load', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(GOAL_DETAIL_URL).flush('Internal error', {
      status: 500,
      statusText: 'Internal Server Error',
    });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    expect(textOf(fixture)).toContain('No pudimos cargar la meta');
    expect(textOf(fixture)).not.toContain('catálogo');
  });

  it('announces the contributors while they load', async () => {
    await renderAs('PROFESSOR');
    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    // whenStable would wait for the contributors request this test keeps pending.
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const status = root.querySelector('.contributors-loading [role="status"]');
    expect(status?.textContent?.trim()).toBe('Cargando aportes...');

    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
  });

  it.each([
    [{ minContribution: 1000, maxPerStudent: 2000000 }, ['Mín: 1.000', 'Máx: 2.000.000']],
    [{ contributionMode: 'FIXED', fixedAmount: 5000 } as const, ['Cuota: 5.000']],
  ])('groups the thousands of every amount (el equipo del módulo)', async (amounts, lines) => {
    await renderAs('PROFESSOR');
    http.expectOne(GOAL_DETAIL_URL).flush({
      ...sampleGoal,
      confirmedAmount: 123456789,
      targetAmount: 987654321,
      committedAmount: 1234567,
      ...amounts,
    });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    for (const text of ['123.456.789', '/ 987.654.321', '(1.234.567', ...lines]) {
      expect(textOf(fixture)).toContain(text);
    }
  });

  it('reads a closing date without offset as UTC (issue #11155)', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, closesAt: '2026-11-20T12:00:00' });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    expect(fixture.componentInstance.formattedDeadline()).toBe(
      TestBed.inject(RegionalFormatService).dateTime('2026-11-20T12:00:00Z'),
    );
  });

  it('opens cancel modal and sends cancel request for an OPEN goal', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');

    fixture.componentInstance.cancelModalOpen.set(true);
    fixture.detectChanges();

    fixture.componentInstance.confirmCancel();
    fixture.detectChanges();

    const cancelReq = http.expectOne(`${GOAL_DETAIL_URL}/cancel`);
    expect(cancelReq.request.method).toBe('POST');
    cancelReq.flush({});
    fixture.detectChanges();

    expect(successSpy).toHaveBeenCalledWith('Meta cancelada.');
    http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'CANCELLED' });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();
  });

  it('publishes a DRAFT goal', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'DRAFT' });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');

    fixture.componentInstance.onPublishDraft();
    fixture.detectChanges();

    const publishReq = http.expectOne(`${GOAL_DETAIL_URL}/publish`);
    expect(publishReq.request.method).toBe('POST');
    publishReq.flush({});
    fixture.detectChanges();

    expect(successSpy).toHaveBeenCalledWith('Meta publicada.');
    http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'OPEN' });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();
  });

  it('discards a DRAFT goal and navigates back to goals list', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'DRAFT' });
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');
    const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.discardModalOpen.set(true);
    fixture.detectChanges();

    fixture.componentInstance.confirmDiscard();
    fixture.detectChanges();

    const discardReq = http.expectOne(GOAL_DETAIL_URL);
    expect(discardReq.request.method).toBe('DELETE');
    discardReq.flush(null);
    fixture.detectChanges();

    expect(successSpy).toHaveBeenCalledWith('Borrador descartado.');
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
  });

  it('displays the exact cancellation modal text when opened', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    fixture.componentInstance.cancelModalOpen.set(true);
    fixture.detectChanges();

    expect(textOf(fixture)).toContain(
      'Se devuelven todas las monedas aportadas, aunque la meta tenga pérdida',
    );
  });

  it('displays external benefit distribution callout when FUNDED with EXTERNAL benefit', async () => {
    await renderAs('PROFESSOR');

    const fundedGoal: GoalProfessorView = {
      ...sampleGoal,
      status: 'FUNDED',
      benefitType: 'EXTERNAL',
      externalBenefit: {
        title: 'Clase de consulta extra',
        description: 'Viernes 18hs',
      },
      rewardItem: undefined,
    };

    http.expectOne(GOAL_DETAIL_URL).flush(fundedGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    expect(textOf(fixture)).toContain('Meta financiada — beneficio externo a otorgar');
    expect(textOf(fixture)).toContain('Clase de consulta extra');
    expect(textOf(fixture)).toContain('Viernes 18hs');
  });

  it('renders buttons according to goal status', async () => {
    await renderAs('PROFESSOR');

    const fundedGoal: GoalProfessorView = {
      ...sampleGoal,
      status: 'FUNDED',
    };

    http.expectOne(GOAL_DETAIL_URL).flush(fundedGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
    await settle();

    // FUNDED has no edit or cancel buttons in header
    const root = fixture.nativeElement as HTMLElement;
    const editBtn = root.querySelector('.head-tools generic-button');
    expect(editBtn).toBeNull();
  });

  it('renders goal details and displays isolated error with retry when contributors query fails (Finding 17)', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush('Internal error', {
      status: 500,
      statusText: 'Internal Server Error',
    });
    await settle();

    // Goal detail is still visible!
    expect(textOf(fixture)).toContain('Meta grupal de escudos');
    expect(textOf(fixture)).toContain('Escudo Arcano');

    // Contributors error callout is rendered with retry button
    expect(textOf(fixture)).toContain('No se pudieron cargar los aportantes');

    // Clicking retry reloads only contributors
    const root = fixture.nativeElement as HTMLElement;
    const retryBtn = root.querySelector<HTMLElement>(
      '.contributors-section generic-button, generic-callout generic-button',
    );
    expect(retryBtn).toBeTruthy();
    retryBtn?.click();
    fixture.detectChanges();

    const retryReq = http.expectOne(CONTRIBUTORS_URL);
    retryReq.flush(sampleContributors);
    await settle();

    expect(textOf(fixture)).toContain('Alice');
  });

  it('keeps the goal detail and explains a contributors-only 403 without retry', async () => {
    await renderAs('PROFESSOR');

    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectOne(CONTRIBUTORS_URL).flush(null, { status: 403, statusText: 'Forbidden' });
    await settle();

    expect(textOf(fixture)).toContain('Meta grupal de escudos');
    expect(textOf(fixture)).not.toContain('No tenés permisos para gestionar esta vitrina');
    expect(textOf(fixture)).toContain('No podés ver los aportantes de esta meta');
    expect(
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).some(
        button => button.textContent?.trim() === 'Reintentar',
      ),
    ).toBe(false);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-goal-contributors-table'),
    ).toBeNull();
  });

  it('does not ask a GESTOR for the contributors its pack cannot read', async () => {
    await renderAs('GESTOR');

    http.expectOne(GOAL_DETAIL_URL).flush(sampleGoal);
    http.expectNone(CONTRIBUTORS_URL);
    await settle();

    expect(textOf(fixture)).toContain('Meta grupal de escudos');
    expect(textOf(fixture)).toContain('No podés ver los aportantes de esta meta');
  });

  describe('time left (issue #11153)', () => {
    /** Five days before `sampleGoal` closes. */
    const FIVE_DAYS_BEFORE = new Date(Date.UTC(2026, 10, 15, 12, 0, 0));

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(FIVE_DAYS_BEFORE);
    });

    afterEach(() => {
      vi.restoreAllMocks();
      vi.useRealTimers();
    });

    function remainingText(): string | undefined {
      const root = fixture.nativeElement as HTMLElement;
      return root.querySelector('.remaining-time')?.textContent?.trim();
    }

    async function showGoal(goal: Partial<GoalProfessorView> = {}): Promise<void> {
      await renderAs('PROFESSOR');
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, ...goal });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
    }

    it('shows the time left in words, measured on the local clock like the goal card', async () => {
      await showGoal({ remainingSeconds: 432000 });

      expect(remainingText()).toBe('quedan 5 días');
      expect(textOf(fixture)).not.toContain('432000');
    });

    it('updates the time left as the clock ticks', async () => {
      await showGoal();

      vi.setSystemTime(new Date(Date.UTC(2026, 10, 20, 11, 30, 0)));
      vi.advanceTimersByTime(30_000);
      fixture.detectChanges();

      expect(remainingText()).toBe('queda menos de 1 hora');
    });

    it('shows no time left once the goal is not OPEN', async () => {
      await showGoal({ status: 'FUNDED', remainingSeconds: 0 });

      expect(remainingText()).toBeUndefined();
    });

    it('shows no time left nor raw seconds for an OPEN goal past its closing date', async () => {
      await showGoal({ closesAt: '2026-11-10T12:00:00Z', remainingSeconds: 7200 });

      expect(remainingText()).toBeUndefined();
      expect(textOf(fixture)).not.toContain('7200');
    });

    it('shows no time left when the closing date cannot be read', async () => {
      await showGoal({ closesAt: 'not-a-date' });

      expect(remainingText()).toBeUndefined();
    });

    it('stops its clock when the page is destroyed', async () => {
      // Other widgets on the page (the 3D item preview) keep jsdom's frame loop, itself a
      // setInterval, so the global timer count says nothing about this page's own clock.
      const clockHandles: unknown[] = [];
      const cleared: unknown[] = [];
      const realSet = globalThis.setInterval;
      const realClear = globalThis.clearInterval;
      vi.spyOn(globalThis, 'setInterval').mockImplementation(((
        handler: TimerHandler,
        delay?: number,
      ) => {
        const handle = realSet(handler, delay);
        if (delay === 30_000) clockHandles.push(handle);
        return handle;
      }) as typeof setInterval);
      vi.spyOn(globalThis, 'clearInterval').mockImplementation((handle?: number) => {
        cleared.push(handle);
        return realClear(handle);
      });

      await showGoal();
      expect(clockHandles.length).toBe(1);
      expect(cleared).not.toContain(clockHandles[0]);

      fixture.destroy();

      expect(cleared).toContain(clockHandles[0]);
    });
  });

  describe('confirmation dialogs (US-11555)', () => {
    async function loadGoal(status: 'DRAFT' | 'OPEN'): Promise<void> {
      await renderAs('PROFESSOR');
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
    }

    function buttonIn(scope: string, label: string): HTMLButtonElement {
      const found = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          `${scope} button`,
        ),
      ).find(
        b =>
          b.textContent?.trim() === label ||
          (label === 'Publicar meta' &&
            (b.textContent?.includes('Publicar') || b.textContent?.includes('Publicando'))),
      );
      expect(found).toBeDefined();
      return found!;
    }

    function dialog(): Element | null {
      return (fixture.nativeElement as HTMLElement).querySelector(
        'generic-confirm-modal [role="alertdialog"]',
      );
    }

    function pressEscape(): void {
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
    }

    it('asks before publishing and sends nothing until confirmed', async () => {
      await loadGoal('DRAFT');

      buttonIn('.head-tools', 'Publicar meta').click();
      fixture.detectChanges();
      expect(dialog()?.textContent).toContain('¿Publicar la meta?');
      http.expectNone(`${GOAL_DETAIL_URL}/publish`);

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();

      http.expectOne(`${GOAL_DETAIL_URL}/publish`).flush({});
      fixture.detectChanges();
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'OPEN' });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
    });

    it('does not publish when the dialog is cancelled, and it can be reopened', async () => {
      await loadGoal('DRAFT');

      buttonIn('.head-tools', 'Publicar meta').click();
      fixture.detectChanges();
      buttonIn('generic-confirm-modal', 'Volver').click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      http.expectNone(`${GOAL_DETAIL_URL}/publish`);

      buttonIn('.head-tools', 'Publicar meta').click();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('closes the cancel dialog with Esc without a request and lets it open again', async () => {
      await loadGoal('OPEN');

      buttonIn('.head-tools', 'Cancelar meta').click();
      fixture.detectChanges();
      expect(dialog()?.textContent).toContain('¿Cancelar la meta?');

      pressEscape();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.cancelModalOpen()).toBe(false);
      http.expectNone(`${GOAL_DETAIL_URL}/cancel`);

      buttonIn('.head-tools', 'Cancelar meta').click();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('closes the discard dialog with its cancel button and lets it open again', async () => {
      await loadGoal('DRAFT');

      buttonIn('.head-tools', 'Descartar borrador').click();
      fixture.detectChanges();
      expect(dialog()?.textContent).toContain('¿Descartar el borrador?');

      buttonIn('generic-confirm-modal', 'Conservar borrador').click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.discardModalOpen()).toBe(false);
      http.expectNone(GOAL_DETAIL_URL);

      buttonIn('.head-tools', 'Descartar borrador').click();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });
    it('cannot open another dialog while a mutation is pending', async () => {
      await loadGoal('DRAFT');
      buttonIn('.head-tools', 'Publicar meta').click();
      fixture.detectChanges();
      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      const pending = http.expectOne(`${GOAL_DETAIL_URL}/publish`);

      fixture.componentInstance.openCancelModal();
      fixture.componentInstance.openDiscardModal();
      fixture.componentInstance.openPublishModal();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(buttonIn('.head-tools', 'Publicar meta').disabled).toBe(true);
      expect(buttonIn('.head-tools', 'Descartar borrador').disabled).toBe(true);

      pending.flush({});
      fixture.detectChanges();
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'OPEN' });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
    });

    it('returns focus to the trigger when the request fails', async () => {
      await loadGoal('DRAFT');
      const trigger = buttonIn('.head-tools', 'Publicar meta');
      trigger.focus();
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      http
        .expectOne(`${GOAL_DETAIL_URL}/publish`)
        .flush({}, { status: 500, statusText: 'Server Error' });
      await settle();

      expect(trigger.disabled).toBe(false);
      expect(document.activeElement).toBe(trigger);
    });

    it('moves focus to the page heading when the trigger is gone after success', async () => {
      await loadGoal('DRAFT');
      const trigger = buttonIn('.head-tools', 'Publicar meta');
      trigger.focus();
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      http.expectOne(`${GOAL_DETAIL_URL}/publish`).flush({});
      fixture.detectChanges();
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'OPEN' });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();

      expect(document.activeElement).toBe(
        (fixture.nativeElement as HTMLElement).querySelector('[role="heading"]'),
      );
    });
    it('does not touch focus nor skip the toast when the response arrives after leaving the page', async () => {
      await loadGoal('DRAFT');
      const successSpy = vi.spyOn(TestBed.inject(ToastService), 'success');
      buttonIn('.head-tools', 'Publicar meta').click();
      fixture.detectChanges();
      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      fixture.detectChanges();
      const pending = http.expectOne(`${GOAL_DETAIL_URL}/publish`);

      fixture.destroy();
      expect(() => pending.flush({})).not.toThrow();

      expect(successSpy).toHaveBeenCalledWith('Meta publicada.');
    });

    it('records the trigger from the pointer even when the browser never focused it', async () => {
      await loadGoal('DRAFT');
      const trigger = buttonIn('.head-tools', 'Publicar meta');
      expect(document.activeElement).not.toBe(trigger);
      trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Volver').click();
      await settle();

      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(trigger);
    });

    it('returns focus to the trigger when the dialog is closed with Esc', async () => {
      await loadGoal('OPEN');
      const trigger = buttonIn('.head-tools', 'Cancelar meta');
      trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      trigger.click();
      fixture.detectChanges();

      pressEscape();
      await settle();

      expect(document.activeElement).toBe(trigger);
    });
    it('keeps focus on the heading while the confirmed request is pending', async () => {
      await loadGoal('DRAFT');
      const trigger = buttonIn('.head-tools', 'Publicar meta');
      trigger.focus();
      trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      trigger.click();
      fixture.detectChanges();

      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      await settle();
      const heading = (fixture.nativeElement as HTMLElement).querySelector('[role="heading"]');
      expect(trigger.disabled).toBe(true);
      expect(document.activeElement).toBe(heading);

      http
        .expectOne(`${GOAL_DETAIL_URL}/publish`)
        .flush({}, { status: 500, statusText: 'Server Error' });
      await settle();
      expect(document.activeElement).toBe(trigger);
    });

    it('leaves focus on the heading when the pending request succeeds', async () => {
      await loadGoal('DRAFT');
      buttonIn('.head-tools', 'Publicar meta').click();
      fixture.detectChanges();
      buttonIn('generic-confirm-modal', 'Publicar meta').click();
      await settle();
      const heading = (fixture.nativeElement as HTMLElement).querySelector('[role="heading"]');
      expect(document.activeElement).toBe(heading);

      http.expectOne(`${GOAL_DETAIL_URL}/publish`).flush({});
      fixture.detectChanges();
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, status: 'OPEN' });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
      expect(document.activeElement).toBe(heading);
    });
  });

  describe('goal texts (Task-11815)', () => {
    /** `sampleGoal` closes on 2026-11-20 at 12:00 UTC. */
    const BEFORE_CLOSING = new Date(Date.UTC(2026, 10, 15, 12, 0, 0));
    const AFTER_CLOSING = new Date(Date.UTC(2026, 10, 25, 12, 0, 0));

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(BEFORE_CLOSING);
    });

    afterEach(() => vi.useRealTimers());

    function root(): HTMLElement {
      return fixture.nativeElement as HTMLElement;
    }

    async function showGoal(goal: Partial<GoalProfessorView> = {}): Promise<void> {
      await renderAs('PROFESSOR');
      http.expectOne(GOAL_DETAIL_URL).flush({ ...sampleGoal, ...goal });
      http.expectOne(CONTRIBUTORS_URL).flush(sampleContributors);
      await settle();
    }

    it.each([
      [1, '1 carga'],
      [2, '2 cargas'],
    ])('words %i charge(s) of the reward item in singular or plural', async (charges, expected) => {
      await showGoal({
        rewardItem: { ...sampleGoal.rewardItem!, configuration: { charges } },
      });

      expect(root().querySelector('.reward-meta')?.textContent?.trim()).toBe(expected);
    });

    it.each([
      [1, '1 aportante'],
      [2, '2 aportantes'],
    ])('words %i contributor(s) in singular or plural', async (count, expected) => {
      await showGoal({ contributorsCount: count });

      const meta = root().querySelector('.financial-meta')?.textContent ?? '';
      expect(meta).toContain(expected);
      expect(meta).not.toContain('1 aportantes');
    });

    it('rounds the percent down like tpi-market and the student view (20 of 300 is 6%)', async () => {
      await showGoal({ confirmedAmount: 20, targetAmount: 300, progressPercent: 6 });

      expect(root().querySelector('.percent')?.textContent?.trim()).toBe('6%');
      expect(root().querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe('6');
    });

    it('says the closing date for an OPEN goal', async () => {
      await showGoal();

      expect(root().querySelector('.closes-at')?.textContent).toContain('Cierra el');
    });

    it.each([
      ['CANCELLED', 'Se canceló antes del cierre'],
      ['FUNDED', 'Terminó antes del cierre'],
    ] as const)(
      'does not invent a closing date for a %s goal that ends early',
      async (status, expected) => {
        await showGoal({ status, remainingSeconds: 0 });

        const closes = root().querySelector('.closes-at')?.textContent;
        expect(closes).toContain(expected);
        expect(closes).not.toContain('Cierra el');
        expect(closes).not.toContain('Cerró el');
      },
    );

    it('says a funded goal closed on its date once that date has passed', async () => {
      vi.setSystemTime(AFTER_CLOSING);
      await showGoal({ status: 'FUNDED', remainingSeconds: 0 });

      expect(root().querySelector('.closes-at')?.textContent).toContain('Cerró el');
    });

    it('keeps a cancelled goal as cancelled once its scheduled date has passed', async () => {
      vi.setSystemTime(AFTER_CLOSING);
      await showGoal({ status: 'CANCELLED', remainingSeconds: 0 });

      const closes = root().querySelector('.closes-at')?.textContent;
      expect(closes).toContain('Se canceló');
      expect(closes).not.toContain('Cerró el');
      expect(closes).not.toContain('antes del cierre');
    });
  });
});
