-- =====================================================================
-- BTMS schema, revision 3 (final). PostgreSQL 14+.
--
-- Accounting convention (every account, customer or SYSTEM):
--     balance = SUM(CREDIT amounts) - SUM(DEBIT amounts)
--   transactions.source_account_id      = account DEBITED
--   transactions.destination_account_id = account CREDITED
-- Customer balances must be >= 0. SYSTEM balances may be positive or negative;
-- only the sum over all accounts of one currency is always 0.
-- This is a two-legged transfer ledger, not a general accounting system.
--
-- Application rules the database does NOT enforce:
--   * Row locks on accounts use FOR NO KEY UPDATE (or an atomic UPDATE):
--     customer accounts first in ascending id order, the SYSTEM account last.
--     Insert each account's ledger entry only after locking that account.
--   * Only ACTIVE accounts may be debited or credited; status is checked
--     under the row lock.
--   * Amounts must have at most 2 decimals (NUMERIC(19,2) would round silently).
--
-- Conventions: snake_case, plural table names, pk_/fk_/uq_/ck_/idx_ prefixes,
-- TIMESTAMPTZ for time, NUMERIC(19,2) for money, VARCHAR + CHECK for enums.
-- updated_at columns are maintained by the application (no triggers).
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Reference tables
-- ---------------------------------------------------------------------
CREATE TABLE roles (
    code        VARCHAR(30)  NOT NULL,
    description VARCHAR(200) NOT NULL,
    CONSTRAINT pk_roles PRIMARY KEY (code),
    CONSTRAINT ck_roles_code CHECK (code ~ '^[A-Z][A-Z_]*$')
);

CREATE TABLE account_types (
    code        VARCHAR(30)  NOT NULL,
    description VARCHAR(200) NOT NULL,
    CONSTRAINT pk_account_types PRIMARY KEY (code),
    CONSTRAINT ck_account_types_code CHECK (code ~ '^[A-Z][A-Z_]*$')
);

-- Reference data (configuration, not financial data). Required by foreign keys.
INSERT INTO roles (code, description) VALUES
    ('CUSTOMER', 'Bank customer: operates own accounts only'),
    ('ADMIN',    'Bank administrator: manages customers and accounts, cannot move customer money');

INSERT INTO account_types (code, description) VALUES
    ('SAVINGS', 'Customer savings account'),
    ('CURRENT', 'Customer current account'),
    ('SYSTEM',  'Bank-internal counterpart account for money entering or leaving the bank');

