import { randomUUID } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import type { TutorConversationState } from '@tpi/core';
import { createFakeAiTutor } from '../../../../../packages/core/src/testing/fake-ai-tutor';
import { createTutorController } from '../tutor-controller';
import { createIdeRuntime, type IdeRuntime } from '../runtime';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerProbe } from './docker-probe';
import { ideResourceNames } from './docker-ide-provider';
import { egressProxyDevImage, editorGatewayDevImage } from './integration-dev-images';
import { runCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';

const reachable = await createDockerProbe({ platform: process.platform, run: runCommand }).ping();
const sessionId = `tutorit${randomUUID().replaceAll('-', '').slice(0, 12)}`;
const names = ideResourceNames(sessionId);
const api = createFakeAiTutor();
const tutor = createTutorController({ api, newRequestId: randomUUID });
tutor.setSession(sessionId, 'SOCRATIC_TUTOR');

describe.skipIf(!reachable)('IDE tutor through the real container bridge', () => {
  let runtime: IdeRuntime | undefined;
  beforeAll(async () => {
    runtime = createIdeRuntime({
      egressImage: egressProxyDevImage,
      editorGatewayImage: editorGatewayDevImage,
      image: createDevIdeImageSource({
        run: runCommand,
        contextDir: 'images/ide',
        buildIfMissing: false,
      }),
      tutor,
    });
    await runtime.provider.start({ sessionId });
  });
  afterAll(async () => {
    if (runtime === undefined) return;
    await runtime.provider.shutdown(sessionId);
    await runtime.engine.removeVolume(names.workspace);
    await runtime.engine.removeVolume(names.backing);
  });

  async function request(
    command: unknown,
  ): Promise<{ t: string; state?: TutorConversationState; code?: string }> {
    // Exercise the extension's socket protocol as the unprivileged student inside the IDE.
    const script = `const net=require('node:net');const s=net.connect('/run/tpi/runner.sock');s.setEncoding('utf8');s.on('connect',()=>s.write(${JSON.stringify(JSON.stringify({ t: 'tutor', request: command }) + '\n')}));s.on('data',c=>process.stdout.write(c));s.on('error',()=>process.exit(1));setTimeout(()=>process.exit(2),5000).unref();`;
    return JSON.parse(
      await docker(
        'exec',
        '--user',
        '1000:1000',
        names.container,
        '/opt/code-server/lib/node',
        '-e',
        script,
      ),
    ) as { t: string; state?: TutorConversationState; code?: string };
  }

  it('installs the bundled tutor extension and returns a fake reply through signed host frames', async () => {
    const manifest = JSON.parse(
      await docker(
        'exec',
        '--user',
        '1000:1000',
        names.container,
        'cat',
        '/opt/code-server/lib/vscode/extensions/tpi.tutor-1.0.0/package.json',
      ),
    ) as { contributes: { commands: { command: string }[] } };
    expect(manifest.contributes.commands[0]?.command).toBe('tpi.tutor.open');
    expect(await request({ action: 'send', message: 'How do I begin?' })).toMatchObject({
      t: 'tutor-state',
      state: { status: 'completed', messages: [{ role: 'user' }, { role: 'assistant' }] },
    });
    expect(api.requests[0]?.sessionId).toBe(sessionId);
    expect((await request({ action: 'state' })).state?.messages).toHaveLength(2);
  });
  it('rejects an IDE-selected session and reports retryable failures without resending automatically', async () => {
    expect(
      await request({ action: 'send', sessionId: 'another-session', message: 'Hi' }),
    ).toMatchObject({ t: 'error', code: 'tutor-denied' });
    api.mode = 'timeout';
    const before = api.requests.length;
    expect((await request({ action: 'send', message: 'Hint?' })).state?.failure).toMatchObject({
      code: 'timeout',
      retryable: true,
    });
    expect(api.requests).toHaveLength(before + 1);
    const original = api.requests.at(-1);
    api.mode = 'completed';
    await request({ action: 'retry' });
    expect(api.requests.at(-1)).toEqual(original);
  });
});
