import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi, type Mock, type MockInstance } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RetestBatch, RetestPlan } from '../../data-access/challenge-retest.models';
import { ChallengeRetestService } from '../../data-access/challenge-retest.service';
import { RevisionPublishedNoticeComponent } from './revision-published-notice.component';

const plan = (over: Partial<RetestPlan> = {}): RetestPlan => ({
  publishedRevision: 3,
  outdated: 12,
  sandboxOnly: 9,
  mayNeedAi: 3,
  maxAiCalls: 6,
  skippedByReason: {},
  ...over,
});

describe('RevisionPublishedNoticeComponent', () => {
  let fixture: ComponentFixture<RevisionPublishedNoticeComponent>;
  let readPlan: ReturnType<typeof vi.fn>;
  let request: ReturnType<typeof vi.fn>;
  let done: Mock<() => void>;
  let navigate: MockInstance<Router['navigate']>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => root().textContent ?? '';
  const button = (label: string): HTMLElement | undefined =>
    [...root().querySelectorAll<HTMLElement>('button, a')].find(element =>
      (element.textContent ?? '').includes(label),
    );

  function render(): void {
    fixture = TestBed.createComponent(RevisionPublishedNoticeComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    done = vi.fn<() => void>();
    fixture.componentInstance.done.subscribe(() => done());
    fixture.detectChanges();
    fixture.detectChanges();
  }

  beforeEach(() => {
    readPlan = vi.fn(() => of(plan()));
    request = vi.fn(() => of({ batchId: 'batch-9' } as RetestBatch));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ChallengeRetestService, useValue: { plan: readPlan, request } },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  it('tells the revision, how many attempts are behind and what the system will do', () => {
    render();

    expect(text()).toContain('Publicaste la versión 3');
    expect(text()).toContain('12');
    expect(text()).toContain('9 entregas');
    expect(text()).toContain('3 entregas');
    expect(text()).toContain('6 llamadas');
    expect(button('Recorregir ahora')).toBeDefined();
    expect(button('Ver detalle')).toBeDefined();
  });

  it('leaves the AI out of the text when no attempt may need it', () => {
    readPlan.mockReturnValue(of(plan({ mayNeedAi: 0, maxAiCalls: 0, sandboxOnly: 12 })));

    render();

    expect(text()).not.toContain('IA');
    expect(text()).toContain('12 entregas');
  });

  it('says that nothing needs a retest when no attempt is behind', () => {
    readPlan.mockReturnValue(of(plan({ outdated: 0, sandboxOnly: 0, mayNeedAi: 0 })));

    render();

    expect(text()).toContain('Publicaste la versión 3. Ninguna entrega necesita recorregirse.');
    expect(button('Recorregir ahora')).toBeUndefined();
    expect(button('Continuar')).toBeDefined();
  });

  it('asks for every attempt without a reason and opens the batch on the retest screen', () => {
    render();

    button('Recorregir ahora')?.click();

    expect(request).toHaveBeenCalledTimes(1);
    const [challengeId, body, key] = request.mock.calls[0] as [string, object, string];
    expect(challengeId).toBe('challenge-1');
    expect(body).toEqual({});
    expect(key).toMatch(/[0-9a-f-]{36}/);
    expect(navigate).toHaveBeenCalledWith(['/challenges', 'practical', 'retest', 'challenge-1'], {
      queryParams: { batch: 'batch-9' },
      queryParamsHandling: 'merge',
    });
  });

  it('keeps the notice and says so when the batch could not be asked for', () => {
    request.mockReturnValue(throwError(() => new Error('boom')));
    render();

    button('Recorregir ahora')?.click();
    fixture.detectChanges();

    expect(text()).toContain('No pudimos pedir la reevaluación');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows nothing and lets the professor go on when the plan cannot be read', () => {
    readPlan.mockReturnValue(throwError(() => new Error('404')));

    render();

    expect(text().trim()).toBe('');
    expect(done).toHaveBeenCalledTimes(1);
  });

  it('lets the professor go on', () => {
    render();

    button('Continuar')?.click();

    expect(done).toHaveBeenCalledTimes(1);
  });
});
