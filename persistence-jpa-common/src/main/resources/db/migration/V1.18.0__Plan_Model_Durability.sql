-- #1395 plan model durability: plan_item fields, compound definitions, plan model state

ALTER TABLE plan_item ADD COLUMN plan_item_type VARCHAR(20) NOT NULL DEFAULT 'PRIMITIVE';
ALTER TABLE plan_item ADD COLUMN parent_compound_id VARCHAR(255);
ALTER TABLE plan_item ADD COLUMN completion_semantics VARCHAR(50);
ALTER TABLE plan_item ADD COLUMN dispatch_mode VARCHAR(20);
ALTER TABLE plan_item ADD COLUMN planning_strategy VARCHAR(255);
ALTER TABLE plan_item ADD COLUMN repeatable BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE plan_item ADD COLUMN variant_id VARCHAR(255);
ALTER TABLE plan_item ADD COLUMN compensation BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE plan_item ADD COLUMN compensates_item_id VARCHAR(36);
ALTER TABLE plan_item ADD COLUMN priority INTEGER NOT NULL DEFAULT 0;

CREATE TABLE compound_definition (
    compound_id          VARCHAR(255) NOT NULL,
    case_id              UUID         NOT NULL,
    name                 VARCHAR(255),
    status               VARCHAR(50)  NOT NULL,
    generation           INTEGER      NOT NULL,
    parent_compound_id   VARCHAR(255),
    completion_semantics VARCHAR(50),
    dispatch_mode        VARCHAR(20),
    planning_strategy    VARCHAR(255),
    repeatable           BOOLEAN      NOT NULL,
    scoped_bindings      TEXT,
    children             TEXT,
    tenancy_id           VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_compound_definition PRIMARY KEY (compound_id)
);

CREATE INDEX idx_compound_def_case ON compound_definition (case_id);

CREATE TABLE plan_model_state (
    case_id                      UUID          NOT NULL,
    focus                        VARCHAR(500),
    focus_rationale              VARCHAR(1000),
    resource_budget              TEXT,
    requires_threshold_triggered TEXT,
    configured                   BOOLEAN       NOT NULL,
    tenancy_id                   VARCHAR(64)   NOT NULL,
    CONSTRAINT pk_plan_model_state PRIMARY KEY (case_id)
);
