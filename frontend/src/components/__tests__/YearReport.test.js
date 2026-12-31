import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises, RouterLinkStub } from '@vue/test-utils'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import YearReport from '@/components/YearReport.vue'
import yearReportSource from '@/components/YearReport.vue?raw'
import transactionListSource from '@/components/ReportTransactionList.vue?raw'
import { budgetApi } from '@/services/api'
import { baseReport, balance, fund, fixtureE, fixtureV } from '../../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  budgetApi: { getYearReport: vi.fn() }
}))

const vuetify = createVuetify({ components, directives })
let wrapper

function mountReport(year = 2024) {
  wrapper = mount(YearReport, {
    props: { year },
    attachTo: document.body,
    global: { plugins: [vuetify], stubs: { RouterLink: RouterLinkStub } }
  })
  return wrapper
}

async function show(data) {
  budgetApi.getYearReport.mockResolvedValue({ data })
  mountReport(data.year)
  await flushPromises()
  return wrapper
}

async function reshow(data) {
  wrapper.unmount()
  document.body.innerHTML = ''
  return show(data)
}

const clean = s => s.replace(/\s+/g, ' ').trim()
const text = () => clean(wrapper.element.parentElement.textContent)
const card = title => wrapper.findAll('.v-card').find(c => c.find('h2').exists() && c.find('h2').text() === title)
const cardText = title => clean(card(title).text())
const titles = () => wrapper.findAll('h2').map(h => h.text())
const fixBox = () => wrapper.find('.v-alert')
const buttonByLabel = label => wrapper.find(`[aria-label="${label}"]`)
const buttonByText = t => wrapper.findAll('button').find(b => clean(b.text()) === t)
const links = () => wrapper.findAllComponents(RouterLinkStub)
const controlled = button => wrapper.find(`#${button.attributes('aria-controls')}`)

/** True when the element and every ancestor is displayed. */
function displayed(node) {
  for (let el = node.element; el && el !== document.body; el = el.parentElement) {
    if (el.style.display === 'none') return false
  }
  return true
}

/** The calculation as [sign, label, amount] rows, in page order. */
const terms = () => wrapper.findAll('.calculation .term').map(term => [
  term.find('.sign').exists() ? term.find('.sign [aria-hidden="true"]').text() : '',
  term.find('.label').text(),
  term.find('.value').text()
])
const cents = money => Math.round(Number(money.replace(/[$,]/g, '')) * 100)

/** Opens every expandable part, including the "Show all" buttons of long lists. */
async function openEverything() {
  for (const button of wrapper.findAll('[aria-expanded="false"]')) await button.trigger('click')
  let more
  while ((more = wrapper.findAll('button').find(b => !b.attributes('aria-expanded') && clean(b.text()) === 'Show all'))) {
    await more.trigger('click')
  }
}

const transaction = (id, extra = {}) => ({ id, date: '2024-01-05', merchant: `Shop ${id}`, type: 'EXPENSE',
  amount: 1, sectionName: 'Savings', itemName: 'X', reason: 'NO_LINK', ...extra })
const miss = (itemName, extra = {}) => ({ sectionName: 'Food', itemName, kind: 'LIVING', monthsMissed: 10,
  monthsCompared: 12, missedAmount: 1500, averagePlanned: 600, averageActual: 725, ...extra })
const misses = (count, prefix) => Array.from({ length: count }, (_, i) =>
  miss(`${prefix} ${i + 1}`, { missedAmount: 1000 - i * 10 }))
const transfers = (...rows) => ({ possibleTransfers: {
  amount: rows.reduce((sum, r) => sum + r.amount, 0), transactions: rows } })
const transfer = (id, amount, reason, itemName = 'From savings') => ({ id, date: '2023-01-20',
  merchant: `Bank ${id}`, type: 'INCOME', amount, sectionName: 'Income', itemName, reason })

const notCounted = {
  count: 3, moneyOut: 125, moneyIn: 30, noCategoryCount: 1,
  transactions: [
    { id: 12, date: '2024-04-01', merchant: 'No item shop', type: 'INCOME', amount: 30,
      sectionName: 'Food', itemName: null, reason: 'NO_ITEM' },
    { id: 13, date: '2024-03-04', merchant: 'Wrong month shop', type: 'EXPENSE', amount: 45,
      sectionName: 'Food', itemName: 'Groceries', reason: 'WRONG_MONTH' }
  ]
}

/** Data that would have produced every footnote, note, hint and caption of the old page. */
const everything = () => fixtureE({
  year: new Date().getFullYear(),
  takenOut: 400,
  takenOutItems: [{ sectionName: 'Income', itemName: 'From savings', amount: 400, inSavingsSection: false }],
  savingsBalance: balance({ endDate: `${new Date().getFullYear()}-06-15`, hasRemovedAccounts: true,
    assumedOpenings: [{ accountName: 'Online savings', openedOn: '2024-03-01', amount: 3000 }] }),
  emergencyFund: fund({ names: ['Emergency', 'emergency - car'], monthsAveraged: 10 }),
  movedInItems: [
    { sectionName: 'Savings', itemName: 'Emergency', amount: 7000, inSavingsSection: true },
    { sectionName: 'Misc', itemName: 'Transfer', amount: 250, inSavingsSection: false }],
  ...transfers(transfer(5, 700, 'FUND_ONLY', 'Salary'), transfer(6, 50, 'LINKED_AS_DEPOSIT'),
    transfer(7, 20, 'POSSIBLE_TRANSFER')),
  plansTooLow: misses(6, 'Low'),
  plansTooHigh: [miss('Salary', { kind: 'INCOME', sectionName: 'Pay' }), miss('Roth IRA', { kind: 'SAVINGS' })],
  missing: notCounted
})

beforeEach(() => {
  budgetApi.getYearReport.mockReset()
})

afterEach(() => {
  wrapper?.unmount()
  document.body.innerHTML = ''
})

