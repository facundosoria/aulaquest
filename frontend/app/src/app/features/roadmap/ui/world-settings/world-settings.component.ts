import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  ViewEncapsulation,
  viewChild,
} from '@angular/core';
import {
  GenericButton,
  GenericIcon,
  GenericModal,
  GenericSegmented,
  GenericSwitch,
  type GenericSegmentedOption,
} from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AuthService } from '../../../../core/auth/auth.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { WorldAudioPreferences } from '../../../../core/services/world-audio-preferences.service';
import type { View } from '../../engine/camera-controller';
import type { StudentLevel } from '../../data-access/roadmap/roadmap.models';
import { MenuEquipmentComponent } from './menu-equipment.component';
import { MenuWellbeingComponent } from './menu-wellbeing.component';
import { MenuProfileComponent } from './menu-profile.component';

/** A compact game menu; each panel scrolls inside the same stable dialog. */
@Component({
  selector: 'app-world-settings',
  imports: [
    NgTemplateOutlet,
    GenericButton,
    GenericIcon,
    GenericModal,
    GenericSegmented,
    GenericSwitch,
    OverlayFocusDirective,
    TPipe,
    MenuWellbeingComponent,
    MenuProfileComponent,
    MenuEquipmentComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  encapsulation: ViewEncapsulation.None,
  styleUrl: './world-settings.component.css',
  template: `
    <generic-modal
      class="world-settings-modal rm-dark"
      [open]="open()"
      (openChange)="open.set($event)"
      [title]="'worldMenu.title' | t"
      [closeLabel]="'common.actions.close' | t"
      size="md"
    >
      <div class="world-settings-layout">
        <nav class="world-settings-nav" [attr.aria-label]="'worldMenu.sections' | t">
          @for (section of sections(); track section.id) {
            <generic-button
              size="sm"
              [variant]="active() === section.id ? 'primary' : 'quiet'"
              [block]="true"
              [ariaExpanded]="active() === section.id"
              ariaControls="world-settings-content"
              (click)="selectSection(section.id)"
            >
              <generic-icon [name]="section.icon" [size]="18" />
              {{ section.label | t }}
            </generic-button>
          }
        </nav>
        <section
          id="world-settings-content"
          class="world-settings-content"
          [attr.aria-label]="heading() | t"
        >
          @if (active() === 'options') {
            <div class="world-options">
              <section class="world-options-group" aria-labelledby="world-options-sound">
                <h3 id="world-options-sound">{{ 'worldSettings.sound' | t }}</h3>

                <div class="world-volume-row">
                  <div class="world-volume-heading">
                    <label for="world-music-volume">{{ 'worldSettings.music' | t }}</label>
                    <output for="world-music-volume">{{ audio.music() }} %</output>
                  </div>
                  <!-- ui-kit#286: replace the native range with GenericSlider when available. -->
                  <input
                    id="world-music-volume"
                    class="world-volume-slider"
                    type="range"
                    min="0"
                    max="100"
                    step="1"
                    [value]="audio.music()"
                    [style.--volume]="audio.music() + '%'"
                    [attr.aria-valuetext]="audio.music() + ' %'"
                    (input)="changeVolume('music', $event)"
                  />
                </div>
                <div class="world-volume-row">
                  <div class="world-volume-heading">
                    <label for="world-effects-volume">{{ 'worldSettings.soundEffects' | t }}</label>
                    <output for="world-effects-volume">{{ audio.effects() }} %</output>
                  </div>
                  <!-- ui-kit#286: replace the native range with GenericSlider when available. -->
                  <input
                    id="world-effects-volume"
                    class="world-volume-slider"
                    type="range"
                    min="0"
                    max="100"
                    step="1"
                    [value]="audio.effects()"
                    [style.--volume]="audio.effects() + '%'"
                    [attr.aria-valuetext]="audio.effects() + ' %'"
                    (input)="changeVolume('effects', $event)"
                  />
                </div>
              </section>
              <section class="world-options-group" aria-labelledby="world-options-camera">
                <h3 id="world-options-camera">{{ 'worldSettings.camera' | t }}</h3>
                @if (overview()) {
                  <p class="world-settings-hint">{{ 'worldSettings.overviewCameraHint' | t }}</p>
                }
                <generic-segmented
                  size="sm"
                  [label]="'worldSettings.camera' | t"
                  [options]="cameraOptions()"
                  [value]="camera()"
                  (valueChange)="selectCamera($event)"
                />
              </section>
              <section class="world-options-group">
                @if (overview()) {
                  <p class="world-settings-hint">{{ 'worldSettings.overviewEffectsHint' | t }}</p>
                }
                <generic-switch
                  [label]="'worldSettings.visualEffects' | t"
                  [checked]="effects()"
                  (checkedChange)="effectsChange.emit($event)"
                />
              </section>
            </div>
          }
          @if (visited().has('wellbeing')) {
            <div class="world-menu-wellbeing-panel" [hidden]="active() !== 'wellbeing'">
              <app-menu-wellbeing [courseId]="courseId()" [active]="active() === 'wellbeing'" />
            </div>
          }
          @if (visited().has('profile')) {
            <div class="world-menu-profile-panel" [hidden]="active() !== 'profile'">
              <app-menu-profile
                [externalActions]="true"
                [courseId]="courseId()"
                [xpTotal]="xpTotal()"
                [level]="level() ?? null"
                [active]="active() === 'profile'"
                (avatarChanged)="avatarChanged.emit()"
              />
            </div>
          }
          @if (visited().has('inventory')) {
            <div [hidden]="active() !== 'inventory'">
              <app-menu-equipment [courseId]="courseId()" />
            </div>
          }
        </section>
      </div>
      <div footer class="world-settings-footer">
        @if (active() === 'profile') {
          <div class="world-settings-profile-feedback">
            <ng-container [ngTemplateOutlet]="profile()?.status() ?? null" />
          </div>
          <generic-button
            size="sm"
            [disabled]="!profile()?.dirty()"
            data-world-sound="save"
            (click)="profile()?.save()"
          >
            {{ 'worldMenu.saveAvatar' | t }}
          </generic-button>
        }
        <generic-button size="sm" variant="secondary" (click)="open.set(false)">
          {{ 'common.actions.close' | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
})
export class WorldSettingsComponent {
  protected readonly profile = viewChild(MenuProfileComponent);
  readonly open = model(false);
  readonly overview = input(false);
  /** Restricts the menu navigation to the Options section when opened outside a course (e.g. Harbor). */
  readonly optionsOnly = input(false);
  readonly courseId = input('');
  readonly xpTotal = input<number | null>(null);
  readonly level = input<StudentLevel | null | undefined>(null);
  readonly roadmapId = input('');
  readonly camera = input<View>('free');
  readonly effects = input(true);
  readonly cameraChange = output<View>();
  readonly effectsChange = output<boolean>();
  readonly avatarChanged = output<void>();
  protected readonly audio = inject(WorldAudioPreferences);
  private readonly i18n = inject(I18nPort);
  protected readonly active = signal('options');
  // Instantiate remote sections on first visit, then retain their local edits until the menu closes.
  protected readonly visited = signal(new Set<string>());
  private readonly auth = inject(AuthService);
  private readonly permissions = inject(PermissionsService);
  // Wellbeing follows the full page student guard; equipment uses the student-bound inventory rule.
  protected readonly sections = computed(() =>
    (
      [
        { id: 'options', label: 'worldSettings.title', icon: 'sliders' },
        { id: 'wellbeing', label: 'worldMenu.wellbeing', icon: 'heart' },
        { id: 'profile', label: 'worldMenu.profile', icon: 'user' },
        { id: 'inventory', label: 'worldMenu.equipment', icon: 'bag' },
      ] as const
    ).filter(section =>
      // Professors, gestors and admins only get the options; the profile is the student's.
      this.optionsOnly() || this.auth.roles() !== 'student'
        ? section.id === 'options'
        : section.id === 'inventory'
          ? this.permissions.can('viewOwnInventory')
          : true,
    ),
  );
  protected readonly heading = computed(
    () =>
      this.sections().find(section => section.id === this.active())?.label ?? 'worldSettings.title',
  );
  protected readonly cameraOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'first', label: this.i18n.t('hexWorld.camFirstFull') },
      { value: 'third', label: this.i18n.t('hexWorld.camThirdFull') },
      { value: 'free', label: this.i18n.t('hexWorld.camFreeFull') },
    ];
  });

  constructor() {
    effect(() => {
      const allowed = new Set<string>(this.sections().map(section => section.id));
      if (!allowed.has(this.active())) this.active.set('options');
      // Destroy any retained student panel if its session/capability stops allowing it.
      this.visited.update(previous =>
        [...previous].every(id => allowed.has(id))
          ? previous
          : new Set([...previous].filter(id => allowed.has(id))),
      );
    });
  }

  protected selectSection(id: string): void {
    if (!this.sections().some(section => section.id === id)) return;
    this.active.set(id);
    this.visited.update(previous => new Set([...previous, id]));
  }

  protected changeVolume(channel: 'music' | 'effects', event: Event): void {
    const value = (event.target as HTMLInputElement).valueAsNumber;
    if (channel === 'music') this.audio.setMusic(value);
    else this.audio.setEffects(value);
  }

  protected selectCamera(value: string | undefined): void {
    if (value === 'first' || value === 'third' || value === 'free') this.cameraChange.emit(value);
  }
}
