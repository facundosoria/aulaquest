import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { CohortStreakSettings } from '../../data-access/course-streaks.models';
import { CourseStreaksService } from '../../data-access/course-streaks.service';
import { streakSettingsFixture } from '../../data-access/course-streaks.testing';
import { CohortStreakSettingsEditorComponent } from '../../ui/cohort-streak-settings-editor/cohort-streak-settings-editor.component';
import { CohortStreakSettingsPanelComponent } from './cohort-streak-settings-panel.component';

const es = spanishI18n();

describe('CohortStreakSettingsPanelComponent', () => {
  let fixture: ComponentFixture<CohortStreakSettingsPanelComponent>;
  let component: CohortStreakSettingsPanelComponent;
  let facade: CohortContextFacade;
  let streakValue: ReturnType<typeof signal<CohortStreakSettings | undefined>>;
  let streakError: ReturnType<typeof signal<unknown>>;
  let saveStreaks: ReturnType<typeof vi.fn>;
  let streakReload: ReturnType<typeof vi.fn>;
  let requestedIds: (string | undefined)[];

  const cohort: CourseCohortDetail = {
    id: 'cohort-1',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-04-01',
    endDate: '2026-07-31',
    professorRole: 'PROFESSOR',
    settings: { displayName: 'Comisión 1' },
  };

  function withMembership(canWrite: boolean): void {
    facade.setMembership({
      courseCohortId: cohort.id,
      role: canWrite ? 'PROFESSOR' : 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite,
    });
  }

  function editor(): CohortStreakSettingsEditorComponent | null {
    return (
      (fixture.debugElement.query(By.directive(CohortStreakSettingsEditorComponent))
        ?.componentInstance as CohortStreakSettingsEditorComponent | undefined) ?? null
    );
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(async () => {
    streakValue = signal<CohortStreakSettings | undefined>(streakSettingsFixture());
    streakError = signal<unknown>(null);
    streakReload = vi.fn();
    saveStreaks = vi.fn(() => of(streakSettingsFixture()));
    requestedIds = [];
    await TestBed.configureTestingModule({
      imports: [CohortStreakSettingsPanelComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: CourseStreaksService,
          useValue: {
            settingsResource: (cohortId: () => string | undefined): object => {
              requestedIds.push(cohortId());
              return {
                hasValue: (): boolean => !streakError() && !!streakValue(),
                value: (): CohortStreakSettings | undefined => {
                  if (streakError()) throw new Error('Resource error');
                  return streakValue();
                },
                error: streakError,
                isLoading: (): boolean => false,
                reload: streakReload,
              };
            },
            saveSettings: saveStreaks,
          },
        },
        CohortContextFacade,
      ],
    }).compileComponents();

    facade = TestBed.inject(CohortContextFacade);
    facade.setCohort(cohort);
    withMembership(true);

    fixture = TestBed.createComponent(CohortStreakSettingsPanelComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('reads the streak settings of the current cohort and shows the editable editor', () => {
    expect(requestedIds).toEqual(['cohort-1']);
    expect(editor()).not.toBeNull();
    expect(editor()!.readOnly()).toBe(false);
    expect(editor()!.settings()).toEqual(streakSettingsFixture());
    expect(component.dirty()).toBe(false);
  });

  function saveDraft(): string[] {
    const results: string[] = [];
    component.saveDraft().subscribe(message => results.push(message));
    return results;
  }

  it('saves the complete streak configuration when the save bar asks', () => {
    const settings = streakSettingsFixture();
    settings.dailyGoal.enabled = true;
    saveStreaks.mockReturnValueOnce(of(settings));

    editor()!.updateEnabled('dailyGoal', true);
    expect(component.dirty()).toBe(true);
    const results = saveDraft();
    fixture.detectChanges();

    expect(saveStreaks).toHaveBeenCalledWith('cohort-1', settings);
    expect(results).toEqual(['']);
    expect(component.settings()).toEqual(settings);
    expect(editor()!.dirty()).toBe(false);
    expect(component.dirty()).toBe(false);
  });

  it('reflects the complete settings returned by the server after a successful save', () => {
    const savedSettings = { ...streakSettingsFixture(), timezone: 'UTC' };
    saveStreaks.mockReturnValueOnce(of(savedSettings));

    editor()!.updateEnabled('dailyGoal', true);
    saveDraft();
    fixture.detectChanges();

    expect(component.settings()).toEqual(savedSettings);
    expect(editor()!.dirty()).toBe(false);
  });

  it('sends nothing while there are no changes', () => {
    expect(saveDraft()).toEqual(['']);
    expect(saveStreaks).not.toHaveBeenCalled();
  });

  it('discards the draft', () => {
    editor()!.updateEnabled('dailyGoal', true);
    component.discard();

    expect(component.dirty()).toBe(false);
  });

  it('reports an invalid draft and marks its fields', () => {
    // A number can only be typed into a group that is switched on.
    editor()!.updateEnabled('dailyGoal', true);
    editor()!.updateNumber('dailyGoal', 'targetChallenges', '');
    expect(component.invalid()).toBe(true);

    component.showErrors();

    expect(editor()!.submitted()).toBe(true);
  });

  it('keeps the draft after a failed save and maps 400, 403 and 404 safely', () => {
    editor()!.updateEnabled('dailyGoal', true);
    for (const status of [400, 403, 404]) {
      saveStreaks.mockReturnValueOnce(
        throwError(
          () => new HttpErrorResponse({ status, error: { detail: 'Private backend detail' } }),
        ),
      );
      const [message] = saveDraft();
      expect(component.saving()).toBe(false);
      expect(message).toBe(
        es.t(
          `courses.streaks.errors.${status === 400 ? 'invalid' : status === 403 ? 'forbidden' : 'notFound'}`,
        ),
      );
      expect(message).not.toContain('Private backend detail');
    }
    expect(component.dirty()).toBe(true);
    expect(component.settings()).toEqual(streakSettingsFixture());
  });

  it('shows a failed load without reading an errored resource and offers a retry only when it helps', () => {
    streakError.set(new HttpErrorResponse({ status: 404 }));
    expect(() => fixture.detectChanges()).not.toThrow();

    expect(component.settings()).toBeUndefined();
    expect(editor()).toBeNull();
    expect(text()).toContain(es.t('courses.streaks.errors.notFound'));
    expect(component.retryAllowed()).toBe(false);

    streakError.set(new HttpErrorResponse({ status: 503 }));
    expect(component.retryAllowed()).toBe(true);
  });

  it('shows the settings read-only to a professor without write access', () => {
    withMembership(false);
    fixture.detectChanges();

    expect(editor()!.readOnly()).toBe(true);
  });

  it('blocks writes for archived cohorts, read-only teachers and invalid drafts', () => {
    editor()!.updateEnabled('dailyGoal', true);
    facade.setCohort({ ...cohort, status: 'ARCHIVED' });
    saveDraft();
    facade.setCohort(cohort);
    withMembership(false);
    saveDraft();
    withMembership(true);
    editor()!.updateNumber('dailyGoal', 'targetChallenges', '');
    saveDraft();

    expect(saveStreaks).not.toHaveBeenCalled();
  });

  it('prevents duplicate saves and does not count a pending save as unsaved changes', () => {
    const pending = new Subject<CohortStreakSettings>();
    saveStreaks.mockReturnValueOnce(pending);

    editor()!.updateEnabled('dailyGoal', true);
    saveDraft();
    fixture.detectChanges();
    saveDraft();

    expect(saveStreaks).toHaveBeenCalledTimes(1);
    expect(editor()!.saving()).toBe(true);
    expect(component.dirty()).toBe(false);

    pending.next(streakSettingsFixture());
    pending.complete();
    expect(component.saving()).toBe(false);
  });

  it('cancels a pending save when the panel is destroyed', () => {
    const pending = new Subject<CohortStreakSettings>();
    saveStreaks.mockReturnValueOnce(pending);

    editor()!.updateEnabled('dailyGoal', true);
    saveDraft();
    expect(pending.observed).toBe(true);
    fixture.destroy();

    expect(pending.observed).toBe(false);
    expect(component.saving()).toBe(false);
  });

  it('ignores the answer of a save that belongs to a cohort left behind', () => {
    const pending = new Subject<CohortStreakSettings>();
    saveStreaks.mockReturnValueOnce(pending);

    editor()!.updateEnabled('dailyGoal', true);
    saveDraft();
    facade.setCohort({ ...cohort, id: 'cohort-2' });
    pending.next({ ...streakSettingsFixture(), timezone: 'UTC' });
    pending.complete();

    expect(component.settings()?.timezone).not.toBe('UTC');
  });
});
