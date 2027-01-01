// Spec 2026-12-31-net-worth-and-savings-by-goal, part 1: the dialog for entering values.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import NetWorthValuesDialog from '@/components/NetWorthValuesDialog.vue'
import dialogSource from '@/components/NetWorthValuesDialog.vue?raw'
import { netWorthApi } from '@/services/api'

vi.mock('@/services/api', () => ({
  netWorthApi: {
    getAll: vi.fn(), addItem: vi.fn(), updateItem: vi.fn(), deleteItem: vi.fn(), saveValues: vi.fn()
  }
}))

const vuetify = createVuetify({ components, directives })
let wrapper
let server

const item = (id, name, values = [], owed = false) => ({ id, name, owed, values })
const value = (date, amount) => ({ date, amount })

/** Report year 2024 seen from 2026: the second date is December 31, 2024. */
const household = () => ({
  today: '2026-03-15',
  items: [
    item(1, 'Home', [value('2023-12-31', 400000), value('2024-12-31', 400000)]),
    item(2, 'Cars', [value('2023-12-31', 20000)]),
    item(3, 'Retirement'),
    item(4, 'Mortgage', [value('2023-12-31', 280000)], true)
  ],
  suggestions: []
})

const clean = s => s.replace(/\s+/g, ' ').trim()
const body = () => clean(document.body.textContent)
const all = selector => [...document.body.querySelectorAll(selector)]
const buttons = () => all('button')
const byText = label => buttons().filter(b => clean(b.textContent) === label).at(-1)
const byLabel = label => document.body.querySelector(`[aria-label="${label}"]`)
const input = name => all('input').find(i => i.getAttribute('aria-label')?.startsWith(`${name}, value on `))
const saveButton = () => all('button').find(b => clean(b.textContent) === 'Save')
const closeButton = () => byLabel('Close')
const sent = () => netWorthApi.saveValues.mock.calls.at(-1)[0].values
const events = name => wrapper.emitted(name) ?? []

async function click(el) {
  expect(el, 'element to click').toBeTruthy()
  // as in a browser, a pointer press takes the focus from the field being edited
  if (document.activeElement?.tagName === 'INPUT') document.activeElement.blur()
  el.click()
  await flushPromises()
}

