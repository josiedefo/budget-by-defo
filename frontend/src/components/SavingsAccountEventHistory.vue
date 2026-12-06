<template>
  <v-dialog :model-value="modelValue" max-width="760" @update:model-value="close">
    <v-card v-if="account">
      <v-card-title class="d-flex justify-space-between align-center">
        {{ account.name }} — Transaction History
        <v-btn icon variant="text" @click="close"><v-icon>mdi-close</v-icon></v-btn>
      </v-card-title>

      <!-- Toolbar: search + year filter -->
      <div class="d-flex align-center ga-3 px-4 pb-2">
        <v-text-field
          v-model="search"
          label="Search notes"
          prepend-inner-icon="mdi-magnify"
          density="compact"
          variant="outlined"
          hide-details
          clearable
        />
        <v-select
          v-model="selectedYear"
          :items="yearItems"
          label="Year"
          density="compact"
          variant="outlined"
          hide-details
          style="max-width:140px"
          :disabled="isSearching"
        />
      </div>

      <v-card-text class="history-body">
        <!-- Log form -->
        <v-expand-transition>
          <div v-if="showForm" class="mb-4">
            <div class="text-title-small mb-2">{{ logForm.type === 'DEPOSIT' ? 'Log Deposit' : 'Log Withdrawal' }}</div>
            <v-row density="compact">
              <v-col cols="12" sm="4">
                <v-text-field
                  v-model="logForm.amount"
                  label="Amount"
                  type="number"
                  prefix="$"
                  density="compact"
                  hide-details
                />
              </v-col>
              <v-col cols="12" sm="4">
                <v-text-field
                  v-model="logForm.eventDate"
                  label="Date"
                  type="date"
                  density="compact"
                  hide-details
                />
              </v-col>
              <v-col cols="12" sm="4">
                <v-text-field
                  v-model="logForm.note"
                  label="Note (optional)"
                  density="compact"
                  hide-details
                />
              </v-col>
            </v-row>
            <v-alert v-if="formError" type="error" variant="tonal" density="compact" class="mt-2">{{ formError }}</v-alert>
            <div class="d-flex gap-2 mt-2">
              <v-btn size="small" color="primary" variant="elevated" :loading="loading" :disabled="!logForm.amount || !logForm.eventDate" @click="submitLog">
                Save
              </v-btn>
              <v-btn size="small" variant="text" @click="cancelForm">Cancel</v-btn>
            </div>
          </div>
        </v-expand-transition>

        <v-alert v-if="editError" type="error" variant="tonal" density="compact" class="mb-2" closable @click:close="editError = null">
          {{ editError }}
        </v-alert>

        <div v-if="initialLoading" class="text-center py-8">
          <v-progress-circular indeterminate color="primary" />
        </div>

        <v-alert v-else-if="isSearching && !searchLoading && searchResults.length === 0" type="info" variant="tonal">
          No transactions match "{{ search.trim() }}".
        </v-alert>

        <v-alert v-else-if="!isSearching && months.length === 0" type="info" variant="tonal">
          No transactions recorded for this account{{ selectedYear ? ` in ${selectedYear}` : ' yet' }}.
        </v-alert>

        <!-- One group per month; search mode shows a single header-less group -->
        <div v-for="group in groups" :key="group.key" class="month-group">
          <div
            v-if="group.summary"
            class="month-header"
            role="button"
            tabindex="0"
            :aria-expanded="isExpanded(group.key)"
            @click="toggleMonth(group.key)"
            @keydown.enter.prevent="toggleMonth(group.key)"
            @keydown.space.prevent="toggleMonth(group.key)"
          >
            <span class="d-flex align-center">
              <v-icon size="18" class="mr-1">{{ isExpanded(group.key) ? 'mdi-chevron-down' : 'mdi-chevron-right' }}</v-icon>
              <span class="font-weight-medium">{{ formatMonth(group.key) }}</span>
            </span>
            <span class="text-caption text-medium-emphasis text-right">
              {{ group.summary.count }} {{ group.summary.count === 1 ? 'item' : 'items' }}
              <template v-if="parseFloat(group.summary.totalDeposits) > 0">
                · <span class="text-success">+${{ formatAmount(group.summary.totalDeposits) }}</span>
              </template>
              <template v-if="parseFloat(group.summary.totalWithdrawals) > 0">
                · <span class="text-error">−${{ formatAmount(group.summary.totalWithdrawals) }}</span>
              </template>
              · ends ${{ formatAmount(group.summary.endBalance) }}
            </span>
          </div>

          <template v-if="!group.summary || isExpanded(group.key)">
            <div v-if="group.loading" class="text-center py-3">
              <v-progress-circular indeterminate size="20" width="2" color="primary" />
            </div>
            <v-table v-else-if="group.events.length > 0" density="compact">
              <thead>
                <tr>
                  <th>Date</th>
                  <th>Type</th>
                  <th class="text-right" style="width:150px">Amount</th>
                  <th class="text-right" style="width:130px">Balance After</th>
                  <th style="width:200px">Note</th>
                  <th style="width:90px"></th>
                </tr>
              </thead>
              <tbody>
                <template v-for="event in group.events" :key="event.id">
                  <!-- Edit row -->
                  <tr v-if="editingEventId === event.id" :ref="el => setRowRef(el, event.id)">
                    <td>
                      <v-text-field v-model="editForm.eventDate" type="date" density="compact" hide-details style="min-width:130px" />
                    </td>
                    <td>
                      <v-chip size="x-small" :color="event.eventType === 'DEPOSIT' ? 'success' : 'error'" variant="tonal">
                        {{ event.eventType === 'DEPOSIT' ? 'Deposit' : 'Withdrawal' }}
                      </v-chip>
                    </td>
                    <td class="text-right">
                      <v-text-field v-model="editForm.amount" type="number" prefix="$" density="compact" hide-details style="min-width:100px" />
                    </td>
                    <td class="text-right text-medium-emphasis">—</td>
                    <td>
                      <v-text-field v-model="editForm.note" density="compact" hide-details placeholder="Note" />
                    </td>
                    <td>
                      <div class="action-icons">
                        <v-btn icon size="x-small" variant="text" color="primary" :loading="loading" @click="saveEdit(event.id)">
                          <v-icon size="16">mdi-check</v-icon>
                        </v-btn>
                        <v-btn icon size="x-small" variant="text" @click="cancelEdit">
                          <v-icon size="16">mdi-close</v-icon>
                        </v-btn>
                      </div>
                    </td>
                  </tr>
                  <!-- Normal row -->
                  <tr
                    v-else
                    :ref="el => setRowRef(el, event.id)"
                    :class="{ 'highlight-flash': flashingEventId === event.id }"
                  >
                    <td class="text-no-wrap">{{ formatDate(event.eventDate) }}</td>
                    <td>
                      <v-chip size="x-small" :color="event.eventType === 'DEPOSIT' ? 'success' : 'error'" variant="tonal">
                        {{ event.eventType === 'DEPOSIT' ? 'Deposit' : 'Withdrawal' }}
                      </v-chip>
                    </td>
                    <td class="text-right text-no-wrap" :class="event.eventType === 'DEPOSIT' ? 'text-success' : 'text-error'">
                      {{ event.eventType === 'DEPOSIT' ? '+' : '-' }}${{ formatAmount(event.amount) }}
                    </td>
                    <td class="text-right">${{ formatAmount(event.balanceAfter) }}</td>
                    <td class="text-medium-emphasis">{{ event.note || '—' }}</td>
                    <td>
                      <div class="action-icons">
                        <v-btn
                          v-if="event.transactionId"
                          icon
                          size="x-small"
                          variant="text"
                          color="teal"
                          title="View linked transaction"
                          @click="goToTransaction(event.transactionId)"
                        >
                          <v-icon size="16">mdi-open-in-new</v-icon>
                        </v-btn>
                        <v-btn icon size="x-small" variant="text" @click="startEdit(event)">
                          <v-icon size="16">mdi-pencil</v-icon>
                        </v-btn>
                        <v-btn icon size="x-small" variant="text" color="error" @click="confirmDelete(event)">
                          <v-icon size="16">mdi-delete</v-icon>
                        </v-btn>
                      </div>
                    </td>
                  </tr>
                </template>
              </tbody>
            </v-table>
          </template>
        </div>

        <!-- Delete confirmation -->
        <v-dialog v-model="deleteDialogOpen" max-width="400">
          <v-card>
            <v-card-title>Delete Transaction</v-card-title>
            <v-card-text>Delete this transaction? The account balance will be reversed.</v-card-text>
            <v-card-actions>
              <v-spacer />
              <v-btn @click="deleteDialogOpen = false">Cancel</v-btn>
              <v-btn color="error" variant="elevated" :loading="loading" @click="executeDelete">Delete</v-btn>
            </v-card-actions>
          </v-card>
        </v-dialog>
      </v-card-text>

      <v-card-actions>
        <v-btn v-if="!showForm" prepend-icon="mdi-plus" color="success" variant="tonal" size="small" @click="openForm('DEPOSIT')">
          Deposit
        </v-btn>
        <v-btn v-if="!showForm" prepend-icon="mdi-minus" color="error" variant="tonal" size="small" @click="openForm('WITHDRAWAL')">
          Withdrawal
        </v-btn>
        <v-spacer />
        <v-btn @click="close">Close</v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>
