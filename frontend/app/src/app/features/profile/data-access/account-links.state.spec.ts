import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, Subject, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { ToastService } from '../../../core/services/toast.service';
import { AccountLinksState } from './account-links.state';
import { ProfileService } from './profile.service';

describe('AccountLinksState', () => {
  /** Runs the effects and waits for the reads that already have an answer. */
  async function settle(): Promise<void> {
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
  }

  function setup(me: () => Observable<unknown>): {
    state: AccountLinksState;
    warning: ReturnType<typeof vi.fn>;
    read: ReturnType<typeof vi.fn>;
  } {
    const warning = vi.fn();
    const read = vi.fn((_options?: { quiet?: boolean }): Observable<unknown> => me());
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ToastService, useValue: { warning } },
        { provide: ProfileService, useValue: { me: read } },
      ],
    });
    return { state: TestBed.inject(AccountLinksState), warning, read };
  }

  it('does not read the profile just because someone injected it', async () => {
    const { read } = setup(() => of({}));

    await settle();

    expect(read).not.toHaveBeenCalled();
  });

  it('keeps what it had and warns when the profile cannot be read again', async () => {
    const { state, warning, read } = setup(() => throwError(() => new Error('down')));
    state.secondaryEmail.set('old@example.com');

    state.reload();
    await settle();

    expect(state.secondaryEmail()).toBe('old@example.com');
    expect(warning).toHaveBeenCalledOnce();
    expect(warning).toHaveBeenCalledWith(expect.stringContaining('Recargá la página'));
    // Its own warning replaces the interceptor's generic toast, so the person does not get two.
    expect(read).toHaveBeenCalledWith({ quiet: true });
  });

  it('reads the links of the account without warning', async () => {
    const { state, warning } = setup(() =>
      of({
        secondaryEmail: 'b@example.com',
        secondaryEmailVerified: true,
        googleLinked: true,
        googleEmail: 'usuario110@example.com',
      }),
    );

    state.reload();
    await settle();

    expect(state.secondaryEmail()).toBe('b@example.com');
    expect(state.secondaryVerified()).toBe(true);
    expect(state.googleLinked()).toBe(true);
    expect(state.googleEmail()).toBe('usuario110@example.com');
    expect(warning).not.toHaveBeenCalled();
  });

  it('drops a read still in flight for the newer one', async () => {
    const answers: Subject<unknown>[] = [];
    const { state } = setup(() => {
      const answer = new Subject<unknown>();
      answers.push(answer);
      return answer;
    });

    // Unanswered reads keep the app unstable, so only the effects run here.
    state.reload();
    TestBed.tick();
    state.reload();
    TestBed.tick();

    expect(answers).toHaveLength(2);
    expect(answers[0].observed).toBe(false);
    answers[1].next({ secondaryEmail: 'new@example.com' });
    await settle();
    expect(state.secondaryEmail()).toBe('new@example.com');
  });

  it('shows a profile read by the page without a request of its own', async () => {
    const { state, read } = setup(() => of({}));

    state.seed({
      secondaryEmail: 'b@example.com',
      secondaryEmailVerified: false,
      googleLinked: true,
      googleEmail: 'usuario110@example.com',
    } as never);
    await settle();

    expect(read).not.toHaveBeenCalled();
    expect(state.secondaryEmail()).toBe('b@example.com');
    expect(state.secondaryVerified()).toBe(false);
    expect(state.googleLinked()).toBe(true);
    expect(state.googleEmail()).toBe('usuario110@example.com');
  });

  it('keeps the seeded profile when a later read fails', async () => {
    const { state, warning } = setup(() => throwError(() => new Error('down')));
    state.seed({ secondaryEmail: 'b@example.com', googleLinked: true } as never);

    state.reload();
    await settle();

    expect(state.secondaryEmail()).toBe('b@example.com');
    expect(state.googleLinked()).toBe(true);
    expect(warning).toHaveBeenCalledOnce();
  });

  it('keeps an answer set by a card while the read that confirms it is pending', async () => {
    const answer = new Subject<unknown>();
    const { state } = setup(() => answer);
    state.secondaryEmail.set('old@example.com');

    state.reload();
    TestBed.tick();
    state.secondaryEmail.set(null);

    expect(state.secondaryEmail()).toBeNull();
    answer.next({ secondaryEmail: null });
    await settle();
    expect(state.secondaryEmail()).toBeNull();
  });

  it('knows that Google is linked with the main e-mail, whatever the letter case', () => {
    const { state } = setup(() => of({}));

    state.seed({
      email: 'usuario17@example.com',
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    } as never);

    expect(state.googleOnMainEmail()).toBe(true);
  });

  it('does not take Google for the main e-mail when it is another address or not linked', () => {
    const { state } = setup(() => of({}));

    state.seed({
      email: 'usuario17@example.com',
      googleLinked: true,
      googleEmail: 'usuario111@example.com',
    } as never);
    expect(state.googleOnMainEmail()).toBe(false);

    state.seed({ email: 'usuario17@example.com', googleLinked: false, googleEmail: null } as never);
    expect(state.googleOnMainEmail()).toBe(false);
  });
});
