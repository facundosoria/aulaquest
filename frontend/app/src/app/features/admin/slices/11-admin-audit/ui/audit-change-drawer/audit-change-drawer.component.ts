import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericCard,
  GenericDataItem,
  GenericDataList,
  GenericDrawer,
  GenericIcon,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { AuditEntry } from '../../data-access/admin-audit.models';
import { auditReasonLabel, rawReasonOf } from '../../data-access/audit-diff.labels';
import { hasChange, isCreation, isPlainObject } from '../../data-access/audit-diff.view';
import { auditActorDisplay, resourceKeyOf } from '../../data-access/audit-entry.view';
import {
  auditActorLabelKey,
  eventLabelKey,
  eventTone,
  isSnapshotAuditEvent,
} from '../../data-access/audit-event-types';
import { auditSummary, auditSummaryIcon } from '../../data-access/audit-summary';
import { ADMIN_AUDIT_HELP_TOPICS } from '../../help-topics';
import { AuditDiffComponent } from '../audit-diff/audit-diff.component';

/** i18n prefix of the drawer texts. */
const DIFF_KEYS = 'admin.backoffice.audit.diff';

/**
 * Side drawer with the detail of one audit entry: a sentence that says who did what, who acted and
 * why, and the full before/after comparison (S3-15). A drawer and not a modal (`overlays-and-disclosure` §1, case 2): the ADMIN keeps the
 * history in sight while reading one change. The trace id is an implementation detail and is not
 * shown. `OverlayFocusDirective` moves the focus in, traps it, closes on `Esc` and returns it to
 * the row's button.
 */
