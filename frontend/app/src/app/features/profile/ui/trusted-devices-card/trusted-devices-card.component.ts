import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericInput,
  GenericConfirmModal,
  GenericPopover,
  GenericSpinner,
  GenericStatusIcon,
  GenericText,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PROFILE_HELP_TOPICS } from '../../help-topics';
import { formatRelativeTime } from '../../../../core/format/relative-time';
import { TrustedDevice, TrustedDevicesList } from '../../data-access/trusted-devices.api';

/** What the confirmation modal is about: one device, or all of them. */
type Revocation = { kind: 'one'; device: TrustedDevice } | { kind: 'all' };

/** Longest name the backend accepts. */
export const MAX_DEVICE_NAME_LENGTH = 40;

/** The automatic label of a device, as the backend describes it. */
const automaticLabel = (device: TrustedDevice): string => `${device.device} · ${device.browser}`;

/** What a person calls the device: the name they gave it, or the automatic label. */
const displayName = (device: TrustedDevice): string => device.name ?? automaticLabel(device);

/** A device with the strings the template shows. */
interface DeviceRow {
  device: TrustedDevice;
  /** The name the person gave it, or the automatic label. */
  title: string;
  /** The automatic label, shown under a custom name. Null when it already is the title. */
  subtitle: string | null;
  createdExact: string;
  location: string;
  lastUsedRelative: string;
  lastUsedExact: string;
}

/** Presentational card of trusted devices. It does not call the backend. */
@Component({
  selector: 'app-trusted-devices-card',
  standalone: true,
  imports: [
    FormsModule,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericInput,
    GenericConfirmModal,
    GenericPopover,
    GenericSpinner,
    GenericStatusIcon,
    GenericText,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './trusted-devices-card.component.html',
  styleUrls: ['./trusted-devices-card.component.css', '../../../../shared/ui/security-row.css'],
})
export class TrustedDevicesCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Null until the first read answers. */
  readonly list = input<TrustedDevicesList | null>(null);
  /** A request that changes the list is running. */
  readonly busy = input(false);
  /** The first read failed: nothing to show yet, so the card offers to retry. */
  readonly loadFailed = input(false);
  /** A rename request is running. */
  readonly renameBusy = input(false);
  /** i18n key of the validation error the backend returned for the name, if any. */
  readonly renameError = input<string | null>(null);
  /** Id of the device whose name is being edited in its row, or null. */
  readonly editingId = model<string | null>(null);

  readonly retry = output<void>();
  readonly revokeOne = output<TrustedDevice>();
  readonly revokeAll = output<void>();
  readonly rename = output<{ device: TrustedDevice; name: string | null }>();

  protected readonly help = PROFILE_HELP_TOPICS;
  protected readonly pending = signal<Revocation | null>(null);
  protected readonly modalOpen = computed(() => this.pending() !== null);

  protected readonly rows = computed<DeviceRow[]>(() => {
    const locale = this.i18n.locale();
    const now = Date.now();
    return (this.list()?.items ?? []).map(device => {
      const lastUsed = new Date(device.lastUsedAt);
      return {
        device,
        title: displayName(device),
        subtitle: device.name ? automaticLabel(device) : null,
        createdExact: this.format.dateTime(device.createdAt),
        location: [device.city, device.country].filter(Boolean).join(', '),
        lastUsedRelative: formatRelativeTime(lastUsed, { locale, now }),
        lastUsedExact: this.format.dateTime(lastUsed),
      };
    });
  });

  protected readonly disabledByAdmin = computed(() => this.list()?.maxDevices === 0);
  /** Key, not text: the template translates it, so it follows a language change. */
  protected readonly modalTitleKey = computed(() =>
    this.pending()?.kind === 'all'
      ? 'profile.trustedDevices.confirmAllTitle'
      : 'profile.trustedDevices.confirmOneTitle',
  );
  protected readonly confirmLabelKey = computed(() =>
    this.pending()?.kind === 'all'
      ? 'profile.trustedDevices.confirmAll'
      : 'profile.trustedDevices.confirmOne',
  );
  protected readonly pendingName = computed(() => {
    const pending = this.pending();
    return pending?.kind === 'one' ? displayName(pending.device) : '';
  });

  protected readonly draft = signal('');
  /** The name is longer than the backend accepts (the input also stops it while typing). */
  private readonly tooLong = computed(() => this.draft().trim().length > MAX_DEVICE_NAME_LENGTH);
  /** Key of the message shown next to the field, or null. */
  protected readonly fieldErrorKey = computed(() =>
    this.tooLong() ? 'profile.trustedDevices.nameTooLong' : this.renameError(),
  );
  protected readonly maxNameLength = MAX_DEVICE_NAME_LENGTH;

  private previousEditing: string | null = null;

  constructor() {
    // Focus goes to the field when a row opens its editor, and back to that row's button when
    // it closes (saved or cancelled), so keyboard users never lose their place.
    effect(() => {
      const id = this.editingId();
      const previous = this.previousEditing;
      this.previousEditing = id;
      if (id && id !== previous) this.focus(`[data-edit="${id}"] input`);
      else if (!id && previous) this.focus(`[data-rename="${previous}"] button`);
    });
  }

  private focus(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }

  protected startRename(device: TrustedDevice): void {
    if (this.busy() || this.renameBusy()) return;
    this.draft.set(device.name ?? '');
    this.editingId.set(device.id);
  }

  protected cancelRename(): void {
    if (!this.renameBusy()) this.editingId.set(null);
  }

  protected saveRename(device: TrustedDevice): void {
    if (this.renameBusy() || this.tooLong()) return;
    const name = this.draft().trim();
    this.rename.emit({ device, name: name === '' ? null : name });
  }

  protected askOne(device: TrustedDevice): void {
    if (!this.busy()) this.pending.set({ kind: 'one', device });
  }

  protected askAll(): void {
    if (!this.busy() && (this.list()?.items.length ?? 0) > 0) this.pending.set({ kind: 'all' });
  }

  protected cancel(): void {
    this.pending.set(null);
  }

  protected confirm(): void {
    const pending = this.pending();
    if (!pending) return;
    this.pending.set(null);
    if (pending.kind === 'one') this.revokeOne.emit(pending.device);
    else this.revokeAll.emit();
  }
}