-- ---------------------------------------------------------------------
-- 2. Customers
-- ---------------------------------------------------------------------
CREATE TABLE customers (
    id            UUID         NOT NULL DEFAULT gen_random_uuid(),
    first_name    VARCHAR(100) NOT NULL,
    last_name     VARCHAR(100) NOT NULL,
    email         VARCHAR(254) NOT NULL,
    phone_number  VARCHAR(16)  NOT NULL,
    date_of_birth DATE         NOT NULL,
    address_line1 VARCHAR(200),
    address_line2 VARCHAR(200),
    city          VARCHAR(100),
    state_region  VARCHAR(100),
    postal_code   VARCHAR(20),
    country_code  VARCHAR(2),
    status        VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_customers PRIMARY KEY (id),
    CONSTRAINT ck_customers_first_name CHECK (btrim(first_name) <> ''),
    CONSTRAINT ck_customers_last_name  CHECK (btrim(last_name) <> ''),
    CONSTRAINT ck_customers_email
        CHECK (email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$'),
    -- E.164; the application normalizes to this form before insert.
    CONSTRAINT ck_customers_phone CHECK (phone_number ~ '^\+[1-9][0-9]{7,14}$'),
    CONSTRAINT ck_customers_date_of_birth CHECK (date_of_birth >= DATE '1900-01-01'),
    CONSTRAINT ck_customers_country CHECK (country_code IS NULL OR country_code ~ '^[A-Z]{2}$'),
    CONSTRAINT ck_customers_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED'))
);

CREATE UNIQUE INDEX uq_customers_email_lower ON customers (lower(email));

-- ---------------------------------------------------------------------
-- 3. Authentication and authorization
-- ---------------------------------------------------------------------
CREATE TABLE app_users (
    id                    UUID         NOT NULL DEFAULT gen_random_uuid(),
    customer_id           UUID,
    username              VARCHAR(100) NOT NULL,
    password_hash         VARCHAR(255) NOT NULL,
    status                VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    failed_login_attempts INTEGER      NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ,
    last_login_at         TIMESTAMPTZ,
    password_changed_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT pk_app_users PRIMARY KEY (id),
    CONSTRAINT fk_app_users_customer FOREIGN KEY (customer_id)
        REFERENCES customers (id) ON DELETE RESTRICT,
    CONSTRAINT uq_app_users_customer UNIQUE (customer_id),
    CONSTRAINT ck_app_users_username CHECK (char_length(btrim(username)) >= 3),
    CONSTRAINT ck_app_users_password_hash CHECK (char_length(password_hash) >= 20),
    CONSTRAINT ck_app_users_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_app_users_failed_attempts CHECK (failed_login_attempts >= 0)
);

CREATE UNIQUE INDEX uq_app_users_username_lower ON app_users (lower(username));

CREATE TABLE user_roles (
    user_id    UUID        NOT NULL,
    role_code  VARCHAR(30) NOT NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    granted_by UUID,
    CONSTRAINT pk_user_roles PRIMARY KEY (user_id, role_code),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id)
        REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_code)
        REFERENCES roles (code) ON DELETE RESTRICT,
    CONSTRAINT fk_user_roles_granted_by FOREIGN KEY (granted_by)
        REFERENCES app_users (id) ON DELETE RESTRICT
);

CREATE TABLE refresh_tokens (
    id         UUID        NOT NULL DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    issued_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id)
        REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT uq_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_refresh_tokens_hash CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_refresh_tokens_expiry CHECK (expires_at > issued_at)
);

CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);

-- ---------------------------------------------------------------------
-- 4. Accounts
-- ---------------------------------------------------------------------
CREATE TABLE accounts (
    id                UUID          NOT NULL DEFAULT gen_random_uuid(),
    account_number    VARCHAR(18)   NOT NULL,
    customer_id       UUID,
    account_type_code VARCHAR(30)   NOT NULL,
    currency          VARCHAR(3)    NOT NULL,
    status            VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE',
    balance           NUMERIC(19,2) NOT NULL DEFAULT 0,
    version           BIGINT        NOT NULL DEFAULT 0,
    opened_on         DATE          NOT NULL DEFAULT CURRENT_DATE,
    closed_at         TIMESTAMPTZ,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_accounts PRIMARY KEY (id),
    CONSTRAINT uq_accounts_account_number UNIQUE (account_number),
    -- Target of composite foreign keys that force currency consistency.
    CONSTRAINT uq_accounts_id_currency UNIQUE (id, currency),
    CONSTRAINT fk_accounts_customer FOREIGN KEY (customer_id)
        REFERENCES customers (id) ON DELETE RESTRICT,
    CONSTRAINT fk_accounts_account_type FOREIGN KEY (account_type_code)
        REFERENCES account_types (code) ON DELETE RESTRICT,
    CONSTRAINT ck_accounts_account_number CHECK (account_number ~ '^[0-9]{10,18}$'),
    CONSTRAINT ck_accounts_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'FROZEN', 'CLOSED')),
    -- SYSTEM accounts have no owner; every other account has exactly one owner.
    CONSTRAINT ck_accounts_owner
        CHECK ((account_type_code = 'SYSTEM') = (customer_id IS NULL)),
    -- Customer balances can never be negative. SYSTEM balances may be positive or
    -- negative (net money received from, or paid out to, outside the bank).
    CONSTRAINT ck_accounts_balance
        CHECK (account_type_code = 'SYSTEM' OR balance >= 0),
    CONSTRAINT ck_accounts_system_active
        CHECK (account_type_code <> 'SYSTEM' OR status = 'ACTIVE'),
    -- A CLOSED account has closed_at set and a zero balance. That CLOSED is
    -- terminal (never reopened) is an application rule, not enforced here.
    CONSTRAINT ck_accounts_closed_at CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL)),
    CONSTRAINT ck_accounts_closed_zero_balance CHECK (status <> 'CLOSED' OR balance = 0)
);

