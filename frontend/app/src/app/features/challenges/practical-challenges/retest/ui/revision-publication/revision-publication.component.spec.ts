import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ChallengesService } from '../../../../data-access/challenges.service';
import { ChallengeRetestService } from '../../data-access/challenge-retest.service';
import { RevisionPublicationComponent } from './revision-publication.component';

describe('RevisionPublicationComponent', () => {
  let fixture: ComponentFixture<RevisionPublicationComponent>;
  let freezePublication: ReturnType<typeof vi.fn>;
  let finished: Mock<() => void>;
  let plan: ReturnType<typeof vi.fn>;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  function render(): void {
    fixture = TestBed.createComponent(RevisionPublicationComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    finished = vi.fn<() => void>();
    fixture.componentInstance.finished.subscribe(() => finished());
    fixture.detectChanges();
  }

  beforeEach(() => {
    freezePublication = vi.fn(() => of(undefined));
    plan = vi.fn(() =>
      of({
        publishedRevision: 3,
        outdated: 0,
        sandboxOnly: 0,
        mayNeedAi: 0,
        maxAiCalls: 0,
        skippedByReason: {},
      }),
    );
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ChallengesService, useValue: { freezePublication } },
        { provide: ChallengeRetestService, useValue: { plan } },
      ],
    });
  });

  it('freezes the revision of the challenge once and then tells about the retest', () => {
    render();

    expect(freezePublication).toHaveBeenCalledTimes(1);
    expect(freezePublication).toHaveBeenCalledWith('challenge-1');
    expect(plan).toHaveBeenCalledWith('challenge-1');
    expect(text()).toContain('Publicaste la versión 3');
    expect(finished).not.toHaveBeenCalled();
  });

  it('lets the professor go on at once when the retest plan cannot be read', () => {
    plan.mockReturnValue(throwError(() => new Error('404')));

    render();

    expect(finished).toHaveBeenCalledTimes(1);
  });

  it('says it is publishing while the freeze is still running', () => {
    freezePublication.mockReturnValue(new Subject<void>());

    render();

    expect(text()).toContain('Publicando la versión nueva');
    expect(finished).not.toHaveBeenCalled();
  });

  it('keeps the save and offers to try again when the freeze fails', () => {
    freezePublication.mockReturnValueOnce(throwError(() => new Error('boom')));

    render();
    fixture.detectChanges();

    expect(text()).toContain('Los cambios se guardaron pero la versión nueva no se pudo publicar');
    expect(text()).toContain('Reintentar');
    expect(finished).not.toHaveBeenCalled();
  });

  it('asks the freeze again when the professor retries, and finishes when it works', () => {
    freezePublication.mockReturnValueOnce(throwError(() => new Error('boom')));
    render();
    fixture.detectChanges();

    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(button => (button.textContent ?? '').includes('Reintentar'));
    retry?.click();
    fixture.detectChanges();

    expect(freezePublication).toHaveBeenCalledTimes(2);
    expect(text()).toContain('Publicaste la versión 3');
  });

  it('lets the professor go on without the new revision after a failure', () => {
    freezePublication.mockReturnValueOnce(throwError(() => new Error('boom')));
    render();
    fixture.detectChanges();

    const skip = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(
      button => (button.textContent ?? '').includes('Seguir sin publicar'),
    );
    skip?.click();

    expect(finished).toHaveBeenCalledTimes(1);
    expect(freezePublication).toHaveBeenCalledTimes(1);
  });
});