describe('Savings accounts card', () => {
  const balances = () => card('Savings accounts').findAll('.balance')
    .map(b => [b.find('.label').text(), b.find('.value').text()])

  it('AC-45 / AC-47: fixture E balances and the emergency fund bar', async () => {
    await show(fixtureE())
    expect(balances()).toEqual([['Jan 1', '$40,000.00'], ['Dec 31', '$45,300.00'], ['Change', '+$5,300.00']])
    const savings = card('Savings accounts')
    expect(savings.find('h3').text()).toBe('Emergency fund')
    // VCard has its own loader bar, so look for the fund bar only inside .fund-bar
    const bar = savings.find('.fund-bar').findComponent({ name: 'VProgressLinear' })
    expect(Number(bar.props('modelValue'))).toBeCloseTo(73.33, 2)
    expect(bar.attributes('aria-hidden')).toBe('true')
    expect(clean(savings.find('.fund-bar').text())).toBe('73%')
    expect(cardText('Savings accounts')).toContain('$22,000.00 of $30,000.00, 0.3 months of living costs')
  })

  it('AC-46: fixture V has balances, no emergency fund and no "To fix" box', async () => {
    await show(fixtureV())
    expect(balances()).toEqual([['Jan 1', '$40,000.00'], ['Dec 31', '$47,000.00'], ['Change', '+$7,000.00']])
    expect(cardText('Savings accounts')).not.toContain('Emergency fund')
    expect(card('Savings accounts').find('.fund-bar').exists()).toBe(false)
    expect(card('Savings accounts').find('.v-card-text .v-progress-linear').exists()).toBe(false)
    expect(fixBox().exists()).toBe(false)
    expect(text()).not.toContain('to link')
  })

  it('AC-48: without a target there is no bar or percentage, and months have one decimal', async () => {
    await show(fixtureE({ emergencyFund: fund({ balance: 21000, target: null, progress: null,
      monthsAveraged: 10, averageMonthlyLivingCosts: 7000, monthsCovered: 3 }) }))
    expect(cardText('Savings accounts')).toContain('$21,000.00, 3.0 months of living costs')
    expect(cardText('Savings accounts')).not.toContain('%')
    expect(card('Savings accounts').find('.fund-bar').exists()).toBe(false)
    expect(card('Savings accounts').find('.v-card-text .v-progress-linear').exists()).toBe(false)
  })

  it('exactly one month is singular', async () => {
    await show(fixtureE({ emergencyFund: fund({ monthsCovered: 1 }) }))
    expect(cardText('Savings accounts')).toContain('1.0 month of living costs')
    expect(text()).not.toContain('1.0 months')
  })

  it('AC-47: a fund at zero shows 0.0 months and 0%; above target the bar stops at full', async () => {
    await show(fixtureE({ emergencyFund: fund({ balance: 0, target: 60000, progress: 0, monthsCovered: 0 }) }))
    expect(cardText('Savings accounts')).toContain('$0.00 of $60,000.00, 0.0 months of living costs')
    expect(clean(wrapper.find('.fund-bar').text())).toBe('0%')
    await reshow(fixtureE({ emergencyFund: fund({ balance: 45000, progress: 1.5 }) }))
    expect(clean(wrapper.find('.fund-bar').text())).toBe('150%')
    expect(Number(wrapper.find('.fund-bar').findComponent({ name: 'VProgressLinear' }).props('modelValue'))).toBe(100)
  })

  it('AC-53: several funds show their names below, without bar or percentage', async () => {
    await show(fixtureE({ emergencyFund: fund({ names: ['Emergency', 'emergency - car'], balance: 15000,
      target: null, progress: null }) }))
    const content = cardText('Savings accounts')
    expect(content).toContain('$15,000.00')
    expect(content).not.toContain('%')
    expect(content.indexOf('Emergency, emergency - car')).toBeGreaterThan(content.indexOf('$15,000.00'))
    await reshow(fixtureE())
    expect(card('Savings accounts').findAll('.text-medium-emphasis')).toHaveLength(0)
  })

  it('AC-55: no rate shows nothing below "Saved from income"; no months stops before the comma', async () => {
    await show(fixtureE({ savingsRate: null,
      emergencyFund: fund({ monthsCovered: null, averageMonthlyLivingCosts: null, monthsAveraged: 0 }) }))
    expect(wrapper.find('.rate').exists()).toBe(false)
    expect(text()).not.toContain('of income')
    expect(card('Savings accounts').findAll('.name').map(n => clean(n.text())))
      .toEqual(['$22,000.00 of $30,000.00'])
  })

  it('AC-57 / AC-77: the card title and contents for balance only, fund only and neither', async () => {
    await show(fixtureE({ emergencyFund: null }))
    expect(card('Savings accounts').find('h3').exists()).toBe(false)
    expect(cardText('Savings accounts')).not.toContain('Emergency fund')

    await reshow(fixtureE({ savingsBalance: null }))
    expect(card('Savings accounts')).toBeUndefined()
    const only = card('Emergency fund')
    expect(only.find('h3').exists()).toBe(false)
    expect(cardText('Emergency fund')).toContain('$22,000.00 of $30,000.00, 0.3 months of living costs')
    for (const absent of ['Jan 1', 'Dec 31', 'Change', 'Today']) expect(cardText('Emergency fund')).not.toContain(absent)

    await reshow(fixtureE({ savingsBalance: null, emergencyFund: null }))
    expect(titles()).toEqual(['To fix', 'Did we get ahead?', 'Where did it all go?', 'Where was the plan wrong?'])
  })

  it('AC-51: "Today" when the end date is not December 31, "Dec 31" otherwise', async () => {
    await show(fixtureE({ savingsBalance: balance({ endDate: '2026-06-15' }) }))
    expect(balances()[1]).toEqual(['Today', '$45,300.00'])
    expect(cardText('Savings accounts')).not.toContain('Dec 31')
    await reshow(fixtureE({ year: 2026, savingsBalance: balance({ endDate: '2026-12-31' }) }))
    expect(balances()[1]).toEqual(['Dec 31', '$45,300.00'])
  })

  it('AC-50 / AC-52 / AC-60: assumed openings and removed accounts add nothing to the page', async () => {
    await show(fixtureE({ savingsBalance: balance({ start: 45000, end: 50300, hasRemovedAccounts: true,
      assumedOpenings: [{ accountName: 'Online savings', openedOn: '2024-03-01', amount: 5000 }] }) }))
    expect(balances()).toEqual([['Jan 1', '$45,000.00'], ['Dec 31', '$50,300.00'], ['Change', '+$5,300.00']])
    for (const absent of ['Online savings', 'was added on', 'Opening balance', 'opening balance', 'removed',
      'counted twice']) {
      expect(text()).not.toContain(absent)
    }
  })

  it('AC-82: minus signs on change and total saved; change neutral, total saved red; zero has no sign', async () => {
    await show(fixtureE({ totalSaved: -6000, savingsBalance: balance({ change: -1500 }) }))
    const change = () => card('Savings accounts').findAll('.balance .value')[2]
    const saved = () => wrapper.find('.result .value')
    expect(change().text()).toBe('-$1,500.00')
    expect(change().classes().filter(c => /success|error/.test(c))).toEqual([])
    expect(saved().text()).toBe('-$6,000.00')
    expect(saved().classes()).toContain('text-error')

    await reshow(fixtureE({ totalSaved: 0, savingsBalance: balance({ change: 0 }) }))
    expect(change().text()).toBe('$0.00')
    expect(saved().text()).toBe('$0.00')
    expect(saved().classes()).toContain('text-success')

    await reshow(fixtureE({ savingsBalance: balance({ change: 7 }) }))
    expect(change().text()).toBe('+$7.00')
    expect(change().classes().filter(c => /success|error/.test(c))).toEqual([])
  })
})

