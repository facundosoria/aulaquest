import { PortError } from '../errors';
import type { ContainerEnginePort } from '../ports/container-engine';
import type { LocalDataPort } from './inventory';
import type { RemovalItem, RemovalPlan } from './policy';
import { m } from '../messages/index';

export type RemovalOutcomeStatus = 'removed' | 'failed' | 'skipped';

export interface RemovalOutcome {
  readonly item: RemovalItem;
  readonly status: RemovalOutcomeStatus;
  readonly message?: string;
}

export interface RemovalReport {
  readonly outcomes: readonly RemovalOutcome[];
  readonly removed: number;
  readonly failed: number;
  readonly skipped: number;
}

export type RemovalEngine = Pick<
  ContainerEnginePort,
  'removeContainer' | 'removeNetwork' | 'removeVolume'
>;

export interface RemovalPorts {
  readonly engine: RemovalEngine;
  readonly localData: LocalDataPort;
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

/**
 * Carries out a plan item by item. One failure is reported for that item and never stops the rest,
 * except that a failed workspace volume makes the executor skip the remaining volumes of the same unit
 * (never half a workspace); a resource that is already gone counts as removed. A workspace item without its confirmation is
 * skipped even if a hand-built plan carries it. A refused plan does nothing.
 */
export async function executeRemovalPlan(
  plan: RemovalPlan,
  ports: RemovalPorts,
): Promise<RemovalReport> {
  const outcomes: RemovalOutcome[] = [];
  if (plan.refused === undefined) {
    // Units (overlay + backing volume) that already lost a member: their remaining items are not touched.
    const brokenUnits = new Set<string>();
    for (const item of plan.items) {
      if (item.unit !== undefined && brokenUnits.has(item.unit)) {
        outcomes.push({
          item,
          status: 'skipped',
          message: m('dataRemovalExecutor.se-conservo-porque-no-se', { unit: item.unit }),
        });
        continue;
      }
      const outcome = await removeOne(item, ports);
      if (
        outcome.status === 'failed' &&
        item.kind === 'workspace-volume' &&
        item.unit !== undefined
      ) {
        brokenUnits.add(item.unit);
      }
      outcomes.push(outcome);
    }
  }
  const count = (status: RemovalOutcomeStatus): number =>
    outcomes.filter((outcome) => outcome.status === status).length;
  return {
    outcomes,
    removed: count('removed'),
    failed: count('failed'),
    skipped: count('skipped'),
  };
}

async function removeOne(item: RemovalItem, ports: RemovalPorts): Promise<RemovalOutcome> {
  if (item.kind === 'workspace-volume' && item.confirmed !== true) {
    return { item, status: 'skipped', message: m('dataRemovalExecutor.no-se-confirmo-el-espacio') };
  }
  try {
    switch (item.kind) {
      case 'container':
        // Never the volumes: a workspace must outlive its containers.
        await ports.engine.removeContainer(item.id, { force: true });
        break;
      case 'network':
        await ports.engine.removeNetwork(item.id);
        break;
      case 'volume':
      case 'workspace-volume':
        await ports.engine.removeVolume(item.id);
        break;
      case 'local-data':
        await ports.localData.remove(item.id);
        break;
    }
    return { item, status: 'removed' };
  } catch (error) {
    if (error instanceof PortError && error.code === 'not-found') {
      return { item, status: 'removed' };
    }
    return { item, status: 'failed', message: messageOf(error) };
  }
}
