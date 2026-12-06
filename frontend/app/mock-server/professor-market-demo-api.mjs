/**
 * Demo data of the Mercado (tpi-market + the economy of tpi-accounting) for the professor screens,
 * registered by `professor-demo-api.mjs` under `--professor`. Every course of the demo gets its own
 * catalog, auctions, collective goals, chests, sales and coin/life/item movements, kept in memory so
 * the professor can publish, pause, cancel or close things and see the result until the restart.
 *
 * Shapes follow the market services of the app (`features/marketplace/data-access`,
 * `features/accounting/data-access/staff-economy*`). Answers are camelCase: the case converter of
 * the app leaves those keys as they are.
 */

// Relative to the start of the mock, so countdowns and "due tomorrow" stay meaningful.
const NOW = new Date();
const HOUR = 60 * 60 * 1000;
const at = hours => new Date(NOW.getTime() + hours * HOUR).toISOString();

// Icon colour as tpi-market accepts it: one of the kit's palettes or a free `#rrggbb` tint.
const KIT_VARIANTS = ['default', 'azure', 'amethyst', 'amber', 'emerald', 'crimson'];
const iconVariantOf = value =>
  KIT_VARIANTS.includes(value)
    ? value
    : /^#[0-9a-f]{6}$/i.test(value ?? '')
      ? value.toLowerCase()
      : null;

const pageMeta = (content, size = content.length || 1, number = 0) => ({
  size,
  number,
  totalElements: content.length,
  totalPages: Math.max(1, Math.ceil(content.length / size)),
});
/** Spring `PagedModel`: `{ content, page: { size, number, totalElements, totalPages } }`. */
function springPage(all, req, defaultSize = 20) {
  const size = Number(req.query.size ?? defaultSize) || defaultSize;
  const number = Number(req.query.page ?? 0) || 0;
  const content = all.slice(number * size, number * size + size);
  return {
    content,
    page: {
      size,
      number,
      totalElements: all.length,
      totalPages: Math.max(1, Math.ceil(all.length / size)),
    },
  };
}

const OFFER_SEED = [
  [
    'Escudo de repaso',
    'SHIELD',
    'shield-basic',
    150,
    {
      charges: 2,
      applicableChallenges: 'ALL',
      effectSummary: 'Absorbe hasta 2 fallos (Todos los desafíos)',
    },
    { sold: 34, stock: 60 },
  ],
  [
    'Potenciador de XP por examen',
    'BOOST_XP',
    'boost-xp',
    300,
    {
      multiplier: 1.5,
      boostMode: 'PER_EXAM',
      attempts: 2,
      consumptionRule: 'ALWAYS_CONSUME',
      effectSummary: 'Multiplica XP x1.50 (Válido por 2 intentos)',
    },
    { sold: 21, stock: 40 },
  ],
  [
    'Vida extra',
    'LIFE',
    'life-extra',
    400,
    { livesGranted: 1, effectSummary: 'Restaura +1 vida para desafíos' },
    { sold: 18, stock: null },
  ],
  [
    'Boost de monedas por examen',
    'BOOST_COINS',
    'boost-coins',
    250,
    {
      multiplier: 2,
      boostMode: 'PER_EXAM',
      attempts: 1,
      consumptionRule: 'CONSUME_ON_PASS_ONLY',
      effectSummary: 'Multiplica Monedas x2.00 (Válido por 1 intento)',
    },
    { sold: 12, stock: 30 },
  ],
  [
    'Escudo clásico',
    'SHIELD',
    'shield-basic',
    100,
    {
      charges: 1,
      applicableChallenges: 'ALL',
      effectSummary: 'Absorbe 1 fallo (Todos los desafíos)',
    },
    { sold: 47, stock: null },
  ],
  [
    'Turbo XP 24 h',
    'BOOST_XP',
    'boost-xp-ttl',
    500,
    {
      multiplier: 2,
      boostMode: 'TTL',
      durationMinutes: 1440,
      effectSummary: 'Multiplica XP x2.00 durante 24 h',
    },
    { sold: 6, stock: 15 },
  ],
  [
    'Escudo exprés (pausado)',
    'SHIELD',
    'shield-basic',
    90,
    {
      charges: 1,
      applicableChallenges: 'THEORETICAL_ONLY',
      effectSummary: 'Absorbe 1 fallo (Solo desafíos teóricos)',
    },
    { sold: 9, stock: 25, active: false },
  ],
  [
    'Escudo de invierno (vencido)',
    'SHIELD',
    'shield-basic',
    120,
    {
      charges: 3,
      applicableChallenges: 'ALL',
      effectSummary: 'Absorbe hasta 3 fallos (Todos los desafíos)',
    },
    { sold: 15, stock: 20, expired: true },
  ],
  [
    'Monedassssssssssssssssssssssssssssssss',
    'BOOST_COINS',
    'boost-coins',
    300,
    {
      multiplier: 2,
      boostMode: 'PER_EXAM',
      attempts: 3,
      consumptionRule: 'ALWAYS_CONSUME',
      effectSummary: 'Multiplica Monedas x2.00 (Válido por 3 intentos)',
    },
    { sold: 0, stock: null },
  ],
  [
    'Pack doble vida',
    'LIFE',
    'life-extra',
    700,
    { livesGranted: 2, effectSummary: 'Restaura +2 vidas para desafíos' },
    { sold: 3, stock: 10, endsInHours: 30 },
  ],
  // Robot skins: sold by the platform, no stock, no effect parameters.
  [
    'Robot rojo',
    'ROBOT_SKIN',
    'tpl-skin-robot-red',
    150,
    { effectSummary: 'Skin roja para el robot del IDE' },
    { sold: 12, stock: null, robotSkinId: 'ROBOT_SKIN_RED' },
  ],
  [
    'Robot plateado',
    'ROBOT_SKIN',
    'tpl-skin-robot-silver',
    400,
    { effectSummary: 'Skin plateada para el robot del IDE' },
    { sold: 5, stock: null, robotSkinId: 'ROBOT_SKIN_SILVER' },
  ],
  [
    'Robot dorado',
    'ROBOT_SKIN',
    'tpl-skin-robot-gold',
    900,
    { effectSummary: 'Skin dorada para el robot del IDE' },
    { sold: 2, stock: null, robotSkinId: 'ROBOT_SKIN_GOLD' },
  ],
];