describe('Did we get ahead?', () => {
  it('AC-1 / AC-71: fixture V has three terms and the rate', async () => {
    await show(fixtureV())
    expect(terms()).toEqual([
      ['', 'Income', '$100,000.00'],
      ['-', 'Living costs', '$87,800.00'],
      ['=', 'Saved from income', '$12,200.00']])
    expect(clean(wrapper.find('.result .rate').text())).toBe('12.2% of income')
    expect(text()).not.toContain('Left over')
    expect(text()).not.toContain('Total saved')
    expect(text()).not.toContain('To link')
  })

  it('AC-3 / AC-71: fixture E has four terms with "To link"', async () => {
    await show(fixtureE())
    expect(terms()).toEqual([
      ['', 'Income', '$100,000.00'],
      ['-', 'Living costs', '$88,000.00'],
      ['-', 'To link', '$2,000.00'],
      ['=', 'Saved from income', '$10,000.00']])
    expect(clean(wrapper.find('.result .rate').text())).toBe('10.0% of income')
    await buttonByText('Moved to and from savings').trigger('click')
    expect(wrapper.find('#report-moved').findAll('h3').map(h => clean(h.text()))).toEqual(
      ['Put in$7,000.00', 'Spent from savings$2,000.00'])
  })

  it('AC-6: after linking as a deposit there is no "To link" and no "To fix"', async () => {
    await show(fixtureE({ movedIn: 9000, totalSaved: 12000, needsLink: { amount: 0, transactions: [] } }))
    expect(fixBox().exists()).toBe(false)
    expect(terms().map(t => t[1])).toEqual(['Income', 'Living costs', 'Saved from income'])
    expect(terms().map(t => t[2])).toEqual(['$100,000.00', '$88,000.00', '$12,000.00'])
  })

  it('AC-71: the calculation adds up as shown, with negative and zero values', async () => {
    const cases = [
      { earnedIncome: 120000.2, livingCosts: 126000.35, needsLink: 0, totalSaved: -6000.15 },
      { earnedIncome: 120000.2, livingCosts: 126000.35, needsLink: 0.01, totalSaved: -6000.16 },
      { earnedIncome: 100, livingCosts: -50, needsLink: 0, totalSaved: 150 },
      { earnedIncome: -20, livingCosts: -50, needsLink: 40, totalSaved: -10 },
      { earnedIncome: 0, livingCosts: 0, needsLink: 0, totalSaved: 0 },
      { earnedIncome: 0, livingCosts: 0, needsLink: 25, totalSaved: -25 },
      { earnedIncome: 1234567.89, livingCosts: 1234567.89, needsLink: 0, totalSaved: 0 }
    ]
    for (const c of cases) {
      wrapper?.unmount()
      document.body.innerHTML = ''
      await show(baseReport({ ...c, needsLink: { amount: c.needsLink, transactions: [] } }))
      const rows = terms()
      const sum = rows.slice(0, -1).reduce((total, [sign, , value]) =>
        total + (sign === '-' ? -cents(value) : cents(value)), 0)
      expect(sum, JSON.stringify(c)).toBe(cents(rows.at(-1)[2]))
      expect(cents(rows.at(-1)[2])).toBe(Math.round(c.totalSaved * 100))
      expect(rows.some(r => r[1] === 'To link')).toBe(c.needsLink !== 0)
      expect(text()).not.toContain('-$0.00')
    }
  })

  it('colours: income green, living costs red, "To link" plain, saved green when zero or more', async () => {
    await show(fixtureE())
    const classes = wrapper.findAll('.calculation .value').map(v => v.classes().filter(c => /success|error/.test(c)))
    expect(classes).toEqual([['text-success'], ['text-error'], [], ['text-success']])
  })

  it('AC-43: the signs are hidden from screen readers and read as "minus" and "equals"', async () => {
    await show(fixtureE())
    const signs = wrapper.findAll('.calculation .sign')
    expect(signs.map(s => s.find('.d-sr-only').text())).toEqual(['minus', 'minus', 'equals'])
    expect(signs.map(s => s.find('[aria-hidden="true"]').text())).toEqual(['-', '-', '='])
  })

  it('AC-58: each figure label and figure is on the page once', async () => {
    await show(fixtureE())
    const leaves = [...document.body.querySelectorAll('*')].filter(e => !e.children.length)
      .map(e => clean(e.textContent))
    for (const label of ['Living costs', 'Saved from income']) {
      expect(leaves.filter(l => l === label), label).toHaveLength(1)
    }
    expect(wrapper.findAll('.calculation .label').filter(l => l.text() === 'Income')).toHaveLength(1)
    expect(text().match(/\$10,000\.00/g)).toHaveLength(1)
    expect(text().match(/\$88,000\.00/g)).toHaveLength(1)
  })

  it('AC-75: "Income by source" starts closed and lists items with links', async () => {
    await show(fixtureV())
    const toggle = buttonByText('Income by source')
    expect(toggle.attributes('type')).toBe('button')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(displayed(controlled(toggle))).toBe(false)
    await toggle.trigger('click')
    expect(toggle.attributes('aria-expanded')).toBe('true')
    expect(displayed(controlled(toggle))).toBe(true)
    expect(controlled(toggle).findAll('.line').map(l => clean(l.text()))).toEqual(['Salary$100,000.00'])
    expect(controlled(toggle).findComponent(RouterLinkStub).props('to'))
      .toEqual({ name: 'insights', params: { year: 2023 }, query: { section: 'Income', item: 'Salary' } })
    expect(toggle.find('.v-icon').attributes('aria-hidden')).toBe('true')
    await toggle.trigger('click')
    expect(displayed(controlled(toggle))).toBe(false)
  })

  it('AC-75: several income sections add the section name, in the API order; no income hides it', async () => {
    await show(fixtureE({ incomeSections: [
      { name: 'Pay', amount: 90, share: null, items: [{ name: 'Bonus', amount: 60 }, { name: 'Salary', amount: 30 }] },
      { name: 'Side', amount: 10, share: null, items: [{ name: 'Etsy', amount: 10 }] }] }))
    await buttonByText('Income by source').trigger('click')
    const rows = wrapper.findAll('#report-income .line')
    expect(rows.map(r => clean(r.find('.name').text()))).toEqual(['BonusPay', 'SalaryPay', 'EtsySide'])
    expect(rows.map(r => r.find('.line-amount').text())).toEqual(['$60.00', '$30.00', '$10.00'])

    await reshow(fixtureE({ incomeSections: [] }))
    expect(buttonByText('Income by source')).toBeUndefined()
    expect(wrapper.find('#report-income').exists()).toBe(false)
  })

  it('AC-2 / AC-76: the three groups in order, with totals and rows', async () => {
    await show(fixtureV())
    const toggle = buttonByText('Moved to and from savings')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(displayed(controlled(toggle))).toBe(false)
    await toggle.trigger('click')
    expect(toggle.attributes('aria-expanded')).toBe('true')
    const region = controlled(toggle)
    expect(region.findAll('h3').map(h => clean(h.text()))).toEqual(
      ['Put in$9,000.00', 'Taken out$2,000.00', 'Spent from savings$1,800.00'])
    expect(region.findAll('div.line').map(l => clean(l.text()))).toEqual(
      ['Savings / Emergency$9,000.00', 'Income / From savings$2,000.00', 'Vacation$1,800.00'])
    expect(region.findAll('.v-chip')).toHaveLength(0)
    expect(region.findAllComponents(RouterLinkStub).map(l => l.props('to').query)).toEqual(
      [{ section: 'Savings', item: 'Emergency' }, { section: 'Income', item: 'From savings' }])
    expect(card('Did we get ahead?').text()).toContain('Spent from savings')
    await buttonByText('Income by source').trigger('click')
    expect(wrapper.find('#report-income').text()).not.toContain('From savings')
  })

  it('AC-4: unknown funds are "No fund", alone or after the named ones', async () => {
    await show(fixtureE())
    await buttonByText('Moved to and from savings').trigger('click')
    expect(wrapper.findAll('#report-moved div.line').map(l => clean(l.text()))).toContain('No fund$2,000.00')
    await reshow(fixtureE({ paidFromSavings: { amount: 2000,
      funds: [{ name: 'Vacation', amount: 1800 }, { name: null, amount: 200 }] } }))
    await buttonByText('Moved to and from savings').trigger('click')
    expect(wrapper.findAll('#report-moved div.line').map(l => clean(l.text())).slice(-2))
      .toEqual(['Vacation$1,800.00', 'No fund$200.00'])
  })

  it('AC-76: a group without rows is hidden, and without any group the whole part', async () => {
    await show(fixtureE({ movedInItems: [], movedIn: 0 }))
    await buttonByText('Moved to and from savings').trigger('click')
    expect(wrapper.findAll('#report-moved h3').map(h => clean(h.text()))).toEqual(['Spent from savings$2,000.00'])
    await reshow(baseReport({ savingsBalance: balance() }))
    expect(buttonByText('Moved to and from savings')).toBeUndefined()
    expect(wrapper.find('#report-moved').exists()).toBe(false)
  })

  it('AC-19: a put-in row outside the Savings section has the chip, without a hint', async () => {
    await show(fixtureE({ movedInItems: [
      { sectionName: 'Savings', itemName: 'Emergency', amount: 7000, inSavingsSection: true },
      { sectionName: 'Misc', itemName: 'Transfer', amount: 250, inSavingsSection: false }] }))
    await buttonByText('Moved to and from savings').trigger('click')
    const region = wrapper.find('#report-moved')
    expect(region.findAll('.v-chip').map(c => c.text())).toEqual(['Not under Savings'])
    const content = clean(region.text())
    expect(content.indexOf('Not under Savings')).toBeGreaterThan(content.indexOf('Misc / Transfer'))
    expect(content).not.toContain('If this was a purchase')
    expect(content).not.toContain('Outside your Savings section')
  })
})

