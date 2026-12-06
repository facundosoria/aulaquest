import { describe, expect, it } from 'vitest';
import type { RequirementCheck, RequirementCheckId, RequirementsReport } from '@tpi/core';
import {
  checkProblemTitle,
  checkStatusLabel,
  checkTitle,
  describeChecks,
  isEngineStarting,
  splitRemediation,
} from './checks-view';

const check = (
  id: RequirementCheckId,
  status: RequirementCheck['status'],
  extra: Partial<RequirementCheck> = {},
): RequirementCheck => ({ id, status, ...extra });

const report = (checks: RequirementCheck[]): RequirementsReport => ({
  checks,
  passed: checks.every(
    (c) => c.status === 'pass' || c.status === 'warn' || c.status === 'not-applicable',
  ),
  system: { os: 'linux' },
});

describe('checkProblemTitle', () => {
  it('names the problem, not the check, for the title of a failed card', () => {
    expect(checkProblemTitle('docker-running')).toBe('Docker no está corriendo');
    expect(checkProblemTitle('disk')).toBe('Poco espacio libre en disco');
    expect(checkProblemTitle('connectivity')).toBe('No hay conexión con la plataforma');
    expect(checkProblemTitle('docker-running')).not.toBe(checkTitle('docker-running'));
  });
});

describe('checkTitle', () => {
  it('names the Docker access check apart from Docker running (DSK-031)', () => {
    expect(checkTitle('docker-access')).toBe('Acceso a Docker');
    expect(checkTitle('docker-running')).toBe('Docker está corriendo');
  });

  it('names the container checks for the student', () => {
    expect(checkTitle('engine-os-type')).toBe('Contenedores Linux');
    expect(checkTitle('engine-memory')).toBe('Memoria del motor de contenedores');
    expect(checkTitle('engine-supported')).toBe('Motor de contenedores');
    expect(checkTitle('display')).toBe('Pantalla');
    expect(checkTitle('network-mode')).toBe('Red del contenedor de la app');
    expect(checkTitle('data-volume')).toBe('Volumen de datos de la app');
  });
});

describe('checkStatusLabel', () => {
  it('says a check that does not apply is not a failure', () => {
    expect(checkStatusLabel('not-applicable')).toBe('No aplica');
    expect(checkStatusLabel('skipped')).toBe('Sin revisar');
  });
});

describe('splitRemediation', () => {
  it('takes the first sentence as the problem and the rest as ordered steps', () => {
    expect(
      splitRemediation(
        'Docker is not available. Install or start Docker Desktop (or the Docker Engine) and retry.',
      ),
    ).toEqual({
      problem: 'Docker is not available.',
      steps: ['Install or start Docker Desktop (or the Docker Engine) and retry.'],
    });
  });

  it('does not invent a list out of a single sentence', () => {
    expect(splitRemediation('Wait until Docker is ready.')).toEqual({
      problem: 'Wait until Docker is ready.',
      steps: [],
    });
  });

  it('does not split inside quoted commands or at file extensions', () => {
    const text =
      'Docker has 3.0 GB of memory; the assessment needs about 8.0 GB. Give WSL more memory ("memory=8GB" under [wsl2] in %UserProfile%\\.wslconfig), run "wsl --shutdown", restart Docker Desktop and try again.';
    const { problem, steps } = splitRemediation(text);
    expect(problem).toBe('Docker has 3.0 GB of memory; the assessment needs about 8.0 GB.');
    expect(steps).toHaveLength(1);
    expect(steps[0]).toContain('.wslconfig');
  });

  it('splits the actionable disk remediation without cutting at the drive letter', () => {
    const text =
      'Hace falta al menos 4.0 GB de espacio libre en el disco del sistema (detectamos 2.0 GB). Liberá espacio en C: y volvé a revisar. Si usás Docker Desktop, borrar imágenes por dentro no devuelve espacio hasta compactar el disco virtual, y esta app no lo compacta.';
    const { problem, steps } = splitRemediation(text);
    expect(problem).toContain('4.0 GB');
    expect(steps).toHaveLength(2);
    expect(steps[1]).toContain('Docker Desktop');
  });

  it('splits Spanish sentences, also after an accented capital or an inverted mark', () => {
    const { problem, steps } = splitRemediation(
      'Poco espacio. Útil: "docker system prune". ¿Sigue igual? Reiniciá la app.',
    );
    expect(problem).toBe('Poco espacio.');
    expect(steps).toEqual(['Útil: "docker system prune".', '¿Sigue igual?', 'Reiniciá la app.']);
  });

  it('is empty for an empty text', () => {
    expect(splitRemediation('  ')).toEqual({ problem: '', steps: [] });
  });
});

