import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericIcon,
  GenericIconButton,
  GenericTooltip,
  type GenericIconName,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { NodeCountedAttempt } from '../../../challenges/data-access/node-feedback.service';
import type { MissingRule, NodeType } from '../../data-access/roadmap/roadmap.models';
import {
  availabilityNoticeOf,
  availabilityWindowStateOf,
  type AvailabilityNotice,
  type UnitNodeEntry,
} from '../../data-access/roadmap/unit-content';
import { VisitService } from '../../data-access/roadmap/visit.service';
import type { ExplainedGroup } from '../../domain/missing-rule';
import { resolveStudentNodeStatus } from '../../domain/node-student-status';
import { NODE_BLOCK_REASON_LABEL, NODE_TYPE_LABEL } from '../labels';
import { MissingRuleComponent } from '../missing-rule/missing-rule.component';
import {
  isDone,
  lockedRuleOf,
  lockNotesOf,
  pendingIdsOf,
  visibleNodeNamesOf,
} from './locked-node-notes';
import { ExamCloudComponent } from '../exam-cloud/exam-cloud.component';

type StatusTone = 'success' | 'neutral' | 'gold' | 'danger';

/** Where a row sits in the list: to do now, blocked, or already done (read or passed). */
type RowGroup = 'open' | 'locked' | 'done';

/** Icon that tells the kind of node at a glance (the type is also written in the row). */
const TYPE_ICON: Record<NodeType, GenericIconName> = {
  theory: 'book',
  'theoretical-challenge': 'quiz',
  'practical-challenge': 'swords',
  boss: 'trophy',
  milestone: 'star',
};

/**
 * A node of the unit that sits under the fog of its stretch, with the node to complete first when
 * it is known: the page works it out from the world, the list only writes it.
 */
export interface FoggedNode {
  blockerId?: string;
  blockerName?: string;
  /** Unit of the blocker, only when it lives in another unit than the list's. */
  blockerUnit?: string;
}

/**
 * Where a row takes the character and how it reads. The whole card is a link to its node or, when
 * blocked, to the visible prerequisite that explains how to continue.
 */
interface RowAction {
  targetId: string;
  label: string;
  ariaLabel: string;
  button: boolean;
}

/** Availability window written next to the status; color is never its only cue. */
export type NodeAvailabilityNotice = AvailabilityNotice;

/** The lock comes from the date window, not from a prerequisite. */
function isDateLocked(node: UnitNodeEntry): boolean {
  return node.blockReason === 'date_restricted' || node.blockReason === 'exam_date_restricted';
}

/** One row of the list, already resolved for the template. */
export interface NodeRow {
  id: string;
  group: RowGroup;
  locked: boolean;
  title: string;
  meta: string;
  /** Additional safe metadata shown only in the detail, including locked nodes. */
  detailMeta?: string;
  /** Why the node is locked, in words; empty when it is not. */
  reason: string;
  typeIcon: GenericIconName;
  /** True for an exam node (backend `NodeType.EXAM`), which carries the storm mark. */
  isExam?: boolean;
  statusLabel: string;
  statusTone: StatusTone;
  statusIcon: GenericIconName;
  selected: boolean;
  /** The one the student should do next. */
  next: boolean;
  /** What a locked node still waits for, written line by line; empty when it cannot be told. */
  notes: string[];
  /** Written note for a node under the fog; empty when it is not. */
  fog: string;
  /** Opening or closing date, with an explicit urgency label when the deadline is close. */
  availability?: NodeAvailabilityNotice;
  /** True when the lock is the date window itself, which `availability` already explains. */
  dateLocked?: boolean;
  /** The rule marked with what the student did, when the backend says what is left (T-59.3). */
  missingRule?: { explained: ExplainedGroup; missing: MissingRule };
  action?: RowAction;
  /** Shows where a locked node is on the map; the compact arrow of a locked row uses it. */
  locate?: RowAction;
  /** A content node the student can open for reading from the detail; `reread` once it was read. */
  readable?: { reread: boolean };
}

/** A titled block of rows. */
interface RowGroupView {
  key: RowGroup;
  title: string;
  rows: NodeRow[];
}

