import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { fakeResource } from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { RubricVersion } from '../../../data-access/calibration.models';
import { CourseRubricsService, QUIET_WIRE } from '../../../data-access/course-calibration-api';
import { RubricVersionsTabComponent } from './rubric-versions-tab.component';
import { llmProblem } from '../../../data-access/calibration-error.testing';

const version = (id: string, state: RubricVersion['state']): RubricVersion => ({
  id,
  family_id: 'f1',
  version: 2,
  name: 'Rúbrica del curso',
  state,
  revision: 3,
});

describe('RubricVersionsTabComponent', () => {
  let fixture: ComponentFixture<RubricVersionsTabComponent>;
  let api: Record<string, ReturnType<typeof vi.fn>>;

  function render(canWrite = true): HTMLElement {
    api = {
      rubricsResource: vi.fn(() =>
        fakeResource({ items: [version('r1', 'PUBLISHED'), version('r2', 'DRAFT')] }),
      ),
      templatesResource: vi.fn(() => fakeResource({ items: [version('t1', 'PUBLISHED')] })),
      createFromTemplate: vi.fn(() => of(version('new', 'DRAFT'))),
      nextVersion: vi.fn(() => of(version('next', 'DRAFT'))),
    };
    TestBed.configureTestingModule({
      imports: [RubricVersionsTabComponent],
      providers: [
        provideFakeI18n({
          'courses.calibration.states.PUBLISHED': 'courses.calibration.states.PUBLISHED',
          'courses.calibration.states.DRAFT': 'courses.calibration.states.DRAFT',
        }),
        provideRouter([]),
        { provide: CourseRubricsService, useValue: api },
      ],
    });
    fixture = TestBed.createComponent(RubricVersionsTabComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('listsTheVersionsWithTheirStateInWords', () => {
    render();

    // The tab shows a failed read itself.
    expect(api['rubricsResource']).toHaveBeenCalledWith(expect.any(Function), QUIET_WIRE);

    expect(fixture.componentInstance.rows().map(row => row['stateText'])).toEqual([
      'courses.calibration.states.PUBLISHED',
      'courses.calibration.states.DRAFT',
    ]);
  });

  it('aPublishedVersionStartsTheNextDraftAndListsIt', () => {
    render();

    fixture.componentInstance.nextVersion('r1');

    expect(api['nextVersion']).toHaveBeenCalledWith('c1', 'r1', expect.any(String));
    expect(api['rubricsResource']).toHaveBeenCalled();
  });

  it('createsFromATemplateWithAName_andAsksForBoth', () => {
    render();
    fixture.componentInstance.create();
    expect(fixture.componentInstance.error()).toBe('courses.calibration.rubric.required');
    expect(api['createFromTemplate']).not.toHaveBeenCalled();

    fixture.componentInstance.name.set('  Mi rúbrica  ');
    fixture.componentInstance.create();

    expect(api['createFromTemplate']).toHaveBeenCalledWith(
      'c1',
      't1',
      'Mi rúbrica',
      expect.any(String),
    );
  });

  it('aFailedCreateSaysSoAndLeavesTheFormUsable', () => {
    render();
    api['createFromTemplate'].mockReturnValue(throwError(() => new Error('down')));
    fixture.componentInstance.name.set('Mi rúbrica');

    fixture.componentInstance.create();

    expect(fixture.componentInstance.error()).toBe('courses.calibration.errors.generic');
    expect(fixture.componentInstance.busy()).toBe(false);
  });

  it('aFailedCreateSaysWhyWhenTheErrorHasAnAgreedText', () => {
    render();
    const denied = new ApiError(
      {
        type: 'https://tpi.utn.frc/errors/access-denied',
        title: 'Forbidden',
        status: 403,
        detail: 'raw backend text',
        instance: '/api/llm/courses/c1/rubrics',
        requestId: 'request-1',
      },
      'access-denied',
      'No tenés permisos para hacer esto.',
    );
    api['createFromTemplate'].mockReturnValue(throwError(() => denied));
    fixture.componentInstance.name.set('Rúbrica nueva');
    fixture.componentInstance.create();

    expect(fixture.componentInstance.error()).toBe('No tenés permisos para hacer esto.');
  });

  it('aNextVersionWhoseAnswerWasLostIsRetriedWithTheSameKey', () => {
    render();
    api['nextVersion'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));

    fixture.componentInstance.nextVersion('r1');
    fixture.componentInstance.nextVersion('r1');

    const [first, second] = api['nextVersion'].mock.calls;
    expect(first[2]).toEqual(expect.any(String));
    expect(second[2]).toBe(first[2]);
  });

  it('aConflictOnTheNextVersionSaysWhatHappened', () => {
    render();
    api['nextVersion'].mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));

    fixture.componentInstance.nextVersion('r1');

    expect(fixture.componentInstance.error()).toBe(
      'courses.calibration.rubricEditor.errors.nextConflict',
    );
  });

  it('aConflictTheInterceptorWrappedSaysWhatHappened', () => {
    render();
    api['nextVersion'].mockReturnValue(throwError(() => llmProblem(409)));

    fixture.componentInstance.nextVersion('r1');

    expect(fixture.componentInstance.error()).toBe(
      'courses.calibration.rubricEditor.errors.nextConflict',
    );
  });

  it('previewsThePickedTemplateBeforeCreatingFromIt', () => {
    const host = render();

    expect(fixture.componentInstance.selectedTemplate()?.id).toBe('t1');
    expect(fixture.componentInstance.previewOpen()).toBe(false);

    fixture.componentInstance.previewOpen.set(true);
    fixture.detectChanges();

    expect(document.body.textContent).toContain('courses.calibration.rubric.preview.subtitle');
    expect(host.textContent).toContain('courses.calibration.rubric.preview.open');
  });

  it('aReadOnlyTeacherDoesNotLoadTemplatesNorSeeTheForm', () => {
    const host = render(false);

    expect(host.querySelector('#rubric-create-title')).toBeNull();
    expect(fixture.componentInstance.templateOptions()).toHaveLength(1);
    expect(api['templatesResource']).toHaveBeenCalled();
  });
});
