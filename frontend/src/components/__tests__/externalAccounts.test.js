// External savings accounts (spec 2026-12-31-exclude-accounts-from-pool): header, store, dialogs.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import SavingsPoolHeader from '@/components/SavingsPoolHeader.vue'
import ManageAccountsDialog from '@/components/ManageAccountsDialog.vue'
import SavingsSummaryPanel from '@/components/SavingsSummaryPanel.vue'
import SavingsLinkDialog from '@/components/SavingsLinkDialog.vue'
import BulkSavingsLinkDialog from '@/components/BulkSavingsLinkDialog.vue'
import BulkLinkTransactionsDialog from '@/components/BulkLinkTransactionsDialog.vue'
import { useSavingsStore } from '@/stores/savings'
import { savingsApi } from '@/services/api'

vi.mock('@/services/api', () => ({
  savingsApi: {
    getAccounts: vi.fn(),
    getFunds: vi.fn(),
    getSummary: vi.fn(),
    createAccount: vi.fn(),
    updateAccount: vi.fn(),
    deleteAccount: vi.fn(),
    linkTransaction: vi.fn(),
    linkTransactionToFund: vi.fn(),
    bulkLinkBudgetItem: vi.fn(),
    bulkLinkBudgetItemToFund: vi.fn(),
    bulkLinkTransactions: vi.fn(),
    bulkLinkTransactionsToFund: vi.fn(),
    getBudgetItemLinkStatuses: vi.fn()
  }
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useRoute: () => ({ query: {} })
}))

globalThis.ResizeObserver ??= class {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const vuetify = createVuetify({ components, directives })
// Renders dialog content in place, so that it can be queried.
const VDialogStub = { props: ['modelValue'], template: '<div><slot /></div>' }

let pinia
let store
const wrappers = []

beforeEach(() => {
  vi.clearAllMocks()
  pinia = createPinia()
  setActivePinia(pinia)
  store = useSavingsStore()
})

afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
})

function render(component, props = {}) {
  const wrapper = mount(component, {
    props,
    global: { plugins: [pinia, vuetify], stubs: { VDialog: VDialogStub } }
  })
  wrappers.push(wrapper)
  return wrapper
}

const account = (id, name, balance, isExternal = false) =>
  ({ id, name, balance, isExternal, asOfDate: '2021-01-01' })

const standardAccounts = () =>
  [account(1, 'Savings', 30000), account(2, '401k', 80000), account(3, '529', 5000)]

const standardFunds = () => [
  { id: 10, name: 'Vacation', balance: 21500, isSystemFund: false },
  { id: 11, name: 'Unassigned', balance: 500, isSystemFund: true }
]

/** Label -> amount element of each header figure. */
function figures(wrapper) {
  const result = {}
  for (const label of wrapper.findAll('.text-medium-emphasis')) {
    result[label.text().trim()] = label.element.nextElementSibling
  }
  return result
}

const amounts = (wrapper) =>
  Object.fromEntries(Object.entries(figures(wrapper)).map(([k, v]) => [k, v.textContent.trim()]))

