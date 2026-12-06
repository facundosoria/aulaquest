import { describe, expect, it, vi } from 'vitest';
import { ATTEMPT_LABEL_KEY, SESSION_LABEL_KEY } from '../labels';
import type { ResourceRef } from '../ports/container-engine';
import { ROLE_LABEL_KEY, WORKSPACE_ROLE } from '../session-resource-cleaner';
import {
  collectRemovalInventory,
  confirmationSuffix,
  type InventoryDeps,
  type InventoryEngine,
  type LocalDataEntry,
  type LocalDataPort,
} from './inventory';

function fakeLocalData(overrides: Partial<LocalDataPort> = {}): LocalDataPort {
  return {
    list: vi.fn().mockResolvedValue([]),
    remove: vi.fn().mockResolvedValue(undefined),
    ...overrides,
  };
}

function fakeEngine(overrides: Partial<InventoryEngine> = {}): InventoryEngine {
  return {
    ping: vi.fn().mockResolvedValue(true),
    hasImage: vi.fn().mockResolvedValue(false),
    listContainers: vi.fn().mockResolvedValue([]),
    listNetworks: vi.fn().mockResolvedValue([]),
    listVolumes: vi.fn().mockResolvedValue([]),
    ...overrides,
  };
}

function ref(id: string, name: string, labels: Record<string, string> = {}): ResourceRef {
  return { id, name, labels };
}

describe('confirmationSuffix', () => {
  it('extracts the last 4 characters from an attempt key', () => {
    expect(confirmationSuffix('attempt-key-ABCD1234')).toBe('1234');
    expect(confirmationSuffix('session-xyz-9876')).toBe('9876');
  });

  it('returns the exact string when it is 4 characters long', () => {
    expect(confirmationSuffix('WXYZ')).toBe('WXYZ');
  });

  it('returns the entire string when it has fewer than 4 characters', () => {
    expect(confirmationSuffix('abc')).toBe('abc');
    expect(confirmationSuffix('42')).toBe('42');
    expect(confirmationSuffix('')).toBe('');
  });
});

