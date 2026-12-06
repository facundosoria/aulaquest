import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, Subject, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { CohortFacade } from '../../data-access/cohort.facade';
import { CoursesService } from '../../data-access/courses.service';
import { CourseAiSettingsFormComponent } from '../../ui/course-ai-settings-form/course-ai-settings-form.component';
import { CourseAiSettingsComponent } from './course-ai-settings.component';

describe('CourseAiSettingsComponent', () => {
  function render(
    aiEnabled = false,
    authoringEnabled = false,
    canWrite = true,
    status: 'DRAFT' | 'ARCHIVED' = 'DRAFT',
    routeId: string | null = null,
  ) {
    const cohort = signal({
      id: 'c1',
      status,
      aiEnabled,
      authoringEnabled,
      calibrationStatus: 'PENDING',
      aiRequestedAt: null as string | null,
    });
    const applyConfiguration = vi.fn((updated: ReturnType<typeof cohort>) => cohort.set(updated));
    const update = vi.fn(() => of({ ...cohort(), aiEnabled: true, aiRequestedAt: 'now' }));
    const reload = vi.fn();
    const refreshContext = vi.fn();
    const isLoading = signal(false);
    TestBed.configureTestingModule({
      imports: [CourseAiSettingsComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            pathFromRoot: [{ snapshot: { paramMap: convertToParamMap({ cohortId: routeId }) } }],
          },
        },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort,
            canWrite: signal(canWrite),
            hasWriteRole: signal(canWrite),
            isLoading,
            reload: vi.fn(),
            refresh: refreshContext,
            applyConfiguration,
          },
        },
        { provide: CohortFacade, useValue: { reload } },
        { provide: CoursesService, useValue: { updateCohortConfiguration: update } },
      ],
    });
    const fixture = TestBed.createComponent(CourseAiSettingsComponent);
    fixture.detectChanges();
    return {
      fixture,
      component: fixture.componentInstance,
      cohort,
      update,
      reload,
      refreshContext,
      isLoading,
    };
  }
  it('saves a switch the moment it changes, with no Save button', () => {
    const { fixture, update } = render();
    const host = fixture.nativeElement as HTMLElement;
    const form = fixture.debugElement.query(By.directive(CourseAiSettingsFormComponent))
      .componentInstance as CourseAiSettingsFormComponent;

    form.setAi(true);
    fixture.detectChanges();

    expect(update).toHaveBeenCalledWith('c1', { aiEnabled: true });
    expect(host.querySelector('.actions')).toBeNull();
  });
  it('offers Discard and Save again only after a switch failed to save', () => {
    const { fixture, update } = render();
    const host = fixture.nativeElement as HTMLElement;
    const form = fixture.debugElement.query(By.directive(CourseAiSettingsFormComponent))
      .componentInstance as CourseAiSettingsFormComponent;
    update.mockReturnValue(throwError(() => new Error('failure')));

    form.setAi(true);
    fixture.detectChanges();

    expect(host.querySelector('.actions')?.querySelectorAll('generic-button').length).toBe(2);
  });
  it('saves changed switches and updates the shared cohort', () => {
    const { component, update, cohort, reload } = render();
    component.aiSwitch.set(true);
    component.save();
    expect(update).toHaveBeenCalledWith('c1', { aiEnabled: true });
    expect(cohort().aiRequestedAt).toBe('now');
    expect(component.success()).toBe(true);
    expect(component.dirty()).toBe(false);
    expect(reload).toHaveBeenCalled();
  });
  it('hides the saved confirmation after a moment so the next change can announce itself', () => {
    vi.useFakeTimers();
    try {
      const { component } = render();
      component.aiSwitch.set(true);
      component.save();
      expect(component.success()).toBe(true);

      vi.advanceTimersByTime(2500);

      expect(component.success()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });
  it('keeps edits and reports a failed save', () => {
    const { component, update } = render();
    update.mockReturnValue(throwError(() => new Error('failure')));
    component.aiSwitch.set(true);
    component.save();
    expect(component.error()).toBeTruthy();
    expect(component.aiSwitch()).toBe(true);
    expect(component.dirty()).toBe(true);
    expect(component.saving()).toBe(false);
  });
  it.each([
    [403, {}, 'courses.settings.configErrors.forbidden'],
    [409, { detail: 'calibration is not approved' }, 'courses.settings.configErrors.calibration'],
  ])('uses the shared configuration message for status %s', (status, body, key) => {
    const { component, update } = render();
    update.mockReturnValue(throwError(() => new HttpErrorResponse({ status, error: body })));
    component.aiSwitch.set(true);
    component.save();
    expect(component.error()).toBe(TestBed.inject(I18nPort).t(key));
  });
  it('refreshes cached data once without remounting or losing edits while it arrives', () => {
    const { fixture, component, cohort, refreshContext, isLoading } = render(
      false,
      false,
      true,
      'DRAFT',
      'c1',
    );
    expect(refreshContext).toHaveBeenCalledTimes(1);
    component.aiSwitch.set(true);
    isLoading.set(true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-switch')).not.toBeNull();
    cohort.update(current => ({
      ...current,
      authoringEnabled: true,
      calibrationStatus: 'APPROVED',
    }));
    isLoading.set(false);
    fixture.detectChanges();
    expect(component.aiSwitch()).toBe(true);
    expect(component.authoringSwitch()).toBe(true);
    expect(component.dirty()).toBe(true);
    expect(refreshContext).toHaveBeenCalledTimes(1);
  });
  it('keeps the real cached cohort mounted and preserves edits through the refresh response', () => {
    const cached: CourseCohortDetail = {
      id: 'c1',
      courseBaseId: 'base',
      courseBaseName: 'Course',
      status: 'DRAFT',
      startDate: '2026-01-01',
      endDate: '2026-12-31',
      professorRole: 'PROFESSOR',
      aiEnabled: false,
      authoringEnabled: false,
      calibrationStatus: 'PENDING',
    };
    const response = new Subject<CourseCohortDetail>();
    const getCohortById = vi.fn(() => response.asObservable());
    TestBed.configureTestingModule({
      imports: [CourseAiSettingsComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            pathFromRoot: [{ snapshot: { paramMap: convertToParamMap({ cohortId: 'c1' }) } }],
          },
        },
        { provide: AuthService, useValue: { currentUser: signal(null) } },
        { provide: CohortFacade, useValue: { reload: vi.fn() } },
        { provide: CoursesService, useValue: { getCohortById } },
      ],
    });
    const facade = TestBed.inject(CohortContextFacade);
    facade.setCohort(cached);
    const fixture = TestBed.createComponent(CourseAiSettingsComponent);
    fixture.detectChanges();
    expect(getCohortById).toHaveBeenCalledTimes(1);
    expect(facade.isLoading()).toBe(false);
    expect(facade.cohort()).toBe(cached);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-switch')).not.toBeNull();
    fixture.componentInstance.aiSwitch.set(true);
    response.next({ ...cached, authoringEnabled: true, calibrationStatus: 'APPROVED' });
    response.complete();
    fixture.detectChanges();
    expect(fixture.componentInstance.aiSwitch()).toBe(true);
    expect(fixture.componentInstance.authoringSwitch()).toBe(true);
    expect(fixture.componentInstance.dirty()).toBe(true);
    expect(facade.isLoading()).toBe(false);
    expect(getCohortById).toHaveBeenCalledTimes(1);
  });
  it('does not refresh a different cohort already in cache', () => {
    const { refreshContext } = render(false, false, true, 'DRAFT', 'another');
    expect(refreshContext).not.toHaveBeenCalled();
  });
  it('does not refresh when the cohort is not cached', () => {
    const cohort = signal(null);
    const refresh = vi.fn();
    TestBed.configureTestingModule({
      imports: [CourseAiSettingsComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            pathFromRoot: [{ snapshot: { paramMap: convertToParamMap({ cohortId: 'c1' }) } }],
          },
        },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort,
            refresh,
            canWrite: signal(true),
            hasWriteRole: signal(true),
            isLoading: signal(false),
          },
        },
        { provide: CohortFacade, useValue: { reload: vi.fn() } },
        { provide: CoursesService, useValue: {} },
      ],
    });
    const fixture = TestBed.createComponent(CourseAiSettingsComponent);
    fixture.detectChanges();
    expect(refresh).not.toHaveBeenCalled();
  });
  it('keeps the authoring preference while AI is off and restores edits on discard', () => {
    const { component, fixture } = render(false, true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'generic-switch input',
      )[1].disabled,
    ).toBe(true);
    component.aiSwitch.set(true);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'generic-switch input',
      )[1].disabled,
    ).toBe(false);
    component.discard();
    expect(component.aiSwitch()).toBe(false);
    expect(component.authoringSwitch()).toBe(true);
    expect(component.dirty()).toBe(false);
  });
  it('blocks changes and shows reason callout in read-only mode', () => {
    const { component, update, fixture } = render(false, false, false);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector<HTMLInputElement>('generic-switch input')?.disabled).toBe(true);
    const callout = host.querySelector('generic-callout');
    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain(
      TestBed.inject(I18nPort).t('courses.settings.readOnlyAccess'),
    );
    component.aiSwitch.set(true);
    component.save();
    expect(update).not.toHaveBeenCalled();
  });
  it('blocks changes and shows reason callout for an archived cohort even if write permission is granted', () => {
    const { component, fixture, update } = render(false, false, true, 'ARCHIVED');
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector<HTMLInputElement>('generic-switch input')?.disabled).toBe(true);
    expect(host.querySelector('generic-button')).toBeNull();
    const callout = host.querySelector('generic-callout');
    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain(
      TestBed.inject(I18nPort).t('courses.settings.readOnlyArchived'),
    );
    component.aiSwitch.set(true);
    component.save();
    expect(update).not.toHaveBeenCalled();
  });
  it('records a pending request and permits cancelling it', () => {
    const { component, update, cohort } = render();
    update.mockReturnValueOnce(of({ ...cohort(), aiEnabled: false, aiRequestedAt: 'now' }));
    component.aiSwitch.set(true);
    component.save();
    expect(component.requested()).toBe(true);
    expect(component.aiSwitch()).toBe(true);
    expect(component.dirty()).toBe(false);
    expect(component.calibrationHint()).toBeTruthy();
    component.aiSwitch.set(false);
    component.save();
    expect(update).toHaveBeenLastCalledWith('c1', { aiEnabled: false });
  });
  it('saves only the authoring preference when that is the only change', () => {
    const { component, update } = render(true);
    component.authoringSwitch.set(true);
    component.save();
    expect(update).toHaveBeenCalledWith('c1', { authoringEnabled: true });
  });
  it('shows a calibration reminder when AI is requested and calibration is pending', () => {
    const { component, cohort } = render();
    // 1. Pending/suspended calibration without saved request:
    expect(component.calibrationHint()).toBe(
      TestBed.inject(I18nPort).t('courses.settings.aiRequestOnSave'),
    );

    // 2. Approved calibration has no hint:
    cohort.update(current => ({ ...current, calibrationStatus: 'APPROVED' }));
    expect(component.calibrationHint()).toBe('');

    // 3. Saved pending request:
    cohort.update(current => ({
      ...current,
      aiEnabled: false,
      aiRequestedAt: '2026-10-24T05:20:15Z',
      calibrationStatus: 'PENDING',
    }));
    expect(component.calibrationHint()).toBe(
      TestBed.inject(I18nPort).t('courses.settings.aiRequested'),
    );
  });
  it('starts with the saved authoring preference without a pending change', () => {
    const { component } = render(true, true);
    expect(component.authoringSwitch()).toBe(true);
    expect(component.dirty()).toBe(false);
  });
  it('does not reset the authoring preference when AI is switched off', () => {
    const { component, update } = render(true, true);
    component.aiSwitch.set(false);
    expect(component.authoringSwitch()).toBe(true);
    component.save();
    expect(update).toHaveBeenCalledWith('c1', { aiEnabled: false });
  });
  it('discards an authoring change to the saved preference', () => {
    const { component } = render(true, true);
    component.authoringSwitch.set(false);
    expect(component.dirty()).toBe(true);
    component.discard();
    expect(component.authoringSwitch()).toBe(true);
    expect(component.dirty()).toBe(false);
  });
  it('disables both switches during a save', () => {
    const { component, fixture } = render(true);
    component.saving.set(true);
    fixture.detectChanges();
    const inputs = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'generic-switch input',
      ),
    ];
    expect(inputs.every(input => input.disabled)).toBe(true);
  });
  it('keeps the saved authoring preference when switching AI on and back off', () => {
    const { component } = render(false, true);
    component.aiSwitch.set(true);
    component.aiSwitch.set(false);
    expect(component.authoringSwitch()).toBe(true);
    expect(component.dirty()).toBe(false);
  });
  it('allows leaving immediately when unchanged or read only', () => {
    const { component, cohort } = render();
    expect(component.canLeave()).toBe(true);
    component.aiSwitch.set(true);
    cohort.update(current => ({ ...current, status: 'ARCHIVED' }));
    expect(component.canLeave()).toBe(true);
  });
  it('retains edits after cancelling and does not discard them on confirmation', async () => {
    const { component } = render();
    component.aiSwitch.set(true);
    const denied = component.canLeave();
    expect(component.isLeaveConfirmationOpen()).toBe(true);
    component.cancelLeave();
    expect(await denied).toBe(false);
    expect(component.aiSwitch()).toBe(true);
    expect(component.dirty()).toBe(true);
    const allowed = component.canLeave();
    component.confirmLeave();
    expect(await allowed).toBe(true);
    expect(component.aiSwitch()).toBe(true);
    expect(component.dirty()).toBe(true);
    const secondAttempt = component.canLeave();
    expect(component.isLeaveConfirmationOpen()).toBe(true);
    component.cancelLeave();
    expect(await secondAttempt).toBe(false);
  });
  it('resolves a pending decision when the component is destroyed', async () => {
    const { component, fixture } = render();
    component.aiSwitch.set(true);
    const decision = component.canLeave();
    fixture.destroy();
    expect(await decision).toBe(false);
  });
  it('asks the browser only for unsaved editable changes', () => {
    const { component, cohort } = render();
    const event = new Event('beforeunload', { cancelable: true });
    component.onBeforeUnload(event);
    expect(event.defaultPrevented).toBe(false);
    component.aiSwitch.set(true);
    const dirty = new Event('beforeunload', { cancelable: true });
    component.onBeforeUnload(dirty);
    expect(dirty.defaultPrevented).toBe(true);
    cohort.update(current => ({ ...current, status: 'ARCHIVED' }));
    const readOnly = new Event('beforeunload', { cancelable: true });
    component.onBeforeUnload(readOnly);
    expect(readOnly.defaultPrevented).toBe(false);
  });
});
