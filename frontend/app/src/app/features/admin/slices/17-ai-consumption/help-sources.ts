import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { AI_CONSUMPTION_HELP_TOPICS } from './help-topics';

/** Contract of the consumption answers: every one carries the `estimated` mark. */
const MODELS =
  '2026-PIV-TPI-FE@76a79545a:src/app/features/admin/slices/17-ai-consumption/data-access/ai-consumption.models.ts (L110, L139-141)';

/** Notice the screens showed before the help: costs come from tokens and a price table. */
const ESTIMATED_NOTE =
  '2026-PIV-TPI-FE@76a79545a:src/app/features/admin/slices/17-ai-consumption/ui/estimated-amounts-note/estimated-amounts-note.component.ts (L7-10)';

/** The note that the amounts are estimated and may differ from the invoice keeps the words of Luciano Paz. */
const ESTIMATED_OWNER = 'defined by the module team (Backoffice), 2026-10-20';

/** The definitions of the providers and domains screens were written and approved here. */
const SCREENS_OWNER = 'defined by the module team (Backoffice), 2026-10-22';

/** The definitions of the courses and professors screen were written and approved here. */
const COURSES_OWNER =
  'defined by the module team, reviewed and approved by the module team (Backoffice), 2026-10-24';

/** Contract of the llm-service at the commit the providers and domains definitions were read. */
const CURRENT_CONTRACT = 'tpi-llm@81dedd07:docs/contracts/llm-service.openapi.yaml';

/** Closed list of the domains of an AI call, with the platform and the unattributed ones. */
const AI_CALL_DOMAIN =
  'tpi-llm@81dedd07:app/src/main/java/ar/edu/utn/frc/tup/piv/llm/domain/ai/AiCallDomain.java';

/** Errors of a domain: the calls whose outcome is not OK or VALID. */
const CURRENT_QUERIES =
  'tpi-llm@81dedd07:app/src/main/java/ar/edu/utn/frc/tup/piv/llm/adapter/out/persistence/AiConsumptionRepository.java';

/** Funds of a provider: declaring them sets the current total, it does not add to it. */
const CURRENT_FUNDS_SERVICE =
  'tpi-llm@81dedd07:app/src/main/java/ar/edu/utn/frc/tup/piv/llm/application/service/AiProviderFundsService.java';

/**
 * Balance per key (4.17.0): a key carries its balance, a correction fixes it and a top-up adds to
 * it, and a provider is the sum of its keys. Asked by the Backoffice on 2026-10-23.
 */
const KEY_FUNDS_CONTRACT =
  'tpi-llm@42dab3dc5:docs/contracts/llm-service.openapi.yaml (Cambios de la 4.17.0)';

/** Screens of providers and domains, at the commit the definitions were checked against. */
const CURRENT_SLICE = '2026-PIV-TPI-FE@76a79545a:src/app/features/admin';

/** The definitions of the month summary were written and approved by the owner of that screen. */
const SUMMARY_OWNER = 'defined by the module team (Backoffice), 2026-10-22';

/** Contract of the llm-service (Servicio de LLM / Inteligencia Artificial) for the consumption endpoints, at the commit it was read. */
const CONTRACT = 'tpi-llm@edb705d9b:docs/contracts/llm-service.openapi.yaml';

/** Slice of the screens, at the commit the definitions were checked against. */
const SLICE = '2026-PIV-TPI-FE@6396c24bc:src/app/features/admin/slices/17-ai-consumption';

/** Page of the month summary: the month selector and the filters it sends. */
const SUMMARY_PAGE = `${SLICE}/pages/ai-consumption-summary/ai-consumption-summary.component.ts`;

/** Helpers of the month: which months are offered and how the service is asked for one. */
const SUMMARY_MONTH = `${SLICE}/data-access/summary-month.ts`;

/** Block with the figures of the month: cost, calls, tokens, ceiling and projection. */
const MONTH_METRICS = `${SLICE}/ui/month-metrics/month-metrics.component.ts`;

/** Thresholds of the ceiling semaphore, decided by the Backoffice. */
const CEILING_LEVEL = `${SLICE}/data-access/ceiling-level.ts`;

/** Block with the funded, consumed and remaining amounts of the providers. */
const FUNDS_BALANCE = `${SLICE}/ui/funds-balance/funds-balance.component.ts`;

/** Code of the llm-service (Servicio de LLM / Inteligencia Artificial), at the commit it was read. */
const LLM = 'tpi-llm@edb705d9b:app/src/main';

/** Month summary: the ceiling is only read here, to measure the cost of the month against it. */
const CEILING_SERVICE = `${LLM}/java/ar/edu/utn/frc/tup/piv/llm/application/service/AiConsumptionService.java`;

/** Balance of the providers: funded is the last declared total, zero while none was declared. */
const FUNDS_SERVICE = `${LLM}/java/ar/edu/utn/frc/tup/piv/llm/application/service/AiProviderFundsService.java`;

/** Consumed by provider: the whole history, with no dates, leaving out the courses without AI. */
const CONSUMPTION_QUERIES = `${LLM}/java/ar/edu/utn/frc/tup/piv/llm/adapter/out/persistence/AiConsumptionRepository.java`;

/** Configuration of the ceiling: the amount the summary measures the spending against. */
const LLM_CONFIG = `${LLM}/resources/application.yml`;

/** The definitions of the "Systems" tab were written and approved here. */
const SYSTEMS_OWNER = 'defined by the module team (Backoffice), 2026-10-23';

/** Code of the llm-service at the commit the "Systems" definitions were read. */
const SYSTEMS_LLM = 'tpi-llm@cd1a9a6a:app/src/main/java/ar/edu/utn/frc/tup/piv/llm';

