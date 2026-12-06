/** One badge that flies from the middle of the screen to its card. */
export interface BadgeFlight {
  /** Rendered art of the badge. */
  readonly imageUrl: string;
  /** Where it lands: the art of its card. */
  readonly target: HTMLElement;
}

/** A flight in progress; `cancel` lands every badge at once and cleans up. */
export interface BadgeFlightHandle {
  cancel(): void;
}

/** Size of the badge while it flies in, in px. */
const FLYING_SIZE = 140;
/** Badges that go one after another; the rest fly together with the last of these. */
const SEQUENTIAL = 3;
const STAGGER_MS = 450;
const FLIGHT_MS = 900;

/**
 * Flies each badge from the middle of the screen to the art of its card, one after another, and
 * makes the card glow when it lands. The card art stays hidden until its badge arrives. Any key or
 * click skips the animation. It only touches the DOM, so it works over the kit's cards.
 * @param doc the document
 * @param flights the badges and where they land
 * @returns a handle to cancel it
 */
export function flyBadges(doc: Document, flights: readonly BadgeFlight[]): BadgeFlightHandle {
  const view = doc.defaultView;
  const cleanups: (() => void)[] = [];
  let cancelled = false;
  let landed = 0;

  const cancel = (): void => {
    if (cancelled) return;
    cancelled = true;
    cleanups.splice(0).forEach(cleanup => cleanup());
    doc.removeEventListener('keydown', cancel);
    doc.removeEventListener('pointerdown', cancel);
  };

  if (!view || typeof doc.body.animate !== 'function') return { cancel };
  doc.addEventListener('keydown', cancel);
  doc.addEventListener('pointerdown', cancel);

  flights.forEach((flight, index) => {
    const delay = Math.min(index, SEQUENTIAL - 1) * STAGGER_MS;
    const to = flight.target.getBoundingClientRect();
    const fromX = view.innerWidth / 2 - FLYING_SIZE / 2;
    const fromY = view.innerHeight / 2 - FLYING_SIZE / 2;
    const scale = Math.max(to.width, 1) / FLYING_SIZE;
    const dx = to.left + to.width / 2 - (fromX + FLYING_SIZE / 2);
    const dy = to.top + to.height / 2 - (fromY + FLYING_SIZE / 2);

    const image = doc.createElement('img');
    image.src = flight.imageUrl;
    image.alt = '';
    image.setAttribute('aria-hidden', 'true');
    Object.assign(image.style, {
      position: 'fixed',
      left: `${fromX}px`,
      top: `${fromY}px`,
      width: `${FLYING_SIZE}px`,
      height: `${FLYING_SIZE}px`,
      objectFit: 'contain',
      pointerEvents: 'none',
      zIndex: 'var(--z-toast)',
      opacity: '0',
      filter: 'drop-shadow(0 12px 24px color-mix(in srgb, var(--tpi-primary) 55%, black))',
    });
    doc.body.appendChild(image);
    flight.target.style.opacity = '0';

    const land = (): void => {
      image.remove();
      flight.target.style.opacity = '';
    };
    cleanups.push(land);

    const flightAnimation = image.animate(
      [
        { opacity: 0, transform: 'translate(0, 0) scale(0.3)' },
        { opacity: 1, transform: 'translate(0, 0) scale(1.05)', offset: 0.3 },
        { opacity: 1, transform: 'translate(0, 0) scale(1)', offset: 0.5 },
        { opacity: 1, transform: `translate(${dx}px, ${dy}px) scale(${scale})` },
      ],
      { duration: FLIGHT_MS, delay, easing: 'cubic-bezier(0.5, 0, 0.2, 1)', fill: 'both' },
    );
    flightAnimation.onfinish = (): void => {
      if (cancelled) return;
      land();
      const card = flight.target.closest<HTMLElement>('.tpi-badge-tile') ?? flight.target;
      card.animate(
        [
          { boxShadow: '0 0 0 0 color-mix(in srgb, var(--tpi-primary) 0%, transparent)' },
          { boxShadow: '0 0 28px 6px color-mix(in srgb, var(--tpi-primary) 70%, transparent)' },
          { boxShadow: '0 0 0 0 color-mix(in srgb, var(--tpi-primary) 0%, transparent)' },
        ],
        { duration: 1100, iterations: 2 },
      );
      if (++landed === flights.length) cancel();
    };
  });

  return { cancel };
}
