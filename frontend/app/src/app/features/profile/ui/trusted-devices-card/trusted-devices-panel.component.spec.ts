import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  TrustedDevice,
  TrustedDevicesApi,
  TrustedDevicesList,
} from '../../data-access/trusted-devices.api';
import { TrustedDevicesPanelComponent } from './trusted-devices-panel.component';

function problem(slug: string, status = 404): ApiError {
  const body = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: slug,
    status,
    detail: '',
    instance: '',
    requestId: '',
  } as ProblemDetails;
  return new ApiError(body, slug as never);
}

const DEVICE: TrustedDevice = {
  id: 'd1',
  name: null,
  device: 'Windows',
  browser: 'Chrome',
  ipAddress: null,
  country: null,
  city: null,
  createdAt: '2026-10-01T10:00:00Z',
  lastUsedAt: '2026-10-02T10:00:00Z',
  current: true,
};

interface PanelInternals {
  list(): { items: TrustedDevice[] } | null;
  busy(): boolean;
  loadFailed(): boolean;
  reload(): void;
  revokeOne(device: TrustedDevice): void;
  rename(device: TrustedDevice, name: string | null): void;
  editingId: { set(id: string | null): void; (): string | null };
  renameBusy(): boolean;
  renameError(): string | null;
  revokeAll(): void;
}

const LIST: TrustedDevicesList = { maxDevices: 5, trimmed: 0, items: [DEVICE] };