@Component({
  selector: 'app-audit-change-drawer',
  standalone: true,
  imports: [
    GenericBadge,
    GenericCard,
    GenericDataList,
    GenericDrawer,
    GenericIcon,
    GenericTitle,
    HelpHintComponent,
    OverlayFocusDirective,
    TPipe,
    AuditDiffComponent,
  ],
  template: `
    <generic-drawer
      [open]="entry() !== null"
      side="right"
      [size]="drawerSize()"
      [title]="heading()"
      [subtitle]="subtitle()"
      [closeLabel]="'admin.backoffice.audit.diff.close' | t"
      (closed)="closed.emit()"
    >
      @if (entry(); as current) {
        <div class="event-summary">
          <generic-card padding="sm" outlineColor="primary">
            <div class="summary-layout">
              <span class="summary-icon" aria-hidden="true">
                <generic-icon [name]="summaryIcon()" [size]="28" />
              </span>
              <div class="summary-content">
                @if (summary(); as sentence) {
                  <p class="summary">{{ sentence }}</p>
                }
                <generic-badge [tone]="tone()" size="sm">{{ event() }}</generic-badge>
              </div>
            </div>
          </generic-card>
        </div>
        <section class="event-context" aria-labelledby="parameter-audit-event-heading">
          <div class="section-heading">
            <generic-title id="parameter-audit-event-heading" [level]="3">
              {{ 'admin.backoffice.audit.detail.eventInformation' | t }}
            </generic-title>
          </div>
          <generic-card padding="sm">
            <generic-data-list class="context" [items]="context()" [columns]="3" />
          </generic-card>
          @if (showsHistoricActor()) {
            <p class="name-note">{{ 'admin.backoffice.audit.diff.historicActorNameNote' | t }}</p>
          }
        </section>
        @if (showsChange()) {
          <section class="comparison" aria-labelledby="parameter-audit-change-heading">
            <!-- The kit draws the drawer title, so the help sits beside this heading instead. -->
            <!-- TODO(ui-kit): GenericPopover leaves the focus on the "i" when it is the first overlay
               of the page; with the keyboard (Tab to the "i", Enter) the focus does go in. -->
            <div class="title-row">
              <generic-title id="parameter-audit-change-heading" [level]="3">
                {{ 'admin.backoffice.audit.detail.changes' | t }}
              </generic-title>
              <app-help-hint [topic]="help.beforeAfter" />
            </div>
            <app-audit-diff
              [oldValue]="current.oldValue"
              [newValue]="current.newValue"
              [subject]="heading()"
              [snapshotOnly]="snapshotOnly()"
            />
          </section>
        } @else {
          <p class="no-detail">{{ 'admin.backoffice.audit.diff.noDetail' | t }}</p>
        }
      }
    </generic-drawer>
  `,
  styleUrl: '../audit-detail.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditChangeDrawerComponent {
  private readonly i18n = inject(I18nPort);

  protected readonly help = ADMIN_AUDIT_HELP_TOPICS;

  /** Entry whose detail is shown; null keeps the drawer closed. */
  readonly entry = input<AuditEntry | null>(null);
  /** Readable name of what changed (the historic label when recorded, never a UUID). */
  readonly heading = input('');
  /** Who made the change, already named (a person or the platform); empty when not recorded. */
  readonly actor = input('');
  /** Area of the affected record, already translated. */
  readonly subtitle = input('');
  /** Moment of the event, formatted by the page with the regional settings. */
  readonly when = input('');

  /** Emitted when the ADMIN closes the drawer (button, `Esc` or backdrop). */
  readonly closed = output<void>();

  /**
   * Same criterion as the users drawer: the shape of the data. Creations and plain values stay
   * compact; an object compared with a previous state gets the room for its four columns.
   */
  readonly drawerSize = computed<'md' | 'lg'>(() => {
    const entry = this.entry();
    return entry &&
      !isCreation(entry) &&
      (isPlainObject(entry.oldValue) || isPlainObject(entry.newValue))
      ? 'lg'
      : 'md';
  });

  readonly event = computed(() => {
    this.i18n.lang();
    const type = this.entry()?.eventType ?? '';
    const key = eventLabelKey(type);
    return key ? this.i18n.t(key) : type;
  });

  readonly tone = computed(() => eventTone(this.entry()?.eventType ?? ''));

  readonly showsChange = computed(() => {
    const entry = this.entry();
    return entry !== null && hasChange(entry);
  });

  readonly snapshotOnly = computed(() => {
    const entry = this.entry();
    return entry !== null && isSnapshotAuditEvent(entry.eventType);
  });

  /** The stored actor name describes the person at the time, not their current profile. */
  readonly showsHistoricActor = computed(() => {
    const entry = this.entry();
    return (
      !!entry?.actorName?.trim() && auditActorLabelKey(entry.actorId, entry.actorKind) === null
    );
  });

  /** Platform/service labels and historic names take precedence; otherwise falls back to resolved actor. */
  readonly displayedActor = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    const fallback = this.actor().trim();
    if (!entry) return fallback;
    return auditActorDisplay(entry, {
      translate: key => this.i18n.t(key),
      unresolvedPerson: () => fallback,
      empty: fallback,
    });
  });

  /** Summary and icon share the same event vocabulary, independently of the diff shape. */
  readonly summaryIcon = computed(() => auditSummaryIcon(this.entry()?.eventType ?? ''));

  readonly summary = computed(() => {
    this.i18n.lang();
    const entry = this.entry();
    return entry ? auditSummary(this.i18n, entry, this.heading(), this.displayedActor()) : '';
  });

  /** Who acted and why, saying so when either was not recorded instead of hiding the line. */
  readonly context = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const actor = this.displayedActor();
    const entry = this.entry();
    const key = entry ? resourceKeyOf(entry) : '';
    return [
      {
        label: this.i18n.t(`${DIFF_KEYS}.who`),
        value: actor || this.i18n.t(`${DIFF_KEYS}.noActor`),
      },
      {
        label: this.i18n.t('admin.backoffice.audit.table.columns.event'),
        value: this.event(),
      },
      {
        label: this.i18n.t('admin.backoffice.audit.table.columns.occurredAt'),
        value: this.when(),
      },
      ...(key ? [{ label: this.i18n.t(`${DIFF_KEYS}.fields.paramKey`), value: key }] : []),
      {
        label: this.i18n.t(`${DIFF_KEYS}.reason`),
        value: this.reason() ?? this.i18n.t(`${DIFF_KEYS}.noReason`),
        wide: true,
      },
    ];
  });

  /**
   * Reason of the change, when the backend recorded one. The ones the backend writes itself come
   * translated; a reason an ADMIN typed is shown as typed.
   */
  readonly reason = computed(() => {
    this.i18n.lang();
    const raw = rawReasonOf(this.entry());
    return raw !== null ? auditReasonLabel(this.i18n, raw) : null;
  });
}
