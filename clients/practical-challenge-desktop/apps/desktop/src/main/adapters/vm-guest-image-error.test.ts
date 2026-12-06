import { PortError } from '@tpi/core';
import { describe, expect, it, vi } from 'vitest';

vi.mock('electron', () => ({ app: { isPackaged: true, getAppPath: () => '/app' } }));

import { VmGuestImageError, guestImageErrorToPortError } from './vm-guest-image';

describe('guestImageErrorToPortError', () => {
  it.each([
    ['missing', 'not-found'],
    ['integrity', 'integrity'],
    ['invalid', 'unknown'],
    ['unsupported', 'unknown'],
  ] as const)('classifies a %s guest image as %s', (code, portCode) => {
    const mapped = guestImageErrorToPortError(new VmGuestImageError(code, 'detail'));
    expect(mapped).toBeInstanceOf(PortError);
    expect((mapped as PortError).code).toBe(portCode);
    expect((mapped as PortError).message).toBe('detail');
  });

  it('leaves any other error untouched', () => {
    const other = new Error('boom');
    expect(guestImageErrorToPortError(other)).toBe(other);
  });
});