export { isDone };

/**
 * Every node of a unit with its status and, when locked, why (HU-05 T-05.4, HU-14 T-14.2): the
 * student's entry point to each node of the unit's world. Each card links to that node (its chest,
 * its tower or, on the moon, the character that has it), and a locked card links to its visible
 * prerequisite when available. A locked node never reveals its title (HU-05 CA2) but always says why
 * it is locked and, when it can, which node to complete first (that one is visible, so it may be
 * named). Status and reason are always written, never only a color or an icon.
 *
 * Rows are grouped by what the student does with them: do now (the next step first), blocked and
 * done (folded). Pointing at a row lights its node on the map.
 */
@Component({
  selector: 'app-unit-node-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericIcon,
    GenericIconButton,
    GenericTooltip,
    MissingRuleComponent,
    ExamCloudComponent,
    TPipe,
  ],
  styleUrl: './unit-node-list.component.css',
  templateUrl: './unit-node-list.component.html',
})
export class UnitNodeListComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly visits = inject(VisitService);
  readonly nodes = input.required<readonly UnitNodeEntry[]>();
  readonly courseCohortId = input.required<string>();
  readonly sectionId = input.required<string>();
  readonly countedAttempts = input<ReadonlyMap<string, NodeCountedAttempt>>(new Map());
  /** Node whose chest the character is at, if any. */
  readonly selectedNodeId = input<string | null>();
  /**
   * Names of visible prerequisite nodes, units and subsections of the selected roadmap, by id.
   * The titles of this unit's own visible nodes win over the supplied names.
   */
  readonly nodeNames = input<ReadonlyMap<string, string>>(new Map());
  /** Name of the unit, so the list is announced as "Nodos de <name>"; optional. */
  readonly unitName = input<string | null>();
  /**
   * What the unit still waits for in words (HU-58, T-58.4): the units to complete and the XP
   * missing. A node locked by a previous unit shows it instead of the generic reason.
   */
  readonly unitLockReason = input<string | null>(null);
  /** The node the student should do next, if any: it goes first and is highlighted. */
  readonly nextNodeId = input<string | null>(null);
  /** Nodes whose stretch is still under the fog, by id, with what to complete first when known. */
  readonly fogged = input<ReadonlyMap<string, FoggedNode>>(new Map());
  /**
   * Prerequisites of each node of the unit, by id. Used to say which nodes are missing when the
   * backend does not tell (an older one sends no `missing`).
   */
  readonly prerequisiteIds = input<ReadonlyMap<string, readonly string[]>>(new Map());
  /**
   * Fires on every tap of a node, also when its `?node=` is already in the URL: tapping the same
   * node again does not change the URL, so the page would not notice it otherwise.
   */
  readonly picked = output<string>();
  /** Compact map index keeps status and actions visible; explanatory text belongs to the detail. */
  readonly compact = input(false);
  /** Free lives of the student: a recovery node is offered only without them. */
  readonly freeLives = input<number | null>(null);
  readonly detailsRequested = output<NodeRow>();
  /** The node the pointer or the focus is on, or null when it leaves: the map lights it. */
  readonly highlighted = output<string | null>();

  /** Whether the folded block of done nodes is open; it starts closed. */
  protected readonly doneOpen = signal(false);

  /** Accessible name of the list: the unit's own name when it is known. */
  protected readonly listLabel = computed(() => {
    const name = this.unitName()?.trim();
    this.i18n.lang();
    return name
      ? this.i18n.t('unitNodeList.listNamed', { name })
      : this.i18n.t('unitNodeList.list');
  });

  /** The unit's world; each row adds `?node=<id>` so the character goes to that node. */
  protected readonly worldLink = computed(() => [
    '/roadmap/play',
    this.courseCohortId(),
    this.sectionId(),
  ]);

  /** Visible prerequisite names; a locked node never reveals its title (HU-05 CA2). */
  protected readonly visibleNames = computed(() => {
    return visibleNodeNamesOf(this.nodes(), this.nodeNames(), this.fogged());
  });

  protected readonly rows = computed((): NodeRow[] => {
    this.i18n.lang();
    const entries = this.nodes();
    const byId = new Map(entries.map(node => [node.id, node] as const));
    const lockedPerType = new Map<string, number>();
    return entries.map((node): NodeRow => {
      const isFogged = node.status !== 'locked' && !isDone(node) && this.fogged().has(node.id);
      if (isFogged) {
        const position = (lockedPerType.get(node.type) ?? 0) + 1;
        lockedPerType.set(node.type, position);
        return this.openRow(node, byId, position);
      }
      // Waiting for lives is the normal state of a recovery node, not a blocked learning task.
      // Keep it visible in the open group with its recovery-specific waiting label.
      if (node.livesPolicy === 'RECOVERY' && node.blockReason === 'lives_available') {
        return this.openRow(node, byId);
      }
      if (node.status === 'locked') {
        const position = (lockedPerType.get(node.type) ?? 0) + 1;
        lockedPerType.set(node.type, position);
        return this.lockedRow(node, position, byId);
      }
      return this.openRow(node, byId);
    });
  });

  /** Rows by block: what to do now (the next step first), what is blocked, what is done. */
  protected readonly groups = computed((): RowGroupView[] => {
    this.i18n.lang();
    const rows = this.rows();
    const open = rows.filter(row => row.group === 'open');
    const blocks: RowGroupView[] = [
      {
        key: 'open',
        title: this.i18n.t('unitNodeList.groupOpen'),
        // Stable sort: the next step goes first and the rest keep the order of the unit
        rows: [...open].sort((a, b) => Number(b.next) - Number(a.next)),
      },
      {
        key: 'locked',
        title: this.i18n.t('unitNodeList.groupLocked'),
        rows: rows.filter(row => row.group === 'locked'),
      },
      {
        key: 'done',
        title: this.i18n.t('unitNodeList.groupDone'),
        rows: rows.filter(row => row.group === 'done'),
      },
    ];
    return blocks.filter(block => block.rows.length > 0);
  });

  /** A locked node: no title (HU-05 CA2), why it is locked and, if it can, what to do first. */
  private lockedRow(
    node: UnitNodeEntry,
    position: number,
    byId: ReadonlyMap<string, UnitNodeEntry>,
  ): NodeRow {
    const isRecovery = node.livesPolicy === 'RECOVERY';
    const names = this.visibleNames();
    const pendingIds = pendingIdsOf(node, byId, this.prerequisiteIds());
    const pendingNames = pendingIds.flatMap(id => {
      const name = names.get(id);
      return name ? [`«${name}»`] : [];
    });
    const notes = lockNotesOf(
      this.i18n,
      node,
      pendingNames,
      pendingIds.length - pendingNames.length,
    );
    const missingRule = lockedRuleOf(node);
    // The reason is the generic "a previous node is missing": the notes say it better
    const reason =
      node.blockReason === 'prerequisite_pending' && (notes.length > 0 || missingRule)
        ? ''
        : this.lockReasonOf(node);
    // The first one the student can do right now, in this unit: the card links there.
    const target = pendingIds.find(id => {
      const entry = byId.get(id);
      return !!entry && entry.status !== 'locked' && !!names.get(id);
    });
    const targetName = target ? names.get(target) : undefined;
    const title = isRecovery
      ? (node.title ?? this.i18n.t('roadmapLabels.livesPolicy.RECOVERY'))
      : this.i18n.t('unitNodeList.lockedTitle', {
          type: this.i18n.t(NODE_TYPE_LABEL[node.type]),
          position,
        });
    return {
      id: node.id,
      group: 'locked',
      locked: true,
      title,
      meta: '',
      detailMeta: this.i18n.t('unitNodeList.meta', {
        type: this.i18n.t(
          isRecovery ? 'roadmapLabels.livesPolicy.RECOVERY' : NODE_TYPE_LABEL[node.type],
        ),
        requirement: this.i18n.t(
          node.isMandatory ? 'unitNodeList.mandatory' : 'unitNodeList.optional',
        ),
      }),
      reason,
      typeIcon: isRecovery ? 'heart' : TYPE_ICON[node.type],
      isExam: node.type === 'boss',
      statusLabel: this.i18n.t('unitNodeList.locked'),
      statusTone: 'gold',
      statusIcon: isRecovery ? 'heart' : 'lock',
      selected: false,
      next: false,
      notes,
      fog: '',
      availability: this.availabilityOf(node),
      dateLocked: isDateLocked(node),
      missingRule,
      action: target && targetName ? this.goToAction(target, targetName) : undefined,
      locate: this.locateAction(node.id, title),
    };
  }

  /** A node the student can see: its title, kind, status and card destination. */
  private openRow(
    node: UnitNodeEntry,
    byId: ReadonlyMap<string, UnitNodeEntry>,
    lockedPosition?: number,
  ): NodeRow {
    const isRecovery = node.livesPolicy === 'RECOVERY';
    // A recovery node is a repeatable utility: it never joins the done group, because it rotates
    // its challenge and is offered again every time the student runs out of lives.
    const done = !isRecovery && isDone(node);
    const status = this.statusOf(node);
    const freeLives = this.freeLives();
    // Null means the lives are still unknown: the row must not claim the recovery is available
    // (or unavailable) until progress confirms it.
    const recoveryKnown = freeLives !== null;
    const recoveryAvailable = freeLives !== null && freeLives <= 0;
    const fogged = done ? undefined : this.fogged().get(node.id);
    const blockerTarget =
      fogged?.blockerId && fogged.blockerName
        ? this.goToAction(fogged.blockerId, fogged.blockerName, fogged.blockerUnit)
        : undefined;
    const label = this.i18n.t(
      node.type === 'theory' ? 'unitNodeList.goContent' : 'unitNodeList.goChallenge',
    );
    const title =
      fogged && lockedPosition
        ? this.i18n.t('unitNodeList.lockedTitle', {
            type: this.i18n.t(NODE_TYPE_LABEL[node.type]),
            position: lockedPosition,
          })
        : (node.title ?? (isRecovery ? this.i18n.t('roadmapLabels.livesPolicy.RECOVERY') : ''));
    return {
      id: node.id,
      group: isRecovery ? 'open' : done ? 'done' : fogged ? 'locked' : 'open',
      locked: false,
      title,
      meta: this.i18n.t('unitNodeList.meta', {
        type: this.i18n.t(
          isRecovery ? 'roadmapLabels.livesPolicy.RECOVERY' : NODE_TYPE_LABEL[node.type],
        ),
        requirement: this.i18n.t(
          node.isMandatory ? 'unitNodeList.mandatory' : 'unitNodeList.optional',
        ),
      }),
      reason: '',
      typeIcon: isRecovery ? 'heart' : TYPE_ICON[node.type],
      isExam: node.type === 'boss',
      statusLabel: isRecovery
        ? recoveryKnown
          ? this.i18n.t(recoveryAvailable ? 'hexWorld.recoverLife' : 'unitNodeList.recoveryWaiting')
          : this.i18n.t('roadmapLabels.livesPolicy.RECOVERY')
        : fogged
          ? this.i18n.t('unitNodeList.locked')
          : status.label,
      statusTone: isRecovery || fogged ? 'gold' : status.tone,
      statusIcon: isRecovery ? 'heart' : fogged ? 'lock' : status.icon,
      selected: node.id === this.selectedNodeId(),
      next: !isRecovery && !done && !fogged && node.id === this.nextNodeId(),
      notes: [],
      fog: fogged
        ? fogged.blockerName
          ? fogged.blockerUnit
            ? this.i18n.t('unitNodeList.fogByInUnit', {
                name: fogged.blockerName,
                unit: fogged.blockerUnit,
              })
            : this.i18n.t('unitNodeList.fogBy', { name: fogged.blockerName })
          : this.i18n.t('unitNodeList.fogPlain')
        : '',
      availability: this.availabilityOf(node),
      action: blockerTarget ?? {
        targetId: node.id,
        label,
        ariaLabel: this.i18n.t('unitNodeList.goAria', { label, title }),
        button: false,
      },
      locate: fogged ? this.locateAction(node.id, title) : undefined,
      readable: node.type === 'theory' && !fogged ? { reread: done } : undefined,
    };
  }

  /** The arrow of a locked node: it shows where the node itself is, without opening it. */
  private locateAction(targetId: string, title: string): RowAction {
    const label = this.i18n.t('nodeMenu.go');
    return {
      targetId,
      label,
      ariaLabel: this.i18n.t('unitNodeList.goAria', { label, title }),
      button: false,
    };
  }

  private goToAction(targetId: string, name: string, unit?: string): RowAction {
    const label = unit
      ? this.i18n.t('unitNodeList.goToInUnit', { name, unit })
      : this.i18n.t('unitNodeList.goTo', { name });
    return {
      targetId,
      label,
      ariaLabel: this.i18n.t('unitNodeList.goAria', { label, title: name }),
      button: true,
    };
  }

  /** Legacy display strings cannot be zoned; ISO instants follow the system settings. */
  private formatUnlockDate(availableAt: string): { date: string; time: string } {
    if (/^\d{4}-\d{2}-\d{2}(?:T|$)/.test(availableAt) && !Number.isNaN(Date.parse(availableAt))) {
      return {
        date: this.regional.date(availableAt),
        time: availableAt.includes('T') ? this.regional.time(availableAt) : '',
      };
    }
    const [date, ...time] = availableAt.split(' ');
    return { date, time: time.join(' ') };
  }

  /** Why the node is locked, written: the generic reason, or the date or unit it waits for. */
  private lockReasonOf(node: UnitNodeEntry): string {
    const unitLockReason = this.unitLockReason();
    if (node.blockReason === 'unit_prerequisite_pending' && unitLockReason) return unitLockReason;
    if (isDateLocked(node)) {
      // With the window dates the availability notice already says when it opens or that it
      // closed: a reason would repeat it, or contradict it when `availableAt` is in the past.
      const state = availabilityWindowStateOf(node);
      if (state === 'scheduled' || state === 'expired') return '';
      if (node.blockReason === 'date_restricted' && node.availableAt) {
        const { date } = this.formatUnlockDate(node.availableAt);
        return this.i18n.t(NODE_BLOCK_REASON_LABEL[node.blockReason], { date });
      }
      if (node.blockReason === 'exam_date_restricted' && node.availableAt) {
        const { date, time } = this.formatUnlockDate(node.availableAt);
        return this.i18n.t(NODE_BLOCK_REASON_LABEL[node.blockReason], { date, time });
      }
      // No unlock instant: never print "Se habilita el" with nothing after it.
      return this.i18n.t('unitNodeList.availability.dateLocked');
    }
    return this.i18n.t(NODE_BLOCK_REASON_LABEL[node.blockReason ?? 'unknown']);
  }

  /** Written status of a visible node: unified student badge or available. */
  private statusOf(node: UnitNodeEntry): {
    label: string;
    tone: StatusTone;
    icon: GenericIconName;
  } {
    const isVisited = this.visits.isChallengeOpened(this.courseCohortId(), node.id);
    const counted = this.countedAttempts().get(node.id);
    const badge = resolveStudentNodeStatus({
      nodeType: node.type,
      isRead: isDone(node),
      progressStatus: node.status,
      countedAttempt: counted,
      livesPolicy: node.livesPolicy,
      isVisited,
    });
    if (badge) {
      return {
        label: this.i18n.t(badge.labelKey, badge.labelParams),
        tone: badge.tone,
        icon: badge.icon,
      };
    }
    return { label: this.i18n.t('unitNodeList.available'), tone: 'neutral', icon: 'arrow-right' };
  }

  /** Date window of a node, with stronger language only as its closing instant approaches. */
  private availabilityOf(node: UnitNodeEntry): NodeAvailabilityNotice | undefined {
    return availabilityNoticeOf(node, {
      translate: (key, params) => this.i18n.t(key, params),
      dateTime: value => this.regional.dateTime(value),
      date: value => this.regional.date(value),
    });
  }
}
