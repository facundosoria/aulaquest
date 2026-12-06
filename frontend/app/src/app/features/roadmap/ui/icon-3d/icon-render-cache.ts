/** Bounded least-recently-used cache of still icon renders, including arbitrary custom tints. */
export class IconRenderCache extends Map<string, HTMLCanvasElement> {
  constructor(private readonly capacity = 128) {
    super();
    if (!Number.isInteger(capacity) || capacity < 1) throw new RangeError('Invalid cache capacity');
  }

  override get(key: string): HTMLCanvasElement | undefined {
    const canvas = super.get(key);
    if (canvas) {
      super.delete(key);
      super.set(key, canvas);
    }
    return canvas;
  }

  override set(key: string, canvas: HTMLCanvasElement): this {
    super.delete(key);
    super.set(key, canvas);
    if (this.size > this.capacity) {
      const oldest = this.keys().next().value;
      if (oldest !== undefined) super.delete(oldest);
    }
    return this;
  }
}
