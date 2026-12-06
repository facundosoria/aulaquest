import { spanishI18n } from '../../../../core/i18n/i18n-testing';

import { DOCKER_DIAGNOSTICS, dockerRunTroubles } from './docker-run-help';
import { APP_CONTAINER_NAME } from './run-command';

describe('docker run help', () => {
  const i18n = spanishI18n();
  const params = { name: APP_CONTAINER_NAME };

  it('lists every console error of the contract, in order', () => {
    const troubles = dockerRunTroubles(i18n);

    expect(troubles.map(trouble => trouble.symptom)).toEqual([
      i18n.t('attemptLaunch.troubles.notRecognized.symptom', params),
      i18n.t('attemptLaunch.troubles.daemon.symptom', params),
      i18n.t('attemptLaunch.troubles.nameInUse.symptom', params),
      i18n.t('attemptLaunch.troubles.noDisplay.symptom', params),
      i18n.t('attemptLaunch.troubles.sandbox.symptom', params),
      i18n.t('attemptLaunch.troubles.extraArguments.symptom', params),
      i18n.t('attemptLaunch.troubles.pullDenied.symptom', params),
      i18n.t('attemptLaunch.troubles.invalidCode.symptom', params),
    ]);
  });

  it('substitutes the fixed container name where the messages carry it', () => {
    const troubles = dockerRunTroubles(i18n);

    expect(troubles[2].symptom).toContain(APP_CONTAINER_NAME);
    expect(troubles[2].remedy).toContain(`docker stop ${APP_CONTAINER_NAME}`);
  });

  it('gives every error both a symptom and a remedy', () => {
    for (const trouble of dockerRunTroubles(i18n)) {
      expect(trouble.symptom.length).toBeGreaterThan(0);
      expect(trouble.remedy.length).toBeGreaterThan(0);
    }
  });

  it('ships the diagnostics a student can run in the terminal', () => {
    expect(DOCKER_DIAGNOSTICS).toEqual([
      'docker version',
      'wsl --version',
      'wsl --update',
      'wsl --shutdown',
    ]);
  });
});
