import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';

import { BehaviorSubject, of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import {
  RetestBatch,
  RetestCandidate,
} from '../../../challenges/practical-challenges/retest/data-access/challenge-retest.models';
import { provideChallengeRetestStub } from '../../../challenges/practical-challenges/retest/data-access/challenge-retest.testing';
import { EditedChallengeNoticeComponent } from './edited-challenge-notice.component';

const DICTIONARY: Record<string, string> = {
  'courses.editedChallenge.title': 'El desafío cambió',
  'courses.editedChallenge.bodyOne': '{{ count }} intento con una versión anterior.',
  'courses.editedChallenge.bodyMany': '{{ count }} intentos con una versión anterior.',
  'courses.editedChallenge.action': 'Revisar y reevaluar',
  'courses.editedChallenge.dismiss': 'Ahora no',
  'challengeRetest.notice.batchTitle': 'Reevaluación de intentos',
  'challengeRetest.notice.openBatch': 'Ver la reevaluación',
  'challengeRetest.notice.batch.RUNNING': 'Terminaron {{ done }} de {{ total }} intentos.',
};

const runningBatch = (): RetestBatch => ({
  batchId: 'batch-1',
  challengeId: 'ch-1',
  testsSha: 'c'.repeat(40),
  reason: 'Fixed case 3',
  llmPolicy: 'KEEP',
  rubricMode: 'PINNED',
  requestedByUserId: 'professor-1',
  requestedAt: '2026-10-30T12:00:00Z',
  confirmedByUserId: null,
  confirmedAt: null,
  summary: {
    total: 4,
    waiting: 1,
    running: 1,
    ready: 2,
    rising: 1,
    falling: 1,
    unchanged: 0,
    noLongerCompiling: 0,
    failed: 0,
    skipped: 0,
    firstGraded: 0,
    awaitingAi: 0,
    aiCalls: 0,
    finished: false,
  },
  items: [],
});

const candidate = (attemptId: string, outdated: boolean): RetestCandidate => ({
  attemptId,
  studentId: 'ana',
  gradingKind: 'ENGINE',
  courseCohortId: 'c-1',
  submittedSha: 'sha',
  testsShaUsed: 'old',
  currentQuality: 80,
  currentRevision: 1,
  outdated,
  eligible: true,
  skipReason: null,
  rubricOutdated: false,
});

describe('EditedChallengeNoticeComponent', () => {
  let fixture: ComponentFixture<EditedChallengeNoticeComponent>;
  let candidatesRead = vi.fn();

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const mount = (options: {
    edited?: string | null;
    candidates?: RetestCandidate[];
    canWrite?: boolean;
    allowed?: boolean;
    openBatch?: RetestBatch | null;
  }): void => {
    candidatesRead = vi.fn(() => of({ candidates: options.candidates ?? [] }));
    const watchOpenBatch = vi.fn(() => of(options.openBatch ?? null));
    const params = new BehaviorSubject(
      convertToParamMap(options.edited ? { editedChallenge: options.edited } : {}),
    );
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideFakeI18n(DICTIONARY),
        { provide: ActivatedRoute, useValue: { queryParamMap: params.asObservable() } },
        { provide: PermissionsService, useValue: { can: (): boolean => options.allowed ?? true } },
        provideChallengeRetestStub({ candidates: candidatesRead, watchOpenBatch }),
      ],
    });
    fixture = TestBed.createComponent(EditedChallengeNoticeComponent);
    fixture.componentRef.setInput('canWrite', options.canWrite ?? true);
    fixture.detectChanges();
  };

  afterEach(() => TestBed.resetTestingModule());

  it('says the challenge changed and leads to the retest when attempts have an older version', () => {
    mount({ edited: 'ch-1', candidates: [candidate('a-1', true), candidate('a-2', true)] });
    const text = host().textContent ?? '';
    expect(text).toContain('El desafío cambió');
    expect(text).toContain('2 intentos con una versión anterior.');
    expect(
      host().querySelector('a[href="/challenges/practical/retest/ch-1"]')?.textContent,
    ).toContain('Revisar y reevaluar');
    expect(host().querySelector('a[href*="/recalculation/"]')).toBeNull();
  });

  it('tells how far an open retest got and leads to it instead of counting outdated attempts', () => {
    mount({
      edited: 'ch-1',
      candidates: [candidate('a-1', true)],
      openBatch: runningBatch(),
    });
    const text = host().textContent ?? '';
    expect(text).toContain('Terminaron 2 de 4 intentos.');
    expect(text).not.toContain('con una versión anterior');
    expect(
      host().querySelector('a[href="/challenges/practical/retest/ch-1?batch=batch-1"]')
        ?.textContent,
    ).toContain('Ver la reevaluación');
  });

  it('uses the singular for one attempt', () => {
    mount({ edited: 'ch-1', candidates: [candidate('a-1', true)] });
    expect(host().textContent).toContain('1 intento con una versión anterior.');
  });

  it('shows nothing when the teacher did not come from the editor', () => {
    mount({ edited: null, candidates: [candidate('a-1', true)] });
    expect(host().textContent?.trim()).toBe('');
  });

  it('shows nothing when no attempt has an older version', () => {
    mount({ edited: 'ch-1', candidates: [candidate('a-1', false)] });
    expect(host().textContent?.trim()).toBe('');
  });

  it('shows nothing to a teacher who may not write or may not retest', () => {
    mount({ edited: 'ch-1', candidates: [candidate('a-1', true)], canWrite: false });
    expect(host().textContent?.trim()).toBe('');
    expect(candidatesRead).not.toHaveBeenCalled();
    TestBed.resetTestingModule();
    mount({ edited: 'ch-1', candidates: [candidate('a-1', true)], allowed: false });
    expect(host().textContent?.trim()).toBe('');
    expect(candidatesRead).not.toHaveBeenCalled();
  });

  it('drops the mark from the address when dismissed', () => {
    mount({ edited: 'ch-1', candidates: [candidate('a-1', true)] });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const dismiss = Array.from(host().querySelectorAll('button')).find(button =>
      button.textContent?.includes('Ahora no'),
    );
    dismiss?.click();
    const extras = navigate.mock.calls[0][1];
    expect(extras?.queryParams).toEqual({ editedChallenge: null });
    expect(extras?.queryParamsHandling).toBe('merge');
    expect(extras?.replaceUrl).toBe(true);
  });
});
