import type { Connection, Section } from '../data-access/roadmap/roadmap.models';
import { withSubsections } from '../data-access/roadmap/roadmap.models';
import { ruleLeavesTyped } from './rule-tree';
import { canBePrerequisite, canHavePrerequisites, prerequisitePolicy } from './prerequisite-policy';
import { connectionsWithoutBoundary, prerequisitesOf } from './unlock-rules';

/** What an element of the picker is: a node or a whole section (unit or subsection). */
export type PrerequisiteOptionKind = 'node' | 'section';

/** Something a node rule can require, as the picker lists it. */
export interface PrerequisiteOption {
  readonly id: string;
  readonly kind: PrerequisiteOptionKind;
  readonly name: string;
  /** Where it lives in the course, for the line under a section: its parent path, empty on a unit. */
  readonly path: string;
  /** Requiring it would close a cycle: shown, never pickable. A saved one stays pickable. */
  readonly blocked: boolean;
  /** Translated explanation for a blocked row, when the caller has a more specific context. */
  readonly reason?: string;
  /**
   * A row the picker shows but never opens nor picks. Not used for the unit of the node: a node
   * can require another node of its own unit, so that unit is `blocked` as a whole (it would ask
   * the node to wait for itself) but stays open, with its nodes pickable.
   */
  readonly self?: boolean;
}

/** A section of the picker with its own row, its nodes and its own subsections. */
export interface PrerequisiteSection {
  /** The section element: a unit or a subsection the rule can require as a whole. */
  readonly element: PrerequisiteOption;
  readonly nodes: readonly PrerequisiteOption[];
  readonly sections: readonly PrerequisiteSection[];
}

/** Everything the rules tab of the node editor offers, and the order the rule is saved in. */
export interface PrerequisiteOptions {
  readonly sections: readonly PrerequisiteSection[];
  /** Every offered element once, in course order: names, positions and the saved rule read it. */
  readonly elements: readonly PrerequisiteOption[];
}

/** The picker of a node without anything to offer (a new node, or one outside the roadmap). */
export const NO_PREREQUISITE_OPTIONS: PrerequisiteOptions = { sections: [], elements: [] };

/**
 * What the rule of a node can require, whatever the unit and the order (PR #1424): every mandatory
 * node of the course but the node itself, plus every unit and subsection as an element of its own.
 *
 * Excluded: boundary nodes (a start/end is system bookkeeping), optional nodes (the student is not
 * asked for them), life-recovery nodes (only offered with no lives, they never block anything) and
 * the node the rule belongs to. A life-recovery owner requires nothing, so it is offered nothing
 * but what it already has saved, to take it out. A candidate that would close a `requires`
 * cycle comes `blocked`, except a prerequisite saved before, which is always offered so it can be
 * taken out of the rule. A section that holds the node is blocked too: requiring it would ask the
 * node to be completed before itself.
 *
 * `ownerMayRequire` is whether the owner may take prerequisites, for an editor whose lives policy
 * is not saved yet: a recovery node switched back to a standard one is offered everything again,
 * and a standard one being turned into a recovery one only what it has saved. Left out, it comes
 * from the saved policy of the owner.
 */
export function prerequisiteOptionsOf(
  sections: readonly Section[],
  connections: readonly Connection[],
  ownerNodeId: string,
  ownerMayRequire?: boolean,
): PrerequisiteOptions {
  const saved = savedElementsOf(sections, connections, ownerNodeId);
  const elements: PrerequisiteOption[] = [];
  const policy = prerequisitePolicy(sections, connections);
  const owner = withSubsections(sections)
    .flatMap(section => section.activities)
    .find(node => node.id === ownerNodeId);
  const hasOwner = owner !== undefined;
  const mayRequire = ownerMayRequire ?? (!owner || canHavePrerequisites(owner));
  if (!mayRequire) return savedOnlyOptions(sections, saved);
  const savedKey = (kind: PrerequisiteOptionKind, id: string): string => `${kind}:${id}`;
  const blockedFor = (kind: PrerequisiteOptionKind, id: string): boolean => {
    // The saved policy of the owner does not count here: whether it may require is decided above.
    const wouldReject = hasOwner
      ? policy({ kind: 'node', id: ownerNodeId }, { kind, id }).reasons.some(
          reason => reason !== 'recoveryOwner',
        )
      : false;
    return wouldReject && !saved.has(savedKey(kind, id));
  };

  const build = (list: readonly Section[], parentPath: string): PrerequisiteSection[] =>
    list.map(section => {
      const element: PrerequisiteOption = {
        id: section.id,
        kind: 'section',
        name: section.name,
        path: parentPath,
        blocked: blockedFor('section', section.id),
      };
      elements.push(element);
      const nodes = section.activities
        .filter(
          activity =>
            activity.id !== ownerNodeId &&
            (canBePrerequisite(activity) || saved.has(savedKey('node', activity.id))),
        )
        .map((activity): PrerequisiteOption => ({
          id: activity.id,
          kind: 'node',
          name: activity.name,
          path: '',
          blocked: blockedFor('node', activity.id),
        }));
      elements.push(...nodes);
      return {
        element,
        nodes,
        sections: build(section.subsections ?? [], joinPath(parentPath, section.name)),
      };
    });

  return { sections: build(sections, ''), elements };
}

/**
 * What the rule of a node that does not exist yet can require. Same offer as for a saved node,
 * except that the unit (and every unit above it) the node is going to live in is blocked as a whole:
 * requiring the section that holds the node would ask it to be completed before itself. Its nodes
 * stay pickable, as a node may require another one of its own unit.
 */