CREATE INDEX idx_accounts_customer_id ON accounts (customer_id);

-- Lookup of the SYSTEM counterpart account(s) for a currency (one or more per currency).
CREATE INDEX idx_accounts_system_currency
    ON accounts (currency) WHERE account_type_code = 'SYSTEM';

-- Bootstrap: one SYSTEM counterpart account for INR. Add more rows (or more
-- currencies) as needed. The application must keep customer account numbers
-- out of the '9000...' range reserved here.
INSERT INTO accounts (account_number, account_type_code, currency)
VALUES ('9000000000000001', 'SYSTEM', 'INR');

-- ---------------------------------------------------------------------
-- 5. Transactions (request, idempotency identity, current outcome)
-- ---------------------------------------------------------------------
CREATE TABLE transactions (
    id                      UUID          NOT NULL DEFAULT gen_random_uuid(),
    reference_no            BIGINT        GENERATED ALWAYS AS IDENTITY,
    transaction_type        VARCHAR(20)   NOT NULL,
    status                  VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    amount                  NUMERIC(19,2) NOT NULL,
    currency                VARCHAR(3)    NOT NULL,
    source_account_id       UUID          NOT NULL,   -- account DEBITED
    destination_account_id  UUID          NOT NULL,   -- account CREDITED
    description             VARCHAR(255),
    initiated_by_user_id    UUID          NOT NULL,
    idempotency_key         VARCHAR(100)  NOT NULL,
    request_hash            VARCHAR(64)   NOT NULL,
    reverses_transaction_id UUID,
    failure_code            VARCHAR(50),
    failure_reason          VARCHAR(255),
    attempt_count           INTEGER       NOT NULL DEFAULT 1,
    created_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at            TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_transactions PRIMARY KEY (id),
    CONSTRAINT uq_transactions_reference_no UNIQUE (reference_no),
    -- Idempotency: one transaction row per (user, key).
    CONSTRAINT uq_transactions_idempotency UNIQUE (initiated_by_user_id, idempotency_key),
    -- Target for ledger_entries and reversal foreign keys: equal amount and currency.
    CONSTRAINT uq_transactions_id_amount_currency UNIQUE (id, amount, currency),
    -- Composite FKs force the transaction currency to equal both accounts' currency.
    CONSTRAINT fk_transactions_source FOREIGN KEY (source_account_id, currency)
        REFERENCES accounts (id, currency) ON DELETE RESTRICT,
    CONSTRAINT fk_transactions_destination FOREIGN KEY (destination_account_id, currency)
        REFERENCES accounts (id, currency) ON DELETE RESTRICT,
    CONSTRAINT fk_transactions_initiator FOREIGN KEY (initiated_by_user_id)
        REFERENCES app_users (id) ON DELETE RESTRICT,
    -- A reversal must carry the same amount and currency as the transaction it reverses
    -- (full reversals only).
    CONSTRAINT fk_transactions_reverses FOREIGN KEY (reverses_transaction_id, amount, currency)
        REFERENCES transactions (id, amount, currency) ON DELETE RESTRICT,
    CONSTRAINT ck_transactions_type
        CHECK (transaction_type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'REVERSAL')),
    CONSTRAINT ck_transactions_status
        CHECK (status IN ('PENDING', 'SUCCESS', 'REJECTED', 'FAILED')),
    CONSTRAINT ck_transactions_amount CHECK (amount > 0),
    CONSTRAINT ck_transactions_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_transactions_distinct_accounts CHECK (source_account_id <> destination_account_id),
    CONSTRAINT ck_transactions_reversal_link
        CHECK ((transaction_type = 'REVERSAL') = (reverses_transaction_id IS NOT NULL)),
    CONSTRAINT ck_transactions_not_self_reversal
        CHECK (reverses_transaction_id IS NULL OR reverses_transaction_id <> id),
    CONSTRAINT ck_transactions_idempotency_key CHECK (btrim(idempotency_key) <> ''),
    CONSTRAINT ck_transactions_request_hash CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    -- REJECTED and FAILED carry a code and reason; PENDING and SUCCESS carry neither.
    CONSTRAINT ck_transactions_failure_fields
        CHECK ((status IN ('REJECTED', 'FAILED')) = (failure_code IS NOT NULL)
           AND (failure_code IS NOT NULL) = (failure_reason IS NOT NULL)),
    CONSTRAINT ck_transactions_failure_code_format
        CHECK (failure_code IS NULL OR failure_code ~ '^[A-Z][A-Z0-9_]*$'),
    -- completed_at = end of the latest processing attempt; NULL only while PENDING.
    CONSTRAINT ck_transactions_completed_at
        CHECK ((status = 'PENDING') = (completed_at IS NULL)),
    -- attempt_count = number of processing attempts so far, including the current one.
    CONSTRAINT ck_transactions_attempt_count CHECK (attempt_count >= 1)
);