describe('collectRemovalInventory', () => {
  describe('when Docker is unavailable or errors', () => {
    it('returns empty docker resources and a note when ping returns false', async () => {
      const eng = fakeEngine({ ping: vi.fn().mockResolvedValue(false) });
      const local = fakeLocalData({
        list: vi.fn().mockResolvedValue([{ id: '1', label: 'Local identity', kind: 'identity' }]),
      });

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.available).toBe(false);
      expect(inventory.docker.containers).toEqual([]);
      expect(inventory.docker.networks).toEqual([]);
      expect(inventory.docker.sessionVolumes).toEqual([]);
      expect(inventory.docker.workspaceVolumes).toEqual([]);
      expect(inventory.images).toEqual([]);
      expect(inventory.notes).toContain(
        'Docker no está corriendo, así que no se listaron los contenedores, las redes ni los espacios de trabajo.',
      );
      expect(inventory.localData).toEqual([{ id: '1', label: 'Local identity', kind: 'identity' }]);
      expect(eng.listContainers).not.toHaveBeenCalled();
      expect(eng.listNetworks).not.toHaveBeenCalled();
      expect(eng.listVolumes).not.toHaveBeenCalled();
    });

    it('returns empty docker resources and a note when ping rejects', async () => {
      const eng = fakeEngine({
        ping: vi.fn().mockRejectedValue(new Error('daemon connection reset')),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.available).toBe(false);
      expect(inventory.docker.containers).toEqual([]);
      expect(inventory.notes).toContain(
        'No se pudo leer Docker, así que no se listaron los contenedores, las redes ni los espacios de trabajo.',
      );
    });

    it('handles an error in listing docker resources gracefully', async () => {
      const eng = fakeEngine({
        ping: vi.fn().mockResolvedValue(true),
        listContainers: vi.fn().mockRejectedValue(new Error('docker pipe broken')),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.available).toBe(false);
      expect(inventory.notes).toContain(
        'No se pudo leer Docker, así que no se listaron los contenedores, las redes ni los espacios de trabajo.',
      );
    });
  });

  describe('when local data listing fails', () => {
    it('adds a note and sets empty localData when localData.list rejects', async () => {
      const eng = fakeEngine();
      const local = fakeLocalData({
        list: vi.fn().mockRejectedValue(new Error('EPERM: cannot access userData')),
      });

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.localData).toEqual([]);
      expect(inventory.notes).toContain('No se pudo leer la lista de datos locales de la app.');
      // Docker inventory continues successfully
      expect(inventory.docker.available).toBe(true);
    });

    it('accumulates both local data and docker failure notes if both fail', async () => {
      const eng = fakeEngine({ ping: vi.fn().mockResolvedValue(false) });
      const local = fakeLocalData({
        list: vi.fn().mockRejectedValue(new Error('EACCES')),
      });

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.notes).toEqual([
        'No se pudo leer la lista de datos locales de la app.',
        'Docker no está corriendo, así que no se listaron los contenedores, las redes ni los espacios de trabajo.',
      ]);
    });
  });

  describe('when Docker is healthy', () => {
    it('queries containers, networks and volumes filtering by session label and role', async () => {
      const eng = fakeEngine();
      const local = fakeLocalData();

      await collectRemovalInventory({ engine: eng, localData: local });

      expect(eng.listContainers).toHaveBeenCalledWith({ hasLabelKeys: [SESSION_LABEL_KEY] });
      expect(eng.listNetworks).toHaveBeenCalledWith({ hasLabelKeys: [SESSION_LABEL_KEY] });
      expect(eng.listVolumes).toHaveBeenCalledWith({ hasLabelKeys: [SESSION_LABEL_KEY] });
      expect(eng.listVolumes).toHaveBeenCalledWith({
        labels: { [ROLE_LABEL_KEY]: WORKSPACE_ROLE },
      });
    });

    it('sorts containers and networks alphabetically by name and ignores items without session label', async () => {
      const eng = fakeEngine({
        listContainers: vi
          .fn()
          .mockResolvedValue([
            ref('c2', 'tpi-ide-beta', { [SESSION_LABEL_KEY]: 's-beta' }),
            ref('c1', 'tpi-ide-alpha', { [SESSION_LABEL_KEY]: 's-alpha' }),
            ref('c3', 'tpi-unlabeled', {}),
            ref('c4', 'tpi-blank-session', { [SESSION_LABEL_KEY]: '   ' }),
          ]),
        listNetworks: vi
          .fn()
          .mockResolvedValue([
            ref('n2', 'tpi-net-z', { [SESSION_LABEL_KEY]: 's1' }),
            ref('n1', 'tpi-net-a', { [SESSION_LABEL_KEY]: 's1' }),
            ref('n3', 'tpi-foreign-net', { other: 'value' }),
          ]),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.available).toBe(true);
      expect(inventory.docker.containers).toEqual([
        { id: 'c1', name: 'tpi-ide-alpha', sessionId: 's-alpha' },
        { id: 'c2', name: 'tpi-ide-beta', sessionId: 's-beta' },
      ]);
      expect(inventory.docker.networks).toEqual([
        { id: 'n1', name: 'tpi-net-a', sessionId: 's1' },
        { id: 'n2', name: 'tpi-net-z', sessionId: 's1' },
      ]);
    });

    it('classifies non-workspace session volumes as sessionVolumes sorted by name', async () => {
      const eng = fakeEngine({
        listVolumes: vi.fn().mockImplementation((filter: { labels?: Record<string, string> }) => {
          if (filter.labels?.[ROLE_LABEL_KEY] === WORKSPACE_ROLE) {
            return Promise.resolve([]);
          }
          return Promise.resolve([
            ref('v2', 'tpi-tmp-vol-b', { [SESSION_LABEL_KEY]: 's1' }),
            ref('v1', 'tpi-tmp-vol-a', { [SESSION_LABEL_KEY]: 's1' }),
            ref('v3', 'tpi-no-session', {}),
          ]);
        }),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.sessionVolumes).toEqual([
        { id: 'v1', name: 'tpi-tmp-vol-a', sessionId: 's1' },
        { id: 'v2', name: 'tpi-tmp-vol-b', sessionId: 's1' },
      ]);
      expect(inventory.docker.workspaceVolumes).toEqual([]);
    });

    it('groups overlay and backing volumes of a workspace by attempt key and sorts overlay first', async () => {
      const eng = fakeEngine({
        listVolumes: vi.fn().mockImplementation((filter: { labels?: Record<string, string> }) => {
          if (filter.labels?.[ROLE_LABEL_KEY] === WORKSPACE_ROLE) {
            return Promise.resolve([
              ref('v-ov', 'tpi-ws-session1', {
                [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
                [SESSION_LABEL_KEY]: 's1',
                [ATTEMPT_LABEL_KEY]: 'attempt-uuid-1234',
              }),
              ref('v-bk', 'tpi-ws-session1-backing', {
                [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
                [SESSION_LABEL_KEY]: 's1',
                [ATTEMPT_LABEL_KEY]: 'attempt-uuid-1234',
              }),
            ]);
          }
          return Promise.resolve([]);
        }),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.workspaceVolumes).toEqual([
        {
          name: 'tpi-ws-session1',
          volumes: ['tpi-ws-session1', 'tpi-ws-session1-backing'],
          sessionId: 's1',
          attemptKey: 'attempt-uuid-1234',
          confirmationKey: 'attempt-uuid-1234',
        },
      ]);
      expect(inventory.docker.sessionVolumes).toEqual([]);
    });

    it('handles workspace volumes without an attempt key and falls back to session or name for confirmationKey', async () => {
      const eng = fakeEngine({
        listVolumes: vi.fn().mockImplementation((filter: { labels?: Record<string, string> }) => {
          if (filter.labels?.[ROLE_LABEL_KEY] === WORKSPACE_ROLE) {
            return Promise.resolve([
              // Workspace with sessionId but no attempt key
              ref('v1', 'tpi-ws-solo', {
                [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
                [SESSION_LABEL_KEY]: 'session-xyz',
              }),
              // Workspace with neither sessionId nor attempt key
              ref('v2', 'tpi-ws-orphan', {
                [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
                [ATTEMPT_LABEL_KEY]: '   ',
              }),
            ]);
          }
          return Promise.resolve([]);
        }),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.workspaceVolumes).toEqual([
        {
          name: 'tpi-ws-orphan',
          volumes: ['tpi-ws-orphan'],
          sessionId: '',
          confirmationKey: 'tpi-ws-orphan',
        },
        {
          name: 'tpi-ws-solo',
          volumes: ['tpi-ws-solo'],
          sessionId: 'session-xyz',
          confirmationKey: 'session-xyz',
        },
      ]);
    });

    it('deduplicates workspace volumes returned in both session query and workspace-role query', async () => {
      const sharedRef = ref('v-same', 'tpi-ws-shared', {
        [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
        [SESSION_LABEL_KEY]: 's1',
        [ATTEMPT_LABEL_KEY]: 'att-1',
      });

      const eng = fakeEngine({
        listVolumes: vi.fn().mockImplementation(() => Promise.resolve([sharedRef])),
      });
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.docker.workspaceVolumes.length).toBe(1);
      expect(inventory.docker.workspaceVolumes[0]?.name).toBe('tpi-ws-shared');
      expect(inventory.docker.workspaceVolumes[0]?.volumes).toEqual(['tpi-ws-shared']);
    });
  });

  describe('platform image inspection', () => {
    it('checks presence for each image reference in imageRefs and tolerates hasImage errors', async () => {
      const eng = fakeEngine({
        hasImage: vi.fn().mockImplementation((r: string) => {
          if (r.includes('ide')) return Promise.resolve(true);
          if (r.includes('error')) return Promise.reject(new Error('image query failed'));
          return Promise.resolve(false);
        }),
      });
      const local = fakeLocalData();
      const imageRefs = ['tpi-ide@sha256:aaa', 'tpi-proxy@sha256:bbb', 'tpi-error@sha256:ccc'];

      const inventory = await collectRemovalInventory({
        engine: eng,
        localData: local,
        imageRefs,
      });

      expect(inventory.images).toEqual([
        { ref: 'tpi-ide@sha256:aaa', present: true },
        { ref: 'tpi-proxy@sha256:bbb', present: false },
        { ref: 'tpi-error@sha256:ccc', present: false },
      ]);
    });

    it('returns empty images array when imageRefs is omitted', async () => {
      const eng = fakeEngine();
      const local = fakeLocalData();

      const inventory = await collectRemovalInventory({ engine: eng, localData: local });

      expect(inventory.images).toEqual([]);
    });
  });

  describe('end-to-end composite inventory', () => {
    it('aggregates local entries, docker resources and platform images into a consistent removal inventory', async () => {
      const localEntries: readonly LocalDataEntry[] = [
        { id: 'creds.json', label: 'User credentials', kind: 'secret' },
        { id: 'session.log', label: 'Session execution log', kind: 'log' },
      ];
      const eng = fakeEngine({
        listContainers: vi
          .fn()
          .mockResolvedValue([ref('c1', 'tpi-ide-s1', { [SESSION_LABEL_KEY]: 's1' })]),
        listNetworks: vi
          .fn()
          .mockResolvedValue([ref('n1', 'tpi-net-s1', { [SESSION_LABEL_KEY]: 's1' })]),
        listVolumes: vi.fn().mockImplementation((filter: { labels?: Record<string, string> }) => {
          if (filter.labels?.[ROLE_LABEL_KEY] === WORKSPACE_ROLE) {
            return Promise.resolve([
              ref('ws-ov', 'ws-alpha', {
                [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
                [SESSION_LABEL_KEY]: 's1',
                [ATTEMPT_LABEL_KEY]: 'att-1234',
              }),
              ref('ws-bk', 'ws-alpha-backing', {
                [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
                [SESSION_LABEL_KEY]: 's1',
                [ATTEMPT_LABEL_KEY]: 'att-1234',
              }),
            ]);
          }
          return Promise.resolve([ref('v1', 'tpi-scratch-s1', { [SESSION_LABEL_KEY]: 's1' })]);
        }),
        hasImage: vi.fn().mockResolvedValue(true),
      });

      const deps: InventoryDeps = {
        engine: eng,
        localData: fakeLocalData({ list: vi.fn().mockResolvedValue(localEntries) }),
        imageRefs: ['image@sha256:111'],
      };

      const inventory = await collectRemovalInventory(deps);

      expect(inventory.notes).toEqual([]);
      expect(inventory.localData).toEqual(localEntries);
      expect(inventory.docker.available).toBe(true);
      expect(inventory.docker.containers).toEqual([
        { id: 'c1', name: 'tpi-ide-s1', sessionId: 's1' },
      ]);
      expect(inventory.docker.networks).toEqual([
        { id: 'n1', name: 'tpi-net-s1', sessionId: 's1' },
      ]);
      expect(inventory.docker.sessionVolumes).toEqual([
        { id: 'v1', name: 'tpi-scratch-s1', sessionId: 's1' },
      ]);
      expect(inventory.docker.workspaceVolumes).toEqual([
        {
          name: 'ws-alpha',
          volumes: ['ws-alpha', 'ws-alpha-backing'],
          sessionId: 's1',
          attemptKey: 'att-1234',
          confirmationKey: 'att-1234',
        },
      ]);
      expect(inventory.images).toEqual([{ ref: 'image@sha256:111', present: true }]);
    });
  });
});