/** Commit of the "Systems" tab, where the screen the definitions describe lives. */
const SYSTEMS_SLICE = '2026-PIV-TPI-FE@357c69334:src/app/features/admin/slices/17-ai-consumption';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `AI_CONSUMPTION_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
/** Contract of the course credits (CREDITS_V1) of the llm-service, at the commit it was read. */
const CREDITS_CONTRACT = 'tpi-llm@876c06d53:docs/contracts/equipos/creditos-estudiantes.md';

/** OpenAPI of the course credit summary (ProfessorCreditSummary, read by ADMIN for any course). */
const CREDITS_OPENAPI = 'tpi-llm@876c06d53:docs/contracts/llm-service.openapi.yaml';

/** The definitions of the course credits screen, approved by the Servicio de LLM / Inteligencia Artificial developer. */
const CREDITS_OWNER = 'defined and approved by the module team (Servicio de LLM / Inteligencia Artificial, llm-service), 2026-10-26';

export const AI_CONSUMPTION_HELP_SOURCES: Readonly<
  Record<keyof typeof AI_CONSUMPTION_HELP_TOPICS, HelpSources>
> = {
  balanceByProvider: [
    KEY_FUNDS_CONTRACT,
    'tpi-llm@42dab3dc5:app/src/main/java/ar/edu/utn/frc/tup/piv/llm/application/service/AiCredentialFundsService.java',
    `${CURRENT_CONTRACT} (L184-190, L2497-2504, L6172-6179)`,
    `${CURRENT_SLICE}/slices/17-ai-consumption/pages/consumption-providers-page/consumption-providers-page.component.ts (L93-94, L460)`,
    `${CURRENT_FUNDS_SERVICE} (L97-102, L126-128)`,
    MODELS,
    ESTIMATED_NOTE,
    ESTIMATED_OWNER,
    SCREENS_OWNER,
  ],
  courseUsage: [
    '2026-PIV-TPI-FE@8530d1ff4:src/app/features/admin/slices/17-ai-consumption/pages/ai-consumption-users-page/ai-consumption-users-page.component.ts',
    MODELS,
    ESTIMATED_NOTE,
    ESTIMATED_OWNER,
    COURSES_OWNER,
  ],
  domainUsage: [
    `${AI_CALL_DOMAIN} (L5-30)`,
    `${CURRENT_CONTRACT} (L4215-4217, L6198-6207)`,
    `${CURRENT_QUERIES} (L40, L84-92)`,
    `${CURRENT_SLICE}/slices/17-ai-consumption/pages/domains-ranking-page/domains-ranking-page.component.ts (L172-176, L187)`,
    `${CURRENT_SLICE}/utils/date-range.util.ts (L27-31)`,
    MODELS,
    ESTIMATED_NOTE,
    ESTIMATED_OWNER,
    SCREENS_OWNER,
  ],
  monthSummary: [
    `${CONTRACT} (L47-48, L1680-1682)`,
    `${SUMMARY_PAGE} (L27-30)`,
    `${SUMMARY_MONTH} (L4-6, L12-13, L53-57)`,
    SUMMARY_OWNER,
  ],
  // The meaning of the tokens is not in any document: it is the person's definition.
  monthMetrics: [`${CONTRACT} (L1681-1683)`, `${MONTH_METRICS} (L13-16, L48)`, SUMMARY_OWNER],
  ceilingUsage: [
    `${CONTRACT} (L1683, L3054)`,
    `${CEILING_LEVEL} (L7-26, L43-60)`,
    `${CEILING_SERVICE} (L39-48, L57-70)`,
    `${LLM_CONFIG} (L62-63)`,
    SUMMARY_OWNER,
  ],
  providersBalance: [
    `${CONTRACT} (L1683-1684, L1698-1699)`,
    `${FUNDS_BALANCE} (L12-19, L64)`,
    `${FUNDS_SERVICE} (L85-95, L126-129)`,
    `${CONSUMPTION_QUERIES} (L160-166)`,
    SUMMARY_OWNER,
  ],
  creditsBalance: [
    `${CREDITS_CONTRACT} (Resumen: campos y ecuaciones)`,
    CREDITS_OPENAPI,
    CREDITS_OWNER,
  ],
  creditsCourse: [
    'GUIA_PRODUCTO_CREDITOS_AULAQUEST_V2.md (sections 1.1, 1.2 and 1.7), approved by the product owner, 2026-10-28',
    'tpi-llm@5ddead32e:docs/contracts/llm-service.openapi.yaml (OpenAPI 4.31.1)',
  ],
  creditsCommitments: [
    'GUIA_PRODUCTO_CREDITOS_AULAQUEST_V2.md (sections 1.3 and 1.7), approved by the product owner, 2026-10-28',
    'tpi-llm@5ddead32e:docs/contracts/llm-service.openapi.yaml (CreditCoursePoolResult)',
  ],
  creditsUsage: [
    `${CREDITS_CONTRACT} (Tokens físicos, costo y calidad)`,
    CREDITS_OPENAPI,
    CREDITS_OWNER,
  ],
  systems: [
    'tpi-llm@cd1a9a6a:docs/contracts/llm-service.openapi.yaml (L2607-2611, L6621-6633)',
    `${SYSTEMS_LLM}/adapter/out/persistence/AiConsumptionRepository.java (L31-41, L62-63, L99-133)`,
    `${SYSTEMS_SLICE}/data-access/systems-aggregate.ts`,
    `${SYSTEMS_SLICE}/pages/ai-consumption-systems-page/ai-consumption-systems-page.component.ts`,
    `${CURRENT_SLICE}/utils/date-range.util.ts (L27-31)`,
    SYSTEMS_OWNER,
  ],
};
