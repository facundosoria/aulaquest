import { describe, expect, it } from 'vitest';

import {
  displayUrl,
  hostOf,
  OPENAI_COMPATIBLE_PRESETS,
  platformHostOf,
} from './llm-provider-presets';

describe('llm-provider-presets', () => {
  describe('OPENAI_COMPATIBLE_PRESETS', () => {
    it('offersOpenCodeGoWithItsSessionHeaderBeforeCustom', () => {
      const keys = OPENAI_COMPATIBLE_PRESETS.map(preset => preset.key);
      const opencode = OPENAI_COMPATIBLE_PRESETS.find(preset => preset.key === 'opencode');

      expect(opencode?.baseUrl).toBe('https://opencode.ai/inference/go/openai/v1');
      expect(opencode?.sessionHeader).toBe('x-opencode-session');
      expect(keys.indexOf('opencode')).toBeLessThan(keys.indexOf('custom'));
    });
  });

  describe('hostOf', () => {
    it.each([
      ['https://api.groq.com/openai/v1', 'api.groq.com'],
      ['http://localhost:11434/v1', 'localhost:11434'],
      ['https://user:secret@llm.example.com/v1?key=abc', 'llm.example.com'],
    ])('readsTheHostOf_%s', (url, host) => {
      expect(hostOf(url)).toBe(host);
    });

    it.each([
      ['llm.example.com/v1?key=abc', 'llm.example.com'],
      ['user:secret@llm.example.com/v1', 'llm.example.com'],
      ['localhost:11434', 'localhost:11434'],
    ])('keepsOnlyTheHostOfATextThatIsNotAUrl_%s', (url, host) => {
      expect(hostOf(url)).toBe(host);
    });
  });

  describe('platformHostOf', () => {
    it.each([
      [
        'https://tpi-llm-toxicity.orangepebble-8aa71ef1.chilecentral.azurecontainerapps.io',
        'azurecontainerapps.io',
      ],
      ['https://svc.env.chilecentral.azurecontainerapps.io:8443/v1', 'azurecontainerapps.io'],
      ['https://svc.env.chilecentral.azurecontainerapps.io.', 'azurecontainerapps.io'],
      ['https://user:pw@svc.env.chilecentral.azurecontainerapps.io', 'azurecontainerapps.io'],
      ['https://SVC.Env.ChileCentral.AzureContainerApps.io', 'azurecontainerapps.io'],
    ])('namesOnlyTheHostingPlatformOf_%s', (url, domain) => {
      expect(platformHostOf(url)).toBe(domain);
    });

    it.each([
      ['https://toxicity.utn.edu.ar', 'toxicity.utn.edu.ar'],
      ['https://svc.example.co.uk/v1', 'svc.example.co.uk'],
      ['https://svc.example.com.', 'svc.example.com.'],
      ['https://svc.example.com:8443/v1', 'svc.example.com:8443'],
      ['https://user:pw@svc.example.com', 'svc.example.com'],
      ['https://notazurecontainerapps.io', 'notazurecontainerapps.io'],
      ['http://localhost:11434', 'localhost:11434'],
      ['https://10.0.0.5', '10.0.0.5'],
      ['https://10.0.0.5:8443/v1', '10.0.0.5:8443'],
      ['https://[::1]', '[::1]'],
      ['https://[::1]:8443', '[::1]:8443'],
    ])('keepsTheWholeHostOfAnyOtherUrl_%s', (url, host) => {
      expect(platformHostOf(url)).toBe(host);
    });
  });

  describe('displayUrl', () => {
    it.each([
      ['https://api.groq.com/openai/v1', 'https://api.groq.com/openai/v1'],
      ['https://api.example.com/', 'https://api.example.com'],
      ['https://user:secret@llm.example.com/v1?key=abc#frag', 'https://llm.example.com/v1'],
    ])('dropsCredentialsQueryAndFragment_%s', (url, shown) => {
      expect(displayUrl(url)).toBe(shown);
    });

    it.each([
      ['llm.example.com/v1?key=abc', 'llm.example.com/v1'],
      ['user:secret@llm.example.com/v1#x', 'llm.example.com/v1'],
    ])('cleansATextThatIsNotAUrl_%s', (url, shown) => {
      expect(displayUrl(url)).toBe(shown);
    });
  });
});
