import { describe, it, expect, beforeEach } from 'vitest';
import { env } from 'cloudflare:test';
import { sql, exec } from './helpers.js';
import migration from '../migrations/0016_owner_name_follows_id.sql?raw';

/**
 * `owner` is the owner's name, and it always agrees with `owner_id`.
 *
 * Matt: "Why doesn't it have my name?!" #52 made `owner_id` the owner and
 * stopped writing `owner`, so every deck and card added since 2026-10-08
 * had a blank name. Anything that still filtered on the name, a query, a
 * skill or the web's owner filter, silently left those rows out. Sac
 * Attack went missing from a list of Matt's decks that way.
 *
 * Triggers keep the name in step with the id, whatever code path writes
 * the row, and the migration fills in the rows already left blank.
 */
describe('0016: the owner name follows the owner id', () => {
  const DECK = 9160;
  const slug = async (id) => (await sql('SELECT slug FROM users WHERE id = ?', id))[0].slug;

  beforeEach(async () => {
    await exec(`DELETE FROM decks WHERE id IN (${DECK}, ${DECK + 1})`);
    await exec(`DELETE FROM cards WHERE name_norm = 'owner name test card'`);
  });

  it('a deck written with only an owner id gets that owner\'s name', async () => {
    await env.DB.prepare(`INSERT INTO decks (id, name, key, owner_id, is_proxy, card_count, owned_count)
      VALUES (?1, 'Sac Attack', 'sacattak', 1, 0, 0, 0)`).bind(DECK).run();
    const [deck] = await sql('SELECT owner FROM decks WHERE id = ?', DECK);
    expect(deck.owner, 'a new deck was left without its owner\'s name').toBe(await slug(1));
  });

  it('a card written with only an owner id gets that owner\'s name', async () => {
    await env.DB.prepare(`INSERT INTO cards (qty, name, name_norm, scryfall_id, finish, owner_id)
      VALUES (1, 'Owner Name Test Card', 'owner name test card', 'owner-name-test', 'nonfoil', 3)`).run();
    const [card] = await sql(`SELECT owner FROM cards WHERE name_norm = 'owner name test card'`);
    expect(card.owner, 'a new card was left without its owner\'s name').toBe(await slug(3));
  });

  it('moving a deck to another owner moves the name with it', async () => {
    await env.DB.prepare(`INSERT INTO decks (id, name, key, owner_id, is_proxy, card_count, owned_count)
      VALUES (?1, 'Moved', 'movedeck', 1, 0, 0, 0)`).bind(DECK).run();
    await exec(`UPDATE decks SET owner_id = 3 WHERE id = ${DECK}`);
    const [deck] = await sql('SELECT owner FROM decks WHERE id = ?', DECK);
    expect(deck.owner, 'the name still names the old owner').toBe(await slug(3));
  });

  it('the migration fills in names already left blank', async () => {
    await env.DB.prepare(`INSERT INTO decks (id, name, key, owner_id, is_proxy, card_count, owned_count)
      VALUES (?1, 'Blank', 'blankdek', 1, 0, 0, 0)`).bind(DECK + 1).run();
    await exec(`UPDATE decks SET owner = NULL WHERE id = ${DECK + 1}`);
    const [blank] = await sql('SELECT owner FROM decks WHERE id = ?', DECK + 1);
    expect(blank.owner, 'the row is not blank, so this proves nothing').toBeNull();

    await env.DB.batch(statements(migration).map((s) => env.DB.prepare(s)));

    const [deck] = await sql('SELECT owner FROM decks WHERE id = ?', DECK + 1);
    expect(deck.owner, 'the migration left a blank name').toBe(await slug(1));
    const left = await sql(`SELECT (SELECT COUNT(*) FROM decks WHERE owner IS NULL AND owner_id IS NOT NULL)
                                 + (SELECT COUNT(*) FROM cards WHERE owner IS NULL AND owner_id IS NOT NULL) AS n`);
    expect(left[0].n, 'rows with an owner id but no name remain').toBe(0);
  });
});

/** Statements in the migration: UPDATEs, each ending in a semicolon, then triggers ending in END. */
function statements(text) {
  const clean = text.split('\n').map((l) => l.replace(/--.*$/, '')).join('\n');
  const out = [];
  let buf = '';
  for (const part of clean.split(';')) {
    buf += `${part};`;
    if (/CREATE\s+TRIGGER/i.test(buf) && !/\bEND\s*;$/i.test(buf.trim())) continue;
    const s = buf.trim().replace(/;$/, '').trim();
    if (s) out.push(s);
    buf = '';
  }
  return out;
}