describe('describeChecks: everything passed', () => {
  const ok = report([
    check('docker-running', 'pass'),
    check('docker-version', 'pass', { detail: '27.1.0' }),
    check('ram', 'not-applicable', { detail: 'Not checked inside the container.' }),
    check('connectivity', 'pass'),
  ]);

  it('counts the passed checks and keeps the ones that do not apply out of the list', () => {
    const card = describeChecks(ok);
    expect(card.kind).toBe('ok');
    if (card.kind !== 'ok') return;
    expect(card.passedCount).toBe(3);
    expect(card.notApplicableCount).toBe(1);
    expect(card.rows.map((row) => row.id)).toEqual([
      'docker-running',
      'docker-version',
      'connectivity',
    ]);
    expect(card.rows[1]).toMatchObject({ title: 'Versión de Docker', detail: '27.1.0' });
  });
  it('keeps the disk locations and the not-measured note in the row detail (DSK-002)', () => {
    const withDisk = report([
      check('disk', 'pass', {
        detail:
          'Disco C: (volumen del espacio de trabajo): 10.0 GB libres; Datos de Docker: no medidos (el motor los guarda dentro de su máquina virtual)',
      }),
    ]);
    const card = describeChecks(withDisk);
    if (card.kind !== 'ok') throw new Error('expected an ok card');
    expect(card.rows[0]?.detail).toContain('Disco C:');
    expect(card.rows[0]?.detail).toContain('no medidos');
  });

  it('shows a warned disk as a pass with a warning label, never as a failure', () => {
    const warned = report([
      check('disk', 'warn', { detail: '10.0 GB libres' }),
      check('ram', 'pass'),
    ]);
    const card = describeChecks(warned);
    if (card.kind !== 'ok') throw new Error('expected an ok card');
    // A warning counted as passed keeps the banner honest and never hides the row.
    expect(card.passedCount).toBe(2);
    expect(card.rows[0]).toMatchObject({ id: 'disk', status: 'warn', statusLabel: 'Con aviso' });
  });
});
describe('describeChecks: failures are grouped', () => {
  const failing = report([
    check('docker-running', 'pass'),
    check('disk', 'fail', {
      detail: '6.0 GB',
      remediation:
        'At least 15.0 GB of free space is required (detected: 6.0 GB). Free some space and retry.',
    }),
    check('wsl2', 'not-applicable'),
    check('connectivity', 'fail', {
      remediation: 'The backend is not reachable. Check your internet connection and try again.',
    }),
    check('ram', 'skipped'),
  ]);

  it('shows ONLY the failing items, each with its problem and steps', () => {
    const card = describeChecks(failing);
    expect(card.kind).toBe('failed');
    if (card.kind !== 'failed') return;
    expect(card.fixes.map((fix) => fix.id)).toEqual(['disk', 'connectivity']);
    expect(card.fixes[0]).toMatchObject({
      title: 'Poco espacio libre en disco',
      problem: 'At least 15.0 GB of free space is required (detected: 6.0 GB).',
      steps: ['Free some space and retry.'],
      detail: '6.0 GB',
    });
    expect(card.fixes[1]?.steps).toEqual(['Check your internet connection and try again.']);
  });

  it('keeps the rest apart: correct and skipped rows, without the ones that do not apply', () => {
    const card = describeChecks(failing);
    if (card.kind !== 'failed') throw new Error('expected failures');
    expect(card.restCount).toBe(3);
    expect(card.rows.map((row) => row.id)).toEqual(['docker-running', 'ram']);
  });
});

describe('Docker still starting', () => {
  const starting = report([
    check('docker-running', 'pass'),
    check('docker-version', 'skipped', {
      detail: 'Docker is still starting.',
      remediation: 'Docker is still starting and did not answer in time.',
    }),
    check('engine-memory', 'skipped', { detail: 'Docker is still starting.' }),
  ]);

  it('is its own state: no failure, but the gate is closed', () => {
    expect(starting.passed).toBe(false);
    expect(isEngineStarting(starting)).toBe(true);
    expect(describeChecks(starting)).toEqual({ kind: 'starting' });
  });

  it('is not "starting" when something failed or when everything passed', () => {
    expect(isEngineStarting(report([check('disk', 'fail', { remediation: 'x.' })]))).toBe(false);
    expect(isEngineStarting(report([check('disk', 'pass')]))).toBe(false);
  });

  it('never reports "0 requirements not met": there is no failed-count sentence at all', () => {
    expect(JSON.stringify(describeChecks(starting))).not.toMatch(/not met|0 /);
  });
});
