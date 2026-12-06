/** A transient network failure retains exactly the original purchase intent key. */
export class PurchaseIntentRegistry {
  private readonly keys = new Map<string, string>();

  acquire(
    courseId: string,
    offerId: number,
    createKey: () => string = () => crypto.randomUUID(),
  ): string {
    const scope = this.scope(courseId, offerId);
    const key = this.keys.get(scope) ?? createKey();
    this.keys.set(scope, key);
    return key;
  }

  release(courseId: string, offerId: number, key: string): void {
    const scope = this.scope(courseId, offerId);
    if (this.keys.get(scope) === key) this.keys.delete(scope);
  }

  private scope(courseId: string, offerId: number): string {
    return JSON.stringify([courseId, offerId]);
  }
}
