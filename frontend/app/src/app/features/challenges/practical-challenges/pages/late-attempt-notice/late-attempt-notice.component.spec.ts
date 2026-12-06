import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import { LateAttemptNoticeComponent } from './late-attempt-notice.component';

const deferred = <T>(): { promise: Promise<T>; resolve: (value: T) => void } => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};

describe('LateAttemptNoticeComponent', () => {
  let fixture: ComponentFixture<LateAttemptNoticeComponent>;
  let handoff: PracticalLaunchHandoff;
  let navigate: ReturnType<typeof vi.fn>;

  const query = (selector: string): HTMLElement | null =>
    elementOf(fixture).querySelector(selector);

  const settle = async (): Promise<void> => {
    await Promise.resolve();
    await Promise.resolve();
    fixture.detectChanges();
  };

  beforeEach(() => {
    navigate = vi.fn().mockResolvedValue(true);
    TestBed.configureTestingModule({
      imports: [LateAttemptNoticeComponent],
      providers: [provideSpanishI18n(), { provide: Router, useValue: { navigate } }],
    });
    handoff = TestBed.inject(PracticalLaunchHandoff);
    fixture = TestBed.createComponent(LateAttemptNoticeComponent);
    fixture.detectChanges();
  });

  it('renders nothing while no attempt arrived late', () => {
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('announces a late attempt in a live region without taking the focus', () => {
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'chal-1' } });
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Tu intento se abrió');
    expect(query('[data-testid="late-attempt-notice"] [role="status"]')).not.toBeNull();
    expect(elementOf(fixture).contains(document.activeElement)).toBe(false);
  });

  it('puts the ghost dismiss before the primary open', () => {
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'chal-1' } });
    fixture.detectChanges();

    const buttons = Array.from(
      elementOf(fixture).querySelectorAll<HTMLElement>('[data-testid^="late-attempt-"] button'),
    );

    expect(buttons.map(button => button.textContent?.trim())).toEqual([
      'Cerrar aviso',
      'Abrir el intento',
    ]);
    expect(buttons[0].classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons[1].classList.contains('tpi-btn-primary')).toBe(true);
  });

  it('opens the attempt page on demand and asks for the code once', async () => {
    handoff.announceLate({
      attemptId: 'att-1',
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1' },
    });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'att-1'], {
      queryParams: { desafioId: 'chal-1', alumnoId: 'stu-1' },
    });
    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('keeps the notice and does not spend the code request when navigation is refused', async () => {
    navigate.mockResolvedValue(false);
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'chal-1' } });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    navigate.mockResolvedValue(true);
    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(navigate).toHaveBeenCalledTimes(2);
    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('keeps the notice and does not spend the code request when navigation rejects', async () => {
    navigate.mockRejectedValue(new Error('guard refused'));
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'chal-1' } });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    navigate.mockResolvedValue(true);
    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('does not arm the code request while the navigation is still pending', async () => {
    const pendingNavigation = deferred<boolean>();
    navigate.mockReturnValue(pendingNavigation.promise);
    handoff.announceLate({ attemptId: 'att-1', queryParams: {} });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();

    // The destination page may already be created while the router is still deciding; spending
    // the request now would send a real pairing-code POST for a navigation that may still fail.
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    pendingNavigation.resolve(false);
    await settle();

    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    navigate.mockResolvedValue(true);
    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('ignores a double click and navigates once', async () => {
    const pendingNavigation = deferred<boolean>();
    navigate.mockReturnValue(pendingNavigation.promise);
    handoff.announceLate({ attemptId: 'att-1', queryParams: {} });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    query('[data-testid="late-attempt-open"] button')?.click();
    expect(navigate).toHaveBeenCalledTimes(1);

    pendingNavigation.resolve(true);
    await settle();

    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('keeps the other late attempts when one is opened', async () => {
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'chal-1' } });
    handoff.announceLate({ attemptId: 'att-2', queryParams: { desafioId: 'chal-2' } });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();
    fixture.detectChanges();

    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(handoff.consumeCodeRequest('att-2')).toBe(false);
    expect(textOf(fixture)).toContain('Tu intento se abrió');
    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();

    query('[data-testid="late-attempt-open"] button')?.click();
    await settle();

    expect(navigate).toHaveBeenLastCalledWith(['/challenges/practical/attempts', 'att-2'], {
      queryParams: { desafioId: 'chal-2' },
    });
    expect(handoff.consumeCodeRequest('att-2')).toBe(true);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('does not give the next student the code request of a navigation still in flight', async () => {
    const pendingNavigation = deferred<boolean>();
    navigate.mockReturnValue(pendingNavigation.promise);
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    handoff.bindSession('stu-2');
    pendingNavigation.resolve(true);
    await settle();

    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();

    handoff.bindSession('stu-1');
    fixture.detectChanges();

    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();
  });

  it('does not consume the notice when a stale navigation succeeds after the same student returns', async () => {
    const pendingNavigation = deferred<boolean>();
    navigate.mockReturnValue(pendingNavigation.promise);
    handoff.bindSession('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    handoff.bindSession(null);
    handoff.bindSession('stu-1');
    pendingNavigation.resolve(true);
    await settle();

    expect(handoff.lateAttempt()?.attemptId).toBe('att-1');
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();
  });

  it('can be dismissed without opening anything', () => {
    handoff.announceLate({ attemptId: 'att-1', queryParams: {} });
    fixture.detectChanges();

    query('[data-testid="late-attempt-dismiss"] button')?.click();
    fixture.detectChanges();

    expect(navigate).not.toHaveBeenCalled();
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });

  it('disables both actions while a navigation is in flight', async () => {
    const pendingNavigation = deferred<boolean>();
    navigate.mockReturnValue(pendingNavigation.promise);
    handoff.announceLate({ attemptId: 'att-1', queryParams: {} });
    fixture.detectChanges();

    query('[data-testid="late-attempt-open"] button')?.click();
    fixture.detectChanges();

    const openButton = query(
      '[data-testid="late-attempt-open"] button',
    ) as HTMLButtonElement | null;
    const dismissButton = query(
      '[data-testid="late-attempt-dismiss"] button',
    ) as HTMLButtonElement | null;
    expect(openButton?.disabled).toBe(true);
    expect(dismissButton?.disabled).toBe(true);

    dismissButton?.click();
    fixture.detectChanges();

    expect(query('[data-testid="late-attempt-notice"]')).not.toBeNull();

    pendingNavigation.resolve(true);
    await settle();

    expect(query('[data-testid="late-attempt-notice"]')).toBeNull();
  });
});
