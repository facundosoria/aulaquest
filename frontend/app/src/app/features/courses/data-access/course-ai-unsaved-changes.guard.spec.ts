import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CourseAiSettingsComponent } from '../pages/course-ai-settings/course-ai-settings.component';
import { CohortContextFacade } from './cohort-context.facade';
import { CohortFacade } from './cohort.facade';
import { CoursesService } from './courses.service';
import {
  courseAiUnsavedChangesGuard,
  CourseAiUnsavedChangesRegistry,
} from './course-ai-unsaved-changes.guard';

@Component({ imports: [CourseAiSettingsComponent], template: '<app-course-ai-settings />' })
class AiPageStub {}
@Component({ template: '' })
class OtherPageStub {}

describe('courseAiUnsavedChangesGuard', () => {
  it('allows navigation with no registered component and ignores stale unregisters', () => {
    TestBed.configureTestingModule({});
    const registry = TestBed.inject(CourseAiUnsavedChangesRegistry);
    expect(registry.canLeave()).toBe(true);
    const first = { canLeave: (): boolean => false };
    const second = { canLeave: (): boolean => true };
    registry.register(first);
    registry.register(second);
    registry.unregister(first);
    expect(registry.canLeave()).toBe(true);
  });

  it('lets the router leave when no AI settings component is registered', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'empty', component: OtherPageStub, canDeactivate: [courseAiUnsavedChangesGuard] },
          { path: 'next', component: OtherPageStub },
        ]),
      ],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/empty');
    expect(await TestBed.inject(Router).navigateByUrl('/next')).toBe(true);
  });

  it('retains actual route navigation until confirmation and ignores query-only tab changes', async () => {
    const cohort = signal({ id: 'c1', status: 'DRAFT', aiEnabled: false, authoringEnabled: false });
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([
          {
            path: 'calibration',
            component: AiPageStub,
            canDeactivate: [courseAiUnsavedChangesGuard],
          },
          { path: 'models', component: OtherPageStub },
        ]),
        {
          provide: CohortContextFacade,
          useValue: {
            cohort,
            canWrite: signal(true),
            hasWriteRole: signal(true),
            isLoading: signal(false),
          },
        },
        { provide: CohortFacade, useValue: { reload: vi.fn() } },
        {
          provide: CoursesService,
          useValue: { updateCohortConfiguration: vi.fn(() => of(cohort())) },
        },
      ],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/calibration?tab=calibration');
    const component = harness.routeDebugElement!.query(By.directive(CourseAiSettingsComponent))
      .componentInstance as CourseAiSettingsComponent;
    component.aiSwitch.set(true);
    const router = TestBed.inject(Router);
    expect(await router.navigateByUrl('/calibration?tab=rubric')).toBe(true);
    expect(component.isLeaveConfirmationOpen()).toBe(false);
    expect(component.aiSwitch()).toBe(true);
    expect(await router.navigateByUrl('/calibration?tab=golden-set')).toBe(true);
    expect(component.isLeaveConfirmationOpen()).toBe(false);
    expect(component.aiSwitch()).toBe(true);

    let settled = false;
    const cancelled = router.navigateByUrl('/models').then(result => {
      settled = true;
      return result;
    });
    await new Promise(resolve => setTimeout(resolve, 0));
    expect(settled).toBe(false);
    expect(component.isLeaveConfirmationOpen()).toBe(true);
    component.cancelLeave();
    expect(await cancelled).toBe(false);
    expect(router.url).toBe('/calibration?tab=golden-set');
    expect(component.aiSwitch()).toBe(true);

    const confirmed = router.navigateByUrl('/models');
    await new Promise(resolve => setTimeout(resolve, 0));
    expect(component.isLeaveConfirmationOpen()).toBe(true);
    component.confirmLeave();
    expect(await confirmed).toBe(true);
    expect(component.aiSwitch()).toBe(true);
    expect(router.url).toBe('/models');
  });
});
