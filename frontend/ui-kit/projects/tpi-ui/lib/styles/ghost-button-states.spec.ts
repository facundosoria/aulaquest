import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The ghost button's hover look (border and fill) must not show on a disabled button, and a ghost
 * trigger with an open panel (`aria-expanded="true"`) keeps it, so a trigger does not need its own
 * copy of the rule.
 */
describe('ghost button states in kit.css', () => {
  const css = (readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string).replace(
    /\r\n/g,
    '\n',
  );
  const selectors = [...css.matchAll(/([^{}]*\.tpi-btn-ghost[^{}]*:hover[^{}]*)\{/g)].map(
    match => match[1],
  );

  it('finds both hover rules (arcade and base)', () => {
    expect(selectors.length).toBe(2);
  });

  it('keeps the hover look off disabled buttons', () => {
    for (const selector of selectors) {
      expect(selector).toContain(':hover:not(:disabled)');
      expect(selector).toContain(":not([aria-disabled='true'])");
    }
  });

  it('shows the hover look while the button controls an open panel', () => {
    for (const selector of selectors) {
      expect(selector).toContain(".tpi-btn-ghost[aria-expanded='true']:not(:disabled)");
    }
  });
});
