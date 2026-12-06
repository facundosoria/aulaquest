/** The part of a three.js material the fade needs. */
export interface FadeableMaterial {
  transparent: boolean;
  opacity: number;
}

/**
 * Fades the transparent materials of the mascot in and out.
 *
 * A model is cloned for the stage but its materials are shared with the cached GLTF, so the
 * opacity written by a fade would outlive it. The original opacity of each material is
 * remembered the first time it is seen and always restored: a fade interrupted halfway never
 * leaves the next pet translucent for the rest of the session.
 */
export class MaterialFade {
  private readonly originals = new WeakMap<FadeableMaterial, number>();
  private tracked: { readonly material: FadeableMaterial; readonly base: number }[] = [];

  /** Starts fading a material. Opaque ones are left alone. */
  track(material: FadeableMaterial): void {
    if (!material.transparent) return;
    const base = this.originals.get(material) ?? material.opacity;
    this.originals.set(material, base);
    material.opacity = base;
    this.tracked.push({ material, base });
  }

  /** Sets every tracked material to its own opacity times `fade` (0 gone, 1 fully there). */
  apply(fade: number): void {
    for (const { material, base } of this.tracked) material.opacity = base * fade;
  }

  /** Gives every tracked material its original opacity back and forgets them. */
  reset(): void {
    for (const { material, base } of this.tracked) material.opacity = base;
    this.tracked = [];
  }
}
