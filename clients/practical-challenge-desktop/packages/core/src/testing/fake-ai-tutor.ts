import type { AiTutorPort, TutorMaterial, TutorRequest, TutorResponse } from '../ports/ai-tutor';
import type { Schedule } from '../ports/scheduler';
import { TutorError } from '../tutor/tutor-errors';

export type FakeTutorMode = TutorResponse['state'] | 'timeout' | 'rate-limited';
export interface FakeAiTutor extends AiTutorPort {
  mode: FakeTutorMode;
  readonly requests: readonly TutorRequest[];
  /** Welcome returned by openConversation; undefined means no welcome. */
  welcomeMessage: string | undefined;
  /** When true, openConversation rejects. */
  failOpen: boolean;
  readonly openedSessions: readonly string[];
  /** Material returned by listMaterials. */
  materials: readonly TutorMaterial[];
  /** When true, listMaterials rejects. */
  failMaterials: boolean;
}

/** Development/test adapter only; callers must never select it for a packaged app. */
export function createFakeAiTutor(
  options: {
    readonly mode?: FakeTutorMode;
    readonly schedule?: Schedule;
    readonly delayMs?: number;
    /** Material listMaterials starts with; a demo of the selector in development. */
    readonly materials?: readonly TutorMaterial[];
  } = {},
): FakeAiTutor {
  const delay = options.delayMs ?? 0;
  if (!Number.isFinite(delay) || delay < 0 || (delay > 0 && options.schedule === undefined)) {
    throw new Error('A nonnegative delay and a scheduler for delayed replies are required.');
  }
  const requests: TutorRequest[] = [];
  const opened: string[] = [];
  const fake: FakeAiTutor = {
    mode: options.mode ?? 'completed',
    welcomeMessage: undefined,
    failOpen: false,
    materials: options.materials ?? [],
    failMaterials: false,
    get openedSessions() {
      return [...opened];
    },
    openConversation(sessionId) {
      opened.push(sessionId);
      if (fake.failOpen) return Promise.reject(new TutorError('unavailable'));
      return Promise.resolve({
        conversationId: '00000000-0000-4000-8000-000000000001',
        welcomeMessage: fake.welcomeMessage,
      });
    },
    listMaterials() {
      if (fake.failMaterials) return Promise.reject(new TutorError('unavailable'));
      return Promise.resolve(fake.materials);
    },
    get requests() {
      return [...requests];
    },
    async ask(request) {
      requests.push({ ...request });
      const mode = fake.mode;
      if (delay > 0)
        await new Promise<void>((resolve) => {
          options.schedule?.(resolve, delay);
        });
      if (mode === 'timeout') throw new TutorError('timeout');
      if (mode === 'rate-limited') throw new TutorError('rate-limited', 30);
      return {
        state: mode,
        message: `Fake tutor (${mode}): What is the smallest example you can reason through?`,
        conversationId: '00000000-0000-4000-8000-000000000001',
      };
    },
  };
  return fake;
}