-- Account history including REJECTED and FAILED attempts (which have no ledger entries).
CREATE INDEX idx_transactions_source_created
    ON transactions (source_account_id, created_at DESC);
CREATE INDEX idx_transactions_destination_created
    ON transactions (destination_account_id, created_at DESC);

-- At most one live reversal per original. Contains reversal rows only.
-- REJECTED/FAILED reversal attempts do not occupy the slot, so a rejected
-- reversal can be attempted again with a new idempotency key.
-- Note: status in the predicate means status updates are not HOT updates.
CREATE UNIQUE INDEX uq_transactions_active_reversal
    ON transactions (reverses_transaction_id)
    WHERE reverses_transaction_id IS NOT NULL
      AND status IN ('PENDING', 'SUCCESS');

-- ---------------------------------------------------------------------
-- 6. Ledger entries (append-only; one DEBIT and one CREDIT per SUCCESS transaction)
-- ---------------------------------------------------------------------
CREATE TABLE ledger_entries (
    id             BIGINT        GENERATED ALWAYS AS IDENTITY,
    transaction_id UUID          NOT NULL,
    account_id     UUID          NOT NULL,
    entry_side     VARCHAR(6)    NOT NULL,
    amount         NUMERIC(19,2) NOT NULL,
    currency       VARCHAR(3)    NOT NULL,
    -- Informational snapshot written by the application; NOT validated by the database.
    balance_after  NUMERIC(19,2) NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_ledger_entries PRIMARY KEY (id),
    -- At most one DEBIT and one CREDIT per transaction.
    CONSTRAINT uq_ledger_entries_transaction_side UNIQUE (transaction_id, entry_side),
    -- Entry amount and currency must equal the transaction's, so both legs always match.
    CONSTRAINT fk_ledger_entries_transaction FOREIGN KEY (transaction_id, amount, currency)
        REFERENCES transactions (id, amount, currency) ON DELETE RESTRICT,
    -- Entry currency must equal the account's currency.
    CONSTRAINT fk_ledger_entries_account FOREIGN KEY (account_id, currency)
        REFERENCES accounts (id, currency) ON DELETE RESTRICT,
    CONSTRAINT ck_ledger_entries_side CHECK (entry_side IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_ledger_entries_amount CHECK (amount > 0)
);

-- Statements and reconciliation, newest first.
CREATE INDEX idx_ledger_entries_account ON ledger_entries (account_id, id DESC);

-- ---------------------------------------------------------------------
-- 7. Audit log (append-only)
-- ---------------------------------------------------------------------
CREATE TABLE audit_logs (
    id             BIGINT       GENERATED ALWAYS AS IDENTITY,
    occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_user_id  UUID,
    event_type     VARCHAR(50)  NOT NULL,
    entity_type    VARCHAR(30)  NOT NULL,
    entity_id      UUID,
    outcome        VARCHAR(10)  NOT NULL,
    reason         VARCHAR(255),
    details        JSONB        NOT NULL DEFAULT '{}'::jsonb,
    ip_address     INET,
    correlation_id VARCHAR(64),
    CONSTRAINT pk_audit_logs PRIMARY KEY (id),
    CONSTRAINT fk_audit_logs_actor FOREIGN KEY (actor_user_id)
        REFERENCES app_users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_audit_logs_event_type CHECK (event_type ~ '^[A-Z][A-Z_]*$'),
    CONSTRAINT ck_audit_logs_entity_type
        CHECK (entity_type IN ('CUSTOMER', 'USER', 'ACCOUNT', 'TRANSACTION', 'SYSTEM')),
    CONSTRAINT ck_audit_logs_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE', 'REJECTED')),
    CONSTRAINT ck_audit_logs_details CHECK (jsonb_typeof(details) = 'object')
);

CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id, occurred_at DESC);
CREATE INDEX idx_audit_logs_actor  ON audit_logs (actor_user_id, occurred_at DESC)
    WHERE actor_user_id IS NOT NULL;

