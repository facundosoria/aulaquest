/**
 * A copy of the list in another order, so that what the student sees does not give the answer
 * away: when the shuffle leaves it as it was, the items are moved one place.
 * @param items the items in the right order
 * @param random where the shuffle draws from, from 0 (included) to 1 (excluded)
 * @returns the same items in a different order, when there are two or more different ones
 */
export const shuffledCopy = <T>(items: readonly T[], random: () => number = Math.random): T[] => {
  const copy = [...items];
  for (let index = copy.length - 1; index > 0; index--) {
    const other = Math.floor(random() * (index + 1));
    [copy[index], copy[other]] = [copy[other], copy[index]];
  }
  return copy.length > 1 && copy.every((item, index) => item === items[index])
    ? [...copy.slice(1), copy[0]]
    : copy;
};