describe('pool header', () => {
  beforeEach(() => {
    store.accounts = standardAccounts()
    store.funds = standardFunds()
  })

  it('AC-2: no External account, so no External figure', () => {
    expect(amounts(render(SavingsPoolHeader))).toEqual({
      'Total Pool': '$115,000.00', Allocated: '$21,500.00', Unassigned: '$500.00', Untracked: '$93,000.00'
    })
  })

  it('AC-3 and AC-4: External figure appears, and goes when both are switched back', async () => {
    const wrapper = render(SavingsPoolHeader)
    store.accounts[1] = account(2, '401k', 80000, true)
    store.accounts[2] = account(3, '529', 5000, true)
    await flushPromises()
    expect(amounts(wrapper)).toEqual({
      'Total Pool': '$30,000.00', Allocated: '$21,500.00', Unassigned: '$500.00',
      Untracked: '$8,000.00', External: '$85,000.00'
    })
    expect(figures(wrapper).External.className).not.toContain('text-error')
    expect(figures(wrapper).External.className).toBe(figures(wrapper).Untracked.className.trim())

    store.accounts = standardAccounts()
    await flushPromises()
    expect(amounts(wrapper).External).toBeUndefined()
    expect(amounts(wrapper)['Total Pool']).toBe('$115,000.00')
    expect(amounts(wrapper).Untracked).toBe('$93,000.00')
  })

  it('AC-7: a single External account with nothing in it shows External $0.00', () => {
    store.accounts = [account(1, 'IRA', 0, true)]
    store.funds = []
    expect(amounts(render(SavingsPoolHeader)).External).toBe('$0.00')
  })

  it('AC-10: negative Untracked keeps its minus sign and uses the error colour', () => {
    store.accounts = [account(1, 'A', 18000), account(2, 'B', 5000, true)]
    store.funds = [{ id: 1, name: 'F', balance: 20000, isSystemFund: false }]
    const untracked = figures(render(SavingsPoolHeader)).Untracked
    expect(untracked.textContent.trim()).toBe('$-2,000.00')
    expect(untracked.classList.contains('text-error')).toBe(true)
  })

  it('AC-8: a deleted External account leaves External and the pool', async () => {
    store.accounts = [account(1, 'Savings', 100), account(2, 'IRA', 50, true), account(3, '529', 7, true)]
    store.funds = []
    savingsApi.deleteAccount.mockResolvedValue({})
    const wrapper = render(SavingsPoolHeader)
    await store.deleteAccount(2)
    await flushPromises()
    expect(amounts(wrapper).External).toBe('$7.00')
    expect(amounts(wrapper)['Total Pool']).toBe('$100.00')
  })
})

describe('Summary tab', () => {
  it('AC-9: an opened Summary tab shows the new Total Pool after a switch, without reloading', async () => {
    savingsApi.getSummary
      .mockResolvedValueOnce({ data: { totalPool: 115000, upcomingDeadlines: [] } })
      .mockResolvedValue({ data: { totalPool: 30000, upcomingDeadlines: [] } })
    store.accounts = standardAccounts()
    const panel = render(SavingsSummaryPanel)
    await flushPromises()
    expect(panel.text()).toContain('$115,000.00')

    savingsApi.updateAccount.mockResolvedValue({ data: account(2, '401k', 80000, true) })
    await store.updateAccount(2, { isExternal: true })
    await flushPromises()

    expect(panel.text()).toContain('$30,000.00')
    expect(panel.text()).not.toContain('$115,000.00')
  })

  it('does not fetch the summary on update when it was never loaded', async () => {
    store.accounts = standardAccounts()
    savingsApi.updateAccount.mockResolvedValue({ data: account(2, '401k', 80000, true) })
    await store.updateAccount(2, { isExternal: true })
    expect(savingsApi.getSummary).not.toHaveBeenCalled()
  })
})