async function type(name, text) {
  const field = typeof name === 'string' ? input(name) : name
  expect(field, `field ${name}`).toBeTruthy()
  field.focus()
  field.value = text
  field.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

async function blur(name) {
  input(name).blur()
  await flushPromises()
}

async function tab(label) {
  const button = all('.v-btn-toggle button').find(b => clean(b.textContent) === label)
  await click(button)
}

async function otherDate(date) {
  await tab('Other date')
  const field = document.body.querySelector('input[type="date"]')
  field.value = date
  field.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

async function menu(name, action) {
  await click(byLabel(`Options for ${name}`))
  const entry = all('.v-list-item').filter(e => clean(e.textContent) === action).at(-1)
  await click(entry)
}

const menuTitles = async name => {
  await click(byLabel(`Options for ${name}`))
  const titles = all('.v-overlay--active .v-list-item').map(e => clean(e.textContent))
  await escape()
  return titles
}

/** The message under an empty field, or the field error. */
const below = name => clean(input(name).closest('.v-input').querySelector('.v-input__details')?.textContent ?? '')

async function open(props = {}, options = {}) {
  wrapper = mount(NetWorthValuesDialog, {
    props: {
      modelValue: true,
      year: 2024,
      date: '2024-12-31',
      savings: { start: 90000, end: 92000, change: 2000 },
      'onUpdate:modelValue': open => wrapper.setProps({ modelValue: open }),
      ...props
    },
    attachTo: document.body,
    global: { plugins: [vuetify], ...options }
  })
  await flushPromises()
}

const isOpen = () => wrapper.props('modelValue')

beforeEach(() => {
  server = household()
  for (const fn of Object.values(netWorthApi)) fn.mockReset()
  netWorthApi.getAll.mockImplementation(async () => ({ data: structuredClone(server) }))
  netWorthApi.saveValues.mockResolvedValue({ data: {} })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe('opening', () => {
  it('AC-20: opens on the second date with stored amounts filled in and the last value below empty fields', async () => {
    await open()
    expect(netWorthApi.getAll).toHaveBeenCalledTimes(1)
    expect(clean(document.body.querySelector('h2').textContent)).toBe('Values 2024')
    expect(input('Home').getAttribute('aria-label')).toBe('Home, value on Dec 31')
    expect(input('Home').value).toBe('400,000.00')
    expect(input('Cars').value).toBe('')
    expect(below('Cars')).toBe('$20,000.00, Jan 1')
    expect(input('Retirement').value).toBe('')
    expect(below('Retirement')).toBe('')
    expect(below('Home')).toBe('')
    expect(saveButton().disabled).toBe(true)
    expect(all('h3').map(h => clean(h.textContent))).toEqual(['Own', 'Owe'])
    expect(clean(document.body.querySelector('.savings-row').textContent)).toBe('Savings accounts$92,000.00')
    for (const i of all('.item input')) {
      expect(i.type).toBe('text')
      expect(i.getAttribute('inputmode')).toBe('decimal')
    }
  })

  it('AC-20: in the current year the second date is the server\'s "today"', async () => {
    await open({ year: 2026, date: '2026-03-15' })
    expect(all('.v-btn-toggle button').map(b => clean(b.textContent))).toEqual(['Jan 1', 'Today', 'Other date'])
    expect(input('Home').getAttribute('aria-label')).toBe('Home, value on Today')
    expect(below('Home')).toBe('$400,000.00, Dec 31, 2024')
    await type('Home', '1')
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 1, date: '2026-03-15', amount: 1 }])
  })

  it('on January 1 there is no "Today" button, and a save is sent as January 1', async () => {
    server.today = '2027-01-01'
    await open({ year: 2027, date: '2027-01-01' })
    expect(all('.v-btn-toggle button').map(b => clean(b.textContent))).toEqual(['Jan 1', 'Other date'])
    await type('Cars', '5')
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 2, date: '2027-01-01', amount: 5 }])
  })

  it('AC-14: opening on Jan 1 with an item focuses its field', async () => {
    await open({ date: '2023-12-31', itemId: 3 })
    expect(input('Retirement').getAttribute('aria-label')).toBe('Retirement, value on Jan 1')
    expect(document.activeElement).toBe(input('Retirement'))
    expect(clean(document.body.querySelector('.savings-row').textContent)).toBe('Savings accounts$90,000.00')
  })

  it('AC-29: with no items shows the savings row, the External buttons and "Add item", and no checking', async () => {
    server = { today: '2026-03-15', items: [], suggestions: ['401k', '529'] }
    await open()
    expect(all('h3').map(h => clean(h.textContent))).toEqual(['Own'])
    expect(all('.item')).toHaveLength(0)
    expect(byLabel('Add 401k')).toBeTruthy()
    expect(byLabel('Add 529')).toBeTruthy()
    expect(byText('Add item')).toBeTruthy()
    expect(body().toLowerCase()).not.toContain('checking')
  })

  it('AC-29: without counted accounts and items there is no "Own" title', async () => {
    server = { today: '2026-03-15', items: [], suggestions: [] }
    await open({ savings: null })
    expect(all('h3')).toHaveLength(0)
    expect(byText('Add item')).toBeTruthy()
  })

  it('shows a named loading indicator with Save disabled', async () => {
    netWorthApi.getAll.mockReturnValue(new Promise(() => {}))
    await open()
    expect(byLabel('Loading values')).toBeTruthy()
    expect(saveButton().disabled).toBe(true)
    await click(closeButton())
    expect(isOpen()).toBe(false)
  })

  it('a failed load shows the message and "Try again" loads', async () => {
    netWorthApi.getAll.mockRejectedValueOnce(new Error('Network Error'))
    await open()
    expect(body()).toContain('Unable to load the values.')
    expect(saveButton().disabled).toBe(true)
    await click(byText('Try again'))
    expect(input('Home').value).toBe('400,000.00')
    expect(body()).not.toContain('Unable to load')
  })

  it('loads again each time it opens and forgets what was discarded', async () => {
    await open()
    await type('Cars', '1')
    await click(closeButton())
    await click(byText('Discard'))
    expect(isOpen()).toBe(false)
    server.items[0].name = 'House'
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    expect(netWorthApi.getAll).toHaveBeenCalledTimes(2)
    expect(input('House')).toBeTruthy()
    expect(input('Cars').value).toBe('')
  })
})

