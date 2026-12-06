import { describe, expect, it } from 'vitest';

import { HELP_GUIDES } from './help-guides';
import { HELP_SCREEN_ROUTES, helpScreenRoute } from './help-screen-routes';

describe('HELP_SCREEN_ROUTES', () => {
  const known = new Set(HELP_GUIDES.flatMap(guide => (guide.screen ? [guide.screen.route] : [])));

  it('only points at screens the app has a guide for', () => {
    for (const routes of Object.values(HELP_SCREEN_ROUTES)) {
      for (const path of Object.values(routes)) expect(known.has(path)).toBe(true);
    }
  });

  it('has no route for a guide it does not know', () => {
    expect(helpScreenRoute('ADMIN', '12.3')).toBe('/admin/alerts');
    expect(helpScreenRoute('ADMIN', '99.9')).toBeNull();
    expect(helpScreenRoute('STUDENT', '12.3')).toBeNull();
  });
});
