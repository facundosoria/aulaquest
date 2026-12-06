import { Params } from '@angular/router';

import {
  Activity,
  Section,
  withSubsections,
} from '../../roadmap/data-access/roadmap/roadmap.models';
import { isHiddenFromStudent } from '../../roadmap/domain/node-visibility';

/** A challenge node of the course map, with the unit or zone that holds it. */
export interface IntroNode {
  node: Activity;
  sectionId: string;
}

/** Whether a node opens a challenge attempt: the nodes the course list offers to a student. */
export function isChallengeNode(node: Activity): boolean {
  return (
    (node.type === 'theoretical-challenge' ||
      node.type === 'practical-challenge' ||
      node.type === 'boss') &&
    !!node.challengeId
  );
}

/**
 * The query parameters of a challenge introduction, taken from the node that opens it: its type,
 * its unit and its lives policy, and the node's own overrides of the challenge settings, so the
 * attempt opens exactly as the node would open it. The course list builds its link with them, and
 * the introduction rebuilds them when it is opened by address without a node.
 * @param node the challenge node
 * @param sectionId unit or zone that holds the node
 */
export function challengeIntroQueryParams(node: Activity, sectionId: string): Params {
  return {
    nodeId: node.id,
    nodeType: node.type,
    sectionId,
    livesPolicy: node.livesPolicy ?? null,
    // The node's own settings override the challenge for this course/node only. Zero is a real
    // override: it means no free attempts and the only attempt stakes a life.
    nodeAllowedRetries: node.allowedRetries ?? null,
    nodeTimeLimitMinutes: node.timeLimitMinutes ?? null,
    nodeUsesAi: node.usesAi ?? null,
    nodeAiRoles: node.aiRoles === undefined ? null : node.aiRoles.join(','),
    nodeAiMode: node.aiMode ?? null,
    nodeAgentLevel: node.agentLevel ?? null,
    nodeDifficulty: node.difficulty ?? null,
    // The node's item rules, so the intro's entry question marks what it leaves out; null when the
    // node does not restrict them (an empty value means it allows none).
    itemEffects: node.allowedItemEffects ? node.allowedItemEffects.join(',') : null,
  };
}

/**
 * The only node of the course map that offers this challenge to the student (one that is not
 * hidden from them; a locked one still counts, and the gate then says why it cannot start), or
 * null when there is none or there are several (the same challenge in two units): then the page
 * cannot tell which node's rules apply and the student opens it from the map.
 * @param sections units of the course map, with their zones
 * @param challengeId challenge of the introduction
 */
export function introNodeOf(sections: readonly Section[], challengeId: string): IntroNode | null {
  const matches = withSubsections(sections).flatMap(section =>
    section.activities
      .filter(
        node =>
          node.challengeId === challengeId && isChallengeNode(node) && !isHiddenFromStudent(node),
      )
      .map(node => ({ node, sectionId: section.id })),
  );
  return matches.length === 1 ? matches[0] : null;
}