describe('To fix', () => {
  const needs = { needsLink: fixtureE().needsLink }
  const possible = transfers(transfer(5, 700, 'POSSIBLE_TRANSFER'))
  const NOT_COUNTED = '3 transactions not counted: $125.00 out, $30.00 in'
  const TO_LINK = '$2,000.00 to link to a savings account'
  const TRANSFER = '$700.00 may be a transfer from savings'

  it.each([
    [false, false, false], [true, false, false], [false, true, false], [false, false, true],
    [true, true, false], [true, false, true], [false, true, true], [true, true, true]
  ])('AC-73: not counted %s, to link %s, transfers %s', async (hasMissing, hasNeeds, hasTransfers) => {
    await show(baseReport({
      ...(hasMissing ? { missing: notCounted } : {}),
      ...(hasNeeds ? needs : {}),
      ...(hasTransfers ? possible : {}) }))
    if (!hasMissing && !hasNeeds && !hasTransfers) {
      expect(fixBox().exists()).toBe(false)
      expect(titles()).not.toContain('To fix')
      expect(wrapper.element.parentElement.textContent).not.toContain('To fix')
      return
    }
    expect(wrapper.findAll('.v-alert')).toHaveLength(1)
    expect(titles()[0]).toBe('To fix')
    const content = clean(fixBox().text())
    const lines = [[hasMissing, NOT_COUNTED], [hasNeeds, TO_LINK], [hasTransfers, TRANSFER]]
    const positions = lines.filter(([shown]) => shown).map(([, line]) => content.indexOf(line))
    expect(positions.every(p => p >= 0)).toBe(true)
    expect(positions).toEqual([...positions].sort((a, b) => a - b))
    for (const [shown, line] of lines) expect(content.includes(line)).toBe(shown)
    expect(content.includes('without a category')).toBe(hasMissing)
    expect(fixBox().findAll('button').filter(b => clean(b.text()) === 'Show'))
      .toHaveLength([hasMissing, hasNeeds, hasTransfers].filter(Boolean).length)
    // the alert's own icon only
    expect(fixBox().findAll('.v-icon')).toHaveLength(1)
  })

  it('AC-35: the box comes first, with counts per kind', async () => {
    await show(fixtureE({ missing: notCounted }))
    const content = clean(fixBox().text())
    expect(content).toContain(NOT_COUNTED)
    expect(content).toContain('1 without a category')
    expect(content).toContain('2 other')
    expect(titles()).toEqual(['To fix', 'Did we get ahead?', 'Savings accounts', 'Where did it all go?',
      'Where was the plan wrong?'])
  })

  it('AC-36: "View" links to the filtered Transactions page; "Show" lists the others with reasons', async () => {
    await show(fixtureE({ missing: notCounted }))
    const view = wrapper.findAllComponents({ name: 'VBtn' })
      .find(b => b.attributes('aria-label') === 'View transactions without a category')
    expect(view).toBeTruthy()
    expect(clean(view.text())).toBe('View')
    expect(view.props('to')).toEqual({ name: 'transactions',
      query: { uncategorized: 'true', startDate: '2024-01-01', endDate: '2024-12-31' } })
    const toggle = buttonByLabel('Show other transactions not counted')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(displayed(controlled(toggle))).toBe(false)
    await toggle.trigger('click')
    expect(toggle.attributes('aria-expanded')).toBe('true')
    expect(toggle.attributes('aria-label')).toBe('Hide other transactions not counted')
    expect(toggle.text()).toBe('Hide')
    const region = controlled(toggle)
    expect(displayed(region)).toBe(true)
    const items = region.findAll('li').map(li => clean(li.text()))
    expect(items[0]).toContain('No budget item')
    expect(items[1]).toContain('Wrong month')
    expect(items[1]).not.toContain('different month')
    expect(region.findAllComponents(RouterLinkStub).map(l => l.props('to').query))
      .toEqual([{ transactionId: 12 }, { transactionId: 13 }])
  })

  it('AC-37 / AC-81: singular, with a zero amount in and nothing without a category', async () => {
    await show(fixtureE({ needsLink: { amount: 0, transactions: [] },
      missing: { count: 1, moneyOut: 45, moneyIn: 0, noCategoryCount: 0, transactions: [notCounted.transactions[1]] } }))
    const content = clean(fixBox().text())
    // adjacent elements have no space between them in textContent
    expect(content.startsWith('To fix1 transaction not counted: $45.00 out1 otherShow')).toBe(true)
    expect(content).not.toContain(' in,')
    expect(content).not.toContain('$0.00')
    expect(content).not.toContain('without a category')
    expect(buttonByLabel('View transactions without a category').exists()).toBe(false)
  })

  it('AC-81: only money in, only one line without "Show", and both amounts zero', async () => {
    const line = () => clean(fixBox().find('h2 + div > div').text())
    await show(baseReport({ missing: { count: 2, moneyOut: 0, moneyIn: 30, noCategoryCount: 2, transactions: [] } }))
    expect(line()).toBe('2 transactions not counted: $30.00 in')
    expect(clean(fixBox().text())).toContain('2 without a category')
    expect(clean(fixBox().text())).not.toContain('other')
    expect(buttonByText('Show')).toBeUndefined()
    await reshow(baseReport({ missing: { count: 1, moneyOut: 0, moneyIn: 0, noCategoryCount: 1, transactions: [] } }))
    expect(line()).toBe('1 transaction not counted')
  })

  it('AC-5 / AC-43: "Show" for the amount to link opens a list of links', async () => {
    await show(fixtureE())
    const toggle = buttonByLabel('Show transactions to link to a savings account')
    expect(toggle.element.tagName).toBe('BUTTON')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(displayed(controlled(toggle))).toBe(false)
    expect(clean(toggle.element.parentElement.textContent)).toBe('$2,000.00 to link to a savings accountShow')

    await toggle.trigger('click')

    const region = controlled(toggle)
    expect(displayed(region)).toBe(true)
    expect(toggle.attributes('aria-expanded')).toBe('true')
    expect(toggle.attributes('aria-label')).toBe('Hide transactions to link to a savings account')
    expect(toggle.text()).toBe('Hide')
    expect(toggle.element.parentElement.nextElementSibling).toBe(region.element)
    const row = clean(region.text())
    expect(row).toContain('Vanguard')
    expect(row).toContain('-$2,000.00')
    expect(row).toContain('Savings / Roth IRA')
    expect(row).toContain('Not linked')
    expect(row).toContain(new Date(2024, 0, 5).toLocaleDateString())
    expect(region.findComponent(RouterLinkStub).props('to'))
      .toEqual({ name: 'transactions', query: { transactionId: 42 } })
    await toggle.trigger('click')
    expect(displayed(region)).toBe(false)
  })

  it('AC-16: income linked only to a fund is shown as a possible transfer', async () => {
    await show(fixtureE(transfers(transfer(7, 700, 'FUND_ONLY', 'Salary'))))
    expect(clean(fixBox().text())).toContain(TRANSFER)
    const toggle = buttonByLabel('Show possible transfers from savings')
    await toggle.trigger('click')
    expect(clean(controlled(toggle).text())).toContain('+$700.00')
    expect(clean(controlled(toggle).find('li').text())).toContain('Only linked to a fund')
  })

  it('AC-64 / AC-66: transfers list with the text above, reasons only where there is one', async () => {
    await show(fixtureV(transfers(
      transfer(5, 1000, 'POSSIBLE_TRANSFER'),
      transfer(6, 700, 'FUND_ONLY', 'Salary'),
      transfer(7, 50, 'LINKED_AS_DEPOSIT'))))
    const toggle = buttonByLabel('Show possible transfers from savings')
    expect(toggle.element.tagName).toBe('BUTTON')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(displayed(controlled(toggle))).toBe(false)
    await toggle.trigger('click')
    const region = controlled(toggle)
    expect(toggle.attributes('aria-expanded')).toBe('true')
    expect(toggle.attributes('aria-label')).toBe('Hide possible transfers from savings')
    expect(clean(region.text()).startsWith('Already entered in Savings? Delete that entry before linking.')).toBe(true)
    const items = region.findAll('li')
    expect(items).toHaveLength(3)
    // date, merchant, amount, section and item: no fifth element for POSSIBLE_TRANSFER
    expect(items[0].find('a').element.children).toHaveLength(4)
    expect(clean(items[0].text())).toContain('+$1,000.00')
    expect(clean(items[0].text())).toContain('Income / From savings')
    expect(text()).not.toContain('Looks like a transfer')
    expect(items[1].find('a').element.children).toHaveLength(5)
    expect(clean(items[1].text()).endsWith('Only linked to a fund')).toBe(true)
    expect(clean(items[2].text()).endsWith('Linked as a deposit')).toBe(true)
    expect(text()).not.toContain('not a withdrawal')
    expect(region.findAllComponents(RouterLinkStub).map(l => l.props('to'))).toEqual(
      [5, 6, 7].map(id => ({ name: 'transactions', query: { transactionId: id } })))
  })

  it('AC-68: one line for the combined amount', async () => {
    await show(fixtureV(transfers(transfer(6, 700, 'FUND_ONLY', 'Salary'), transfer(5, 1000, 'POSSIBLE_TRANSFER'))))
    expect(text().match(/may be a transfer from savings/g)).toHaveLength(1)
    expect(clean(fixBox().text())).toContain('$1,700.00 may be a transfer from savings')
    await openEverything()
    expect(wrapper.findAll('#report-possible-transfers li')).toHaveLength(2)
  })

  it('AC-73: several lists can be open at once', async () => {
    await show(fixtureE({ missing: notCounted, ...possible }))
    const toggles = fixBox().findAll('button[aria-expanded]')
    expect(toggles).toHaveLength(3)
    for (const toggle of toggles) await toggle.trigger('click')
    for (const toggle of toggles) {
      expect(toggle.attributes('aria-expanded')).toBe('true')
      expect(displayed(controlled(toggle))).toBe(true)
    }
    await toggles[1].trigger('click')
    expect(toggles.map(t => t.attributes('aria-expanded'))).toEqual(['true', 'false', 'true'])
  })

  it('a long list shows 10 and then "Show all"', async () => {
    const rows = Array.from({ length: 13 }, (_, i) => transaction(i + 1))
    await show(fixtureE({ needsLink: { amount: 13, transactions: rows } }))
    await buttonByLabel('Show transactions to link to a savings account').trigger('click')
    const region = () => wrapper.find('#report-needs-link')
    expect(region().findAll('li')).toHaveLength(10)
    await buttonByText('Show all').trigger('click')
    expect(region().findAll('li')).toHaveLength(13)
    expect(buttonByText('Show all')).toBeUndefined()
  })
})

