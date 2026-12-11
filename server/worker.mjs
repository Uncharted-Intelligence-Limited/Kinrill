import { DurableObject } from 'cloudflare:workers'
import { httpServerHandler } from 'cloudflare:node'
import { createApiServer } from './api.mjs'
import { initializeSchema, withStorage } from './storage.mjs'
import walletIcon from './wallet-icon.webp'

const api = httpServerHandler(createApiServer(Buffer.from(walletIcon)))

export class ReviewApi extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env)
    const sql = ctx.storage.sql
    this.database = {
      exec: (statement) => sql.exec(statement),
      prepare: (statement) => ({
        get: (...params) => sql.exec(statement, ...params).next().value,
        all: (...params) => sql.exec(statement, ...params).toArray(),
        run: (...params) => {
          sql.exec(statement, ...params).toArray()
          // SQLite changes() counts table rows, excluding indexes.
          return sql.exec('SELECT changes() AS changes').one()
        },
      }),
    }
    initializeSchema(this.database)
  }

  fetch(request) {
    return withStorage(this.database, () => api.fetch(request, this.env, this.ctx))
  }
}

export default {
  fetch(request, env) {
    return env.REVIEW_API.getByName('devnet').fetch(request)
  },
}
