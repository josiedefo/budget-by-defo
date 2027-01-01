// The Months | Report switch in the real App, router, stores and api client. Only the network
// (an axios adapter) and the service-worker registration are replaced.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { fixtureE, baseReport } from '../../tests/yearReportData'

vi.mock('@/composables/usePwaUpdate', async () => {
  const { ref } = await import('vue')
  return {
    usePwaUpdate: () => ({ needRefresh: ref(false), offlineReady: ref(false), applyUpdate: () => {} })
  }
})

globalThis.IntersectionObserver = class {
  observe() {}
  unobserve() {}
  disconnect() {}
}

// The first test transforms the whole app, which can exceed the 5s default.
vi.setConfig({ testTimeout: 30000 })

let wrapper
let requests
let router
let reportDown
let reportExtra

const summary = year => ({
  year, months: [{ month: 1, budgetId: 1, plannedIncome: 0, actualIncome: 100000, plannedExpenses: 0,
    actualExpenses: 97000, plannedSavings: 0, actualSavings: 3000, keyItems: [] }],
  totalPlannedIncome: 0, totalActualIncome: 100000, totalPlannedExpenses: 0, totalActualExpenses: 97000,
  totalPlannedSavings: 0, totalActualSavings: 3000
})

function reply(config) {
  const url = config.url
  if (url === '/auth/status') return { signInRequired: false, signedIn: true }
  let match = url.match(/^\/budgets\/(\d+)\/report$/)
  if (match) return fixtureE({ year: Number(match[1]), ...reportExtra })
  if (url.includes('item-insight')) {
    return { year: 2024, sectionName: 'Food', itemName: 'Groceries', isIncome: false, months: [],
      annualPlanned: 0, annualActual: 0, ytdActual: 0, monthlyAverageActual: 0, currentMonth: null,
      currentMonthActual: 0, currentMonthShare: 0 }
  }
  match = url.match(/^\/budgets\/(\d+)$/)
  if (match) return summary(Number(match[1]))
  if (url.startsWith('/budgets/')) return { id: 1, year: 2024, month: 1, sections: [] }
  if (url === '/transactions') {
    return { content: [], number: 0, size: 20, totalElements: 0, totalPages: 0 }
  }
  return []
}

async function open(path) {
  vi.resetModules()
  window.history.replaceState(null, '', path)
  const { createVuetify } = await import('vuetify')
  const components = await import('vuetify/components')
  const directives = await import('vuetify/directives')
  const { default: api } = await import('@/services/api')
  api.defaults.adapter = async config => {
    requests.push({ url: config.url, params: config.params })
    if (reportDown && config.url.endsWith('/report')) throw new Error('Network Error')
    return { data: reply(config), status: 200, statusText: '', headers: {}, config }
  }
  ;({ default: router } = await import('@/router'))
  const { default: App } = await import('@/App.vue')
  wrapper = mount(App, {
    attachTo: document.body,
    global: { plugins: [createPinia(), router, createVuetify({ components, directives })] }
  })
  await router.isReady()
  await flushPromises()
}

const urls = () => requests.map(r => r.url)
const bodyText = () => document.body.textContent.replace(/\s+/g, ' ')
const group = () => document.body.querySelector('[aria-label="Yearly view"]')
const switchButton = name => [...group().querySelectorAll('button')].find(b => b.textContent.trim() === name)
const address = () => window.location.pathname + window.location.search
const anchor = test => [...document.body.querySelectorAll('a')].find(test)

async function click(element) {
  expect(element, 'element to click').toBeTruthy()
  element.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 }))
  await settle()
}

// A navigation can outlast one flush.
async function settle() {
  await flushPromises()
  await new Promise(resolve => setTimeout(resolve, 100))
  await flushPromises()
}

async function back() {
  const moved = new Promise(resolve => window.addEventListener('popstate', resolve, { once: true }))
  window.history.back()
  await moved
  await settle()
}

async function yearArrow(icon) {
  await click(document.body.querySelector(`.v-main .${icon}`).closest('button'))
}

beforeEach(() => {
  requests = []
  reportDown = false
  reportExtra = {}
})

afterEach(() => {
  wrapper.unmount()
  document.body.innerHTML = ''
})