-- ---------------------------------------------------------------------
-- 8. Database protections for financial integrity
--    These protect the structure of postings and the immutability of history
--    against application bugs. They do not replace application locking, and
--    they do not stop a table owner or superuser (use privileges for that).
-- ---------------------------------------------------------------------

-- 8.1 Append-only tables: no UPDATE, DELETE or TRUNCATE.
CREATE FUNCTION forbid_modification() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$;

CREATE TRIGGER trg_ledger_entries_append_only
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION forbid_modification();
CREATE TRIGGER trg_ledger_entries_no_truncate
    BEFORE TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_modification();

CREATE TRIGGER trg_audit_logs_append_only
    BEFORE UPDATE OR DELETE ON audit_logs
    FOR EACH ROW EXECUTE FUNCTION forbid_modification();
CREATE TRIGGER trg_audit_logs_no_truncate
    BEFORE TRUNCATE ON audit_logs
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_modification();

CREATE TRIGGER trg_transactions_no_delete
    BEFORE DELETE ON transactions
    FOR EACH ROW EXECUTE FUNCTION forbid_modification();
CREATE TRIGGER trg_transactions_no_truncate
    BEFORE TRUNCATE ON transactions
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_modification();

-- 8.2 Transactions: explicit status transitions and immutable core fields.
--     PENDING -> SUCCESS | REJECTED
--     FAILED  -> FAILED | SUCCESS | REJECTED   (a retry finalizes the same row)
--     SUCCESS and REJECTED are final. PENDING -> PENDING and PENDING -> FAILED
--     are deliberately not allowed: a PENDING row exists only inside one DB
--     transaction and technical failures roll it back.
--     Mutable columns: status, failure_code, failure_reason, attempt_count,
--                      completed_at, updated_at.
CREATE FUNCTION protect_transaction_rows() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status IN ('SUCCESS', 'REJECTED') THEN
        RAISE EXCEPTION 'transaction % is final (%) and cannot be modified', OLD.id, OLD.status
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    IF NOT (   (OLD.status = 'PENDING' AND NEW.status IN ('SUCCESS', 'REJECTED'))
            OR (OLD.status = 'FAILED'  AND NEW.status IN ('FAILED', 'SUCCESS', 'REJECTED'))) THEN
        RAISE EXCEPTION 'transaction %: status change % -> % is not allowed',
            OLD.id, OLD.status, NEW.status
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    IF (NEW.id, NEW.reference_no, NEW.transaction_type, NEW.amount, NEW.currency,
        NEW.source_account_id, NEW.destination_account_id, NEW.description,
        NEW.initiated_by_user_id, NEW.idempotency_key, NEW.request_hash,
        NEW.reverses_transaction_id, NEW.created_at)
       IS DISTINCT FROM
       (OLD.id, OLD.reference_no, OLD.transaction_type, OLD.amount, OLD.currency,
        OLD.source_account_id, OLD.destination_account_id, OLD.description,
        OLD.initiated_by_user_id, OLD.idempotency_key, OLD.request_hash,
        OLD.reverses_transaction_id, OLD.created_at)
    THEN
        RAISE EXCEPTION 'core fields of transaction % are immutable', OLD.id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_transactions_protect
    BEFORE UPDATE ON transactions
    FOR EACH ROW EXECUTE FUNCTION protect_transaction_rows();

