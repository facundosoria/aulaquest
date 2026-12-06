import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericMascot } from './mascot';
import { GENERIC_MASCOT_MOODS, GENERIC_MASCOTS, GenericMascotKind } from './mascot.models';

const MOODS = GENERIC_MASCOT_MOODS;

/**
 * A part that only that drawing has. A kind whose `@case` is missing falls back to the robot and
 * keeps its `data-kind`, so only looking for its own part tells. Being a `Record` of every kind, a
 * new kind does not compile until it is added here.
 */
const OWN_PART: Record<GenericMascotKind, string> = {
  ROBOT: '.m-ant',
  DEV: '.c-hood',
  BOOK: '.c-pagebk',
  GRAD: '.c-board',
  LAPTOP: '.c-cam',
  TERMINAL: '.c-term',
  PENCIL: '.c-eraser',
  MUG: '.c-handleo',
  DOCKER: '.c-cont',
  DATABASE: '.c-led',
};

/** Uses the flags the way a template does without binding them: as bare attributes. */
@Component({
  imports: [GenericMascot],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` <generic-mascot hanging inline /> `,
})
class BareAttributesHost {}

/** Binds a kind that was stored as a plain string: it must compile without a cast. */
@Component({
  imports: [GenericMascot],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` <generic-mascot [kind]="stored()" /> `,
})
class StringKindHost {
  readonly stored = signal<string>('docker');
}

