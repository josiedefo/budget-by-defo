// Four small fixes to part 1 of spec 2026-12-31-net-worth-and-savings-by-goal. All figures are made up.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import YearReport from '@/components/YearReport.vue'
import NetWorthCard from '@/components/NetWorthCard.vue'
import NetWorthValuesDialog from '@/components/NetWorthValuesDialog.vue'
import dialogSource from '@/components/NetWorthValuesDialog.vue?raw'
import { budgetApi, netWorthApi } from '@/services/api'
import { fixtureE, fixtureN, netItem, netWorth } from '../../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  budgetApi: { getYearReport: vi.fn() },
  netWorthApi: {
    getAll: vi.fn(), addItem: vi.fn(), updateItem: vi.fn(), deleteItem: vi.fn(), saveValues: vi.fn()
  }
}))

const vuetify = createVuetify({ components, directives })
let wrapper

const clean = s => s.replace(/\s+/g, ' ').trim()
const all = selector => [...document.body.querySelectorAll(selector)]
const byText = label => all('button').filter(b => clean(b.textContent) === label).at(-1)
const byLabel = label => document.body.querySelector(`[aria-label="${label}"]`)
const settle = async () => {
  await flushPromises()
  await new Promise(resolve => setTimeout(resolve, 80))
  await flushPromises()
}

async function click(el) {
  expect(el, 'element to click').toBeTruthy()
  if (document.activeElement && document.activeElement !== document.body) document.activeElement.blur()
  el.focus()
  el.click()
  await flushPromises()
}

const cars = { id: 2, name: 'Cars', owed: false, values: [{ date: '2024-12-31', amount: 17000 }] }
const list = (items = [cars], suggestions = []) => ({ data: { today: '2026-03-15', items, suggestions } })

/** A net worth in which Cars has no January 1 value. */
function missingCars(overrides = {}) {
  const data = fixtureN({ start: null, change: null, ...overrides })
  data.items[1] = netItem(2, 'Cars', null, 17000)
  return data
}

beforeEach(() => {
  budgetApi.getYearReport.mockReset()
  for (const fn of Object.values(netWorthApi)) fn.mockReset()
  netWorthApi.getAll.mockResolvedValue(list())
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe('dialog', () => {
  async function openDialog() {
    wrapper = mount(NetWorthValuesDialog, {
      props: { modelValue: true, year: 2024, date: '2024-12-31', savings: null },
      attachTo: document.body,
      global: { plugins: [vuetify] }
    })
    await flushPromises()
  }

  it('the hint under an empty field is not faded', async () => {
    netWorthApi.getAll.mockResolvedValue(list([{ ...cars, values: [{ date: '2023-12-31', amount: 20000 }] }]))
    await openDialog()
    const messages = document.body.querySelector('.item-field .v-messages')
    expect(clean(messages.textContent)).toBe('$20,000.00, Jan 1')
    // jsdom applies no scoped styles: only that the rule exists for this element can be checked
    expect(dialogSource).toMatch(/\.item-field :deep\(\.v-messages\) \{\s*opacity: 1;\s*\}/)
  })

  it('the X is disabled while an item is being deleted, and works again afterwards', async () => {
    let finish
    netWorthApi.deleteItem.mockReturnValue(new Promise(resolve => { finish = resolve }))
    await openDialog()
    expect(byLabel('Close').disabled).toBe(false)

    await click(byLabel('Options for Cars'))
    await click(all('.v-list-item').filter(e => clean(e.textContent) === 'Delete').at(-1))
    await click(byText('Delete'))

    expect(byLabel('Close').disabled).toBe(true)
    netWorthApi.getAll.mockResolvedValue(list([]))
    finish({})
    await settle()
    expect(byLabel('Close').disabled).toBe(false)
  })

  it('the X is disabled while a suggested item is being added', async () => {
    let finish
    netWorthApi.getAll.mockResolvedValue(list([cars], ['401k']))
    netWorthApi.addItem.mockReturnValue(new Promise(resolve => { finish = resolve }))
    await openDialog()

    await click(byLabel('Add 401k'))

    expect(byLabel('Close').disabled).toBe(true)
    finish({ data: { id: 9, name: '401k' } })
    await settle()
    expect(byLabel('Close').disabled).toBe(false)
  })

  it('the X works again after a delete that failed', async () => {
    netWorthApi.deleteItem.mockRejectedValue(new Error('Network Error'))
    await openDialog()
    await click(byLabel('Options for Cars'))
    await click(all('.v-list-item').filter(e => clean(e.textContent) === 'Delete').at(-1))
    await click(byText('Delete'))
    await settle()
    expect(byLabel('Close').disabled).toBe(false)
  })
})

describe('focus after the item behind the opening button was deleted', () => {
  const report = nw => fixtureE({ netWorth: nw })
  const withoutCars = empty => {
    if (empty) return netWorth()
    const data = fixtureN()
    data.items = data.items.filter(i => i.name !== 'Cars')
    return data
  }

  it.each([
    ['Update values', false, false],
    ['Update values', false, true],
    ['Add values', true, false],
    ['Add values', true, true]
  ])('ends on "%s" (reload slow: %s)', async (label, empty, slow) => {
    budgetApi.getYearReport.mockResolvedValueOnce({ data: report(missingCars()) })
    wrapper = mount(YearReport, {
      props: { year: 2024 },
      attachTo: document.body,
      global: { plugins: [vuetify], stubs: { RouterLink: true } }
    })
    await flushPromises()
    netWorthApi.deleteItem.mockResolvedValue({})
    await click(byLabel('Add Jan 1 value for Cars'))
    await click(byLabel('Options for Cars'))
    await click(all('.v-list-item').filter(e => clean(e.textContent) === 'Delete').at(-1))
    netWorthApi.getAll.mockResolvedValue(list([]))
    await click(byText('Delete'))
    await settle()

    let finish
    budgetApi.getYearReport.mockReturnValueOnce(slow
      ? new Promise(resolve => { finish = resolve })
      : Promise.resolve({ data: report(withoutCars(empty)) }))
    await click(byLabel('Close'))
    if (slow) {
      await settle()
      finish({ data: report(withoutCars(empty)) })
    }
    await settle()

    expect(byLabel('Add Jan 1 value for Cars')).toBeNull()
    expect(document.activeElement).toBe(byText(label))
  })
})

describe('card', () => {
  it('"Not saved. Try again." goes when new report data arrives', async () => {
    netWorthApi.saveValues.mockRejectedValueOnce(new Error('Network Error'))
    wrapper = mount(NetWorthCard, {
      props: { netWorth: missingCars(), year: 2024 },
      attachTo: document.body,
      global: { plugins: [vuetify] }
    })
    await click(byLabel("Didn't have Cars on Jan 1"))
    expect(wrapper.text()).toContain('Not saved. Try again.')

    await wrapper.setProps({ netWorth: missingCars() })

    expect(wrapper.text()).not.toContain('Not saved')
    expect(wrapper.text()).toContain('Cars: no Jan 1 value')
  })
})