describe('typing and saving', () => {
  it('AC-21: only the typed amounts are sent; the dialog closes and reports the change', async () => {
    await open()
    await type('Cars', '17,000')
    await type('Mortgage', '271000')
    expect(saveButton().disabled).toBe(false)
    await click(saveButton())
    expect(netWorthApi.saveValues).toHaveBeenCalledTimes(1)
    expect(sent()).toEqual([
      { itemId: 2, date: '2024-12-31', amount: 17000 },
      { itemId: 4, date: '2024-12-31', amount: 271000 }])
    expect(isOpen()).toBe(false)
    expect(events('changed')).toHaveLength(1)
    expect(events('closed')).toEqual([[true]])
  })

  it('a field typed back to its stored amount does not count', async () => {
    await open()
    await type('Home', '1')
    expect(saveButton().disabled).toBe(false)
    await type('Home', '400000')
    expect(saveButton().disabled).toBe(true)
    await blur('Home')
    expect(input('Home').value).toBe('400,000.00')
  })

  it('AC-22: amounts of several dates are kept, the changed date is marked, and one Save sends all', async () => {
    await open({ year: 2024 })
    await tab('Jan 1')
    await type('Cars', '21000')
    await tab('Dec 31')
    expect(input('Cars').value).toBe('')
    expect(byLabel('Jan 1, changed')).toBeTruthy()
    expect(byLabel('Dec 31, changed')).toBeFalsy()
    await type('Cars', '17000')
    await otherDate('2024-07-03')
    await type('Home', '410000')
    expect(byLabel('Other date, changed')).toBeTruthy()
    expect(document.body.querySelector('[aria-label="Date of the values"]')).toBeTruthy()
    await tab('Jan 1')
    expect(input('Cars').value).toBe('21,000')
    await tab('Dec 31')
    expect(input('Cars').value).toBe('17,000')

    await click(saveButton())
    expect(netWorthApi.saveValues).toHaveBeenCalledTimes(1)
    expect(sent()).toEqual(expect.arrayContaining([
      { itemId: 2, date: '2024-01-01', amount: 21000 },
      { itemId: 2, date: '2024-12-31', amount: 17000 },
      { itemId: 1, date: '2024-07-03', amount: 410000 }]))
    expect(sent()).toHaveLength(3)
  })

  it('"Other date" shows the date field with its limits, no list until a date, and no savings row', async () => {
    await open()
    await tab('Other date')
    const field = document.body.querySelector('input[type="date"]')
    expect(field.getAttribute('min')).toBe('1900-01-01')
    expect(field.getAttribute('max')).toBe('2026-03-15')
    expect(clean(field.closest('.v-input').textContent)).toContain('Date')
    expect(all('.item')).toHaveLength(0)
    await otherDate('2026-03-16')
    expect(all('.item')).toHaveLength(0)
    await otherDate('1899-12-31')
    expect(all('.item')).toHaveLength(0)
    await otherDate('2024-07-03')
    expect(all('.item')).toHaveLength(4)
    expect(document.body.querySelector('.savings-row')).toBeNull()
    expect(below('Cars')).toBe('$20,000.00, Jan 1')
  })

  it('January 1 and December 31 chosen as "Other date" are the same value as "Jan 1": one entry is sent', async () => {
    await open()
    await tab('Jan 1')
    await type('Cars', '1')
    await otherDate('2024-01-01')
    expect(input('Cars').value).toBe('1')
    await type('Cars', '2')
    await otherDate('2023-12-31')
    expect(input('Cars').value).toBe('2')
    await type('Cars', '3')
    await tab('Jan 1')
    expect(input('Cars').value).toBe('3')
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 2, date: '2024-01-01', amount: 3 }])
  })

  it('AC-23: emptying a saved field sends null, without a last-value line', async () => {
    await open()
    await type('Home', '')
    await blur('Home')
    expect(below('Home')).toBe('')
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 1, date: '2024-12-31', amount: null }])
  })

  it.each([
    ['$400,000', 400000, '$400,000'], ['400000', 1 * 400000, null], ['400,000.5', 400000.5, '400,000.5'],
    ['0', 0, '0'], ['  $ 12.50 ', 12.5, '12.50'], ['1234567.89', 1234567.89, '1,234,567.89'], ['7.', 7, '7.']
  ])('AC-24: accepts "%s"', async (typed, amount) => {
    await open()
    await type('Cars', typed)
    await blur('Cars')
    expect(below('Cars')).not.toContain('Enter an amount')
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 2, date: '2024-12-31', amount }])
  })

  it('on leaving a field thousands separators are shown', async () => {
    await open()
    await type('Cars', '1234567.5')
    await blur('Cars')
    expect(input('Cars').value).toBe('1,234,567.5')
  })

  it.each(['400000,50', '40,00', '-5', '1.234', 'abc', '1,00,000', '$', '5 000', '1e5'])(
    'AC-24: refuses "%s" with the field message before anything is sent', async typed => {
      await open()
      await type('Cars', typed)
      await click(saveButton())
      expect(netWorthApi.saveValues).not.toHaveBeenCalled()
      expect(below('Cars')).toBe('Enter an amount like 1,250.00')
      expect(input('Cars').value).toBe(typed)
      expect(document.activeElement).toBe(input('Cars'))
      expect(input('Cars').closest('.v-input').classList).toContain('v-input--error')
      const describedBy = input('Cars').getAttribute('aria-describedby')
      expect(describedBy).toBeTruthy()
      expect(clean(document.getElementById(describedBy).textContent)).toBe('Enter an amount like 1,250.00')
      expect(isOpen()).toBe(true)
    })

  it('AC-24: the message also shows on leaving the field and goes when the text is changed', async () => {
    await open()
    await type('Cars', 'abc')
    // a filled field has no last-value line, and no error until it is left
    expect(below('Cars')).toBe('')
    await blur('Cars')
    expect(below('Cars')).toBe('Enter an amount like 1,250.00')
    await type('Cars', '12')
    expect(below('Cars')).not.toContain('Enter an amount')
  })

  it.each([
    ['Jan 1', () => tab('Jan 1'), 'Home, value on Jan 1'],
    ['another date', () => otherDate('2024-07-03'), 'Home, value on Jul 3']
  ])('AC-24: an error on %s switches the dialog there and focuses the field', async (_, goTo, label) => {
    await open()
    await goTo()
    await type('Home', '-1')
    await tab('Dec 31')
    await type('Cars', '2')
    await click(saveButton())
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
    expect(input('Home').getAttribute('aria-label')).toBe(label)
    expect(document.activeElement).toBe(input('Home'))
    expect(below('Home')).toBe('Enter an amount like 1,250.00')
  })

  it('AC-41: the line below an empty field is its description', async () => {
    await open()
    const describedBy = input('Cars').getAttribute('aria-describedby')
    expect(describedBy).toBeTruthy()
    expect(clean(document.getElementById(describedBy).textContent)).toBe('$20,000.00, Jan 1')
  })

  it('Enter moves to the next field and from the last one to Save', async () => {
    await open()
    const enter = async name => {
      input(name).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
      await flushPromises()
    }
    await type('Home', '1')
    await enter('Home')
    expect(document.activeElement).toBe(input('Cars'))
    await enter('Cars')
    expect(document.activeElement).toBe(input('Retirement'))
    await enter('Retirement')
    expect(document.activeElement).toBe(input('Mortgage'))
    await enter('Mortgage')
    expect(document.activeElement).toBe(saveButton())
  })

  it.each([
    ['offline', new Error('Network Error'), 'Not saved. Try again.'],
    ['an expired sign-in', { response: { status: 401, data: { message: 'Please sign in.' } } },
      'Not saved. Try again.'],
    ['a server error', { response: { status: 500, data: { message: 'boom' } } }, 'Not saved. Try again.'],
    ['a refusal', { response: { status: 400, data: { message: '"Cars": enter 0 or more, with at most 2 decimals.' } } },
      '"Cars": enter 0 or more, with at most 2 decimals.']
  ])('AC-25: after %s the dialog stays with everything typed and Save works again', async (_, error, message) => {
    netWorthApi.saveValues.mockRejectedValueOnce(error)
    await open()
    await tab('Jan 1')
    await type('Cars', '1')
    await tab('Dec 31')
    await type('Cars', '2')
    await click(saveButton())

    expect(isOpen()).toBe(true)
    expect(events('closed')).toHaveLength(0)
    const alert = all('[role="alert"]').find(a => a.classList.contains('v-alert'))
    expect(clean(alert.textContent)).toBe(message)
    expect(input('Cars').value).toBe('2')
    await tab('Jan 1')
    expect(input('Cars').value).toBe('1')
    expect(saveButton().disabled).toBe(false)

    await click(saveButton())
    expect(sent()).toHaveLength(2)
    expect(isOpen()).toBe(false)
  })

  it('AC-26: while saving it cannot be closed or edited, and a second Save sends nothing', async () => {
    let finish
    netWorthApi.saveValues.mockReturnValue(new Promise(resolve => { finish = resolve }))
    await open({}, { stubs: { transition: false } })
    await type('Cars', '1')
    await click(saveButton())
    expect(saveButton().classList).toContain('v-btn--loading')
    expect(closeButton().disabled).toBe(true)
    expect(input('Cars').disabled).toBe(true)
    expect(byText('Add item').disabled).toBe(true)
    expect(byLabel('Options for Cars').disabled).toBe(true)
    expect(all('.v-btn-toggle button').every(b => b.disabled)).toBe(true)
    closeButton().click()
    saveButton().click()
    await escape()
    await clickOutside()
    expect(isOpen()).toBe(true)
    expect(body()).not.toContain('Discard changes?')
    expect(netWorthApi.saveValues).toHaveBeenCalledTimes(1)
    finish({ data: {} })
    await flushPromises()
    expect(isOpen()).toBe(false)
  })
})