describe('GenericMascot', () => {
  let fixture: ComponentFixture<GenericMascot>;
  let host: HTMLElement;

  const pupils = (): SVGGElement => host.querySelector('.m-pupil-g')!;
  const head = (): SVGGElement => host.querySelector('.m-head')!;
  const mood = (): string | null | undefined =>
    host.querySelector('[data-mood]')?.getAttribute('data-mood');
  const shape = (): string | null | undefined =>
    host.querySelector('[data-kind]')?.getAttribute('data-kind');

  /** The x offset (px) of a `translate(x, y)` transform. */
  function offsetX(element: SVGGElement): number {
    return parseFloat(/translate\((-?[\d.]+)px/.exec(element.style.transform)?.[1] ?? 'NaN');
  }

  /** The y offset (px) of a `translate(x, y)` transform. */
  function offsetY(element: SVGGElement): number {
    return parseFloat(
      /translate\(-?[\d.]+px,\s*(-?[\d.]+)px\)/.exec(element.style.transform)?.[1] ?? 'NaN',
    );
  }

  function stubRect(element: Element, rect: Partial<DOMRect>): void {
    vi.spyOn(element, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      width: 0,
      height: 0,
      ...rect,
    } as DOMRect);
  }

  /** Creates the mascot and centres the shape the gaze is measured from on the origin. */
  function create(kind?: string): void {
    fixture = TestBed.createComponent(GenericMascot);
    host = fixture.nativeElement as HTMLElement;
    if (kind) fixture.componentRef.setInput('kind', kind);
    fixture.detectChanges();
    // The reference shape is centred on the origin, so pointer coordinates are offsets from it.
    stubRect(reference(), { left: -50, top: -50, width: 100, height: 100 });
  }

  /** The robot is measured from its body; every other drawing from its face panel. */
  function reference(): Element {
    return host.querySelector(shape() === 'ROBOT' ? '.m-body' : '.m-face')!;
  }

  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    // Destroys every fixture a test created, once.
    TestBed.resetTestingModule();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('exposes the LLM moods as attributes', () => {
    create();
    for (const llmMood of ['thinking', 'offline'] as const) {
      fixture.componentRef.setInput('mood', llmMood);
      fixture.detectChanges();
      expect(mood()).toBe(llmMood);
    }
  });

  it('starts in the idle mood and has the three thinking dots ready', () => {
    create();
    expect(mood()).toBe('idle');
    expect(host.querySelectorAll('.m-dots circle')).toHaveLength(3);
  });

  it('goes back to idle after an LLM mood', () => {
    create();
    for (const next of ['thinking', 'offline', 'idle'] as const) {
      fixture.componentRef.setInput('mood', next);
      fixture.detectChanges();
    }
    expect(mood()).toBe('idle');
  });

  it('exposes its mood and the hanging pose as attributes', () => {
    create();
    expect(mood()).toBe('idle');
    expect(host.querySelector('[data-pose]')).toBeNull();

    fixture.componentRef.setInput('mood', 'shy');
    fixture.componentRef.setInput('hanging', true);
    fixture.detectChanges();

    expect(mood()).toBe('shy');
    expect(host.querySelector('[data-pose]')?.getAttribute('data-pose')).toBe('hang');
  });

  it('turns its eyes towards the pointer and settles', () => {
    create();

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeCloseTo(7, 1);
    expect(offsetY(pupils())).toBeCloseTo(0, 1);
    expect(
      parseFloat(/rotate\((-?[\d.]+)deg/.exec(head().style.transform)?.[1] ?? 'NaN'),
    ).toBeCloseTo(5, 0);
  });

  it('tracks pointer coordinates in every direction and centres at rest on its own centre', () => {
    create();
    // Place the mascot inside a dialog/scrolled viewport at (300..400, 200..300) -> centre (350, 250).
    stubRect(reference(), { left: 300, top: 200, width: 100, height: 100 });

    // Pointer to the left and above the mascot centre.
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 90, clientY: -10 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeLessThan(-4);
    expect(offsetY(pupils())).toBeLessThan(-3);

    // Pointer to the right and below the mascot centre.
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 610, clientY: 510 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeGreaterThan(4);
    expect(offsetY(pupils())).toBeGreaterThan(3);

    // Pointer right on the mascot centre returns the gaze to rest.
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 350, clientY: 250 }));
    vi.advanceTimersByTime(2000);
    expect(pupils().style.transform).toBe('');
    expect(head().style.transform).toBe('');
  });

  it('ignores pointer moves while detached or unmeasured so it stays centred when shown', () => {
    create();
    stubRect(reference(), { left: 0, top: 0, width: 0, height: 0 });
    stubRect(host, { left: 0, top: 0, width: 0, height: 0 });

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 400 }));
    vi.advanceTimersByTime(2000);

    expect(pupils().style.transform).toBe('');
    expect(head().style.transform).toBe('');
  });

  it('looks less far when the pointer is close to it', () => {
    create();

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 130, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeCloseTo(3.5, 1);
  });

  it('follows the end of the text typed in a field', () => {
    create();
    const field = document.createElement('input');
    field.value = 'a'.repeat(22);
    stubRect(field, { left: 100, top: -10, width: 148, height: 20 });

    fixture.componentInstance.lookAtField(field);
    vi.advanceTimersByTime(2000);

    // 22 characters reach the right edge of the field: far to the right of the mascot.
    expect(offsetX(pupils())).toBeGreaterThan(5);
  });

  it('marks itself inline so its resting hands do not cover the content below', () => {
    create();
    expect(host.querySelector('[data-inline]')).toBeNull();

    fixture.componentRef.setInput('inline', true);
    fixture.detectChanges();

    expect(host.querySelector('svg')?.hasAttribute('data-inline')).toBe(true);
  });

  it('renders when it is created already switched off', () => {
    fixture = TestBed.createComponent(GenericMascot);
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('mood', 'offline');

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(mood()).toBe('offline');
    expect(pupils().style.transform).toBe('');
    expect(head().style.transform).toBe('');
  });

  it('keeps following the pointer while thinking', () => {
    create();
    fixture.componentRef.setInput('mood', 'thinking');
    fixture.detectChanges();

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeCloseTo(7, 1);
  });

  it('stops following the pointer and resets inline transforms while switched off', () => {
    create();
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeCloseTo(7, 1);

    fixture.componentRef.setInput('mood', 'offline');
    fixture.detectChanges();
    expect(pupils().style.transform).toBe('');
    expect(head().style.transform).toBe('');

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(pupils().style.transform).toBe('');
  });

  it('does not move when the user prefers reduced motion', () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }));
    create();

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(pupils().style.transform).toBe('');
  });

  it('follows the caret of a field, not only the end of its text', () => {
    create();
    const field = document.createElement('input');
    field.value = 'a'.repeat(22);
    stubRect(field, { left: 100, top: -10, width: 148, height: 20 });

    field.setSelectionRange(0, 0);
    fixture.componentInstance.lookAtField(field);
    vi.advanceTimersByTime(2000);
    const atStart = offsetX(pupils());

    field.setSelectionRange(22, 22);
    fixture.componentInstance.lookAtField(field);
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeGreaterThan(atStart);
  });

  it('also looks at a text area', () => {
    create();
    const area = document.createElement('textarea');
    area.value = 'a'.repeat(22);
    stubRect(area, { left: 100, top: -10, width: 148, height: 20 });

    fixture.componentInstance.lookAtField(area);
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeGreaterThan(5);
  });

  it('follows the reduced motion setting while it is open', () => {
    let notify: ((event: { matches: boolean }) => void) | undefined;
    vi.stubGlobal('matchMedia', () => ({
      matches: false,
      addEventListener: (_type: string, listener: (event: { matches: boolean }) => void) => {
        notify = listener;
      },
      removeEventListener: () => undefined,
    }));
    create();
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeCloseTo(7, 1);

    notify?.({ matches: true });
    expect(pupils().style.transform).toBe('');
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(pupils().style.transform).toBe('');

    notify?.({ matches: false });
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeCloseTo(7, 1);
  });

  it('can be destroyed where there is no animation frame API', () => {
    create();
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.stubGlobal('cancelAnimationFrame', undefined);

    expect(() => fixture.destroy()).not.toThrow();
  });

  it('stops listening to the pointer once destroyed', () => {
    create();
    const field = pupils();
    fixture.destroy();

    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(field.style.transform).toBe('');
  });

  it('reads hanging and inline as bare attributes', () => {
    const bare = TestBed.createComponent(BareAttributesHost);
    bare.detectChanges();
    const svg = (bare.nativeElement as HTMLElement).querySelector('svg')!;

    expect(svg.getAttribute('data-pose')).toBe('hang');
    expect(svg.hasAttribute('data-inline')).toBe(true);
  });

  it('does not look backwards at a field narrower than its insets', () => {
    create();
    const narrow = document.createElement('input');
    narrow.value = 'a'.repeat(22);
    stubRect(narrow, { left: 100, top: -10, width: 40, height: 20 });

    narrow.setSelectionRange(0, 0);
    fixture.componentInstance.lookAtField(narrow);
    vi.advanceTimersByTime(2000);
    const atStart = offsetX(pupils());

    narrow.setSelectionRange(22, 22);
    fixture.componentInstance.lookAtField(narrow);
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeGreaterThanOrEqual(atStart);
  });

  it('measures its box once per frame, not once per pointer move', () => {
    create();
    const measure = vi.spyOn(reference(), 'getBoundingClientRect');
    measure.mockClear();

    for (let move = 0; move < 20; move++) {
      window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500 + move, clientY: 0 }));
    }
    expect(measure).not.toHaveBeenCalled();

    vi.advanceTimersByTime(16);
    expect(measure).toHaveBeenCalledTimes(1);
  });

  it('keeps looking at the pointer when its box moves under it', () => {
    create();
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeCloseTo(7, 1);

    // The box now sits to the right of the pointer, so the same point is on its left.
    stubRect(reference(), { left: 900, top: -50, width: 100, height: 100 });
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);

    expect(offsetX(pupils())).toBeLessThan(-6);
  });

  it('does not fail where there is no animation frame API', () => {
    vi.stubGlobal('requestAnimationFrame', undefined);
    create();

    expect(() =>
      window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 })),
    ).not.toThrow();
    vi.advanceTimersByTime(2000);
    expect(pupils().style.transform).toBe('');
  });

  it('accepts a stored kind that is a plain string', () => {
    const host = TestBed.createComponent(StringKindHost);
    host.detectChanges();
    const drawn = (): string | null | undefined =>
      (host.nativeElement as HTMLElement).querySelector('svg')?.getAttribute('data-kind');
    expect(drawn()).toBe('DOCKER');

    host.componentInstance.stored.set('not-a-mascot');
    host.detectChanges();
    expect(drawn()).toBe('ROBOT');
  });

  it('does not work out where to look while it is out of sight', () => {
    let notify: ((entries: { isIntersecting: boolean }[]) => void) | undefined;
    vi.stubGlobal(
      'IntersectionObserver',
      class {
        constructor(callback: (entries: { isIntersecting: boolean }[]) => void) {
          notify = callback;
        }
        observe = vi.fn();
        disconnect = vi.fn();
      },
    );
    create();
    const measure = vi.spyOn(reference(), 'getBoundingClientRect');

    notify?.([{ isIntersecting: false }]);
    measure.mockClear();
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(measure).not.toHaveBeenCalled();
    expect(pupils().style.transform).toBe('');

    notify?.([{ isIntersecting: true }]);
    window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
    vi.advanceTimersByTime(2000);
    expect(offsetX(pupils())).toBeCloseTo(7, 1);
  });

  it('stays decorative by default and is announced as an image when it has a label', () => {
    create();
    const svg = host.querySelector('svg')!;
    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(svg.hasAttribute('role')).toBe(false);
    expect(svg.hasAttribute('aria-label')).toBe(false);

    fixture.componentRef.setInput('label', 'Mascota apagada');
    fixture.detectChanges();
    expect(svg.hasAttribute('aria-hidden')).toBe(false);
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toBe('Mascota apagada');

    fixture.componentRef.setInput('label', '');
    fixture.detectChanges();
    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(svg.hasAttribute('role')).toBe(false);
  });

  describe('drawings', () => {
    it('draws the robot by default', () => {
      create();
      expect(shape()).toBe('ROBOT');
      expect(host.querySelector('.m-ant')).not.toBeNull();
      expect(host.querySelector('.m-hand')).not.toBeNull();
      expect(host.querySelector('.c-paw')).toBeNull();
    });

    it('draws every mascot of the catalog with the shared face', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.detectChanges();

        expect(shape()).toBe(kind);
        expect(host.querySelectorAll('.m-eye')).toHaveLength(2);
        expect(host.querySelector('.m-look')).not.toBeNull();
        expect(host.querySelector('.m-face')).not.toBeNull();
      }
    });

    it('draws a part of its own for every mascot of the catalog, and only its own', () => {
      expect(Object.keys(OWN_PART).sort()).toEqual(GENERIC_MASCOTS.map(o => o.kind).sort());
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.detectChanges();

        expect(
          host.querySelector(OWN_PART[kind]),
          `${kind} draws ${OWN_PART[kind]}`,
        ).not.toBeNull();
        for (const other of GENERIC_MASCOTS) {
          if (other.kind === kind) continue;
          expect(
            host.querySelector(OWN_PART[other.kind]),
            `${kind} must not draw ${other.kind}`,
          ).toBeNull();
        }
      }
    });

    it('draws the robot only for the robot and paws for the other drawings', () => {
      create('DEV');
      expect(host.querySelector('.m-ant')).toBeNull();
      expect(host.querySelector('.m-hand')).toBeNull();
      expect(host.querySelectorAll('.c-paw')).toHaveLength(2);
    });

    it('draws the robot when the kind is not known', () => {
      create('UNKNOWN');
      expect(shape()).toBe('ROBOT');
      expect(host.querySelector('.m-ant')).not.toBeNull();
    });

    it('does not mind the letter case of the kind', () => {
      create('dev');
      expect(shape()).toBe('DEV');
      expect(host.querySelector('.c-hood')).not.toBeNull();
    });

    it('goes back to the robot after another drawing', () => {
      create('DOCKER');
      expect(shape()).toBe('DOCKER');

      fixture.componentRef.setInput('kind', 'ROBOT');
      fixture.detectChanges();

      expect(shape()).toBe('ROBOT');
      expect(host.querySelector('.m-ant')).not.toBeNull();
    });

    it('renders every mood of every mascot without throwing', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        for (const next of MOODS) {
          fixture.componentRef.setInput('kind', kind);
          fixture.componentRef.setInput('mood', next);
          expect(() => fixture.detectChanges()).not.toThrow();
          expect(mood()).toBe(next);
        }
      }
    });

    it('has a back of the head to show while the card spins, in every drawing', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.componentRef.setInput('hanging', true);
        fixture.detectChanges();

        expect(host.querySelectorAll('.m-back'), kind).toHaveLength(1);
        expect(host.querySelector('.m-back rect'), kind).not.toBeNull();
        expect(host.querySelector('[data-pose]')?.getAttribute('data-pose')).toBe('hang');
        expect(host.querySelectorAll('.m-grip rect')).toHaveLength(4);
      }
    });

    it('draws the back of the head with the size of the face, in every drawing', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.detectChanges();
        const face = host.querySelector('.m-face')!;
        const back = host.querySelector('.m-back rect')!;

        for (const attribute of ['x', 'y', 'width', 'height', 'rx']) {
          expect(back.getAttribute(attribute), `${kind} ${attribute}`).toBe(
            face.getAttribute(attribute),
          );
        }
        expect(host.querySelectorAll('.m-back path[d]'), kind).toHaveLength(1);
        expect(host.querySelector('.m-back circle')?.getAttribute('cy'), kind).not.toBeNull();
      }
    });

    it('keeps the eyes, which are in a fixed place, inside the face of every drawing', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.detectChanges();
        const face = host.querySelector('.m-face')!;
        const [x, y, width, height] = ['x', 'y', 'width', 'height'].map(a =>
          Number(face.getAttribute(a)),
        );

        // The eyes span x 59..141 and y 65..99, centred on x = 100.
        expect(x, `${kind} left`).toBeLessThanOrEqual(59);
        expect(x + width, `${kind} right`).toBeGreaterThanOrEqual(141);
        expect(y, `${kind} top`).toBeLessThanOrEqual(65);
        expect(y + height, `${kind} bottom`).toBeGreaterThanOrEqual(99);
        expect(x + width / 2, `${kind} centre`).toBe(100);
      }
    });

    it('draws its coloured parts with classes, so the colour variables reach them all', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.detectChanges();

        expect(host.querySelectorAll('[fill^="#"]'), kind).toHaveLength(0);
      }
    });

    it('draws the repeated shapes of the cap and of the whale from one template', () => {
      create('GRAD');
      expect(host.querySelectorAll('.c-board')).toHaveLength(3);

      fixture.componentRef.setInput('kind', 'DOCKER');
      fixture.detectChanges();
      const containers = [...host.querySelectorAll('.c-cont')];
      expect(containers).toHaveLength(9);
      expect(host.querySelector('.c-contln')?.getAttribute('d')).toBe(
        'M47 46 v8 M53 46 v8 M59 46 v8',
      );
      expect(containers[0].getAttribute('x')).toBe('40');
      expect(containers[6].getAttribute('y')).toBe('26');
    });

    it('draws with no inline style, so a strict style policy changes nothing', () => {
      create();
      for (const { kind } of GENERIC_MASCOTS) {
        fixture.componentRef.setInput('kind', kind);
        fixture.detectChanges();

        expect(host.querySelectorAll('[style]'), kind).toHaveLength(0);
      }
    });

    it('prints the same line for the three terminal states that look alike', () => {
      create('TERMINAL');
      const prompts = [...host.querySelectorAll('.c-term')].map(text =>
        text.getAttribute('data-on'),
      );

      expect(prompts).toEqual(['idle shy offline', 'happy', 'oops', 'thinking']);
    });

    it('is decorative: hidden from assistive technology', () => {
      create('MUG');
      expect(host.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    });

    it.each(GENERIC_MASCOTS.map(option => option.kind))(
      'turns its eyes towards the pointer: %s',
      kind => {
        create(kind);

        window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 0 }));
        vi.advanceTimersByTime(2000);

        expect(offsetX(pupils())).toBeCloseTo(7, 1);
      },
    );
  });

  describe('catalog', () => {
    it('starts with the robot and has no repeated kind', () => {
      expect(GENERIC_MASCOTS[0].kind).toBe('ROBOT');
      const kinds = GENERIC_MASCOTS.map(option => option.kind);
      expect(new Set(kinds).size).toBe(kinds.length);
    });

    it('gives every mascot a name to show', () => {
      for (const option of GENERIC_MASCOTS) {
        expect(option.label.trim().length).toBeGreaterThan(0);
      }
    });

    it('lists the six moods the stylesheet draws', () => {
      expect([...GENERIC_MASCOT_MOODS]).toEqual([
        'idle',
        'shy',
        'happy',
        'oops',
        'thinking',
        'offline',
      ]);
    });

    it('writes every kind in upper case, as the services that store them do', () => {
      for (const { kind } of GENERIC_MASCOTS) {
        expect(kind).toMatch(/^[A-Z]+$/);
      }
    });
  });
});
