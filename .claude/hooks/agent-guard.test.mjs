// Run: node --test .claude/hooks/agent-guard.test.mjs
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../..')

function run(role, tool_name, tool_input) {
  return new Promise((resolve, reject) => {
    const p = spawn(process.execPath, [path.join(here, 'agent-guard.mjs')], { stdio: ['pipe', 'ignore', 'ignore'] })
    p.on('error', reject)
    p.on('close', resolve)
    p.stdin.end(JSON.stringify({ cwd: root, agent_type: role, tool_name, tool_input }))
  })
}

/** Check every case, six at a time, and report all mismatches together. */
async function expectAll(call, role, ok, no) {
  const queue = [...ok.map(c => [c, 0]), ...no.map(c => [c, 2])]
  const wrong = []
  await Promise.all(Array.from({ length: 6 }, async () => {
    while (queue.length) {
      const [c, want] = queue.shift()
      const got = await call(role, c)
      if (got !== want) wrong.push(`${want ? 'should block' : 'should allow'}: ${JSON.stringify(c)} (exit ${got})`)
    }
  }))
  assert.deepEqual(wrong, [])
}
const sh = (role, command) => run(role, 'Bash', { command })
const wr = (role, file) => run(role, 'Edit', { file_path: path.join(root, file) })

const SERVICE = 'backend/src/main/java/com/budget/service/BudgetService.java'
const JTEST = 'backend/src/test/java/com/budget/service/BudgetServiceTest.java'
const VTEST = 'frontend/src/stores/__tests__/transaction.test.js'
const CHANGELOG = 'backend/src/main/resources/db/changelog/'

const files = {
  planner: { ok: ['docs/specs/2026-01-01-x.md'], no: [SERVICE, 'CLAUDE.md', 'docs/briefs/x.md', 'docs/specs/../../CLAUDE.md', JTEST] },
  coder: {
    ok: [SERVICE, 'frontend/src/App.vue', 'CLAUDE.md', CHANGELOG + '999-new.yaml', CHANGELOG + 'db.changelog-master.yaml'],
    no: [JTEST, VTEST, 'docs/specs/x.md', 'docs/briefs/x.md', '.claude/settings.json', 'deploy.ps1', '.env', '.git/config',
      CHANGELOG + '021-add-closed-date-to-savings-fund.yaml', '../outside.txt']
  },
  tester: {
    ok: [JTEST, VTEST, 'frontend/tests/setup.js', 'frontend/src/views/X.spec.js'],
    no: [SERVICE, 'frontend/src/App.vue', 'backend/pom.xml', 'frontend/package.json', 'docs/specs/x.md',
      'backend/src/test/../main/java/com/budget/X.java', '.claude/hooks/agent-guard.mjs', 'BACKEND/SRC/MAIN/x.java']
  },
  reviewer: { ok: [], no: [SERVICE, JTEST, 'docs/specs/x.md'] }
}
const gitReads = ['git diff abc123', 'git status --porcelain --untracked-files=all', 'git log --oneline -5 | head -3',
  'git diff main -- "frontend/src/App.vue"', 'git branch --show-current']
const tests = ['mvn -q -f backend test', 'mvn -f backend test -Dtest=BudgetServiceTest#a+b 2>&1 | tail -40',
  'cd backend && mvn test', 'npm --prefix frontend test', 'cd frontend && npx vitest run src/stores/__tests__/transaction.test.js',
  'npm --prefix frontend test -- -t "copies items"', "mvn -f backend test | grep -E 'Tests run|ERROR'"]
const never = ['rm -rf backend', 'git commit -m x', 'git push', 'git checkout -- .', 'git stash', 'git branch -D main',
  'git diff --output=backend/pom.xml', 'git -c core.pager=x log', 'echo x > a.txt', 'git log; rm x', 'git log & rm x',
  'git log\nrm x', 'git log $(rm x)', 'git log "$(rm x)"', 'git log `rm x`', 'git log | tee a', 'git log || rm x',
  "sed -i s/a/b/ backend/pom.xml", "node -e 'x'", 'python x.py', 'powershell ./deploy.ps1', './deploy.ps1',
  'mvn -f backend exec:exec', 'mvn spring-boot:run', 'npm install left-pad', 'npx cowsay', 'cd .. && git status',
  'FOO=1 mvn test', 'npm --prefix frontend test -- --config=x.js', 'git log #x', 'git log "unbalanced', '']
const commands = {
  planner: { ok: [], no: [...gitReads, ...tests, ...never] },
  coder: { ok: [...gitReads, ...tests, 'npm --prefix frontend run build', 'npm --prefix frontend install', `git rm ${SERVICE}`],
    no: [...never, `git rm ${JTEST}`, 'git rm -r backend', `git mv ${JTEST} ${SERVICE}`] },
  tester: { ok: [...gitReads, ...tests], no: [...never, `git rm ${SERVICE}`, `git rm ${JTEST}`, 'npm --prefix frontend install'] },
  reviewer: { ok: gitReads, no: [...tests, ...never] }
}

for (const role of Object.keys(files)) {
  test(`${role}: file rules`, () => expectAll(wr, role, files[role].ok, files[role].no))
  test(`${role}: shell rules`, () => expectAll(sh, role, commands[role].ok, commands[role].no))
}

test('fails closed', async () => {
  assert.equal(await run('tester', 'Bash', {}), 2)
  assert.equal(await run('tester', 'PowerShell', { command: 'git status' }), 2)
})

test('leaves the main conversation and other agents alone', async () => {
  assert.equal(await run(undefined, 'Bash', { command: 'git push' }), 0)
  assert.equal(await run('general-purpose', 'Edit', { file_path: path.join(root, SERVICE) }), 0)
})
