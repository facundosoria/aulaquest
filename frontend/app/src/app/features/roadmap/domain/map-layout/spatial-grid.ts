/** A rectangle in world coordinates. */
export interface SpatialRect {
  readonly x: number;
  readonly y: number;
  readonly width: number;
  readonly height: number;
}

/** Uniform spatial hash. Queries include touching edges. */
export class SpatialGrid<T extends SpatialRect> {
  private readonly cells = new Map<string, Set<T>>();
  private constructor(private readonly cellSize: number) {}

  static build<T extends SpatialRect>(rects: readonly T[], cellSize?: number): SpatialGrid<T> {
    const sizes = rects
      .map(rect => Math.max(rect.width, rect.height))
      .filter(size => size > 0)
      .sort((a, b) => a - b);
    const grid = new SpatialGrid<T>(
      Math.max(1, cellSize ?? sizes[Math.floor(sizes.length / 2)] ?? 1),
    );
    for (const rect of rects) grid.insert(rect);
    return grid;
  }

  insert(rect: T): void {
    this.visit(rect, key => {
      let cell = this.cells.get(key);
      if (!cell) this.cells.set(key, (cell = new Set<T>()));
      cell.add(rect);
    });
  }

  query(point: { readonly x: number; readonly y: number }): T[] {
    return this.queryRect({ ...point, width: 0, height: 0 });
  }

  queryRect(rect: SpatialRect): T[] {
    const found = new Set<T>();
    this.visit(rect, key => {
      for (const item of this.cells.get(key) ?? []) {
        if (
          rect.x <= item.x + item.width &&
          item.x <= rect.x + rect.width &&
          rect.y <= item.y + item.height &&
          item.y <= rect.y + rect.height
        )
          found.add(item);
      }
    });
    return [...found];
  }

  private visit(rect: SpatialRect, callback: (key: string) => void): void {
    for (
      let x = Math.floor(rect.x / this.cellSize);
      x <= Math.floor((rect.x + rect.width) / this.cellSize);
      x++
    )
      for (
        let y = Math.floor(rect.y / this.cellSize);
        y <= Math.floor((rect.y + rect.height) / this.cellSize);
        y++
      )
        callback(`${x},${y}`);
  }
}