/** Escape on the topmost dialog. */
async function escape() {
  const content = all('.v-overlay--active .v-overlay__content').at(-1)
  content.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
  await flushPromises()
}

/** A click on the shade around the topmost dialog. */
async function clickOutside() {
  const scrim = all('.v-overlay--active .v-overlay__scrim').at(-1)
  for (const type of ['mousedown', 'mouseup', 'click']) {
    scrim.dispatchEvent(new MouseEvent(type, { bubbles: true }))
  }
  await new Promise(resolve => setTimeout(resolve, 20))
  await flushPromises()
}

describe('closing', () => {
  // Vuetify only handles a click outside with the real transitions
  const real = () => open({}, { stubs: { transition: false } })
  const ways = [['the X', () => click(closeButton())], ['Escape', escape], ['a click outside', clickOutside]]

  it.each(ways)('AC-26: without changes %s closes at once', async (_, leave) => {
    await real()
    await leave()
    expect(isOpen()).toBe(false)
    expect(body()).not.toContain('Discard changes?')
    expect(events('closed')).toEqual([[false]])
    expect(events('changed')).toHaveLength(0)
  })

  it.each(ways)('AC-26: with changes %s asks; "Keep editing" keeps them, "Discard" drops them', async (_, leave) => {
    await real()
    await type('Cars', '123')
    await leave()
    expect(isOpen()).toBe(true)
    expect(body()).toContain('Discard changes?')
    await click(byText('Keep editing'))
    expect(isOpen()).toBe(true)
    expect(input('Cars').value).toBe('123')

    await leave()
    await click(byText('Discard'))
    expect(isOpen()).toBe(false)
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
    expect(events('closed')).toEqual([[false]])
  })

  it('invalid text also counts as a change', async () => {
    await open()
    await type('Cars', 'abc')
    await click(closeButton())
    expect(body()).toContain('Discard changes?')
  })
})

