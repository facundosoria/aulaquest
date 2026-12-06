import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';

/** A browser the person chose to remember after the second factor. */
export interface TrustedDevice {
  id: string;
  /** What the person called it, or null while it only has the automatic label. */
  name: string | null;
  device: string;
  browser: string;
  ipAddress: string | null;
  country: string | null;
  city: string | null;
  createdAt: string;
  lastUsedAt: string;
  /** The browser making the request. */
  current: boolean;
}

/** The person's trusted devices and the limit the administrator set. */
export interface TrustedDevicesList {
  /** Most devices a person may keep. Zero means the feature is turned off. */
  maxDevices: number;
  /** How many old devices this read removed because the limit went down. */
  trimmed: number;
  items: TrustedDevice[];
}

/**
 * Trusted-device calls. The card does not use this; the panel does, and it explains every failed
 * command itself (next to the name field, or in its own toast), so none is toasted here.
 */
@Injectable({ providedIn: 'root' })
export class TrustedDevicesApi {
  private readonly http = inject(HttpGenericService);

  /**
   * The person's trusted devices as a resource: `reload()` re-reads them. It carries
   * `SKIP_ERROR_TOAST`: the card explains a failed read itself (retry, or a stale-list warning).
   */
  listResource(): HttpResourceRef<TrustedDevicesList | undefined> {
    return this.http.resource<TrustedDevicesList>(() => ({
      url: API.trustedDevices,
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    }));
  }

  /** Sends the name unchanged; the server trims it, clears null/empty/blank names and returns the updated item. */
  rename(id: string, name: string | null): Observable<TrustedDevice> {
    return this.http.patch<TrustedDevice, { name: string | null }>(
      API.trustedDevice(id),
      { name },
      { context: skipErrorToast() },
    );
  }

  /** Stops trusting one device. It will ask for the second factor at its next login. */
  revoke(id: string): Observable<void> {
    return this.http.delete<void>(API.trustedDevice(id), { context: skipErrorToast() });
  }

  /** Stops trusting every device, including this one. */
  revokeAll(): Observable<void> {
    return this.http.delete<void>(API.trustedDevices, { context: skipErrorToast() });
  }
}
