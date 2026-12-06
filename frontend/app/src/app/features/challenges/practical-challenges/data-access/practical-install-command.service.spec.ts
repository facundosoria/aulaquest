import { beforeEach, describe, expect, it } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { switchableI18n } from '../../../../core/i18n/i18n-testing';
import {
  PracticalInstallCommandService,
  practicalInstallCommandEndpoint,
} from './practical-install-command.service';

describe('PracticalInstallCommandService', () => {
  let controller: HttpTestingController;
  let service: PracticalInstallCommandService;
  let seenToastSkip: boolean | undefined;

  beforeEach(() => {
    seenToastSkip = undefined;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(
          withInterceptors([
            (req, next): ReturnType<typeof next> => {
              seenToastSkip = req.context.get(SKIP_ERROR_TOAST);
              return next(req);
            },
          ]),
        ),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PracticalInstallCommandService);
  });

  const settle = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

  const pending = (): ReturnType<HttpTestingController['match']> => {
    TestBed.tick();
    return controller.match(req => req.url.endsWith(practicalInstallCommandEndpoint()));
  };

  it('asks nothing until a screen enables it', () => {
    expect(pending()).toHaveLength(0);
    expect(service.command()).toBeNull();
  });

  it('reads and trims the public installer command without surfacing a global toast', async () => {
    service.enable();
    const [request] = pending();
    expect(practicalInstallCommandEndpoint()).toBe(
      '/practical-challenge/public/assessment/launch/install-command',
    );
    expect(seenToastSkip).toBe(true);
    request.flush('  curl -fsSL https://example.test/install | sh\n');
    await settle();
    expect(service.command()).toBe('curl -fsSL https://example.test/install | sh');
  });

  it('reads it once for the session, however many screens enable it', () => {
    service.enable();
    expect(pending()).toHaveLength(1);
    service.enable();
    expect(pending()).toHaveLength(0);
  });

  it('is null when the command has not been published', async () => {
    service.enable();
    pending()[0].flush('');
    await settle();
    expect(service.command()).toBeNull();
  });

  it('is null when the endpoint fails', async () => {
    service.enable();
    pending()[0].flush('offline', { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(service.command()).toBeNull();
  });

  it('asks for the command in the language of the page, and again when it changes', async () => {
    const i18n = switchableI18n();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: I18nPort, useValue: i18n },
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(PracticalInstallCommandService);

    service.enable();
    const [first] = pending();
    expect(first.request.params.get('lang')).toBe(i18n.lang());
    first.flush('curl one | sh');
    await settle();

    await i18n.setLang('pt');
    const [second] = pending();
    expect(second.request.params.get('lang')).toBe('pt');
  });
});