describe('Yearly view switch', () => {
  it('AC-39: without a query the Months view is shown and the report is not requested', async () => {
    await open('/budget/2024')
    expect(address()).toBe('/budget/2024')
    expect(bodyText()).toContain('2024 Summary')
    expect(bodyText()).toContain('Total Actual Savings')
    expect(bodyText()).toContain('Monthly Breakdown')
    expect(urls()).toContain('/budgets/2024')
    expect(urls().filter(u => u.endsWith('/report'))).toEqual([])
    expect(group()).toBeTruthy()
    expect(switchButton('Months').classList).toContain('v-btn--active')
  })

  it('AC-38: choosing Report adds ?view=report, changing year keeps it', async () => {
    await open('/budget/2024')
    await click(switchButton('Report'))
    expect(address()).toBe('/budget/2024?view=report')
    expect(urls()).toContain('/budgets/2024/report')
    expect(bodyText()).toContain('Income and living costs')
    expect(bodyText()).not.toContain('Monthly Breakdown')

    requests = []
    await yearArrow('mdi-chevron-left')
    expect(address()).toBe('/budget/2023?view=report')
    expect(urls()).toEqual(['/budgets/2023/report'])

    requests = []
    await yearArrow('mdi-chevron-right')
    expect(address()).toBe('/budget/2024?view=report')
    expect(urls()).toEqual(['/budgets/2024/report'])
  })

  it('AC-38: a reload of ?view=report keeps the report and does not fetch the summary', async () => {
    await open('/budget/2024?view=report')
    expect(bodyText()).toContain('Income and living costs')
    expect(switchButton('Report').classList).toContain('v-btn--active')
    expect(urls()).toContain('/budgets/2024/report')
    expect(urls()).not.toContain('/budgets/2024')
  })

  it('switching to Months fetches the summary of the year on screen; year changes refetch it', async () => {
    await open('/budget/2024?view=report')
    await yearArrow('mdi-chevron-left')
    requests = []

    await click(switchButton('Months'))
    expect(address()).toBe('/budget/2023')
    expect(urls()).toEqual(['/budgets/2023'])
    expect(bodyText()).toContain('2023 Summary')

    requests = []
    await yearArrow('mdi-chevron-left')
    expect(address()).toBe('/budget/2022')
    expect(urls()).toEqual(['/budgets/2022'])
  })

  it('clicking the chosen option again keeps it (the toggle is mandatory)', async () => {
    await open('/budget/2024?view=report')
    await click(switchButton('Report'))
    expect(address()).toBe('/budget/2024?view=report')
    expect(bodyText()).toContain('Income and living costs')
  })

  it('AC-23: an item opens its Insights page and Back returns to the report', async () => {
    await open('/budget/2024?view=report')
    const food = [...document.body.querySelectorAll('button.section-row')][0]
    await click(food)
    await click(anchor(a => a.textContent.trim() === 'Groceries'))
    expect(router.currentRoute.value.name).toBe('insights')
    expect(router.currentRoute.value.params.year).toBe('2024')
    expect(router.currentRoute.value.query).toEqual({ section: 'Food', item: 'Groceries' })

    await back()

    expect(address()).toBe('/budget/2024?view=report')
    expect(bodyText()).toContain('Income and living costs')
  })

  it('AC-5: a listed transaction is a real link that opens it on the Transactions page', async () => {
    await open('/budget/2024?view=report')
    await click(document.body.querySelector('[aria-label="Show transactions to link to a savings account"]'))
    const link = anchor(a => a.getAttribute('href') === '/transactions?transactionId=42')
    requests = []

    await click(link)

    expect(address()).toBe('/transactions?transactionId=42')
    const call = requests.filter(r => r.url === '/transactions').at(-1)
    expect(call.params.transactionId).toBe(42)
    expect(call.params.uncategorized).toBe(false)
    expect(call.params.startDate).toBeUndefined()
  })

  it('AC-36: "View" in "To fix" opens Transactions with "Uncategorized only" and the year dates', async () => {
    reportExtra = { missing: { count: 1, moneyOut: 80, moneyIn: 0, noCategoryCount: 1, transactions: [] } }
    await open('/budget/2024?view=report')
    requests = []

    await click(document.body.querySelector('[aria-label="View transactions without a category"]'))

    expect(router.currentRoute.value.name).toBe('transactions')
    expect(requests.filter(r => r.url === '/transactions').at(-1).params)
      .toMatchObject({ uncategorized: true, startDate: '2024-01-01', endDate: '2024-12-31' })
  })

  it('AC-64: a possible transfer opens on the Transactions page', async () => {
    reportExtra = { possibleTransfers: { amount: 1000, transactions: [{ id: 77, date: '2024-01-20', merchant: 'Bank',
      type: 'INCOME', amount: 1000, sectionName: 'Income', itemName: 'From savings', reason: 'POSSIBLE_TRANSFER' }] } }
    await open('/budget/2024?view=report')
    await click(document.body.querySelector('[aria-label="Show possible transfers from savings"]'))
    requests = []

    await click(anchor(a => a.getAttribute('href') === '/transactions?transactionId=77'))

    expect(address()).toBe('/transactions?transactionId=77')
    expect(requests.filter(r => r.url === '/transactions').at(-1).params.transactionId).toBe(77)
  })

  // spec 2026-12-31, AC-55
  it('AC-55: "History" of a goal opens that fund on the Savings tab', async () => {
    reportExtra = { savingsGoals: { notInFund: null, goals: [{ fundId: 3, name: 'Extra', closed: false,
      deleted: false, start: 5000, deposits: 0, movedIn: 0, movedOut: 3000, setAside: -3000, used: 0, released: 0,
      left: 2000 }] } }
    await open('/budget/2024?view=report')
    const goal = [...document.body.querySelectorAll('button.disclosure')].find(b => b.textContent.trim() === 'Extra')
    await click(goal)
    requests = []

    await click(document.body.querySelector('[aria-label="History of Extra"]'))

    expect(router.currentRoute.value.name).toBe('savings')
    expect(urls()).toContain('/savings/events/fund/3')
  })

  it('AC-41: an unreachable server shows the error with "Try again"', async () => {
    reportDown = true
    await open('/budget/2024?view=report')
    expect(bodyText()).toContain('Unable to load the report.')
    expect(bodyText()).not.toContain('Please try again')
    reportDown = false
    await click([...document.body.querySelectorAll('button')].find(b => b.textContent.trim() === 'Try again'))
    expect(bodyText()).toContain('Income and living costs')
  })
})

