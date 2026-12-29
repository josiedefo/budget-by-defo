// Household sign-in in the real App, router, store and api client. Only the network
// (an axios adapter) and the service-worker registration are replaced.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'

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

const SIGNED_OUT ={ signInRequired: true, signedIn: false }
const SIGNED_IN = { signInRequired: true, signedIn: true }
const LOCAL = { signInRequired: false, signedIn: true }
const EXPIRED_TEXT = "You've been signed out. If you were saving something, that change was not saved."

let wrapper
let requests
let online

/** `server(config)` returns { status, data }, or null for a network failure. */
async function open(path, server) {
  vi.resetModules()
  window.history.replaceState(null, '', path)
  const { createVuetify } = await import('vuetify')
  const components = await import('vuetify/components')
  const directives = await import('vuetify/directives')
  const { default: api } = await import('@/services/api')
  api.defaults.adapter = async config => {
    requests.push(`${config.method.toUpperCase()} ${config.url}`)
    const reply = await server(config)
    const error = new Error('request failed')
    if (!reply) throw error
    const response = { data: reply.data, status: reply.status, statusText: '', headers: {}, config }
    if (reply.status >= 400) throw Object.assign(error, { response })
    return response
  }
  const { installAuthInterceptor } = await import('@/services/authInterceptor')
  const { useAuthStore } = await import('@/stores/auth')
  const { default: router } = await import('@/router')
  const { default: App } = await import('@/App.vue')
  const pinia = createPinia()
  installAuthInterceptor(api, useAuthStore(pinia).markExpired)
  wrapper = mount(App, {
    attachTo: document.body,
    global: { plugins: [pinia, router, createVuetify({ components, directives })] }
  })
  await router.isReady()
  await flushPromises()
  // The query clean-up is a second navigation, which can outlast one flush.
  if (path.includes('signin')) await vi.waitFor(() => expect(window.location.search).toBe(''))
  return { api, router, auth: useAuthStore(pinia) }
}

const status = data => config =>
  config.url === '/auth/status'
    ? { status: 200, data }
    : config.url.startsWith('/budgets/')
      ? { status: 200, data: { id: 1, year: 2031, month: 3, sections: [] } }
      : { status: 200, data: [] }

const bodyText = () => document.body.textContent
const buttons = () => [...document.body.querySelectorAll('button')]
const button = text => buttons().find(b => b.textContent.includes(text))
const signOutButton = () => document.body.querySelector('button[aria-label="Sign out"]')

beforeEach(() => {
  requests = []
  online = true
  Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => online })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  document.body.innerHTML = ''
  delete navigator.onLine
  vi.unstubAllGlobals()
})

describe('signed out', () => {
  it.each([
    '/',
    '/budget/2031/3',
    '/budget/2031',
    '/transactions',
    '/planner',
    '/savings',
    '/insights/2031?section=Food&item=Groceries'
  ])('AC-2: %s shows only the sign-in page and requests only the status', async path => {
    await open(path, status(SIGNED_OUT))
    expect(button('Sign in with Google')).toBeTruthy()
    expect(document.body.querySelector('.v-btn-toggle')).toBeNull()
    expect(signOutButton()).toBeNull()
    expect(requests).toEqual(['GET /auth/status'])
  })

  it('AC-2: shows neither tabs nor views while the status is still loading', async () => {
    vi.resetModules()
    const { auth } = await open('/savings', status(SIGNED_OUT))
    requests = []
    auth.status = 'loading'
    await flushPromises()
    expect(document.body.querySelector('.v-btn-toggle')).toBeNull()
    expect(document.body.querySelector('.v-progress-circular')).toBeTruthy()
    expect(requests).toEqual([])
  })

  it('AC-3: the sign-in button goes to the server login address', async () => {
    await open('/', status(SIGNED_OUT))
    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    button('Sign in with Google').click()
    expect(assign).toHaveBeenCalledWith('/api/auth/login/google')
  })

  it.each([
    ['AC-5', 'denied', "This account doesn't have access"],
    ['AC-7', 'failed', "Sign-in didn't finish. Please try again."]
  ])('%s and AC-8: signin=%s shows its message once and leaves the address', async (_ac, code, message) => {
    await open(`/?signin=${code}`, status(SIGNED_OUT))
    expect(bodyText()).toContain(message)
    expect(window.location.search).toBe('')

    // Reload at the address now shown.
    const address = window.location.pathname + window.location.search
    wrapper.unmount()
    document.body.innerHTML = ''
    await open(address, status(SIGNED_OUT))
    expect(button('Sign in with Google')).toBeTruthy()
    expect(bodyText()).not.toContain(message)
  })

  it('AC-8: an unknown signin value shows no message and is removed', async () => {
    await open('/?signin=%3Cb%3Ehello', status(SIGNED_OUT))
    expect(document.body.querySelector('.v-alert')).toBeNull()
    expect(window.location.search).toBe('')
  })
})

