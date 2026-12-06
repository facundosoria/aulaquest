-- Organization isolation. Every row of a tenant-owned aggregate belongs to exactly one
-- organization. Volumes start empty, so tenant columns are created NOT NULL without defaults or
-- data updates. The application always writes the organization, and child rows inherit it from
-- their parent before persistence.
-- chests (US-12002, V16) belong to a course, so they and their prizes carry the organization too.
-- The bid attempts, confirmed revisions and exclusions of V19 (US-8395) belong to an auction, so
-- they take the organization of their auction.
-- item_base_templates stays global and has no organization. processed_events receives its
-- organization and consumer in V32.

-- 1. Columns
ALTER TABLE course_catalog_offers ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE orders ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auctions ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_bids ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE goal ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE goal_contribution ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE goal_contribution_request ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE goal_notification ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE outbox_events ADD COLUMN organization_id UUID;
ALTER TABLE chests ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chest_rewards ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_bid_attempts ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_bid_revisions ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_bid_exclusions ADD COLUMN organization_id UUID NOT NULL;

-- The parameter catalog declaration is global; no tenant-owned event may omit its organization.
ALTER TABLE outbox_events ADD CONSTRAINT chk_outbox_event_organization
    CHECK (organization_id IS NOT NULL OR aggregate_type = 'PARAMETER_CATALOG');
-- 4a. course_catalog_offers: the catalog index of a course starts with its organization.
DROP INDEX IF EXISTS idx_offer_course_status;
CREATE INDEX idx_offer_course_status ON course_catalog_offers (organization_id, course_id, active, deleted);

-- 4b. orders: the idempotency key is scoped by organization; uk_orders_order_ref stays global.
ALTER TABLE orders DROP CONSTRAINT IF EXISTS uk_orders_student_idempotency_key;
ALTER TABLE orders ADD CONSTRAINT uk_orders_student_idempotency_key
    UNIQUE (organization_id, student_id, idempotency_key);
CREATE INDEX idx_orders_org_student_course ON orders (organization_id, student_id, course_id);

-- 4c. auctions: scoped listing index and the parent key of auction_bids. The global sweep of
-- scheduled auctions (status, scheduled_start_at) has no index today and does not get one here.
DROP INDEX IF EXISTS idx_auction_course_status_end;
CREATE INDEX idx_auction_course_status_end ON auctions (organization_id, course_id, status, ends_at, id);
ALTER TABLE auctions ADD CONSTRAINT uk_auction_id_organization UNIQUE (id, organization_id);

-- 4d. auction_bids: a bid carries the organization of its auction. fk_auction_winner_bid
-- (winner_bid_id, id) -> auction_bids (id, auction_id) is kept: with this key it makes the
-- winner a bid of the same auction, hence of the same organization.
ALTER TABLE auction_bids DROP CONSTRAINT IF EXISTS fk_auction_bid_auction;
ALTER TABLE auction_bids ADD CONSTRAINT fk_auction_bid_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);

-- 4e. goal: scoped listing index and the parent key of its children. idx_goal_status_closes_at
-- stays as it is: the jobs sweep goals of every organization.
DROP INDEX IF EXISTS idx_goal_course_status;
CREATE INDEX idx_goal_course_status ON goal (organization_id, course_id, status);
ALTER TABLE goal ADD CONSTRAINT uk_goal_id_organization UNIQUE (id, organization_id);

-- 4f. goal children reference their goal by (id, organization_id).
ALTER TABLE goal_contribution DROP CONSTRAINT IF EXISTS fk_goal_contribution_goal;
ALTER TABLE goal_contribution ADD CONSTRAINT fk_goal_contribution_goal
    FOREIGN KEY (goal_id, organization_id) REFERENCES goal (id, organization_id);

ALTER TABLE goal_contribution_request
    DROP CONSTRAINT IF EXISTS uk_goal_contribution_request_student_idempotency_key;
