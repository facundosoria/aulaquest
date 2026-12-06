import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../../core/services/toast.service';
import {
  GLOBAL_SCOPE,
  LlmScope,
  MINE_SCOPE,
} from '../../../09-llm-providers/data-access/llm-provider.models';
import {
  CredentialFunds,
  KeyFundsMovementKind,
  ProviderFundsRequest,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { KeyFundsDrawerComponent, KeyFundsTarget } from './key-funds-drawer.component';

type ChangeKeyFunds = (
  scope: LlmScope,
  credentialId: string,
  kind: KeyFundsMovementKind,
  body: ProviderFundsRequest,
  idempotencyKey: string,
) => Observable<CredentialFunds>;

const KEY: KeyFundsTarget = {
  scope: MINE_SCOPE,
  credentialId: '11111111-1111-4111-8111-111111111111',
  displayName: 'Mi Groq',
  funds: {
    fundedUsd: '20.0000',
    consumedUsd: '4.5000',
    remainingUsd: '15.5000',
    since: '2026-10-01T10:00:00Z',
    lastMovement: { kind: 'SET', amountUsd: '20.0000', by: 'u-1', at: '2026-10-01T10:00:00Z' },
  },
};

const UPDATED: CredentialFunds = {
  ...KEY.funds!,
  credentialId: KEY.credentialId,
  providerKey: 'openai-compatible',
  displayName: KEY.displayName,
  scope: 'USER',
  courseCohortId: null,
  fundedUsd: '30.0000',
  remainingUsd: '25.5000',
};

describe('KeyFundsDrawerComponent', () => {
  let fixture: ComponentFixture<KeyFundsDrawerComponent>;
  let component: KeyFundsDrawerComponent;
  let changeKeyFunds: ReturnType<typeof vi.fn<ChangeKeyFunds>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    changeKeyFunds = vi.fn<ChangeKeyFunds>();
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [KeyFundsDrawerComponent],
      providers: [
        provideSpanishI18n(),
        { provide: AiConsumptionService, useValue: { changeKeyFunds } },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(KeyFundsDrawerComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  const fill = (amount: string, reason: string): void => {
    component.amount.set(amount);
    component.reason.set(reason);
  };

  it('openFor_topUp_startsEmptyAndShowsTheCurrentBalance', () => {
    component.openFor(KEY, 'TOP_UP');
    fixture.detectChanges();

    const text = document.body.textContent ?? '';
    expect(component.open()).toBe(true);
    expect(component.amount()).toBe('');
    expect(text).toContain('Agregar saldo — Mi Groq');
    expect(text).toContain('Monto a agregar (USD)');
    expect(text).toMatch(/Saldo aproximado: US\$\s?15,50/);
  });

  it('openFor_correct_asksForTheBalanceTheKeyHasNow', () => {
    component.openFor(KEY, 'SET');
    fixture.detectChanges();

    const text = document.body.textContent ?? '';
    expect(text).toContain('Corregir saldo — Mi Groq');
    expect(text).toContain('Saldo actual de la key (USD)');
    // The explanation is not a line under the title: it opens from the (i) of the balance block.
    expect(text).not.toContain('el consumo se cuenta desde este momento');
    document.body
      .querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup="dialog"]')
      ?.click();
    fixture.detectChanges();
    expect(document.body.textContent).toContain('el consumo se cuenta desde este momento');
  });

  it('aKeyNeverLoaded_keepsTheExplanationAsSubtitleBecauseThereIsNoBalanceBlockForTheInfoButton', () => {
    component.openFor({ ...KEY, funds: null }, 'TOP_UP');
    fixture.detectChanges();

    expect(document.body.textContent).toContain('Suma un monto al saldo de la key');
  });

  it('theReasonGrowsWithTheText_noHandleNoScrollBar_andStopsAtTheLimit', async () => {
    component.openFor(KEY, 'TOP_UP');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const area = document.body.querySelector<HTMLTextAreaElement>('generic-textarea textarea')!;
    expect(area.getAttribute('rows')).toBe('3');
    expect(getComputedStyle(area).resize).toBe('none');
    // It grows (the directive hides the bar) and the 500 characters are its cap.
    expect(area.style.overflowY).toBe('hidden');
    expect(area.maxLength).toBe(500);
  });

  it('theSummaryShowsOnlyTheBalance_andTheRestIsInTheInfoButton', () => {
    component.openFor(KEY, 'TOP_UP');
    fixture.detectChanges();

    const summary = document.body.querySelector('.current-summary')?.textContent ?? '';
    expect(summary).toMatch(/Saldo aproximado: US\$\s?15,50/);
    expect(summary).not.toContain('Cargado');
    expect(summary).not.toContain('Consumido');

    document.body
      .querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup="dialog"]')
      ?.click();
    fixture.detectChanges();
    expect(document.body.textContent).toMatch(/Cargado: US\$\s?20,00/);
    expect(document.body.textContent).toMatch(/Consumido desde la última corrección: US\$\s?4,50/);
  });

  it('whenAdding_previewsWhatTheBalanceWillBe_onceTheAmountIsValid', () => {
    component.openFor(KEY, 'TOP_UP');
    fixture.detectChanges();
    expect(document.body.querySelector('.preview')).toBeNull();

    component.amount.set('10');
    fixture.detectChanges();
    expect(document.body.querySelector('.preview')?.textContent).toMatch(/Quedará en US\$\s?25,50/);

    component.amount.set('abc');
    fixture.detectChanges();
    expect(document.body.querySelector('.preview')).toBeNull();
  });

  it('whenCorrecting_previewsTheDifferenceWithTheEstimate_signed', () => {
    component.openFor(KEY, 'SET');
    fixture.detectChanges();

    component.amount.set('14');
    fixture.detectChanges();
    expect(document.body.querySelector('.preview')?.textContent).toMatch(
      /Diferencia con el estimado: -US\$\s?1,50/,
    );

    component.amount.set('16');
    fixture.detectChanges();
    expect(document.body.querySelector('.preview')?.textContent).toMatch(
      /Diferencia con el estimado: \+US\$\s?0,50/,
    );
  });

  it('aKeyNeverLoaded_hasNoPreviewBecauseThereIsNoBalanceToStartFrom', () => {
    component.openFor({ ...KEY, funds: null }, 'TOP_UP');
    component.amount.set('10');
    fixture.detectChanges();

    expect(document.body.querySelector('.preview')).toBeNull();
  });

  it('openFor_aKeyNeverLoaded_hasNoSummaryToShow', () => {
    component.openFor({ ...KEY, funds: null }, 'TOP_UP');
    fixture.detectChanges();

    expect(document.body.querySelector('.current-summary')).toBeNull();
  });

  it('submit_topUp_postsTheAmountWithAnIdempotencyKeyAndCloses', () => {
    // GIVEN
    changeKeyFunds.mockReturnValue(of(UPDATED));
    const emitted: CredentialFunds[] = [];
    component.fundsUpdated.subscribe(value => emitted.push(value));
    component.openFor(KEY, 'TOP_UP');
    fill('10', 'Recarga de octubre');

    // WHEN
    component.submit();

    // THEN
    const [scope, id, kind, body, key] = changeKeyFunds.mock.calls[0];
    expect(scope).toBe(MINE_SCOPE);
    expect(id).toBe(KEY.credentialId);
    expect(kind).toBe('TOP_UP');
    expect(body).toEqual({ amountUsd: '10', reason: 'Recarga de octubre' });
    expect(key).toMatch(/^[0-9a-f-]{36}$/);
    expect(toast.success).toHaveBeenCalledWith('Se agregó saldo a Mi Groq.');
    expect(emitted).toEqual([UPDATED]);
    expect(component.open()).toBe(false);
  });

  it('submit_correction_sendsASetToTheScopeOfTheKey', () => {
    changeKeyFunds.mockReturnValue(of(UPDATED));
    component.openFor({ ...KEY, scope: GLOBAL_SCOPE }, 'SET');
    fill('12.5', 'Lo que muestra el panel de Groq');

    component.submit();

    expect(changeKeyFunds.mock.calls[0][0]).toBe(GLOBAL_SCOPE);
    expect(changeKeyFunds.mock.calls[0][2]).toBe('SET');
    expect(toast.success).toHaveBeenCalledWith('Se corrigió el saldo de Mi Groq.');
  });

  it('submit_aCorrectionToZero_isAllowed', () => {
    changeKeyFunds.mockReturnValue(of(UPDATED));
    component.openFor(KEY, 'SET');
    fill('0', 'La cuenta quedó en cero');

    component.submit();

    expect(changeKeyFunds).toHaveBeenCalled();
  });

  it('submit_aTopUpOfZero_isRefusedUnderTheAmount', () => {
    component.openFor(KEY, 'TOP_UP');
    fill('0.00', 'Nada');

    component.submit();

    expect(component.amountError()).toContain('mayor que cero');
    expect(changeKeyFunds).not.toHaveBeenCalled();
  });

  it.each([
    ['', 'Motivo', 'obligatorio'],
    ['abc', 'Motivo', 'positivo'],
  ])('submit_amount_%s_isRefused', (amount, reason, message) => {
    component.openFor(KEY, 'TOP_UP');
    fill(amount, reason);

    component.submit();

    expect(component.amountError()).toContain(message);
    expect(changeKeyFunds).not.toHaveBeenCalled();
  });

  it('submit_withoutAReasonOrWithATooLongOne_isRefused', () => {
    component.openFor(KEY, 'TOP_UP');
    fill('5', '');
    component.submit();
    expect(component.reasonError()).toContain('obligatorio');

    fill('5', 'a'.repeat(501));
    component.submit();
    expect(component.reasonError()).toContain('500');
    expect(changeKeyFunds).not.toHaveBeenCalled();
  });

  it('submit_amountRefusedByTheService_showsItUnderTheAmount', () => {
    changeKeyFunds.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: { error: 'invalid_parameter', parameter: 'amount_usd' },
          }),
      ),
    );
    component.openFor(KEY, 'TOP_UP');
    fill('5', 'Recarga');

    component.submit();

    expect(component.amountError()).not.toBe('');
    expect(component.generalError()).toBe('');
    expect(component.isSubmitting()).toBe(false);
  });

  it('submit_retriedAfterAFailure_reusesTheKeyAndANewBodyGetsANewOne', () => {
    changeKeyFunds.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    component.openFor(KEY, 'TOP_UP');
    fill('5', 'Recarga');

    component.submit();
    component.submit();
    fill('6', 'Recarga');
    component.submit();

    const keys = changeKeyFunds.mock.calls.map(call => call[4]);
    expect(keys[1]).toBe(keys[0]);
    expect(keys[2]).not.toBe(keys[0]);
    expect(component.generalError()).not.toBe('');
  });

  it('openFor_anotherKindOnTheSameKey_isANewOperation', () => {
    changeKeyFunds.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    component.openFor(KEY, 'TOP_UP');
    fill('5', 'Igual');
    component.submit();

    component.openFor(KEY, 'SET');
    fill('5', 'Igual');
    component.submit();

    const keys = changeKeyFunds.mock.calls.map(call => call[4]);
    expect(keys[1]).not.toBe(keys[0]);
  });

  it('submit_503WithRetryAfter_locksTheFormForThatLong', () => {
    vi.useFakeTimers();
    try {
      changeKeyFunds.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 503,
              error: { error: 'dependency_unavailable', retryAfter: 2 },
            }),
        ),
      );
      component.openFor(KEY, 'TOP_UP');
      fill('5', 'Recarga');
      component.submit();
      expect(component.retryLocked()).toBe(true);

      changeKeyFunds.mockClear();
      component.submit();
      expect(changeKeyFunds).not.toHaveBeenCalled();

      vi.advanceTimersByTime(2000);
      expect(component.retryLocked()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('close_emitsClosed', () => {
    const closed = vi.fn();
    component.closed.subscribe(closed);
    component.openFor(KEY, 'TOP_UP');

    component.onOpenChange(false);

    expect(component.open()).toBe(false);
    expect(closed).toHaveBeenCalled();
  });
});