// Skins the demo student already owns (GET /api/market/students/me/robot-skins).
const OWNED_ROBOT_SKINS = ['ROBOT_SKIN_RED'];

const TEMPLATES = [
  {
    templateId: 'shield-basic',
    itemType: 'SHIELD',
    name: 'Escudo',
    description: 'Protege una respuesta incorrecta.',
    defaultCoinPrice: 100,
    parameters: [],
    defaultConfiguration: { charges: 1, applicableChallenges: 'ALL' },
  },
  {
    templateId: 'boost-xp',
    itemType: 'BOOST_XP',
    name: 'Potenciador de XP',
    description: 'Multiplica la XP ganada en los próximos exámenes.',
    defaultCoinPrice: 300,
    parameters: [],
    defaultConfiguration: {
      multiplier: 1.5,
      boostMode: 'PER_EXAM',
      attempts: 1,
      consumptionRule: 'ALWAYS_CONSUME',
    },
  },
  {
    templateId: 'boost-xp-ttl',
    itemType: 'BOOST_XP',
    name: 'Potenciador de XP por tiempo',
    description: 'Multiplica la XP durante un tiempo.',
    defaultCoinPrice: 450,
    parameters: [],
    defaultConfiguration: { multiplier: 2, boostMode: 'TTL', durationMinutes: 1440 },
  },
  {
    templateId: 'boost-coins',
    itemType: 'BOOST_COINS',
    name: 'Potenciador de monedas',
    description: 'Multiplica las monedas ganadas.',
    defaultCoinPrice: 250,
    parameters: [],
    defaultConfiguration: {
      multiplier: 2,
      boostMode: 'PER_EXAM',
      attempts: 1,
      consumptionRule: 'CONSUME_ON_PASS_ONLY',
    },
  },
  {
    templateId: 'life-extra',
    itemType: 'LIFE',
    name: 'Vida extra',
    description: 'Una vida adicional.',
    defaultCoinPrice: 400,
    parameters: [],
    defaultConfiguration: { livesGranted: 1 },
  },
];

