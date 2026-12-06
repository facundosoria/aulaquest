import { describe, expect, it } from 'vitest';

import { environment } from '../../../../../../environments/environment.production';

describe('Survey comments production privacy gate', () => {
  it('keeps production requests disabled until T02 resolves the H8 privacy contract', () => {
    expect(environment.surveyCommentsEnabled).toBe(false);
  });
});
