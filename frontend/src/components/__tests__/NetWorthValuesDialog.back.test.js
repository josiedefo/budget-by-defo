// Spec 2026-12-31-net-worth-and-savings-by-goal, AC-26: the browser's Back button while values are entered.
// A real router on a real (jsdom) history. Every test starts with the Back target being the first entry of
// the page load, which the router marks "replaced".
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import NetWorthValuesDialog from '@/components/NetWorthValuesDialog.vue'
import { netWorthApi } from '@/services/api'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/services/api', () => ({
  authApi: { getStatus: vi.fn(), signOut: vi.fn() },
  netWorthApi: {
    getAll: vi.fn(), addItem: vi.fn(), updateItem: vi.fn(), deleteItem: vi.fn(), saveValues: vi.fn()
  }
}))

const vuetify = createVuetify({ components, directives })
const Page = { template: '<div></div>' }
const HERE = '/budget/2024?view=report'

let wrapper
let history
let router
let pinia
let server
let popped // the history state of every popstate

const item = (id, name, values = [], owed = false) => ({ id, name, owed, values })
const household = () => ({
  today: '2026-03-15',
  items: [
    item(1, 'Home', [{ date: '2023-12-31', amount: 400000 }, { date: '2024-12-31', amount: 400000 }]),
    item(2, 'Cars', [{ date: '2023-12-31', amount: 20000 }])
  ],
  suggestions: ['401k']
})

const clean = s => s.replace(/\s+/g, ' ').trim()
const body = () => clean(document.body.textContent)
const all = selector => [...document.body.querySelectorAll(selector)]
const byText = label => all('button').filter(b => clean(b.textContent) === label).at(-1)
const byLabel = label => document.body.querySelector(`[aria-label="${label}"]`)
const input = name => all('input').find(i => i.getAttribute('aria-label')?.startsWith(`${name}, value on `))
const nameField = () => all('.v-overlay--active input').find(i =>
  clean(i.closest('.v-input').textContent).includes('Name'))
const valuesSave = () => all('button').find(b => clean(b.textContent) === 'Save')
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

/** Waits until the history has stopped moving: a restoring step arrives some time after the one it undoes. */
async function settle() {
  let seen
  do {
    seen = popped.length
    await sleep(60)
    await flushPromises()
  } while (popped.length !== seen)
}

async function click(el) {
  expect(el, 'element to click').toBeTruthy()
  if (document.activeElement?.tagName === 'INPUT') document.activeElement.blur()
  el.click()
  await flushPromises()
}

