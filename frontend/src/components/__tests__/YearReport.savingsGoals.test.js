// Spec 2026-12-31-net-worth-and-savings-by-goal, part 2: "Savings by goal", the purchases line and the page order,
// through the report. All figures are made up.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import YearReport from '@/components/YearReport.vue'
import cardSource from '@/components/SavingsGoalsCard.vue?raw'
import { budgetApi, netWorthApi } from '@/services/api'
import { baseReport, fixtureE, fixtureG, fixtureN, goal, fund, netItem, netWorth, savings }
  from '../../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  budgetApi: { getYearReport: vi.fn() },
  netWorthApi: {
    getAll: vi.fn(), addItem: vi.fn(), updateItem: vi.fn(), deleteItem: vi.fn(), saveValues: vi.fn()
  }
}))

const vuetify = createVuetify({ components, directives })
const nothing = { render: () => null }
const router = createRouter({
  history: createMemoryHistory(),
  routes: [
    { path: '/', component: nothing },
    { path: '/savings', name: 'savings', component: nothing },
    { path: '/transactions', name: 'transactions', component: nothing },
    { path: '/insights/:year', name: 'insights', component: nothing }
  ]
})
let wrapper

const clean = s => s.replace(/\s+/g, ' ').trim()
const page = () => clean(wrapper.element.parentElement.textContent)
const titles = () => wrapper.findAll('h2').map(h => h.text())
const card = title => wrapper.findAll('.v-card').find(c => c.find('h2').exists() && c.find('h2').text() === title)
const goals = () => card('Savings by goal')
const rows = () => goals().findAll('.goals-grid.goal')
const lines = () => goals().findAll('.goals-grid:not(.goal):not(.goals-head)')
const head = () => goals().findAll('.goals-head .number').map(n => n.text())
const toggle = name => rows().find(r => r.find('.disclosure .name').text() === name).find('.disclosure')
const region = name => wrapper.find(`#${toggle(name).attributes('aria-controls')}`)
const parts = name => region(name).findAll('.part').map(p => p.findAll(':scope > span').map(s => s.text()))

/** The amounts of a row or a line as { column: amount }, in the order of the page. */
function cells(row) {
  return Object.fromEntries(row.findAll(':scope > .number:not(.released)').map(cell => {
    const column = cell.find('.cell-label').text()
    return [column, clean(cell.element.textContent).slice(column.length).trim()]
  }))
}

function displayed(node) {
  for (let el = node.element; el && el !== document.body; el = el.parentElement) {
    if (el.style.display === 'none') return false
  }
  return true
}

/** Net worth whose savings row is that of fixture G. */
const netWorthG = (overrides = {}) => netWorth({ savings: savings({ start: 90000, end: 92000, change: 2000 }),
  ...overrides })
const reportG = (overrides = {}) => fixtureE({ netWorth: netWorthG(), savingsGoals: fixtureG(), emergencyFund: null,
  ...overrides })

const purchase = (id, amount, extra = {}) => ({ id, date: '2024-03-01', merchant: `Shop ${id}`, type: 'EXPENSE',
  amount, sectionName: 'Food', itemName: 'Groceries', reason: 'PURCHASE_AS_DEPOSIT', ...extra })
const purchases = (...list) => ({ purchasesAsDeposits: { amount: list.reduce((s, p) => s + p.amount, 0),
  transactions: list } })

async function show(data) {
  wrapper?.unmount()
  document.body.innerHTML = ''
  budgetApi.getYearReport.mockResolvedValueOnce({ data })
  wrapper = mount(YearReport, {
    props: { year: data.year },
    attachTo: document.body,
    global: { plugins: [vuetify, router] }
  })
  await flushPromises()
}