describe('signed in', () => {
  it("AC-3: opening / shows this month's budget with tabs and Sign out", async () => {
    await open('/', status(SIGNED_IN))
    const now = new Date()
    expect(window.location.pathname).toBe(`/budget/${now.getFullYear()}/${now.getMonth() + 1}`)
    expect(requests[0]).toBe('GET /auth/status')
    expect(requests).toContain(`GET /budgets/${now.getFullYear()}/${now.getMonth() + 1}`)
    expect(document.body.querySelector('.v-btn-toggle')).toBeTruthy()
    expect(signOutButton()).toBeTruthy()
    expect(bodyText()).not.toContain(EXPIRED_TEXT)
  })

  it('AC-20: local mode has no sign-in page and no Sign out button', async () => {
    await open('/budget/2031/3', status(LOCAL))
    expect(button('Sign in with Google')).toBeUndefined()
    expect(document.body.querySelector('.v-btn-toggle')).toBeTruthy()
    expect(signOutButton()).toBeNull()
  })

  it('AC-15: Sign out posts to the server and reloads at / for the sign-in page', async () => {
    await open('/budget/2031/3', config =>
      config.url === '/auth/logout' ? { status: 204 } : status(SIGNED_IN)(config))
    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    signOutButton().click()
    await flushPromises()
    expect(requests).toContain('POST /auth/logout')
    expect(assign).toHaveBeenCalledWith('/')
  })

  it('AC-15: Sign out with no connection stays signed in and says so', async () => {
    await open('/budget/2031/3', config => (config.url === '/auth/logout' ? null : status(SIGNED_IN)(config)))
    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    signOutButton().click()
    await flushPromises()
    expect(assign).not.toHaveBeenCalled()
    expect(bodyText()).toContain("Couldn't sign out. Check your connection and try again.")
    expect(signOutButton()).toBeTruthy()
  })

  it.each([401, 403])('AC-18: a %i shows a dialog that cannot be dismissed', async code => {
    const { api } = await open('/budget/2031/3', config =>
      config.url === '/savings/accounts' ? { status: code, data: {} } : status(SIGNED_IN)(config))
    expect(bodyText()).not.toContain(EXPIRED_TEXT)

    try {
      await api.get('/savings/accounts')
    } catch {}
    await flushPromises()

    expect(bodyText()).toContain(EXPIRED_TEXT)
    const dialog = wrapper.findAllComponents({ name: 'VDialog' }).find(d => d.props('modelValue'))
    expect(dialog.props('persistent')).toBe(true)

    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    document.body.querySelector('.v-overlay__content').dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    document.body.querySelector('.v-overlay__scrim').click()
    await flushPromises()
    expect(dialog.props('modelValue')).toBe(true)

    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    const inDialog = [...document.body.querySelectorAll('.v-overlay__content button')]
    inDialog.find(b => b.textContent.includes('Sign in with Google')).click()
    expect(assign).toHaveBeenCalledWith('/api/auth/login/google')
  })

  it("AC-18: a refused load by the month view itself raises the dialog", async () => {
    await open('/budget/2031/3', config =>
      config.url === '/auth/status' ? { status: 200, data: SIGNED_IN } : { status: 401, data: {} })
    expect(bodyText()).toContain(EXPIRED_TEXT)
  })
})

