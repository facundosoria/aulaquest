import { HttpErrorResponse } from '@angular/common/http';
import { Signal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { provideMarketHeaderTesting } from '../../../../testing/market-header.testing';
import { GOAL_DETAIL_POLL_MS, GOAL_SETTLING_POLL_MS } from '../../data-access/goal-live-refresh';
import {
  GoalContributionResponse,
  GoalContributorsSummary,
  GoalStudentView,
} from '../../data-access/course-goals-student.models';
import { CourseGoalsStudentService } from '../../data-access/course-goals-student.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { CourseWallet } from '../../data-access/market-header-data.service';
import { GoalDetailStudentPageComponent } from './goal-detail-student-page.component';

const baseGoal: GoalStudentView = {
  goalId: 10,
  title: 'Escudo para el parcial',
  description: 'Juntamos monedas entre todos',
  status: 'OPEN',
  benefitType: 'ITEM',
  rewardItem: {
    templateId: 'shield',
    customName: 'Escudo dorado',
    itemType: 'SHIELD',
    configuration: { charges: 3 },
    customDescription: 'Protege contra una entrega tardía',
  },
  contributionMode: 'FREE',
  minContribution: 10,
  maxPerStudent: 200,
  fixedAmount: null,
  onFailure: 'REFUND',
  targetAmount: 1000,
  confirmedAmount: 400,
  progressPercent: 40,
  contributorsCount: 4,
  closesAt: '2026-11-20T12:00:00',
  remainingSeconds: 7200,
  myContribution: {
    confirmedAmount: 50,
    pendingAmount: 20,
    status: 'INCREASE_REQUESTED',
    remainingAllowance: 130,
  },
};

describe('GoalDetailStudentPageComponent', () => {
  let fixture: ComponentFixture<GoalDetailStudentPageComponent>;

  const value = signal<GoalStudentView | undefined>(baseGoal);
  const loading = signal(false);
  const hasValue = signal(true);
  const error = signal<unknown>(undefined);
  const reload = vi.fn();
  const reloadAccount = vi.fn();
  const wallet = signal<CourseWallet | null | undefined>(undefined);
  let contributions: Subject<GoalContributionResponse>[] = [];
  const contribute = vi.fn(() => {
    const response = new Subject<GoalContributionResponse>();
    contributions.push(response);
    return response;
  });

  const summary = signal<GoalContributorsSummary | undefined>(undefined);
  const summaryError = signal<unknown>(undefined);
  const native = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => native().textContent ?? '';
  const show = (patch: Partial<GoalStudentView>): void => {
    value.set({ ...baseGoal, ...patch });
    fixture.detectChanges();
  };

  beforeEach(async () => {
    value.set(baseGoal);
    summary.set(undefined);
    summaryError.set(undefined);
    loading.set(false);
    hasValue.set(true);
    error.set(undefined);
    wallet.set(undefined);
    reload.mockClear();
    reloadAccount.mockClear();
    contribute.mockClear();
    contributions = [];

    await TestBed.configureTestingModule({
      imports: [GoalDetailStudentPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideMarketHeaderTesting(wallet, reloadAccount),
        {
          provide: CourseGoalsStudentService,
          useValue: {
            get: vi.fn().mockReturnValue({ value, isLoading: loading, hasValue, error, reload }),
            contributorsSummary: vi.fn().mockReturnValue({ value: summary, error: summaryError }),
            contribute,
          },
        },
        {
          provide: CourseMarketContextService,
          useValue: {
            courseName: (): Signal<string> => signal('Programación IV'),
            canSeeOwnInventory: signal(true),
            courseClosed: (): Signal<boolean> => signal(false),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalDetailStudentPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.componentRef.setInput('goalId', '10');
    fixture.detectChanges();
  });

  it('renders the market benefit component in the info card with configuration details', () => {
    show({
      benefitType: 'ITEM',
      rewardItem: {
        customName: 'Escudo protector',
        customDescription: 'Protege contra 2 fallas',
        itemType: 'SHIELD',
        configuration: { charges: 2, applicableChallenges: 'ALL' },
        iconShape: 1,
        iconVariant: 'default',
      },
    });

    expect(native().querySelector('.info-card .benefit-section app-market-benefit')).toBeTruthy();
    expect(native().querySelector('.info-card .name')?.textContent).toBe('Escudo protector');
    expect(native().querySelector('.info-card .summary')?.textContent).toContain('Cargas: 2');
    expect(native().querySelector('.info-card .description')?.textContent).toBe(
      'Protege contra 2 fallas',
    );
  });

  it('renders external benefit with badge and description in the info card', () => {
    show({
      benefitType: 'EXTERNAL',
      externalBenefit: {
        title: 'Punto adicional en examen',
        description: 'Válido para la primera fecha',
      },
    });

    expect(native().querySelector('.info-card .benefit-section app-market-benefit')).toBeTruthy();
    expect(native().querySelector('.info-card .name')?.textContent).toBe(
      'Punto adicional en examen',
    );
    expect(native().querySelector('.info-card .badge-row')?.textContent).toContain(
      'Beneficio externo',
    );
  });

  it('shows the benefit, the confirmed progress and the time left', () => {
    // The fixture deadline is a fixed date; keep it in the future so the countdown shows.
    show({ closesAt: '2099-01-01T12:00:00' });
    expect(native().querySelector('generic-title.tpi-sr-only')?.textContent).toContain(
      'Escudo para el parcial',
    );
    expect(text()).toContain('Escudo dorado');
    expect(text()).toContain('400 / 1.000 monedas');
    expect(text()).toContain('40%');
    expect(text()).toContain('4 aportantes');
    // The time left lives in the clock card, drawn by the auction time component.
    expect(native().querySelector('.clock-card app-auction-time')).not.toBeNull();
  });

  it('lists the contribution rules of a free goal', () => {
    expect(text()).toContain('Desde 10 monedas');
    expect(text()).toContain('hasta 200 en total');
  });

  it('warns about the loss and its date on a forfeit goal', () => {
    show({ onFailure: 'FORFEIT' });
    expect(text()).toContain('Se retienen las monedas');
  });

  it('describes the fixed quota', () => {
    show({
      contributionMode: 'FIXED',
      fixedAmount: 50,
      minContribution: null,
      maxPerStudent: null,
    });
    expect(text()).toContain('50 monedas por aporte');
  });

  it('shows the coins in flight in place of the confirmed ones, and the allowance', () => {
    const tiles = Array.from(native().querySelectorAll('.tiles .tile')).map(s => s.textContent);
    expect(tiles).toHaveLength(2);
    expect(text()).toContain('Tu aporte de 20 monedas está en proceso');
    expect(tiles[0]).toContain('600');
  });

  it('shows the confirmed coins when nothing is in flight', () => {
    show({ myContribution: { ...baseGoal.myContribution, pendingAmount: 0 } });
    expect(native().querySelectorAll('.tiles .tile')).toHaveLength(2);
    expect(text()).toContain('Aportaste 50 monedas');
  });

  it('shows the allowance even without a per-student cap', () => {
    show({
      maxPerStudent: null,
      myContribution: { ...baseGoal.myContribution, remainingAllowance: 600 },
    });
    expect(text()).toContain('600 monedas');
    expect(text()).not.toContain('Sin límite');
  });

  it('explains why the student cannot contribute more', () => {
    show({
      contributionMode: 'FIXED',
      fixedAmount: 50,
      myContribution: {
        confirmedAmount: 50,
        pendingAmount: 0,
        status: 'HELD',
        remainingAllowance: 0,
      },
    });
    expect(text()).toContain('Ya pagaste tu cuota.');
  });

  it('never shows the professor contributors table', () => {
    expect(native().querySelector('generic-table, table')).toBeNull();
  });

  it('lists every contributor with name and amount (DEC-048)', () => {
    summary.set({
      goalId: 1,
      contributors: [
        {
          displayName: 'Ana Pérez',
          amount: 100,
          isMe: false,
          contributedAt: '2026-11-10T10:00:00',
        },
      ],
    });
    fixture.detectChanges();

    const row = native().querySelector('app-goal-contributors .row');
    expect(row?.textContent).toContain('Ana Pérez');
    expect(row?.textContent).toContain('100');
  });

  it('keeps showing only the own contribution when the list fails', () => {
    summary.set({
      goalId: 1,
      contributors: [
        {
          displayName: 'Ana Pérez',
          amount: 100,
          isMe: false,
          contributedAt: '2026-11-10T10:00:00',
        },
      ],
    });
    summaryError.set(new Error('boom'));
    fixture.detectChanges();

    expect(native().querySelector('app-goal-contributors')?.textContent).not.toContain('Ana Pérez');
  });

  it('does not request contributors summary until the goal has loaded', () => {
    const service = TestBed.inject(CourseGoalsStudentService);
    const summaryCall = (service.contributorsSummary as unknown as { mock: { calls: unknown[][] } })
      .mock.calls[0];
    const goalIdFn = summaryCall[1] as () => string | undefined;

    expect(goalIdFn()).toBe('10');

    value.set(undefined);
    expect(goalIdFn()).toBeUndefined();
  });

  it('tells a contributor of a funded item goal that they get the item', () => {
    show({
      status: 'FUNDED',
      progressPercent: 100,
      remainingSeconds: 0,
      myContribution: {
        confirmedAmount: 70,
        pendingAmount: 0,
        status: 'CHARGED',
        remainingAllowance: 0,
      },
    });
    expect(text()).toContain('¡Meta cumplida!');
    expect(text()).toContain('el ítem se acredita en tu inventario');
  });

  it('tells a non contributor that the item is only for contributors', () => {
    show({
      status: 'FUNDED',
      remainingSeconds: 0,
      myContribution: { confirmedAmount: 0, pendingAmount: 0, status: null, remainingAllowance: 0 },
    });
    expect(text()).toContain('El ítem es solo para quienes aportaron.');
  });

  it('names the external benefit of a funded goal', () => {
    show({
      status: 'FUNDED',
      benefitType: 'EXTERNAL',
      rewardItem: null,
      externalBenefit: { title: 'Clase de consulta', description: 'Antes del parcial' },
    });
    expect(text()).toContain('Clase de consulta');
    expect(text()).toContain('va a coordinar la entrega de «Clase de consulta»');
  });

  it('keeps the goal title available as the detail page heading', () => {
    const longTitle = 'Escudo para el parcial integrador '.repeat(3).trim();
    show({ title: longTitle });
    const title = native().querySelector('generic-title.tpi-sr-only');
    expect(title?.textContent.trim()).toBe(longTitle);
  });

  it('links back to the goals saying so, with no visible title over the goal card', () => {
    show({});

    // The back link of the professor market screens: "Volver a …", the info card names the goal.
    const back = native().querySelector<HTMLAnchorElement>('app-page app-back-link a');
    expect(back?.getAttribute('href')).toContain('/goals');
    expect(back?.textContent).toContain('Volver a metas');
    expect(native().querySelector('app-page')).not.toBeNull();
    expect(native().querySelector('generic-title.tpi-sr-only')).not.toBeNull();
  });

  it('stacks the goal and its contributors in one column and the clock and contributing in the other', () => {
    show({});

    // Each column stacks its own cards, so no card stretches to match the one beside it.
    const classesOf = (column: string): string[] =>
      Array.from(native().querySelectorAll(`.detail > .${column} > generic-card`)).map(
        card => card.className.split(' ').find(c => c.endsWith('-card')) ?? '',
      );
    expect(classesOf('main-col')).toEqual(['info-card', 'people-card']);
    expect(classesOf('side-col')).toEqual(['clock-card', 'contribute-card']);
  });

  it('tells a contributor of a failed refund goal that the coins came back', () => {
    show({
      status: 'FAILED',
      myContribution: {
        confirmedAmount: 0,
        pendingAmount: 0,
        status: 'RELEASED',
        remainingAllowance: 0,
      },
    });
    expect(text()).toContain('La meta no llegó al monto');
    expect(text()).toContain('Te devolvimos las monedas que aportaste.');
  });

  it('tells a contributor of a failed forfeit goal that the coins were lost', () => {
    show({
      status: 'FAILED',
      onFailure: 'FORFEIT',
      myContribution: {
        confirmedAmount: 50,
        pendingAmount: 0,
        status: 'CHARGED',
        remainingAllowance: 0,
      },
    });
    expect(text()).toContain('perdiste las monedas que aportaste');
  });

  it('explains a cancelled goal', () => {
    show({ status: 'CANCELLED' });
    expect(text()).toContain('Meta cancelada');
    expect(text()).toContain('te devolvimos las monedas que aportaste');
  });

  it('explains a goal that is being charged', () => {
    show({ status: 'SETTLING', remainingSeconds: 0 });
    expect(text()).toContain('Estamos confirmando el cobro');
    expect(native().querySelector('.people-card')).not.toBeNull();
  });

  it('shows skeletons while loading', () => {
    loading.set(true);
    hasValue.set(false);
    value.set(undefined);
    fixture.detectChanges();
    expect(native().querySelector('generic-skeleton')).not.toBeNull();
  });

  it('shows a not found state for goal-not-found', () => {
    error.set(
      new HttpErrorResponse({
        status: 404,
        error: { type: 'https://tpi.example/problems/goal-not-found', status: 404 },
      }),
    );
    fixture.detectChanges();
    expect(text()).toContain('No encontramos esta meta');
  });

  it('keeps the goal on screen when a reload fails while a contribution is followed', () => {
    error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();

    expect(text()).toContain(baseGoal.title);
    expect(text()).not.toContain('No pudimos cargar la meta');
    expect(fixture.componentInstance.goal()?.goalId).toBe(baseGoal.goalId);
  });

  it('says the goal may be out of date and offers a retry when a reload fails', () => {
    error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();

    const retry = Array.from(
      native().querySelectorAll<HTMLButtonElement>('generic-callout generic-button button'),
    ).find(button => button.textContent?.includes('Reintentar'));

    expect(text()).toContain('No pudimos actualizar la meta');
    expect(text()).toContain(baseGoal.title);
    retry?.click();
    expect(reload).toHaveBeenCalled();
  });

  it('shows no out-of-date notice while the goal reloads without error', () => {
    fixture.detectChanges();

    expect(text()).not.toContain('No pudimos actualizar la meta');
  });

  it('goes back to showing the goal once the reload answers again', () => {
    error.set(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    error.set(undefined);
    show({ confirmedAmount: 700 });

    expect(fixture.componentInstance.goal()?.confirmedAmount).toBe(700);
  });

  it('shows other errors with a retry button when the first load fails', () => {
    fixture.destroy();
    hasValue.set(false);
    value.set(undefined);
    error.set(new HttpErrorResponse({ status: 500 }));
    fixture = TestBed.createComponent(GoalDetailStudentPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.componentRef.setInput('goalId', '10');
    fixture.detectChanges();
    expect(text()).toContain('No pudimos cargar la meta');
    native().querySelector<HTMLButtonElement>('generic-callout generic-button button')?.click();
    expect(reload).toHaveBeenCalled();
  });
  describe('contribution (Taiga #9568, #9569)', () => {
    afterEach(() => fixture.destroy());

    const type = (value: string): void => {
      const input = native().querySelector<HTMLInputElement>('app-goal-contribution-form input');
      if (!input) throw new Error('no amount field');
      input.value = value;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    const submit = (): void => {
      native()
        .querySelector<HTMLButtonElement>(
          'app-goal-contribution-form generic-button[type="submit"] button',
        )
        ?.click();
      fixture.detectChanges();
    };
    const dialog = (): HTMLElement | null => native().querySelector('[role="alertdialog"]');
    const openGoal = { myContribution: { ...baseGoal.myContribution, pendingAmount: 0 } };

    it('offers the contribution field only on an open goal', () => {
      show(openGoal);
      expect(native().querySelector('app-goal-contribution-form')).not.toBeNull();
      show({ ...openGoal, status: 'FUNDED' });
      expect(native().querySelector('app-goal-contribution-form')).toBeNull();
    });

    describe('available balance (Task-11814)', () => {
      const wide = {
        maxPerStudent: 150,
        myContribution: { ...openGoal.myContribution, remainingAllowance: 150 },
      };

      it('passes the balance of the header to the form', () => {
        wallet.set({ available: 94, reserved: 0 });
        show(wide);
        expect(text()).toContain('Podés aportar hasta 94 monedas.');
        type('200');
        expect(
          native().querySelector<HTMLInputElement>('app-goal-contribution-form input')?.value,
        ).toBe('94');
      });

      it('blocks the contribution when the header shows no coins', () => {
        wallet.set({ available: 0, reserved: 20 });
        show(wide);
        expect(native().querySelector('app-goal-contribution-form input')).toBeNull();
        expect(text()).toContain('No tenés monedas suficientes para aportar a esta meta.');
      });

      it('does not limit by balance while the header has not loaded it', () => {
        show(wide);
        expect(text()).toContain('Podés aportar hasta 150 monedas.');
        wallet.set(null);
        fixture.detectChanges();
        expect(text()).toContain('Podés aportar hasta 150 monedas.');
      });
    });

    it('never accepts a contribution without the confirmation (CA1)', () => {
      show(openGoal);
      type('60');
      submit();

      expect(dialog()).not.toBeNull();
      expect(dialog()?.textContent).toContain('Vas a aportar 60 monedas');
      expect(contribute).not.toHaveBeenCalled();

      dialog()?.querySelectorAll<HTMLButtonElement>('generic-button button')[0].click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(contribute).not.toHaveBeenCalled();
    });

    const confirm = (): void => {
      dialog()?.querySelectorAll<HTMLButtonElement>('generic-button button')[1].click();
      fixture.detectChanges();
    };

    it('sends the confirmed amount with an idempotency key once the student confirms', () => {
      show(openGoal);
      type('60');
      submit();
      confirm();
      expect(contribute).toHaveBeenCalledOnce();
      const [courseId, goalId, request] = contribute.mock.calls[0] as unknown as [
        string,
        number,
        { amount: number; idempotencyKey: string },
      ];
      expect([courseId, goalId, request.amount]).toEqual(['COURSE_PROG4_2026', 10, 60]);
      expect(request.idempotencyKey).toMatch(/^[0-9a-f-]{36}$/);
      expect(text()).toContain('Enviando tu aporte');
    });

    it('puts the status where the form was while the contribution is in flight', () => {
      show(openGoal);
      type('500');
      submit();
      confirm();
      expect(native().querySelector('app-goal-contribution-form')?.hasAttribute('hidden')).toBe(
        true,
      );
      expect(native().querySelector('app-goal-contribution-status')).not.toBeNull();

      contributions[0].next({
        contributionId: 1,
        requestedAmount: 130,
        effectiveAmount: 90,
        status: 'INCREASE_REQUESTED',
        myTotalAmount: 140,
        goalConfirmedAmount: 400,
        goalTargetAmount: 1000,
      });
      fixture.detectChanges();
      expect(text()).toContain('Estamos reservando tus 90 monedas');
      expect(reload).toHaveBeenCalled();

      show({
        myContribution: {
          ...baseGoal.myContribution,
          confirmedAmount: 140,
          pendingAmount: 0,
          status: 'HELD',
        },
      });
      expect(text()).toContain('Aportaste 90 monedas a la meta.');
    });

    it('moves the focus to the status, and back to the amount field once it is closed', async () => {
      show(openGoal);
      type('60');
      submit();
      confirm();
      await fixture.whenStable();
      expect(document.activeElement?.tagName.toLowerCase()).toBe('app-goal-contribution-status');

      contributions[0].error(new HttpErrorResponse({ status: 400, error: {} }));
      fixture.detectChanges();
      const close = Array.from(
        native().querySelectorAll<HTMLButtonElement>('app-goal-contribution-status button'),
      ).at(-1);
      close?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(native().querySelector('app-goal-contribution-form')).not.toBeNull();
      expect(
        native().querySelector<HTMLInputElement>('app-goal-contribution-form input')?.value,
      ).toBe('60');
      expect(document.activeElement?.closest('app-goal-contribution-form')).not.toBeNull();
    });

    it('explains a backend rejection', () => {
      show(openGoal);
      type('60');
      submit();
      confirm();
      contributions[0].error(
        new HttpErrorResponse({
          status: 409,
          error: { type: 'https://tpi.example/problems/contribution-in-progress', status: 409 },
        }),
      );
      fixture.detectChanges();
      expect(text()).toContain('Ya tenés un aporte en proceso');
    });

    it('shows the loss warning in the confirmation of a forfeit goal (BDD 1)', () => {
      show({ ...openGoal, onFailure: 'FORFEIT' });
      type('60');
      submit();
      expect(dialog()?.textContent).toContain('perdés estas monedas');
    });

    describe('double click and keyboard (Taiga #9570)', () => {
      const formButton = (): HTMLButtonElement | null =>
        native().querySelector<HTMLButtonElement>(
          'app-goal-contribution-form generic-button[type="submit"] button',
        );

      it('opens a single confirmation on a double click of Aportar', () => {
        show(openGoal);
        type('60');
        formButton()?.click();
        formButton()?.click();
        fixture.detectChanges();
        expect(native().querySelectorAll('[role="alertdialog"]')).toHaveLength(1);
        expect(contribute).not.toHaveBeenCalled();
      });

      it('sends a single request on a double click of the confirm button', () => {
        show(openGoal);
        type('60');
        submit();
        const accept = dialog()?.querySelectorAll<HTMLButtonElement>('generic-button button')[1];
        accept?.click();
        accept?.click();
        fixture.detectChanges();
        expect(contribute).toHaveBeenCalledOnce();
      });

      it('sends nothing more while the first contribution is in flight', () => {
        show(openGoal);
        type('60');
        submit();
        confirm();
        expect(formButton()?.disabled).toBe(true);

        fixture.componentInstance.askConfirmation(60);
        fixture.detectChanges();
        expect(dialog()).toBeNull();
        expect(contribute).toHaveBeenCalledOnce();
      });

      it('sends nothing when the student presses Escape', () => {
        show(openGoal);
        type('60');
        submit();
        document.body.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
        );
        fixture.detectChanges();
        expect(dialog()).toBeNull();
        expect(contribute).not.toHaveBeenCalled();
      });

      it('leaves the loss warning out of the confirmation of a refund goal', () => {
        show(openGoal);
        type('60');
        submit();
        expect(dialog()?.textContent).toContain('Los aportes no se pueden retirar.');
        expect(dialog()?.textContent).not.toContain('perdés estas monedas');
      });
    });
  });

  it('exposes the goal progress as a named progressbar with its values (Taiga #9570)', () => {
    const bar = native().querySelector('[role="progressbar"]');
    expect(bar?.getAttribute('aria-valuenow')).toBe('40');
    expect(bar?.getAttribute('aria-valuemin')).toBe('0');
    expect(bar?.getAttribute('aria-valuemax')).toBe('100');
    expect(bar?.getAttribute('aria-valuetext')).toBe('400 de 1.000 monedas (40%)');
    expect(bar?.getAttribute('aria-label')).toBe('Progreso de la meta');
  });

  it('keeps one heading per section under the page title', () => {
    const pageHeading = native().querySelector('app-page generic-title [role="heading"]');
    expect(pageHeading?.getAttribute('aria-level')).toBe('2');
    const sections = Array.from(
      native().querySelectorAll('.people-card section, .contribute-card section'),
    );
    expect(sections).toHaveLength(2);
    for (const section of sections) {
      const heading = section.querySelector('h3');
      expect(section.getAttribute('aria-labelledby')).toBe(heading?.id);
    }
  });

  describe('goal texts (Task-11815)', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'] });
      // Before `baseGoal` closes (2026-11-20).
      vi.setSystemTime(new Date(Date.UTC(2026, 10, 15, 12, 0, 0)));
    });

    afterEach(() => vi.useRealTimers());

    it('keeps item charge metadata out of the student goal summary', () => {
      expect(text()).not.toMatch(/\d cargas?/);
    });

    it.each([
      [1, '1 aportante'],
      [4, '4 aportantes'],
    ])('words %i contributor(s) in singular or plural', (count, expected) => {
      show({ contributorsCount: count });
      expect(native().querySelector('.remaining')?.textContent).toContain(expected);
    });

    it.each([
      ['CANCELLED', 'Meta cancelada'],
      ['FUNDED', 'Meta cumplida'],
    ] as const)(
      'does not invent a closing date for a %s goal that ends early',
      (status, expected) => {
        show({ status, remainingSeconds: 0 });
        expect(text()).toContain(expected);
      },
    );

    it('says a funded goal closed on its date once that date has passed', () => {
      vi.setSystemTime(new Date(Date.UTC(2026, 10, 25, 12, 0, 0)));
      show({ status: 'FUNDED', remainingSeconds: 0 });
      expect(text()).toContain('Cerró el');
      expect(text()).not.toContain('antes del cierre');
    });

    it('keeps a cancelled goal as cancelled once its scheduled date has passed', () => {
      vi.setSystemTime(new Date(Date.UTC(2026, 10, 25, 12, 0, 0)));
      show({ status: 'CANCELLED', remainingSeconds: 0 });
      expect(text()).toContain('Se canceló');
      expect(text()).not.toContain('Cerró el');
      expect(text()).not.toContain('antes del cierre');
    });
  });

  describe('settlement live refresh', () => {
    beforeEach(() => {
      vi.useFakeTimers();
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    it('polls an OPEN goal every 5000 ms', () => {
      show({ status: 'DRAFT' });
      show({ status: 'OPEN' });
      reload.mockClear();

      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).not.toHaveBeenCalled();

      vi.advanceTimersByTime(GOAL_DETAIL_POLL_MS - GOAL_SETTLING_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(1);
    });

    it('polls the goal every 2000 ms while in settlement status', () => {
      show({ status: 'SETTLING' });
      reload.mockClear();

      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(1);

      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(2);
    });

    it('switches to 2000 ms polling when transitioning from OPEN to SETTLING', () => {
      show({ status: 'OPEN' });
      reload.mockClear();

      // In OPEN, nothing happens at 2000 ms
      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).not.toHaveBeenCalled();

      // Transition to SETTLING
      show({ status: 'SETTLING' });
      reload.mockClear();

      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(1);
    });

    it('skips a poll tick while a reload is in flight', () => {
      show({ status: 'SETTLING' });
      reload.mockClear();

      loading.set(true);
      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).not.toHaveBeenCalled();

      loading.set(false);
      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(1);
    });

    it('stops polling once the goal reaches a terminal status (FUNDED)', () => {
      show({ status: 'SETTLING' });
      reload.mockClear();

      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(1);
      reload.mockClear();

      show({ status: 'FUNDED' });
      vi.advanceTimersByTime(GOAL_SETTLING_POLL_MS * 3);
      expect(reload).not.toHaveBeenCalled();
    });

    it('triggers immediate balance refresh when a viewed goal reaches terminal state', () => {
      show({ status: 'SETTLING' });
      reloadAccount.mockClear();

      show({ status: 'FUNDED' });
      expect(reloadAccount).toHaveBeenCalledTimes(1);
    });

    it('does not refresh the balance for a goal that is already terminal when it loads', () => {
      fixture.destroy();
      value.set({ ...baseGoal, status: 'FUNDED' });
      fixture = TestBed.createComponent(GoalDetailStudentPageComponent);
      fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
      fixture.componentRef.setInput('goalId', '11');
      fixture.detectChanges();

      expect(reloadAccount).not.toHaveBeenCalled();
    });
  });

  describe('QA fixes (A18, R18, R21)', () => {
    it('shows "<1%" when confirmed > 0 rounds to 0% (A18)', () => {
      show({ confirmedAmount: 134, targetAmount: 676767, progressPercent: 0 });
      expect(text()).toContain('<1%');
    });

    it('shows the friendly not-found state for a non-numeric goalId like "abc" without calling the backend (R18)', () => {
      fixture.destroy();
      fixture = TestBed.createComponent(GoalDetailStudentPageComponent);
      fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
      fixture.componentRef.setInput('goalId', 'abc');
      fixture.detectChanges();

      expect(native().querySelector('generic-empty-state')?.textContent).toContain(
        'No encontramos esta meta',
      );
      expect(native().querySelector('app-error-state')).toBeNull();
    });

    it('disables the confirm button synchronously on the first click before detectChanges (R21)', () => {
      show({ myContribution: { ...baseGoal.myContribution, pendingAmount: 0 } });
      const input = native().querySelector<HTMLInputElement>('app-goal-contribution-form input')!;
      input.value = '60';
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
      const formButton = (): HTMLButtonElement | null =>
        native().querySelector<HTMLButtonElement>(
          'app-goal-contribution-form generic-button[type="submit"] button',
        );
      formButton()?.click();
      fixture.detectChanges();

      native()
        .querySelector('[role="alertdialog"]')
        ?.querySelectorAll<HTMLButtonElement>('generic-button button')[1]
        .click();

      // Without calling fixture.detectChanges(), the Aportar button is already disabled.
      expect(formButton()?.disabled).toBe(true);
      expect(contribute).toHaveBeenCalledTimes(1);
    });
  });
});
