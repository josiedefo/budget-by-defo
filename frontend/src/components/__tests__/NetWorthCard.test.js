// Spec 2026-12-31-net-worth-and-savings-by-goal, part 1: the "Net worth" card.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import NetWorthCard from '@/components/NetWorthCard.vue'
import { netWorthApi } from '@/services/api'
import { netWorth, savings, netItem, fixtureN } from '../../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  netWorthApi: { saveValues: vi.fn() }
}))

const vuetify = createVuetify({ components, directives })
let wrapper

function show(data, year = 2024) {
  wrapper = mount(NetWorthCard, {
    props: { netWorth: data, year },
    attachTo: document.body,
    global: { plugins: [vuetify] }
  })
  return wrapper
}

beforeEach(() => {
  netWorthApi.saveValues.mockReset()
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

const clean = s => s.replace(/\s+/g, ' ').trim()
const text = () => clean(wrapper.text())
const summary = () => wrapper.findAll('.summary-row')
  .map(row => row.findAll(':scope > span:not(.bar)').map(s => clean(s.text())))
const button = label => wrapper.findAll('button').find(b => clean(b.text()) === label)
const named = name => wrapper.find(`[aria-label="${name}"]`)
const missingLines = () => wrapper.findAll('.missing-line').map(l => clean(l.find('.name').text()))
const table = () => wrapper.findAll('.values-row:not(.values-head)').map(row => [
  row.find('[role="rowheader"]').text(),
  ...row.findAll('[role="cell"]').map(c => {
    const date = c.find('.cell-date')
    const amount = c.find('.money').text()
    return date.exists() ? `${amount} (${date.text()})` : amount
  })
])
const cents = money => Math.round(Number(money.replace(/[$,+]/g, '')) * 100)

describe('figures', () => {
  it('AC-1: fixture N shows the start, the changes by size, the end and the change', () => {
    show(fixtureN())
    expect(wrapper.find('h2').text()).toBe('Net worth')
    expect(summary()).toEqual([
      ['Jan 1', '$355,000.00'],
      ['Retirement', '+$18,000.00'],
      ['Mortgage paid down', '+$9,000.00'],
      ['Cars', '-$3,000.00'],
      ['Savings accounts', '+$2,000.00'],
      ['Dec 31', '$381,000.00'],
      ['Change', '+$26,000.00']])
    expect(wrapper.findAll('.total').every(r => r.classes().includes('font-weight-bold'))).toBe(true)
    expect(button('Update values')).toBeTruthy()
    expect(button('Add values')).toBeUndefined()
  })

  it('bars are scaled to the largest change, up and down, and hidden from screen readers', () => {
    show(fixtureN())
    const bars = wrapper.findAll('.change-row .bar')
    expect(bars.map(b => b.attributes('aria-hidden'))).toEqual(['true', 'true', 'true', 'true'])
    const props = bars.map(b => b.findComponent({ name: 'VProgressLinear' }).props())
    expect(props.map(p => p.color)).toEqual(['success', 'success', 'error', 'success'])
    expect(props[0].modelValue).toBe(100)
    expect(props[1].modelValue).toBeCloseTo(50, 5)
    expect(props[2].modelValue).toBeCloseTo(3000 / 18000 * 100, 5)
    for (const amount of wrapper.findAll('.summary-row .amount')) {
      expect(amount.classes().filter(c => /^text-(success|error)/.test(c))).toEqual([])
    }
  })

  it('AC-2: "All values" holds every row, debts negative, and each column adds up', async () => {
    show(fixtureN())
    const toggle = button('All values')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    const region = wrapper.find(`#${toggle.attributes('aria-controls')}`)
    expect(region.element.style.display).toBe('none')
    await toggle.trigger('click')
    expect(toggle.attributes('aria-expanded')).toBe('true')
    expect(region.element.style.display).toBe('')

    expect(wrapper.findAll('[role="columnheader"]').map(c => c.text())).toEqual(['Name', 'Jan 1', 'Dec 31', 'Change'])
    expect(table()).toEqual([
      ['Savings accounts', '$90,000.00', '$92,000.00', '+$2,000.00'],
      ['Home', '$400,000.00', '$400,000.00', '$0.00'],
      ['Cars', '$20,000.00', '$17,000.00', '-$3,000.00'],
      ['Retirement', '$150,000.00', '$168,000.00', '+$18,000.00'],
      ['Mortgage', '-$280,000.00', '-$271,000.00', '+$9,000.00'],
      ['Student loan', '-$25,000.00', '-$25,000.00 (Jan 1)', 'Not updated'],
      ['Net worth', '$355,000.00', '$381,000.00', '+$26,000.00']])

    const rows = table()
    for (const column of [1, 2, 3]) {
      const sum = rows.slice(0, -1).reduce((t, r) =>
        t + (r[column] === 'Not updated' ? 0 : cents(r[column].split(' (')[0])), 0)
      expect(sum).toBe(cents(rows.at(-1)[column]))
    }
    // each amount carries its column name for screen readers through the table's header cells
    expect(wrapper.findAll('.cell-label').every(l => l.attributes('aria-hidden') === 'true')).toBe(true)
  })

  it('AC-6: a date other than the column date is shown below the amount, with the year when it differs', async () => {
    show(netWorth({
      items: [netItem(1, 'Home', 1, 2, { startValueDate: '2022-07-03', endValueDate: '2024-07-03' })],
      start: 1, end: 2, change: 1
    }))
    await button('All values').trigger('click')
    expect(table()[1]).toEqual(['Home', '$1.00 (Jul 3, 2022)', '$2.00 (Jul 3)', '+$1.00'])
    expect(table()[0]).toEqual(['Savings accounts', '$40,000.00', '$45,300.00', '+$5,300.00'])
  })

  it('AC-4: owed rows say "paid off", "paid down" or "higher"; own rows nothing', () => {
    show(netWorth({
      savings: savings({ start: 90000, end: 92000, change: 2000 }),
      items: [
        netItem(1, 'Boat', 0, 30000),
        netItem(2, 'Old car', 8000, 0),
        netItem(3, 'Car loan', 5000, 0, { owed: true }),
        netItem(4, 'Card', 100, 300, { owed: true })
      ],
      start: 92900, end: 121700, change: 28800
    }))
    expect(summary().slice(1, -2)).toEqual([
      ['Boat', '+$30,000.00'],
      ['Old car', '-$8,000.00'],
      ['Car loan paid off', '+$5,000.00'],
      ['Savings accounts', '+$2,000.00'],
      ['Card higher', '-$200.00']])
  })

  it('changes of the same size are ordered by name', () => {
    show(netWorth({
      savings: null,
      items: [netItem(1, 'Zoo', 0, 10), netItem(2, 'art', 20, 10), netItem(3, 'Boat', 0, 10)],
      start: 20, end: 30, change: 10
    }))
    expect(summary().slice(1, -2).map(r => r[0])).toEqual(['art', 'Boat', 'Zoo'])
  })

  it('AC-17: a change of zero has no sign; changes that cancel out are listed', () => {
    show(netWorth({
      savings: savings({ start: 100, end: 100, change: 0 }),
      items: [netItem(1, 'Up', 0, 5), netItem(2, 'Down', 5, 0)],
      start: 105, end: 105, change: 0
    }))
    expect(summary()).toEqual([['Jan 1', '$105.00'], ['Down', '-$5.00'], ['Up', '+$5.00'], ['Dec 31', '$105.00'],
      ['Change', '$0.00']])
  })

  it('AC-17: without any change the list is empty and takes no space', () => {
    show(netWorth({ savings: null, items: [netItem(1, 'Home', 5, 5)], start: 5, end: 5, change: 0 }))
    expect(wrapper.findAll('.change-row')).toHaveLength(0)
    expect(summary()).toEqual([['Jan 1', '$5.00'], ['Dec 31', '$5.00'], ['Change', '$0.00']])
  })

  it('AC-18: negative net worth has a minus sign and the normal text colour', () => {
    show(netWorth({ savings: null, items: [netItem(1, 'Loan', 1000, 1500, { owed: true })],
      start: -1000, end: -1500, change: -500 }))
    expect(summary()).toEqual([['Jan 1', '-$1,000.00'], ['Loan higher', '-$500.00'], ['Dec 31', '-$1,500.00'],
      ['Change', '-$500.00']])
    expect(wrapper.findAll('.summary-row [class*="text-error"]')).toHaveLength(0)
  })

  it('AC-8: the second date reads "Today" unless it is December 31', () => {
    show(fixtureN({ endDate: '2024-07-09' }))
    expect(summary().map(r => r[0])).toContain('Today')
    expect(summary().map(r => r[0])).not.toContain('Dec 31')
    expect(wrapper.findAll('[role="columnheader"]')[2].text()).toBe('Today')
  })

  it('on January 1 a value stored as December 31 has no date below it in the "Today" column', async () => {
    show(netWorth({
      endDate: '2025-01-01', startDate: '2024-12-31', savings: null,
      items: [netItem(1, 'Home', 5, 5, { startValueDate: '2024-12-31', endValueDate: '2024-12-31' })],
      start: 5, end: 5, change: 0
    }), 2025)
    await button('All values').trigger('click')
    expect(table()[0]).toEqual(['Home', '$5.00', '$5.00', 'Not updated'])
  })
})

describe('not updated', () => {
  it('AC-16: fixture N counts one item; entering the same amount removes the line and shows $0.00', async () => {
    show(fixtureN())
    expect(text()).toContain('1 not updated this year')
    const data = fixtureN()
    data.items[4] = netItem(5, 'Student loan', 25000, 25000, { owed: true })
    await wrapper.setProps({ netWorth: data })
    expect(text()).not.toContain('not updated this year')
    expect(table()[5]).toEqual(['Student loan', '-$25,000.00', '-$25,000.00', '$0.00'])
  })

  it('several are counted with the same wording, and items at zero are not counted', () => {
    const same = { endValueDate: '2023-12-31' }
    show(netWorth({ items: [netItem(1, 'A', 1, 1, same), netItem(2, 'B', 2, 2, same), netItem(3, 'C', 0, 0, same)],
      start: 3, end: 3, change: 0 }))
    expect(text()).toContain('2 not updated this year')
  })
})

describe('states', () => {
  it('AC-11: nothing entered shows the savings accounts and "Add values", without net worth', () => {
    show(netWorth())
    expect(wrapper.find('h3').text()).toBe('Savings accounts')
    expect(summary()).toEqual([['Jan 1', '$40,000.00'], ['Dec 31', '$45,300.00'], ['Change', '+$5,300.00']])
    expect(button('Add values')).toBeTruthy()
    expect(button('Update values')).toBeUndefined()
    expect(button('All values')).toBeUndefined()
    expect(wrapper.findAll('.missing-line')).toHaveLength(0)
  })

  it('AC-11: without counted accounts only the title and the button', () => {
    show(netWorth({ savings: null }))
    expect(text()).toBe('Net worthAdd values')
    expect(wrapper.find('.v-card-text').exists()).toBe(false)
  })

  const missingCars = () => {
    const data = fixtureN({ start: null, change: null })
    data.items[1] = netItem(2, 'Cars', null, 17000)
    return data
  }

  it('AC-12: one missing start shows the end, the line and "All values" with "-"', async () => {
    show(missingCars())
    expect(summary()).toEqual([['Dec 31', '$381,000.00']])
    expect(missingLines()).toEqual(['Cars: no Jan 1 value'])
    expect(named('Add Jan 1 value for Cars').text()).toBe('Add')
    expect(named("Didn't have Cars on Jan 1").text()).toBe("Didn't have it")
    expect(text()).not.toContain('not updated')
    expect(button('Update values')).toBeTruthy()
    const all = text()
    expect(all.indexOf('Dec 31')).toBeLessThan(all.indexOf('Cars: no Jan 1 value'))
    expect(all.indexOf('Cars: no Jan 1 value')).toBeLessThan(all.indexOf('All values'))
    await button('All values').trigger('click')
    expect(table()[2]).toEqual(['Cars', '-', '$17,000.00', '-'])
    expect(table().at(-1)).toEqual(['Net worth', '-', '$381,000.00', '-'])
  })

  it('AC-14: several missing starts share one line, which opens Jan 1 on the first of them', async () => {
    const data = missingCars()
    data.items[2] = netItem(3, 'Retirement', null, 168000)
    show(data)
    expect(missingLines()).toEqual(['2 without a Jan 1 value'])
    expect(button("Didn't have it")).toBeUndefined()
    await named('Add missing Jan 1 values').trigger('click')
    expect(wrapper.emitted('edit')).toEqual([[{ date: '2023-12-31', itemId: 2 }]])
  })

  it('AC-15: an item without any value is asked for on the second date', async () => {
    const data = fixtureN()
    data.items.push(netItem(9, 'College', null, null))
    show(data)
    expect(missingLines()).toEqual(['College: no value'])
    expect(summary().at(-1)).toEqual(['Change', '+$26,000.00'])
    await named('Add value for College').trigger('click')
    expect(wrapper.emitted('edit')).toEqual([[{ date: '2024-12-31', itemId: 9 }]])
  })

  it('AC-15: several items without a value share one line; nothing entered keeps the savings rows', async () => {
    show(netWorth({ items: [netItem(1, 'A', null, null), netItem(2, 'B', null, null)] }))
    expect(missingLines()).toEqual(['2 without a value'])
    expect(named('Add missing values').exists()).toBe(true)
    expect(summary()).toHaveLength(3)
    expect(button('Add values')).toBeTruthy()
  })

  it('"Add" for one missing start and "Update values" open the right date', async () => {
    show(missingCars())
    await named('Add Jan 1 value for Cars').trigger('click')
    await button('Update values').trigger('click')
    expect(wrapper.emitted('edit')).toEqual([
      [{ date: '2023-12-31', itemId: 2 }], [{ date: '2024-12-31', itemId: null }]])
  })

  it('AC-13: "Didn\'t have it" saves 0 for January 1, reports the change and keeps the focus', async () => {
    netWorthApi.saveValues.mockResolvedValue({ data: {} })
    show(missingCars())
    await named("Didn't have Cars on Jan 1").trigger('click')
    await flushPromises()
    expect(netWorthApi.saveValues).toHaveBeenCalledTimes(1)
    expect(netWorthApi.saveValues).toHaveBeenCalledWith(
      { values: [{ itemId: 2, date: '2024-01-01', amount: 0 }] })
    expect(wrapper.emitted('changed')).toHaveLength(1)
    expect(document.activeElement).toBe(button('Update values').element)
    expect(text()).not.toContain('Not saved')
  })

  it('AC-13: a failed "Didn\'t have it" says so, keeps the line and works on the next try', async () => {
    netWorthApi.saveValues.mockRejectedValueOnce(new Error('Network Error'))
    netWorthApi.saveValues.mockResolvedValueOnce({ data: {} })
    show(missingCars())
    await named("Didn't have Cars on Jan 1").trigger('click')
    await flushPromises()
    expect(clean(wrapper.find('[role="alert"]').text())).toBe('Not saved. Try again.')
    expect(missingLines()).toEqual(['Cars: no Jan 1 value'])
    expect(wrapper.emitted('changed')).toBeUndefined()

    await named("Didn't have Cars on Jan 1").trigger('click')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })

  it('a second press while saving sends nothing more', async () => {
    netWorthApi.saveValues.mockReturnValue(new Promise(() => {}))
    show(missingCars())
    const didNot = named("Didn't have Cars on Jan 1")
    await didNot.trigger('click')
    await didNot.trigger('click')
    expect(netWorthApi.saveValues).toHaveBeenCalledTimes(1)
  })

  it('AC-41: every action is a real button', () => {
    show(missingCars())
    for (const b of wrapper.findAll('button')) expect(b.element.tagName).toBe('BUTTON')
    expect(wrapper.findAll('button').map(b => clean(b.text())))
      .toEqual(['Update values', 'Add', "Didn't have it", 'All values'])
  })
})
