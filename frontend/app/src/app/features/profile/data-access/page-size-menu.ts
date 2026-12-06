import { parsePageSize } from '../../../core/pagination';

/** The size the user picked, if it's a valid page size and different from `current`; `null` otherwise. */
export function pickPageSize(current: number, requestedId: string): number | null {
  const size = parsePageSize(Number(requestedId), current);
  return size !== current ? size : null;
}