ALTER TABLE goal_contribution_request ADD CONSTRAINT uk_goal_contribution_request_student_idempotency_key
    UNIQUE (organization_id, student_id, idempotency_key);
ALTER TABLE goal_contribution_request ADD CONSTRAINT fk_goal_contribution_request_goal
    FOREIGN KEY (goal_id, organization_id) REFERENCES goal (id, organization_id);

ALTER TABLE goal_notification DROP CONSTRAINT IF EXISTS fk_goal_notification_goal;
ALTER TABLE goal_notification ADD CONSTRAINT fk_goal_notification_goal
    FOREIGN KEY (goal_id, organization_id) REFERENCES goal (id, organization_id);

-- 4g. chests: scoped listing index and the parent key of the prizes; a prize references its
-- chest by (id, organization_id), so it can never belong to another organization.
DROP INDEX IF EXISTS idx_chest_course_status;
CREATE INDEX idx_chest_course_status ON chests (organization_id, course_id, status, deleted);
ALTER TABLE chests ADD CONSTRAINT uk_chest_id_organization UNIQUE (id, organization_id);
ALTER TABLE chest_rewards DROP CONSTRAINT IF EXISTS fk_chest_reward_chest;
ALTER TABLE chest_rewards ADD CONSTRAINT fk_chest_reward_chest
    FOREIGN KEY (chest_id, organization_id) REFERENCES chests (id, organization_id);

-- 4h. Bid attempts, revisions and exclusions (V19, US-8395) reference their auction by
-- (id, organization_id), so none of them can belong to another organization than its auction.
-- The idempotency and one-pending keys stay keyed by auction_id: the auction id is globally
-- unique and fixes the organization, so the same key in two organizations never collides.
-- fk_auction_bid_attempt_bid / fk_auction_bid_revision_bid (bid_id, auction_id) are kept: with
-- the auction key they make the bid, hence its organization, the one of the auction.
ALTER TABLE auction_bid_attempts DROP CONSTRAINT IF EXISTS fk_auction_bid_attempt_auction;
ALTER TABLE auction_bid_attempts ADD CONSTRAINT fk_auction_bid_attempt_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);
ALTER TABLE auction_bid_attempts ADD CONSTRAINT uk_auction_bid_attempt_id_organization
    UNIQUE (id, organization_id);

ALTER TABLE auction_bid_revisions ADD CONSTRAINT fk_auction_bid_revision_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);
ALTER TABLE auction_bid_revisions DROP CONSTRAINT IF EXISTS fk_auction_bid_revision_attempt;
ALTER TABLE auction_bid_revisions ADD CONSTRAINT fk_auction_bid_revision_attempt
    FOREIGN KEY (originating_attempt_id, organization_id) REFERENCES auction_bid_attempts (id, organization_id);

ALTER TABLE auction_bid_exclusions DROP CONSTRAINT IF EXISTS fk_auction_bid_exclusion_auction;
ALTER TABLE auction_bid_exclusions ADD CONSTRAINT fk_auction_bid_exclusion_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);

-- 4i. Winner resolution and settlement (V18, writer introduced by develop PR #277).
-- Derive every organization from the owning auction; never use a business default.
ALTER TABLE auction_winner_resolutions ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_winner_candidates ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_settlement_steps ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_winner_resolutions ADD CONSTRAINT uk_auction_resolution_id_organization
    UNIQUE (auction_id, organization_id);
ALTER TABLE auction_winner_resolutions DROP CONSTRAINT fk_auction_winner_resolution_auction;
ALTER TABLE auction_winner_resolutions ADD CONSTRAINT fk_auction_winner_resolution_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);
ALTER TABLE auction_winner_candidates DROP CONSTRAINT fk_auction_winner_candidate_resolution;
ALTER TABLE auction_winner_candidates ADD CONSTRAINT fk_auction_winner_candidate_resolution
    FOREIGN KEY (auction_id, organization_id)
    REFERENCES auction_winner_resolutions (auction_id, organization_id);
