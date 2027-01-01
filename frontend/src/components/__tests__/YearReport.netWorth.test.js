// Spec 2026-12-31-net-worth-and-savings-by-goal, part 1: card, dialog and report working together.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import YearReport from '@/components/YearReport.vue'
import { budgetApi, netWorthApi } from '@/services/api'
import { fixtureE, fixtureN, netItem } from '../../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  budgetApi: { getYearReport: vi.fn() },
  netWorthApi: {
    getAll: vi.fn(), addItem: vi.fn(), updateItem: vi.fn(), deleteItem: vi.fn(), saveValues: vi.fn()
  }
}))

const vuetify = createVuetify({ components, directives })
let wrapper

const value = (date, amount) => ({ date, amount })
const stored = () => ({
  today: '2026-03-15',
  items: [{ id: 2, name: 'Cars', owed: false, values: [value('2023-12-31', 20000), value('2024-12-31', 17000)] }],
  suggestions: []
})

const clean = s => s.replace(/\s+/g, ' ').trim()
const body = () => clean(document.body.textContent)
const all = selector => [...document.body.querySelectorAll(selector)]
const byText = label => all('button').filter(b => clean(b.textContent) === label).at(-1)
const byLabel = label => document.body.querySelector(`[aria-label="${label}"]`)
const cars = () => all('input').find(i => i.getAttribute('aria-label')?.startsWith('Cars, value on '))
const dialogShown = () => all('.v-overlay--active').length > 0

const report = (overrides = {}) => fixtureE({ year: 2024, netWorth: fixtureN(), ...overrides })

/** A net worth in which Cars has no January 1 value. */
function missingCars() {
  const data = fixtureN({ start: null, change: null })
  data.items[1] = netItem(2, 'Cars', null, 17000)
  return data
}

async function click(el) {
  expect(el, 'element to click').toBeTruthy()
  if (document.activeElement && document.activeElement !== document.body) document.activeElement.blur()
  el.focus()
  el.click()
  await flushPromises()
}

async function type(field, text) {
  expect(field).toBeTruthy()
  field.focus()
  field.value = text
  field.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

async function show(data, plugins = []) {
  budgetApi.getYearReport.mockResolvedValueOnce({ data })
  wrapper = mount(YearReport, {
    props: { year: data.year },
    attachTo: document.body,
    global: { plugins: [vuetify, ...plugins], stubs: { RouterLink: true } }
  })
  await flushPromises()
}

beforeEach(() => {
  budgetApi.getYearReport.mockReset()
  for (const fn of Object.values(netWorthApi)) fn.mockReset()
  netWorthApi.getAll.mockImplementation(async () => ({ data: stored() }))
  netWorthApi.saveValues.mockResolvedValue({ data: {} })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe('dialog from the report', () => {
  it('AC-21: after Save the card updates without a spinner, open parts stay, focus is on "Update values"',
    async () => {
      await show(report())
      await click(byText('All values'))
      let finish
      budgetApi.getYearReport.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
      await click(byText('Update values'))
      await type(cars(), '18000')
      await click(byText('Save'))

      expect(budgetApi.getYearReport).toHaveBeenCalledTimes(2)
      expect(byLabel('Loading report')).toBeNull()
      expect(body()).toContain('$381,000.00')

      finish({ data: report({ netWorth: fixtureN({ end: 382000, change: 27000 }) }) })
      await flushPromises()
      await new Promise(resolve => setTimeout(resolve, 50))
      expect(body()).toContain('$382,000.00')
      expect(byText('All values').getAttribute('aria-expanded')).toBe('true')
      expect(document.activeElement).toBe(byText('Update values'))
    })

  it('closing without a change does not load the report and returns the focus to the button', async () => {
    await show(report({ netWorth: missingCars() }))
    const add = byLabel('Add Jan 1 value for Cars')
    await click(add)
    expect(cars().getAttribute('aria-label')).toBe('Cars, value on Jan 1')
    await click(byLabel('Close'))
    await new Promise(resolve => setTimeout(resolve, 50))
    expect(budgetApi.getYearReport).toHaveBeenCalledTimes(1)
    expect(document.activeElement).toBe(add)
  })

  it('AC-25: a failed reload after a save shows the report load error', async () => {
    await show(report())
    budgetApi.getYearReport.mockRejectedValueOnce(new Error('Network Error'))
    await click(byText('Update values'))
    await type(cars(), '18000')
    await click(byText('Save'))
    expect(body()).toContain('Unable to load the report.')
    expect(body()).not.toContain('Net worth')
  })

  it('a reload that answers after the year changed is ignored', async () => {
    await show(report({ netWorth: missingCars() }))
    let finish
    budgetApi.getYearReport.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    await click(byLabel("Didn't have Cars on Jan 1"))
    budgetApi.getYearReport.mockResolvedValueOnce({ data: report({ year: 2023,
      netWorth: fixtureN({ end: 111, change: 1 }) }) })
    await wrapper.setProps({ year: 2023 })
    await flushPromises()
    finish({ data: report() })
    await flushPromises()
    expect(body()).toContain('$111.00')
    expect(body()).not.toContain('$381,000.00')
  })

  it('AC-13: "Didn\'t have it" reloads the report and shows the figures', async () => {
    await show(report({ netWorth: missingCars() }))
    budgetApi.getYearReport.mockResolvedValueOnce({ data: report() })
    await click(byLabel("Didn't have Cars on Jan 1"))
    expect(netWorthApi.saveValues).toHaveBeenCalledWith({ values: [{ itemId: 2, date: '2024-01-01', amount: 0 }] })
    expect(body()).toContain('$355,000.00')
    expect(body()).not.toContain('no Jan 1 value')
  })

  it('AC-26: Back closes the dialog without changes, and asks when there are changes', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/', component: { render: () => null } }, { path: '/r', component: { render: () => null } }]
    })
    await router.push('/r')
    // In a browser the router's guards run before Vuetify's popstate listener sees the event. jsdom cannot
    // order them so, hence: start the navigation, let the guards run, then fire popstate.
    const back = async () => {
      const navigation = router.push('/')
      for (let i = 0; i < 50; i++) await null
      window.dispatchEvent(new PopStateEvent('popstate', { state: {} }))
      await navigation
      await new Promise(resolve => setTimeout(resolve, 50))
      await flushPromises()
    }

    await show(report(), [router])
    await click(byText('Update values'))
    await type(cars(), '18000')
    await back()
    expect(router.currentRoute.value.path).toBe('/r')
    expect(body()).toContain('Discard changes?')
    await click(byText('Discard'))
    await new Promise(resolve => setTimeout(resolve, 100))

    await click(byText('Update values'))
    expect(cars().value).toBe('17,000.00')
    await back()
    expect(router.currentRoute.value.path).toBe('/r')
    expect(dialogShown()).toBe(false)
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
  })
})
