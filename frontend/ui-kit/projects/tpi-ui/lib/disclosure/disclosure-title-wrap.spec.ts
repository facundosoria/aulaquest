import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * A title with a long word and no spaces must break inside its box and not run over the badges or
 * the chevron. The specs do not compute styles, so the rule is read from `disclosure.css`.
 */
describe('disclosure title wrapping', () => {
  const css = readFileSync('projects/tpi-ui/lib/disclosure/disclosure.css', 'utf8') as string;
  const ruleBody = (selector: string): string => {
    const at = css.indexOf(`${selector} {`);
    expect(at, `${selector} in disclosure.css`).toBeGreaterThanOrEqual(0);
    return css.slice(css.indexOf('{', at) + 1, css.indexOf('}', at));
  };

  it('breaks an unbroken word in the title unless the density is compact', () => {
    expect(ruleBody('.shell:not(.is-compact) > .head .title-text')).toMatch(
      /overflow-wrap:\s*anywhere/,
    );
  });

  it('keeps the compact title on one line with an ellipsis', () => {
    const body = ruleBody('.shell.is-compact > .head .tpi-disc-sum');
    expect(body).toMatch(/white-space:\s*nowrap/);
    expect(body).toMatch(/text-overflow:\s*ellipsis/);
  });
});
