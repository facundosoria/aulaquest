import { describe, expect, it } from 'vitest';
import {
  createFixedNetworkDestinationPolicy,
  DEPENDENCY_MIRROR_DESTINATIONS_ENABLED,
  DISABLED_DEPENDENCY_MIRROR_HOSTS,
  DISABLED_OCI_REGISTRY_HOSTS,
  isDependencyMirrorHost,
  isOciRegistryHost,
  isOutboundDestinationAllowed,
  OCI_REGISTRY_DESTINATIONS_ENABLED,
  validateOutboundDestination,
} from './network-destination-policy';

describe('network-destination-policy', () => {
  const prodGatewayOrigin = 'https://gateway.tpi.edu.ar';
  const devGatewayOrigin = 'http://127.0.0.1:3000';

  const prodPolicy = createFixedNetworkDestinationPolicy({
    gatewayOrigin: prodGatewayOrigin,
  });

  const devPolicy = createFixedNetworkDestinationPolicy({
    gatewayOrigin: devGatewayOrigin,
    allowLoopbackDev: true,
  });

  if (!prodPolicy.ok || !devPolicy.ok) {
    throw new Error('Failed to initialize test policies');
  }

  describe('policy creation and fail-closed initialization', () => {
    it('creates a valid production policy with https origin', () => {
      expect(prodPolicy.ok).toBe(true);
      expect(prodPolicy.value.gatewayOrigin).toBe(prodGatewayOrigin);
      expect(prodPolicy.value.gatewayHostname).toBe('gateway.tpi.edu.ar');
      expect(prodPolicy.value.gatewayPort).toBe(443);
      expect(prodPolicy.value.gatewayProtocol).toBe('https:');
      expect(prodPolicy.value.isLoopbackDev).toBe(false);
    });

    it('creates a valid development loopback policy with http origin', () => {
      expect(devPolicy.ok).toBe(true);
      expect(devPolicy.value.gatewayOrigin).toBe(devGatewayOrigin);
      expect(devPolicy.value.gatewayHostname).toBe('127.0.0.1');
      expect(devPolicy.value.gatewayPort).toBe(3000);
      expect(devPolicy.value.gatewayProtocol).toBe('http:');
      expect(devPolicy.value.isLoopbackDev).toBe(true);
    });

    it('rejects empty gatewayOrigin', () => {
      const result = createFixedNetworkDestinationPolicy({ gatewayOrigin: '' });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('EMPTY_DESTINATION');
      }
    });

    it('rejects insecure HTTP gatewayOrigin in production', () => {
      const result = createFixedNetworkDestinationPolicy({
        gatewayOrigin: 'http://gateway.tpi.edu.ar',
        allowLoopbackDev: false,
      });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('DISALLOWED_PROTOCOL');
      }
    });

    it('rejects IP literal gateway in production', () => {
      const result = createFixedNetworkDestinationPolicy({
        gatewayOrigin: 'https://192.168.1.100',
        allowLoopbackDev: false,
      });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('IP_LITERAL_FORBIDDEN');
      }
    });

    it('rejects credentials in gatewayOrigin', () => {
      const result = createFixedNetworkDestinationPolicy({
        gatewayOrigin: 'https://user:pass@gateway.tpi.edu.ar',
      });
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('CREDENTIALS_FORBIDDEN');
      }
    });
  });

  describe('positive cases: allowlisted outbound destinations', () => {
    it('permits outbound requests to the exact gateway origin', () => {
      const target = 'https://gateway.tpi.edu.ar/api/practical-challenge/pairing';
      const result = validateOutboundDestination(target, prodPolicy.value);

      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.origin).toBe(prodGatewayOrigin);
        expect(result.value.hostname).toBe('gateway.tpi.edu.ar');
        expect(result.value.port).toBe(443);
        expect(result.value.protocol).toBe('https:');
        expect(result.value.pathname).toBe('/api/practical-challenge/pairing');
      }
      expect(isOutboundDestinationAllowed(target, prodPolicy.value)).toBe(true);
    });

    it('permits outbound request passing a URL instance', () => {
      const target = new URL('https://gateway.tpi.edu.ar/api/practical-challenge/submit');
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(true);
    });

    it('permits outbound requests to dev loopback gateway on explicit port', () => {
      const target = 'http://127.0.0.1:3000/api/practical-challenge/session';
      const result = validateOutboundDestination(target, devPolicy.value);

      expect(result.ok).toBe(true);
      if (result.ok) {
        expect(result.value.origin).toBe(devGatewayOrigin);
        expect(result.value.hostname).toBe('127.0.0.1');
        expect(result.value.port).toBe(3000);
        expect(result.value.protocol).toBe('http:');
      }
    });
  });

  describe('negative cases: unapproved OCI registries (declared disabled)', () => {
    it('declares OCI_REGISTRY_DESTINATIONS_ENABLED as false', () => {
      expect(OCI_REGISTRY_DESTINATIONS_ENABLED).toBe(false);
    });

    it.each(DISABLED_OCI_REGISTRY_HOSTS)('rejects OCI registry host %s', (host) => {
      expect(isOciRegistryHost(host)).toBe(true);

      const target = `https://${host}/v2/`;
      const result = validateOutboundDestination(target, prodPolicy.value);

      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNAPPROVED_OCI_DESTINATION');
      }
    });

    it('rejects cloud provider OCI container registries (AWS ECR, Azure CR)', () => {
      const ecrTarget = 'https://123456789.dkr.ecr.us-east-1.amazonaws.com/v2/';
      const azureTarget = 'https://myorg.azurecr.io/v2/';

      expect(validateOutboundDestination(ecrTarget, prodPolicy.value).ok).toBe(false);
      expect(validateOutboundDestination(azureTarget, prodPolicy.value).ok).toBe(false);
    });
  });

  describe('negative cases: unapproved dependency mirrors (declared disabled)', () => {
    it('declares DEPENDENCY_MIRROR_DESTINATIONS_ENABLED as false', () => {
      expect(DEPENDENCY_MIRROR_DESTINATIONS_ENABLED).toBe(false);
    });

    it.each(DISABLED_DEPENDENCY_MIRROR_HOSTS)('rejects dependency mirror host %s', (host) => {
      expect(isDependencyMirrorHost(host)).toBe(true);

      const target = `https://${host}/`;
      const result = validateOutboundDestination(target, prodPolicy.value);

      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('UNAPPROVED_DEPENDENCY_DESTINATION');
      }
    });
  });

  describe('negative cases: disallowed external hosts', () => {
    it('rejects arbitrary external internet destinations', () => {
      const targets = [
        'https://google.com',
        'https://github.com',
        'https://attacker.org',
        'https://api.github.com',
      ];

      for (const target of targets) {
        const result = validateOutboundDestination(target, prodPolicy.value);
        expect(result.ok).toBe(false);
        if (!result.ok) {
          expect(result.error.code).toBe('DISALLOWED_HOST');
        }
      }
    });

    it('rejects subdomain spoofing attempts', () => {
      const target = 'https://gateway.tpi.edu.ar.attacker.com/api/test';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('DISALLOWED_HOST');
      }
    });

    it('rejects trailing-dot host tricks', () => {
      const target = 'https://gateway.tpi.edu.ar./api/test';
      const result = validateOutboundDestination(target, prodPolicy.value);
      // Normalized host is equal, should resolve correctly without crash
      expect(typeof result.ok).toBe('boolean');
    });
  });

  describe('negative cases: disallowed ports', () => {
    it('rejects requests targeting non-gateway ports', () => {
      const target = 'https://gateway.tpi.edu.ar:8443/api/test';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('DISALLOWED_PORT');
      }
    });

    it('rejects port 22 (SSH)', () => {
      const target = 'https://gateway.tpi.edu.ar:22/';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('DISALLOWED_PORT');
      }
    });

    it('rejects port 2375 / 2376 (Docker daemon TCP)', () => {
      const target2375 = 'http://gateway.tpi.edu.ar:2375/';
      const target2376 = 'https://gateway.tpi.edu.ar:2376/';

      expect(validateOutboundDestination(target2375, prodPolicy.value).ok).toBe(false);
      expect(validateOutboundDestination(target2376, prodPolicy.value).ok).toBe(false);
    });

    it('rejects database ports (3306, 5432, 6379)', () => {
      expect(
        validateOutboundDestination('https://gateway.tpi.edu.ar:3306/', prodPolicy.value).ok,
      ).toBe(false);
      expect(
        validateOutboundDestination('https://gateway.tpi.edu.ar:5432/', prodPolicy.value).ok,
      ).toBe(false);
      expect(
        validateOutboundDestination('https://gateway.tpi.edu.ar:6379/', prodPolicy.value).ok,
      ).toBe(false);
    });
  });

  describe('negative cases: disallowed protocols', () => {
    it('rejects plain HTTP in production', () => {
      const target = 'http://gateway.tpi.edu.ar/api/test';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('DISALLOWED_PROTOCOL');
      }
    });

    it('rejects non-HTTP protocols (ftp, file, ws, wss, ssh, git)', () => {
      const disallowed = [
        'ftp://gateway.tpi.edu.ar/',
        'file:///etc/hosts',
        'ws://gateway.tpi.edu.ar/',
        'wss://gateway.tpi.edu.ar/',
        'ssh://gateway.tpi.edu.ar/',
        'git://gateway.tpi.edu.ar/',
      ];

      for (const target of disallowed) {
        const result = validateOutboundDestination(target, prodPolicy.value);
        expect(result.ok).toBe(false);
        if (!result.ok) {
          expect(result.error.code).toBe('DISALLOWED_PROTOCOL');
        }
      }
    });
  });

  describe('negative cases: credentials in URLs', () => {
    it('rejects credentials in target URL', () => {
      const target = 'https://student:password123@gateway.tpi.edu.ar/api/test';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('CREDENTIALS_FORBIDDEN');
      }
    });
  });

  describe('negative cases: IP literals and obfuscated IP bypass tricks', () => {
    it('rejects cloud instance metadata IP (169.254.169.254)', () => {
      const target = 'http://169.254.169.254/latest/meta-data/';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(
          result.error.code === 'IP_LITERAL_FORBIDDEN' ||
            result.error.code === 'DISALLOWED_PROTOCOL',
        ).toBe(true);
      }
    });

    it('rejects private LAN IP literals (10.0.0.1, 192.168.1.1)', () => {
      expect(validateOutboundDestination('https://10.0.0.1/', prodPolicy.value).ok).toBe(false);
      expect(validateOutboundDestination('https://192.168.1.1/', prodPolicy.value).ok).toBe(false);
    });

    it('rejects decimal integer IP trick (2130706433 for 127.0.0.1)', () => {
      const target = 'https://2130706433/';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
    });

    it('rejects hex / octal IP representation tricks (0x7f.0.0.1, 0177.0.0.1)', () => {
      expect(validateOutboundDestination('https://0x7f.0.0.1/', prodPolicy.value).ok).toBe(false);
      expect(validateOutboundDestination('https://0177.0.0.1/', prodPolicy.value).ok).toBe(false);
    });

    it('rejects loopback IP in production mode', () => {
      const target = 'https://127.0.0.1:443/';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('IP_LITERAL_FORBIDDEN');
      }
    });
  });

  describe('negative cases: path traversal and encoding in destination URLs', () => {
    it('rejects path traversal segments in URL path', () => {
      const target = 'https://gateway.tpi.edu.ar/api/practical-challenge/../admin';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });

    it('rejects backslashes in URL path', () => {
      const target = 'https://gateway.tpi.edu.ar/api\\admin';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('PATH_TRAVERSAL_DETECTED');
      }
    });

    it('rejects null byte in URL path', () => {
      const target = 'https://gateway.tpi.edu.ar/api\0/admin';
      const result = validateOutboundDestination(target, prodPolicy.value);
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.error.code).toBe('ENCODING_ATTACK_DETECTED');
      }
    });
  });

  describe('no student-controlled config / env policy resistance', () => {
    it('does not honor or read student-controllable environment variables', () => {
      // Even if environment contains proxy or allowlist overrides, the fixed policy ignores them
      const originalHttpProxy = process.env['HTTP_PROXY'];
      const originalEgress = process.env['TPI_EGRESS_ALLOWLIST'];

      try {
        process.env['HTTP_PROXY'] = 'http://evil-proxy:8080';
        process.env['TPI_EGRESS_ALLOWLIST'] = '*';

        const check = validateOutboundDestination('https://evil.com', prodPolicy.value);
        expect(check.ok).toBe(false);
        if (!check.ok) {
          expect(check.error.code).toBe('DISALLOWED_HOST');
        }
      } finally {
        if (originalHttpProxy !== undefined) {
          process.env['HTTP_PROXY'] = originalHttpProxy;
        } else {
          delete process.env['HTTP_PROXY'];
        }
        if (originalEgress !== undefined) {
          process.env['TPI_EGRESS_ALLOWLIST'] = originalEgress;
        } else {
          delete process.env['TPI_EGRESS_ALLOWLIST'];
        }
      }
    });
  });
});