export function prerequisiteOptionsForNewNode(
  sections: readonly Section[],
  connections: readonly Connection[],
  targetSectionId: string,
): PrerequisiteOptions {
  const options = prerequisiteOptionsOf(sections, connections, '');
  const holders = sectionChainTo(sections, targetSectionId);
  const block = (option: PrerequisiteOption): PrerequisiteOption =>
    holders.has(option.id) ? { ...option, blocked: true } : option;
  const walk = (list: readonly PrerequisiteSection[]): PrerequisiteSection[] =>
    list.map(section => ({
      element: block(section.element),
      nodes: section.nodes,
      sections: walk(section.sections),
    }));
  return { sections: walk(options.sections), elements: options.elements.map(block) };
}

/** Ids of the section with this id and of every section above it; empty when it is not there. */
function sectionChainTo(sections: readonly Section[], targetId: string): Set<string> {
  const chain = new Set<string>();
  const visit = (list: readonly Section[], path: readonly string[]): boolean =>
    list.some(section => {
      const here = [...path, section.id];
      if (section.id === targetId || visit(section.subsections ?? [], here)) {
        here.forEach(id => chain.add(id));
        return true;
      }
      return false;
    });
  visit(sections, []);
  return chain;
}

/**
 * The picker of a node that may only take prerequisites out (a life-recovery node that still has
 * some): only the selected elements stay, inside the sections that hold them. A section kept only
 * to hold a selected node is blocked, so nothing new can be picked.
 */
export function onlySelectedPrerequisites(
  sections: readonly PrerequisiteSection[],
  selected: ReadonlySet<string>,
): PrerequisiteSection[] {
  return sections.flatMap(section => {
    const nodes = section.nodes.filter(node => selected.has(node.id));
    const children = onlySelectedPrerequisites(section.sections, selected);
    const own = selected.has(section.element.id);
    if (!own && nodes.length === 0 && children.length === 0) return [];
    const element = own ? section.element : { ...section.element, blocked: true };
    return [{ element, nodes, sections: children }];
  });
}

/** Name of the given element among the offered ones, or its id when the roadmap no longer has it. */
export function optionNameOf(options: PrerequisiteOptions, elementId: string): string {
  return options.elements.find(element => element.id === elementId)?.name ?? elementId;
}

/** A kind-qualified identity; node and section ids can coincide. */
export interface PrerequisiteReference {
  readonly id: string;
  readonly kind: PrerequisiteOptionKind;
}

/** Offered identities; the legacy overload remains for the Courses section editor. */
export function optionIdsOf(options: PrerequisiteOptions): Set<string>;
export function optionIdsOf(options: PrerequisiteOptions, typed: true): PrerequisiteReference[];
export function optionIdsOf(
  options: PrerequisiteOptions,
  typed?: true,
): Set<string> | PrerequisiteReference[] {
  return typed
    ? options.elements.map(({ id, kind }) => ({ id, kind }))
    : new Set(options.elements.map(element => element.id));
}

/** Whether the rule names a section, without confusing equal node and section ids. */
export function ruleNamesSection(
  _options: PrerequisiteOptions,
  elements: readonly PrerequisiteReference[],
): boolean {
  return elements.some(element => element.kind === 'section');
}

/** A prerequisite saved on the node: the rule tree when it has one, its edges otherwise. */
function savedElementsOf(
  sections: readonly Section[],
  connections: readonly Connection[],
  ownerNodeId: string,
): Set<string> {
  const node = withSubsections(sections)
    .flatMap(section => section.activities)
    .find(activity => activity.id === ownerNodeId);
  if (node?.rule)
    return new Set(ruleLeavesTyped(node.rule, 'node').map(ref => `${ref.kind}:${ref.id}`));
  return new Set(
    prerequisitesOf(connectionsWithoutBoundary(sections, connections), ownerNodeId).map(
      id => `node:${id}`,
    ),
  );
}

/**
 * The offer of an owner that may require nothing (a life-recovery node): only what it has saved.
 * Saved elements stay selectable, so an old prerequisite can still be taken out; only a section kept
 * just to hold a saved node comes blocked, so nothing new is picked.
 */
function savedOnlyOptions(
  sections: readonly Section[],
  saved: ReadonlySet<string>,
): PrerequisiteOptions {
  const elements: PrerequisiteOption[] = [];
  const build = (list: readonly Section[], parentPath: string): PrerequisiteSection[] =>
    list.flatMap(section => {
      const own = saved.has(`section:${section.id}`);
      const element: PrerequisiteOption = {
        id: section.id,
        kind: 'section',
        name: section.name,
        path: parentPath,
        blocked: !own,
      };
      const nodes = section.activities
        .filter(activity => saved.has(`node:${activity.id}`))
        .map((activity): PrerequisiteOption => ({
          id: activity.id,
          kind: 'node',
          name: activity.name,
          path: '',
          blocked: false,
        }));
      // Course order, as the full offer: the section, its nodes and then its subsections.
      const start = elements.length;
      elements.push(element, ...nodes);
      const children = build(section.subsections ?? [], joinPath(parentPath, section.name));
      if (!own && nodes.length === 0 && children.length === 0) {
        elements.splice(start);
        return [];
      }
      return [{ element, nodes, sections: children }];
    });
  return { sections: build(sections, ''), elements };
}

function joinPath(parent: string, name: string): string {
  return parent ? `${parent} › ${name}` : name;
}
