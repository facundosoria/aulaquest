import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { exchangeResponseFromWire, exchangeResponseSchema, parseStack } from '@tpi/contracts';
import { loadExampleStack } from '../../apps/desktop/src/main/example-stack';
import { fixtures } from '../fixtures';

describe('HU23-C canonical Java + Node exchange fixture', () => {
  it('preserves the exact backend T01 bytes (not a second generated payload)', () => {
    const bytes = readFileSync(
      new URL('../fixtures/exchange-response-java-node.json', import.meta.url),
    );
    expect(createHash('sha256').update(bytes).digest('hex')).toBe(
      'c19028c0877056a8c865fb21bfd4e726fbe27a0750c7697d8ee3a6abee5383ad',
    );
    expect(JSON.parse(bytes.toString('utf8'))).toEqual(fixtures.exchangeResponse.javaNode);
  });

  it('is accepted by both Desktop exchange and stack parsers, without substitution', () => {
    const exchange = exchangeResponseSchema.parse(
      exchangeResponseFromWire(fixtures.exchangeResponse.javaNode),
    );
    const parsed = parseStack(exchange.stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) throw new Error('canonical stack rejected');
    expect(parsed.value.toolchains.map((toolchain) => toolchain.alias)).toEqual(['maven', 'node']);
    expect(parsed.value.services).toEqual([]);
    expect(parsed.value.ports).toEqual([
      { name: 'frontend', containerPort: 4200, hostPort: 4200, protocol: 'tcp', toolchain: 'node' },
    ]);
    expect(loadExampleStack('composed')).toEqual(parsed.value);
  });
});
