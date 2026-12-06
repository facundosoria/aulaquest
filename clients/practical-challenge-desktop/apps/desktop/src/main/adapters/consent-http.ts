import { createHash } from 'node:crypto';
import { ASSESSMENT_CONTRACT_HEADER, ASSESSMENT_CONTRACT_VERSION } from '@tpi/contracts';
import type { ConsentDocument, ConsentTextPort } from '@tpi/core';
import { z } from 'zod';
import { readJson } from './session-api-http';

const schema = z.object({
  version: z.string().min(1),
  text: z.string().min(1),
  text_hash: z.string().regex(/^[a-f0-9]{64}$/),
});

/** Pins the displayed document so acceptance cannot silently switch to a newer consent. */
export function createHttpConsentText(deps: {
  readonly baseUrl: string;
  readonly fetch?: typeof fetch;
}): ConsentTextPort {
  let document: ConsentDocument | undefined;
  return {
    async current() {
      if (document !== undefined) return document;
      const response = await (deps.fetch ?? fetch)(
        `${deps.baseUrl}/api/practical-challenge/public/assessment/consent/current`,
        {
          headers: { [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION },
          redirect: 'error',
          signal: AbortSignal.timeout(10_000),
        },
      );
      const parsed = schema.safeParse(await readJson(response));
      if (
        !response.ok ||
        !parsed.success ||
        createHash('sha256').update(parsed.data.text, 'utf8').digest('hex') !==
          parsed.data.text_hash
      ) {
        throw new Error('The backend consent document could not be verified.');
      }
      document = {
        version: parsed.data.version,
        text: parsed.data.text,
        textHash: parsed.data.text_hash,
      };
      return document;
    },
  };
}
