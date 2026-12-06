import { describe, expect, it } from 'vitest';
import type { DataRemovalInventoryView, DataRemovalResultView } from '../shared/ipc';
import {
  buildRemovalRequest,
  confirmationMatches,
  describeInventorySummary,
  describeRemovalResult,
  sessionActiveNotice,
} from './data-removal-view';

const inventory = (
  overrides: Partial<DataRemovalInventoryView> = {},
): DataRemovalInventoryView => ({
  sessionActive: false,
  dockerAvailable: true,
  appData: ['Installation id', 'Log files'],
  pendingEvidence: 0,
  containers: 2,
  networks: 1,
  scratchVolumes: 1,
  workspaces: [{ name: 'tpi-ws-aaaa', keySuffix: '1234' }],
  images: [{ ref: 'registry.example/ide@sha256:abc', present: true }],
  warning:
    'This workspace may contain work that has never been pushed. Deleting it cannot be undone.',
  notes: [],
  ...overrides,
});

describe('confirmationMatches', () => {
  it('needs the last 4 characters of the key', () => {
    expect(confirmationMatches('1234', '1234')).toBe(true);
    expect(confirmationMatches('1234', ' 1234 ')).toBe(true);
    expect(confirmationMatches('1234', '123')).toBe(false);
    expect(confirmationMatches('1234', 'attempt-1234')).toBe(false);
    expect(confirmationMatches('1234', '')).toBe(false);
  });

  it('accepts a key shorter than 4 characters typed whole, like the main process policy', () => {
    expect(confirmationMatches('ab', 'ab')).toBe(true);
    expect(confirmationMatches('ab', 'a')).toBe(false);
  });

  it('never confirms when the main process sent no suffix', () => {
    expect(confirmationMatches('', '')).toBe(false);
  });
});

describe('buildRemovalRequest', () => {
  it('sends only the workspaces that were ticked', () => {
    const request = buildRemovalRequest([
      { name: 'a', checked: false, typed: '1111' },
      { name: 'b', checked: true, typed: '2222' },
    ]);
    expect(request).toEqual({ workspaceVolumes: [{ name: 'b', confirmation: '2222' }] });
  });

  it('sends no workspace by default', () => {
    expect(buildRemovalRequest([{ name: 'a', checked: false, typed: '' }])).toEqual({
      workspaceVolumes: [],
    });
  });
});

describe('describeInventorySummary', () => {
  it('lists what goes and states that images and workspaces are kept unless chosen', () => {
    const text = describeInventorySummary(inventory()).join('\n');
    expect(text).toContain('Installation id');
    expect(text).toContain('2 contenedores de sesión');
    expect(text).toContain('1 red');
    expect(text).toContain('nunca se borran desde acá');
  });

  it('warns that waiting evidence is unsent and would be lost (review F18)', () => {
    const text = describeInventorySummary(inventory({ pendingEvidence: 2 })).join('\n');
    expect(text).toMatch(/2 archivos de evidencia de la evaluación/i);
    expect(text).toMatch(/todavía no se enviaron/i);
    expect(text).toMatch(/nunca los va a recibir/i);
  });

  it('says nothing about evidence when none is waiting', () => {
    expect(describeInventorySummary(inventory({ pendingEvidence: 0 })).join('\n')).not.toMatch(
      /evidencia/i,
    );
  });

  it('says so when Docker is not available', () => {
    const text = describeInventorySummary(inventory({ dockerAvailable: false })).join('\n');
    expect(text).toContain('Docker no está disponible');
  });
});

describe('describeRemovalResult', () => {
  it('reports a refusal', () => {
    const result: DataRemovalResultView = { kind: 'refused', message: sessionActiveNotice() };
    expect(describeRemovalResult(result)).toEqual([sessionActiveNotice()]);
  });

  it('reports failures, kept workspaces and wrong confirmations without aborting the rest', () => {
    const lines = describeRemovalResult({
      kind: 'done',
      removed: 4,
      failures: [{ name: 'tpi-ide-1', message: 'It is busy.' }],
      keptWorkspaces: ['tpi-ws-aaaa'],
      rejected: [{ name: 'tpi-ws-bbbb', reason: 'confirmation-mismatch' }],
    }).join('\n');
    expect(lines).toContain('Se borraron 4 elementos');
    expect(lines).toContain('tpi-ide-1');
    expect(lines).toContain('It is busy.');
    expect(lines).toContain('1 espacio de trabajo');
    expect(lines).toContain('no coincide');
  });
});