describe('item menu and items', () => {
  it('AC-27: the last-value action reads by history and side, fills 0 and stores nothing', async () => {
    await open()
    expect(await menuTitles('Cars')).toEqual(['Edit', 'Sold', 'Delete'])
    expect(await menuTitles('Mortgage')).toEqual(['Edit', 'Paid off', 'Delete'])
    expect(await menuTitles('Retirement')).toEqual(['Edit', "Didn't have it", 'Delete'])

    await menu('Cars', 'Sold')
    await menu('Mortgage', 'Paid off')
    expect(input('Cars').value).toBe('0')
    expect(input('Mortgage').value).toBe('0')
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
    await click(saveButton())
    expect(sent()).toEqual([
      { itemId: 2, date: '2024-12-31', amount: 0 }, { itemId: 4, date: '2024-12-31', amount: 0 }])
  })

  it('AC-27: without an earlier value the action reads "Didn\'t have it", and fills 0', async () => {
    await open({ date: '2023-12-31' })
    expect(await menuTitles('Cars')).toEqual(['Edit', "Didn't have it", 'Delete'])
  })

  it('AC-27: "Didn\'t have it" on an item without any value fills 0 and stores nothing before Save', async () => {
    await open()
    await menu('Retirement', "Didn't have it")
    expect(input('Retirement').value).toBe('0')
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
  })

  it('AC-41: fields, menus, date buttons and Close have their names', async () => {
    await open()
    for (const name of ['Close', 'Options for Home', 'Options for Mortgage', 'Date of the values']) {
      expect(byLabel(name), name).toBeTruthy()
    }
    for (const el of all('.v-overlay--active button')) expect(el.tabIndex).toBeGreaterThanOrEqual(-1)
    expect(all('.item input').map(i => i.getAttribute('aria-label')))
      .toEqual(['Home', 'Cars', 'Retirement', 'Mortgage'].map(n => `${n}, value on Dec 31`))
  })

  it('AC-28: one tap adds an External account as owned and focuses its field', async () => {
    server.suggestions = ['401k']
    netWorthApi.addItem.mockImplementation(async data => {
      server.items.push(item(9, data.name, [], data.owed))
      server.suggestions = []
      return { data: item(9, data.name) }
    })
    await open()
    await type('Cars', '5')
    await click(byLabel('Add 401k'))
    expect(netWorthApi.addItem).toHaveBeenCalledWith({ name: '401k', owed: false })
    expect(document.activeElement).toBe(input('401k'))
    expect(byLabel('Add 401k')).toBeFalsy()
    expect(input('Cars').value).toBe('5')
    expect(events('changed')).toHaveLength(0)
  })

  it('closing after an item was added reports the change', async () => {
    server.suggestions = ['401k']
    netWorthApi.addItem.mockImplementation(async data => {
      server.items.push(item(9, data.name))
      return { data: item(9, data.name) }
    })
    await open()
    await click(byLabel('Add 401k'))
    await click(closeButton())
    expect(isOpen()).toBe(false)
    expect(events('changed')).toHaveLength(1)
    expect(events('closed')).toEqual([[false]])
  })

  it('AC-30: "Add item" asks for name and side, and the typed amounts stay', async () => {
    netWorthApi.addItem.mockImplementation(async data => {
      server.items.push(item(9, data.name, [], data.owed))
      return { data: item(9, data.name, [], data.owed) }
    })
    await open()
    await type('Cars', '5')
    await click(byText('Add item'))
    expect(all('h2').map(h => clean(h.textContent))).toContain('Add item')
    const side = () => all('.v-overlay--active button')
      .filter(b => ['Own', 'Owe'].includes(clean(b.textContent)))
    expect(side().map(b => b.classList.contains('v-btn--active'))).toEqual([true, false])
    const name = all('.v-overlay--active input').find(i =>
      clean(i.closest('.v-input').textContent).includes('Name'))
    await type(name, 'Boat loan')
    await click(side()[1])
    await click(all('button').filter(b => clean(b.textContent) === 'Save').at(-1))
    expect(netWorthApi.addItem).toHaveBeenCalledWith({ name: 'Boat loan', owed: true })
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
    expect(document.activeElement).toBe(input('Boat loan'))
    expect(input('Cars').value).toBe('5')
  })

  it('the item dialog shows the server message and stays; offline it says "Not saved. Try again."', async () => {
    netWorthApi.addItem.mockRejectedValueOnce(
      { response: { status: 400, data: { message: '"Home" is already in the list.' } } })
    netWorthApi.addItem.mockRejectedValueOnce(new Error('Network Error'))
    await open()
    await click(byText('Add item'))
    const name = () => all('.v-overlay--active input').find(i =>
      clean(i.closest('.v-input').textContent).includes('Name'))
    await type(name(), 'Home')
    const itemSave = () => all('button').filter(b => clean(b.textContent) === 'Save').at(-1)
    await click(itemSave())
    expect(body()).toContain('"Home" is already in the list.')
    expect(name().value).toBe('Home')
    await click(itemSave())
    expect(body()).toContain('Not saved. Try again.')
    await click(byText('Cancel'))
    expect(body()).toContain('Values 2024')
    expect(isOpen()).toBe(true)
  })

  it('AC-30: editing keeps the typed amounts and returns the focus to the item menu', async () => {
    netWorthApi.updateItem.mockImplementation(async (id, data) => {
      server.items[0].name = data.name
      return { data: item(1, data.name) }
    })
    await open()
    await type('Home', '1')
    await type('Cars', '5')
    await menu('Home', 'Edit')
    expect(all('h2').map(h => clean(h.textContent))).toContain('Edit item')
    const name = all('.v-overlay--active input').find(i =>
      clean(i.closest('.v-input').textContent).includes('Name'))
    expect(name.value).toBe('Home')
    await type(name, 'House')
    await click(all('button').filter(b => clean(b.textContent) === 'Save').at(-1))
    expect(netWorthApi.updateItem).toHaveBeenCalledWith(1, { name: 'House', owed: false })
    expect(input('House').value).toBe('1')
    expect(input('Cars').value).toBe('5')
    expect(document.activeElement).toBe(byLabel('Options for House'))
  })

  it('AC-30: deleting asks first; "Cancel" keeps it, "Delete" removes it and keeps other changes', async () => {
    netWorthApi.deleteItem.mockImplementation(async id => {
      server.items = server.items.filter(i => i.id !== id)
    })
    await open()
    await type('Home', '1')
    await type('Cars', '5')
    await menu('Home', 'Delete')
    expect(body()).toContain('Delete Home and all its values?')
    await click(byText('Cancel'))
    expect(netWorthApi.deleteItem).not.toHaveBeenCalled()
    expect(input('Home').value).toBe('1')

    await menu('Home', 'Delete')
    await click(byText('Delete'))
    expect(netWorthApi.deleteItem).toHaveBeenCalledWith(1)
    expect(input('Home')).toBeFalsy()
    expect(input('Cars').value).toBe('5')
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 2, date: '2024-12-31', amount: 5 }])
    expect(events('changed')).toHaveLength(1)
  })

  it('AC-34: a save for an item another person deleted reloads and keeps the other amounts', async () => {
    netWorthApi.saveValues.mockImplementationOnce(async () => {
      server.items = server.items.filter(i => i.id !== 1)
      throw { response: { status: 404, data: { error: 'Net worth item not found: 1' } } }
    })
    await open()
    await type('Home', '1')
    await type('Cars', '5')
    await click(saveButton())
    expect(isOpen()).toBe(true)
    expect(body()).toContain('Not saved. An item was deleted.')
    expect(input('Home')).toBeFalsy()
    expect(input('Cars').value).toBe('5')
    expect(netWorthApi.getAll).toHaveBeenCalledTimes(2)
    await click(saveButton())
    expect(sent()).toEqual([{ itemId: 2, date: '2024-12-31', amount: 5 }])
  })

  it('a delete of an item already deleted says so and reloads', async () => {
    netWorthApi.deleteItem.mockImplementation(async () => {
      server.items = server.items.filter(i => i.id !== 1)
      throw { response: { status: 404, data: { error: 'Net worth item not found: 1' } } }
    })
    await open()
    await menu('Home', 'Delete')
    await click(byText('Delete'))
    expect(body()).toContain('Not saved. An item was deleted.')
    expect(input('Home')).toBeFalsy()
  })
})

describe('layout rules', () => {
  it('is full screen only below 600 px and scrolls its list alone', async () => {
    await open()
    expect(all('.v-dialog--fullscreen')).toHaveLength(0)
    expect(all('.v-dialog--scrollable')).not.toHaveLength(0)
    expect(all('.v-card-text .item')).toHaveLength(4)
    expect(document.body.querySelector('.v-card-text').contains(saveButton())).toBe(false)
  })

  it('AC-42: the field error colour is #c62828', () => {
    expect(dialogSource).toMatch(/\.v-input--error :deep\(\.v-messages\) \{\s*color: #c62828;\s*opacity: 1;/)
  })
})
