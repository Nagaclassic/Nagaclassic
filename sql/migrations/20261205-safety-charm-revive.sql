-- Run once against the existing NagaClassic database before starting this server build.
-- Existing characters keep their stats/items; the new entitlement defaults to false.
ALTER TABLE characters ADD COLUMN safetyCharmRevive TINYINT(1) NOT NULL DEFAULT 0;
