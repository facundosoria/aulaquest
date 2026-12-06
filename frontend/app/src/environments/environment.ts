export const environment = {
  production: false,
  godMode: true,
  apiUrl: '/api',
  // Professor MCP server address shown by the agent access tutorial; the app never calls it.
  agentMcpServerUrl: 'https://aulaquest-mcp.marketplace-utn.tech/mcp',
  // Help Center reads the manual of the person's audience from llm-service (`/api/llm/v1/help/features`).
  // `false` goes back to the hand-written guides (`HELP_GUIDES`).
  helpFromManual: true,
  // Organization logo (SYS-07). Supported by the backend since V44; the settings form exposes it.
  organizationLogoEnabled: true,
  // Public OAuth client id of the Google sign-in (not a secret). The backend checks it against the token's
  // audience. Blank keeps the buttons visible but answers "not available".
  googleClientId: '958751134076-h5d4ra88u93ldbnnlchijd5japgglpa9.apps.googleusercontent.com',
  // Custom sounds for notifications and chat events by microservice
  customNotificationSoundsEnabled: true,
  // Practical challenge rubric tab edits the hybrid grading plan (`/grading-plan`) instead of the
  // legacy rubric. Off until the backend ships it; preview it with `npm run dev:grading-plan`.
  gradingPlanEnabled: false,
  // Coins prizes in chests (DEC-035 H6): the professor's form offers them. Turn it on together with
  // tpi-market `market.chests.coin-prizes.enabled`; with that one off the backend answers 400.
  chestCoinPrizesEnabled: true,
  // XP prizes in chests (DEC-033): the professor's editor offers them. Turn it on together with
  // tpi-market `market.chests.xp-prizes.enabled`; with that one off the backend answers 400.
  chestXpPrizesEnabled: true,
  // Mock AI credits template in the publish form while tpi-market keeps `market.ai-credits.enabled`
  // off: the professor can walk the form, nothing is saved. Remove it when that flag is turned on.
  aiCreditsMockEnabled: true,
  // Variant pools of a practical challenge: the base editor gets a "variants" tab. Off in production
  // until the pool is validated visually.
  variantsEnabled: true,
  // Whole course created from one JSON document (course-import). Off in production until released.
  courseJsonImportEnabled: true,
  // Open comments of a survey on the KPI dashboard (admin/reports/kpis). Off in production until T02
  // sends them in an order that does not tell when each one was written (tpi-course#287).
  surveyCommentsEnabled: true,
  // "Mi cuaderno" lets the student choose the key (course or own) and the model it answers with.
  // Needs llm-service with `PUT .../agent/notebook/key`: set it to false to hide the choice again.
  notebookKeyChoiceEnabled: true,
  // Virtual peer code review (VPCR): the student review attempt, the authoring workbench and the
  // teacher submission view. Off in production until the screens are visually validated.
  vpcrEnabled: true,
};