-- 8.3 Posting structure, checked at COMMIT (deferred). Validates:
--     (1) PENDING never commits;
--     (2) account kinds match the transaction type;
--     (3) a REVERSAL targets a SUCCESS, non-reversal original with swapped accounts;
--     (4) a SUCCESS transaction has exactly one DEBIT on its source and one CREDIT
--         on its destination; any other status has no ledger entries.
--     It does NOT validate balances, balance_after, locking, or account status
--     (account status eligibility is an application rule checked under the row lock).
CREATE FUNCTION check_transaction_posting(p_transaction_id UUID) RETURNS VOID
LANGUAGE plpgsql AS $$
DECLARE
    t           transactions%ROWTYPE;
    o           transactions%ROWTYPE;
    v_src_sys   BOOLEAN;
    v_dst_sys   BOOLEAN;
    v_entries   INTEGER;
    v_debit_ok  INTEGER;
    v_credit_ok INTEGER;
BEGIN
    SELECT * INTO t FROM transactions WHERE id = p_transaction_id;

    IF t.status = 'PENDING' THEN
        RAISE EXCEPTION 'transaction % cannot be committed in PENDING state', t.id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    SELECT account_type_code = 'SYSTEM' INTO v_src_sys
      FROM accounts WHERE id = t.source_account_id;
    SELECT account_type_code = 'SYSTEM' INTO v_dst_sys
      FROM accounts WHERE id = t.destination_account_id;

    IF NOT (CASE t.transaction_type
                WHEN 'DEPOSIT'    THEN v_src_sys AND NOT v_dst_sys
                WHEN 'WITHDRAWAL' THEN NOT v_src_sys AND v_dst_sys
                WHEN 'TRANSFER'   THEN NOT v_src_sys AND NOT v_dst_sys
                ELSE NOT (v_src_sys AND v_dst_sys)
            END) THEN
        RAISE EXCEPTION 'transaction % (%): source/destination account kinds are invalid',
            t.id, t.transaction_type
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    IF t.transaction_type = 'REVERSAL' THEN
        SELECT * INTO o FROM transactions WHERE id = t.reverses_transaction_id;
        IF o.status IS DISTINCT FROM 'SUCCESS'
           OR o.transaction_type = 'REVERSAL'
           OR o.source_account_id IS DISTINCT FROM t.destination_account_id
           OR o.destination_account_id IS DISTINCT FROM t.source_account_id THEN
            RAISE EXCEPTION 'reversal % is not a valid mirror of a SUCCESS original transaction', t.id
                USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    END IF;

    SELECT count(*),
           count(*) FILTER (WHERE entry_side = 'DEBIT'  AND account_id = t.source_account_id),
           count(*) FILTER (WHERE entry_side = 'CREDIT' AND account_id = t.destination_account_id)
      INTO v_entries, v_debit_ok, v_credit_ok
      FROM ledger_entries
     WHERE transaction_id = t.id;

    IF t.status = 'SUCCESS' THEN
        IF v_entries <> 2 OR v_debit_ok <> 1 OR v_credit_ok <> 1 THEN
            RAISE EXCEPTION 'transaction % is SUCCESS but its ledger entries are not one DEBIT on the source and one CREDIT on the destination',
                t.id USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    ELSIF v_entries <> 0 THEN
        RAISE EXCEPTION 'transaction % has status % but has ledger entries', t.id, t.status
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
END;
$$;

CREATE FUNCTION trg_check_transaction_posting() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_TABLE_NAME = 'ledger_entries' THEN
        PERFORM check_transaction_posting(NEW.transaction_id);
    ELSE
        PERFORM check_transaction_posting(NEW.id);
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER ctrg_ledger_entries_posting
    AFTER INSERT ON ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION trg_check_transaction_posting();

CREATE CONSTRAINT TRIGGER ctrg_transactions_posting
    AFTER INSERT OR UPDATE OF status ON transactions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION trg_check_transaction_posting();