function buildMarket(course, courseIndex) {
  const students = course.roster;
  const name = s => `${s.first} ${s.last}`;
  const base = courseIndex * 100;

  const offers = OFFER_SEED.map(
    ([offerName, itemType, templateId, coinPrice, configuration, extra], index) => ({
      id: base + index + 1,
      courseId: course.id,
      templateId,
      itemType,
      robotSkinId: extra.robotSkinId ?? null,
      name: offerName,
      description: `${offerName} para los alumnos de ${course.name}.`,
      coinPrice,
      totalStock: extra.stock,
      availableStock: extra.stock === null ? null : Math.max(0, extra.stock - extra.sold),
      unitsSold: extra.sold,
      limitedStock: extra.stock !== null,
      active: extra.active ?? true,
      publicationExpiresAt: extra.expired
        ? at(-72)
        : extra.endsInHours
          ? at(extra.endsInHours)
          : null,
      publicationDurationMinutes: extra.endsInHours ? 7 * 24 * 60 : null,
      publicationRemainingMinutes: extra.endsInHours ? extra.endsInHours * 60 : null,
      publicationExpiredAt: extra.expired ? at(-72) : null,
      configuration,
      iconShape: (index % 4) + 1,
      // Kit palettes and free tints (`#rrggbb`), as tpi-market stores them.
      iconVariant: ['default', '#e03131', 'emerald', '#f76707', 'amethyst', '#0ca678'][index % 6],
      updatedAt: at(-index * 26 - 3),
    }),
  );

  const lot = (offer, label) => ({
    templateId: offer.templateId,
    itemType: offer.itemType,
    name: label,
    description: offer.description,
    configuration: offer.configuration,
    iconShape: offer.iconShape,
    iconVariant: offer.iconVariant,
  });
  const auctions = [
    {
      id: `auc-${course.id}-1`,
      status: 'OPEN',
      mode: 'VISIBLE',
      lot: lot(offers[1], 'Potenciador XP legendario'),
      startsAt: at(-20),
      endsAt: at(4),
      finalPhaseMinutes: 30,
      minIncrement: 10,
      baseAmount: 100,
      bestBid: 340,
      inFinalPhase: false,
    },
    {
      id: `auc-${course.id}-2`,
      status: 'OPEN',
      mode: 'BLIND',
      lot: lot(offers[2], 'Vida dorada'),
      startsAt: at(-30),
      endsAt: at(0.4),
      finalPhaseMinutes: 60,
      minIncrement: 20,
      baseAmount: 200,
      bestBid: 520,
      inFinalPhase: true,
      allowRebidAfterWithdrawal: true,
    },
    {
      id: `auc-${course.id}-3`,
      status: 'SCHEDULED',
      mode: 'VISIBLE',
      lot: lot(offers[0], 'Escudo triple del parcial'),
      scheduledStartAt: at(26),
      durationMinutes: 2880,
      finalPhaseMinutes: 30,
      minIncrement: 5,
      baseAmount: 80,
      bestBid: null,
    },
    {
      id: `auc-${course.id}-4`,
      status: 'DRAFT',
      mode: 'VISIBLE',
      lot: lot(offers[5], 'Turbo XP de fin de cuatrimestre'),
      durationMinutes: 1440,
      finalPhaseMinutes: 15,
      minIncrement: 10,
      baseAmount: 150,
      bestBid: null,
    },
    {
      id: `auc-${course.id}-5`,
      status: 'CLOSED',
      mode: 'VISIBLE',
      lot: lot(offers[0], 'Escudo del primer parcial'),
      startsAt: at(-240),
      endsAt: at(-192),
      finalPhaseMinutes: 30,
      minIncrement: 10,
      baseAmount: 50,
      bestBid: 410,
    },
    {
      id: `auc-${course.id}-6`,
      status: 'MARKED_DESERTED',
      mode: 'BLIND',
      lot: lot(offers[3], 'Boost de monedas x3'),
      startsAt: at(-400),
      endsAt: at(-352),
      finalPhaseMinutes: 30,
      minIncrement: 10,
      baseAmount: 600,
      bestBid: null,
    },
    {
      id: `auc-${course.id}-7`,
      status: 'CANCELLED',
      mode: 'VISIBLE',
      lot: lot(offers[4], 'Escudo clásico x5'),
      startsAt: at(-500),
      endsAt: at(-452),
      finalPhaseMinutes: 30,
      minIncrement: 10,
      baseAmount: 60,
      bestBid: 90,
    },
  ].map(auction => ({
    courseId: course.id,
    createdBy: 'profesor',
    version: 1,
    sourceCatalogOfferId: null,
    snapshotFrozen: auction.status !== 'DRAFT',
    startsAt: null,
    endsAt: null,
    durationMinutes: 2880,
    scheduledStartAt: null,
    allowRebidAfterWithdrawal: false,
    ...auction,
  }));
  const bidsOf = auction => {
    if (!auction.bestBid) return [];
    const bids = [];
    let amount = auction.bestBid;
    for (let n = 0; n < 18 && amount >= auction.baseAmount; n++) {
      const student = students[(n * 3 + 1) % students.length];
      bids.push({
        bidId: n + 1,
        studentId: student.id,
        displayName: name(student),
        amount,
        placedAt: at(-1 - n * 2.5),
        status:
          n === 0
            ? auction.status === 'CLOSED'
              ? 'WINNING'
              : 'WINNING'
            : n === 3
              ? 'WITHDRAWN'
              : 'REPLACED',
      });
      amount =
        auction.bestBid - Math.round(((auction.bestBid - auction.baseAmount) * (n + 1)) / 18);
    }
    return bids;
  };

  const goal = (
    goalId,
    title,
    status,
    benefitType,
    contributionMode,
    targetAmount,
    confirmedAmount,
    contributorsCount,
    closesInHours,
  ) => ({
    goalId,
    title,
    status,
    benefitType,
    contributionMode,
    targetAmount,
    confirmedAmount,
    progressPercent: Math.round((confirmedAmount / targetAmount) * 100),
    contributorsCount,
    closesAt: at(closesInHours).slice(0, 19),
    remainingSeconds: Math.max(0, closesInHours * 3600),
    // The list carries the reward too, as tpi-market's GoalSummaryDto does.
    ...rewardOf(goalId, title, benefitType, EXTERNAL_ICONS[goalId] ?? null),
  });
  // Sprite the professor picked for some external benefits; the others have none (a trophy shows).
  const EXTERNAL_ICONS = { [base + 1]: 'fire', [base + 3]: 'chest-coins' };
  // What each goal gives: an item (copied from the store) or an external benefit.
  function rewardOf(goalId, title, benefitType, icon = null) {
    if (benefitType !== 'ITEM') {
      return { externalBenefit: { title, description: 'Sábado 10 h, aula 12', icon } };
    }
    const xp = /XP/.test(title);
    return {
      rewardItem: xp
        ? {
            sourceOfferId: 2,
            customName: 'Elixir del TP integrador',
            customDescription: 'Duplica la XP del próximo intento',
            itemType: 'BOOST_XP',
            iconShape: 2,
            iconVariant: '#7048e8',
            configuration: { multiplier: 2, attempts: 1, consumptionRule: 'ALWAYS_CONSUME' },
          }
        : {
            sourceOfferId: 1,
            customName: 'Escudo de repaso',
            customDescription: 'Protege una respuesta incorrecta',
            itemType: 'SHIELD',
            iconShape: 2,
            iconVariant: 'emerald',
            configuration: { charges: 2, applicableChallenges: 'ALL' },
          },
    };
  }
  const goals = [
    goal(
      base + 1,
      'Clase de consulta extra antes del segundo parcial',
      'OPEN',
      'EXTERNAL',
      'FREE',
      600,
      410,
      14,
      50,
    ),
    goal(base + 2, 'Boost de XP para el TP integrador', 'OPEN', 'ITEM', 'FIXED', 500, 460, 23, 6),
    goal(base + 3, 'Pizza para el último parcial', 'DRAFT', 'EXTERNAL', 'FIXED', 400, 0, 0, 96),
    goal(base + 4, 'Escudos para todo el curso', 'FUNDED', 'ITEM', 'FREE', 300, 300, 17, -48),
    goal(
      base + 5,
      'Salida a la empresa de software',
      'CANCELLED',
      'EXTERNAL',
      'FIXED',
      1000,
      120,
      4,
      -96,
    ),
  ];
  const goalDetail = row => {
    return {
      ...row,
      description:
        'Si juntamos las monedas entre todos, el equipo docente cumple el beneficio antes del cierre.',
      ...rewardOf(row.goalId, row.title, row.benefitType, row.externalBenefit?.icon ?? null),
      minContribution: row.contributionMode === 'FREE' ? 10 : null,
      maxPerStudent: row.contributionMode === 'FREE' ? 100 : null,
      fixedAmount: row.contributionMode === 'FIXED' ? 20 : null,
      onFailure: 'REFUND',
      committedAmount: row.confirmedAmount,
      hasContributions: row.contributorsCount > 0,
      publishedAt: row.status === 'DRAFT' ? null : at(-72),
    };
  };
  const contributorsOf = row => {
    const givers = students.slice(0, row.contributorsCount);
    return {
      goalId: row.goalId,
      contributionMode: row.contributionMode,
      contributors: givers.map((s, n) => ({
        studentId: s.id,
        displayName: name(s),
        status: row.status === 'FUNDED' ? 'CHARGED' : 'HELD',
        confirmedAmount: Math.max(
          10,
          Math.round(row.confirmedAmount / Math.max(1, row.contributorsCount)) + ((n % 3) - 1) * 5,
        ),
      })),
      nonContributors: students
        .slice(row.contributorsCount)
        .map(s => ({ studentId: s.id, displayName: name(s) })),
      nonContributorsAvailable: true,
    };
  };

  const prize = (prizeId, position, rarity, offer, probability, extra = {}) => ({
    prizeId,
    rewardKind: 'ITEM',
    position,
    rarity,
    suggestedRarity: rarity,
    probability,
    sourceOfferId: offer.id,
    itemValue: offer.coinPrice,
    itemType: offer.itemType,
    name: offer.name,
    description: offer.description,
    ...offer.configuration,
    iconShape: offer.iconShape,
    iconVariant: offer.iconVariant,
    ...extra,
  });
  const chest = (chestId, chestName, status, coinPrice, prizes, warnings = []) => ({
    chestId,
    courseId: course.id,
    name: chestName,
    description: `Cofre sorpresa de ${course.name}.`,
    coinPrice,
    status,
    showProbabilities: true,
    rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
    purchaseLimit: { maxPerStudent: 2, period: 'WEEK' },
    iconShape: 1,
    iconVariant: status === 'PUBLISHED' ? 'gold' : 'blue',
    prizes,
    warnings,
    createdAt: at(-300),
    updatedAt: at(-30),
    version: 1,
  });
  const chests = [
    chest(base + 1, 'Cofre del parcial', 'PUBLISHED', 200, [
      prize(1, 1, 'COMMON', offers[4], 60),
      prize(2, 2, 'RARE', offers[0], 25),
      prize(3, 3, 'EPIC', offers[1], 12),
      prize(4, 4, 'LEGENDARY', offers[2], 3),
    ]),
    chest(base + 2, 'Cofre de monedas', 'PUBLISHED', 120, [
      {
        ...prize(5, 1, 'COMMON', offers[4], 70),
        rewardKind: 'COINS',
        coinAmount: 60,
        name: '60 monedas',
      },
      {
        ...prize(6, 2, 'RARE', offers[4], 30),
        rewardKind: 'COINS',
        coinAmount: 250,
        name: '250 monedas',
      },
      // An XP prize (DEC-033): no offer, no coin value and no suggested rarity.
      {
        ...prize(10, 3, 'EPIC', offers[4], 12),
        rewardKind: 'XP',
        xpAmount: 500,
        sourceOfferId: null,
        itemValue: null,
        suggestedRarity: null,
        itemType: null,
        name: '500 XP',
      },
    ]),
    chest(
      base + 3,
      'Cofre legendario',
      'DRAFT',
      600,
      [prize(7, 1, 'EPIC', offers[5], 80), prize(8, 2, 'LEGENDARY', offers[8], 20)],
      [
        {
          code: 'AVERAGE_RETURN_ABOVE_PRICE',
          message: 'El valor promedio de los premios supera el precio del cofre.',
          prizePosition: null,
          rarity: null,
        },
      ],
    ),
    chest(base + 4, 'Cofre de invierno', 'DEACTIVATED', 150, [
      prize(9, 1, 'COMMON', offers[7], 100),
    ]),
  ];

  // Sales and the economy movements they leave, newest first.
  const sales = [];
  const movements = [];
  let saleN = 0;
  for (let n = 0; n < 60; n++) {
    const student = students[(n * 7) % students.length];
    const offer = offers[(n * 5) % 6];
    const hoursAgo = n * 5 + 1;
    const orderRef = `ord-${course.id}-${++saleN}`;
    const isChest = n % 9 === 4;
    sales.push({
      orderRef,
      orderKind: isChest ? 'CHEST' : 'DIRECT',
      itemName: isChest ? chests[0].name : offer.name,
      units: 1,
      coins: isChest ? chests[0].coinPrice : offer.coinPrice,
      studentId: student.id,
      soldAt: at(-hoursAgo),
    });
    movements.push({
      resource: 'COINS',
      studentId: student.id,
      coins: {
        id: `mov-c-${n}`,
        amount: -(isChest ? chests[0].coinPrice : offer.coinPrice),
        balanceAfter: 120 + ((n * 37) % 600),
        movementType: 'DIRECT_PURCHASE_DEBIT',
        sourceReferenceId: orderRef,
        description: isChest ? chests[0].name : offer.name,
        createdDatetime: at(-hoursAgo),
        reversionOfId: null,
        reversedByEntryId: null,
      },
      lives: null,
      item: null,
      requestedByRole: null,
    });
    movements.push({
      resource: 'ITEMS',
      studentId: student.id,
      coins: null,
      lives: null,
      item: {
        id: `mov-i-${n}`,
        itemInstanceId: `inst-${n}`,
        itemName: offer.name,
        itemType: offer.itemType,
        movementType: 'ACQUIRED',
        remainingUsesAfter: 1,
        maxCharges: 1,
        challengeId: null,
        orderId: orderRef,
        createdDatetime: at(-hoursAgo),
      },
      requestedByRole: null,
    });
    if (n % 2 === 0) {
      movements.push({
        resource: 'COINS',
        studentId: students[(n * 3) % students.length].id,
        coins: {
          id: `mov-e-${n}`,
          amount: 40 + (n % 5) * 20,
          balanceAfter: 300 + n * 3,
          movementType: 'CHALLENGE_CREDIT',
          sourceReferenceId: `challenge-${n}`,
          description: 'Desafío aprobado',
          createdDatetime: at(-hoursAgo - 2),
          reversionOfId: null,
          reversedByEntryId: null,
        },
        lives: null,
        item: null,
        requestedByRole: null,
      });
    }
    if (n % 6 === 3) {
      movements.push({
        resource: 'LIVES',
        studentId: students[(n * 11) % students.length].id,
        coins: null,
        lives: {
          id: `mov-l-${n}`,
          quantity: -1,
          livesAfter: 2,
          movementType: 'CHALLENGE_DEDUCT',
          sourceReferenceId: `challenge-${n}`,
          description: 'Desafío desaprobado',
          createdDatetime: at(-hoursAgo - 3),
          reversionOfId: null,
          reversedByEntryId: null,
        },
        item: null,
        requestedByRole: null,
      });
    }
  }

  return { offers, auctions, bidsOf, goals, goalDetail, contributorsOf, chests, sales, movements };
}

