/**
 * Mock endpoints for Course Auctions (student & market view) in local development.
 */

function addHours(date, hours) {
  return new Date(date.getTime() + hours * 3600000).toISOString();
}

export function registerMarketAuctionsMock(app) {
  const now = new Date();

  // In-memory mock auction dataset
  let mockAuctions = [
    {
      id: 'auc-001',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'VISIBLE',
      starts_at: addHours(now, -12),
      ends_at: addHours(now, 16),
      final_phase_minutes: 30,
      min_increment: 5,
      base_amount: 15,
      best_bid: 45,
      in_final_phase: false,
      lot: {
        template_id: 'shield-oak',
        item_type: 'SHIELD',
        name: 'Escudo de Roble',
        description: 'Absorbe 2 intentos fallidos en desafíos prácticos.',
        configuration: {
          charges: 2,
          applicable_challenges: 'ALL',
          usable_in_exams: false,
        },
      },
    },
    {
      id: 'auc-002',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'VISIBLE',
      starts_at: addHours(now, -20),
      ends_at: addHours(now, 0.4), // 24 minutes left: inside final phase!
      final_phase_minutes: 45,
      min_increment: 10,
      base_amount: 30,
      best_bid: null, // Hidden because it's in final phase!
      in_final_phase: true,
      lot: {
        template_id: 'boost-xp-double',
        item_type: 'BOOST_XP',
        name: 'Elixir de Sabiduría (XP x2)',
        description: 'Duplica los puntos de experiencia obtenidos durante 2 horas.',
        configuration: {
          multiplier: 2.0,
          boost_mode: 'TTL',
          duration_minutes: 120,
        },
      },
    },
    {
      id: 'auc-003',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'BLIND',
      starts_at: addHours(now, -5),
      ends_at: addHours(now, 48),
      final_phase_minutes: null,
      min_increment: null,
      base_amount: 25,
      best_bid: null,
      in_final_phase: null,
      allow_rebid_after_withdrawal: true,
      lot: {
        template_id: 'phoenix-life',
        item_type: 'LIFE',
        name: 'Pluma de Fénix',
        description: 'Restaura una vida perdida al instante.',
        configuration: {},
      },
    },
    {
      id: 'auc-004',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'BLIND',
      starts_at: addHours(now, -2),
      ends_at: addHours(now, 96),
      final_phase_minutes: null,
      min_increment: null,
      base_amount: 40,
      best_bid: null,
      in_final_phase: null,
      lot: {
        template_id: 'coins-multiplier',
        item_type: 'BOOST_COINS',
        name: 'Moneda de la Fortuna',
        description: 'Otorga un 50% extra de monedas en las próximas 3 evaluaciones.',
        configuration: {
          multiplier: 1.5,
          boost_mode: 'PER_EXAM',
          attempts: 3,
        },
      },
    },
    {
      id: 'auc-005',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'VISIBLE',
      starts_at: addHours(now, -6),
      ends_at: addHours(now, 22),
      final_phase_minutes: 30,
      min_increment: 5,
      base_amount: 50,
      best_bid: 70,
      in_final_phase: false,
      lot: {
        template_id: 'coins-double',
        item_type: 'BOOST_COINS',
        name: 'Moneda de Oro Doble',
        description: 'Duplica las monedas obtenidas en los próximos 2 desafíos.',
        configuration: {
          multiplier: 2.0,
          boost_mode: 'PER_EXAM',
          attempts: 2,
        },
      },
    },
    {
      id: 'auc-006',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'VISIBLE',
      starts_at: addHours(now, -18),
      ends_at: addHours(now, 5),
      final_phase_minutes: 30,
      min_increment: 10,
      base_amount: 80,
      best_bid: 120,
      in_final_phase: false,
      lot: {
        template_id: 'shield-adamantium',
        item_type: 'SHIELD',
        name: 'Escudo de Adamantio',
        description: 'Protege contra fallos en 4 intentos prácticos.',
        configuration: {
          charges: 4,
          applicable_challenges: 'ALL',
        },
      },
    },
    {
      id: 'auc-007',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'BLIND',
      starts_at: addHours(now, -10),
      ends_at: addHours(now, 36),
      final_phase_minutes: null,
      min_increment: null,
      base_amount: 60,
      best_bid: null,
      in_final_phase: null,
      lot: {
        template_id: 'titan-heart',
        item_type: 'LIFE',
        name: 'Corazón de Titán',
        description: 'Otorga una vida adicional y aumenta la salud máxima temporalmente.',
        configuration: {},
      },
    },
    {
      id: 'auc-008',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'VISIBLE',
      starts_at: addHours(now, -1),
      ends_at: addHours(now, 50),
      final_phase_minutes: 30,
      min_increment: 5,
      base_amount: 35,
      best_bid: null, // No bids yet: opening bid allowed at 35!
      in_final_phase: false,
      lot: {
        template_id: 'ancient-tome',
        item_type: 'BOOST_XP',
        name: 'Tomo Milenario de Sabiduría',
        description: 'Multiplica los puntos de experiencia por 1.5 durante 3 horas.',
        configuration: {
          multiplier: 1.5,
          boost_mode: 'TTL',
          duration_minutes: 180,
        },
      },
    },
    {
      id: 'auc-009',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'BLIND',
      starts_at: addHours(now, -14),
      ends_at: addHours(now, 1.8), // Urgent: less than 2 hours!
      final_phase_minutes: null,
      min_increment: null,
      base_amount: 40,
      best_bid: null,
      in_final_phase: null,
      lot: {
        template_id: 'spectral-shield',
        item_type: 'SHIELD',
        name: 'Égida Espectral',
        description: 'Absorbe 1 fallo en cualquier tipo de evaluación.',
        configuration: {
          charges: 1,
          applicable_challenges: 'ALL',
        },
      },
    },
    {
      id: 'auc-010',
      course_id: 'course-1',
      created_by: 'prof-demo',
      status: 'OPEN',
      mode: 'VISIBLE',
      starts_at: addHours(now, -2),
      ends_at: addHours(now, 72),
      final_phase_minutes: 45,
      min_increment: 15,
      base_amount: 100,
      best_bid: 150,
      in_final_phase: false,
      lot: {
        template_id: 'arcane-chest-coins',
        item_type: 'BOOST_COINS',
        name: 'Reliquia del Rey Midas',
        description: 'Triplica las monedas ganadas en la próxima entrega aprobada.',
        configuration: {
          multiplier: 3.0,
          boost_mode: 'PER_EXAM',
          attempts: 1,
        },
      },
    },
  ].map(auction => ({ allow_rebid_after_withdrawal: false, ...auction }));

  // In-memory student's own bids
  const ownBids = new Map([
    [
      'auc-002',
      {
        bid_id: 101,
        auction_id: 'auc-002',
        status: 'ACTIVE',
        amount: 80,
        hold_id: 'hld-001',
        hold_expires_at: addHours(now, 2),
        created_at: addHours(now, -2),
        withdrawn_at: null,
      },
    ],
  ]);

  let userBalance = 250;
  let userReserved = 80;

  // Auctions the student withdrew from when they did not allow a re-bid: tpi-market excludes them.
  const excludedAuctions = new Set();
  // Auctions whose withdrawn bid is still being refunded (re-bid allowed): a bid waits for it.
  const pendingRefunds = new Set();
  // Last withdrawal of each auction, answered again when the student repeats it.
  const withdrawals = new Map();
  /** Delay of the simulated hold release of a withdrawn bid in a re-bid auction. */
  const REFUND_DELAY_MS = 4000;

  const auctionBidProblem = (res, status, slug, title, code, detail, auctionId) =>
    res.status(status).json({
      type: `https://problems.tpi.utn.edu.ar/${slug}`,
      title,
      status,
      detail,
      code,
      params: { auctionId },
    });
  const studentExcluded = (res, auctionId) =>
    auctionBidProblem(
      res,
      403,
      'auction-bid-student-excluded',
      'Forbidden',
      'MARKET_AUCTION_BID_STUDENT_EXCLUDED',
      'No podés ofertar en esta subasta.',
      auctionId,
    );
  const attemptInProgress = (res, auctionId) =>
    auctionBidProblem(
      res,
      409,
      'auction-bid-attempt-in-progress',
      'Conflict',
      'MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS',
      'Ya tenés una oferta pendiente en esta subasta. Esperá a que termine.',
      auctionId,
    );

  // GET open auctions
  app.get('/api/market/courses/:courseId/auctions', (req, res) => {
    res.json(mockAuctions);
  });

  // GET one auction, open or not (the detail page of a student)
  app.get('/api/market/courses/:courseId/auctions/:auctionId/detail', (req, res) => {
    const auction = mockAuctions.find(candidate => candidate.id === req.params.auctionId);
    if (!auction) {
      return res.status(404).json({
        type: 'https://problems.tpi.utn.edu.ar/auction/not-found',
        title: 'Auction Not Found',
        status: 404,
      });
    }
    res.json({ ...auction, result: null });
  });

  // GET ranking of an auction: the full list of a visible one, only the own row of a blind one or of
  // a visible one in its final phase. The other bidders are made up; ties share a position.
  const OTHER_BIDDERS = ['Valentina C.', 'Martina G.', 'Lucas P.', 'Tomás A.', 'Sofía R.'];
  app.get('/api/market/courses/:courseId/auctions/:auctionId/ranking', (req, res) => {
    const { auctionId } = req.params;
    const auction = mockAuctions.find(candidate => candidate.id === auctionId);
    if (!auction) {
      return res.status(404).json({
        type: 'https://problems.tpi.utn.edu.ar/auction/not-found',
        title: 'Auction Not Found',
        status: 404,
      });
    }
    const own = ownBids.get(auctionId);
    const mine = own
      ? { display_name: 'Alumno Tpi', amount: own.amount, placed_at: own.created_at, is_me: true }
      : null;
    if (auction.mode !== 'VISIBLE' || auction.in_final_phase) {
      return res.json({
        mode: auction.mode,
        total_bidders: null,
        my_position: null,
        my_amount: mine?.amount ?? null,
        my_placed_at: mine?.placed_at ?? null,
        missing_to_lead: null,
        entries: mine ? [{ position: null, ...mine }] : [],
      });
    }
    const top = auction.best_bid ?? auction.base_amount;
    const others = OTHER_BIDDERS.map((name, index) => ({
      display_name: name,
      amount: Math.max(1, top - index * auction.min_increment),
      placed_at: addHours(now, -1 - index),
      is_me: false,
    }));
    const sorted = [...others, ...(mine ? [mine] : [])].sort((x, y) => y.amount - x.amount);
    const entries = sorted.map(entry => ({
      position: sorted.findIndex(other => other.amount === entry.amount) + 1,
      ...entry,
    }));
    const me = entries.find(entry => entry.is_me);
    res.json({
      mode: 'VISIBLE',
      total_bidders: entries.length,
      my_position: me?.position ?? null,
      my_amount: me?.amount ?? null,
      my_placed_at: me?.placed_at ?? null,
      missing_to_lead: me && me.position > 1 ? entries[0].amount - me.amount + 1 : null,
      entries,
    });
  });

  // GET student's own bid in an auction
  app.get('/api/market/courses/:courseId/auctions/:auctionId/bids/mine', (req, res) => {
    const { auctionId } = req.params;
    if (excludedAuctions.has(auctionId)) {
      return studentExcluded(res, auctionId);
    }
    const bid = ownBids.get(auctionId);
    if (!bid) {
      return res.status(404).json({
        type: 'https://problems.tpi.utn.edu.ar/auction/own-bid-not-found',
        title: 'Own Bid Not Found',
        status: 404,
        detail: 'The student has no confirmed bid in this auction.',
      });
    }
    res.json(bid);
  });

  // POST place a bid attempt
  app.post('/api/market/courses/:courseId/auctions/:auctionId/bids', (req, res) => {
    const { auctionId } = req.params;
    const { amount } = req.body;
    const numAmount = Number(amount);

    if (excludedAuctions.has(auctionId)) {
      return studentExcluded(res, auctionId);
    }
    if (pendingRefunds.has(auctionId)) {
      return attemptInProgress(res, auctionId);
    }

    const prevBid = ownBids.get(auctionId);
    const prevAmount = prevBid ? prevBid.amount : 0;
    const additionalReserved = numAmount - prevAmount;

    userBalance -= additionalReserved;
    userReserved += additionalReserved;

    const newBid = {
      bid_id: Math.floor(Math.random() * 9000) + 1000,
      auction_id: auctionId,
      status: 'ACTIVE',
      amount: numAmount,
      hold_id: `hld-${Date.now()}`,
      hold_expires_at: addHours(new Date(), 24),
      created_at: new Date().toISOString(),
      withdrawn_at: null,
    };
    ownBids.set(auctionId, newBid);
    // A new live bid is what a later withdrawal acts on, not the earlier one.
    withdrawals.delete(auctionId);

    // Update auction best_bid if visible and not in final phase
    mockAuctions = mockAuctions.map(a => {
      if (a.id === auctionId && a.mode === 'VISIBLE' && !a.in_final_phase) {
        return { ...a, best_bid: Math.max(a.best_bid ?? 0, numAmount) };
      }
      return a;
    });

    res.status(202).json({
      attempt_id: Math.floor(Math.random() * 1000) + 1,
      auction_id: auctionId,
      status: 'PENDING',
      requested_total_amount: numAmount,
      sealed_phase: false,
      created_at: new Date().toISOString(),
    });
  });

  // DELETE withdraw a bid in a blind auction. Like tpi-market, an auction without
  // `allow_rebid_after_withdrawal` excludes the student (403 on bids and bids/mine). One that allows
  // it answers `refund_pending: true` and releases the coins after REFUND_DELAY_MS; a bid sent
  // before that gets the 409 attempt in progress. Repeating the withdrawal of a bid that is already
  // withdrawn answers the same withdrawal again (200), with its current refund state.
  app.delete('/api/market/courses/:courseId/auctions/:auctionId/bids', (req, res) => {
    const { auctionId } = req.params;
    const bid = ownBids.get(auctionId);
    if (!bid && withdrawals.has(auctionId)) {
      return res.json(withdrawals.get(auctionId));
    }
    if (!bid) {
      return res.status(404).json({
        type: 'https://problems.tpi.utn.edu.ar/auction/own-bid-not-found',
        title: 'Bid Not Found',
        status: 404,
      });
    }

    ownBids.delete(auctionId);
    const auction = mockAuctions.find(candidate => candidate.id === auctionId);
    const rebid = auction?.allow_rebid_after_withdrawal === true;
    const releaseHold = () => {
      userBalance += bid.amount;
      userReserved -= bid.amount;
    };
    const withdrawal = {
      bid_id: bid.bid_id,
      auction_id: auctionId,
      status: 'WITHDRAWN',
      amount: bid.amount,
      refund_pending: rebid,
      withdrawn_at: new Date().toISOString(),
    };
    withdrawals.set(auctionId, withdrawal);
    if (rebid) {
      pendingRefunds.add(auctionId);
      setTimeout(() => {
        releaseHold();
        pendingRefunds.delete(auctionId);
        // tpi-market reports the refund as pending while the bid is still WITHDRAWN.
        if (withdrawals.get(auctionId) === withdrawal) {
          withdrawals.set(auctionId, { ...withdrawal, status: 'RELEASED', refund_pending: false });
        }
      }, REFUND_DELAY_MS);
    } else {
      releaseHold();
      excludedAuctions.add(auctionId);
    }

    res.json(withdrawal);
  });

  // Mock course cohorts for student market header
  app.get(['/course/course-cohorts/me', '/api/course/course-cohorts/me'], (req, res) => {
    res.json({
      content: [
        {
          id: 'course-1',
          course_base_name: 'Programación IV',
          name: 'Comisión 2K1',
          status: 'ACTIVE',
        },
      ],
      total_pages: 1,
      total_elements: 1,
    });
  });

  // Mock accounting for student wallet
  app.get(
    [
      '/api/accounting/accounts/me',
      '/accounting/accounts/me',
      '/api/accounting/courses/:courseId/accounts/me',
      '/accounting/courses/:courseId/accounts/me',
    ],
    (req, res) => {
      res.json({
        available_balance: userBalance,
        reserved_balance: userReserved,
        current_lives: 3,
        max_lives: 5,
      });
    },
  );

  app.get(
    [
      '/api/accounting/my-items',
      '/accounting/my-items',
      '/api/accounting/courses/:courseId/accounts/me/items',
      '/accounting/courses/:courseId/accounts/me/items',
      '/api/accounting/courses/:courseId/accounts/me/items/equipped',
      '/accounting/courses/:courseId/accounts/me/items/equipped',
    ],
    (req, res) => {
      res.json({ items: [] });
    },
  );
}
