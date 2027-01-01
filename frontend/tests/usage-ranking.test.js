import { describe, it, expect } from 'vitest'
import { readFileSync, mkdtempSync, rmSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { LABELS, parseLines, rankActions, formatRanking, run } from '../scripts/usage-ranking.mjs'

const FRONTEND = join(dirname(fileURLToPath(import.meta.url)), '..')

// The spec's "Kinds of action" table
const SPEC_LABELS = {
  TRANSACTION_ADDED: 'Added a transaction, one at a time',
  TRANSACTION_CATEGORIZED: 'Categorized a transaction, one at a time',
  TRANSACTION_RECATEGORIZED: "Changed a transaction's category or budget item",
  TRANSACTION_AMOUNT_CHANGED: "Changed a transaction's amount",
  TRANSACTION_DATE_CHANGED: "Changed a transaction's date",
  TRANSACTION_MERCHANT_CHANGED: "Changed a transaction's merchant",
  TRANSACTION_NOTE_CHANGED: "Changed a transaction's note",
  TRANSACTION_TYPE_CHANGED: 'Switched a transaction between income and expense',
  TRANSACTION_DELETED: 'Deleted a transaction, one at a time',
  TRANSACTIONS_BULK_DELETED: 'Deleted several transactions at once',
  TRANSACTIONS_IMPORTED: 'Imported transactions',
  ITEM_ADDED: 'Added a budget item',
  ITEM_RENAMED: 'Renamed a budget item',
  ITEM_PLANNED_AMOUNT_CHANGED: 'Edited a planned amount',
  ITEM_EXCLUSION_CHANGED: 'Included or excluded a budget item',
  ITEM_KEY_CHANGED: 'Marked or unmarked a key item',
  ITEM_DELETED: 'Deleted a budget item',
  SECTION_ADDED: 'Added a section',
  SECTION_EDITED: 'Edited a section',
  SECTION_DELETED: 'Deleted a section',
  MONTH_CREATED: 'Created a month',
  MONTH_COPIED: "Copied a month's budget",
  PLAN_CREATED: 'Created a plan',
  PLAN_EDITED: 'Edited a plan',
  PLAN_DELETED: 'Deleted a plan',
  SALARY_ADDED: 'Added a salary',
  SALARY_EDITED: 'Edited a salary',
  SALARY_DELETED: 'Deleted a salary',
  RECURRING_PAYMENT_ADDED: 'Added a recurring payment',
  RECURRING_PAYMENT_EDITED: 'Edited a recurring payment',
  RECURRING_PAYMENT_DELETED: 'Deleted a recurring payment',
  SAVINGS_ACCOUNT_ADDED: 'Added a savings account',
  SAVINGS_ACCOUNT_BALANCE_CHANGED: "Updated a savings account's balance",
  SAVINGS_ACCOUNT_DETAILS_CHANGED: "Changed a savings account's details",
  SAVINGS_ACCOUNT_DELETED: 'Deleted a savings account',
  ACCOUNT_DEPOSIT_LOGGED: 'Logged a savings account deposit',
  ACCOUNT_WITHDRAWAL_LOGGED: 'Logged a savings account withdrawal',
  ACCOUNT_LINKED: 'Linked a transaction to a savings account, one at a time',
  ACCOUNT_ITEM_BULK_LINKED: "Linked a budget item's transactions to a savings account at once",
  ACCOUNT_SELECTION_BULK_LINKED: 'Linked selected transactions to a savings account at once',
  ACCOUNT_ENTRY_EDITED: 'Edited a savings account entry',
  ACCOUNT_UNLINKED: 'Unlinked a transaction from a savings account',
  ACCOUNT_ENTRY_DELETED: 'Deleted a savings account entry',
  FUND_ADDED: 'Added a savings fund',
  FUND_EDITED: 'Edited a savings fund',
  FUND_CLOSED: 'Closed a savings fund',
  FUND_DELETED: 'Deleted a savings fund',
  FUND_DEPOSIT_LOGGED: 'Added money to a savings fund',
  FUND_WITHDRAWAL_LOGGED: 'Withdrew money from a savings fund',
  FUND_MONEY_MOVED: 'Moved money between savings funds',
  FUND_PAID_OUT: 'Paid out a savings fund',
  FUND_ENTRY_EDITED: 'Edited a savings fund entry',
  FUND_LINKED: 'Linked a transaction to a savings fund, one at a time',
  FUND_ITEM_BULK_LINKED: "Linked a budget item's transactions to a savings fund at once",
  FUND_SELECTION_BULK_LINKED: 'Linked selected transactions to a savings fund at once',
  FUND_UNLINKED: 'Unlinked a transaction from a savings fund',
  FUND_ENTRY_DELETED: 'Deleted a savings fund entry',
  // spec 2026-12-31-net-worth-and-savings-by-goal
  NET_WORTH_ITEM_ADDED: 'Added a net worth item',
  NET_WORTH_ITEM_EDITED: 'Edited a net worth item',
  NET_WORTH_ITEM_DELETED: 'Deleted a net worth item',
  NET_WORTH_VALUES_SAVED: 'Saved net worth values'
}

const PREFIX = '/aws/apprunner/budget-by-defo-service/'
const APP = `${PREFIX}abc123/application`
const NOW = new Date('2027-02-01T12:00:00Z')

const at = (clock) => Date.parse(`2027-01-10T${clock}Z`)
const actions = (code, ...clocks) => clocks.map((c) => ({ code, time: at(c) }))
const line = (iso, code) => `BUDGET_USAGE v1 at=${iso} action=${code}`
const logged = (clock, code) =>
  `2027-01-10T${clock}Z  INFO 1 --- [exec-1] c.budget.usage.UsageRecorder : `
  + `${line(`2027-01-10T${clock}.000Z`, code)}\n`
const kind = (result, code) => result.ranking.find((k) => k.code === code)

/** A fake AWS CLI: `groups` maps a log group name to { retention, messages }. */
function fakeAws(groups, { fail } = {}) {
  const calls = []
  const aws = async (args) => {
    calls.push(args)
    if (fail && args[1] === fail) {
      throw Object.assign(new Error('exit 255'), { stderr: 'ExpiredToken: the session has expired' })
    }
    if (args[1] === 'describe-log-groups') {
      return JSON.stringify({
        logGroups: Object.entries(groups).map(([logGroupName, g]) =>
          ({ logGroupName, retentionInDays: g.retention }))
      })
    }
    if (args[1] === 'filter-log-events') {
      return JSON.stringify(groups[args[args.indexOf('--log-group-name') + 1]].messages)
    }
    throw new Error(`unexpected command ${args.join(' ')}`)
  }
  return { aws, calls }
}

async function runWith(fake, args = []) {
  const out = []
  const err = []
  const code = await run({
    args, aws: fake.aws, now: NOW, out: (t) => out.push(t), err: (t) => err.push(t)
  })
  return { code, out: out.join('\n'), err: err.join('\n') }
}

const good = (messages, retention = 365) => fakeAws({ [APP]: { retention, messages } })

describe('grouping and ranking', () => {
  it('AC-23: a 30 minute gap continues a sitting, a longer one starts a new one', () => {
    const result = rankActions(actions('A', '10:00:00', '10:30:00', '11:00:01'))
    expect(result.sittings).toBe(2)
    expect(kind(result, 'A')).toMatchObject({ total: 3, sittings: 2, most: 2 })
  })

  it('AC-23: 30 minutes and 1 millisecond starts a new sitting', () => {
    const result = rankActions(actions('A', '10:00:00.000', '10:30:00.001'))
    expect(result.sittings).toBe(2)
  })

  it('AC-24: a sitting is made of all actions, whatever their kind', async () => {
    const messages = ['TRANSACTION_CATEGORIZED', 'ACCOUNT_LINKED', 'TRANSACTION_CATEGORIZED', 'ACCOUNT_LINKED',
      'TRANSACTION_CATEGORIZED'].map((code, i) => logged(`10:0${i}:00`, code))
    const { out } = await runWith(good(messages))
    expect(out).toContain(
      'Categorized a transaction, one at a time: 3 times in 1 sitting, up to 3 in one sitting')
  })

  it('AC-25: other actions bridge the gap between two of a kind', () => {
    const result = rankActions([
      ...actions('A', '10:00:00', '10:50:00'),
      ...actions('B', '10:25:00')
    ])
    expect(result.sittings).toBe(1)
    expect(kind(result, 'A')).toMatchObject({ sittings: 1, most: 2 })
  })

  it('AC-26: repeats within a sitting rank above the same total spread out', () => {
    const together = Array.from({ length: 10 }, (_, i) => ({ code: 'Z_TOGETHER', time: at('10:00:00') + i * 60000 }))
    const spread = Array.from({ length: 10 }, (_, i) =>
      ({ code: 'A_SPREAD', time: at('10:00:00') + (i + 1) * 86400000 }))
    const { ranking } = rankActions([...spread, ...together])
    expect(ranking.map((k) => k.code)).toEqual(['Z_TOGETHER', 'A_SPREAD'])
  })

  it('spec step 5: ties go to most in one sitting, then total, then label', () => {
    const day = (d, n, code) => Array.from({ length: n }, (_, i) =>
      ({ code, time: at('10:00:00') + d * 86400000 + i * 1000 }))
    // every kind except LOW has 2 repeats
    const { ranking } = rankActions([
      ...day(0, 2, 'C_TWICE'), ...day(1, 2, 'C_TWICE'), // most 2, total 4
      ...day(2, 3, 'D_BURST'), // most 3, total 3
      ...day(3, 2, 'B_MORE'), ...day(4, 2, 'B_MORE'), ...day(5, 1, 'B_MORE'), // most 2, total 5
      ...day(6, 2, 'A_SAME'), ...day(7, 2, 'A_SAME'), // most 2, total 4
      ...day(8, 1, 'LOW')
    ])
    expect(ranking.map((k) => k.code)).toEqual(['D_BURST', 'B_MORE', 'A_SAME', 'C_TWICE', 'LOW'])
  })
})

describe('output', () => {
  it('AC-27: entry wording with counts of 1', () => {
    const text = formatRanking(rankActions(actions('TRANSACTION_ADDED', '10:00:00')), NOW.getTime())
    expect(text).toContain(
      '1. Added a transaction, one at a time: 1 time in 1 sitting, up to 1 in one sitting')
    expect(text).toContain(': 1 action in 1 sitting')
  })

  it('AC-27: header gives the period and totals', async () => {
    const { code, out } = await runWith(good([logged('12:00:00', 'ITEM_ADDED'), logged('12:01:00', 'ITEM_ADDED')]))
    expect(code).toBe(0)
    expect(out.split('\n')[0]).toBe('Most repeated actions, 2027-01-10 to 2027-02-01: 2 actions in 1 sitting')
    expect(out).toContain('1. Added a budget item: 2 times in 1 sitting, up to 2 in one sitting')
    expect(out).not.toContain('Note:')
  })

  it('AC-28: nothing recorded', async () => {
    const { code, out, err } = await runWith(good([]))
    expect(code).toBe(0)
    expect(out).toBe('No actions recorded in the last 365 days.')
    expect(err).toBe('')
  })

  it('AC-29: any order, SQL lines and unreadable marked lines', async () => {
    const messages = [
      logged('10:05:00', 'ITEM_ADDED'),
      'Hibernate: select * from transaction',
      '    where id=?',
      'BUDGET_USAGE v2 at=2027-01-10T10:00:00.000Z action=ITEM_ADDED',
      'BUDGET_USAGE v1 at=2027-01-10T10:00:00Z action=ITEM_ADDED',
      'BUDGET_USAGE v1 at=2027-13-45T10:00:00.000Z action=ITEM_ADDED',
      `${line('2027-01-10T10:00:00.000Z', 'ITEM_ADDED')} extra`,
      'Hibernate: select \'BUDGET_USAGE\'',
      logged('10:00:00', 'ITEM_ADDED')
    ]
    const { code, out } = await runWith(good(messages))
    expect(code).toBe(0)
    expect(out).toContain('1. Added a budget item: 2 times in 1 sitting, up to 2 in one sitting')
    expect(out).toContain(': 2 actions in 1 sitting')
    expect(out).toMatch(/Note: 5 marked lines could not be read\./)
  })

  it('AC-29: CRLF line endings are readable and no note is shown for 0 unreadable', () => {
    const parsed = parseLines([`${line('2027-01-10T10:00:00.000Z', 'ITEM_ADDED')}\r\n`])
    expect(parsed.actions).toEqual([{ time: at('10:00:00.000'), code: 'ITEM_ADDED' }])
    expect(parsed.unreadable).toBe(0)
  })

  it('AC-29: the unreadable note is shown even when nothing else was recorded', async () => {
    const { out } = await runWith(good(['BUDGET_USAGE garbage']))
    expect(out).toContain('No actions recorded in the last 365 days.')
    expect(out).toContain('Note: 1 marked line could not be read.')
  })

  it('AC-30: an unknown code is ranked under its code', async () => {
    const { out } = await runWith(good([logged('10:00:00', 'SOMETHING_NEW')]))
    expect(out).toContain('1. SOMETHING_NEW: 1 time in 1 sitting')
  })

  it('AC-31: every Java enum code has a label in the script', () => {
    const java = readFileSync(
      join(FRONTEND, '../backend/src/main/java/com/budget/usage/UsageAction.java'), 'utf8')
    const body = java.slice(java.indexOf('{', java.indexOf('enum UsageAction')) + 1, java.lastIndexOf('}'))
    const codes = body.match(/\b[A-Z][A-Z0-9_]+\b/g)
    expect(codes.length).toBe(Object.keys(SPEC_LABELS).length)
    expect([...codes].sort()).toEqual(Object.keys(SPEC_LABELS).sort())
    expect(codes.filter((c) => !LABELS[c])).toEqual([])
  })

  it('AC-27: labels are the ones in the spec table', () => {
    expect(LABELS).toEqual(SPEC_LABELS)
  })
})

describe('talking to AWS', () => {
  it('AC-32: counts both /application groups and never reads /service', async () => {
    const fake = fakeAws({
      [APP]: { retention: 365, messages: [logged('10:00:00', 'ITEM_ADDED')] },
      [`${PREFIX}old999/application`]: { retention: 365, messages: [logged('10:01:00', 'ITEM_ADDED')] },
      [`${PREFIX}abc123/service`]: { messages: [logged('10:02:00', 'ITEM_ADDED')] }
    })
    const { code, out } = await runWith(fake)
    expect(code).toBe(0)
    expect(out).toContain('2 times in 1 sitting')
    expect(out).not.toContain('Note:')
    const read = fake.calls.filter((c) => c[1] === 'filter-log-events')
      .map((c) => c[c.indexOf('--log-group-name') + 1])
    expect(read).toEqual([APP, `${PREFIX}old999/application`])
  })

  it('spec: only the two read commands, with region, no pager and no paging limits', async () => {
    const fake = good([])
    await runWith(fake)
    expect(fake.calls.map((c) => `${c[0]} ${c[1]}`)).toEqual(['logs describe-log-groups', 'logs filter-log-events'])
    for (const call of fake.calls) {
      expect(call).toContain('--no-cli-pager')
      expect(call[call.indexOf('--region') + 1]).toBe('us-east-1')
      for (const flag of ['--limit', '--max-items', '--page-size', '--no-paginate']) {
        expect(call).not.toContain(flag)
      }
    }
    expect(fake.calls[0][fake.calls[0].indexOf('--log-group-name-prefix') + 1]).toBe(PREFIX)
    const filter = fake.calls[1]
    const value = (flag) => filter[filter.indexOf(flag) + 1]
    expect(value('--start-time')).toBe(String(NOW.getTime() - 365 * 86400000))
    expect(value('--filter-pattern')).toBe('BUDGET_USAGE')
    expect(value('--query')).toBe('events[].message')
    expect(value('--output')).toBe('json')
  })

  it('spec: --days and --region are used', async () => {
    const fake = good([])
    const { out } = await runWith(fake, ['--days', '7', '--region', 'eu-west-1'])
    expect(out).toContain('No actions recorded in the last 7 days.')
    const filter = fake.calls[1]
    expect(filter[filter.indexOf('--start-time') + 1]).toBe(String(NOW.getTime() - 7 * 86400000))
    expect(filter[filter.indexOf('--region') + 1]).toBe('eu-west-1')
  })

  it.each([
    [['--days', '0']], [['--days', '366']], [['--days', '1.5']], [['--days', '-1']], [['--days', 'x']],
    [['--days']], [['--region']], [['--bogus', '1']]
  ])('spec: bad arguments %j print the usage line and exit 1', async (args) => {
    const fake = good([])
    const { code, err, out } = await runWith(fake, args)
    expect(code).toBe(1)
    expect(err).toContain('Usage:')
    expect(out).toBe('')
    expect(fake.calls).toEqual([])
  })

  it.each(['1', '365'])('spec: --days %s is accepted', async (days) => {
    expect((await runWith(good([]), ['--days', days])).code).toBe(0)
  })

  it('AC-33: no matching log group', async () => {
    const { code, out, err } = await runWith(fakeAws({ [`${PREFIX}abc/service`]: { messages: [] } }))
    expect(code).toBe(1)
    expect(err).toContain('No log group found')
    expect(out).toBe('')
  })

  it.each(['describe-log-groups', 'filter-log-events'])('AC-33: %s failing', async (fail) => {
    const fake = fakeAws({ [APP]: { retention: 365, messages: [] } }, { fail })
    const { code, out, err } = await runWith(fake)
    expect(code).toBe(1)
    expect(err).toContain('the session has expired')
    expect(err).toContain('aws login')
    expect(out).toBe('')
  })

  it('AC-33: a failure on the second group prints no partial ranking', async () => {
    const first = good([logged('10:00:00', 'ITEM_ADDED')])
    const aws = async (args) => {
      if (args[1] === 'describe-log-groups') {
        return JSON.stringify({ logGroups: [{ logGroupName: APP }, { logGroupName: `${PREFIX}b/application` }] })
      }
      if (args.includes(APP)) return first.aws(args)
      throw new Error('boom')
    }
    const { code, out, err } = await runWith({ aws })
    expect(code).toBe(1)
    expect(out).toBe('')
    expect(err).toContain('boom')
  })

  it.each([undefined, 30, 400])('AC-34: retention %s adds a note and changes nothing', async (retention) => {
    const fake = fakeAws({ [APP]: { retention, messages: [logged('10:00:00', 'ITEM_ADDED')] } })
    const { code, out } = await runWith(fake)
    expect(code).toBe(0)
    expect(out).toMatch(/12-month deletion is not set/)
    expect(fake.calls.map((c) => c[1])).toEqual(['describe-log-groups', 'filter-log-events'])
  })
})

describe('started from the command line', () => {
  const script = join(FRONTEND, 'scripts/usage-ranking.mjs')

  /** Runs the script with no PATH and no AWS settings, so it cannot reach AWS. */
  function start(args) {
    const dir = mkdtempSync(join(tmpdir(), 'usage-ranking-'))
    const env = Object.fromEntries(Object.entries(process.env)
      .filter(([name]) => name.toUpperCase() !== 'PATH' && !name.toUpperCase().startsWith('AWS_')))
    env.PATH = dir
    env.AWS_CONFIG_FILE = join(dir, 'none')
    env.AWS_SHARED_CREDENTIALS_FILE = join(dir, 'none')
    env.AWS_EC2_METADATA_DISABLED = 'true'
    try {
      return spawnSync(process.execPath, [script, ...args], { cwd: dir, env, encoding: 'utf8' })
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  }

  it('runs when started directly and rejects bad arguments', () => {
    const result = start(['--days', '0'])
    expect(result.status).toBe(1)
    expect(result.stderr).toContain('Usage:')
  })

  it('AC-33: a missing AWS CLI prints the error, suggests aws login and exits 1', () => {
    const result = start([])
    expect(result.status).toBe(1)
    expect(result.stderr).toContain('AWS command failed')
    expect(result.stderr).toContain('aws login')
    expect(result.stdout).toBe('')
  })
})