</template>

<script setup>
import { ref, computed, watch, nextTick, onBeforeUnmount } from 'vue'
import { storeToRefs } from 'pinia'
import { useRouter } from 'vue-router'
import { useSavingsStore } from '@/stores/savings'
import { savingsApi } from '@/services/api'

const props = defineProps({
  modelValue: Boolean,
  account: { type: Object, default: null },
  highlightEventId: { type: Number, default: null }
})
const emit = defineEmits(['update:modelValue'])

const router = useRouter()
const savingsStore = useSavingsStore()
// Shared store `loading` is only used for the save/delete buttons; list loading is local.
const { loading } = storeToRefs(savingsStore)

// ---- Month-grouped list state ----
const initialLoading = ref(false)
const months = ref([])            // month summaries, newest first
const years = ref([])             // years that have events, newest first
const selectedYear = ref(null)    // null = all years
const expanded = ref([])          // month keys (yyyy-MM) currently open
const monthEvents = ref({})       // { 'yyyy-MM': event[] }
const monthLoading = ref({})      // { 'yyyy-MM': true } while fetching

// ---- Search state ----
const search = ref('')
const searchResults = ref([])
const searchLoading = ref(false)
let searchTimer = null
let searchSeq = 0

const isSearching = computed(() => (search.value || '').trim().length > 0)
const yearItems = computed(() => [
  { title: 'All years', value: null },
  ...years.value.map(y => ({ title: String(y), value: y }))
])