beforeEach(() => {
  budgetApi.getYearReport.mockReset()
  for (const fn of Object.values(netWorthApi)) fn.mockReset()
  netWorthApi.saveValues.mockResolvedValue({ data: {} })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe('Savings by goal: fixture G', () => {
  it('AC-50: the rows in order with every amount, "Closed", "Released" and the two last lines', async () => {
    await show(reportG())

    expect(head()).toEqual(['Jan 1', 'Set aside', 'Used', 'Left'])
    expect(rows().map(r => r.find('.disclosure .name').text())).toEqual(['Car', 'Extra', 'Vacation', 'School'])
    expect(rows().map(cells)).toEqual([
      { 'Jan 1': '$0.00', 'Set aside': '$4,000.00', Used: '$500.00', Left: '$3,500.00' },
      { 'Jan 1': '$5,000.00', 'Set aside': '-$3,000.00', Used: '$0.00', Left: '$2,000.00' },
      { 'Jan 1': '$0.00', 'Set aside': '$10,000.00', Used: '$8,000.00', Left: '$2,000.00' },
      { 'Jan 1': '$0.00', 'Set aside': '$15,000.00', Used: '$12,500.00', Left: 'Closed' }
    ])
    expect(rows().map(r => r.find(':scope > .released').exists())).toEqual([false, false, false, true])
    expect(clean(rows()[3].find(':scope > .released').text())).toBe('Released $2,500.00')
    expect(lines().map(l => l.find('.total-name').text())).toEqual(['Not in a fund', 'Savings accounts'])
    expect(lines().map(cells)).toEqual([
      { 'Jan 1': '$85,000.00', Left: '$84,500.00' },
      { 'Jan 1': '$90,000.00', Left: '$92,000.00' }
    ])
    // amounts have no colour
    expect(goals().findAll('[class*="text-success"], [class*="text-error"]')).toHaveLength(0)
  })

  it('AC-51: without a goal that starts above zero there is no "Jan 1" column, also not in the last lines', async () => {
    const data = fixtureG({ goals: fixtureG().goals.filter(g => g.name !== 'Extra') })
    await show(reportG({ savingsGoals: data }))

    expect(head()).toEqual(['Set aside', 'Used', 'Left'])
    for (const row of rows()) expect(Object.keys(cells(row))).toEqual(['Set aside', 'Used', 'Left'])
    expect(lines().map(cells)).toEqual([{ Left: '$84,500.00' }, { Left: '$92,000.00' }])
    expect(goals().findAll('.start')).toHaveLength(0)
    expect(goals().text()).not.toContain('Jan 1')
  })

  it('AC-51: one goal with a start, also a negative one, gives every row the column', async () => {
    await show(reportG({ savingsGoals: fixtureG({ goals: [goal(1, 'A', { start: -20 }), goal(2, 'B', { deposits: 5 })] }) }))
    expect(head()).toEqual(['Jan 1', 'Set aside', 'Used', 'Left'])
    expect(rows().map(r => cells(r)['Jan 1'])).toEqual(['-$20.00', '$0.00'])
    expect(lines().map(l => cells(l)['Jan 1'])).toEqual(['$85,000.00', '$90,000.00'])
  })

  it('AC-55: an opened goal shows its parts that are not zero, in order, and "History"', async () => {
    await show(reportG())
    for (const name of ['Car', 'Extra', 'Vacation', 'School']) {
      expect(toggle(name).element.tagName).toBe('BUTTON')
      expect(toggle(name).attributes('aria-expanded')).toBe('false')
      expect(displayed(region(name))).toBe(false)
      await toggle(name).trigger('click')
      expect(toggle(name).attributes('aria-expanded')).toBe('true')
      expect(displayed(region(name))).toBe(true)
    }

    expect(parts('Extra')).toEqual([['Jan 1', '$5,000.00'], ['Moved out', '$3,000.00'], ['Left', '$2,000.00']])
    expect(parts('School')).toEqual([['Deposits', '$15,000.00'], ['Used', '$12,500.00'], ['Released', '$2,500.00']])
    expect(parts('Car')).toEqual([['Deposits', '$1,000.00'], ['Moved in', '$3,000.00'], ['Used', '$500.00'],
      ['Left', '$3,500.00']])
    // only the parts of "Set aside" are added on a narrow screen
    expect(region('Car').findAll('.part:not(.repeated)').map(p => p.find('span').text()))
      .toEqual(['Deposits', 'Moved in'])

    const history = region('Extra').find('a')
    expect(history.text()).toBe('History')
    expect(history.attributes('aria-label')).toBe('History of Extra')
    expect(history.attributes('href')).toBe('/savings?tab=history&fundId=3')

    await toggle('Extra').trigger('click')
    expect(displayed(region('Extra'))).toBe(false)
    expect(displayed(region('Car'))).toBe(true)
  })

  it('AC-56: a deleted goal has a "Deleted" chip and no "History"', async () => {
    await show(reportG({ savingsGoals: fixtureG({ goals: [goal(9, 'Old', { deposits: 1000, used: 1000, deleted: true })] }) }))
    expect(rows()[0].findAll('.v-chip').map(c => c.text())).toEqual(['Deleted'])
    await toggle('Old').trigger('click')
    expect(region('Old').find('.history').exists()).toBe(false)
    expect(goals().text()).not.toContain('History')
  })

  it('AC-57: an open goal with money has no "Closed"; a closed one with money shows both', async () => {
    await show(reportG({ savingsGoals: fixtureG({ goals: [
      goal(1, 'Open', { deposits: 400 }),
      goal(2, 'Late link', { deposits: 475, released: 400, closed: true }),
      goal(3, 'Empty but open', { deposits: 5, used: 5 })
    ] }) }))
    expect(rows().map(r => cells(r).Left)).toEqual(['$400.00', 'Closed$75.00', '$0.00'])
    expect(rows().map(r => r.findAll('.v-chip').map(c => c.text()))).toEqual([[], ['Closed'], []])
  })

  it('AC-60: a negative "Not in a fund" has a minus sign and no other mark', async () => {
    await show(reportG({ savingsGoals: fixtureG({ notInFund: { start: -500, end: -0.01 } }) }))
    const line = lines()[0]
    expect(cells(line)).toEqual({ 'Jan 1': '-$500.00', Left: '-$0.01' })
    expect(line.findAll('.v-chip, .v-icon')).toHaveLength(0)
    expect(line.html()).not.toMatch(/text-(error|warning|success)/)
  })

  it('AC-61: without a counted account the goals stand alone', async () => {
    for (const nw of [netWorth({ savings: null }), null]) {
      await show(reportG({ netWorth: nw, savingsGoals: fixtureG({ notInFund: null }) }))
      expect(rows()).toHaveLength(4)
      expect(lines()).toHaveLength(0)
      expect(goals().text()).not.toContain('Not in a fund')
      expect(goals().text()).not.toContain('Savings accounts')
    }
  })

  it('AC-61: neither goals nor an emergency fund, no card', async () => {
    await show(reportG({ savingsGoals: null, emergencyFund: null }))
    expect(goals()).toBeUndefined()
    expect(titles()).not.toContain('Savings by goal')
  })

  it('AC-62: the emergency fund is at the bottom of the card', async () => {
    await show(reportG({ emergencyFund: fund() }))
    const blocks = [...goals().find('.v-card-text').element.children]
    expect(blocks).toHaveLength(2)
    expect(blocks[1].querySelector('h3').textContent).toBe('Emergency fund')
    expect(clean(blocks[1].textContent))
      .toBe('Emergency fund73%$22,000.00 of $30,000.00, 0.3 months of living costs')
    expect(blocks[1].querySelector('.v-progress-linear')).not.toBeNull()
  })

  it('a year change closes the opened goals again', async () => {
    await show(reportG())
    await toggle('Extra').trigger('click')
    budgetApi.getYearReport.mockResolvedValueOnce({ data: reportG({ year: 2023 }) })
    await wrapper.setProps({ year: 2023 })
    await flushPromises()
    expect(rows().map(r => r.find('.disclosure').attributes('aria-expanded'))).toEqual(Array(4).fill('false'))
  })

  it('AC-68: a goal and the purchases list stay open when values change, also when the goals are reordered', async () => {
    const missing = fixtureN({ start: null, change: null })
    missing.items[1] = netItem(2, 'Cars', null, 17000)
    await show(reportG({ netWorth: missing, ...purchases(purchase(1, 250)) }))
    await toggle('Extra').trigger('click')
    const showPurchases = () => wrapper.find('[aria-controls="report-purchases"]')
    await showPurchases().trigger('click')

    const reordered = fixtureG({ goals: [...fixtureG().goals].reverse() })
    budgetApi.getYearReport.mockResolvedValueOnce(
      { data: reportG({ netWorth: fixtureN(), savingsGoals: reordered, ...purchases(purchase(1, 250)) }) })
    await wrapper.find('[aria-label="Didn\'t have Cars on Jan 1"]').trigger('click')
    await flushPromises()

    expect(budgetApi.getYearReport).toHaveBeenCalledTimes(2)
    expect(rows().map(r => r.find('.disclosure .name').text())).toEqual(['School', 'Vacation', 'Extra', 'Car'])
    expect(rows().map(r => r.find('.disclosure').attributes('aria-expanded'))).toEqual(['false', 'false', 'true', 'false'])
    expect(displayed(region('Extra'))).toBe(true)
    expect(showPurchases().attributes('aria-expanded')).toBe('true')
    expect(displayed(wrapper.find('#report-purchases'))).toBe(true)
  })

  it('AC-68: no id is used twice and every expandable button controls one element', async () => {
    await show(reportG({ netWorth: netWorthG({ end: 92000, start: 90000, change: 2000 }) }))
    const ids = [...document.body.querySelectorAll('[id]')].map(e => e.id)
    expect(new Set(ids).size).toBe(ids.length)
    for (const button of wrapper.findAll('[aria-expanded]')) {
      expect(ids.filter(id => id === button.attributes('aria-controls'))).toHaveLength(1)
    }
    // chevrons are decoration
    for (const row of rows()) expect(row.find('.disclosure .v-icon').attributes('aria-hidden')).toBe('true')
  })

  it('AC-68: long names wrap, amounts do not break, headings have no margin', () => {
    const style = cardSource.slice(cardSource.indexOf('<style'))
    expect(style).toMatch(/\.name \{[^}]*overflow-wrap: anywhere;/)
    expect(style).toMatch(/\.money \{\s*white-space: nowrap;/)
    expect(style).toMatch(/\nh2,\s*h3 \{\s*margin: 0;/)
    expect(style).toMatch(/\.total-name \{[^}]*overflow-wrap: anywhere;/)
  })
})

describe('purchases linked as savings deposits', () => {
  const box = () => wrapper.find('.v-alert')

  it('AC-64: the line, "Show" with its name, and a list without a reason', async () => {
    await show(reportG(purchases(purchase(7, 250))))
    expect(clean(box().text())).toContain('$250.00 of purchases linked as savings deposits')
    const button = wrapper.find('[aria-label="Show purchases linked as savings deposits"]')
    expect(button.text()).toBe('Show')
    expect(button.attributes('aria-expanded')).toBe('false')
    const list = wrapper.find(`#${button.attributes('aria-controls')}`)
    expect(displayed(list)).toBe(false)

    await button.trigger('click')

    expect(button.attributes('aria-label')).toBe('Hide purchases linked as savings deposits')
    expect(button.text()).toBe('Hide')
    expect(displayed(list)).toBe(true)
    const link = list.find('li a')
    expect(link.attributes('href')).toBe('/transactions?transactionId=7')
    // date, merchant, amount, section and item; no element for a reason
    expect(link.element.children).toHaveLength(4)
    expect(clean(link.text())).toContain('Shop 7')
    expect(clean(link.text())).toContain('-$250.00')
    expect(clean(link.text())).toContain('Food / Groceries')
    expect(page()).not.toContain('PURCHASE_AS_DEPOSIT')
  })

  it('AC-73: it is the last of the four lines', async () => {
    await show(reportG({ ...purchases(purchase(7, 250)),
      missing: { count: 1, moneyOut: 80, moneyIn: 0, noCategoryCount: 1, transactions: [] },
      needsLink: { amount: 2000, transactions: [] },
      possibleTransfers: { amount: 700, transactions: [] } }))
    const text = clean(box().text())
    const at = ['not counted', 'to link to a savings account', 'may be a transfer from savings',
      'of purchases linked as savings deposits'].map(line => text.indexOf(line))
    expect(at.every(position => position >= 0)).toBe(true)
    expect(at).toEqual([...at].sort((a, b) => a - b))
    expect(box().findAll('button').at(-1).attributes('aria-label')).toBe('Show purchases linked as savings deposits')
  })

  it('AC-65: without purchases there is no line and no empty box', async () => {
    await show(reportG({ needsLink: { amount: 0, transactions: [] } }))
    expect(box().exists()).toBe(false)
    expect(page()).not.toContain('purchases linked')
  })
})

// jsdom does not apply a component's stylesheet or its media queries, so this resolves `display` from the source of
// the card's <style> block: the rules in force at a width that match the element, by specificity and then order.
describe('Savings by goal: the column titles by width', () => {
  /** The rules in force at a width, in source order. */
  function rulesAt(css, width) {
    return [...css.matchAll(/([^{}]+)\{((?:[^{}]|\{[^{}]*\})*)\}/g)].flatMap(([, head, body]) => {
      const selector = head.trim()
      if (!selector.startsWith('@')) return [{ selectors: selector.split(',').map(s => s.trim()), body }]
      const media = selector.match(/^@media \((min|max)-width: ([\d.]+)px\)$/)
      if (!media) throw new Error(`not understood: ${selector}`)
      const applies = media[1] === 'min' ? width >= Number(media[2]) : width <= Number(media[2])
      return applies ? rulesAt(body, width) : []
    })
  }

  function specificity(selector) {
    if (selector.includes('(')) throw new Error(`not understood: ${selector}`)
    const count = pattern => (selector.match(pattern) ?? []).length
    return count(/#[\w-]+/g) * 10000 + count(/\.[\w-]+|\[[^\]]*\]|:[\w-]+/g) * 100 +
      count(/(^|[\s>+~])[a-z][\w-]*/gi)
  }

  function displayAt(source, element, width) {
    const css = source.slice(source.indexOf('>', source.indexOf('<style')) + 1, source.indexOf('</style>'))
      .replace(/\/\*[\s\S]*?\*\//g, '')
    expect(css).not.toContain('!important')
    let winner = { weight: -1, value: undefined }
    for (const { selectors, body } of rulesAt(css, width)) {
      const value = body.match(/(?:^|;)\s*display:\s*([\w-]+)/)?.[1]
      if (!value) continue
      for (const selector of selectors.filter(s => element.matches(s))) {
        const weight = specificity(selector)
        if (weight >= winner.weight) winner = { weight, value }
      }
    }
    return winner.value
  }

  const titleRow = () => goals().find('.goals-head').element

  it('AC-40 / AC-68: the titles are hidden below 960 px and are a grid row from 960 px', async () => {
    await show(reportG())
    for (const width of [320, 360, 600, 959, 959.98]) {
      expect(displayAt(cardSource, titleRow(), width), `${width}px`).toBe('none')
    }
    for (const width of [960, 1280]) {
      expect(displayAt(cardSource, titleRow(), width), `${width}px`).toBe('grid')
    }
    // the goals themselves are stacked below 960 px, not hidden with the titles
    expect(displayAt(cardSource, rows()[0].element, 360)).toBe('flex')
    expect(displayAt(cardSource, rows()[0].element, 1280)).toBe('grid')
  })

  it('AC-40 / AC-68: the check finds a title selector that ".goals-grid" overrides', async () => {
    await show(reportG())
    const faulty = cardSource.replace('.goals-grid.goals-head {', '.goals-head {')
    expect(faulty).not.toBe(cardSource)
    expect(displayAt(faulty, titleRow(), 360)).toBe('flex')
  })
})

describe('page order', () => {
  it('AC-67: Net worth, "To fix", Savings by goal, Income and living costs, plan', async () => {
    await show(reportG({ ...purchases(purchase(1, 250)), emergencyFund: fund() }))
    expect(titles()).toEqual(['Net worth', 'To fix', 'Savings by goal', 'Income and living costs',
      'Where was the plan wrong?'])
  })

  it('AC-39: a year without budgets', async () => {
    await show(reportG({ hasBudgets: false, ...purchases(purchase(1, 250)) }))
    expect(titles()).toEqual(['Net worth', 'To fix', 'Savings by goal'])
    expect(page().endsWith('No budgets created for 2024 yet.')).toBe(true)
  })

  it('a future year shows neither card', async () => {
    await show(baseReport({ year: 2090, hasBudgets: false }))
    expect(titles()).toEqual([])
  })

  it('a year with goals but no net worth card and no budgets', async () => {
    await show(baseReport({ year: 2020, hasBudgets: false,
      savingsGoals: { goals: [goal(1, 'Pot', { deposits: 5 })], notInFund: null } }))
    expect(titles()).toEqual(['Savings by goal'])
  })
})
