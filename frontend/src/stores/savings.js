import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { savingsApi } from '@/services/api'

export const useSavingsStore = defineStore('savings', () => {
  const accounts = ref([])
  const funds = ref([])
  const events = ref([])
  const accountEvents = ref([])
  const summary = ref(null)
  const selectedFundId = ref(null)
  const selectedAccountId = ref(null)
  const loading = ref(false)
  const error = ref(null)

  const totalPoolBalance = computed(() =>
    accounts.value
      .filter(a => a.isExternal !== true)
      .reduce((sum, a) => sum + parseFloat(a.balance || 0), 0)
  )

  const externalAccounts = computed(() =>
    accounts.value.filter(a => a.isExternal)
  )

  const externalBalance = computed(() =>
    externalAccounts.value.reduce((sum, a) => sum + parseFloat(a.balance || 0), 0)
  )

  const unassignedFund = computed(() =>
    funds.value.find(f => f.isSystemFund)
  )

  const userFunds = computed(() =>
    funds.value.filter(f => !f.isSystemFund)
  )

  // Funds a transaction can be linked to. Closed funds stay selectable (earlier-dated
  // transactions may still belong to them) but are labelled; the backend enforces the date cutoff.
  const linkableFunds = computed(() =>
    userFunds.value.map(f => ({
      ...f,
      label: f.isClosed ? `${f.name} (closed ${f.closedDate})` : f.name
    }))
  )

  async function fetchAccounts() {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.getAccounts()
      accounts.value = response.data
    } catch (e) {
      error.value = 'Failed to fetch savings accounts'
      accounts.value = []
    } finally {
      loading.value = false
    }
  }

  async function fetchFunds() {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.getFunds()
      funds.value = response.data
    } catch (e) {
      error.value = 'Failed to fetch savings funds'
      funds.value = []
    } finally {
      loading.value = false
    }
  }

  async function updateEvent(id, data) {
    loading.value = true
    error.value = null
    try {
      await savingsApi.updateEvent(id, data)
      await fetchFunds()
      if (selectedFundId.value) await fetchEventsForFund(selectedFundId.value)
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to update event'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function deleteEvent(id) {
    loading.value = true
    error.value = null
    try {
      await savingsApi.deleteEvent(id)
      await fetchFunds()
      if (selectedFundId.value) await fetchEventsForFund(selectedFundId.value)
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to delete event'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function fetchEventsForFund(fundId) {
    loading.value = true
    error.value = null
    try {
      selectedFundId.value = fundId
      const response = await savingsApi.getEventsForFund(fundId)
      events.value = response.data
    } catch (e) {
      error.value = 'Failed to fetch fund events'
      events.value = []
    } finally {
      loading.value = false
    }
  }

  async function fetchSummary() {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.getSummary()
      summary.value = response.data
    } catch (e) {
      error.value = 'Failed to fetch savings summary'
    } finally {
      loading.value = false
    }
  }

  async function createAccount(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.createAccount(data)
      accounts.value.push(response.data)
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to create account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function updateAccount(id, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.updateAccount(id, data)
      const index = accounts.value.findIndex(a => a.id === id)
      if (index !== -1) accounts.value[index] = response.data
      if (summary.value) await fetchSummary()
      return response.data
    } catch (e) {
      error.value = 'Failed to update account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function deleteAccount(id) {
    loading.value = true
    error.value = null
    try {
      await savingsApi.deleteAccount(id)
      accounts.value = accounts.value.filter(a => a.id !== id)
    } catch (e) {
      error.value = 'Failed to delete account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function createFund(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.createFund(data)
      funds.value.push(response.data)
      funds.value.sort((a, b) => a.name.localeCompare(b.name))
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to create fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function updateFund(id, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.updateFund(id, data)
      const index = funds.value.findIndex(f => f.id === id)
      if (index !== -1) funds.value[index] = response.data
      return response.data
    } catch (e) {
      error.value = 'Failed to update fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function closeFund(id, closedDate) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.closeFund(id, { closedDate })
      const index = funds.value.findIndex(f => f.id === id)
      if (index !== -1) funds.value[index] = response.data
      if (selectedFundId.value === id) await fetchEventsForFund(id)
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || e.response?.data?.error || 'Failed to close fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function deleteFund(id) {
    loading.value = true
    error.value = null
    try {
      await savingsApi.deleteFund(id)
      funds.value = funds.value.filter(f => f.id !== id)
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to delete fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function logDeposit(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.logDeposit(data)
      await fetchFunds()
      if (selectedFundId.value && (data.targetFundId === selectedFundId.value || !data.targetFundId)) {
        await fetchEventsForFund(selectedFundId.value)
      }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to log deposit'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function logWithdrawal(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.logWithdrawal(data)
      await fetchFunds()
      if (selectedFundId.value === data.fundId) {
        await fetchEventsForFund(selectedFundId.value)
      }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to log withdrawal'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function reallocate(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.reallocate(data)
      await fetchFunds()
      if (selectedFundId.value &&
          (selectedFundId.value === data.sourceFundId || selectedFundId.value === data.destinationFundId)) {
        await fetchEventsForFund(selectedFundId.value)
      }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to reallocate'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function processPayout(fundId) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.processPayout(fundId)
      await fetchFunds()
      if (selectedFundId.value === fundId) {
        await fetchEventsForFund(fundId)
      }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to process payout'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function depositToAccount(accountId, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.depositToAccount(accountId, data)
      const index = accounts.value.findIndex(a => a.id === accountId)
      if (index !== -1) accounts.value[index] = { ...accounts.value[index], balance: response.data.balanceAfter }
      if (selectedAccountId.value === accountId) {
        await fetchEventsForAccount(accountId)
      }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to log deposit'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function withdrawFromAccount(accountId, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.withdrawFromAccount(accountId, data)
      const index = accounts.value.findIndex(a => a.id === accountId)
      if (index !== -1) accounts.value[index] = { ...accounts.value[index], balance: response.data.balanceAfter }
      if (selectedAccountId.value === accountId) {
        await fetchEventsForAccount(accountId)
      }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to log withdrawal'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function updateAccountEvent(eventId, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.updateAccountEvent(eventId, data)
      const idx = accountEvents.value.findIndex(e => e.id === eventId)
      if (idx !== -1) accountEvents.value[idx] = response.data
      const accountId = response.data.accountId
      const aIdx = accounts.value.findIndex(a => a.id === accountId)
      if (aIdx !== -1) accounts.value[aIdx] = { ...accounts.value[aIdx], balance: response.data.balanceAfter }
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to update event'
      throw e
    } finally {
      loading.value = false
    }
  }

  // `knownEvent` lets callers that hold the event outside `accountEvents` (the month-grouped
  // history dialog) still get the account balance adjusted.
  async function deleteAccountEvent(eventId, knownEvent = null) {
    loading.value = true
    error.value = null
    try {
      const event = knownEvent || accountEvents.value.find(e => e.id === eventId)
      await savingsApi.deleteAccountEvent(eventId)
      accountEvents.value = accountEvents.value.filter(e => e.id !== eventId)
      if (event) {
        const aIdx = accounts.value.findIndex(a => a.id === event.accountId)
        if (aIdx !== -1) {
          const current = parseFloat(accounts.value[aIdx].balance)
          const amt = parseFloat(event.amount)
          const updated = event.eventType === 'DEPOSIT' ? current - amt : current + amt
          accounts.value[aIdx] = { ...accounts.value[aIdx], balance: updated }
        }
      }
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to delete event'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function linkTransactionToAccount(accountId, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.linkTransaction(accountId, data)
      const eventDto = response.data
      // Optimistically update the account balance in the store
      const aIdx = accounts.value.findIndex(a => a.id === accountId)
      if (aIdx !== -1) {
        accounts.value[aIdx] = { ...accounts.value[aIdx], balance: eventDto.balanceAfter }
      }
      return eventDto
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to link transaction to savings account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function unlinkTransactionEvent(eventId, accountId, amount, eventType) {
    loading.value = true
    error.value = null
    try {
      await savingsApi.deleteAccountEvent(eventId)
      // Optimistically reverse the account balance change
      const aIdx = accounts.value.findIndex(a => a.id === accountId)
      if (aIdx !== -1) {
        const current = parseFloat(accounts.value[aIdx].balance)
        const amt = parseFloat(amount)
        const updated = eventType === 'DEPOSIT' ? current - amt : current + amt
        accounts.value[aIdx] = { ...accounts.value[aIdx], balance: updated }
      }
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to unlink transaction from savings account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function linkTransactionToFund(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.linkTransactionToFund(data)
      const eventDto = response.data
      // Optimistically update the fund balance in the store
      const fIdx = funds.value.findIndex(f => f.id === data.fundId)
      if (fIdx !== -1) {
        const current = parseFloat(funds.value[fIdx].balance)
        const amt = parseFloat(data.amount || eventDto.amount)
        const updated = eventDto.eventType === 'DEPOSIT_ALLOCATED' ? current + amt : current - amt
        funds.value[fIdx] = { ...funds.value[fIdx], balance: updated }
      }
      return eventDto
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to link transaction to savings fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function bulkLinkBudgetItemToAccount(accountId, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.bulkLinkBudgetItem(accountId, data)
      // Re-fetch account to get accurate balance after bulk update
      await fetchAccounts()
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to bulk link budget item to savings account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function bulkLinkBudgetItemToFund(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.bulkLinkBudgetItemToFund(data)
      // Re-fetch funds to get accurate balance after bulk update
      await fetchFunds()
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to bulk link budget item to savings fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function bulkLinkTransactionsToAccount(accountId, data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.bulkLinkTransactions(accountId, data)
      // Re-fetch account to get accurate balance after bulk update
      await fetchAccounts()
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to bulk link transactions to savings account'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function bulkLinkTransactionsToFund(data) {
    loading.value = true
    error.value = null
    try {
      const response = await savingsApi.bulkLinkTransactionsToFund(data)
      // Re-fetch funds to get accurate balance after bulk update
      await fetchFunds()
      return response.data
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to bulk link transactions to savings fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function unlinkTransactionFromFund(eventId, fundId, amount, eventType) {
    loading.value = true
    error.value = null
    try {
      await savingsApi.deleteEvent(eventId)
      // Optimistically reverse the fund balance change
      const fIdx = funds.value.findIndex(f => f.id === fundId)
      if (fIdx !== -1) {
        const current = parseFloat(funds.value[fIdx].balance)
        const amt = parseFloat(amount)
        const updated = eventType === 'DEPOSIT_ALLOCATED' ? current - amt : current + amt
        funds.value[fIdx] = { ...funds.value[fIdx], balance: updated }
      }
    } catch (e) {
      error.value = e.response?.data?.message || 'Failed to unlink transaction from savings fund'
      throw e
    } finally {
      loading.value = false
    }
  }

  async function fetchEventsForAccount(accountId) {
    loading.value = true
    error.value = null
    try {
      selectedAccountId.value = accountId
      const response = await savingsApi.getAccountEvents(accountId)
      accountEvents.value = response.data
    } catch (e) {
      error.value = 'Failed to fetch account events'
      accountEvents.value = []
    } finally {
      loading.value = false
    }
  }

  return {
    accounts,
    funds,
    events,
    accountEvents,
    summary,
    selectedFundId,
    selectedAccountId,
    loading,
    error,
    totalPoolBalance,
    externalAccounts,
    externalBalance,
    unassignedFund,
    userFunds,
    linkableFunds,
    fetchAccounts,
    fetchFunds,
    fetchEventsForFund,
    fetchEventsForAccount,
    depositToAccount,
    withdrawFromAccount,
    updateAccountEvent,
    deleteAccountEvent,
    fetchSummary,
    createAccount,
    updateAccount,
    deleteAccount,
    createFund,
    updateFund,
    closeFund,
    deleteFund,
    logDeposit,
    logWithdrawal,
    reallocate,
    processPayout,
    updateEvent,
    deleteEvent,
    linkTransactionToAccount,
    unlinkTransactionEvent,
    linkTransactionToFund,
    unlinkTransactionFromFund,
    bulkLinkBudgetItemToAccount,
    bulkLinkBudgetItemToFund,
    bulkLinkTransactionsToAccount,
    bulkLinkTransactionsToFund
  }
})