describe('Where did it all go?', () => {
  const rows = () => card('Where did it all go?').findAll('button.section-row')

  it('AC-21: living sections in order with amount and share; no income or savings row', async () => {
    await show(fixtureE())
    expect(rows().map(r => [r.find('.name').text(), r.find('.amount').text(), clean(r.find('.share').text())]))
      .toEqual([['Food', '$86,000.00', '97.7% of living costs'], ['Vacation', '$2,000.00', '2.3% of living costs']])
    expect(rows().map(r => r.find('.share .d-sr-only').text())).toEqual(['of living costs', 'of living costs'])
    const content = cardText('Where did it all go?')
    expect(content).not.toContain('Savings')
    expect(content).not.toContain('Income')
    expect(content).not.toContain('$100,000.00')
  })

  it('AC-23 / AC-43: rows are buttons that open independently; items link to their insight page', async () => {
    await show(fixtureE())
    for (const row of rows()) {
      expect(row.attributes('type')).toBe('button')
      expect(row.attributes('aria-expanded')).toBe('false')
      expect(controlled(row).exists()).toBe(true)
    }
    const [food, vacation] = rows()
    await food.trigger('click')
    expect([food, vacation].map(r => r.attributes('aria-expanded'))).toEqual(['true', 'false'])
    await vacation.trigger('click')
    expect([food, vacation].map(r => r.attributes('aria-expanded'))).toEqual(['true', 'true'])
    expect(displayed(controlled(food))).toBe(true)
    expect(displayed(controlled(vacation))).toBe(true)
    expect(controlled(food).findComponent(RouterLinkStub).props('to'))
      .toEqual({ name: 'insights', params: { year: 2024 }, query: { section: 'Food', item: 'Groceries' } })
  })

  it('AC-43: chevrons and bars are hidden from screen readers', async () => {
    await show(fixtureE())
    const row = rows()[0]
    expect(row.find('.chevron').attributes('aria-hidden')).toBe('true')
    expect(row.find('.bar').attributes('aria-hidden')).toBe('true')
  })

  it('AC-24: null shares show "-" and negative amounts have an empty bar', async () => {
    await show(baseReport({ livingCosts: -50, livingSections: [
      { name: 'Food', amount: -50, share: null, items: [{ name: 'Groceries', amount: -50, share: null }] }] }))
    const row = rows()[0]
    expect(row.find('.share').text()).toBe('-')
    expect(row.find('.share .d-sr-only').exists()).toBe(false)
    expect(row.find('.amount').text()).toBe('-$50.00')
    expect(row.find('.v-progress-linear').attributes('aria-valuenow')).toBe('0')
  })

  it('AC-24: without living sections the card is hidden', async () => {
    await show(fixtureE({ livingSections: [] }))
    expect(card('Where did it all go?')).toBeUndefined()
    expect(titles()).not.toContain('Where did it all go?')
  })

  it('AC-79: bars are scaled to the largest section', async () => {
    await show(fixtureE())
    const bars = rows().map(row => row.findComponent({ name: 'VProgressLinear' }))
    expect(Number(bars[0].props('modelValue'))).toBe(100)
    expect(Number(bars[1].props('modelValue'))).toBeCloseTo(2000 / 86000 * 100, 5)
  })
})

