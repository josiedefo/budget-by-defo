// Prints one hash over every non-test file (tracked + untracked, minus gitignored).
// /budget-feature compares it before and after the tester and reviewer run: tests are arbitrary code,
// so this catches a product-code change that the per-command guard could not see.
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { findRoot, isTestPath } from './paths.mjs'

const root = findRoot(process.cwd())
const files = execFileSync('git', ['ls-files', '-z', '-co', '--exclude-standard'], { cwd: root, encoding: 'utf8' })
  .split('\0').filter(f => f && !isTestPath(f.toLowerCase()))
const hash = createHash('sha256')
for (const f of [...new Set(files)].sort()) {
  const full = path.join(root, f)
  hash.update(f + '\0')
  hash.update(existsSync(full) ? readFileSync(full) : 'deleted')
}
console.log(hash.digest('hex'))