const groups = computed(() => {
  if (isSearching.value) {
    return [{ key: '__search__', summary: null, events: searchResults.value, loading: searchLoading.value }]
  }
  return months.value.map(m => ({
    key: m.month,
    summary: m,
    events: monthEvents.value[m.month] || [],
    loading: !!monthLoading.value[m.month]
  }))
})

const showForm = ref(false)
const flashingEventId = ref(null)
const rowRefs = {}

function setRowRef(el, eventId) {
  if (el) rowRefs[eventId] = el
  else delete rowRefs[eventId]
}
const formError = ref(null)
const logForm = ref({ type: 'DEPOSIT', amount: '', eventDate: today(), note: '' })

const editingEventId = ref(null)
const editForm = ref({ amount: '', eventDate: '', note: '' })
const editError = ref(null)
const deleteDialogOpen = ref(false)
const deletingEvent = ref(null)

function isExpanded(key) {
  return expanded.value.includes(key)
}

async function loadMonth(key) {
  monthLoading.value = { ...monthLoading.value, [key]: true }
  try {
    const res = await savingsApi.getAccountEvents(props.account.id, { month: key })
    monthEvents.value = { ...monthEvents.value, [key]: res.data }
  } catch (e) {
    editError.value = e.response?.data?.message || 'Failed to load transactions'
  } finally {
    const next = { ...monthLoading.value }
    delete next[key]
    monthLoading.value = next
  }
}

