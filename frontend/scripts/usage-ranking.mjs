/**
 * Ranks the actions the household repeats most, from the usage lines the deployed app writes to its
 * log. Read-only: it needs an AWS login (`aws login`). Run from the project root:
 *
 *   node frontend/scripts/usage-ranking.mjs [--days N] [--region R]
 */
import { execFile } from 'node:child_process'
import { realpathSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

const USAGE = 'Usage: node frontend/scripts/usage-ranking.mjs [--days N (1-365)] [--region R]'
const LOG_GROUP_PREFIX = '/aws/apprunner/budget-by-defo-service/'
const MARKER = 'BUDGET_USAGE'
const LINE = /BUDGET_USAGE v1 at=(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z) action=([A-Z][A-Z0-9_]*)$/
const SITTING_GAP_MS = 30 * 60 * 1000
const DAY_MS = 24 * 60 * 60 * 1000
const RETENTION_DAYS = 365

/** One label for every code in the backend's UsageAction enum. */
export const LABELS = {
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
  NET_WORTH_ITEM_ADDED: 'Added a net worth item',
  NET_WORTH_ITEM_EDITED: 'Edited a net worth item',
  NET_WORTH_ITEM_DELETED: 'Deleted a net worth item',
  NET_WORTH_VALUES_SAVED: 'Saved net worth values'
}

/** Reads log messages. Marked lines that do not match the format are counted as unreadable. */
export function parseLines(messages) {
  const actions = []
  let unreadable = 0
  for (const message of messages) {
    const text = message.trimEnd()
    if (!text.includes(MARKER)) continue
    const match = LINE.exec(text)
    const time = match ? Date.parse(match[1]) : NaN
    if (Number.isNaN(time)) unreadable++
    else actions.push({ time, code: match[2] })
  }
  return { actions, unreadable }
}

/**
 * Groups actions of all kinds into sittings, then ranks each kind by how often it was done again
 * within a sitting (total minus sittings).
 */
export function rankActions(actions) {
  const sorted = [...actions].sort((a, b) => a.time - b.time)
  const kinds = new Map()
  let sittings = 0
  let previous = null
  for (const { time, code } of sorted) {
    if (previous === null || time - previous > SITTING_GAP_MS) sittings++
    previous = time
    let kind = kinds.get(code)
    if (!kind) {
      kind = { code, label: LABELS[code] ?? code, total: 0, sittings: 0, most: 0, current: 0, lastSitting: 0 }
      kinds.set(code, kind)
    }
    if (kind.lastSitting !== sittings) {
      kind.lastSitting = sittings
      kind.sittings++
      kind.current = 0
    }
    kind.total++
    kind.current++
    kind.most = Math.max(kind.most, kind.current)
  }

  const ranking = [...kinds.values()]
    .map(({ code, label, total, sittings, most }) => ({ code, label, total, sittings, most }))
    .sort((a, b) =>
      (b.total - b.sittings) - (a.total - a.sittings)
      || b.most - a.most
      || b.total - a.total
      || a.label.localeCompare(b.label))

  return { ranking, total: sorted.length, sittings, first: sorted[0]?.time ?? null }
}

const count = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`

const localDate = (time) => {
  const date = new Date(time)
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

export function formatRanking({ ranking, total, sittings, first }, now) {
  const header = `Most repeated actions, ${localDate(first)} to ${localDate(now)}: `
    + `${count(total, 'action')} in ${count(sittings, 'sitting')}`
  const entries = ranking.map((kind, i) =>
    `${i + 1}. ${kind.label}: ${count(kind.total, 'time')} in ${count(kind.sittings, 'sitting')}, `
    + `up to ${kind.most} in one sitting`)
  return [header, '', ...entries].join('\n')
}

function parseArgs(args) {
  const options = { days: 365, region: 'us-east-1' }
  for (let i = 0; i < args.length; i += 2) {
    const value = args[i + 1]
    if (args[i] === '--days' && /^\d+$/.test(value ?? '') && value >= 1 && value <= 365) {
      options.days = Number(value)
    } else if (args[i] === '--region' && value && !value.startsWith('-')) {
      options.region = value
    } else {
      return null
    }
  }
  return options
}

/**
 * @param aws takes an argument array for the AWS CLI and resolves to its standard output
 * @returns the exit code
 */
export async function run({ args = [], aws, now, out, err }) {
  const options = parseArgs(args)
  if (!options) {
    err(USAGE)
    return 1
  }
  const { days, region } = options

  const callAws = async (command) => {
    try {
      return JSON.parse(await aws([...command, '--output', 'json', '--region', region, '--no-cli-pager']))
    } catch (error) {
      throw new Error(`AWS command failed: ${String(error.stderr || error.message).trim()}\n`
        + 'Try running `aws login`, then run this again.')
    }
  }

  let groups
  const messages = []
  try {
    const found = await callAws(['logs', 'describe-log-groups', '--log-group-name-prefix', LOG_GROUP_PREFIX])
    groups = found.logGroups.filter((group) => group.logGroupName.endsWith('/application'))
    if (groups.length === 0) {
      err(`No log group found matching ${LOG_GROUP_PREFIX}*/application in region ${region}.`)
      return 1
    }
    for (const { logGroupName } of groups) {
      const lines = await callAws(['logs', 'filter-log-events',
        '--log-group-name', logGroupName,
        '--start-time', String(now.getTime() - days * DAY_MS),
        '--filter-pattern', MARKER,
        '--query', 'events[].message'])
      for (const line of lines) messages.push(line)
    }
  } catch (error) {
    err(error.message)
    return 1
  }

  const { actions, unreadable } = parseLines(messages)
  out(actions.length === 0
    ? `No actions recorded in the last ${count(days, 'day')}.`
    : formatRanking(rankActions(actions), now.getTime()))

  const notes = []
  if (unreadable > 0) {
    notes.push(`Note: ${count(unreadable, 'marked line')} could not be read.`)
  }
  for (const group of groups) {
    if (group.retentionInDays !== RETENTION_DAYS) {
      notes.push(`Note: 12-month deletion is not set on ${group.logGroupName}. See "Usage log" in README.md.`)
    }
  }
  if (notes.length > 0) out(['', ...notes].join('\n'))
  return 0
}

const callAwsCli = (args) => new Promise((resolve, reject) => {
  execFile('aws', args, { maxBuffer: 256 * 1024 * 1024 }, (error, stdout, stderr) => {
    if (error) reject(Object.assign(error, { stderr }))
    else resolve(stdout)
  })
})

// Run only when started directly, not when imported
if (process.argv[1] && import.meta.url === pathToFileURL(realpathSync(process.argv[1])).href) {
  process.exitCode = await run({
    args: process.argv.slice(2),
    aws: callAwsCli,
    now: new Date(),
    out: console.log,
    err: console.error
  })
}
