package com.pocketengine.core.db

/**
 * Schema version 1 — 15 tables per docs/SPEC.md section 2.
 * Money is INTEGER (dong). No writable balance column anywhere.
 */
object SchemaV1 {

    val statements: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS money_sources (
            id             TEXT PRIMARY KEY,
            name           TEXT NOT NULL,
            type           TEXT NOT NULL CHECK (type IN ('cash','bank','ewallet','deposit','system_spf')),
            allow_negative INTEGER NOT NULL DEFAULT 0 CHECK (allow_negative IN (0,1)),
            is_system      INTEGER NOT NULL DEFAULT 0 CHECK (is_system IN (0,1)),
            is_archived    INTEGER NOT NULL DEFAULT 0 CHECK (is_archived IN (0,1)),
            archived_at    TEXT NULL,
            sort_order     INTEGER NOT NULL DEFAULT 0,
            created_at     TEXT NOT NULL
        )
        """,
        "CREATE UNIQUE INDEX IF NOT EXISTS ux_money_sources_name ON money_sources(LOWER(name)) WHERE is_archived = 0",
        """
        CREATE TABLE IF NOT EXISTS funds (
            id                TEXT PRIMARY KEY,
            name              TEXT NOT NULL,
            storage_source_id TEXT NOT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            note              TEXT NULL,
            is_archived       INTEGER NOT NULL DEFAULT 0 CHECK (is_archived IN (0,1)),
            archived_at       TEXT NULL,
            created_at        TEXT NOT NULL
        )
        """,
        "CREATE UNIQUE INDEX IF NOT EXISTS ux_funds_name ON funds(LOWER(name)) WHERE is_archived = 0",
        """
        CREATE TABLE IF NOT EXISTS fund_operations (
            id                    TEXT PRIMARY KEY,
            fund_id               TEXT NOT NULL REFERENCES funds(id) ON DELETE RESTRICT,
            kind                  TEXT NOT NULL CHECK (kind IN ('in_external','out','earmark','release','move','reversal')),
            amount                INTEGER NOT NULL CHECK (amount > 0),
            fund_delta            INTEGER NOT NULL,
            source_id             TEXT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            destination_source_id TEXT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            note                  TEXT NULL,
            business_day          TEXT NOT NULL,
            reverses_operation_id TEXT NULL UNIQUE REFERENCES fund_operations(id) ON DELETE RESTRICT,
            created_at            TEXT NOT NULL
        )
        """,
        "CREATE INDEX IF NOT EXISTS ix_fund_operations_fund ON fund_operations(fund_id)",
        """
        CREATE TABLE IF NOT EXISTS tags (
            id          TEXT PRIMARY KEY,
            name        TEXT NOT NULL,
            flow        TEXT NOT NULL CHECK (flow IN ('expense','income')),
            color       TEXT NOT NULL,
            is_default  INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0,1)),
            is_archived INTEGER NOT NULL DEFAULT 0 CHECK (is_archived IN (0,1)),
            created_at  TEXT NOT NULL
        )
        """,
        "CREATE UNIQUE INDEX IF NOT EXISTS ux_tags_name_flow ON tags(LOWER(name), flow)",
        """
        CREATE TABLE IF NOT EXISTS counterparties (
            id         TEXT PRIMARY KEY,
            name       TEXT NOT NULL,
            note       TEXT NULL,
            created_at TEXT NOT NULL,
            deleted_at TEXT NULL
        )
        """,
        "CREATE UNIQUE INDEX IF NOT EXISTS ux_counterparties_name ON counterparties(LOWER(name)) WHERE deleted_at IS NULL",
        """
        CREATE TABLE IF NOT EXISTS work_sessions (
            id                  TEXT PRIMARY KEY,
            started_at          TEXT NOT NULL,
            ended_at            TEXT NULL,
            status              TEXT NOT NULL CHECK (status IN ('active','completed','cancelled')),
            hub_status          TEXT NOT NULL DEFAULT 'none' CHECK (hub_status IN ('none','pending','confirmed','cancelled')),
            hub_expected_amount INTEGER NULL,
            hub_confirmed_amount INTEGER NULL,
            hub_income_entry_id TEXT NULL,
            hub_confirmed_at    TEXT NULL,
            note                TEXT NULL,
            created_at          TEXT NOT NULL,
            deleted_at          TEXT NULL
        )
        """,
        "CREATE UNIQUE INDEX IF NOT EXISTS ux_work_sessions_single_active ON work_sessions(status) WHERE status = 'active'",
        """
        CREATE TABLE IF NOT EXISTS session_sources (
            session_id             TEXT NOT NULL REFERENCES work_sessions(id) ON DELETE RESTRICT,
            source_id              TEXT NOT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            opening_balance        INTEGER NOT NULL,
            closing_app_balance    INTEGER NULL,
            closing_actual_balance INTEGER NULL,
            delta                  INTEGER NULL,
            PRIMARY KEY (session_id, source_id)
        )
        """,
        """
        CREATE TABLE IF NOT EXISTS session_orders (
            id           TEXT PRIMARY KEY,
            session_id   TEXT NOT NULL REFERENCES work_sessions(id) ON DELETE RESTRICT,
            order_type   TEXT NOT NULL CHECK (order_type IN ('hub','parttime')),
            order_ref    TEXT NULL,
            order_count  INTEGER NOT NULL CHECK (order_count BETWEEN 1 AND 5),
            expected_fee INTEGER NOT NULL CHECK (expected_fee > 0),
            note         TEXT NULL,
            created_at   TEXT NOT NULL,
            deleted_at   TEXT NULL
        )
        """,
        "CREATE INDEX IF NOT EXISTS ix_session_orders_session ON session_orders(session_id)",
        """
        CREATE TABLE IF NOT EXISTS debts (
            id               TEXT PRIMARY KEY,
            direction        TEXT NOT NULL CHECK (direction IN ('receivable','payable')),
            counterparty_id  TEXT NOT NULL REFERENCES counterparties(id) ON DELETE RESTRICT,
            original_amount  INTEGER NOT NULL CHECK (original_amount > 0),
            remaining_amount INTEGER NOT NULL CHECK (remaining_amount >= 0),
            opened_day       TEXT NOT NULL,
            due_date         TEXT NULL,
            note             TEXT NULL,
            status           TEXT NOT NULL CHECK (status IN ('active','settled','cancelled')),
            created_at       TEXT NOT NULL,
            closed_at        TEXT NULL
        )
        """,
        """
        CREATE TABLE IF NOT EXISTS debt_movements (
            id               TEXT PRIMARY KEY,
            debt_id          TEXT NOT NULL REFERENCES debts(id) ON DELETE RESTRICT,
            kind             TEXT NOT NULL CHECK (kind IN ('opening','payment','offset','writeoff','cancel')),
            amount           INTEGER NOT NULL CHECK (amount > 0),
            source_id        TEXT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            entry_id         TEXT NULL,
            offset_group_id  TEXT NULL,
            business_day     TEXT NOT NULL,
            created_at       TEXT NOT NULL
        )
        """,
        "CREATE INDEX IF NOT EXISTS ix_debt_movements_debt ON debt_movements(debt_id)",
        """
        CREATE TABLE IF NOT EXISTS entries (
            id                    TEXT PRIMARY KEY,
            kind                  TEXT NOT NULL CHECK (kind IN ('expense','income','transfer')),
            name                  TEXT NOT NULL,
            amount                INTEGER NOT NULL CHECK (amount > 0),
            source_id             TEXT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            destination_source_id TEXT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            tag_id                TEXT NULL REFERENCES tags(id) ON DELETE RESTRICT,
            photo_uri             TEXT NULL,
            is_non_cash           INTEGER NOT NULL DEFAULT 0 CHECK (is_non_cash IN (0,1)),
            is_vehicle_cost       INTEGER NOT NULL DEFAULT 0 CHECK (is_vehicle_cost IN (0,1)),
            session_id            TEXT NULL REFERENCES work_sessions(id) ON DELETE RESTRICT,
            during_session_id     TEXT NULL REFERENCES work_sessions(id) ON DELETE RESTRICT,
            income_type           TEXT NULL CHECK (income_type IS NULL OR income_type IN ('manual','parttime_direct','debt_payment','hub_payout')),
            debt_movement_id      TEXT NULL REFERENCES debt_movements(id) ON DELETE RESTRICT,
            is_debt_principal     INTEGER NOT NULL DEFAULT 0 CHECK (is_debt_principal IN (0,1)),
            business_day          TEXT NOT NULL,
            created_at            TEXT NOT NULL,
            deleted_at            TEXT NULL
        )
        """,
        "CREATE INDEX IF NOT EXISTS ix_entries_day ON entries(business_day)",
        "CREATE INDEX IF NOT EXISTS ix_entries_source ON entries(source_id)",
        """
        CREATE TABLE IF NOT EXISTS ledger_postings (
            id                  TEXT PRIMARY KEY,
            source_id           TEXT NOT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            delta               INTEGER NOT NULL CHECK (delta <> 0),
            reason              TEXT NOT NULL CHECK (reason IN ('opening','entry','entry_reversal','reconcile','debt','session_settlement','hub_payout','fund')),
            entry_id            TEXT NULL REFERENCES entries(id) ON DELETE RESTRICT,
            ref_type            TEXT NULL,
            ref_id              TEXT NULL,
            reverses_posting_id TEXT NULL UNIQUE REFERENCES ledger_postings(id) ON DELETE RESTRICT,
            business_day        TEXT NOT NULL,
            created_at          TEXT NOT NULL
        )
        """,
        "CREATE INDEX IF NOT EXISTS ix_postings_source ON ledger_postings(source_id)",
        "CREATE INDEX IF NOT EXISTS ix_postings_entry ON ledger_postings(entry_id)",
        """
        CREATE TABLE IF NOT EXISTS balance_adjustments (
            id               TEXT PRIMARY KEY,
            source_id        TEXT NOT NULL REFERENCES money_sources(id) ON DELETE RESTRICT,
            posting_id       TEXT NOT NULL REFERENCES ledger_postings(id) ON DELETE RESTRICT,
            previous_balance INTEGER NOT NULL,
            actual_balance   INTEGER NOT NULL,
            note             TEXT NULL,
            created_at       TEXT NOT NULL
        )
        """,
        """
        CREATE TABLE IF NOT EXISTS audit_events (
            id            TEXT PRIMARY KEY,
            entity_type   TEXT NOT NULL,
            entity_id     TEXT NOT NULL,
            action        TEXT NOT NULL,
            summary       TEXT NOT NULL,
            amount_before INTEGER NULL,
            amount_after  INTEGER NULL,
            created_at    TEXT NOT NULL
        )
        """,
        """
        CREATE TABLE IF NOT EXISTS app_settings (
            key   TEXT PRIMARY KEY,
            value TEXT NULL
        )
        """
    )

    val tableNames: List<String> = listOf(
        "money_sources", "funds", "fund_operations", "entries", "ledger_postings",
        "balance_adjustments", "tags", "counterparties", "debts", "debt_movements",
        "work_sessions", "session_sources", "session_orders", "audit_events", "app_settings"
    )
}
