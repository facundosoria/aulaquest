import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeDeliverySignComponent, DeliveryPhase } from './arcade-delivery-sign.component';

describe.each([false, true])('ArcadeDeliverySignComponent desert=%s', desert => {
  let fixture: ComponentFixture<ArcadeDeliverySignComponent>;

  function render(phase: DeliveryPhase, pendingCount = 0, noneAnswered = false): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(ArcadeDeliverySignComponent);
    fixture.componentRef.setInput('phase', phase);
    fixture.componentRef.setInput('themedActions', desert);
    fixture.componentRef.setInput('pendingCount', pendingCount);
    fixture.componentRef.setInput('noneAnswered', noneAnswered);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('asks as an alertdialog with the two ways out', () => {
    const host = render('confirm');

    expect(host.getAttribute('role')).toBe('alertdialog');
    expect(host.querySelectorAll('button').length).toBe(2);
    let cancelled = 0;
    let confirmed = 0;
    fixture.componentInstance.dismissed.subscribe(() => cancelled++);
    fixture.componentInstance.confirm.subscribe(() => confirmed++);
    host.querySelector<HTMLButtonElement>('.secondary')!.click();
    host.querySelector<HTMLButtonElement>('.sign-button:not(.secondary)')!.click();
    expect(cancelled).toBe(1);
    expect(confirmed).toBe(1);
  });

  it('warns about the unanswered questions and changes the confirm button', () => {
    const host = render('confirm', 2);

    expect(host.querySelector('.sign-warning')).not.toBeNull();
    expect(host.textContent).toContain('Entregar as');
  });

  it('says no question is answered and offers "Entregar igual" when none is (H-59)', () => {
    const host = render('confirm', 2, true);

    expect(host.querySelector('.sign-warning')?.textContent).toContain(
      'No respondiste ninguna pregunta',
    );
    expect(host.textContent).not.toContain('Te faltan');
    expect(host.textContent).toContain('Entregar igual');
  });

  it('says the attempt is on its way, with no buttons', () => {
    const host = render('sending');

    expect(host.getAttribute('role')).toBe('status');
    expect(host.querySelector('.plane')).not.toBeNull();
    expect(host.querySelector('button')).toBeNull();
  });

  it.each(['confirm', 'sending', 'sent'] as const)(
    'titles the %s phase in words, never with a key',
    phase => {
      const title = render(phase).querySelector('.sign-title')?.textContent?.trim() ?? '';

      expect(title).not.toBe('');
      expect(title).not.toMatch(/^[a-z]+(\.[A-Za-z]+)+$/);
    },
  );

  it('shows the tick and offers the result once it was sent', () => {
    const host = render('sent');
    let seen = 0;
    fixture.componentInstance.seeResult.subscribe(() => seen++);

    expect(host.querySelector('app-sent-check')).not.toBeNull();
    host.querySelector<HTMLButtonElement>('button')?.click();

    expect(seen).toBe(1);
  });
});
