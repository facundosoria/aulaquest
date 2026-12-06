import { afterEach, describe, expect, it } from 'vitest';

import { environment } from '../../../environments/environment';
import { clearDevGatewayIdentity, publishDevGatewayIdentity } from './dev-gateway-identity';

function cookie(name: string): string | undefined {
  return document.cookie
    .split(';')
    .map(part => part.trim())
    .find(part => part.startsWith(`${name}=`))
    ?.slice(name.length + 1);
}

describe('dev gateway identity cookies', () => {
  const runtime = environment as { production: boolean };
  const production = runtime.production;

  afterEach(() => {
    runtime.production = production;
    clearDevGatewayIdentity();
  });

  it('stores the signed-in user so the local proxy can inject gateway headers', () => {
    runtime.production = false;

    publishDevGatewayIdentity('30000000-0000-4000-8000-000000000099', ['PROFESSOR']);

    expect(cookie('fu_dev_uid')).toBe('30000000-0000-4000-8000-000000000099');
    expect(cookie('fu_dev_roles')).toBe('PROFESSOR');
  });

  it('does not publish a cookie in production', () => {
    runtime.production = true;

    publishDevGatewayIdentity('user-1', ['STUDENT']);

    expect(cookie('fu_dev_uid')).toBeUndefined();
  });

  it('clears both cookies', () => {
    runtime.production = false;
    publishDevGatewayIdentity('user-1', ['ADMIN']);

    clearDevGatewayIdentity();

    expect(cookie('fu_dev_uid')).toBeUndefined();
    expect(cookie('fu_dev_roles')).toBeUndefined();
  });
});
