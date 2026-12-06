import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  FakeResource,
  fakeResource,
} from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { GoldenSetVersion, Page } from '../../../data-access/calibration.models';
import { CourseGoldenSetsService, QUIET_WIRE } from '../../../data-access/course-calibration-api';
import { GoldenSetVersionsTabComponent } from './golden-set-versions-tab.component';
import { llmProblem } from '../../../data-access/calibration-error.testing';

const set = (id: string, state: GoldenSetVersion['state'], cases: number): GoldenSetVersion => ({
  id,
  family_id: 'f1',
  name: `Banco ${id}`,
  version: 1,
  state,
  cases: Array.from({ length: cases }, (_, i) => ({ id: `${id}-${i}`, order: i })),
});

describe('GoldenSetVersionsTabComponent', () => {
  let fixture: ComponentFixture<GoldenSetVersionsTabComponent>;
  let component: GoldenSetVersionsTabComponent;
  let api: Record<string, ReturnType<typeof vi.fn>>;
  let list: FakeResource<Page<GoldenSetVersion> | undefined>;
  let toast: { success: ReturnType<typeof vi.fn> };

  function render(): HTMLElement {
    list = fakeResource<Page<GoldenSetVersion> | undefined>({
      items: [set('p1', 'PUBLISHED', 4), set('d1', 'DRAFT', 1)],
    });
    api = {
      goldenSetsResource: vi.fn(() => list),
      create: vi.fn(() => of(set('new', 'DRAFT', 0))),
      nextVersion: vi.fn(() => of(set('next', 'DRAFT', 4))),
      remove: vi.fn(() => of(undefined)),
    };
    toast = { success: vi.fn() };
    TestBed.configureTestingModule({
      imports: [GoldenSetVersionsTabComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: CourseGoldenSetsService, useValue: api },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(GoldenSetVersionsTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('showsTheCaseCountAgainstTheThreeToFiveRuleInWords', () => {
    render();

    // The tab shows a failed read itself.
    expect(api['goldenSetsResource']).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);

    expect(component.rows().map(row => row['cases'])).toEqual([
      'courses.calibration.goldenSet.casesReady',
      'courses.calibration.goldenSet.casesMissing',
    ]);
    expect(component.rows().map(row => row['unused'])).toEqual([false, true]);
  });

  it('aNextVersionWhoseAnswerWasLostIsRetriedWithTheSameKey', () => {
    render();
    api['nextVersion'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));

    component.nextVersion('gs1');
    component.nextVersion('gs1');

    const [first, second] = api['nextVersion'].mock.calls;
    expect(first[2]).toEqual(expect.any(String));
    expect(second[2]).toBe(first[2]);
  });

  it('aConflictOnTheNextVersionSaysWhatHappenedNotADuplicateName', () => {
    render();
    api['nextVersion'].mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));

    component.nextVersion('gs1');

    expect(component.error()).toBe('courses.calibration.goldenSetEditor.errors.nextConflict');
  });

  it('aConflictTheInterceptorWrappedOnTheNextVersionSaysWhatHappened', () => {
    render();
    api['nextVersion'].mockReturnValue(throwError(() => llmProblem(409)));

    component.nextVersion('gs1');

    expect(component.error()).toBe('courses.calibration.goldenSetEditor.errors.nextConflict');
  });

  it('anEmptyGoldenSetNeedsAName', () => {
    render();
    component.createEmpty();
    expect(component.error()).toBe('courses.calibration.goldenSet.nameRequired');

    component.name.set('Casos de recursión');
    component.createEmpty();
    expect(api['create']).toHaveBeenCalledWith('c1', 'Casos de recursión', expect.any(String));
  });

  it('theRowDeleteIsAGhostButtonWithTheRedDestructiveText', () => {
    const host = render();

    const remove = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(item =>
      item.textContent?.trim().endsWith('goldenSet.delete'),
    );

    expect(remove).toBeDefined();
    expect(remove?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(remove?.classList.contains('tpi-danger')).toBe(true);
  });

  it('deletingADraftAsksFirstThenRemovesIt', () => {
    render();
    const draft = component.rows()[1];

    component.askDelete(draft);
    expect(component.deleteOpen()).toBe(true);
    expect(api['remove']).not.toHaveBeenCalled();

    component.confirmDelete();
    expect(api['remove']).toHaveBeenCalledWith('c1', 'd1');
    expect(component.deleteOpen()).toBe(false);
    expect(toast.success).toHaveBeenCalled();
    expect(list.reload).toHaveBeenCalled();
  });

  it('aDraftInUseIsNotDeletedAndSaysWhy', () => {
    render();
    api['remove'].mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
    component.askDelete(component.rows()[1]);

    component.confirmDelete();

    expect(component.error()).toBe('courses.calibration.goldenSet.deleteInUse');
  });

  it('aFailedDeletionSaysWhyWhenTheErrorHasAnAgreedText', () => {
    render();
    const denied = new ApiError(
      {
        type: 'https://tpi.utn.frc/errors/access-denied',
        title: 'Forbidden',
        status: 403,
        detail: 'raw backend text',
        instance: '/api/llm/courses/c1/golden-sets/d1',
        requestId: 'request-1',
      },
      'access-denied',
      'No tenés permisos para hacer esto.',
    );
    api['remove'].mockReturnValue(throwError(() => denied));
    component.askDelete(component.rows()[1]);

    component.confirmDelete();

    expect(component.error()).toBe('No tenés permisos para hacer esto.');
  });

  it('cancellingTheDeletionTouchesNothing', () => {
    render();
    component.askDelete(component.rows()[1]);

    component.cancelDelete();

    expect(component.pendingDelete()).toBeNull();
    expect(api['remove']).not.toHaveBeenCalled();
  });
});