describe('Where was the plan wrong?', () => {
  const plan = () => card('Where was the plan wrong?')
  const names = key => wrapper.findAll(`#report-${key} .miss-name a`).map(a => a.text())
  const five = prefix => [1, 2, 3, 4, 5].map(i => `${prefix} ${i}`)
  const upTo = (n, prefix) => Array.from({ length: n }, (_, i) => `${prefix} ${i + 1}`)

  it('AC-25: row wording', async () => {
    await show(fixtureE({ plansTooLow: [miss('Groceries')] }))
    expect(plan().find('h3').text()).toBe('Planned too low')
    const content = cardText('Where was the plan wrong?')
    expect(content).toContain('10 of 12 months')
    expect(content).toContain('$1,500.00 over')
    expect(content).toContain('average $725.00, plan $600.00')
    expect(content).not.toContain('Planned too high')
    expect(content).not.toContain('No repeated misses.')
  })

  it('AC-29 / AC-30: rows under "Planned too high" have the section name and no chip', async () => {
    await show(fixtureE({ plansTooHigh: [
      miss('Salary', { kind: 'INCOME', sectionName: 'Pay', missedAmount: 3000 }),
      miss('Roth IRA', { kind: 'SAVINGS', sectionName: 'Retirement' }),
      miss('Clothing', { monthsMissed: 4, missedAmount: 400, averagePlanned: 200, averageActual: 100 })] }))
    expect(plan().findAll('.v-chip')).toHaveLength(0)
    expect(plan().findAll('.miss-name').map(m => clean(m.text())))
      .toEqual(['SalaryPay', 'Roth IRARetirement', 'ClothingFood'])
    expect(plan().text()).toContain('$3,000.00 under')
    expect(clean(plan().text())).toContain('4 of 12 months$400.00 under')
    expect(plan().findAllComponents(RouterLinkStub)[1].props('to'))
      .toEqual({ name: 'insights', params: { year: 2024 }, query: { section: 'Retirement', item: 'Roth IRA' } })
    expect(cardText('Where was the plan wrong?')).not.toContain('Planned too low')
  })

  it('AC-80: without any miss the card says only that', async () => {
    await show(fixtureE({ year: new Date().getFullYear() }))
    expect(cardText('Where was the plan wrong?')).toBe('Where was the plan wrong?No repeated misses.')
    expect(plan().findAll('h3')).toHaveLength(0)
  })

  it.each([0, 1, 5, 6, 23])('AC-74: %i misses too low', async count => {
    await show(fixtureE({ plansTooLow: misses(count, 'Low'), plansTooHigh: misses(1, 'High') }))
    expect(names('tooLow')).toEqual(upTo(Math.min(count, 5), 'Low'))
    expect(plan().findAll('h3').map(h => h.text()))
      .toEqual(count > 0 ? ['Planned too low', 'Planned too high'] : ['Planned too high'])
    const button = buttonByLabel('Show all items planned too low')
    expect(button.exists()).toBe(count > 5)
    if (count > 5) {
      await button.trigger('click')
      expect(names('tooLow')).toEqual(upTo(count, 'Low'))
      await button.trigger('click')
      expect(names('tooLow')).toEqual(five('Low'))
    }
    expect(buttonByLabel('Show all items planned too high').exists()).toBe(false)
  })

  it.each([0, 1, 5, 6, 23])('AC-74: %i misses too high', async count => {
    await show(fixtureE({ plansTooLow: misses(1, 'Low'), plansTooHigh: misses(count, 'High') }))
    expect(names('tooHigh')).toEqual(upTo(Math.min(count, 5), 'High'))
    const button = buttonByLabel('Show all items planned too high')
    expect(button.exists()).toBe(count > 5)
    if (count > 5) {
      await button.trigger('click')
      expect(names('tooHigh')).toEqual(upTo(count, 'High'))
    }
    expect(buttonByLabel('Show all items planned too low').exists()).toBe(false)
  })

  it('AC-74: the API order is kept', async () => {
    const rows = ['Zed', 'Alpha', 'Mid', 'B', 'Y', 'A', 'C'].map((n, i) => miss(n, { missedAmount: 700 - i }))
    await show(fixtureE({ plansTooLow: rows }))
    expect(names('tooLow')).toEqual(['Zed', 'Alpha', 'Mid', 'B', 'Y'])
  })

  it('AC-74 / AC-43: 7 and 6 misses, the two buttons work separately and reset on a year change', async () => {
    const data = year => fixtureE({ year, plansTooLow: misses(7, 'Low'), plansTooHigh: misses(6, 'High') })
    await show(data(2024))
    const low = buttonByLabel('Show all items planned too low')
    const high = buttonByLabel('Show all items planned too high')
    for (const button of [low, high]) {
      expect(button.element.tagName).toBe('BUTTON')
      expect(button.text()).toBe('Show all')
      expect(button.attributes('aria-expanded')).toBe('false')
      expect(controlled(button).exists()).toBe(true)
    }
    low.element.focus()
    await low.trigger('click')
    expect(document.activeElement).toBe(low.element)
    expect(names('tooLow')).toHaveLength(7)
    expect(names('tooHigh')).toHaveLength(5)
    expect(low.text()).toBe('Show fewer')
    expect(low.attributes('aria-label')).toBe('Show fewer items planned too low')
    expect(low.attributes('aria-expanded')).toBe('true')
    expect(high.attributes('aria-expanded')).toBe('false')
    await high.trigger('click')
    expect(high.attributes('aria-label')).toBe('Show fewer items planned too high')
    await low.trigger('click')
    expect(names('tooLow')).toHaveLength(5)
    expect(names('tooHigh')).toHaveLength(6)
    await low.trigger('click')

    budgetApi.getYearReport.mockResolvedValue({ data: data(2023) })
    await wrapper.setProps({ year: 2023 })
    await flushPromises()

    expect(names('tooLow')).toHaveLength(5)
    expect(names('tooHigh')).toHaveLength(5)
    expect(buttonByLabel('Show all items planned too low').attributes('aria-expanded')).toBe('false')
    expect(buttonByLabel('Show all items planned too high').attributes('aria-expanded')).toBe('false')
  })
})

