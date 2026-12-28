// Shared path helpers for the feature-pipeline guardrails.
import { existsSync } from 'node:fs'
import path from 'node:path'

/** Nearest ancestor containing .git (a directory in a checkout, a file in a worktree). */
export function findRoot(start) {
  let dir = path.resolve(start)
  while (!existsSync(path.join(dir, '.git'))) {
    const parent = path.dirname(dir)
    if (parent === dir) throw new Error(`no git root above ${start}`)
    dir = parent
  }
  return dir
}

/** Repo-relative, forward-slashed, lower-cased (Windows paths are case-insensitive). Null if outside. */
export function toRel(root, file, cwd = root) {
  const rel = path.relative(root, path.resolve(cwd, file))
  if (rel.startsWith('..') || path.isAbsolute(rel)) return null
  return rel.replaceAll('\\', '/').toLowerCase()
}

/** The files the tester owns. Everything else is product code. */
export function isTestPath(rel) {
  return rel.startsWith('backend/src/test/')
    || rel.startsWith('frontend/tests/')
    || /^frontend\/src\/(.+\/)?__tests__\//.test(rel)
    || /^frontend\/src\/.+\.(test|spec)\.js$/.test(rel)
}