async function type(field, text) {
  const el = typeof field === 'string' ? input(field) : field
  expect(el, `field ${field}`).toBeTruthy()
  el.focus()
  el.value = text
  el.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

async function menu(name, action) {
  await click(byLabel(`Options for ${name}`))
  await click(all('.v-list-item').filter(e => clean(e.textContent) === action).at(-1))
}

/** The browser's Back button, then time for the history to move and to be put back. */
async function back() {
  window.history.back()
  await settle()
}

async function escape() {
  all('.v-overlay--active .v-overlay__content').at(-1)
    .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
  await settle()
}

async function clickOutside() {
  const scrim = all('.v-overlay--active .v-overlay__scrim').at(-1)
  for (const name of ['mousedown', 'mouseup', 'click']) {
    scrim.dispatchEvent(new MouseEvent(name, { bubbles: true }))
  }
  await settle()
}

/** True when the browser would ask before the page is left. */
function asksBeforeLeaving() {
  const event = new Event('beforeunload', { cancelable: true })
  window.dispatchEvent(event)
  return event.defaultPrevented
}

/** The dialogs and menus on screen, by their first words. */
const openOverlays = () => all('.v-overlay--active .v-overlay__content').map(c => clean(c.textContent))
const isOpen = () => wrapper.props('modelValue')

function expectStillHere() {
  expect(router.currentRoute.value.fullPath).toBe(HERE)
  expect(window.location.pathname + window.location.search).toBe(HERE)
}

async function open({ before = ['/savings'], props = {} } = {}) {
  // a new page load: a fresh entry without state, which the router then marks "replaced"
  window.history.pushState(null, '', before[0])
  history = createWebHistory()
  router = createRouter({
    history,
    routes: ['/savings', '/transactions', '/budget/:year'].map(path => ({ path, component: Page }))
  })
  await router.push(before[0])
  for (const path of [...before.slice(1), HERE]) await router.push(path)
  pinia = createPinia()
  setActivePinia(pinia)
  wrapper = mount(NetWorthValuesDialog, {
    props: {
      modelValue: true,
      year: 2024,
      date: '2024-12-31',
      savings: { start: 90000, end: 92000, change: 2000 },
      'onUpdate:modelValue': value => wrapper.setProps({ modelValue: value }),
      ...props
    },
    attachTo: document.body,
    // real transitions: Vuetify only handles a click outside with them
    global: { plugins: [vuetify, pinia, router], stubs: { transition: false } }
  })
  await settle()
}

/** A promise the test settles when it likes. */
function deferred() {
  let resolve, reject
  const promise = new Promise((res, rej) => { resolve = res; reject = rej })
  return { promise, resolve, reject }
}

const record = event => popped.push(event.state)

beforeEach(() => {
  server = household()
  popped = []
  window.addEventListener('popstate', record)
  for (const fn of Object.values(netWorthApi)) fn.mockReset()
  netWorthApi.getAll.mockImplementation(async () => ({ data: structuredClone(server) }))
  netWorthApi.saveValues.mockResolvedValue({ data: {} })
  netWorthApi.addItem.mockImplementation(async data => {
    server.items.push(item(9, data.name, [], data.owed))
    return { data: item(9, data.name, [], data.owed) }
  })
  netWorthApi.deleteItem.mockImplementation(async id => {
    server.items = server.items.filter(i => i.id !== id)
  })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  history?.destroy()
  window.removeEventListener('popstate', record)
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('AC-26: Back on the values dialog', () => {
  it('without changes closes it and stays on the page, although the entry behind is marked "replaced"', async () => {
    await open()
    await back()
    expect(popped[0].replaced, 'the case under test').toBe(true)
    expect(popped[0].current).toBe('/savings')
    expectStillHere()
    expect(isOpen()).toBe(false)
    expect(body()).not.toContain('Discard changes?')
    expect(wrapper.emitted('closed')).toEqual([[false]])
  })

  it('control: with the router guard taken away, the same Back leaves the page', async () => {
    // proves the set-up reproduces the fault, so the other tests cannot pass by accident
    await open({ props: { modelValue: false } })
    const guardless = vi.spyOn(router, 'beforeEach').mockImplementation(() => () => {})
    await wrapper.setProps({ modelValue: true })
    await settle()
    expect(guardless).toHaveBeenCalled()

    await back()
    expect(popped[0].replaced).toBe(true)
    expect(router.currentRoute.value.fullPath).toBe('/savings')
    expect(isOpen()).toBe(true)
  })

  it('with changes asks; Back again is "Keep editing"; the amounts are kept', async () => {
    await open()
    await type('Cars', '123')
    await back()
    expectStillHere()
    expect(body()).toContain('Discard changes?')
    expect(isOpen()).toBe(true)

    await back()
    expectStillHere()
    expect(body()).not.toContain('Discard changes?')
    expect(isOpen()).toBe(true)
    expect(input('Cars').value).toBe('123')

    await back()
    expect(body()).toContain('Discard changes?')
    await click(byText('Discard'))
    expect(isOpen()).toBe(false)
    expectStillHere()
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
  })

  it('Forward does not leave the page either', async () => {
    await open({ props: { modelValue: false } })
    await router.push('/transactions')
    await back()
    expectStillHere()
    await wrapper.setProps({ modelValue: true })
    await settle()
    await type('Cars', '1')
    window.history.forward()
    await settle()
    expectStillHere()
    expect(body()).toContain('Discard changes?')
  })

  it('while the list is loading, closes it', async () => {
    netWorthApi.getAll.mockReturnValue(new Promise(() => {}))
    await open()
    await back()
    expectStillHere()
    expect(isOpen()).toBe(false)
  })

  it('after a failed load, closes it', async () => {
    netWorthApi.getAll.mockRejectedValue(new Error('Network Error'))
    await open()
    await back()
    expectStillHere()
    expect(isOpen()).toBe(false)
  })
})

describe.each([['without typed amounts', false], ['with typed amounts', true]])(
  'AC-26: Back closes only what is on top, %s', (_, typed) => {
    const start = async () => {
      await open()
      if (typed) await type('Cars', '123')
    }

    /** The values dialog is as it was: open, nothing else on top, amounts kept, nothing asked. */
    const expectOnlyValuesDialog = () => {
      expectStillHere()
      expect(isOpen()).toBe(true)
      expect(openOverlays()).toHaveLength(1)
      expect(openOverlays()[0]).toContain('Values 2024')
      expect(input('Cars').value).toBe(typed ? '123' : '')
      expect(netWorthApi.saveValues).not.toHaveBeenCalled()
    }

    it('the item menu', async () => {
      await start()
      await click(byLabel('Options for Home'))
      expect(openOverlays()).toHaveLength(2)
      await back()
      expectOnlyValuesDialog()
    })

    it('"Add item"', async () => {
      await start()
      await click(byText('Add item'))
      expect(openOverlays()).toHaveLength(2)
      await back()
      expectOnlyValuesDialog()
      expect(netWorthApi.addItem).not.toHaveBeenCalled()
    })

    it('"Edit item", reached from the menu', async () => {
      await start()
      await menu('Home', 'Edit')
      expect(openOverlays().at(-1)).toContain('Edit item')
      await back()
      expectOnlyValuesDialog()
    })

    it('the delete question, reached from the menu', async () => {
      await start()
      await menu('Home', 'Delete')
      expect(body()).toContain('Delete Home and all its values?')
      await back()
      expectOnlyValuesDialog()
      expect(netWorthApi.deleteItem).not.toHaveBeenCalled()
    })

    it('after the menu was used to fill in a value, Back is not spent on the closed menu', async () => {
      await start()
      await menu('Home', 'Sold')
      await back()
      expectStillHere()
      expect(body()).toContain('Discard changes?')
    })
  })

describe('AC-26: Back while something is in progress', () => {
  it('does nothing while saving, also several times; after the save Back works normally', async () => {
    const save = deferred()
    netWorthApi.saveValues.mockReturnValue(save.promise)
    await open()
    await type('Cars', '1')
    await click(valuesSave())

    for (let i = 0; i < 3; i++) await back()
    expectStillHere()
    expect(isOpen()).toBe(true)
    expect(openOverlays()).toHaveLength(1)
    expect(input('Cars').value).toBe('1')
    expect(asksBeforeLeaving(), 'still unsaved').toBe(true)

    save.resolve({ data: {} })
    await settle()
    expect(isOpen()).toBe(false)
    expect(asksBeforeLeaving()).toBe(false)
    await back()
    expect(router.currentRoute.value.fullPath).toBe('/savings')
  })

  it('during a save that fails, then asks; "Keep editing" keeps amounts and the message', async () => {
    const save = deferred()
    netWorthApi.saveValues.mockReturnValueOnce(save.promise)
    await open()
    await type('Cars', '1')
    await click(valuesSave())
    await back()
    save.reject(new Error('Network Error'))
    await settle()
    expect(body()).toContain('Not saved. Try again.')
    expect(body()).not.toContain('Discard changes?')
    expect(asksBeforeLeaving()).toBe(true)

    await back()
    expectStillHere()
    expect(body()).toContain('Discard changes?')
    await back()
    expect(body()).not.toContain('Discard changes?')
    expect(body()).toContain('Not saved. Try again.')
    expect(input('Cars').value).toBe('1')
    expect(isOpen()).toBe(true)
  })

  it.each([['succeeds', true], ['fails', false]])(
    'does nothing while an item is being added from its dialog, which then %s', async (_, ok) => {
      const add = deferred()
      netWorthApi.addItem.mockReturnValueOnce(add.promise)
      await open()
      await type('Cars', '5')
      await click(byText('Add item'))
      await type(nameField(), 'Boat')
      await click(all('button').filter(b => clean(b.textContent) === 'Save').at(-1))

      await back()
      await back()
      expectStillHere()
      expect(openOverlays()).toHaveLength(2)
      expect(isOpen()).toBe(true)

      if (ok) {
        server.items.push(item(9, 'Boat'))
        add.resolve({ data: item(9, 'Boat') })
        await settle()
        expect(openOverlays()).toHaveLength(1)
      } else {
        add.reject(new Error('Network Error'))
        await settle()
        expect(body()).toContain('Not saved. Try again.')
        await back()
        expect(openOverlays()).toHaveLength(1)
      }
      expectStillHere()
      expect(isOpen()).toBe(true)
      expect(input('Cars').value).toBe('5')
    })

  it.each([['without typed amounts', false], ['with typed amounts', true]])(
    'does nothing while an External account is being added, %s', async (_, typed) => {
      const add = deferred()
      netWorthApi.addItem.mockReturnValueOnce(add.promise)
      await open()
      if (typed) await type('Cars', '5')
      await click(byLabel('Add 401k'))

      await back()
      expectStillHere()
      expect(isOpen()).toBe(true)
      expect(openOverlays()).toHaveLength(1)

      add.reject(new Error('Network Error'))
      await settle()
      expect(body()).toContain('Not saved. Try again.')
      await back()
      expectStillHere()
      expect(isOpen()).toBe(typed)
      expect(body().includes('Discard changes?')).toBe(typed)
    })

  it.each([['without typed amounts', false], ['with typed amounts', true]])(
    'does nothing while an item is being deleted, %s', async (_, typed) => {
      const remove = deferred()
      netWorthApi.deleteItem.mockReturnValueOnce(remove.promise)
      await open()
      if (typed) await type('Cars', '5')
      await menu('Home', 'Delete')
      await click(byText('Delete'))
      await settle()

      await back()
      await back()
      expectStillHere()
      expect(isOpen()).toBe(true)
      expect(openOverlays()).toHaveLength(1)
      expect(body()).not.toContain('Discard changes?')

      remove.reject(new Error('Network Error'))
      await settle()
      expect(body()).toContain('Not saved. Try again.')
      expect(input('Cars').value).toBe(typed ? '5' : '')
    })
})

describe('AC-26: Back pressed several times quickly', () => {
  const entries = ['/transactions', '/savings', '/transactions', '/savings']

  // A person cannot press within the few ms it takes to put the history back, and jsdom does not order
  // traversals as a browser does. So these check the page and the amounts, not the address bar.
  it.each([[0], [1], [5]])('%i ms apart: the page is not left and the amounts are kept', async gap => {
    await open({ before: entries })
    await type('Cars', '123')
    for (let i = 0; i < 4; i++) {
      window.history.back()
      await sleep(gap)
    }
    await settle()
    expect(router.currentRoute.value.fullPath).toBe(HERE)
    expect(isOpen()).toBe(true)
    expect(input('Cars').value).toBe('123')
    expect(netWorthApi.saveValues).not.toHaveBeenCalled()
  })

  it.each([[150], [300]])('%i ms apart: page, address and history stay in step', async gap => {
    await open({ before: entries })
    await type('Cars', '123')
    for (let i = 0; i < 4; i++) {
      window.history.back()
      await sleep(gap)
    }
    await settle()
    expectStillHere()
    expect(isOpen()).toBe(true)
    expect(input('Cars').value).toBe('123')

    // and afterwards the history is still in step
    if (body().includes('Discard changes?')) await click(byText('Keep editing'))
    await click(byLabel('Close'))
    await click(byText('Discard'))
    await settle()
    await back()
    expect(router.currentRoute.value.fullPath).toBe('/savings')
    expect(window.location.pathname).toBe('/savings')
  })

  it('in the same instant: the page stays and the amounts are kept', async () => {
    await open({ before: entries })
    await type('Cars', '123')
    window.history.back()
    window.history.back()
    window.history.back()
    await settle()
    await settle()
    expectStillHere()
    expect(isOpen()).toBe(true)
    expect(input('Cars').value).toBe('123')
  })
})

describe('AC-26: once the dialog is closed, Back and leaving are normal again', () => {
  const ways = [
    ['closed by the X', async () => click(byLabel('Close'))],
    ['closed by Back', back],
    ['saved', async () => {
      await type('Cars', '1')
      await click(valuesSave())
    }],
    ['discarded', async () => {
      await type('Cars', '1')
      await click(byLabel('Close'))
      await click(byText('Discard'))
    }]
  ]

  it.each(ways)('%s', async (_, leave) => {
    await open()
    await leave()
    await settle()
    expect(isOpen()).toBe(false)
    expect(asksBeforeLeaving()).toBe(false)
    expectStillHere()
    await back()
    expect(router.currentRoute.value.fullPath).toBe('/savings')
    expect(window.location.pathname).toBe('/savings')
  })

  it.each([['without changes', false], ['with changes', true]])('unmounted %s', async (_, typed) => {
    await open()
    if (typed) await type('Cars', '1')
    // as in the app, the router lives on when the dialog goes: unmounting the only app using it would reset it
    createApp(Page).use(router)
    wrapper.unmount()
    wrapper = undefined
    expect(asksBeforeLeaving()).toBe(false)
    await back()
    expect(router.currentRoute.value.fullPath).toBe('/savings')
  })

  it('opened again after a discard, it guards again and does not ask before leaving', async () => {
    await open()
    await type('Cars', '1')
    await click(byLabel('Close'))
    await click(byText('Discard'))
    await settle()
    await wrapper.setProps({ modelValue: true })
    await settle()
    expect(asksBeforeLeaving()).toBe(false)
    await back()
    expectStillHere()
    expect(isOpen()).toBe(false)
  })
})

describe('leaving the page altogether', () => {
  it('the browser asks only while there are unsaved changes', async () => {
    await open()
    expect(asksBeforeLeaving()).toBe(false)
    await type('Cars', '1')
    expect(asksBeforeLeaving()).toBe(true)
    await type('Cars', '')
    expect(asksBeforeLeaving(), 'typed back to nothing').toBe(false)
    await type('Cars', 'abc')
    expect(asksBeforeLeaving(), 'invalid text is still typed text').toBe(true)
  })

  it('an expired sign-in asks nothing, so that signing in again is not held up', async () => {
    await open()
    await type('Cars', '1')
    useAuthStore().expired = true
    await flushPromises()
    expect(asksBeforeLeaving()).toBe(false)
    useAuthStore().expired = false
    expect(asksBeforeLeaving()).toBe(true)
  })
})

describe('AC-26: the X, Escape and a click outside, with the router in place', () => {
  const ways = [['the X', () => click(byLabel('Close'))], ['Escape', escape], ['a click outside', clickOutside]]

  it.each(ways)('without changes %s closes at once', async (_, leave) => {
    await open()
    await leave()
    expect(isOpen()).toBe(false)
    expect(body()).not.toContain('Discard changes?')
    expectStillHere()
  })

  it.each(ways)('with changes %s asks, and "Keep editing" keeps them', async (_, leave) => {
    await open()
    await type('Cars', '123')
    await leave()
    expect(isOpen()).toBe(true)
    expect(body()).toContain('Discard changes?')
    await click(byText('Keep editing'))
    await settle()
    expect(input('Cars').value).toBe('123')
    expectStillHere()
  })

  it.each([['Escape', escape], ['a click outside', clickOutside]])(
    '%s on the question, the delete question or the item dialog closes only that', async (_, leave) => {
      await open()
      await type('Cars', '123')
      for (const show of [
        () => click(byLabel('Close')),
        () => menu('Home', 'Delete'),
        () => click(byText('Add item'))
      ]) {
        await show()
        await settle()
        expect(openOverlays()).toHaveLength(2)
        await leave()
        expect(openOverlays()).toHaveLength(1)
        expect(isOpen()).toBe(true)
        expect(input('Cars').value).toBe('123')
      }
    })
})
