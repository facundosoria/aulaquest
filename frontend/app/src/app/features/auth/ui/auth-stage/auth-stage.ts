import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import { OrganizationBrandComponent } from '../../../../core/layout/organization-brand/organization-brand.component';
import { MascotVisibilityService } from '../../../../core/mascot/mascot-visibility.service';
import { OrganizationBrandAccentDirective } from '../../../../core/organization/organization-brand-accent';
import { OrganizationContextService } from '../../../../core/organization/organization-context.service';
import { organizationBrandName } from '../../../../core/organization/organization.models';
import { MascotMood } from '../../../../core/mascot/mascot.models';
import { PlatformMascotComponent } from '../../../../core/ui/mascot/platform-mascot.component';
import { AuthPrefs } from '../auth-prefs/auth-prefs';
import { AuthStageController } from './auth-stage.controller';

/**
 * Shared stage of the login steps (`/login`, `/verify-code`): theme and appearance
 * switches, the mascot and the card the active step renders into. It stays mounted
 * between steps, so the card can spin from one step to the next with the mascot on it.
 */
@Component({
  selector: 'app-auth-stage',
  standalone: true,
  imports: [RouterOutlet, AuthPrefs, PlatformMascotComponent, OrganizationBrandComponent],
  hostDirectives: [OrganizationBrandAccentDirective],
  providers: [AuthStageController],
  host: { '(mousedown)': 'onMouseDown($event)', '(click)': 'onClick($event)' },
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './auth-stage.html',
  styleUrl: './auth-stage.css',
})
export class AuthStage {
  protected readonly controller = inject(AuthStageController);

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly organizationContext = inject(OrganizationContextService);
  /** Mascot of the organization on sign-in; `NONE` on the platform sign-in. */
  protected readonly mascotKind = inject(MascotVisibilityService).signInMascot;
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  /** A step asks for the roomier card (two columns of fields) with `data: { authWide: true }`. */
  protected readonly wide = computed(() => {
    this.url();
    let step = this.route.firstChild;
    while (step?.firstChild) step = step.firstChild;
    return step?.snapshot.data['authWide'] === true;
  });
  /** Organization identity appears only on the organization sign-in step. */
  protected readonly organizationBrand = computed(() => {
    const path = this.url().split(/[?#]/, 1)[0] ?? '';
    if (!/^\/o\/[^/]+\/login$/.test(path)) return null;
    const organization = this.organizationContext.organization();
    if (!organization) return null;
    return {
      name: organizationBrandName(organization),
      logoUrl: organization.logoUrl,
      homePath: this.url(),
    };
  });

  private readonly mascot = viewChild(PlatformMascotComponent);
  private readonly card = viewChild.required<ElementRef<HTMLElement>>('card');

  /** True while a revealed password (or its show/hide button) has the focus. */
  private readonly coveringEyes = signal(false);
  private readonly injector = inject(Injector);

  protected readonly mood = computed<MascotMood>(() => {
    const reaction = this.controller.reaction();
    if (reaction !== 'none') return reaction;
    return this.coveringEyes() ? 'shy' : 'idle';
  });

  constructor() {
    // The spin blurs the focused field; once it ends, focus the first field of the new step.
    let wasSpinning = false;
    effect(() => {
      const spinning = this.controller.spinning();
      if (wasSpinning && !spinning) untracked(() => this.focusFirstField());
      wasSpinning = spinning;
    });
  }

  protected onFocusIn(event: FocusEvent): void {
    const field = event.target;
    this.syncCover(field);
    if (!(field instanceof HTMLInputElement)) return;
    this.mascot()?.lookAtField(field);
  }

  protected onFocusOut(event: FocusEvent): void {
    this.syncCover(event.relatedTarget);
  }

  protected onInput(event: Event): void {
    const field = event.target;
    if (field instanceof HTMLInputElement) {
      this.mascot()?.lookAtField(field);
    }
  }

  /** The show/hide button must not take the focus away from the field on mouse down. */
  protected onMouseDown(event: MouseEvent): void {
    if (event.target instanceof Element && revealToggle(event.target)) event.preventDefault();
  }

  /** The toggle flips the field's type on the next render; read the result then. */
  protected onClick(event: MouseEvent): void {
    if (!(event.target instanceof Element) || !revealToggle(event.target)) return;
    afterNextRender(() => this.syncCover(document.activeElement), { injector: this.injector });
  }

  /** The mascot covers its eyes only while a revealed password holds the focus. */
  private syncCover(focused: EventTarget | null): void {
    this.coveringEyes.set(focused instanceof Element && isRevealedPasswordFocus(focused));
  }

  private focusFirstField(): void {
    this.card()
      .nativeElement.querySelector<HTMLElement>('input:not([readonly]):not([disabled])')
      ?.focus({ preventScroll: true });
  }
}

/** The show/hide button of a revealable `generic-input`, or null. */
function revealToggle(element: Element): HTMLButtonElement | null {
  const button = element.closest<HTMLButtonElement>('button[aria-pressed]');
  return button?.closest('generic-input') ? button : null;
}

/** A password field, whether its value is hidden or revealed. */
function isPasswordField(input: HTMLInputElement): boolean {
  return (
    input.type === 'password' ||
    !!input.closest('generic-input')?.querySelector('button[aria-pressed]')
  );
}

/** True for the input or the toggle button of a revealable field whose value is showing. */
function isRevealedPasswordFocus(element: Element): boolean {
  const toggle = revealToggle(element);
  if (toggle) return toggle.getAttribute('aria-pressed') === 'true';
  if (!(element instanceof HTMLInputElement) || !isPasswordField(element)) return false;
  return element.type === 'text';
}
