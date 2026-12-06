import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { Role } from '../../../../core/models/auth.model';
import { LegalTextComponent } from '../../../../core/ui/legal-text/legal-text.component';
import { TermsService } from '../../data-access/terms.service';

/**
 * Shared terms-of-service widget: the full per-role text in a drawer and an optional acceptance
 * checkbox (DEC-T02/T16). With the checkbox (registration, where the person sees their first
 * version) the "Terms and Conditions" words of its sentence open the drawer, which ends in an
 * "Accept" button that ticks it. Without it (re-acceptance) the current version and what changed
 * (DEC-T09) are plain text, and its version opens the drawer; the page can project its own buttons into the drawer footer with the
 * `drawerActions` attribute.
 *
 * Replaces the checkbox+expandable-text block duplicated in the registration forms; also
 * used, without its checkbox, as the read-only display inside the mandatory gate (F3).
 * The profile reads the current version from `app-terms-history` instead.
 */
@Component({
  selector: 'app-terms-acceptance',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDrawer,
    GenericSpinner,
    LegalTextComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './terms-acceptance.component.html',
  styleUrl: './terms-acceptance.component.css',
})
export class TermsAcceptanceComponent {
  private readonly i18n = inject(I18nPort);
  private readonly termsService = inject(TermsService);

  /** Which role's section to show (own role on re-acceptance, chosen tab on registration). */
  readonly role = input.required<Role>();
  /** Hidden for the read-only display inside the mandatory gate (F3), which has its own actions. */
  readonly showCheckbox = input(true);
  /** Prefixes the change summary with "Summary of changes:" (re-acceptance of a newer version). */
  readonly summaryLabel = input(false);
  readonly checked = model(false);
  readonly error = input('');
  /** Emits the loaded version's `versionCode`, or null while it is unknown/unavailable. */
  readonly versionResolved = output<string | null>();
  /**
   * Focus left the checkbox - lets the host form mark its control as touched, so the
   * "required" error shows on blur instead of only after submit. Scoped to the checkbox
   * rather than the whole widget: tabbing to the terms link isn't a visit.
   */
  readonly checkboxBlur = output<void>();

  protected readonly drawerOpen = signal(false);
  private readonly drawerElement = viewChild<unknown, ElementRef<HTMLElement>>('drawerRef', {
    read: ElementRef,
  });
  protected readonly termsResource = this.termsService.currentTermsResource();

  protected readonly sectionText = computed(
    () => this.termsResource.value()?.sections[this.role()],
  );

  /** "Current version vX": the title of the re-acceptance box and the subtitle of the drawer. */
  protected readonly drawerSubtitle = computed(() => {
    this.i18n.lang();
    const versionCode = this.termsResource.value()?.versionCode;
    return versionCode
      ? this.i18n.t('termsAcceptance.drawerVersion', { version: versionCode })
      : '';
  });

  /** Whether `target` is inside the open drawer (its panel or its backdrop). */
  inDrawer(target: EventTarget | null): boolean {
    const drawer = this.drawerElement()?.nativeElement;
    return !!drawer && target instanceof Node && drawer.contains(target);
  }

  /** Opens the drawer; also called by a page whose whole card is a click target. */
  open(): void {
    this.drawerOpen.set(true);
  }

  /** Closes the drawer; a page calls it when one of the buttons it projected is pressed. */
  close(): void {
    this.drawerOpen.set(false);
  }

  protected openTerms(): void {
    this.open();
  }

  protected closeTerms(): void {
    this.close();
  }

  /** "Accept" at the end of the text: closes the drawer and ticks the checkbox. */
  protected acceptTerms(): void {
    this.checked.set(true);
    this.drawerOpen.set(false);
  }

  constructor() {
    // Once a version has resolved, a later isLoading() (the shared resource refetches on
    // every i18n.lang() change) is skipped instead of re-emitting null through the gap.
    // Emitting that transient `null` would overwrite a host's already-resolved versionCode -
    // e.g. the registration forms cache it to submit with, and a mid-session language switch
    // would otherwise block submit on "couldn't load the terms" despite the checkbox already
    // being checked against a version that loaded fine moments earlier. Before the first
    // resolution there is nothing to preserve, so that initial loading state still emits null.
    let hasResolved = false;
    effect(() => {
      if (this.termsResource.isLoading() && hasResolved) return;
      const versionCode = this.termsResource.value()?.versionCode ?? null;
      if (versionCode) hasResolved = true;
      this.versionResolved.emit(versionCode);
    });
  }
}
