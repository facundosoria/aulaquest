import { DOCUMENT } from '@angular/common';
import { Injector, PLATFORM_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ExportService } from './export.service';

describe('ExportService', () => {
  let service: ExportService;

  beforeEach(() => {
    service = TestBed.inject(ExportService);
  });

  afterEach(() => {
    document.querySelectorAll('a[download]').forEach(anchor => anchor.remove());
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  /**
   * Replaces the global URL with a subclass that keeps the native constructor,
   * prototype and statics (`new URL()`, `URL.prototype`, `URL.canParse`) while
   * overriding only `createObjectURL`/`revokeObjectURL`. The base properties
   * are read-only in happy-dom, so they must not be mutated in place.
   */
  const stubUrl = (
    createObjectURLMock: ReturnType<typeof vi.fn>,
    revokeObjectURLMock: ReturnType<typeof vi.fn>,
  ): void => {
    class MockUrl extends URL {
      static override createObjectURL =
        createObjectURLMock as unknown as typeof URL.createObjectURL;
      static override revokeObjectURL =
        revokeObjectURLMock as unknown as typeof URL.revokeObjectURL;
    }
    vi.stubGlobal('URL', MockUrl);
  };

  it('should not touch the DOM outside the browser', () => {
    const createObjectURLMock = vi.fn();
    const revokeObjectURLMock = vi.fn();
    stubUrl(createObjectURLMock, revokeObjectURLMock);
    const createElementSpy = vi.spyOn(document, 'createElement');

    // Isolated injector: a providedIn:'root' singleton resolves PLATFORM_ID
    // from the environment injector (always 'browser'), so the override must
    // be provided together with the service in a fresh injector.
    const serverService = Injector.create({
      providers: [
        { provide: PLATFORM_ID, useValue: 'server' },
        { provide: DOCUMENT, useValue: document },
        ExportService,
      ],
    }).get(ExportService);

    serverService.exportToJson({ test: 123 }, 'parametros-catalogo');
    serverService.exportToCsv([{ key: 'PAR-01', val: 100 }], 'parametros-catalogo');

    expect(createObjectURLMock).not.toHaveBeenCalled();
    expect(revokeObjectURLMock).not.toHaveBeenCalled();
    expect(createElementSpy).not.toHaveBeenCalled();
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  describe('convertToCsv', () => {
    it('should return empty string when data is empty and no columns provided', () => {
      const result = service.convertToCsv([]);
      expect(result).toBe('');
    });

    it('should return header row when data is empty but columns are provided', () => {
      const columns = [
        { key: 'paramKey', header: 'Clave' },
        { key: 'value', header: 'Valor' },
      ];
      const result = service.convertToCsv([], columns);
      expect(result).toBe('"Clave","Valor"');
    });

    it('should convert an array of objects to CSV with inferred headers', () => {
      const data = [
        { key: 'PAR-01', name: 'XP base', version: 1 },
        { key: 'PAR-13', name: 'Reintentos', version: 3 },
      ];

      const result = service.convertToCsv(data);
      const expected =
        '"key","name","version"\r\n' + '"PAR-01","XP base","1"\r\n' + '"PAR-13","Reintentos","3"';

      expect(result).toBe(expected);
    });

    it('should separate the fields with the given delimiter, keeping commas inside the values', () => {
      const data = [{ name: 'XP base, media', score: '66,7' }];

      const result = service.convertToCsv(data, undefined, ';');

      expect(result).toBe('"name";"score"\r\n"XP base, media";"66,7"');
    });

    it('should properly escape quotes and commas in CSV values', () => {
      const data = [{ key: 'PAR-01', description: 'XP base, con "dificultad" media' }];

      const result = service.convertToCsv(data);
      expect(result).toContain('"XP base, con ""dificultad"" media"');
    });

    it('should neutralize a text that a spreadsheet would run as a formula, keeping numbers', () => {
      const data = [
        { name: '=HYPERLINK("http://x","y")', lastName: '+1', other: '-cmd', at: '@SUM(A1)' },
        { name: 'Ana', lastName: 'Pérez', other: -5, at: 'a@b.com' },
      ];

      const result = service.convertToCsv(data);

      expect(result).toContain(`"'=HYPERLINK(""http://x"",""y"")","'+1","'-cmd","'@SUM(A1)"`);
      expect(result).toContain('"Ana","Pérez","-5","a@b.com"');
    });

    it('should handle complex object/JSON values by stringifying them', () => {
      const data = [{ key: 'PAR-01', value: { easy: 100, hard: 500 } }];

      const result = service.convertToCsv(data);
      expect(result).toContain('"{""easy"":100,""hard"":500}"');
    });
  });

  describe('exportToJson & exportToCsv download triggers', () => {
    it('should trigger download when exporting JSON', async () => {
      vi.useFakeTimers();
      const createObjectURLMock = vi.fn().mockReturnValue('blob:http://localhost/mock-uuid');
      const revokeObjectURLMock = vi.fn();
      stubUrl(createObjectURLMock, revokeObjectURLMock);

      const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockReturnValue(undefined);
      const createElementSpy = vi.spyOn(document, 'createElement');

      service.exportToJson({ test: 123 }, 'parametros-catalogo');
      // Advance exactly the deferred cleanup delay while URL is still stubbed:
      // happy-dom has no revokeObjectURL, so running it after the test would
      // raise an unhandled error and fail the next specs.
      await vi.advanceTimersByTimeAsync(100);

      expect(createObjectURLMock).toHaveBeenCalled();
      expect(revokeObjectURLMock).toHaveBeenCalledWith('blob:http://localhost/mock-uuid');
      expect(clickSpy).toHaveBeenCalled();

      const blob = createObjectURLMock.mock.calls[0]?.[0] as Blob;
      expect(blob.type).toBe('application/json;charset=utf-8;');
      expect(await blob.text()).toContain('"test": 123');

      const anchor = createElementSpy.mock.results[0]?.value as HTMLAnchorElement;
      expect(anchor.download).toBe('parametros-catalogo.json');
    });

    it('should trigger download when exporting CSV', async () => {
      vi.useFakeTimers();
      const createObjectURLMock = vi.fn().mockReturnValue('blob:http://localhost/mock-uuid');
      const revokeObjectURLMock = vi.fn();
      stubUrl(createObjectURLMock, revokeObjectURLMock);

      const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockReturnValue(undefined);
      const createElementSpy = vi.spyOn(document, 'createElement');

      service.exportToCsv([{ key: 'PAR-01', val: 100 }], 'parametros-catalogo');
      await vi.advanceTimersByTimeAsync(100);

      expect(createObjectURLMock).toHaveBeenCalled();
      expect(revokeObjectURLMock).toHaveBeenCalledWith('blob:http://localhost/mock-uuid');
      expect(clickSpy).toHaveBeenCalled();

      const blob = createObjectURLMock.mock.calls[0]?.[0] as Blob;
      expect(blob.type).toBe('text/csv;charset=utf-8;');
      expect(await blob.text()).toBe('"key","val"\r\n"PAR-01","100"');

      const anchor = createElementSpy.mock.results[0]?.value as HTMLAnchorElement;
      expect(anchor.download).toBe('parametros-catalogo.csv');
    });
  });
});
