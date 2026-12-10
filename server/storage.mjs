import { mkdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { DatabaseSync } from 'node:sqlite'

let database

export function storage() {
  if (database) return database
  const path = resolve(process.env.KINRILL_APPROVAL_DB || process.env.FAMILYVAULT_APPROVAL_DB || 'server/.data/approvals.sqlite')
  mkdirSync(dirname(path), { recursive: true })
  database = new DatabaseSync(path)
  database.exec(`
    CREATE TABLE IF NOT EXISTS approval (id TEXT PRIMARY KEY, expires INTEGER NOT NULL, transaction_json TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS family_budget (
      family TEXT PRIMARY KEY,
      amount TEXT NOT NULL,
      revision INTEGER NOT NULL,
      signature TEXT NOT NULL
    );
  `)
  return database
}
