import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import type { StudentCreditPosition } from '../../data-access/credit-economy-v2.models';
import {
  FIXTURE_ORDER,
  MANAGED_FROZEN_POSITION,
  MANAGED_WITHDRAWN_POSITION,
  MODELESS_POSITION,
  TRACKING_POSITION,
} from '../../testing/credit-economy-v2.fixtures';
import {
  StudentCreditEconomyComponent,
  canRefreshCreditEconomy,
} from './student-credit-economy.component';

/** The wire payload as the screens receive it, after the global camelCase interceptor. */
function camel(wire: unknown): StudentCreditPosition {
  return transformKeys(wire, snakeToCamel) as StudentCreditPosition;
}

function failure(status: number, code?: string): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: code ? { code, status } : null });
}

describe('StudentCreditEconomyComponent', () => {
  let fixture: ReturnType<typeof TestBed.createComponent<StudentCreditEconomyComponent>>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [StudentCreditEconomyComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(StudentCreditEconomyComponent);
    fixture.componentRef.setInput('description', 'Descripción');
  });

  function show(inputs: Record<string, unknown>): HTMLElement {
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders nothing in TRACKING, without a mode or while nothing was read', () => {
    expect(show({ position: undefined }).textContent?.trim()).toBe('');
    expect(show({ position: camel(TRACKING_POSITION) }).textContent?.trim()).toBe('');
    expect(show({ position: camel(MODELESS_POSITION) }).textContent?.trim()).toBe('');
  });

  it('shows spendable and accounting apart, with the frozen rights outside reservations', () => {
    const host = show({ position: camel(MANAGED_FROZEN_POSITION) });
    const text = host.textContent ?? '';
    expect(text).toContain('Origen de los créditos');
    expect(text).toContain('Disponible para usar');
    expect(text).toContain('Saldo contable');
    expect(text).toContain('Congelados (fuera de reservas)');
    expect(text).toContain(
      'Parte de los créditos está restringida: El respaldo dejó de ser válido',
    );
    const stats = [...host.querySelectorAll('app-credit-amount')].map(
      stat => stat.textContent ?? '',
    );
    expect(stats[0]).toContain('20.000');
    expect(stats[1]).toContain('100.000');
  });

  it('groups the breakdown by funding and acquisition, each row with its own backing', () => {
    const host = show({ position: camel(MANAGED_FROZEN_POSITION) });
    const groups = [...host.querySelectorAll('.group h4')].map(head => head.textContent?.trim());
    expect(groups).toEqual([
      'Institucional · Gratuito',
      'Docente · Gratuito',
      'Docente · Compra directa',
    ]);
    const frozen = host.querySelectorAll('.group')[1].textContent ?? '';
    expect(frozen).toContain('Congelado');
    expect(frozen).toContain('El respaldo dejó de ser válido');
    expect(frozen).toContain('Restringido desde');
  });

  it('keeps each purchase as delivered, withdrawn and remaining, linking only when given', () => {
    let host = show({ position: camel(MANAGED_WITHDRAWN_POSITION) });
    const purchase = host.querySelector('.purchases li')?.textContent ?? '';
    expect(purchase).toContain(`Orden ${FIXTURE_ORDER}`);
    expect(purchase).toContain('Retirada después de la entrega');
    expect(purchase).toContain('Entregados');
    expect(purchase).toContain('Restantes');
    expect(host.querySelector('a')).toBeNull();
    expect(host.textContent).not.toMatch(/reembols|refund/i);

    host = show({ marketLink: ['/courses', 'c1', 'market'] });
    expect(host.querySelector('a')?.getAttribute('href')).toBe('/courses/c1/market');
  });

  it('says a spendable balance it could not read is not available, never zero', () => {
    const position = camel(MANAGED_FROZEN_POSITION);
    const host = show({
      position: { ...position, balance: { ...position.balance, usable: 'n/a' } },
    });
    expect(host.textContent).toContain('no lo tomes como cero');
  });

  it('shows nothing for a disabled or denied economy and offers a retry for other failures', () => {
    let host = show({ error: failure(404, 'ROUTE_NOT_FOUND') });
    expect(host.textContent?.trim()).toBe('');
    expect(host.querySelector('generic-button')).toBeNull();

    // A denial or a lost session is said, without a retry that would not help.
    host = show({ error: failure(403) });
    expect(host.textContent).toContain('no tiene acceso al detalle por origen');
    expect(host.querySelector('generic-button')).toBeNull();
    host = show({ error: failure(401) });
    expect(host.textContent).toContain('Tu sesión venció');

    host = show({ error: failure(503) });
    expect(host.textContent).toContain('No pudimos leer el detalle por origen');
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);
    host.querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(retried).toBe(1);
  });

  it('only reads again a failure that may pass', () => {
    expect(canRefreshCreditEconomy(undefined)).toBe(true);
    expect(canRefreshCreditEconomy(failure(500))).toBe(true);
    expect(canRefreshCreditEconomy(failure(0))).toBe(true);
    expect(canRefreshCreditEconomy(failure(401))).toBe(false);
    expect(canRefreshCreditEconomy(failure(403))).toBe(false);
    expect(canRefreshCreditEconomy(failure(404, 'ROUTE_NOT_FOUND'))).toBe(false);
    expect(canRefreshCreditEconomy(failure(404, 'credit_resource_not_found'))).toBe(false);
    // A 404 without the contract code may come from a proxy: it can pass, so it is read again.
    expect(canRefreshCreditEconomy(failure(404))).toBe(true);
  });
});
