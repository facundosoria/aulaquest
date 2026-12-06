import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import {
  DEFAULT_ROBOT_SKIN_ID,
  RobotSkinId,
  RobotSkinPalette,
  ROBOT_SKIN_PALETTES,
  SkinGradientStop,
  bodyGradientStops,
  mixHex,
} from '../../data-access/robot-skin';

/** Counter so each drawn robot has its own gradient ids (several are on screen at once). */
let nextInstance = 0;

/** Width/height ratio of the cropped drawing (viewBox 152 x 200). */
const ASPECT = 152 / 200;

/**
 * The IDE robot recoloured with the palette of a skin. A small, crisp SVG, not an image.
 *
 * The drawing is the agent robot at rest (no magnifier, helmet, beam or states), copied from
 * `agent/workbench-overlay/robot-art.mjs` in the Desktop repo (tpi-practical-challenge-desktop);
 * only the shell changes. The amber antenna and the visor are the same in every skin. Metallic
 * skins (silver, gold) add a gradient with a shine band and a light sweep that only runs on
 * hover or focus of the card, and only for people who accept motion.
 *
 * Decorative (`aria-hidden`): the skin name is in the card text.
 */
@Component({
  selector: 'app-robot-skin-icon',
  template: `
    <svg
      class="robot"
      [class.is-metallic]="metallic()"
      viewBox="34 24 152 200"
      [attr.width]="width()"
      [attr.height]="size()"
      aria-hidden="true"
      focusable="false"
      data-testid="robot-skin-svg"
      [attr.data-skin]="skin()"
    >
      <defs>
        <linearGradient [attr.id]="id('body')" x1="0" y1="0" x2="0" y2="1">
          @for (stop of bodyStops(); track stop.offset) {
            <stop [attr.offset]="stop.offset" [attr.stop-color]="stop.color" />
          }
        </linearGradient>
        <linearGradient [attr.id]="id('dark')" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" [attr.stop-color]="darkTop()" />
          <stop offset="1" [attr.stop-color]="darkBottom()" />
        </linearGradient>
        <linearGradient [attr.id]="id('chest')" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" [attr.stop-color]="palette().panel" />
          <stop offset="1" [attr.stop-color]="palette().light" />
        </linearGradient>
        <linearGradient [attr.id]="id('side')" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stop-color="#FFFFFF" stop-opacity=".18" />
          <stop offset=".3" stop-color="#FFFFFF" stop-opacity="0" />
          <stop offset=".68" stop-color="#042C53" stop-opacity="0" />
          <stop offset="1" stop-color="#042C53" stop-opacity=".34" />
        </linearGradient>
        <linearGradient [attr.id]="id('gloss')" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" [attr.stop-color]="palette().highlight" stop-opacity=".55" />
          <stop offset="1" [attr.stop-color]="palette().highlight" stop-opacity="0" />
        </linearGradient>
        <linearGradient [attr.id]="id('visor')" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color="#0D4A82" />
          <stop offset=".5" stop-color="#042C53" />
          <stop offset="1" stop-color="#021A32" />
        </linearGradient>
        <radialGradient [attr.id]="id('glow')" cx=".5" cy=".6" r=".62">
          <stop offset="0" stop-color="#2A8AE0" stop-opacity=".5" />
          <stop offset="1" stop-color="#2A8AE0" stop-opacity="0" />
        </radialGradient>
        <radialGradient [attr.id]="id('eye')" cx=".38" cy=".32" r=".8">
          <stop offset="0" stop-color="#FFFFFF" />
          <stop offset="1" stop-color="#C9DEF4" />
        </radialGradient>
        <radialGradient [attr.id]="id('amber')" cx=".35" cy=".3" r=".85">
          <stop offset="0" stop-color="#FFE3AA" />
          <stop offset=".5" stop-color="#EF9F27" />
          <stop offset="1" stop-color="#BF7210" />
        </radialGradient>
        <radialGradient [attr.id]="id('halo')">
          <stop offset="0" stop-color="#FFD58A" stop-opacity=".85" />
          <stop offset=".45" stop-color="#EF9F27" stop-opacity=".3" />
          <stop offset="1" stop-color="#EF9F27" stop-opacity="0" />
        </radialGradient>
        <radialGradient [attr.id]="id('cheek')">
          <stop offset="0" stop-color="#FFD58A" stop-opacity=".95" />
          <stop offset=".5" stop-color="#EF9F27" stop-opacity=".5" />
          <stop offset="1" stop-color="#EF9F27" stop-opacity="0" />
        </radialGradient>
        <linearGradient [attr.id]="id('sweep')" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" [attr.stop-color]="palette().highlight" stop-opacity="0" />
          <stop offset=".5" [attr.stop-color]="palette().highlight" stop-opacity=".8" />
          <stop offset="1" [attr.stop-color]="palette().highlight" stop-opacity="0" />
        </linearGradient>
        <clipPath [attr.id]="id('shell')">
          <rect x="60" y="130" width="100" height="74" rx="30" />
          <rect x="60" y="66" width="100" height="70" rx="30" />
        </clipPath>
      </defs>

      <ellipse cx="110" cy="206" rx="30" ry="12" [attr.fill]="ref('dark')" />
      <rect x="40" y="150" width="16" height="34" rx="8" [attr.fill]="ref('dark')" />
      <circle cx="48" cy="186" r="9" [attr.fill]="ref('body')" />
      <circle cx="45" cy="183" r="3" fill="#FFFFFF" opacity=".35" />
      <rect x="164" y="150" width="16" height="34" rx="8" [attr.fill]="ref('dark')" />
      <circle cx="172" cy="186" r="9" [attr.fill]="ref('body')" />
      <circle cx="169" cy="183" r="3" fill="#FFFFFF" opacity=".35" />

      <rect x="60" y="130" width="100" height="74" rx="30" [attr.fill]="ref('body')" />
      <rect x="60" y="130" width="100" height="74" rx="30" [attr.fill]="ref('side')" />
      <rect x="82" y="150" width="56" height="42" rx="16" [attr.fill]="ref('chest')" opacity=".7" />
      <circle cx="110" cy="171" r="8" [attr.fill]="palette().dark" />
      <circle cx="110" cy="171" r="5.6" [attr.fill]="ref('body')" />
      <circle cx="108.4" cy="169.2" r="1.8" fill="#FFFFFF" opacity=".6" />

      <rect x="54" y="118" width="10" height="16" rx="5" [attr.fill]="ref('dark')" />
      <rect x="156" y="118" width="10" height="16" rx="5" [attr.fill]="ref('dark')" />
      <rect x="60" y="66" width="100" height="70" rx="30" [attr.fill]="ref('body')" />
      <rect x="60" y="66" width="100" height="70" rx="30" [attr.fill]="ref('side')" />
      <path
        d="M74 76 Q110 62 146 76 Q150 84 146 88 Q110 74 74 88 Q70 84 74 76 Z"
        [attr.fill]="ref('gloss')"
        opacity=".7"
      />

      <circle cx="110" cy="42" r="19" [attr.fill]="ref('halo')" />
      <line
        x1="110"
        y1="66"
        x2="110"
        y2="48"
        [attr.stroke]="palette().dark"
        stroke-width="4"
        stroke-linecap="round"
      />
      <circle cx="110" cy="42" r="7.5" [attr.fill]="ref('amber')" />
      <circle cx="107.6" cy="39.6" r="2.4" fill="#FFFFFF" opacity=".75" />

      <rect x="72" y="80" width="76" height="46" rx="20" [attr.fill]="ref('visor')" />
      <rect x="72" y="80" width="76" height="46" rx="20" [attr.fill]="ref('glow')" />
      <circle cx="80" cy="120" r="11" [attr.fill]="ref('cheek')" />
      <circle cx="140" cy="120" r="11" [attr.fill]="ref('cheek')" />
      <circle cx="80" cy="120" r="4.6" fill="#EF9F27" opacity=".9" />
      <circle cx="140" cy="120" r="4.6" fill="#EF9F27" opacity=".9" />
      <circle cx="93" cy="101" r="9.5" [attr.fill]="ref('eye')" />
      <circle cx="127" cy="101" r="9.5" [attr.fill]="ref('eye')" />
      <circle cx="95" cy="103" r="3.8" fill="#042C53" />
      <circle cx="129" cy="103" r="3.8" fill="#042C53" />
      <circle cx="96.2" cy="101.6" r="1.2" fill="#FFFFFF" />
      <circle cx="130.2" cy="101.6" r="1.2" fill="#FFFFFF" />
      <rect x="100" y="116" width="20" height="4" rx="2" [attr.fill]="palette().dark" />

      @if (metallic()) {
        <g [attr.clip-path]="ref('shell')">
          <g transform="skewX(-18)">
            <rect class="shine" x="-20" y="40" width="44" height="180" [attr.fill]="ref('sweep')" />
          </g>
        </g>
      }
    </svg>
  `,
  styleUrl: './robot-skin-icon.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RobotSkinIconComponent {
  private readonly uid = `rsk${nextInstance++}`;

  /** Skin to draw; an unknown value falls back to blue. */
  readonly skin = input<RobotSkinId>(DEFAULT_ROBOT_SKIN_ID);
  /** Height of the drawing in px; the width follows its ratio. */
  readonly size = input(40);

  protected readonly palette = computed<RobotSkinPalette>(
    () => ROBOT_SKIN_PALETTES[this.skin()] ?? ROBOT_SKIN_PALETTES[DEFAULT_ROBOT_SKIN_ID],
  );
  protected readonly metallic = computed(() => this.palette().finish === 'metallic');
  protected readonly width = computed(() => Math.round(this.size() * ASPECT));
  protected readonly bodyStops = computed<readonly SkinGradientStop[]>(() =>
    bodyGradientStops(this.palette()),
  );
  protected readonly darkTop = computed(() => mixHex(this.palette().dark, '#FFFFFF', 0.15));
  protected readonly darkBottom = computed(() => mixHex(this.palette().dark, '#000000', 0.25));

  /** Own id of a gradient of this robot. */
  protected id(name: string): string {
    return `${this.uid}-${name}`;
  }

  /** `url(#...)` reference to a gradient of this robot. */
  protected ref(name: string): string {
    return `url(#${this.id(name)})`;
  }
}
