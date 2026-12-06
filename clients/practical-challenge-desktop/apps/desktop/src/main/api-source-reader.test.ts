import { describe, expect, it, vi } from 'vitest';
import type { ContainerEnginePort, ContainerInfo } from '@tpi/core';
import { createEngineSourceReader } from './api-source-reader';

const scope = { sessionId: 's-1' };
const ide = (state: ContainerInfo['state'] = 'running'): ContainerInfo => ({
  id: 'ide123456789',
  name: 'tpi-ide-s-1',
  image: 'tpi-ide:dev',
  state,
  labels: { 'tpi.session': 's-1', 'tpi.role': 'ide' },
});

const LISTING = [
  'src/Main.java\t120\t1793900000.5',
  'src/api/Routes.cs\t80\t1793900001.5',
  'src/test/java/MainTest.java\t50\t1793900002.5', // pruebas: fuera
  'frontend/Server.java\t50\t1793900002.5', // front: fuera
  '../outside/Evil.java\t10\t1\n', // fuera del workspace
  '/abs/Evil.java\t10\t1',
  'src/Huge.java\t999999\t1793900003.5', // demasiado grande
].join('\n');

function fakeEngine(containers: ContainerInfo[], files: Record<string, string>, listing = LISTING) {
  const attach = vi.fn(
    (request: { command: readonly string[]; onStdout: (text: string) => void }) => {
      const [program, ...args] = request.command;
      let exitCode: number | null = 0;
      if (program === '/usr/bin/find') request.onStdout(listing);
      else if (program === '/bin/cat') {
        const content = files[(args.at(-1) ?? '').replace('/workspace/', '')];
        if (content === undefined) exitCode = 1;
        else request.onStdout(content);
      }
      return Promise.resolve({
        write: vi.fn(),
        endInput: vi.fn(),
        stop: vi.fn(),
        done: Promise.resolve({ exitCode }),
      });
    },
  );
  const engine = {
    listContainers: vi.fn(() => Promise.resolve(containers)),
    attachProcess: attach,
  } as unknown as ContainerEnginePort;
  return { engine, attach };
}

describe('engine source reader', () => {
  it('lists only the scannable source files of the workspace and reads them with fixed executables', async () => {
    const f = fakeEngine([ide()], {
      'src/Main.java': 'class Main {}',
      'src/api/Routes.cs': 'class Routes {}',
    });
    const files = await createEngineSourceReader(f.engine).read(scope);
    expect(files).toEqual([
      { path: 'src/api/Routes.cs', content: 'class Routes {}' },
      { path: 'src/Main.java', content: 'class Main {}' },
    ]);
    const commands = f.attach.mock.calls.map(([request]) => request.command);
    expect(commands[0]?.[0]).toBe('/usr/bin/find');
    expect(commands[0]).toContain('/workspace');
    expect(commands.slice(1)).toEqual([
      ['/bin/cat', '--', '/workspace/src/api/Routes.cs'],
      ['/bin/cat', '--', '/workspace/src/Main.java'],
    ]);
  });

  it('the signature changes when a file is saved and not when nothing changed', async () => {
    const before = await createEngineSourceReader(fakeEngine([ide()], {}).engine).signature(scope);
    const same = await createEngineSourceReader(fakeEngine([ide()], {}).engine).signature(scope);
    const saved = await createEngineSourceReader(
      fakeEngine([ide()], {}, LISTING.replace('1793900000.5', '1793900099.5')).engine,
    ).signature(scope);
    expect(same).toBe(before);
    expect(saved).not.toBe(before);
    expect(before).toContain('src/Main.java:120:1793900000.5');
  });

  it('skips a file it cannot read and keeps the rest', async () => {
    const f = fakeEngine([ide()], { 'src/api/Routes.cs': 'class Routes {}' });
    const files = await createEngineSourceReader(f.engine).read(scope);
    expect(files.map((file) => file.path)).toEqual(['src/api/Routes.cs']);
  });

  it('returns nothing, without throwing, when there is no running IDE or the engine fails', async () => {
    expect(await createEngineSourceReader(fakeEngine([], {}).engine).read(scope)).toEqual([]);
    expect(
      await createEngineSourceReader(fakeEngine([ide('exited')], {}).engine).signature(scope),
    ).toBe('');
    const broken = fakeEngine([ide()], {});
    (broken.engine.listContainers as ReturnType<typeof vi.fn>).mockRejectedValueOnce(
      new Error('x'),
    );
    expect(await createEngineSourceReader(broken.engine).read(scope)).toEqual([]);
  });
});