async function toggleMonth(key) {
  if (isExpanded(key)) {
    expanded.value = expanded.value.filter(k => k !== key)
    return
  }
  expanded.value = [...expanded.value, key]
  if (!monthEvents.value[key]) await loadMonth(key)
}

async function loadMonths() {
  const res = await savingsApi.getAccountEventMonths(
    props.account.id,
    selectedYear.value ? { year: selectedYear.value } : undefined
  )
  months.value = res.data.months
  years.value = res.data.years
}

// Reload summaries plus every open month (and search results) after a mutation: editing or
// deleting one event shifts the running balance of every later event.
async function refresh() {
  await loadMonths()
  const valid = new Set(months.value.map(m => m.month))
  expanded.value = expanded.value.filter(k => valid.has(k))
  // Drop cached months that are collapsed so they refetch fresh balances when reopened.
  for (const k of Object.keys(monthEvents.value)) {
    if (!expanded.value.includes(k)) delete monthEvents.value[k]
  }
  await Promise.all(expanded.value.map(loadMonth))
  if (isSearching.value) await runSearch()
}

async function resetAndLoad(highlightMonth = null) {
  monthEvents.value = {}
  expanded.value = []
  await loadMonths()
  const first = highlightMonth && months.value.some(m => m.month === highlightMonth)
    ? highlightMonth
    : months.value[0]?.month
  if (first) {
    expanded.value = [first]
    await loadMonth(first)
  }
}

async function open() {
  initialLoading.value = true
  try {
    selectedYear.value = null
    search.value = ''
    let highlightMonth = null
    if (props.highlightEventId) {
      // Month isn't known up front; one full fetch is fine for this rare deep-link case.
      const all = await savingsApi.getAccountEvents(props.account.id)
      const target = all.data.find(e => e.id === props.highlightEventId)
      highlightMonth = target ? target.eventDate.slice(0, 7) : null
    }
    await resetAndLoad(highlightMonth)
    if (props.highlightEventId) {
      await nextTick()
      flashingEventId.value = props.highlightEventId
      rowRefs[props.highlightEventId]?.scrollIntoView({ block: 'center', behavior: 'smooth' })
      setTimeout(() => { flashingEventId.value = null }, 1800)
    }
  } catch (e) {
    editError.value = e.response?.data?.message || 'Failed to load transaction history'
  } finally {
    initialLoading.value = false
  }
}

watch(() => props.modelValue, (isOpen) => {
  if (isOpen && props.account?.id) {
    open()
  }
  if (!isOpen) {
    cancelForm()
    cancelEdit()
    flashingEventId.value = null
    clearTimeout(searchTimer)
  }
})

watch(selectedYear, async () => {
  if (!props.modelValue || initialLoading.value) return
  try {
    await resetAndLoad()
  } catch (e) {
    editError.value = e.response?.data?.message || 'Failed to load transactions'
  }
})

async function runSearch() {
  const q = search.value.trim()
  const seq = ++searchSeq
  searchLoading.value = true
  try {
    const res = await savingsApi.getAccountEvents(props.account.id, { q })
    if (seq === searchSeq) searchResults.value = res.data
  } catch (e) {
    if (seq === searchSeq) editError.value = e.response?.data?.message || 'Search failed'
  } finally {
    if (seq === searchSeq) searchLoading.value = false
  }
}

