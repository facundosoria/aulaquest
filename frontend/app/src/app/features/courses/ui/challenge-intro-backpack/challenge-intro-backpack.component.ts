import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { CdkDrag, CdkDropList, CdkDropListGroup } from '@angular/cdk/drag-drop';
import type { CdkDragDrop } from '@angular/cdk/drag-drop';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericIcon,
  GenericItemIcon,
  GenericSpinner,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';
import { nextPhraseIndex } from '../../../challenges/practical-challenges/data-access/launch-forge';
import type { CourseAccountingRef } from '../../../accounting/data-access/course-accounting.service';
import { sectionOfRow } from '../../../accounting/data-access/accounting.models';
import type { AccountingItem } from '../../../accounting/data-access/accounting.models';
import { formatItemTtl } from '../../../accounting/data-access/item-ttl';
import { tileScope } from '../../../accounting/data-access/item-art';
import {
  buildLayout,
  layoutSelection,
  canEquipIn,
  placeUnit,
  removeUnit,
  unitIds,
} from '../../../accounting/data-access/equip-layout';
import type {
  BagLayout,
  BagRow,
  BagSlot,
  ItemFit,
} from '../../../accounting/data-access/equip-layout';
import { itemSelection } from '../../../accounting/data-access/item-use';
import type { OwnedUnit } from '../../../accounting/data-access/item-use';
import type {
  EquipmentSaveRequest,
  EquipmentSaveResult,
} from '../../data-access/challenge-intro-equipment';
import { ChallengeIntroBackpackStageComponent } from '../challenge-intro-backpack-stage/challenge-intro-backpack-stage.component';

const SHOWN_ROWS: readonly BagRow[] = ['PRACTICAL', 'ALL_CHALLENGES'];
const PRACTICAL_PHRASE_COUNT = 8;
const GENERAL_PHRASE_COUNT = 6;
const PHRASE_ROTATION_MS = 6_000;

const KIND_HINT_KEYS: Readonly<Record<string, string>> = {
  SHIELD: 'accounting.inventory.kindDescriptions.SHIELD',
  BOOST_XP: 'accounting.inventory.kindDescriptions.BOOST_XP',
  BOOST_COINS: 'accounting.inventory.kindDescriptions.BOOST_COINS',
};

interface SavedItem {
  row: BagRow;
  unitId: string;
  item: AccountingItem;
}

type DragData = ItemFit & { from: 'saved' | 'slot'; unitId: string };

