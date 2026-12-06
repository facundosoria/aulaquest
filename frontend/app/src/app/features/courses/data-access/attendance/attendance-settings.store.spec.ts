import { HttpResourceRef } from '@angular/common/http';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of } from 'rxjs';
import { vi } from 'vitest';

import { AttendanceService } from './attendance.service';
import { AttendanceSettings, AttendanceStatus } from './attendance.models';
import { AttendanceSettingsStore } from './attendance-settings.store';

function status(id: string, overrides: Partial<AttendanceStatus> = {}): AttendanceStatus {
  return {
    id,
    code: id.toUpperCase(),
    name: id,
    letter: id.charAt(0).toUpperCase(),
    color: 'GRAY',
    value: 1,
    systemDefined: false,
    active: true,
    sortOrder: 0,
    ...overrides,
  };
}

const PRESENT = status('present', { code: 'PRESENT', systemDefined: true });
const ABSENT = status('absent', { code: 'ABSENT', systemDefined: true, value: 0 });
const LATE = status('late');
const RETIRED = status('retired', { active: false });

function settings(
  statuses: AttendanceStatus[] = [PRESENT, ABSENT, LATE, RETIRED],
): AttendanceSettings {
  return {
    entryMode: 'CHECKS',
    nextStudentKey: 'ArrowDown',
    absenceThresholdType: 'COUNT',
    absenceThresholdCount: 10,
    absenceThresholdPercent: 50,
    qrStepSeconds: 4,
    alertRules: [],
    statuses,
  };
}

describe('AttendanceSettingsStore', () => {
  let value: WritableSignal<AttendanceSettings | undefined>;
  let error: WritableSignal<unknown>;
  let loading: WritableSignal<boolean>;
  let reload: ReturnType<typeof vi.fn>;
  let requestedCohort: () => string | undefined;
  let service: {
    settings: ReturnType<typeof vi.fn>;
    updateSettings: ReturnType<typeof vi.fn>;
    createStatus: ReturnType<typeof vi.fn>;
    updateStatus: ReturnType<typeof vi.fn>;
    deleteStatus: ReturnType<typeof vi.fn>;
  };
  let store: AttendanceSettingsStore;

  beforeEach(() => {
    value = signal<AttendanceSettings | undefined>(settings());
    error = signal<unknown>(undefined);
    loading = signal(false);
    reload = vi.fn();
    service = {
      settings: vi.fn((cohortId: () => string | undefined) => {
        requestedCohort = cohortId;
        return {
          value,
          hasValue: () => error() === undefined && value() !== undefined,
          error,
          isLoading: loading,
          reload,
          set: (next: AttendanceSettings | undefined) => value.set(next),
        } as unknown as HttpResourceRef<AttendanceSettings | undefined>;
      }),
      updateSettings: vi.fn(),
      createStatus: vi.fn(),
      updateStatus: vi.fn(),
      deleteStatus: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [AttendanceSettingsStore, { provide: AttendanceService, useValue: service }],
    });
    store = TestBed.inject(AttendanceSettingsStore);
    store.cohortId.set('cohort-1');
  });

  it('reads the settings of the cohort it is given', () => {
    expect(requestedCohort()).toBe('cohort-1');
    expect(store.settings()?.qrStepSeconds).toBe(4);
  });

  it('lists every status and offers only the active ones', () => {
    expect(store.statuses()).toEqual([PRESENT, ABSENT, LATE, RETIRED]);
    expect(store.activeStatuses()).toEqual([PRESENT, ABSENT, LATE]);
  });

  it('splits the statuses into present, absent and tags', () => {
    expect(store.groups().present).toBe(PRESENT);
    expect(store.groups().absent).toBe(ABSENT);
    expect(store.groups().tags).toEqual([LATE]);
  });

  it('has no statuses while the settings are not loaded', () => {
    value.set(undefined);

    expect(store.statuses()).toEqual([]);
    expect(store.activeStatuses()).toEqual([]);
  });

  it('reports the loading and the error of the read', () => {
    loading.set(true);
    expect(store.isLoading()).toBe(true);
    expect(store.hasError()).toBe(false);

    error.set(new Error('down'));
    expect(store.hasError()).toBe(true);
  });

  it('reloads the settings on demand', () => {
    store.reload();

    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('keeps the saved settings for every screen', async () => {
    const saved = settings([PRESENT, ABSENT]);
    service.updateSettings.mockReturnValue(of(saved));
    const { statuses: _ignored, ...request } = saved;

    await firstValueFrom(store.saveSettings(request));

    expect(service.updateSettings).toHaveBeenCalledWith('cohort-1', request);
    expect(store.settings()).toBe(saved);
  });

  it('adds a created status at the end', async () => {
    const created = status('justified');
    service.createStatus.mockReturnValue(of(created));

    await firstValueFrom(store.createStatus({ name: 'justified', letter: 'J', color: 'BLUE' }));

    expect(store.statuses()[4]).toBe(created);
    expect(store.statuses().length).toBe(5);
  });

  it('replaces an updated status in its place', async () => {
    const renamed = { ...LATE, name: 'Tarde' };
    service.updateStatus.mockReturnValue(of(renamed));

    await firstValueFrom(store.updateStatus(LATE.id, { name: 'Tarde' }));

    expect(service.updateStatus).toHaveBeenCalledWith('cohort-1', LATE.id, { name: 'Tarde' });
    expect(store.statuses()[2]).toBe(renamed);
  });

  it('removes a deleted status, forcing it when asked', async () => {
    service.deleteStatus.mockReturnValue(of(undefined));

    await firstValueFrom(store.deleteStatus(RETIRED.id, true));

    expect(service.deleteStatus).toHaveBeenCalledWith('cohort-1', RETIRED.id, true);
    expect(store.statuses().map(item => item.id)).not.toContain(RETIRED.id);
  });

  it('does not invent settings when a status changes before they load', async () => {
    value.set(undefined);
    service.createStatus.mockReturnValue(of(status('new')));

    await firstValueFrom(store.createStatus({ name: 'new', letter: 'N', color: 'RED' }));

    expect(store.settings()).toBeUndefined();
  });

  it('refuses to write without a cohort', () => {
    store.cohortId.set(undefined);

    expect(() => store.deleteStatus(LATE.id)).toThrow('The attendance settings have no cohort yet');
    expect(service.deleteStatus).not.toHaveBeenCalled();
  });
});