watch(search, () => {
  clearTimeout(searchTimer)
  cancelEdit()
  if (!isSearching.value) {
    searchSeq++
    searchResults.value = []
    searchLoading.value = false
    return
  }
  searchLoading.value = true
  searchTimer = setTimeout(runSearch, 300)
})

onBeforeUnmount(() => clearTimeout(searchTimer))

function today() {
  return new Date().toISOString().slice(0, 10)
}

function openForm(type) {
  logForm.value = { type, amount: '', eventDate: today(), note: '' }
  formError.value = null
  showForm.value = true
}

function cancelForm() {
  showForm.value = false
  formError.value = null
}

async function submitLog() {
  formError.value = null
  const payload = {
    amount: parseFloat(logForm.value.amount),
    eventDate: logForm.value.eventDate,
    note: logForm.value.note || null
  }
  try {
    if (logForm.value.type === 'DEPOSIT') {
      await savingsStore.depositToAccount(props.account.id, payload)
    } else {
      await savingsStore.withdrawFromAccount(props.account.id, payload)
    }
    showForm.value = false
  } catch (e) {
    formError.value = e.response?.data?.message || 'Failed to save transaction'
    return
  }
  // A new month may now exist; make sure the one just logged into is open.
  const key = payload.eventDate.slice(0, 7)
  await refresh()
  if (!isSearching.value && months.value.some(m => m.month === key) && !isExpanded(key)) {
    await toggleMonth(key)
  }
}

function startEdit(event) {
  editingEventId.value = event.id
  editForm.value = { amount: event.amount, eventDate: event.eventDate, note: event.note || '' }
  editError.value = null
  showForm.value = false
}

function cancelEdit() {
  editingEventId.value = null
  editError.value = null
}

async function saveEdit(id) {
  editError.value = null
  try {
    await savingsStore.updateAccountEvent(id, {
      amount: parseFloat(editForm.value.amount),
      eventDate: editForm.value.eventDate,
      note: editForm.value.note || null
    })
    editingEventId.value = null
  } catch (e) {
    editError.value = e.response?.data?.message || savingsStore.error || 'Failed to update event'
    return
  }
  await refresh()
}

function confirmDelete(event) {
  deletingEvent.value = event
  deleteDialogOpen.value = true
}

async function executeDelete() {
  try {
    await savingsStore.deleteAccountEvent(deletingEvent.value.id, deletingEvent.value)
    deleteDialogOpen.value = false
    deletingEvent.value = null
  } catch {
    return
  }
  await refresh()
}

function goToTransaction(id) {
  close()
  router.push({ name: 'transactions', query: { transactionId: id } })
}

function close() {
  emit('update:modelValue', false)
}

function formatAmount(val) {
  return parseFloat(val || 0).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  return new Date(dateStr + 'T00:00:00').toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' })
}

function formatMonth(key) {
  return new Date(key + '-01T00:00:00').toLocaleDateString('en-US', { month: 'long', year: 'numeric' })
}
</script>

<style scoped>
.history-body {
  max-height: 60vh;
  overflow-y: auto;
}

.month-group + .month-group {
  margin-top: 4px;
}

.month-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 8px 12px;
  border-radius: 6px;
  background: rgba(var(--v-theme-on-surface), 0.05);
  cursor: pointer;
  user-select: none;
}

.month-header:hover,
.month-header:focus-visible {
  background: rgba(var(--v-theme-on-surface), 0.1);
  outline: none;
}

.action-icons {
  display: flex;
  align-items: center;
  gap: 2px;
}

@keyframes flash-highlight {
  0%   { background-color: rgba(0, 150, 136, 0.35); }
  70%  { background-color: rgba(0, 150, 136, 0.2); }
  100% { background-color: transparent; }
}

.highlight-flash {
  animation: flash-highlight 1.8s ease-out forwards;
}
</style>
