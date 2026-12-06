import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import {
  SKIP_ERROR_TOAST,
  SKIP_SERVICE_UNAVAILABLE_RETRY,
} from '../../../../core/interceptors/auth.interceptor';
import { IntegrityContactRequest, IntegrityContactResponse } from './integrity-contact.models';
import { IntegrityContactService, integrityContactEndpoint } from './integrity-contact.service';

describe('integrity contact endpoint (HU117)', () => {
  it('posts to the professor-only contact path of the alert, with no student in the path', () => {
    expect(integrityContactEndpoint('eval-1', 'flag-9')).toBe(
      '/theoretical-challenge/corrections/integrity/eval-1/flags/flag-9/contact',
    );
  });
});

describe('IntegrityContactService.contact (HU117)', () => {
  it('sends only the message as the body and reads the acknowledgement', () => {
    const acknowledgement = { contactId: 'c-1', flagStatus: 'CONTACTED', notified: false };
    const post = vi.fn().mockReturnValue(of(acknowledgement));
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { post } }],
    });

    let received: IntegrityContactResponse | undefined;
    TestBed.inject(IntegrityContactService)
      .contact('eval-1', 'flag-9', 'Pasa por mi consulta.')
      .subscribe(response => (received = response));

    const [path, body] = post.mock.calls[0] as [string, IntegrityContactRequest, unknown];
    expect(path).toBe('/theoretical-challenge/corrections/integrity/eval-1/flags/flag-9/contact');
    expect(body).toEqual({ message: 'Pasa por mi consulta.' });
    expect(received).toEqual(acknowledgement);
  });

  it('skips the global error toast, because the form shows the failure next to the message', () => {
    const post = vi.fn().mockReturnValue(of({}));
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { post } }],
    });

    TestBed.inject(IntegrityContactService).contact('eval-1', 'flag-9', 'Hola').subscribe();

    const options = post.mock.calls[0][2] as { context: { get(token: unknown): boolean } };
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(options.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(true);
  });
});
