import { describe, expect, it } from 'vitest';
import { es } from './es';

describe('VM supervision copy', () => {
  it('does not expose Docker terminology in VM environment messages', () => {
    const keys = [
      'ide.environment.stopped.title',
      'ide.environment.stopped.detail',
      'ide.environment.unresponsive.title',
      'ide.environment.unresponsive.detail',
    ] as const;
    expect(keys.map((key) => es[key]).join(' ')).not.toMatch(/docker|colima/i);
  });
});
