// PreToolUse guard for the feature-pipeline agents (.claude/agents/*.md).
// Registered in .claude/settings.json, not in the agents' frontmatter: frontmatter hooks are silently
// skipped when the folder is not trusted. So it runs for every session, and acts only on these agents.
// Exit 0 = no objection (normal permission rules still apply). Exit 2 = blocked.
// An internal error while guarding one of these agents also blocks.
import { execFileSync } from 'node:child_process'
import path from 'node:path'
import { findRoot, isTestPath, toRel } from './paths.mjs'

const ROLES = ['planner', 'coder', 'tester', 'reviewer']
let role = null

function block(reason) {
  console.error(`[agent-guard:${role}] ${reason}`)
  process.exit(2)
}

// ---- File rules -----------------------------------------------------------

function existsInHead(root, rel) {
  // -i style match: rel is lower-cased, so compare against the lower-cased tree listing.
  const dir = 'backend/src/main/resources/db/changelog'
  const out = execFileSync('git', ['ls-tree', '-r', '--name-only', 'HEAD', '--', dir], { cwd: root, encoding: 'utf8' })
  return out.toLowerCase().split('\n').includes(rel)
}

function checkWrite(root, file, cwd) {
  const rel = toRel(root, file, cwd)
  if (rel === null) block(`${file} is outside the repository.`)
  if (rel === '.git' || rel.startsWith('.git/')) block('Git internals are off limits.')

  if (role === 'planner') {
    if (!/^docs\/specs\/[^/]+\.md$/.test(rel)) block('The planner may only write docs/specs/<name>.md.')
  } else if (role === 'tester') {
    if (!isTestPath(rel)) {
      block(`${rel} is not a test file. The tester never changes product code: report the bug instead of fixing it.`)
    }
  } else if (role === 'coder') {
    if (isTestPath(rel)) block(`${rel} belongs to the tester. If a test looks wrong, say so in your report.`)
    if (rel.startsWith('docs/specs/')) block('The spec is fixed. Report a SPEC GAP instead of editing it.')
    if (rel.startsWith('docs/briefs/')) block('Briefs record what the user asked for. They are off limits.')
    if (rel.startsWith('.claude/')) block('Agent configuration is off limits.')
    if (/(^|\/)\.env/.test(rel) || rel === 'deploy.ps1') block(`${rel} is off limits.`)
    if (rel.startsWith('backend/src/main/resources/db/changelog/')
        && !rel.endsWith('/db.changelog-master.yaml') && existsInHead(root, rel)) {
      block('Committed Liquibase changelogs are immutable. Add a new numbered file instead.')
    }
  } else {
    block(`The ${role} may not write files.`)
  }
}

// ---- Shell rules: a small allowlist, parsed quote-aware -----------------------

