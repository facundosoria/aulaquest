import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';

import { CorrectorInputsService, keyTermsPath } from './corrector-inputs.service';
import { CORRECTIONS_PATH } from './manual-correction.service';

interface ResourceRequest {
  readonly url: string;
  readonly context: HttpContext;
}

describe('CorrectorInputsService', () => {
  const put = vi.fn((_url: string, _body: unknown, _options: { context: HttpContext }) => of({}));
  const resource = vi.fn((_request: () => ResourceRequest | undefined) => ({ reload: vi.fn() }));

  const service = (): CorrectorInputsService => {
    put.mockClear();
    resource.mockClear();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { put, resource } }],
    });
    return TestBed.inject(CorrectorInputsService);
  };

  const lastRequest = (): (() => ResourceRequest | undefined) => resource.mock.calls.at(-1)![0];

  it('builds the endpoint with the id escaped', () => {
    expect(keyTermsPath('a/b')).toBe(`${CORRECTIONS_PATH}/a%2Fb/key-terms`);
  });

  it('reads the key terms quietly, and nothing without a correction', () => {
    const inputs = service();
    let id: string | undefined = 'corr-1';
    inputs.keyTermsResource(() => id);

    const request = lastRequest()();
    expect(request?.url).toBe(keyTermsPath('corr-1'));
    expect(request?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    id = undefined;
    expect(lastRequest()()).toBeUndefined();
  });

  it('saves the key terms as plain copies, quietly', () => {
    const inputs = service();
    const synonyms = ['middleware'];

    inputs.saveKeyTerms('corr-1', [{ term: 'interceptor', synonyms }]).subscribe();

    const [url, body, options] = put.mock.calls[0];
    expect(url).toBe(keyTermsPath('corr-1'));
    expect(body).toEqual({ keyTerms: [{ term: 'interceptor', synonyms: ['middleware'] }] });
    expect((body as { keyTerms: { synonyms: string[] }[] }).keyTerms[0].synonyms).not.toBe(
      synonyms,
    );
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