@Component({
  selector: 'app-challenge-intro-backpack',
  imports: [
    RouterLink,
    TPipe,
    GenericBadge,
    GenericButtonStyle,
    GenericIcon,
    GenericItemIcon,
    GenericSpinner,
    GenericTooltip,
    ErrorStateComponent,
    HelpHintComponent,
    ChallengeIntroBackpackStageComponent,
    CdkDrag,
    CdkDropList,
    CdkDropListGroup,
  ],
  templateUrl: './challenge-intro-backpack.component.html',
  styleUrl: './challenge-intro-backpack.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeIntroBackpackComponent {
  protected readonly savedHelp: HelpTopic = {
    id: 'introSavedForLater',
    titleKey: 'courses.challengeIntro.backpack.help.title',
    stepKeys: [
      'courses.challengeIntro.backpack.help.step1',
      'courses.challengeIntro.backpack.help.step2',
      'courses.challengeIntro.backpack.help.step3',
    ],
  };

  readonly courseId = input.required<string>();
  /** Address of the page the backpack lives in; the full inventory returns the student there. */
  readonly returnTo = input.required<string>();
  /** Answer of the page to the last `equipmentSave` request. */
  readonly saveResult = input<EquipmentSaveResult | null>(null);
  readonly accounting = input.required<CourseAccountingRef>();
  readonly active = input(false);
  readonly content = input<'PRACTICAL' | 'THEORETICAL'>('PRACTICAL');
  readonly exam = input(false);
  readonly itemsAllowed = input<boolean | null>(null);
  readonly allowedEffects = input<readonly string[] | null>(null);
  protected readonly phase = signal<'closed' | 'opening' | 'revealed'>('closed');
  protected readonly stageMounted = signal(false);
  private exitTimer: ReturnType<typeof setTimeout> | undefined;
  private readonly manageOpening = effect(onCleanup => {
    if (!this.active()) {
      this.clearTimer(this.exitTimer);
      this.exitTimer = undefined;
      this.stageMounted.set(false);
      this.phase.set('closed');
      return;
    }

    if (
      typeof window === 'undefined' ||
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ||
      !untracked(() => this.accounting().value())
    ) {
      this.stageMounted.set(false);
      this.phase.set('revealed');
      return;
    }

    this.stageMounted.set(true);
    this.phase.set('opening');
    const timer = setTimeout(() => this.reveal(), 3_000);
    onCleanup(() => clearTimeout(timer));
  });
  private readonly backButton = viewChild<ElementRef<HTMLButtonElement>>('backButton');
  private previousActive = false;
  private readonly focusBackOnOpen = effect(() => {
    const isActive = this.active();
    const revealed = this.phase() === 'revealed';
    const backButton = this.backButton()?.nativeElement;
    if (isActive && revealed && !this.previousActive) backButton?.focus({ preventScroll: true });
    this.previousActive = isActive && revealed && !!backButton;
  });
  readonly back = output<void>();
  readonly pendingCountChange = output<number>();
  readonly equippedCountChange = output<number>();
  /** Asks the page to store the new equipment; it answers through `saveResult`. */
  readonly equipmentSave = output<EquipmentSaveRequest>();
  private readonly publishEquippedCount = effect(() =>
    this.equippedCountChange.emit(
      Object.values(this.layout()).reduce(
        (count, cells) => count + cells.filter(id => id !== null).length,
        0,
      ),
    ),
  );
  private readonly publishPendingCount = effect(() =>
    this.pendingCountChange.emit(this.pendingCount()),
  );

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly saving = signal(false);
  protected readonly dragging = signal(false);
  protected readonly saveError = signal<string | null>(null);
  protected readonly saved = signal<readonly SavedItem[]>([]);
  protected readonly justEquipped = signal<ReadonlySet<string>>(new Set());
  protected readonly phraseIndex = signal(0);
  protected readonly phraseSet = computed(() =>
    this.content() === 'PRACTICAL' ? 'practical' : 'general',
  );
  protected readonly phraseRenderKey = computed(() => [this.phraseIndex()]);
  private readonly rotatePhrases = effect(onCleanup => {
    const accounting = this.accounting();
    if (
      !this.active() ||
      accounting.isLoading() ||
      accounting.error() ||
      accounting.noCourse() ||
      !accounting.value()
    ) {
      return;
    }

    const count = this.content() === 'PRACTICAL' ? PRACTICAL_PHRASE_COUNT : GENERAL_PHRASE_COUNT;
    untracked(() => this.phraseIndex.set(Math.floor(Math.random() * count)));
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return;
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;

    const timer = setInterval(
      () => this.phraseIndex.update(index => nextPhraseIndex(index, count)),
      PHRASE_ROTATION_MS,
    );
    onCleanup(() => clearInterval(timer));
  });
  private saveRequestId = 0;
  private pendingSave:
    | { id: number; equippedUnit?: string; onAccepted?: () => void; onRejected?: () => void }
    | undefined;
  private readonly settleSave = effect(() => {
    const result = this.saveResult();
    if (result) untracked(() => this.settle(result));
  });
  private equipTimer: ReturnType<typeof setTimeout> | undefined;

  protected readonly inventoryPath = computed(() =>
    scopeOrganizationPath(organizationPathPrefix(this.returnTo()), '/accounting/inventory'),
  );

  private readonly layout = linkedSignal({
    source: () => this.accounting().value()?.equippedItems ?? [],
    computation: equipped => buildLayout(equipped),
  });

  private readonly byUnit = computed(() => {
    const course = this.accounting().value();
    const map = new Map<string, AccountingItem>();
    for (const item of [...(course?.equippedItems ?? []), ...(course?.unlockedItems ?? [])]) {
      for (const id of unitIds(item)) map.set(id, item);
    }
    return map;
  });

  private readonly blockedUnits = computed(() => {
    const itemOf = this.byUnit();
    const layout = this.layout();
    const units: OwnedUnit[] = [];
    for (const [row, cells] of Object.entries(layout) as [BagRow, readonly (string | null)[]][]) {
      for (const id of cells) {
        if (!id) continue;
        const item = itemOf.get(id);
        if (!item) continue;
        units.push({
          itemInstanceId: id,
          status: 'EQUIPPED',
          itemEffect: item.effect,
          equippedRow: row,
          createdDatetime: item.instanceCreated?.[id],
          remainingUses: item.remainingUses,
        });
      }
    }
    const { blocked } = itemSelection(units, this.content(), this.exam(), {
      itemsAllowed: this.itemsAllowed(),
      allowedEffects: this.allowedEffects(),
    });
    return new Set(blocked.map(unit => unit.itemInstanceId));
  });

  protected readonly rows = computed(() => {
    this.i18n.lang();
    const layout = this.layout();
    const byUnit = this.byUnit();
    const blocked = this.blockedUnits();
    return SHOWN_ROWS.map(row => {
      const section = sectionOfRow(row);
      return {
        row,
        section,
        freeLabel: this.i18n.t('accounting.inventory.emptySlot', {
          scope: this.i18n.t(section.labelKey),
        }),
        cells: layout[row].map(id => {
          const item = id === null ? null : (byUnit.get(id) ?? null);
          const unitId = id;
          return {
            id: unitId,
            item,
            blocked: !!id && blocked.has(id),
            glow: item ? tileScope(item.scope) : null,
            tip: item
              ? `${this.tip(item)}${unitId && blocked.has(unitId) ? `\n${this.i18n.t('courses.challengeIntro.backpack.blockedTip')}` : ''}`
              : '',
          };
        }),
      };
    });
  });

  protected readonly hasEquippedItems = computed(() =>
    this.rows().some(row => row.cells.some(cell => cell.item !== null)),
  );

  protected readonly pendingCount = computed(() => {
    const course = this.accounting().value();
    if (!course) return 0;
    const placed = new Set(
      Object.values(this.layout()).flatMap(cells =>
        cells.filter((id): id is string => id !== null),
      ),
    );
    const units = new Set<string>();
    for (const item of course.unlockedItems) {
      if (item.scope === 'THEORETICAL_ONLY') continue;
      for (const id of unitIds(item)) if (!placed.has(id)) units.add(id);
    }
    return units.size;
  });

  protected readonly reservedItems = computed(() => {
    const items = this.accounting().value()?.reservedItems ?? [];
    return {
      count: items.reduce((total, item) => total + unitIds(item).length, 0),
      names: items.map(item => item.name).join(', '),
    };
  });

  protected reveal(): void {
    if (!this.active() || this.phase() !== 'opening') return;
    this.phase.set('revealed');
    this.exitTimer = setTimeout(() => this.finishStageExit(), 420);
  }

  protected onStageAnimationEnd(event: AnimationEvent): void {
    if (event.animationName === 'backpack-stage-exit') this.finishStageExit();
  }

  private finishStageExit(): void {
    this.clearTimer(this.exitTimer);
    this.exitTimer = undefined;
    this.stageMounted.set(false);
  }

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.clearTimer(this.equipTimer);
      this.clearTimer(this.exitTimer);
    });
  }

  protected tip(item: AccountingItem): string {
    const hintKey = item.kind ? KIND_HINT_KEYS[item.kind] : undefined;
    const hint = hintKey ? this.i18n.t(hintKey) : (item.description ?? '');
    const ttl = formatItemTtl(item, this.i18n, this.regionalFormat);
    const details = [hint, ttl].filter(Boolean).join(' · ');
    return details ? `${item.name}: ${details}` : item.name;
  }

  protected remove(row: BagRow, index: number, id: string | null): void {
    if (this.saving() || !id) return;
    const item = this.byUnit().get(id);
    if (!item) return;
    const savedItem: SavedItem = { row, unitId: id, item };
    this.saved.update(current =>
      current.some(entry => entry.unitId === id) ? current : [...current, savedItem],
    );
    this.save(removeUnit(this.layout(), id), undefined, undefined, () => {
      this.saved.update(current => current.filter(entry => entry.unitId !== id));
    });
  }

  protected readonly canEnterSlot = (
    drag: CdkDrag<DragData>,
    drop: CdkDropList<BagSlot>,
  ): boolean => {
    const data = drag.data;
    const { row, index } = drop.data;
    const current = this.layout()[row][index];
    return (
      !this.saving() &&
      canEquipIn(data, row) &&
      (current === null || (data.from === 'slot' && current === data.unitId))
    );
  };

  protected readonly canEnterSaved = (drag: CdkDrag<DragData>): boolean =>
    !this.saving() && drag.data.from === 'slot';

  protected dropOnSlot(event: CdkDragDrop<BagSlot, unknown, DragData>): void {
    if (this.saving()) return;
    const { unitId } = event.item.data;
    const next = placeUnit(this.layout(), unitId, event.item.data, event.container.data);
    if (next) {
      this.save(
        next,
        unitId,
        event.item.data.from === 'saved'
          ? () => this.saved.update(items => items.filter(item => item.unitId !== unitId))
          : undefined,
      );
    }
  }

  protected dropOnSaved(event: CdkDragDrop<unknown, unknown, DragData>): void {
    if (this.saving() || event.item.data.from !== 'slot') return;
    const id = event.item.data.unitId;
    const item = this.byUnit().get(id);
    if (!item) return;
    const row = SHOWN_ROWS.find(candidate => this.layout()[candidate].includes(id));
    if (!row) return;
    this.saved.update(current =>
      current.some(entry => entry.unitId === id)
        ? current
        : [...current, { row, unitId: id, item }],
    );
    this.save(removeUnit(this.layout(), id), undefined, undefined, () =>
      this.saved.update(current => current.filter(entry => entry.unitId !== id)),
    );
  }

  protected reapply(entry: SavedItem): void {
    if (this.saving()) return;
    const rowCells = this.layout()[entry.row];
    const index = rowCells.indexOf(null);
    if (index < 0) {
      this.saveError.set('courses.challengeIntro.backpack.noFreeSlot');
      return;
    }
    const next = placeUnit(this.layout(), entry.unitId, entry.item, {
      row: entry.row,
      index,
    } satisfies BagSlot);
    if (!next) {
      this.saveError.set('courses.challengeIntro.backpack.noFreeSlot');
      return;
    }
    this.save(next, entry.unitId, () =>
      this.saved.update(current => current.filter(item => item.unitId !== entry.unitId)),
    );
  }

  protected readonly savedItems = computed(() => {
    const equipped = new Set(
      Object.values(this.layout()).flatMap(cells =>
        cells.filter((id): id is string => id !== null),
      ),
    );
    return this.saved().filter(entry => !equipped.has(entry.unitId));
  });

  private save(
    next: BagLayout,
    equippedUnit?: string,
    onAccepted?: () => void,
    onRejected?: () => void,
  ): void {
    const courseId = this.courseId();
    this.saving.set(true);
    this.saveError.set(null);
    this.layout.set(next);
    if (equippedUnit) this.playEquip(equippedUnit);
    const id = ++this.saveRequestId;
    this.pendingSave = { id, equippedUnit, onAccepted, onRejected };
    this.equipmentSave.emit({ id, courseId, items: layoutSelection(next) });
  }

  private settle(result: EquipmentSaveResult): void {
    const pending = this.pendingSave;
    if (!pending) return;
    if (pending.id !== result.id) return;
    this.pendingSave = undefined;
    this.saving.set(false);
    if (this.courseId() !== result.courseId) return;
    this.saveError.set(result.errorKey);
    if (result.accepted) {
      pending.onAccepted?.();
      return;
    }
    this.layout.set(buildLayout(this.accounting().value()?.equippedItems ?? []));
    if (pending.equippedUnit) this.clearEquip(pending.equippedUnit);
    pending.onRejected?.();
  }

  private playEquip(unitId: string): void {
    this.justEquipped.update(units => new Set([...units, unitId]));
    this.clearTimer(this.equipTimer);
    this.equipTimer = setTimeout(() => this.justEquipped.set(new Set()), 500);
  }

  private clearEquip(unitId: string): void {
    this.justEquipped.update(units => {
      const remaining = new Set(units);
      remaining.delete(unitId);
      return remaining;
    });
  }

  private clearTimer(timer: ReturnType<typeof setTimeout> | undefined): void {
    if (timer !== undefined) clearTimeout(timer);
  }
}