export function registerProfessorMarketDemo(app, { requireSession, courses }) {
  const markets = new Map(courses.map((course, index) => [course.id, buildMarket(course, index)]));
  const route = handler => (req, res, next) => {
    const market = markets.get(req.params.courseId);
    if (!market) return next();
    const user = requireSession(req, res);
    if (user) handler(req, res, market, user);
  };
  const notFound = (res, detail) =>
    res.status(404).json({ status: 404, title: 'Not Found', detail });
  const M = '/api/market/courses/:courseId';

  // --- Catalog -----------------------------------------------------------------------------------
  const offerStatus = offer =>
    offer.publicationExpiredAt ||
    (offer.publicationExpiresAt && new Date(offer.publicationExpiresAt) < NOW)
      ? 'EXPIRED'
      : offer.active
        ? 'ACTIVE'
        : 'INACTIVE';
  const STATUS_ORDER = { ACTIVE: 0, INACTIVE: 1, EXPIRED: 2 };
  const SORTS = {
    recent: (a, b) => (b.updatedAt ?? '').localeCompare(a.updatedAt ?? ''),
    sold: (a, b) => b.unitsSold - a.unitsSold,
    price_asc: (a, b) => a.coinPrice - b.coinPrice,
    price_desc: (a, b) => b.coinPrice - a.coinPrice,
    name: (a, b) => a.name.localeCompare(b.name, 'es'),
  };
  app.get(
    `${M}/catalog/manage`,
    route((req, res, market) => {
      const type = req.query.item_type ?? req.query.itemType;
      const status = req.query.status ?? 'ALL';
      const q = String(req.query.q ?? '')
        .trim()
        .toLowerCase();
      const list = market.offers
        .filter(o => !type || o.itemType === type)
        .filter(o => status === 'ALL' || offerStatus(o) === status)
        .filter(o => !q || o.name.toLowerCase().includes(q))
        // As tpi-market does: always grouped as active, paused, expired, and sorted within each group.
        .sort((x, y) => {
          const group = STATUS_ORDER[offerStatus(x)] - STATUS_ORDER[offerStatus(y)];
          return group !== 0 ? group : (SORTS[req.query.sort] ?? SORTS.recent)(x, y);
        });
      res.json(springPage(list, req, 20));
    }),
  );
  app.get(
    `${M}/catalog/manage/:offerId`,
    route((req, res, market) => {
      const offer = market.offers.find(o => String(o.id) === req.params.offerId);
      return offer ? res.json(offer) : notFound(res, 'Oferta inexistente');
    }),
  );
  app.post(
    `${M}/catalog/manage`,
    route((req, res, market) => {
      const body = req.body ?? {};
      const template =
        TEMPLATES.find(t => t.templateId === (body.template_id ?? body.templateId)) ?? TEMPLATES[0];
      const offer = {
        ...market.offers[0],
        id: Math.max(...market.offers.map(o => o.id)) + 1,
        templateId: template.templateId,
        itemType: template.itemType,
        name: body.custom_name ?? body.name ?? template.name,
        description: body.custom_description ?? body.description ?? template.description,
        coinPrice: body.coin_price ?? body.coinPrice ?? template.defaultCoinPrice,
        configuration: template.defaultConfiguration,
        iconShape: body.icon_shape ?? body.iconShape ?? 1,
        iconVariant: iconVariantOf(body.icon_variant ?? body.iconVariant) ?? 'default',
        unitsSold: 0,
        active: true,
        publicationExpiresAt: null,
        publicationExpiredAt: null,
        updatedAt: new Date().toISOString(),
      };
      market.offers.unshift(offer);
      res.status(201).json(offer);
    }),
  );
  app.patch(
    `${M}/catalog/manage/:offerId`,
    route((req, res, market) => {
      const offer = market.offers.find(o => String(o.id) === req.params.offerId);
      if (!offer) return notFound(res, 'Oferta inexistente');
      const body = req.body ?? {};
      if (typeof body.active === 'boolean') offer.active = body.active;
      if (body.coin_price ?? body.coinPrice) offer.coinPrice = body.coin_price ?? body.coinPrice;
      if (body.custom_name ?? body.name) offer.name = body.custom_name ?? body.name;
      if (body.icon_shape ?? body.iconShape) offer.iconShape = body.icon_shape ?? body.iconShape;
      const variant = iconVariantOf(body.icon_variant ?? body.iconVariant);
      if (variant) offer.iconVariant = variant;
      offer.updatedAt = new Date().toISOString();
      res.json(offer);
    }),
  );
  app.get('/api/market/templates', (req, res) => {
    if (requireSession(req, res)) res.json(TEMPLATES);
  });
  app.get('/api/market/courses/catalog/summary', (req, res) => {
    if (!requireSession(req, res)) return;
    const ids = String(req.query.courseIds ?? req.query.course_ids ?? '')
      .split(',')
      .filter(Boolean);
    res.json(
      ids
        .filter(id => markets.has(id))
        .map(id => {
          const offers = markets.get(id).offers;
          return {
            courseId: id,
            activeOffers: offers.filter(o => offerStatus(o) === 'ACTIVE').length,
            inactiveOffers: offers.filter(o => offerStatus(o) !== 'ACTIVE').length,
            lastUpdatedAt:
              offers
                .map(o => o.updatedAt)
                .sort()
                .at(-1) ?? null,
          };
        }),
    );
  });
  app.get('/api/market/students/me/robot-skins', (req, res) =>
    res.json({ owned: OWNED_ROBOT_SKINS }),
  );
  app.get(
    `${M}/catalog`,
    route((req, res, market) => res.json(market.offers.filter(o => offerStatus(o) === 'ACTIVE'))),
  );

  // --- Sales -------------------------------------------------------------------------------------
  app.get(
    `${M}/sales/summary`,
    route((req, res, market) =>
      res.json({
        totalCoinsSpent: market.sales.reduce((sum, s) => sum + s.coins, 0),
        totalUnitsSold: market.sales.length,
        totalOrders: market.sales.length,
      }),
    ),
  );
  app.get(
    `${M}/sales/history`,
    route((req, res, market) => res.json(springPage(market.sales, req, 100))),
  );

  // --- Auctions ----------------------------------------------------------------------------------
  const LIVE = [
    'OPEN',
    'EVALUATING_WINNER',
    'CREDITING_ITEM',
    'CONFIRMING_LEDGER',
    'RELEASING_LOSERS',
  ];
  const ENDED = ['CLOSED', 'CANCELLED', 'MARKED_DESERTED', 'FAILED_SETTLEMENT'];
  app.get(
    `${M}/auctions`,
    route((req, res, market) => res.json(market.auctions.filter(a => LIVE.includes(a.status)))),
  );
  app.get(
    `${M}/auctions/drafts`,
    route((req, res, market) => {
      const wanted = req.query.status
        ? String(req.query.status).split(',')
        : ['DRAFT', 'SCHEDULED'];
      res.json(
        springPage(
          market.auctions.filter(a => wanted.includes(a.status)),
          req,
          20,
        ),
      );
    }),
  );
  app.get(
    `${M}/auctions/history`,
    route((req, res, market) =>
      res.json(
        springPage(
          market.auctions.filter(a => ENDED.includes(a.status)),
          req,
          20,
        ),
      ),
    ),
  );
  // Every auction of the course for staff, as tpi-market's `/auctions/manage`: filtered by status
  // group, mode and name, ordered and paged by the server.
  const STATUS_GROUPS = {
    OPEN: LIVE,
    SCHEDULED: ['SCHEDULED'],
    DRAFT: ['DRAFT'],
    ENDED: ['CLOSED', 'MARKED_DESERTED', 'FAILED_SETTLEMENT'],
    CANCELLED: ['CANCELLED'],
  };
  // Live and scheduled ones by their next moment, then drafts, then the ended ones, latest first.
  const nextMoment = a => a.endsAt ?? a.scheduledStartAt ?? a.startsAt ?? '9999';
  const sortGroup = a =>
    LIVE.includes(a.status) ? 0 : a.status === 'SCHEDULED' ? 1 : a.status === 'DRAFT' ? 2 : 3;
  const AUCTION_SORTS = {
    schedule: (a, b) =>
      sortGroup(a) - sortGroup(b) ||
      (sortGroup(a) === 3
        ? nextMoment(b).localeCompare(nextMoment(a))
        : nextMoment(a).localeCompare(nextMoment(b))),
    updated_desc: (a, b) => (b.updatedAt ?? '').localeCompare(a.updatedAt ?? ''),
    created_desc: (a, b) => (b.createdAt ?? '').localeCompare(a.createdAt ?? ''),
  };
  app.get(
    `${M}/auctions/manage`,
    route((req, res, market) => {
      const statuses = STATUS_GROUPS[req.query.status];
      const term = String(req.query.q ?? '')
        .trim()
        .toLowerCase();
      const list = market.auctions
        .filter(a => !statuses || statuses.includes(a.status))
        .filter(a => !req.query.mode || a.mode === req.query.mode)
        .filter(a => !term || (a.lot?.name ?? '').toLowerCase().includes(term))
        .sort(AUCTION_SORTS[req.query.sort] ?? AUCTION_SORTS.schedule);
      res.json(springPage(list, req, 20));
    }),
  );
  const auctionRoute = handler =>
    route((req, res, market, user) => {
      const auction = market.auctions.find(a => a.id === req.params.auctionId);
      return auction
        ? handler(req, res, auction, market, user)
        : notFound(res, 'Subasta inexistente');
    });
  app.get(
    `${M}/auctions/:auctionId`,
    auctionRoute((req, res, auction) => res.json(auction)),
  );
  app.get(
    `${M}/auctions/:auctionId/detail`,
    auctionRoute((req, res, auction, market) => {
      const winner = auction.status === 'CLOSED' ? market.bidsOf(auction)[0] : null;
      res.json({
        ...auction,
        result: winner
          ? {
              winnerStudentId: winner.studentId,
              winnerDisplayName: winner.displayName,
              winningAmount: winner.amount,
            }
          : null,
      });
    }),
  );
  app.get(
    `${M}/auctions/:auctionId/bids`,
    auctionRoute((req, res, auction, market) =>
      res.json(springPage(market.bidsOf(auction), req, 20)),
    ),
  );
  const transition = (status, patch = () => ({})) =>
    auctionRoute((req, res, auction) => {
      Object.assign(auction, { status, version: auction.version + 1 }, patch(req, auction));
      res.json(auction);
    });
  app.post(`${M}/auctions/:auctionId/cancel`, transition('CANCELLED'));
  app.post(
    `${M}/auctions/:auctionId/close`,
    transition('CLOSED', () => ({ endsAt: new Date().toISOString() })),
  );
  app.post(
    `${M}/auctions/:auctionId/open`,
    transition('OPEN', (req, auction) => ({
      startsAt: new Date().toISOString(),
      endsAt: new Date(Date.now() + (auction.durationMinutes ?? 1440) * 60000).toISOString(),
    })),
  );
  app.post(
    `${M}/auctions/:auctionId/schedule`,
    transition('SCHEDULED', req => ({
      scheduledStartAt: req.body?.scheduled_start_at ?? req.body?.scheduledStartAt,
    })),
  );
  app.patch(
    `${M}/auctions/:auctionId`,
    auctionRoute((req, res, auction) => {
      const body = req.body ?? {};
      for (const [wire, key] of [
        ['base_amount', 'baseAmount'],
        ['min_increment', 'minIncrement'],
        ['duration_minutes', 'durationMinutes'],
        ['final_phase_minutes', 'finalPhaseMinutes'],
        ['mode', 'mode'],
      ]) {
        if (body[wire] !== undefined) auction[key] = body[wire];
      }
      // Merge patch: null resets the re-bid option to false.
      if (body.allow_rebid_after_withdrawal !== undefined) {
        auction.allowRebidAfterWithdrawal = body.allow_rebid_after_withdrawal === true;
      }
      auction.version += 1;
      res.json(auction);
    }),
  );
  app.delete(
    `${M}/auctions/:auctionId`,
    route((req, res, market) => {
      market.auctions = market.auctions.filter(a => a.id !== req.params.auctionId);
      res.status(204).end();
    }),
  );
  app.post(
    `${M}/auctions`,
    route((req, res, market) => {
      const body = req.body ?? {};
      const auction = {
        ...market.auctions[3],
        id: `auc-${req.params.courseId}-${Date.now()}`,
        status: 'DRAFT',
        mode: body.mode ?? 'VISIBLE',
        baseAmount: body.base_amount ?? 100,
        minIncrement: body.min_increment ?? 10,
        durationMinutes: body.duration_minutes ?? 1440,
        bestBid: null,
        allowRebidAfterWithdrawal: body.allow_rebid_after_withdrawal === true,
        version: 1,
      };
      market.auctions.unshift(auction);
      res.status(201).json(auction);
    }),
  );

  // --- Collective goals --------------------------------------------------------------------------
  const goalRoute = handler =>
    route((req, res, market) => {
      const row = market.goals.find(g => String(g.goalId) === req.params.goalId);
      return row ? handler(req, res, row, market) : notFound(res, 'Meta inexistente');
    });
  app.get(
    `${M}/goals`,
    route((req, res, market) => {
      const status = req.query.status;
      const term = String(req.query.q ?? '')
        .trim()
        .toLowerCase();
      // The finished ones (shown in grey) go last, as the store does with paused offers; the order
      // of the rest is kept. TODO(backend): tpi-market still orders goals only by creation.
      const OVER = ['CANCELLED', 'FAILED', 'FORFEITING', 'SETTLING'];
      const list = market.goals
        .filter(g => !status || g.status === status)
        .filter(g => !req.query.benefit_type || g.benefitType === req.query.benefit_type)
        .filter(g => !term || g.title.toLowerCase().includes(term))
        .map((g, index) => ({ g, index }))
        .sort((a, b) => OVER.includes(a.g.status) - OVER.includes(b.g.status) || a.index - b.index)
        .map(({ g }) => g);
      res.json(springPage(list, req, 12));
    }),
  );
  app.get(
    `${M}/goals/:goalId`,
    goalRoute((req, res, row, market) => res.json(market.goalDetail(row))),
  );
  app.get(
    `${M}/goals/:goalId/contributors`,
    goalRoute((req, res, row, market) => res.json(market.contributorsOf(row))),
  );
  app.post(
    `${M}/goals/:goalId/publish`,
    goalRoute((req, res, row, market) => {
      row.status = 'OPEN';
      res.json(market.goalDetail(row));
    }),
  );
  app.post(
    `${M}/goals/:goalId/cancel`,
    goalRoute((req, res, row, market) => {
      row.status = 'CANCELLED';
      res.json(market.goalDetail(row));
    }),
  );
  app.delete(
    `${M}/goals/:goalId`,
    route((req, res, market) => {
      market.goals = market.goals.filter(g => String(g.goalId) !== req.params.goalId);
      res.status(204).end();
    }),
  );
  app.patch(
    `${M}/goals/:goalId`,
    goalRoute((req, res, row, market) => {
      if (req.body?.title) row.title = req.body.title;
      if (req.body?.external_benefit && row.externalBenefit) {
        row.externalBenefit = {
          ...row.externalBenefit,
          icon: req.body.external_benefit.icon ?? null,
        };
      }
      res.json(market.goalDetail(row));
    }),
  );
  app.post(
    `${M}/goals`,
    route((req, res, market) => {
      const body = req.body ?? {};
      const row = {
        ...market.goals[2],
        goalId: Math.max(...market.goals.map(g => g.goalId)) + 1,
        title: body.title ?? 'Nueva meta',
        status: 'DRAFT',
        targetAmount: body.target_amount ?? 500,
        confirmedAmount: 0,
        progressPercent: 0,
        contributorsCount: 0,
        // An external benefit replaces whatever reward the copied goal had: no item rides along.
        ...(body.external_benefit
          ? {
              benefitType: 'EXTERNAL',
              rewardItem: undefined,
              externalBenefit: {
                title: body.external_benefit.title ?? body.title ?? 'Nueva meta',
                icon: body.external_benefit.icon ?? null,
              },
            }
          : {}),
      };
      market.goals.unshift(row);
      res.status(201).json(market.goalDetail(row));
    }),
  );

  // --- Chests ------------------------------------------------------------------------------------
  const chestRoute = handler =>
    route((req, res, market) => {
      const found = market.chests.find(c => String(c.chestId) === req.params.chestId);
      return found ? handler(req, res, found, market) : notFound(res, 'Cofre inexistente');
    });
  app.get(
    `${M}/chests`,
    route((req, res, market) => {
      const search = String(req.query.search ?? '')
        .trim()
        .toLowerCase();
      res.json(
        springPage(
          market.chests.filter(c => !search || c.name.toLowerCase().includes(search)),
          req,
          20,
        ),
      );
    }),
  );
  app.get(
    `${M}/chests/:chestId`,
    chestRoute((req, res, found) => res.json(found)),
  );
  app.post(
    `${M}/chests/:chestId/publish`,
    chestRoute((req, res, found) => {
      Object.assign(found, { status: 'PUBLISHED', version: found.version + 1 });
      res.json(found);
    }),
  );
  app.post(
    `${M}/chests/:chestId/deactivate`,
    chestRoute((req, res, found) => {
      Object.assign(found, { status: 'DEACTIVATED', version: found.version + 1 });
      res.json(found);
    }),
  );

  // --- Economy of the course (tpi-accounting) -----------------------------------------------------
  const A = '/api/accounting/courses/:courseId/economy';
  app.get(
    `${A}/summary`,
    route((req, res, market) => {
      const spent = market.sales.reduce((sum, s) => sum + s.coins, 0);
      res.json({
        coins: {
          inCirculation: 18420,
          earned: 18420 + spent,
          spent,
          reserved: 860,
          averagePerStudent: 640,
        },
        lives: { lostTotal: 37, averagePerStudent: 3.4, studentsWithoutLives: 2 },
        items: { available: 41, equipped: 9, reserved: 3, consumed: 22, revoked: 1 },
      });
    }),
  );
  app.get(
    `${A}/movements`,
    route((req, res, market) => {
      const resource = req.query.resource;
      const wantedStudents = [].concat(req.query.student_id ?? []);
      const types = [].concat(req.query.movement_type ?? []).flatMap(t => String(t).split(','));
      const list = market.movements
        .filter(m => !resource || String(resource).split(',').includes(m.resource))
        .filter(m => !types.length || types.includes((m.coins ?? m.lives ?? m.item)?.movementType))
        .filter(m => wantedStudents.length === 0 || wantedStudents.includes(m.studentId));
      const size = Number(req.query.size ?? 50) || 50;
      const page = Number(req.query.page ?? 0) || 0;
      res.json({
        content: list.slice(page * size, page * size + size),
        page,
        size,
        totalElements: list.length,
        totalPages: Math.max(1, Math.ceil(list.length / size)),
      });
    }),
  );
}

export { pageMeta };