describe('Removed text', () => {
  const REMOVED = ['Annual summary', 'Why this differs', 'was added on', 'Accounts removed', 'How total saved',
    'Made up of', 'Left over', 'averaged', 'A month is a miss', 'Item pages show', 'part of the savings balance',
    'If this was a purchase',
    // other wording of the old page
    'Total saved', 'Savings balance', 'opening balance', 'counted twice', 'through linked transactions',
    'without a transaction', 'so total saved may be up to', 'may be money taken', 'of living costs was paid',
    'Share of living costs', 'The current month is included', 'Without money moved', 'Income does not include',
    'in no total', 'needs an account link', 'Plans that were', 'covers ', 'Outside your Savings section',
    'Looks like a transfer']

  it('AC-72: fixture E with every part open has none of the removed texts', async () => {
    await show(fixtureE())
    await openEverything()
    for (const removed of REMOVED) expect(text().toLowerCase(), removed).not.toContain(removed.toLowerCase())
  })

  it('AC-72: data that used to trigger every note shows none of them', async () => {
    await show(everything())
    await openEverything()
    for (const removed of REMOVED) expect(text().toLowerCase(), removed).not.toContain(removed.toLowerCase())
  })

  it('AC-72: every piece of text is a label from "Look and flow", a name or an amount', async () => {
    const data = everything()
    await show(data)
    await openEverything()
    const labels = ['To fix', 'View', 'Hide', 'Show fewer', 'Already entered in Savings? Delete that entry before linking.',
      'Did we get ahead?', 'Income', 'minus', '-', 'equals', '=', 'Living costs', 'To link', 'Saved from income',
      'Income by source', 'Moved to and from savings', 'Put in', 'Taken out', 'Spent from savings', 'No fund',
      'Not under Savings', 'Savings accounts', 'Jan 1', 'Today', 'Change', 'Emergency fund', 'Where did it all go?',
      'of living costs', 'Where was the plan wrong?', 'Planned too low', 'Planned too high',
      'No budget item', 'Wrong month', 'Only linked to a fund', 'Not linked', 'Linked as a deposit']
    const names = ['Salary', 'Food', 'Groceries', 'Vacation', 'Trip', 'Savings', 'Emergency', 'Misc', 'Transfer',
      'From savings', 'Pay', 'Roth IRA', 'Vanguard', 'No item shop', 'Wrong month shop', 'Bank 5', 'Bank 6', 'Bank 7',
      'Emergency, emergency - car', ...misses(6, 'Low').map(m => m.itemName)]
    const money = '-?\\$[\\d,]+\\.\\d{2}'
    const patterns = [`[+-]?${money}`, '\\d+ transactions? not counted: .*', '\\d+ without a category', '\\d+ other',
      `${money} to link to a savings account`, `${money} may be a transfer from savings`,
      '-?\\d+\\.\\d% of income', '\\d+%', '\\d+\\.\\d%', `${money} of ${money}, \\d+\\.\\d months of living costs`,
      '\\d+ of \\d+ months', `${money} (over|under)`, `average ${money}, plan ${money}`,
      '\\d{1,2}/\\d{1,2}/\\d{4}'].map(p => new RegExp(`^${p}$`))
    const dates = [...data.missing.transactions, ...data.needsLink.transactions, ...data.possibleTransfers.transactions]
      .map(t => new Date(t.date + 'T00:00:00').toLocaleDateString())

    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
    const unknown = []
    while (walker.nextNode()) {
      const piece = clean(walker.currentNode.textContent)
      if (!piece) continue
      const bare = piece.replace(/^\/ /, '').replace(/ \/$/, '')
      if (!labels.includes(bare) && !names.includes(bare) && !dates.includes(bare) &&
        !patterns.some(p => p.test(piece))) unknown.push(piece)
    }
    expect(unknown).toEqual([])
  })
})

