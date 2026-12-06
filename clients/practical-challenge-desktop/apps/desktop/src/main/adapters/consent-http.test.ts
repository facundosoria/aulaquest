import { createHash } from 'node:crypto';
import { describe, expect, it, vi } from 'vitest';
import { createHttpConsentText } from './consent-http';

describe('backend consent', () => {
  it('pins the exact displayed version through acceptance and validates its hash', async () => {
    const document = {
      version: '2',
      text: 'Consent text',
      text_hash: createHash('sha256').update('Consent text').digest('hex'),
    };
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response(JSON.stringify(document))));
    const consent = createHttpConsentText({ baseUrl: 'https://gateway.test', fetch: transport });
    expect(await consent.current()).toEqual({
      version: '2',
      text: document.text,
      textHash: document.text_hash,
    });
    await consent.current();
    expect(transport).toHaveBeenCalledTimes(1);
  });
  it('refuses a document whose text does not match its hash', async () => {
    const consent = createHttpConsentText({
      baseUrl: 'https://gateway.test',
      fetch: () =>
        Promise.resolve(
          new Response(
            JSON.stringify({ version: '2', text: 'Changed', text_hash: '0'.repeat(64) }),
          ),
        ),
    });
    await expect(consent.current()).rejects.toThrow('consent');
  });
});
