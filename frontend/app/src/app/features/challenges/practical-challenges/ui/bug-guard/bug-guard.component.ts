import { DOCUMENT } from '@angular/common';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { LaunchSoundsService } from '../../data-access/launch-sounds.service';
import { TPipe } from '../../../../../core/i18n';
interface Bug {
  x: number;
  y: number;
  target: number;
  speed: number;
}
@Component({
  selector: 'app-bug-guard',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TPipe, GenericButtonStyle],
  template: `
    <section class="game" [class.fill]="fill()" [style.aspect-ratio]="fill() ? null : ratio()">
      <header>
        <span>
          <i></i>
          {{ 'attemptLaunch.wizard.bugGuard.brand' | t }}
        </span>
        <span>
          {{ score() }}
          <small>{{ 'attemptLaunch.wizard.bugGuard.bugs' | t }}</small>
          · {{ best() }}
          <small>{{ 'attemptLaunch.wizard.bugGuard.best' | t }}</small>
        </span>
      </header>
      <canvas
        #canvas
        tabindex="0"
        [attr.aria-label]="'attemptLaunch.wizard.bugGuard.canvasLabel' | t"
        (keydown)="key($event, true)"
        (keyup)="key($event, false)"
        (focus)="activate()"
        (blur)="onCanvasBlur($event, pauseButton)"
        (pointerdown)="pointerDown()"
      ></canvas>
      @if (paused()) {
        <div class="overlay">
          <b>
            {{
              (started
                ? 'attemptLaunch.wizard.bugGuard.paused'
                : 'attemptLaunch.wizard.bugGuard.title'
              ) | t
            }}
          </b>
          <span>{{ 'attemptLaunch.wizard.bugGuard.controls' | t }}</span>
          <button genericButton (click)="play()">
            {{
              (started
                ? 'attemptLaunch.wizard.bugGuard.continue'
                : 'attemptLaunch.wizard.bugGuard.play'
              ) | t
            }}
            ↗
          </button>
        </div>
      }
      @if (lost()) {
        <div class="overlay">
          <b>{{ 'attemptLaunch.wizard.bugGuard.lost' | t }}</b>
          <span>{{ 'attemptLaunch.wizard.bugGuard.restarting' | t }}</span>
        </div>
      }
      <footer>
        <span class="loading">◌ {{ 'attemptLaunch.wizard.bugGuard.loading' | t }}</span>
        <div>
          <button
            #pauseButton
            genericButton
            (mousedown)="$event.preventDefault()"
            (click)="toggle()"
            [attr.aria-label]="
              (paused()
                ? 'attemptLaunch.wizard.bugGuard.continue'
                : 'attemptLaunch.wizard.bugGuard.pause'
              ) | t
            "
          >
            {{ paused() ? '▶' : 'Ⅱ' }}
          </button>
          <button
            genericButton
            (click)="restart()"
            [attr.aria-label]="'attemptLaunch.wizard.bugGuard.restart' | t"
          >
            ↻
          </button>
        </div>
      </footer>
    </section>
  `,
  styles: [
    `
      :host {
        display: block;
        width: 100%;
      }
      .game {
        position: relative;
        overflow: hidden;
        border: 1px solid var(--tpi-border);
        border-radius: 4px;
        background: var(--tpi-bg);
        color: var(--tpi-text);
        min-width: 0;
        font-family: var(--font-mono);
        font-size: var(--fs-micro);
      }
      .game.fill {
        width: min(100%, 100cqh);
        aspect-ratio: 1;
        margin-inline: auto;
      }
      header,
      footer {
        position: absolute;
        left: 0;
        right: 0;
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 12px 15px;
        z-index: 1;
        pointer-events: none;
      }
      header {
        top: 0;
      }
      footer {
        bottom: 0;
      }
      header i {
        display: inline-block;
        width: 6px;
        height: 6px;
        border-radius: 50%;
        background: var(--tpi-primary);
        margin-right: 7px;
      }
      small,
      .loading {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-micro);
      }
      canvas {
        display: block;
        width: 100%;
        height: 100%;
        outline: none;
      }
      canvas:focus-visible {
        box-shadow: inset 0 0 0 2px var(--tpi-primary);
      }
      .overlay {
        position: absolute;
        inset: 40px 0;
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
        gap: 10px;
        background: var(--tpi-surface);
        text-align: center;
        padding: 12px;
      }
      .overlay b {
        font-size: var(--fs-title-3);
      }
      .overlay span {
        font-size: var(--fs-micro);
        color: var(--tpi-text-secondary);
      }
      button {
        cursor: pointer;
        border: 1px solid var(--tpi-border);
        background: var(--tpi-surface);
        color: var(--tpi-text);
        border-radius: 7px;
        padding: 7px 12px;
        font: inherit;
        pointer-events: auto;
      }
      button:hover {
        background: var(--tpi-surface-subtle);
      }
      button:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }
      footer div {
        display: flex;
        gap: 6px;
      }
      .overlay button {
        background: var(--tpi-primary);
        color: var(--tpi-surface);
        border: 0;
        padding: 11px 16px;
      }
    `,
  ],
})
export class BugGuardComponent implements AfterViewInit, OnDestroy {
  readonly ratio = input<'1 / 1' | '4 / 3' | '16 / 9' | '21 / 9'>('4 / 3');
  readonly fill = input(false);
  readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  readonly score = signal(0);
  readonly best = signal(0);
  readonly paused = signal(true);
  readonly lost = signal(false);
  started = false;
  private keys = new Set<string>();
  private frame = 0;
  private scheduled = false;
  private last = 0;
  private clock = 0;
  private spawn = 0;
  private shot = 0;
  private death = 0;
  private idle = 0;
  private x = 300;
  private bugs: Bug[] = [];
  private bullets: { x: number; y: number }[] = [];
  private files = [true, true, true, true];
  private ctx!: CanvasRenderingContext2D;
  private readonly storageKey = 'bug-guard.best.v1';
  private readonly sounds = inject(LaunchSoundsService);
  private readonly document = inject(DOCUMENT);
  private visibility = () => {
    if (this.document.hidden) this.pause();
  };
  constructor() {
    try {
      const n = Number(this.document.defaultView?.sessionStorage.getItem(this.storageKey));
      this.best.set(Number.isFinite(n) && n > 0 ? Math.floor(n) : 0);
    } catch {
      // Storage can be unavailable in privacy-restricted browsers.
    }
  }
  ngAfterViewInit() {
    const context = this.canvas().nativeElement.getContext('2d');
    if (context === null) return;
    this.ctx = context;
    this.document.addEventListener('visibilitychange', this.visibility);
    // Draws the static first frame; the loop only keeps running while the game is playing.
    this.schedule();
  }
  ngOnDestroy() {
    cancelAnimationFrame(this.frame);
    this.scheduled = false;
    this.document.removeEventListener('visibilitychange', this.visibility);
  }
  activate() {
    if (this.started && !this.lost()) {
      this.paused.set(false);
      this.schedule();
    }
  }
  play() {
    this.started = true;
    this.idle = 0;
    this.paused.set(false);
    this.schedule();
    this.sounds.play('start');
    this.canvas().nativeElement.focus();
  }
  pause() {
    this.paused.set(true);
    this.keys.clear();
  }
  onCanvasBlur(event: FocusEvent, pauseButton: HTMLButtonElement): void {
    this.keys.clear();
    if (event.relatedTarget !== pauseButton) this.pause();
  }
  pointerDown(): void {
    this.idle = 0;
    this.canvas().nativeElement.focus();
  }
  toggle() {
    if (this.paused()) {
      this.play();
    } else {
      this.pause();
      this.sounds.play('tab');
    }
  }
  restart() {
    this.reset();
    this.play();
  }
  private reset() {
    this.score.set(0);
    this.bugs = [];
    this.bullets = [];
    this.files = [true, true, true, true];
    this.x = 300;
    this.spawn = 0;
    this.shot = 0;
    this.death = 0;
    this.lost.set(false);
  }
  key(e: KeyboardEvent, down: boolean) {
    const k = e.key.toLowerCase();
    if (
      ![
        'arrowleft',
        'arrowright',
        'arrowup',
        'arrowdown',
        'a',
        'd',
        'w',
        's',
        'p',
        'r',
        ' ',
      ].includes(k)
    )
      return;
    e.preventDefault();
    this.idle = 0;
    if (down && !e.repeat && k === 'p') {
      this.toggle();
      return;
    }
    if (down && !e.repeat && k === 'r') {
      this.restart();
      return;
    }
    if (down) this.keys.add(k);
    else this.keys.delete(k);
  }
  private schedule(): void {
    if (this.scheduled || this.ctx === undefined) return;
    this.scheduled = true;
    this.frame = requestAnimationFrame(this.tick);
  }
  private tick = (now: number) => {
    this.scheduled = false;
    const dt = Math.min((now - this.last) / 1000 || 0, 0.04);
    this.last = now;
    const c = this.canvas().nativeElement;
    // `fill` forces a square in CSS, so the canvas must be drawn square whatever `ratio` says.
    const aspect =
      this.fill() || this.ratio() === '1 / 1'
        ? 1
        : this.ratio() === '4 / 3'
          ? 4 / 3
          : this.ratio() === '21 / 9'
            ? 21 / 9
            : 16 / 9;
    const h = 600 / aspect;
    const dpr = Math.min(devicePixelRatio || 1, 1.5);
    const w = c.clientWidth * dpr;
    const hh = c.clientHeight * dpr;
    if (c.width !== Math.round(w) || c.height !== Math.round(hh)) {
      c.width = Math.round(w);
      c.height = Math.round(hh);
    }
    this.ctx.setTransform(c.width / 600, 0, 0, c.height / h, 0, 0);
    if (!this.paused()) {
      this.clock += dt;
      this.idle += dt;
      if (this.idle > 12) this.pause();
      if (this.lost()) {
        this.death += dt;
        if (this.death > 1.6) this.reset();
      } else this.update(dt, h);
    }
    this.draw(h);
    // Paused or not started: the last frame stays on screen and no more frames are requested.
    if (!this.paused()) this.schedule();
  };
  private update(dt: number, h: number) {
    const has = (...ks: string[]) => ks.some(k => this.keys.has(k));
    this.x = Math.max(
      55,
      Math.min(
        545,
        this.x + ((has('d', 'arrowright') ? 1 : 0) - (has('a', 'arrowleft') ? 1 : 0)) * 310 * dt,
      ),
    );
    this.shot -= dt;
    if (has('w', 'arrowup') && this.shot <= 0) {
      this.bullets.push({ x: this.x - 15, y: h - 87 }, { x: this.x + 15, y: h - 87 });
      this.sounds.play('shot');
      this.shot = 0.19;
    }
    this.spawn -= dt;
    if (this.spawn <= 0) {
      const alive = this.files.map((v, i) => (v ? i : -1)).filter(i => i >= 0);
      const target = alive[Math.floor(Math.random() * alive.length)];
      if (target !== undefined)
        this.bugs.push({
          x: 40 + Math.random() * 520,
          y: 42,
          target,
          speed: 24 + Math.min(this.score(), 80) * 0.4,
        });
      this.spawn = 0.85;
    }
    for (const b of this.bullets) b.y -= 370 * dt;
    for (const b of this.bugs) {
      b.y += b.speed * dt;
      b.x += (90 + b.target * 140 - b.x) * dt * 0.7;
    }
    this.bugs = this.bugs.filter(b => {
      const hit = this.bullets.find(p => p.y >= 0 && Math.hypot(p.x - b.x, p.y - b.y) < 19);
      if (hit) {
        hit.y = -999;
        this.score.update(v => v + 1);
        this.sounds.play('kill');
        if (this.score() > this.best()) {
          this.best.set(this.score());
          try {
            this.document.defaultView?.sessionStorage.setItem(this.storageKey, String(this.best()));
          } catch {
            // Storage can be unavailable in privacy-restricted browsers.
          }
        }
        return false;
      }
      if (b.y > h - 143) {
        this.files[b.target] = false;
        this.sounds.play(this.files.every(file => !file) ? 'game-over' : 'file-lost');
        return false;
      }
      return true;
    });
    this.bullets = this.bullets.filter(b => b.y > 0);
    if (this.files.every(v => !v)) {
      this.lost.set(true);
      this.keys.clear();
    }
  }
  // Canvas 2D cannot resolve CSS variables inside fillStyle, so the sprite palette
  // is drawn with literal colors on purpose; the DOM styles above use tokens only.
  private draw(h: number) {
    const g = this.ctx;
    g.clearRect(0, 0, 600, h);
    g.fillStyle = '#2a303c';
    for (let x = 18; x < 600; x += 24) for (let y = 48; y < h - 35; y += 24) g.fillRect(x, y, 1, 1);
    const colors = ['#eab308', '#38bdf8', '#10b981', '#a78bfa'];
    ['JS', 'TS', 'HTML', 'JAVA'].forEach((label, i) => {
      const x = 90 + i * 140,
        y = h - 135 + Math.sin(this.clock * 2 + i) * 3;
      g.globalAlpha = this.files[i] ? 1 : 0.15;
      g.fillStyle = '#1e222d';
      g.beginPath();
      g.roundRect(x - 24, y - 22, 48, 43, 5);
      g.fill();
      g.strokeStyle = colors[i];
      g.stroke();
      g.fillStyle = colors[i];
      g.font = 'bold 12px monospace';
      g.textAlign = 'center';
      g.fillText(label, x, y + 5);
      g.globalAlpha = 1;
    });
    g.fillStyle = '#38bdf8';
    for (const p of this.bullets) {
      g.globalAlpha = 0.25;
      g.fillRect(p.x - 4, p.y - 2, 8, 14);
      g.globalAlpha = 1;
      g.fillRect(p.x - 2, p.y, 4, 10);
    }
    for (const b of this.bugs) {
      g.strokeStyle = '#fb7185';
      g.lineWidth = 2;
      for (const side of [-1, 1])
        for (let j = -1; j < 2; j++) {
          g.beginPath();
          g.moveTo(b.x + side * 7, b.y + j * 5);
          g.lineTo(b.x + side * 15, b.y + j * 8 + Math.sin(this.clock * 12) * 2);
          g.stroke();
        }
      g.fillStyle = '#f43f5e';
      g.beginPath();
      g.roundRect(b.x - 9, b.y - 11, 18, 23, 6);
      g.fill();
      g.fillStyle = '#0f1117';
      g.fillRect(b.x - 5, b.y - 6, 3, 4);
      g.fillRect(b.x + 2, b.y - 6, 3, 4);
    }
    const y = h - 68;
    g.fillStyle = '#94a3b8';
    g.beginPath();
    g.roundRect(this.x - 48, y - 14, 96, 35, 7);
    g.fill();
    g.fillStyle = '#1e222d';
    for (let r = 0; r < 3; r++)
      for (let c = 0; c < 10; c++) g.fillRect(this.x - 41 + c * 8.5, y - 9 + r * 8, 6, 5);
    const typing = this.keys.has('w') || this.keys.has('arrowup');
    for (const side of [-1, 1]) {
      const handY = y + 5 + (typing ? Math.sin(this.clock * 28 + side) * 4 : 0);
      g.fillStyle = '#dac5a4';
      g.beginPath();
      g.roundRect(this.x + side * 23 - 10, handY, 20, 19, 5);
      g.fill();
      for (let i = 0; i < 3; i++) {
        g.beginPath();
        g.roundRect(this.x + side * 23 - 9 + i * 6, handY - 7, 5, 13, 3);
        g.fill();
      }
      g.fillStyle = '#7c3aed';
      g.fillRect(this.x + side * 23 - 10, handY + 15, 20, 10);
    }
  }
}
