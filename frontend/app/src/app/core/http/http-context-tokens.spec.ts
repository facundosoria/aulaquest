import { HttpContext, HttpContextToken } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST, skipErrorToast, withSkipErrorToast } from './http-context-tokens';

/** Another value a request's context may carry (case conversion, a retry mark). */
const MARK = new HttpContextToken<string>(() => '');

describe('http-context-tokens', () => {
  it('marks SKIP_ERROR_TOAST as true by default in skipErrorToast', () => {
    const context = skipErrorToast();
    expect(context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('produces a new HttpContext instance each time by default', () => {
    const first = skipErrorToast();
    const second = skipErrorToast();
    expect(first).not.toBe(second);
  });

  it('sets SKIP_ERROR_TOAST on an existing HttpContext if provided', () => {
    const existing = new HttpContext();
    const result = skipErrorToast(existing);
    expect(result).toBe(existing);
    expect(result.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  describe('withSkipErrorToast', () => {
    it('turns a URL into a request that skips the toast', () => {
      const request = withSkipErrorToast('/api/things');

      expect(request.url).toBe('/api/things');
      expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('keeps the request and the values of its context, and adds the skip', () => {
      const own = new HttpContext().set(MARK, 'kept');
      const request = withSkipErrorToast({ url: '/api/things', params: { page: 2 }, context: own });

      expect(request.params).toEqual({ page: 2 });
      expect(request.context?.get(MARK)).toBe('kept');
      expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('leaves the context it got as it was, for the requests that share it', () => {
      const shared = new HttpContext().set(MARK, 'shared');

      withSkipErrorToast({ url: '/api/things', context: shared });

      expect(shared.get(SKIP_ERROR_TOAST)).toBe(false);
      expect(shared.get(MARK)).toBe('shared');
    });

    it('leaves no request as no request', () => {
      expect(withSkipErrorToast(undefined)).toBeUndefined();
    });
  });
});
