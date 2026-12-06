import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../core/i18n';
import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import {
  CalibrationGlossaryService,
  GlossaryResponse,
  glossaryLangOf,
} from './calibration-glossary';

const body = (lang: string, name: string): GlossaryResponse => ({
  lang,
  version: 1,
  terms: [{ id: 'peso', name, brief: `brief ${lang}`, extended: `extended ${lang}` }],
});

describe('CalibrationGlossaryService', () => {
  let http: HttpTestingController;
  let service: CalibrationGlossaryService;
  let i18n: I18nPort;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    http = TestBed.inject(HttpTestingController);
    i18n = TestBed.inject(I18nPort);
    service = TestBed.inject(CalibrationGlossaryService);
  });

  afterEach(() => http.verify());

  async function flush(lang: string, name: string): Promise<void> {
    TestBed.tick();
    const request = http.expectOne(req => req.url.endsWith('/llm/calibration-glossary'));
    expect(request.request.params.get('lang')).toBe(lang);
    request.flush(body(lang, name));
    await Promise.resolve();
    TestBed.tick();
  }

  it('reads the glossary in the active language and serves each term by id', async () => {
    const peso = service.term('peso');
    expect(peso()).toBeUndefined();

    await flush('es', 'Peso');

    expect(peso()).toEqual({
      id: 'peso',
      name: 'Peso',
      brief: 'brief es',
      extended: 'extended es',
    });
    expect(service.term('nope')()).toBeUndefined();
  });

  it('reads it again, in the new language, when the language changes', async () => {
    await flush('es', 'Peso');
    await i18n.setLang('en');

    await flush('en', 'Weight');

    expect(service.term('peso')()?.name).toBe('Weight');
  });

  it('draws nothing, and tells nothing, when the glossary cannot be read', async () => {
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/llm/calibration-glossary'))
      .flush({}, { status: 500, statusText: 'Server Error' });
    await Promise.resolve();
    TestBed.tick();

    expect(service.terms()).toEqual([]);
    expect(service.term('peso')()).toBeUndefined();
  });

  it('asks Spanish for a language the glossary does not have', () => {
    expect(glossaryLangOf('fr')).toBe('es');
    expect(glossaryLangOf('pt')).toBe('pt');
    expect(glossaryLangOf('en')).toBe('en');
  });
});
