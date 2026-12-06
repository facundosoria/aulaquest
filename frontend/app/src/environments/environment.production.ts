export const environment = {
  production: true,
  godMode: false,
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
  gradingPlanEnabled: true,
  // Coins prizes in chests (DEC-035 H6). Enabled with backend flag tpi-market#440 once Accounting
  // ChestCoinPrizeInboundHandler is deployed to production.
  chestCoinPrizesEnabled: true,
  // XP prizes in chests (DEC-033). Enabled with backend flag tpi-market#440 once Roadmap #484
  // (CHEST_XP_CREDIT) is deployed to production.
  chestXpPrizesEnabled: true,
  // Mock AI credits template in the publish form (see environment.ts). Never on in production.
  aiCreditsMockEnabled: false,
  // Variant pools of a practical challenge. Off until the pool is validated visually (see environment.ts).
  variantsEnabled: false,
  // Whole course created from one JSON document (course-import). Released: on in production.
  courseJsonImportEnabled: true,
  // Keep survey comments off until the deployment and random UUID ordering of tpi-course#292
  // are confirmed, as requested in tpi-course#287. Client-side shuffling cannot protect network data.
  surveyCommentsEnabled: false,
  // "Mi cuaderno" lets the student choose the key (course or own) and the model it answers with.
  // Needs llm-service with `PUT .../agent/notebook/key`: set it to false to hide the choice again.
  notebookKeyChoiceEnabled: true,
  // Virtual peer code review (VPCR). Off until its screens are visually validated (see environment.ts).
  vpcrEnabled: false,
};
