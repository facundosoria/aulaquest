/**
 * Test stand-in for the browser `ResizeObserver`: it records what is observed and the test
 * decides when a size change is reported. Install it with `vi.stubGlobal('ResizeObserver',
 * FakeResizeObserver)` and reset `FakeResizeObserver.latest` before each test.
 */
export class FakeResizeObserver {
  /** The last observer created, i.e. the one the component under test holds. */
  static latest: FakeResizeObserver | undefined;

  readonly observed: Element[] = [];

  constructor(private readonly callback: ResizeObserverCallback) {
    FakeResizeObserver.latest = this;
  }

  observe(target: Element): void {
    this.observed.push(target);
  }

  unobserve(target: Element): void {
    const index = this.observed.indexOf(target);
    if (index >= 0) {
      this.observed.splice(index, 1);
    }
  }

  disconnect(): void {
    this.observed.length = 0;
  }

  /** Reports a size change, as the browser does after layout. */
  report(): void {
    this.callback([], this);
  }
}