/** Split into [{ words, op }] where op is the operator before the segment. */
function parse(command) {
  const src = command.replace(/ 2>&1(?=\s|$)/g, ' ').trim()
  const segments = [{ words: [], op: null }]
  let word = null
  const endWord = () => { if (word !== null) segments.at(-1).words.push(word); word = null }
  for (let i = 0; i < src.length; i++) {
    const c = src[i]
    if (c === "'" || c === '"') {
      const end = src.indexOf(c, i + 1)
      if (end < 0) block('Unbalanced quotes.')
      const body = src.slice(i + 1, end)
      if (c === '"' && /[$`\\]/.test(body)) block('No $, backtick or backslash inside double quotes.')
      word = (word ?? '') + body
      i = end
    } else if (c === '&' && src[i + 1] === '&') {
      endWord(); segments.push({ words: [], op: '&&' }); i++
    } else if (c === '|' && src[i + 1] !== '|' && src[i + 1] !== '&') {
      endWord(); segments.push({ words: [], op: '|' })
    } else if (/[;&|<>()$`\\\r\n{}*?~!]/.test(c) || (c === '#' && word === null)) {
      block(`Shell character ${JSON.stringify(c)} is not allowed. Use one plain command (&& and | are fine), `
        + 'forward slashes, and Read/Grep/Glob for files.')
    } else if (/\s/.test(c)) {
      endWord()
    } else {
      word = (word ?? '') + c
    }
  }
  endWord()
  return segments
}

const GIT_READ = new Set(['diff', 'status', 'log', 'show', 'ls-files', 'blame', 'merge-base', 'rev-parse'])
const MVN_GOALS = new Set(['clean', 'compile', 'test-compile', 'test'])
const MVN_FLAGS = /^(-q|-B|-o|-e|-ntp|-Dtest=[\w.,#+-]+|-Dsurefire\.[\w.]+=[\w.,-]+|-DtrimStackTrace=(true|false))$/

function gitRead(w) {
  // --output writes a file; --ext-diff and --textconv run external programs.
  return w[0] === 'git'
    && (GIT_READ.has(w[1]) || (w[1] === 'branch' && w[2] === '--show-current' && w.length === 3))
    && !w.some(a => /^--(outp|ext-d|textc)/.test(a))
}

function maven(w) {
  if (w[0] !== 'mvn') return false
  const args = w.slice(1)
  const f = args.indexOf('-f')
  if (f >= 0 && ['backend', 'backend/pom.xml'].includes(args[f + 1])) args.splice(f, 2)
  return args.some(a => MVN_GOALS.has(a)) && args.every(a => MVN_GOALS.has(a) || MVN_FLAGS.test(a))
}

function npm(w) {
  if (w[0] !== 'npm') return null
  const args = w.slice(1)
  if (args[0] === '--prefix' && args[1] === 'frontend') args.splice(0, 2)
  return args
}

const vitestArgs = args => args.every(a => /^[\w./@ -]+$/.test(a) && (!a.startsWith('-') || a === '-t' || a === '--reporter=verbose'))

function frontendTest(w) {
  if (w[0] === 'npx' && w[1] === 'vitest' && w[2] === 'run') return vitestArgs(w.slice(3))
  const args = npm(w)
  if (!args) return false
  const rest = args[0] === 'test' ? args.slice(1) : args[0] === 'run' && args[1] === 'test' ? args.slice(2) : null
  return rest !== null && (rest.length === 0 || (rest[0] === '--' && vitestArgs(rest.slice(1))))
}

function frontendBuild(w) {
  return ['run build', 'install', 'ci'].includes(npm(w)?.join(' '))
}

function checkShell(root, command, startCwd) {
  let cwd = startCwd
  for (const { words: w, op } of parse(command)) {
    if (w.length === 0) block('Empty command.')
    if (op === '|') {
      if (!['head', 'tail', 'grep'].includes(w[0])) block('Pipes may only go to head, tail or grep.')
      continue
    }
    if (w[0] === 'cd' && w.length === 2) {
      // Git Bash spells C:\x as /c/x.
      const target = w[1].replace(/^\/([a-zA-Z])(?=\/|$)/, '$1:')
      if (toRel(root, target, cwd) === null) block('cd must stay inside the repository.')
      cwd = path.resolve(cwd, target)
      continue
    }
    if (gitRead(w)) continue
    if ((role === 'coder' || role === 'tester') && (maven(w) || frontendTest(w))) continue
    if (role === 'coder' && frontendBuild(w)) continue
    if (role === 'coder' && w[0] === 'git' && ['rm', 'mv'].includes(w[1]) && w.length > 2) {
      const files = w.slice(2)
      if (files.some(f => f.startsWith('-') || f.startsWith(':'))) block(`git ${w[1]} takes plain file paths only.`)
      files.forEach(f => checkWrite(root, f, cwd))
      continue
    }
    block(`"${w.join(' ')}" is not on the ${role}'s command allowlist.`)
  }
}

// ---- Entry point ------------------------------------------------------------

try {
  let raw = ''
  for await (const chunk of process.stdin) raw += chunk
  const input = JSON.parse(raw)
  if (!ROLES.includes(input.agent_type)) process.exit(0) // the main conversation, or another agent
  role = input.agent_type
  const cwd = input.cwd
  const root = findRoot(cwd)
  if (input.tool_name === 'Bash') {
    if (role === 'planner') block('The planner has no shell.')
    checkShell(root, input.tool_input.command, cwd)
  } else if (['Write', 'Edit'].includes(input.tool_name)) {
    checkWrite(root, input.tool_input.file_path, cwd)
  } else {
    block(`${input.tool_name} is not available to the ${role}.`)
  }
} catch (err) {
  if (role === null) throw err
  block(`Guard error, blocking to be safe: ${err.message}`)
}
