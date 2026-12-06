import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  inject,
  input,
  OnDestroy,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';

import { A11yModule } from '@angular/cdk/a11y';

import { GenericBadge, GenericButton, GenericIcon } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';

import { AudioService } from '../../engine/audio.service';
import { AvatarModularService, type AvatarBuild } from '../../engine/avatar-modular.service';
import { DungeonShop3dService } from '../../engine/dungeon-shop-3d.service';
import type { Avatar } from '../../domain/world-gen/world-gen';
import { MarketAccessComponent } from '../market-access/market-access.component';

/**
 * Full-screen 3D interior of the world's bazaar (T-40.7). It only presents the
 * room: the catalog, the balances and the simulated purchase that T-40.4 removed
 * stay out, so the only destinations are the real Market screen (via the banner
 * or the vendor) and the world again (via the exit). Closing with Escape belongs
 * to the page, not to this component.
 */
@Component({
  selector: 'app-shop-interior',
  imports: [GenericBadge, GenericButton, GenericIcon, MarketAccessComponent, A11yModule, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      #shopBox
      class="shop rm-dark"
      role="dialog"
      aria-modal="true"
      [attr.aria-label]="'shop.title' | t"
      tabindex="-1"
      cdkTrapFocus
      [class.shop-reduced]="reducedMotion"
    >
      <canvas #shopCanvas class="shop-canvas"></canvas>

      <div class="shop-vignette"></div>

      <header class="shop-top">
        <div class="shop-keys">
          <span class="shop-keys-icon" aria-hidden="true">🎮</span>
          <span class="shop-keys-text">{{ 'shop.moveHint' | t }}</span>
          @if (nearCounter()) {
            <generic-badge class="pulse" tone="gold" size="sm">
              {{ 'shop.nearCounter' | t }}
            </generic-badge>
          }
        </div>

        <div class="shop-sign">
          <span class="shop-sign-icon" aria-hidden="true">⚔️</span>
          <h1 class="shop-sign-title title-font">{{ 'shop.title' | t }}</h1>
          <span class="shop-sign-icon" aria-hidden="true">⚔️</span>
        </div>

        <div class="shop-side">
          <generic-button variant="secondary" size="sm" (click)="startExit()">
            <generic-icon name="close" [size]="16" />
            {{ 'shop.exit' | t }}
            <kbd class="shop-kbd">{{ 'common.keyboard.escape' | t }}</kbd>
          </generic-button>
        </div>
      </header>

      <app-market-access mode="open-market" class="shop-access" (openMarket)="openMarket.emit()" />

      <div role="status" class="tpi-sr-only" aria-live="polite">
        @if (transitioning()) {
          {{ 'shop.' + transitionPhase() | t }}. {{ 'shop.waitNote' | t }}
        }
      </div>

      @if (transitioning()) {
        <div class="veil" [class.veil-on]="transitionOpaque()" aria-hidden="true">
          <div class="veil-body">
            <span class="veil-icon" aria-hidden="true">🗝️</span>
            <h2 class="veil-title title-font">{{ 'shop.' + transitionPhase() | t }}</h2>
            <p class="veil-note">{{ 'shop.waitNote' | t }}</p>
          </div>
        </div>
      }
    </div>
  `,
  styleUrl: './shop-interior.component.css',
})
export class ShopInteriorComponent implements AfterViewInit, OnDestroy {
  private readonly shop3d = inject(DungeonShop3dService);
  private readonly audio = inject(AudioService);
  private readonly avatarModular = inject(AvatarModularService);

  private readonly canvasRef = viewChild.required<ElementRef<HTMLCanvasElement>>('shopCanvas');
  private readonly shopBoxRef = viewChild.required<ElementRef<HTMLElement>>('shopBox');

  protected readonly reducedMotion = prefersReducedMotion();

  readonly closed = output<void>();
  readonly openMarket = output<void>();

  /** Biome of the world it was opened from: `japan` swaps the room for its apartment. */
  readonly biome = input<string>();

  readonly nearCounter = signal(false);

  readonly transitioning = signal(true);
  readonly transitionOpaque = signal(true);
  readonly transitionPhase = signal<'entering' | 'leaving'>('entering');

  private readonly document = inject(DOCUMENT);
  /** Element that had the focus before the bazaar opened; it gets it back on close. */
  private returnFocusTo: HTMLElement | null = null;

  ngAfterViewInit(): void {
    const active = this.document.activeElement;
    this.returnFocusTo =
      active instanceof HTMLElement && active !== this.document.body ? active : null;
    this.shopBoxRef().nativeElement.focus();
    void this.initScene();
  }

  private async initScene(): Promise<void> {
    const canvas = this.canvasRef().nativeElement;

    let avatarSpec: Avatar | AvatarBuild = 'Knight';
    const config = this.avatarModular.read();
    if (config) {
      try {
        avatarSpec = await this.avatarModular.buildAvatar(config);
      } catch {
        avatarSpec = 'Knight';
      }
    }

    await this.shop3d.init(
      canvas,
      {
        onVendorClick: () => this.proceedToMarket(),
        onNearCounter: (isNear: boolean) => this.nearCounter.set(isNear),
      },
      avatarSpec,
      this.biome(),
    );

    this.audio.playUnlock();

    setTimeout(() => {
      this.transitionOpaque.set(false);
      setTimeout(() => this.transitioning.set(false), 700);
    }, 400);
  }

  private proceedToMarket(): void {
    this.shop3d.triggerVendorReaction();
    this.audio.playClick();
    this.openMarket.emit();
  }

  startExit(): void {
    this.transitionPhase.set('leaving');
    this.transitioning.set(true);
    setTimeout(() => {
      this.transitionOpaque.set(true);
      setTimeout(() => {
        this.shop3d.destroy();
        this.closed.emit();
      }, 650);
    }, 20);
  }

  @HostListener('window:resize')
  onResize(): void {
    const canvas = this.canvasRef().nativeElement;
    this.shop3d.resize(canvas.clientWidth, canvas.clientHeight);
  }

  ngOnDestroy(): void {
    this.shop3d.destroy();
    // The kit has no full-screen overlay to do it (GenericModal/GenericDrawer stop at xl), so the
    // focus is returned here, as the app's focus directive does for the kit overlays.
    if (this.returnFocusTo?.isConnected) this.returnFocusTo.focus();
  }
}

function prefersReducedMotion(): boolean {
  if (typeof window === 'undefined') return false;
  try {
    return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
  } catch {
    return false;
  }
}
