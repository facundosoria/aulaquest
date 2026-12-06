import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { GitCredential } from '../../data-access/git-credentials.models';
import { GitCredentialItemComponent } from './git-credential-item.component';

const i18n = spanishI18n();

function credential(overrides: Partial<GitCredential> = {}): GitCredential {
  return {
    authorizationId: 'auth-1',
    deviceLabel: 'Notebook personal',
    tokenPrefix: 'abcdef',
    challengeId: 'challenge-1',
    challengeTitle: 'Desafío práctico',
    challengeAccessible: true,
    group: null,
    accessMode: 'READ_WRITE',
    status: 'ACTIVE',
    createdAt: '2026-11-01T14:00:00Z',
    lastUsedAt: null,
    expiresAt: null,
    revokedAt: null,
    historyComplete: true,
    ...overrides,
  };
}

describe('GitCredentialItemComponent challenge link', () => {
  let fixture: ComponentFixture<GitCredentialItemComponent>;

  function render(item: GitCredential, challengeHref: string | null): HTMLElement {
    TestBed.configureTestingModule({
      imports: [GitCredentialItemComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(GitCredentialItemComponent);
    fixture.componentRef.setInput('credential', item);
    fixture.componentRef.setInput('challengeHref', challengeHref);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('uses the alternative label when the accessible challenge has no title', () => {
    const host = render(
      credential({ challengeTitle: null }),
      '/o/tup/challenges/practical/edit/challenge-1',
    );

    const link = host.querySelector('a');
    expect(link?.textContent?.trim()).toBe(
      i18n.t('profile.gitCredentials.credential.openChallenge'),
    );
    expect(link?.getAttribute('href')).toBe('/o/tup/challenges/practical/edit/challenge-1');
    expect(host.textContent).not.toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });

  it('hides the title and link when the challenge is inaccessible despite inconsistent data', () => {
    const host = render(
      credential({ challengeAccessible: false, challengeTitle: 'Inconsistent title' }),
      '/o/tup/challenges/practical/edit/challenge-1',
    );

    expect(host.textContent).not.toContain('Inconsistent title');
    expect(host.querySelector('a')).toBeNull();
    expect(host.textContent).toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });
});
