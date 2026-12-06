import { HttpErrorResponse } from '@angular/common/http';
import { effect } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../http/http-generic.service';
import { HelpStepImageService } from './help-step-image.service';

describe('HelpStepImageService', () => {
  it('downloads once per id and revokes object URLs on reset', () => {
    const response = new Subject<Blob>();
    const getBlob = vi.fn().mockReturnValue(response);
    const create = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test');
    const revoke = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { getBlob } }],
    });
    const service = TestBed.inject(HelpStepImageService);
    service.preload('one');
    service.preload('one');
    expect(getBlob).toHaveBeenCalledTimes(1);
    response.next(new Blob());
    expect(service.sources().get('one')).toEqual({ status: 'ready', url: 'blob:test' });
    service.reset();
    expect(revoke).toHaveBeenCalledWith('blob:test');
    create.mockRestore();
    revoke.mockRestore();
  });

  it('FR-029: frees an image when its last holder lets go, not before', () => {
    const response = new Subject<Blob>();
    const create = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:held');
    const revoke = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: { getBlob: (): Subject<Blob> => response } },
      ],
    });
    const service = TestBed.inject(HelpStepImageService);
    const first = service.retain(['one']);
    const second = service.retain(['one']);
    service.preload('one');
    response.next(new Blob());
    first();
    first();
    expect(revoke).not.toHaveBeenCalled();
    expect(service.sources().get('one')?.status).toBe('ready');
    second();
    expect(revoke).toHaveBeenCalledWith('blob:held');
    expect(service.sources().has('one')).toBe(false);
    create.mockRestore();
    revoke.mockRestore();
  });

  it('FR-029: letting go of an image still downloading cancels the download', () => {
    const response = new Subject<Blob>();
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: { getBlob: (): Subject<Blob> => response } },
      ],
    });
    const service = TestBed.inject(HelpStepImageService);
    const release = service.retain(['one']);
    service.preload('one');
    expect(response.observed).toBe(true);
    release();
    expect(response.observed).toBe(false);
    expect(service.sources().has('one')).toBe(false);
  });

  it('tries a failed download again, but not an unavailable image', () => {
    const responses = [new Subject<Blob>(), new Subject<Blob>(), new Subject<Blob>()];
    const getBlob = vi.fn();
    getBlob.mockImplementation(() => responses[getBlob.mock.calls.length - 1]);
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { getBlob } }],
    });
    const service = TestBed.inject(HelpStepImageService);
    service.preload('flaky');
    responses[0].error(new HttpErrorResponse({ status: 500 }));
    service.preload('flaky');
    expect(getBlob).toHaveBeenCalledTimes(2);
    service.preload('gone');
    responses[2].error(new HttpErrorResponse({ status: 404 }));
    service.preload('gone');
    expect(getBlob).toHaveBeenCalledTimes(3);
    service.reset();
  });

  it.each([
    [401, 'unavailable'],
    [403, 'unavailable'],
    [404, 'unavailable'],
    [500, 'failed'],
    [0, 'failed'],
  ])('maps %s to %s', (status, expected) => {
    const response = new Subject<Blob>();
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: { getBlob: (): Subject<Blob> => response } },
      ],
    });
    const service = TestBed.inject(HelpStepImageService);
    service.preload('one');
    response.error(new HttpErrorResponse({ status }));
    expect(service.sources().get('one')?.status).toBe(expected);
    service.reset();
  });

  it('does not tie an effect that calls preload to the state of other images', () => {
    const getBlob = vi.fn(() => new Subject<Blob>());
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { getBlob } }],
    });
    const service = TestBed.inject(HelpStepImageService);
    let runs = 0;
    TestBed.runInInjectionContext(() =>
      effect(() => {
        runs++;
        service.preload('one');
      }),
    );
    TestBed.tick();
    expect(runs).toBe(1);
    service.preload('other');
    TestBed.tick();
    expect(runs).toBe(1);
    service.reset();
  });
});
