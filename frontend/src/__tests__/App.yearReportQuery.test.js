// Yearly view switch with other query parameters present: they are kept both ways (AC-38).
import { describe, it, expect, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createRouter, createMemoryHistory } from 'vue-router'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import { createPinia } from 'pinia'
import YearlyBudgetView from '@/views/YearlyBudgetView.vue'
import { fixtureE } from '../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  budgetApi: {
    getYearReport: vi.fn(() => Promise.resolve({ data: fixtureE() })),
    getYearlySummary: vi.fn(() => Promise.resolve({ data: { months: [] } }))
  }
}))

globalThis.IntersectionObserver = class { observe() {} }

describe('YearlyBudgetView switch', () => {
  it('AC-38: switching keeps the other query parameters', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/budget/:year', name: 'yearly', component: YearlyBudgetView,
          props: r => ({ year: Number(r.params.year) }) },
        { path: '/insights/:year', name: 'insights', component: { template: '<div/>' } },
        { path: '/transactions', name: 'transactions', component: { template: '<div/>' } }
      ]
    })
    router.push('/budget/2024?keep=1')
    await router.isReady()
    const wrapper = mount({ template: '<router-view/>' }, {
      attachTo: document.body,
      global: { plugins: [router, createPinia(), createVuetify({ components, directives })] }
    })
    await flushPromises()
    const button = name => wrapper.findAll('button').find(b => b.text() === name)

    await button('Report').trigger('click')
    await vi.waitFor(() => expect(router.currentRoute.value.query).toEqual({ keep: '1', view: 'report' }))

    await button('Months').trigger('click')
    await vi.waitFor(() => expect(router.currentRoute.value.query).toEqual({ keep: '1' }))
    wrapper.unmount()
  })
})