ALTER TABLE auction_settlement_steps DROP CONSTRAINT fk_auction_settlement_step_auction;
ALTER TABLE auction_settlement_steps ADD CONSTRAINT fk_auction_settlement_step_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);
-- Existing (bid_id, auction_id) keys also fix each bid's organization through its auction.

-- 4j. Hold release observations (V21, US-8397 Task-8419). An observation belongs to a bid, so it
-- references the bid by (id, organization_id). The hold id stays globally unique: Accounting issues it.
ALTER TABLE auction_hold_release_observations ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_bids ADD CONSTRAINT uk_auction_bid_id_organization UNIQUE (id, organization_id);
ALTER TABLE auction_hold_release_observations
    DROP CONSTRAINT fk_auction_hold_release_observation_bid;
ALTER TABLE auction_hold_release_observations
    ADD CONSTRAINT fk_auction_hold_release_observation_bid
    FOREIGN KEY (bid_id, organization_id) REFERENCES auction_bids (id, organization_id);

-- 4k. Administrator actions on a failed settlement (V26, US-8397 Task-8419). An action belongs to
-- an auction, so it takes the organization of its auction, never a constant.
ALTER TABLE auction_settlement_admin_actions ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_settlement_admin_actions DROP CONSTRAINT fk_auction_settlement_admin_action_auction;
ALTER TABLE auction_settlement_admin_actions ADD CONSTRAINT fk_auction_settlement_admin_action_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id);

-- 4l. Auction notices (V27, US-8395 Task-11471). A notice announces a fact of an auction, so it takes
-- the organization of its auction, never a constant, and references it by (id, organization_id).
-- dedupe_key and event_id stay globally unique: both derive from the auction id, which fixes the
-- organization.
ALTER TABLE auction_notices ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE auction_notices DROP CONSTRAINT fk_auction_notices_auction;
ALTER TABLE auction_notices ADD CONSTRAINT fk_auction_notices_auction
    FOREIGN KEY (auction_id, organization_id) REFERENCES auctions (id, organization_id) ON DELETE CASCADE;

-- 4m. Chest purchase orders and their draw (V23, US-12004 T01). The draw belongs to an order, so it
-- takes the organization of its order; the order, the chest and the prize are referenced by
-- (id, organization_id), so a draw can never point outside its organization. orders.chest_id
-- is nullable: the composite key does not apply to a direct order.
ALTER TABLE orders ADD CONSTRAINT uk_order_id_organization UNIQUE (id, organization_id);
ALTER TABLE chest_rewards ADD CONSTRAINT uk_chest_reward_id_organization UNIQUE (id, organization_id);
ALTER TABLE orders DROP CONSTRAINT fk_orders_chest;
ALTER TABLE orders ADD CONSTRAINT fk_orders_chest
    FOREIGN KEY (chest_id, organization_id) REFERENCES chests (id, organization_id);
ALTER TABLE chest_order_draws ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE chest_order_draws DROP CONSTRAINT fk_chest_order_draw_order;
ALTER TABLE chest_order_draws ADD CONSTRAINT fk_chest_order_draw_order
    FOREIGN KEY (order_id, organization_id) REFERENCES orders (id, organization_id) ON DELETE CASCADE;
ALTER TABLE chest_order_draws DROP CONSTRAINT fk_chest_order_draw_chest;
ALTER TABLE chest_order_draws ADD CONSTRAINT fk_chest_order_draw_chest
    FOREIGN KEY (chest_id, organization_id) REFERENCES chests (id, organization_id);
ALTER TABLE chest_order_draws DROP CONSTRAINT fk_chest_order_draw_reward;
ALTER TABLE chest_order_draws ADD CONSTRAINT fk_chest_order_draw_reward
    FOREIGN KEY (reward_id, organization_id) REFERENCES chest_rewards (id, organization_id);