describe('TrustedDevicesPanelComponent', () => {
  /** Stand-in for the `HttpResourceRef` of the list: a failed read drops the value, like the real one. */
  const value = signal<TrustedDevicesList | undefined>(undefined);
  const error = signal<unknown>(undefined);
  const isLoading = signal(false);
  const reload = vi.fn<() => void>();
  const resource = {
    value,
    error,
    isLoading,
    hasValue: (): boolean => value() !== undefined && !error(),
    reload,
  };

  let fixture: ComponentFixture<TrustedDevicesPanelComponent>;
  let api: {
    listResource: ReturnType<typeof vi.fn>;
    revoke: ReturnType<typeof vi.fn>;
    revokeAll: ReturnType<typeof vi.fn>;
    rename: ReturnType<typeof vi.fn>;
  };
  let toast: Record<'success' | 'error' | 'warning', ReturnType<typeof vi.fn>>;

  const panel = (): PanelInternals => fixture.componentInstance as never;

  function create(): void {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: TrustedDevicesApi, useValue: api },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(TrustedDevicesPanelComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    value.set(LIST);
    error.set(undefined);
    isLoading.set(false);
    reload.mockReset();
    api = {
      listResource: vi.fn(() => resource),
      revoke: vi.fn(() => of(undefined)),
      revokeAll: vi.fn(() => of(undefined)),
      rename: vi.fn((id: string, name: string | null) => of({ ...DEVICE, id, name })),
    };
    toast = { success: vi.fn(), error: vi.fn(), warning: vi.fn() };
  });

  it('shows the card while the limit is above zero', () => {
    create();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-trusted-devices-card'),
    ).not.toBeNull();
  });

  it('hides the whole section when the administrator sets the limit to zero', () => {
    value.set({ maxDevices: 0, trimmed: 0, items: [] });
    create();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-trusted-devices-card'),
    ).toBeNull();
  });

  it('shows the list the resource answered', () => {
    create();

    expect(panel().list()?.items).toHaveLength(1);
    expect(panel().loadFailed()).toBe(false);
    expect(api.listResource).toHaveBeenCalledOnce();
  });

  it('has nothing to show and no failure while the first read is loading', () => {
    value.set(undefined);
    isLoading.set(true);
    create();

    expect(panel().list()).toBeNull();
    expect(panel().loadFailed()).toBe(false);
  });

  it('marks the first read as failed and retries on request', () => {
    value.set(undefined);
    error.set(problem('service-unavailable', 503));
    create();
    expect(panel().loadFailed()).toBe(true);
    expect(toast.warning).not.toHaveBeenCalled();
    reload.mockImplementation(() => {
      error.set(undefined);
      value.set(LIST);
    });

    panel().reload();

    expect(reload).toHaveBeenCalledOnce();
    expect(panel().loadFailed()).toBe(false);
    expect(panel().list()).not.toBeNull();
  });

  it('keeps the list and warns when a later refresh fails', () => {
    create();

    value.set(undefined);
    error.set(problem('service-unavailable', 503));
    fixture.detectChanges();

    expect(panel().loadFailed()).toBe(false);
    expect(panel().list()?.items).toHaveLength(1);
    expect(toast.warning).toHaveBeenCalledWith(expect.stringContaining('actualiz'));
  });

  it('shows the new list when a refresh answers with other data', () => {
    create();

    value.set({ ...LIST, items: [DEVICE, { ...DEVICE, id: 'd2', current: false }] });

    expect(panel().list()?.items).toHaveLength(2);
  });

  it('revokes one device, confirms with a toast and reloads', () => {
    create();

    panel().revokeOne(DEVICE);

    expect(api.revoke).toHaveBeenCalledWith('d1');
    expect(toast.success).toHaveBeenCalledWith('Dispositivo revocado');
    expect(reload).toHaveBeenCalledOnce();
    expect(panel().busy()).toBe(false);
  });

  it('revokes all devices, confirms with a toast and reloads', () => {
    create();

    panel().revokeAll();

    expect(api.revokeAll).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledWith('Dispositivos revocados');
    expect(reload).toHaveBeenCalledOnce();
  });

  it('tells the person the device was already gone and reloads on a 404', () => {
    create();
    api.revoke.mockReturnValue(throwError(() => problem('trusted-device-not-found')));

    panel().revokeOne(DEVICE);

    expect(toast.warning).toHaveBeenCalledWith(expect.stringContaining('ya no estaba'));
    expect(toast.error).not.toHaveBeenCalled();
    expect(reload).toHaveBeenCalledOnce();
  });

  it('shows an error toast and leaves the list intact on any other failure', () => {
    create();
    api.revokeAll.mockReturnValue(throwError(() => problem('service-unavailable', 503)));

    panel().revokeAll();

    expect(toast.error).toHaveBeenCalledOnce();
    expect(toast.success).not.toHaveBeenCalled();
    expect(reload).not.toHaveBeenCalled();
    expect(panel().list()?.items).toHaveLength(1);
    expect(panel().busy()).toBe(false);
  });

  it('renames a device, updates the row, closes the editor and confirms with a toast', () => {
    create();
    panel().editingId.set('d1');

    panel().rename(DEVICE, 'Notebook de casa');

    expect(api.rename).toHaveBeenCalledWith('d1', 'Notebook de casa');
    expect(panel().list()?.items[0]).toMatchObject({ id: 'd1', name: 'Notebook de casa' });
    expect(panel().editingId()).toBeNull();
    expect(panel().renameBusy()).toBe(false);
    expect(toast.success).toHaveBeenCalledWith('Nombre guardado');
    expect(reload).not.toHaveBeenCalled();
  });

  it('clears the name by sending null', () => {
    create();

    panel().rename(DEVICE, null);

    expect(api.rename).toHaveBeenCalledWith('d1', null);
  });

  it('keeps the editor open with an inline message on a validation error', () => {
    create();
    panel().editingId.set('d1');
    api.rename.mockReturnValue(throwError(() => problem('validation', 400)));

    panel().rename(DEVICE, 'x');

    expect(panel().editingId()).toBe('d1');
    expect(panel().renameError()).toBe('profile.trustedDevices.nameInvalid');
    expect(toast.error).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('warns and reloads when the device is gone', () => {
    create();
    panel().editingId.set('d1');
    api.rename.mockReturnValue(throwError(() => problem('trusted-device-not-found')));

    panel().rename(DEVICE, 'x');

    expect(toast.warning).toHaveBeenCalledWith(expect.stringContaining('ya no estaba'));
    expect(panel().editingId()).toBeNull();
    expect(reload).toHaveBeenCalledOnce();
  });

  it('shows an error toast and leaves the row as it was on any other failure', () => {
    create();
    panel().editingId.set('d1');
    api.rename.mockReturnValue(throwError(() => problem('service-unavailable', 503)));

    panel().rename(DEVICE, 'x');

    expect(toast.error).toHaveBeenCalledOnce();
    expect(panel().list()?.items[0].name).toBeNull();
    expect(panel().editingId()).toBeNull();
    expect(panel().renameBusy()).toBe(false);
  });

  it('clears a previous validation message when it tries again', () => {
    create();
    api.rename.mockReturnValueOnce(throwError(() => problem('validation', 400)));
    panel().rename(DEVICE, 'x');
    expect(panel().renameError()).not.toBeNull();

    panel().rename(DEVICE, 'ok');

    expect(panel().renameError()).toBeNull();
  });
});
