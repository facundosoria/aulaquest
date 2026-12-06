import { provideRouter, Router } from '@angular/router';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';

import { EvidenceEntryLinkComponent } from './evidence-entry-link.component';

/**
 * The teacher entry point of DSH-001: only a caller with `viewAttemptEvidence`
 * sees the link. Hiding it is UX, not authorization — the backend enforces
 * TML-021 — but a student must never be offered an entry that would 403.
 */
describe('EvidenceEntryLinkComponent', () => {
  let fixture: ComponentFixture<EvidenceEntryLinkComponent>;

  const configure = (role: 'PROFESSOR' | 'STUDENT'): void => {
    TestBed.configureTestingModule({
      imports: [EvidenceEntryLinkComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    });
    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));
    fixture = TestBed.createComponent(EvidenceEntryLinkComponent);
    fixture.componentRef.setInput('intentoId', 'intento-1');
    fixture.componentRef.setInput('challengeId', 'desafio-1');
    fixture.componentRef.setInput('cohortId', 'cohorte-1');
    fixture.detectChanges();
  };

  afterEach(() => TestBed.resetTestingModule());

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('shows one accessible evidence navigation control to a professor', () => {
    configure('PROFESSOR');

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelectorAll('button').length).toBe(1);
    expect(host.querySelector('a')).toBeNull();
    expect(host.querySelector('button')?.textContent?.trim()).toBe('Ver entrega');
    expect(host.querySelector('button')?.hasAttribute('aria-label')).toBe(false);
  });

  it('never shows the evidence navigation control to a student', () => {
    configure('STUDENT');

    expect(text()).not.toContain('Ver entrega');
  });

  it('navigates to the teacher review with the challenge and cohort as query params', () => {
    configure('PROFESSOR');

    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const control = (fixture.nativeElement as HTMLElement).querySelector('button');
    control?.click();

    expect(navigate).toHaveBeenCalledWith(
      ['/challenges/practical/attempts', 'intento-1', 'review'],
      { queryParams: { challengeId: 'desafio-1', cohortId: 'cohorte-1' } },
    );
  });

  it('names the student in the accessible name when an optional label is given', () => {
    configure('PROFESSOR');
    fixture.componentRef.setInput('label', 'Test Student');
    fixture.detectChanges();

    const control = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(control?.textContent?.trim()).toBe('Ver entrega');
    expect(control?.getAttribute('aria-label')).toBe('Ver entrega de Test Student');
  });
});