describe('Page states', () => {
  it('blocks come in the specified order, each titled with an h2', async () => {
    await show(fixtureE())
    expect(titles()).toEqual(['To fix', 'Did we get ahead?', 'Savings accounts', 'Where did it all go?',
      'Where was the plan wrong?'])
  })

  it('AC-40: no budgets: "To fix", savings with the fund without months, then the message', async () => {
    await show(baseReport({ year: 2019, hasBudgets: false, savingsBalance: balance({ endDate: '2019-12-31' }),
      emergencyFund: fund({ monthsCovered: null, averageMonthlyLivingCosts: null, monthsAveraged: 0 }),
      missing: { count: 1, moneyOut: 80, moneyIn: 0, noCategoryCount: 1, transactions: [] } }))
    expect(titles()).toEqual(['To fix', 'Savings accounts'])
    const savings = cardText('Savings accounts')
    expect(savings).toContain('Jan 1$40,000.00')
    expect(savings).toContain('$22,000.00 of $30,000.00')
    expect(savings).toContain('73%')
    expect(savings).not.toContain('months')
    expect(text()).not.toContain('Saved from income')
    const all = text()
    expect(all.indexOf('not counted')).toBeLessThan(all.indexOf('Savings accounts'))
    expect(all.indexOf('Savings accounts')).toBeLessThan(all.indexOf('No budgets created for 2019 yet.'))
    expect(all.endsWith('No budgets created for 2019 yet.')).toBe(true)
  })

  it('AC-40 / AC-57: no budgets and nothing else (a future year): only the message', async () => {
    await show(baseReport({ year: 2090, hasBudgets: false }))
    expect(wrapper.findAll('h2')).toHaveLength(0)
    expect(text()).toBe('No budgets created for 2090 yet.')
  })

  it('AC-57: a future year with budgets has no savings card', async () => {
    await show(fixtureE({ year: 2090, savingsBalance: null, emergencyFund: null }))
    expect(card('Savings accounts')).toBeUndefined()
    expect(card('Emergency fund')).toBeUndefined()
  })

  it('AC-43: every button is named, controls one element and no id is used twice', async () => {
    await show(everything())
    await openEverything()
    const ids = [...document.body.querySelectorAll('[id]')].map(e => e.id).filter(id => id.startsWith('report-'))
    const allIds = [...document.body.querySelectorAll('[id]')].map(e => e.id)
    expect(new Set(allIds).size).toBe(allIds.length)
    const expandable = wrapper.findAll('[aria-expanded]')
    // 3 in "To fix", 2 disclosures, 2 sections, 1 plan list with more than 5 rows
    expect(expandable).toHaveLength(8)
    for (const button of expandable) {
      expect(button.element.tagName).toBe('BUTTON')
      expect(button.attributes('aria-expanded')).toBe('true')
      expect(ids.filter(id => id === button.attributes('aria-controls'))).toHaveLength(1)
    }
    expect(expandable.map(b => b.attributes('aria-label') ?? clean(b.text()))).toEqual([
      'Hide other transactions not counted',
      'Hide transactions to link to a savings account',
      'Hide possible transfers from savings',
      'Income by source',
      'Moved to and from savings',
      expect.stringContaining('Food'),
      expect.stringContaining('Vacation'),
      'Show fewer items planned too low'])
  })

  it('loading indicator is named "Loading report"', async () => {
    budgetApi.getYearReport.mockReturnValue(new Promise(() => {}))
    mountReport()
    expect(wrapper.find('.v-progress-circular').attributes('aria-label')).toBe('Loading report')
  })

  it('AC-41: a failed request shows the message and "Try again" reloads', async () => {
    budgetApi.getYearReport.mockRejectedValueOnce(new Error('Network Error'))
    mountReport()
    await flushPromises()
    expect(clean(wrapper.find('.v-alert').text())).toBe('Unable to load the report. Try again')
    expect(wrapper.find('.v-progress-circular').exists()).toBe(false)

    budgetApi.getYearReport.mockResolvedValueOnce({ data: fixtureE() })
    await buttonByText('Try again').trigger('click')
    await flushPromises()

    expect(budgetApi.getYearReport).toHaveBeenCalledTimes(2)
    expect(text()).not.toContain('Unable to load')
    expect(wrapper.findAll('h2')).toHaveLength(5)
  })

  it('reloads on a year change and every expandable part starts closed again', async () => {
    await show(everything())
    await openEverything()
    budgetApi.getYearReport.mockResolvedValue({ data: { ...everything(), year: 2023 } })

    await wrapper.setProps({ year: 2023 })
    await flushPromises()

    expect(budgetApi.getYearReport).toHaveBeenLastCalledWith(2023)
    const expanded = wrapper.findAll('[aria-expanded]')
    expect(expanded).toHaveLength(8)
    expect(expanded.every(b => b.attributes('aria-expanded') === 'false')).toBe(true)
    expect(wrapper.findAll('#report-tooLow .miss-head')).toHaveLength(5)
  })

  it('ignores a late response for a year no longer shown', async () => {
    const pending = {}
    budgetApi.getYearReport.mockImplementation(year =>
      new Promise((resolve, reject) => { pending[year] = { resolve, reject } }))
    mountReport(2024)
    await wrapper.setProps({ year: 2023 })
    pending[2023].resolve({ data: fixtureV() })
    await flushPromises()
    pending[2024].resolve({ data: fixtureE() })
    await flushPromises()
    expect(text()).toContain('$12,200.00')
    expect(text()).not.toContain('$10,000.00')
  })

  it('a late success does not end the loading of the newer year, and a late failure shows no error', async () => {
    const pending = {}
    budgetApi.getYearReport.mockImplementation(year =>
      new Promise((resolve, reject) => { pending[year] = { resolve, reject } }))
    mountReport(2024)
    await wrapper.setProps({ year: 2023 })
    await wrapper.setProps({ year: 2022 })
    pending[2024].resolve({ data: fixtureE() })
    pending[2023].reject(new Error('late'))
    await flushPromises()
    expect(wrapper.find('.v-progress-circular').exists()).toBe(true)
    expect(text()).not.toContain('Unable to load')
    expect(text()).not.toContain('$10,000.00')
  })
})

// jsdom does no layout. These only check that the rules the layout relies on are there and apply to
// the elements; the positions themselves have to be checked in a browser.
describe('Layout rules', () => {
  const style = source => source.slice(source.indexOf('<style'))
  const scoped = node => Object.keys(node.attributes()).some(a => a.startsWith('data-v-'))

  it('AC-78: h2, h3 and the transaction list have no margin, and carry the scope of that rule', async () => {
    expect(style(yearReportSource)).toMatch(/\nh2,\s*h3 \{\s*margin: 0;/)
    expect(style(transactionListSource)).toMatch(/\.transaction-list \{[^}]*margin: 0;/)
    await show(everything())
    await openEverything()
    const headings = [...wrapper.findAll('h2'), ...wrapper.findAll('h3')]
    expect(headings.length).toBeGreaterThan(8)
    for (const heading of headings) {
      expect(scoped(heading), heading.text()).toBe(true)
      expect(heading.classes().filter(c => /^m[abtlrxyse]?-/.test(c))).toEqual([])
    }
    const lists = wrapper.findAll('ul')
    expect(lists).toHaveLength(3)
    for (const list of lists) {
      expect(scoped(list)).toBe(true)
      expect(list.classes()).toContain('transaction-list')
    }
  })

  it('AC-79: from 600 px the section rows have no content-sized column', () => {
    const columns = style(yearReportSource).match(/\.section-row,\s*\.item-row \{[^}]*grid-template-columns: ([^;]+);/)[1]
    expect(columns).not.toContain('auto')
    expect(columns).toContain('15ch')
  })

  it('AC-42: names wrap anywhere and amounts do not break', () => {
    expect(style(yearReportSource)).toMatch(/\.name \{[^}]*overflow-wrap: anywhere;/)
    expect(style(yearReportSource)).toMatch(/\.money \{\s*white-space: nowrap;/)
    expect(style(transactionListSource)).toMatch(/\.transaction-link \{[^}]*overflow-wrap: anywhere;/)
    expect(style(transactionListSource)).toMatch(/\.money \{\s*white-space: nowrap;/)
  })
})