describe('/transactions address parameters', () => {
  const lastQuery = () => requests.filter(r => r.url === '/transactions').at(-1).params
  const dateInputs = () => [...document.body.querySelectorAll('input[type="date"]')].map(i => i.value)

  it('AC-36: uncategorized with the year dates turns the filter on', async () => {
    await open('/transactions?uncategorized=true&startDate=2024-01-01&endDate=2024-12-31')
    expect(lastQuery()).toMatchObject({ uncategorized: true, startDate: '2024-01-01', endDate: '2024-12-31' })
    expect(dateInputs()).toEqual(['2024-01-01', '2024-12-31'])
    const chip = [...document.body.querySelectorAll('.v-chip')].find(c => c.textContent.includes('Uncategorized only'))
    expect(chip.className).toContain('text-warning')
  })

  it('uncategorized alone is accepted', async () => {
    await open('/transactions?uncategorized=true')
    expect(lastQuery().uncategorized).toBe(true)
    expect(lastQuery().startDate).toBeUndefined()
  })

  it('existing parameters behave as before', async () => {
    await open('/transactions?sectionName=Food&budgetItemName=Groceries&startDate=2024-02-01&endDate=2024-02-29')
    expect(lastQuery()).toMatchObject({ sectionName: 'Food', budgetItemName: 'Groceries',
      startDate: '2024-02-01', endDate: '2024-02-29', uncategorized: false })
    expect(bodyText()).toContain('Food / Groceries')
  })

  it('transactionId still wins over every other parameter', async () => {
    await open('/transactions?transactionId=5&uncategorized=true')
    expect(lastQuery().transactionId).toBe(5)
    expect(lastQuery().uncategorized).toBe(false)
  })

  it('uncategorized=false does not turn the filter on', async () => {
    await open('/transactions?uncategorized=false')
    expect(lastQuery().uncategorized).toBe(false)
  })
})
