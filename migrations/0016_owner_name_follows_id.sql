-- Matt: "Why doesn't it have my name?!"
--
-- #52 made owner_id the owner and stopped writing the owner name, so every
-- deck and card added since 2026-10-08 had a blank owner. Anything still
-- filtering on the name left those rows out: Sac Attack went missing from
-- a list of Matt's decks that way.
--
-- The name now follows the id: these fill in the blanks, and the triggers
-- set it on every insert and every change of owner_id, whatever code path
-- writes the row.

UPDATE decks SET owner = (SELECT slug FROM users WHERE users.id = decks.owner_id)
 WHERE owner_id IS NOT NULL AND owner IS NOT (SELECT slug FROM users WHERE users.id = decks.owner_id);

UPDATE cards SET owner = (SELECT slug FROM users WHERE users.id = cards.owner_id)
 WHERE owner_id IS NOT NULL AND owner IS NOT (SELECT slug FROM users WHERE users.id = cards.owner_id);

CREATE TRIGGER IF NOT EXISTS decks_owner_name_on_insert AFTER INSERT ON decks
WHEN NEW.owner_id IS NOT NULL
BEGIN
  UPDATE decks SET owner = (SELECT slug FROM users WHERE id = NEW.owner_id) WHERE id = NEW.id;
END;

CREATE TRIGGER IF NOT EXISTS decks_owner_name_on_update AFTER UPDATE OF owner_id ON decks
WHEN NEW.owner_id IS NOT NULL
BEGIN
  UPDATE decks SET owner = (SELECT slug FROM users WHERE id = NEW.owner_id) WHERE id = NEW.id;
END;

CREATE TRIGGER IF NOT EXISTS cards_owner_name_on_insert AFTER INSERT ON cards
WHEN NEW.owner_id IS NOT NULL
BEGIN
  UPDATE cards SET owner = (SELECT slug FROM users WHERE id = NEW.owner_id) WHERE id = NEW.id;
END;

CREATE TRIGGER IF NOT EXISTS cards_owner_name_on_update AFTER UPDATE OF owner_id ON cards
WHEN NEW.owner_id IS NOT NULL
BEGIN
  UPDATE cards SET owner = (SELECT slug FROM users WHERE id = NEW.owner_id) WHERE id = NEW.id;
END;
