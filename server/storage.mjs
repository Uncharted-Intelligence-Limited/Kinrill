import { AsyncLocalStorage } from 'node:async_hooks'
import { mkdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { DatabaseSync } from 'node:sqlite'

let database
const requestStorage = new AsyncLocalStorage()

export function storage() {
  const scoped = requestStorage.getStore()
  if (scoped) return scoped
  if (database) return database
  const path = resolve(process.env.KINRILL_APPROVAL_DB || process.env.FAMILYVAULT_APPROVAL_DB || 'server/.data/approvals.sqlite')
  mkdirSync(dirname(path), { recursive: true })
  const local = new DatabaseSync(path)
  initializeSchema(local)
  database = local
  return database
}

export function withStorage(database, request) {
  return requestStorage.run(database, request)
}

export function initializeSchema(database) {
  database.exec(`
    CREATE TABLE IF NOT EXISTS approval (id TEXT PRIMARY KEY, expires INTEGER NOT NULL, transaction_json TEXT NOT NULL);
    CREATE TABLE IF NOT EXISTS approval_inbox (
      id TEXT PRIMARY KEY,
      family TEXT NOT NULL,
      requester TEXT NOT NULL,
      expires INTEGER NOT NULL,
      signed_json TEXT NOT NULL
    );
    CREATE INDEX IF NOT EXISTS approval_inbox_family_expiry ON approval_inbox (family, expires, id);
    CREATE TABLE IF NOT EXISTS family_budget (
      family TEXT PRIMARY KEY,
      amount TEXT NOT NULL,
      revision INTEGER NOT NULL,
      signature TEXT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS family_earnings_plan (
      family TEXT PRIMARY KEY,
      percent INTEGER CHECK (percent BETWEEN 0 AND 100),
      revision INTEGER NOT NULL,
      signature TEXT NOT NULL
    );
  `)
}