// The tabs now mount only once the status reply arrives, after the first route is already resolved.
describe('tabs once signed in', () => {
  const later = () => new Promise(resolve => setTimeout(resolve, 100))

  /** Like `status`, with data complete enough for the yearly and insight views to render. */
  const server = data => async config => {
    // Like a real network, the status reply arrives well after the first navigation.
    if (config.url === '/auth/status') await new Promise(resolve => setTimeout(resolve, 50))
    if (config.url === '/transactions') return { status: 200, data: { content: [], totalElements: 0 } }
    if (config.url.endsWith('/item-insight')) {
      return { status: 200, data: { sectionName: 'Food', itemName: 'Groceries', months: [] } }
    }
    if (/^\/budgets\/\d+$/.test(config.url)) {
      return { status: 200, data: { year: 2031, months: [], sections: [], keyItems: [] } }
    }
    return status(data)(config)
  }

  async function openAsOnANetwork(path, data) {
    const opened = await open(path, server(data))
    // The route is resolved by now, and the tabs are not yet there.
    expect(opened.auth.status).toBe('loading')
    await vi.waitFor(() => expect(opened.auth.status).toBe('signedIn'))
    await later()
    return opened
  }

  // It has no layout in jsdom: this checks only which mode gets the narrow-phone style.
  it.each([
    ['sign-in is required', SIGNED_IN, true],
    ['local mode', LOCAL, false]
  ])('rollout step 4: tabs get the narrow-phone class only when %s', async (_name, data, expected) => {
    await openAsOnANetwork('/budget/2031/3', data)
    const toggle = document.body.querySelector('.v-btn-toggle')
    expect(toggle.classList.contains('tabs-with-sign-out')).toBe(expected)
    expect(toggle.querySelectorAll('button')).toHaveLength(5)
  })

  describe.each([
    ['sign-in required', SIGNED_IN],
    ['local mode', LOCAL]
  ])('%s', (_name, data) => {
    it.each([
      '/budget/2031/3',
      '/budget/2031',
      '/transactions',
      '/planner',
      '/savings',
      '/insights/2031?section=Food&item=Groceries'
    ])('AC-3, AC-20: opening %s directly stays there', async path => {
      const { router } = await openAsOnANetwork(path, data)
      expect(router.currentRoute.value.fullPath).toBe(path)
    })
  })

  it('tabs navigate, and Monthly returns to the last month viewed', async () => {
    const { router } = await openAsOnANetwork('/budget/2031/3', SIGNED_IN)
    for (const [label, path] of [
      ['Transactions', '/transactions'],
      ['Planner', '/planner'],
      ['Savings', '/savings'],
      ['Yearly', '/budget/2031'],
      ['Monthly', '/budget/2031/3']
    ]) {
      const tab = [...document.body.querySelectorAll('.v-btn-toggle button')]
        .find(b => b.textContent.includes(label))
      tab.click()
      await vi.waitFor(() => expect(router.currentRoute.value.fullPath).toBe(path))
      await later()
    }
  })
})

describe('server cannot be reached', () => {
  it('AC-27: offline shows the banner, message and button, and rechecks when back online', async () => {
    online = false
    let reachable = false
    await open('/budget/2031/3', config => (reachable ? status(SIGNED_IN)(config) : null))
    expect(bodyText()).toContain("You're offline")
    expect(bodyText()).toContain("Can't reach the budget app")
    expect(button('Try again')).toBeTruthy()
    expect(document.body.querySelector('.v-btn-toggle')).toBeNull()
    expect(requests).toEqual(['GET /auth/status'])

    online = true
    reachable = true
    window.dispatchEvent(new Event('online'))
    await flushPromises()

    expect(bodyText()).not.toContain("Can't reach the budget app")
    expect(document.body.querySelector('.v-btn-toggle')).toBeTruthy()
  })

  it('AC-27: Try again checks the status again after a server error', async () => {
    let up = false
    await open('/', config => (up ? status(SIGNED_OUT)(config) : { status: 503, data: {} }))
    expect(bodyText()).toContain("Can't reach the budget app")
    up = true
    button('Try again').click()
    await flushPromises()
    expect(button('Sign in with Google')).toBeTruthy()
    expect(requests).toEqual(['GET /auth/status', 'GET /auth/status'])
  })
})
