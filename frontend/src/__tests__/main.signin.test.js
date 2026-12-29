// AC-18: main.js itself must wire the interceptor to the store.
import { describe, it, expect, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'

vi.mock('@/composables/usePwaUpdate', async () => {
  const { ref } = await import('vue')
  return {
    usePwaUpdate: () => ({ needRefresh: ref(false), offlineReady: ref(false), applyUpdate: () => {} })
  }
})

// jsdom has no IntersectionObserver; the planner view uses one once signed in.
globalThis.IntersectionObserver = class {
  observe() {}
  unobserve() {}
  disconnect() {}
}

// Transforming the whole app can exceed the 5s default.
vi.setConfig({ testTimeout: 30000 })

describe('main.js', () => {
  it('AC-18: a 401 from any request shows the signed-out dialog', async () => {
    window.history.replaceState(null, '', '/planner')
    document.body.innerHTML = '<div id="app"></div>'
    const { default: api } = await import('@/services/api')
    let refuse = false
    api.defaults.adapter = async config => {
      const response = { data: [], status: 200, statusText: '', headers: {}, config }
      if (config.url === '/auth/status') return { ...response, data: { signInRequired: true, signedIn: true } }
      if (refuse) throw Object.assign(new Error('refused'), { response: { status: 401, data: {} } })
      return response
    }

    await import('@/main')
    await flushPromises()
    expect(document.body.textContent).not.toContain("You've been signed out")

    refuse = true
    await api.get('/subscriptions').catch(() => {})
    await flushPromises()
    expect(document.body.textContent).toContain("You've been signed out")
  })
})
