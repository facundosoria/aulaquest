import { signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  RecoveryCandidate,
  RecoveryJob,
  RecoveryPool,
  RecoveryReviewRequest,
} from '../../data-access/recovery/recovery.models';
import { RecoveryStore } from '../../data-access/recovery/recovery.store';
import { RecoveryDrawerComponent } from './recovery-drawer.component';

const SECTION_ID = 'section-1';
const POOL = { jobs: [], rotation: [], candidates: [] } as unknown as RecoveryPool;

describe('RecoveryDrawerComponent — a failed read or action is told', () => {
  const error = signal<string | null>(null);
  const pools = signal<ReadonlyMap<string, RecoveryPool>>(new Map());
  const loadPool = vi.fn<(sectionId: string) => void>();
  const newChallenge = vi.fn<(sectionId: string, onDone?: (job: RecoveryJob) => void) => void>();
  let fixture: ComponentFixture<RecoveryDrawerComponent>;

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function query(selector: string): Element | null {
    return (fixture.nativeElement as HTMLElement).querySelector(selector);
  }

  beforeEach(async () => {
    error.set(null);
    pools.set(new Map());
    loadPool.mockReset();
    newChallenge.mockReset();
    await TestBed.configureTestingModule({
      imports: [RecoveryDrawerComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: RecoveryStore,
          useValue: {
            error,
            loadPool,
            poolFor: (sectionId: string): RecoveryPool | undefined => pools().get(sectionId),
            newChallenge,
            resume: vi.fn(),
            defer: vi.fn(),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(RecoveryDrawerComponent);
    fixture.componentRef.setInput('sectionId', SECTION_ID);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  it('shows the spinner while the pool loads and there is no failure', () => {
    expect(query('generic-spinner')).not.toBeNull();
    expect(query('generic-callout')).toBeNull();
  });

  it('replaces the spinner with the failure when the pool never loads', () => {
    error.set('No se pudo completar la recuperación.');
    fixture.detectChanges();

    expect(query('generic-spinner')).toBeNull();
    expect(query('generic-callout')).not.toBeNull();
    expect(text()).toContain('No se pudo completar la recuperación.');
  });

  it('reads the pool again from the retry action', () => {
    error.set('No se pudo completar la recuperación.');
    fixture.detectChanges();
    loadPool.mockClear();

    fixture.componentInstance.retry();

    expect(loadPool).toHaveBeenCalledWith(SECTION_ID);
  });

  it('keeps the pool visible and tells the failure of an action over it', () => {
    pools.set(new Map([[SECTION_ID, POOL]]));
    error.set('No se pudo completar la recuperación.');
    fixture.detectChanges();

    expect(query('generic-spinner')).toBeNull();
    expect(query('.recovery-block')).not.toBeNull();
    expect(text()).toContain('No se pudo completar la recuperación.');
  });

  describe('an empty rotation', () => {
    it('says why instead of showing a blank list, and offers retry and picking a challenge', () => {
      fixture.componentRef.setInput('canPick', true);
      pools.set(new Map([[SECTION_ID, POOL]]));
      fixture.detectChanges();

      expect(query('generic-callout')).not.toBeNull();
      expect(text()).toContain('no tiene desafíos');
      const picked = vi.fn();
      fixture.componentInstance.pickChallenge.subscribe(picked);
      fixture.componentInstance.pick();
      expect(picked).toHaveBeenCalled();
    });

    it('names the state of a recovery job that has no challenge yet', () => {
      const job = {
        id: 'j',
        sectionId: SECTION_ID,
        status: 'READY_FOR_REVIEW',
        modality: 'THEORETICAL',
      };
      pools.set(new Map([[SECTION_ID, { ...POOL, jobs: [job] } as unknown as RecoveryPool]]));
      fixture.detectChanges();

      expect(fixture.componentInstance.emptyReason()).toContain('Hay una recuperación en estado');
    });

    it('offers to pick a challenge when the pool read failed', () => {
      fixture.componentRef.setInput('canPick', true);
      error.set('No se pudo leer.');
      fixture.detectChanges();

      expect(text()).toContain('Elegir un desafío de la sección');
    });
  });

  describe('reviewing a draft', () => {
    function job(id: string, status: RecoveryJob['status']): RecoveryJob {
      return { id, sectionId: SECTION_ID, status, modality: 'THEORETICAL' } as RecoveryJob;
    }

    function draft(challengeId: string, jobId: string): RecoveryCandidate {
      return {
        id: 'candidate-' + challengeId,
        challengeId,
        type: 'THEORETICAL',
        source: 'GENERATED',
        status: 'DRAFT',
        jobId,
        createdAt: '2026-11-17T10:00:00Z',
      };
    }

    function poolOf(jobs: RecoveryJob[], candidates: RecoveryCandidate[]): RecoveryPool {
      return { sectionId: SECTION_ID, sectionName: 'Unidad 1', jobs, candidates, rotation: [] };
    }

    function reviews(): RecoveryReviewRequest[] {
      const emitted: RecoveryReviewRequest[] = [];
      fixture.componentInstance.review.subscribe(request => emitted.push(request));
      return emitted;
    }

    it('opens each draft of the same job, not a new proposal of that job', () => {
      const active = job('job-1', 'DRAFT_SAVED');
      const first = draft('challenge-a', 'job-1');
      const second = draft('challenge-b', 'job-1');
      pools.set(new Map([[SECTION_ID, poolOf([active], [first, second])]]));
      fixture.detectChanges();
      const emitted = reviews();

      fixture.componentInstance.reviewCandidate(first);
      fixture.componentInstance.reviewCandidate(second);

      expect(emitted).toEqual([
        { job: active, challengeId: 'challenge-a' },
        { job: active, challengeId: 'challenge-b' },
      ]);
      expect(newChallenge).not.toHaveBeenCalled();
    });

    it('gives the draft of a finished job a new job of the section', () => {
      const finished = job('job-1', 'DONE');
      const next = job('job-2', 'QUEUED');
      const kept = draft('challenge-a', 'job-1');
      pools.set(new Map([[SECTION_ID, poolOf([finished], [kept])]]));
      newChallenge.mockImplementation((_sectionId, onDone) => onDone?.(next));
      fixture.detectChanges();
      const emitted = reviews();

      fixture.componentInstance.reviewCandidate(kept);

      expect(newChallenge).toHaveBeenCalledWith(SECTION_ID, expect.any(Function));
      expect(emitted).toEqual([{ job: next, challengeId: 'challenge-a' }]);
    });
  });
});
