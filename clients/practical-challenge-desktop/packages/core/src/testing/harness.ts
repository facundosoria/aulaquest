import { buildLaunchUri } from '@tpi/contracts';
import { createAssessmentSession, type AssessmentSessionDeps } from '../assessment-session';
import {
  createFakeConsentText,
  createFakeCrypto,
  createFakeTime,
  createMemoryStorage,
  createScriptedSessionApi,
  exchangeResponse,
  flushPromises,
  success,
} from './fakes';

export const CODE = '7KQ2-M9XP';
export const LINK = buildLaunchUri(CODE);

/** An assessment session wired with fakes, a fake clock and a scripted API. */
export function createHarness(overrides: Partial<AssessmentSessionDeps> = {}) {
  const time = createFakeTime();
  const api = createScriptedSessionApi();
  const storage = createMemoryStorage();
  const crypto = createFakeCrypto();
  const warnings: string[] = [];
  let uuid = 0;
  let randomValue = 0.5;
  const session = createAssessmentSession({
    api,
    storage,
    crypto,
    consentText: createFakeConsentText(),
    clock: time.clock,
    schedule: time.schedule,
    random: () => randomValue,
    newInstallId: () => `install-${++uuid}`,
    appVersion: '1.0.0',
    os: 'Test OS',
    onWarning: (message) => warnings.push(message),
    ...overrides,
  });

  /** Runs the whole happy path: link, consent accepted, exchange answered with `response`. */
  async function pair(response = exchangeResponse()) {
    api.onExchange(success(response));
    session.flow.begin(LINK);
    return session.flow.accept();
  }

  return {
    time,
    api,
    storage,
    crypto,
    session,
    warnings,
    pair,
    setRandom: (value: number) => {
      randomValue = value;
    },
    flush: flushPromises,
  };
}