describe('Manage Accounts dialog', () => {
  let wrapper

  beforeEach(() => {
    store.accounts = [account(1, '401k', 80000, true), account(2, 'Savings', 30000)]
    wrapper = render(ManageAccountsDialog, { modelValue: true })
  })

  const rows = () => wrapper.findAll('.v-list-item')
  const chip = (row) => row.findAll('.v-chip').filter((c) => c.text() === 'External')
  const button = (scope, icon) => scope.findAll('button').find((b) => b.find(`.${icon}`).exists())
  const switches = () => wrapper.findAllComponents({ name: 'VSwitch' })
  const editSwitch = () => rows()[0].findComponent({ name: 'VSwitch' })
  const addSwitch = () => switches().at(-1)
  const addButton = () => wrapper.findAll('button').find((b) => b.text() === 'Add Account')

  async function fillAddForm(name, balance) {
    const fields = wrapper.findAllComponents({ name: 'VTextField' }).slice(-3)
    await fields[0].find('input').setValue(name)
    await fields[1].find('input').setValue(balance)
  }

  it('shows the chip on External accounts only', () => {
    expect(chip(rows()[0])).toHaveLength(1)
    expect(chip(rows()[1])).toHaveLength(0)
  })

  it('edit: loads the setting, hides the chip, and saves only when the check mark is pressed', async () => {
    await button(rows()[0], 'mdi-pencil').trigger('click')
    expect(chip(rows()[0])).toHaveLength(0)
    expect(editSwitch().props('label')).toBe('External')
    expect(editSwitch().find('input').element.checked).toBe(true)

    await editSwitch().find('input').setValue(false)
    expect(savingsApi.updateAccount).not.toHaveBeenCalled()

    savingsApi.updateAccount.mockResolvedValue({ data: account(1, '401k', 80000, false) })
    await button(rows()[0], 'mdi-check').trigger('click')
    await flushPromises()

    expect(savingsApi.updateAccount).toHaveBeenCalledWith(1, expect.objectContaining({ isExternal: false }))
    expect(chip(rows()[0])).toHaveLength(0)
    expect(switches()).toHaveLength(1)
  })

  it('edit: an account without the setting saves true after switching it on', async () => {
    await button(rows()[1], 'mdi-pencil').trigger('click')
    const toggle = rows()[1].findComponent({ name: 'VSwitch' })
    expect(toggle.find('input').element.checked).toBe(false)
    await toggle.find('input').setValue(true)
    savingsApi.updateAccount.mockResolvedValue({ data: account(2, 'Savings', 30000, true) })
    await button(rows()[1], 'mdi-check').trigger('click')
    await flushPromises()
    expect(savingsApi.updateAccount).toHaveBeenCalledWith(2, expect.objectContaining({ isExternal: true }))
    expect(chip(rows()[1])).toHaveLength(1)
  })

  it('edit: a failed save keeps the form open and shows the error', async () => {
    await button(rows()[0], 'mdi-pencil').trigger('click')
    savingsApi.updateAccount.mockRejectedValue(new Error('offline'))
    await button(rows()[0], 'mdi-check').trigger('click')
    await flushPromises()
    expect(editSwitch().exists()).toBe(true)
    expect(wrapper.find('.v-alert').text()).toContain('Failed to update account')
  })

  it('AC-5: add sends isExternal and resets the switch after success', async () => {
    await fillAddForm('IRA', '1000')
    await addSwitch().find('input').setValue(true)
    savingsApi.createAccount.mockResolvedValue({ data: account(3, 'IRA', 1000, true) })
    await addButton().trigger('click')
    await flushPromises()
    expect(savingsApi.createAccount).toHaveBeenCalledWith(
      expect.objectContaining({ name: 'IRA', balance: 1000, isExternal: true }))
    expect(addSwitch().find('input').element.checked).toBe(false)
  })

  it('AC-5: add sends false by default, and a failed add keeps the switch on', async () => {
    await fillAddForm('A', '1')
    savingsApi.createAccount.mockResolvedValueOnce({ data: account(3, 'A', 1) })
    await addButton().trigger('click')
    await flushPromises()
    expect(savingsApi.createAccount).toHaveBeenLastCalledWith(expect.objectContaining({ isExternal: false }))

    await fillAddForm('B', '2')
    await addSwitch().find('input').setValue(true)
    savingsApi.createAccount.mockRejectedValueOnce(new Error('offline'))
    await addButton().trigger('click')
    await flushPromises()
    expect(addSwitch().find('input').element.checked).toBe(true)
  })
})

// jsdom does no layout: wrapping, clipping, stacking and widths (AC-26 to AC-29) are checked in a browser.
// These cover only what must be in the dialog, and where, for those criteria to be able to hold.
describe('Manage Accounts dialog content behind the layout criteria', () => {
  const LONG_NAME = 'Fidelity Retirement Account'
  let wrapper

  beforeEach(() => {
    store.accounts = [{ ...account(1, LONG_NAME, 80000, true), asOfDate: '2026-12-31' }]
    wrapper = render(ManageAccountsDialog, { modelValue: true })
  })

  const row = () => wrapper.find('.v-list-item')
  const icon = (name) => row().findAll('button').filter((b) => b.find(`.${name}`).exists())
  const edit = async () => {
    await icon('mdi-pencil')[0].trigger('click')
    await flushPromises()
  }

  it('AC-26: the title holds the whole name then the chip, with all three buttons beside it', () => {
    const title = row().find('.v-list-item-title')
    expect(title.text()).toContain(LONG_NAME)
    expect(title.text().indexOf('External')).toBeGreaterThan(title.text().indexOf(LONG_NAME))
    expect(title.find('.v-chip').text()).toBe('External')
    for (const name of ['mdi-history', 'mdi-pencil', 'mdi-delete']) expect(icon(name)).toHaveLength(1)
  })

  it('AC-27: the edit switch is outside the title, which clips its content, and works both ways', async () => {
    await edit()
    const toggle = row().findComponent({ name: 'VSwitch' })
    expect(toggle.element.closest('.v-list-item-title')).toBeNull()
    expect(toggle.element.closest('.v-list-item-subtitle')).toBeNull()
    const input = toggle.find('input')
    await input.setValue(false)
    expect(input.element.checked).toBe(false)
    await input.setValue(true)
    expect(input.element.checked).toBe(true)
  })

  it('AC-28 and AC-29: editing shows Name, Balance and As of in order with whole values, and both buttons',
    async () => {
      await edit()
      const inputs = row().findAll('input').filter((i) => i.element.type !== 'checkbox')
      expect(inputs.map((i) => [i.element.type, i.element.value])).toEqual(
        [['text', LONG_NAME], ['number', '80000'], ['date', '2026-12-31']])
      expect(icon('mdi-check')).toHaveLength(1)
      expect(icon('mdi-close')).toHaveLength(1)
    })
})

