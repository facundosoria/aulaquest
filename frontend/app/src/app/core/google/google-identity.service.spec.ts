import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import { environment } from '../../../environments/environment';
import { GoogleIdentityService } from './google-identity.service';

describe('GoogleIdentityService.render', () => {
  const originalClientId = environment.googleClientId;
  let resize: () => void = () => undefined;
  let renderButton: Mock<(parent: HTMLElement, options: Record<string, unknown>) => void>;
  let host: HTMLElement;
  let service: GoogleIdentityService;
  let width = 300;
  let browserWindow: Window;
  let originalGoogle: Window['google'];

  beforeEach(() => {
    width = 300;
    browserWindow = TestBed.inject(DOCUMENT).defaultView ?? window;
    originalGoogle = browserWindow.google;
    environment.googleClientId = 'test-client-id';
    renderButton = vi.fn<(parent: HTMLElement, options: Record<string, unknown>) => void>();
    browserWindow.google = { accounts: { id: { initialize: vi.fn(), renderButton } } };
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: () => void) {
          resize = callback;
        }
        observe = vi.fn();
        disconnect = vi.fn();
      },
    );
    host = document.createElement('div');
    Object.defineProperty(host, 'clientWidth', { get: () => width });
    // The first inject of a file compiles Angular: do it in the hook, not under the 5 s of a test.
    service = TestBed.inject(GoogleIdentityService);
  });

  afterEach(() => {
    environment.googleClientId = originalClientId;
    browserWindow.google = originalGoogle;
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it("draws Google's button again when the button it covers changes width", async () => {
    await service.render(host, 'continue_with', () => undefined);
    expect(renderButton).toHaveBeenLastCalledWith(host, expect.objectContaining({ width: 300 }));

    width = 220;
    resize();

    expect(renderButton).toHaveBeenCalledTimes(2);
    expect(renderButton).toHaveBeenLastCalledWith(host, expect.objectContaining({ width: 220 }));
  });

  it("asks Google for its button in the app's language", async () => {
    await service.render(host, 'continue_with', () => undefined, 'en');
    expect(renderButton).toHaveBeenLastCalledWith(host, expect.objectContaining({ locale: 'en' }));
  });

  it('does not draw it again when the width is the same', async () => {
    await service.render(host, 'continue_with', () => undefined);

    resize();

    expect(renderButton).toHaveBeenCalledTimes(1);
  });
});
