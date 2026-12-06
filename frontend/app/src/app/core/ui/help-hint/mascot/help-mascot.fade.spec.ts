import { FadeableMaterial, MaterialFade } from './help-mascot.fade';

const glass = (opacity = 0.8): FadeableMaterial => ({ transparent: true, opacity });
const wood = (): FadeableMaterial => ({ transparent: false, opacity: 1 });

describe('MaterialFade', () => {
  it('scales the opacity of each transparent material by its own base', () => {
    const fade = new MaterialFade();
    const a = glass(0.8);
    const b = glass(0.5);
    fade.track(a);
    fade.track(b);

    fade.apply(0.5);

    expect(a.opacity).toBeCloseTo(0.4);
    expect(b.opacity).toBeCloseTo(0.25);
  });

  it('leaves the opaque materials alone', () => {
    const fade = new MaterialFade();
    const solid = wood();
    fade.track(solid);

    fade.apply(0.1);

    expect(solid.opacity).toBe(1);
  });

  it('gives the original opacity back on reset', () => {
    const fade = new MaterialFade();
    const a = glass(0.8);
    fade.track(a);
    fade.apply(0.25);

    fade.reset();

    expect(a.opacity).toBe(0.8);
  });

  it('does not take an interrupted fade as the base of the next one', () => {
    const fade = new MaterialFade();
    const shared = glass(0.8); // the same material, shared with the cached model
    fade.track(shared);
    fade.apply(0.25); // the fade is interrupted at a quarter, without a reset

    fade.track(shared); // the next pet starts from the same material

    expect(shared.opacity).toBe(0.8);
    fade.apply(1);
    expect(shared.opacity).toBe(0.8);
  });
});
