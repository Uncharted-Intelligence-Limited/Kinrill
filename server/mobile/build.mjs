import { build } from 'esbuild'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = fileURLToPath(new URL('.', import.meta.url))
await build({
  absWorkingDir: here, entryPoints: ['engine.mjs'], outfile: resolve(process.argv[2]),
  bundle: true, platform: 'browser', format: 'iife', target: 'chrome110', minify: true,
  inject: ['./globals.mjs'],
  define: { global: 'globalThis', 'process.env.NODE_ENV': '"production"' },
  alias: { fs: './unsupported.mjs', '@orca-so/whirlpools-core': './unsupported.mjs', 'node:crypto': './hash.mjs' },
  plugins: [{
    name: 'exclude-server-storage',
    setup(ctx) {
      ctx.onResolve({ filter: /\/approval\.mjs$/ }, () => ({ path: resolve(here, 'shared.mjs') }))
    },
  }],
})