describe('AC-19: a refusal is shown in the section where the button was pressed', () => {
  const MESSAGE = 'Refused by the server: External'
  const refusal = () => Promise.reject({ response: { status: 400, data: { message: MESSAGE } } })

  beforeEach(() => {
    store.accounts = [account(1, 'IRA', 100, true)]
    store.funds = [{ id: 10, name: 'Vacation', balance: 0, isSystemFund: false }]
  })

  async function open(component, props) {
    const wrapper = render(component, { modelValue: false, ...props })
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    return wrapper
  }

  async function press(wrapper, side, label) {
    const index = side === 'account' ? 0 : 1
    wrapper.findAllComponents({ name: 'VSelect' })[index]
      .vm.$emit('update:modelValue', side === 'account' ? 1 : 10)
    await flushPromises()
    await wrapper.findAll('button').filter((b) => b.text() === label)[index].trigger('click')
    await flushPromises()
  }

  function expectMessageIn(wrapper, side) {
    const alerts = wrapper.findAll('.v-alert').filter((a) => a.text().includes(MESSAGE))
    expect(alerts).toHaveLength(1)
    const text = wrapper.text()
    // The fund section starts at its heading; the account section is everything before it.
    const fundHeading = text.indexOf('Savings Fund')
    expect(fundHeading).toBeGreaterThan(-1)
    if (side === 'account') expect(text.indexOf(MESSAGE)).toBeLessThan(fundHeading)
    else expect(text.indexOf(MESSAGE)).toBeGreaterThan(fundHeading)
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  }

  const transaction = { id: 5, merchant: 'Shop', amount: 10, type: 'EXPENSE', transactionDate: '2021-01-05' }

  it.each([['account', 'linkTransaction'], ['fund', 'linkTransactionToFund']])(
    'single link dialog, %s section', async (side, api) => {
      savingsApi[api].mockImplementation(refusal)
      const wrapper = await open(SavingsLinkDialog, { transaction })
      await press(wrapper, side, 'Link')
      expectMessageIn(wrapper, side)
    })

  it.each([['account', 'bulkLinkBudgetItem'], ['fund', 'bulkLinkBudgetItemToFund']])(
    'budget item bulk dialog, %s section', async (side, api) => {
      savingsApi.getBudgetItemLinkStatuses.mockResolvedValue({ data: {} })
      savingsApi[api].mockImplementation(refusal)
      const wrapper = await open(BulkSavingsLinkDialog,
        { budgetItem: { id: 7, name: 'Item', actualAmount: 10 }, year: 2021, month: 1 })
      await press(wrapper, side, 'Link All')
      expectMessageIn(wrapper, side)
    })

  it.each([['account', 'bulkLinkTransactions'], ['fund', 'bulkLinkTransactionsToFund']])(
    'selected transactions bulk dialog, %s section', async (side, api) => {
      savingsApi[api].mockImplementation(refusal)
      const wrapper = await open(BulkLinkTransactionsDialog, { transactionIds: [1, 2, 3] })
      await press(wrapper, side, 'Link All')
      expectMessageIn(wrapper, side)
      expect(wrapper.emitted('linked')).toBeUndefined()
    })
})
