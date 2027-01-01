<template>
  <!-- Not persistent: the X, Escape, a click outside and Back all ask to close, and requestClose decides.
       Back is handled by the guard below, so no overlay here lets Vuetify handle it as well -->
  <v-dialog
    :model-value="modelValue"
    max-width="560"
    :fullscreen="width < 600"
    scrollable
    :close-on-back="false"
    @update:model-value="value => value || requestClose()"
  >
    <v-card>
      <div class="d-flex align-center ga-2 pa-2">
        <v-btn
          icon="mdi-close"
          variant="text"
          size="small"
          aria-label="Close"
          :disabled="saving || busy"
          @click="requestClose"
        ></v-btn>
        <h2 class="title text-title-large">Values {{ year }}</h2>
        <v-btn ref="saveButton" color="primary" variant="flat" :loading="saving" :disabled="!canSave" @click="save">
          Save
        </v-btn>
      </div>

      <div v-if="data" class="d-flex flex-column ga-3 px-4 pb-2">
        <div>
          <v-btn-toggle
            v-model="activeTab"
            mandatory
            variant="outlined"
            divided
            density="comfortable"
            role="group"
            aria-label="Date of the values"
            :disabled="saving"
          >
            <v-btn v-for="button in dateButtons" :key="button.value" :value="button.value"
              :aria-label="button.changed ? `${button.label}, changed` : undefined">
              {{ button.label }}
              <v-icon v-if="button.changed" aria-hidden="true">mdi-circle-small</v-icon>
            </v-btn>
          </v-btn-toggle>
        </div>
        <v-text-field
          v-if="activeTab === 'other'"
          v-model="otherDate"
          type="date"
          label="Date"
          min="1900-01-01"
          :max="data.today"
          density="compact"
          variant="outlined"
          hide-details
          :disabled="saving"
        ></v-text-field>
      </div>

      <div v-if="message" class="px-4 pb-2">
        <v-alert type="error" variant="tonal" density="compact">
          <span class="text-high-emphasis">{{ message }}</span>
        </v-alert>
      </div>

      <v-card-text class="px-4">
        <div v-if="loading" class="d-flex justify-center pa-4">
          <v-progress-circular indeterminate color="primary" aria-label="Loading values"></v-progress-circular>
        </div>

        <v-alert v-else-if="loadFailed" type="error" variant="tonal">
          <div class="text-high-emphasis">
            Unable to load the values.
            <div class="mt-2">
              <v-btn variant="outlined" size="small" @click="load()">Try again</v-btn>
            </div>
          </div>
        </v-alert>

        <div v-else-if="data && dateKey" ref="list" class="d-flex flex-column ga-4">
          <div v-for="group in groups" :key="group.title" class="d-flex flex-column ga-3">
            <h3 class="text-title-small">{{ group.title }}</h3>

            <div v-if="group.savings != null" class="savings-row">
              <span>Savings accounts</span>
              <span class="money">{{ formatCurrency(group.savings) }}</span>
            </div>

            <div v-for="item in group.items" :key="item.id" class="item" :data-item="item.id">
              <span class="item-name">{{ item.name }}</span>
              <v-text-field
                class="item-field"
                type="text"
                inputmode="decimal"
                prefix="$"
                variant="outlined"
                density="compact"
                persistent-placeholder
                persistent-hint
                hide-details="auto"
                :aria-label="`${item.name}, value on ${dateLabel}`"
                :model-value="textFor(item)"
                :hint="lastValueLine(item)"
                :error-messages="errorFor(item)"
                :disabled="saving"
                @update:model-value="text => setText(item, text)"
                @blur="tidy(item)"
                @keydown.enter.prevent="focusNext"
              ></v-text-field>
              <v-menu
                :model-value="openMenu === item.id"
                :close-on-back="false"
                @update:model-value="value => setMenu(item, value)"
              >
                <template #activator="{ props: menuProps }">
                  <v-btn
                    v-bind="menuProps"
                    class="item-menu"
                    icon="mdi-dots-vertical"
                    variant="text"
                    size="small"
                    :aria-label="`Options for ${item.name}`"
                    :disabled="saving || busy"
                  ></v-btn>
                </template>
                <v-list>
                  <v-list-item title="Edit" @click="openItemDialog(item)"></v-list-item>
                  <v-list-item :title="lastValueAction(item)" @click="setText(item, '0')"></v-list-item>
                  <v-list-item title="Delete" @click="deleting = item"></v-list-item>
                </v-list>
              </v-menu>
            </div>
          </div>

          <div class="d-flex flex-column align-start ga-2">
            <v-btn
              v-for="name in data.suggestions"
              :key="name"
              class="suggestion"
              variant="tonal"
              prepend-icon="mdi-plus"
              :aria-label="`Add ${name}`"
              :disabled="saving || busy"
              @click="addSuggestion(name)"
            >
              {{ name }}
            </v-btn>
            <v-btn
              ref="addButton"
              variant="text"
              prepend-icon="mdi-plus"
              :disabled="saving || busy"
              @click="openItemDialog(null)"
            >
              Add item
            </v-btn>
          </div>
        </div>
      </v-card-text>

      <NetWorthItemDialog
        ref="itemDialog"
        v-model="itemDialogOpen"
        :item="editedItem"
        @saved="itemSaved"
        @missing="itemMissing"
      />

      <v-dialog
        :model-value="deleting != null"
        max-width="420"
        :close-on-back="false"
        @update:model-value="value => value || (deleting = null)"
      >
        <v-card>
          <v-card-title tag="h2" class="question">Delete {{ deleting?.name }} and all its values?</v-card-title>
          <v-card-actions>
            <v-spacer></v-spacer>
            <v-btn @click="deleting = null">Cancel</v-btn>
            <v-btn @click="confirmDelete">Delete</v-btn>
          </v-card-actions>
        </v-card>
      </v-dialog>

      <v-dialog v-model="confirmingDiscard" max-width="420" :close-on-back="false">
        <v-card>
          <v-card-title tag="h2" class="question">Discard changes?</v-card-title>
          <v-card-actions>
            <v-spacer></v-spacer>
            <v-btn @click="confirmingDiscard = false">Keep editing</v-btn>
            <v-btn @click="close(false)">Discard</v-btn>
          </v-card-actions>
        </v-card>
      </v-dialog>
    </v-card>
  </v-dialog>
</template>

<script setup>
import { ref, computed, watch, nextTick, inject, onBeforeUnmount } from 'vue'
import { routerKey } from 'vue-router'
import { getActivePinia } from 'pinia'
import { useDisplay } from 'vuetify'
import { netWorthApi } from '@/services/api'
import { useAuthStore } from '@/stores/auth'
import NetWorthItemDialog from '@/components/NetWorthItemDialog.vue'

const props = defineProps({
  modelValue: { type: Boolean, required: true },
  year: { type: Number, required: true },
  date: { type: String, default: null }, // the date to open on: Jan 1 or the report's end date
  itemId: { type: Number, default: null }, // the item whose field gets the focus
  savings: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'changed', 'closed'])

const AMOUNT = /^(\d{1,3}(,\d{3})+|\d+)(\.\d{0,2})?$/
const AMOUNT_MESSAGE = 'Enter an amount like 1,250.00'

const { width } = useDisplay()

const data = ref(null)
const loading = ref(false)
const loadFailed = ref(false)
const tab = ref('end')
const otherDate = ref('')
// Typed text of every date until it is saved or discarded: { storedDate: { sent, texts: { itemId: text } } }
const drafts = ref({})
const checked = ref({}) // fields whose error is shown, by "storedDate:itemId"
const saving = ref(false)
const busy = ref(false) // an item is being added or deleted
const message = ref('')
const itemDialogOpen = ref(false)
const editedItem = ref(null)
const deleting = ref(null)
const confirmingDiscard = ref(false)
const openMenu = ref(null) // the item whose menu is open
const itemDialog = ref(null)
const list = ref(null)
const saveButton = ref(null)
const addButton = ref(null)
let itemsChanged = false
let latestRequest = 0

/** January 1 is stored as December 31 of the year before. */
function storedDate(date) {
  return date.endsWith('-01-01') ? `${Number(date.slice(0, 4)) - 1}-12-31` : date
}

const startKey = computed(() => `${props.year - 1}-12-31`)

/** "Today" is the server's date. */
const endDate = computed(() => {
  const today = data.value?.today
  if (!today) return null
  return props.year < Number(today.slice(0, 4)) ? `${props.year}-12-31` : today
})

const endKey = computed(() => endDate.value && storedDate(endDate.value))

// On January 1 there is no separate "Today" button
const activeTab = computed({
  get: () => tab.value === 'end' && endKey.value === startKey.value ? 'start' : tab.value,
  set: value => { tab.value = value }
})

const validOtherDate = computed(() => /^\d{4}-\d{2}-\d{2}$/.test(otherDate.value)
  && otherDate.value >= '1900-01-01' && otherDate.value <= data.value?.today)

/** The stored date of the values on screen, or null until another date is chosen. */
const dateKey = computed(() => {
  if (activeTab.value === 'start') return startKey.value
  if (activeTab.value === 'end') return endKey.value
  return validOtherDate.value ? storedDate(otherDate.value) : null
})

/** The same date as it is sent to the server. */
const sentDate = computed(() => {
  if (activeTab.value === 'start') return `${props.year}-01-01`
  if (activeTab.value === 'end') return endDate.value
  return otherDate.value
})

const endLabel = computed(() => endDate.value?.endsWith('-12-31') ? 'Dec 31' : 'Today')

const dateLabel = computed(() => {
  if (activeTab.value === 'start') return 'Jan 1'
  if (activeTab.value === 'end') return endLabel.value
  return shortDate(dateKey.value)
})

function storedAmount(item, key) {
  return item.values.find(v => v.date === key)?.amount ?? null
}

function earlierValue(item, key) {
  return item.values.filter(v => v.date < key).at(-1) ?? null
}

function parseAmount(text) {
  const bare = text.trim().replace(/^\$/, '').trim()
  return AMOUNT.test(bare) ? Number(bare.replace(/,/g, '')) : null
}

/** How the typed text differs from the stored value, or null when it does not. */
function difference(item, key, text) {
  const stored = storedAmount(item, key)
  if (text.trim() === '') {
    return stored == null ? null : { amount: null, valid: true }
  }
  const amount = parseAmount(text)
  if (amount == null) return { valid: false }
  return amount === stored ? null : { amount, valid: true }
}

const changes = computed(() => {
  if (!data.value) return []
  return Object.entries(drafts.value).flatMap(([key, draft]) =>
    data.value.items.flatMap(item => {
      const text = draft.texts[item.id]
      const change = text === undefined ? null : difference(item, key, text)
      return change ? [{ key, itemId: item.id, sent: draft.sent, ...change }] : []
    }))
})

const canSave = computed(() => !loading.value && !loadFailed.value && !busy.value && changes.value.length > 0)

const dateButtons = computed(() => {
  const changed = new Set(changes.value.map(c => c.key))
  const buttons = [{ value: 'start', label: 'Jan 1', changed: changed.has(startKey.value) }]
  if (endKey.value !== startKey.value) {
    buttons.push({ value: 'end', label: endLabel.value, changed: changed.has(endKey.value) })
  }
  buttons.push({
    value: 'other',
    label: 'Other date',
    changed: [...changed].some(key => key !== startKey.value && key !== endKey.value)
  })
  return buttons
})

const groups = computed(() => {
  const savings = !props.savings || activeTab.value === 'other'
    ? null
    : activeTab.value === 'start' ? props.savings.start : props.savings.end
  return [
    { title: 'Own', savings, items: data.value.items.filter(i => !i.owed) },
    { title: 'Owe', savings: null, items: data.value.items.filter(i => i.owed) }
  ].filter(group => group.savings != null || group.items.length > 0)
})

function textFor(item) {
  const typed = drafts.value[dateKey.value]?.texts[item.id]
  if (typed !== undefined) return typed
  const stored = storedAmount(item, dateKey.value)
  return stored == null ? '' : formatNumber(stored)
}

function setText(item, text) {
  const key = dateKey.value
  drafts.value[key] ??= { sent: sentDate.value, texts: {} }
  drafts.value[key].texts[item.id] = text ?? ''
  delete checked.value[`${key}:${item.id}`]
}

/** On leaving a field: shows thousands separators, or the field error. */
function tidy(item) {
  const key = dateKey.value
  const text = drafts.value[key]?.texts[item.id]
  if (text === undefined) return
  const change = difference(item, key, text)
  if (!change) {
    delete drafts.value[key].texts[item.id]
  } else if (!change.valid) {
    checked.value[`${key}:${item.id}`] = true
  } else if (change.amount != null) {
    const [whole, decimals] = text.replace(/[$,\s]/g, '').split('.')
    const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
    drafts.value[key].texts[item.id] = decimals === undefined ? grouped : `${grouped}.${decimals}`
  }
}

function errorFor(item) {
  return checked.value[`${dateKey.value}:${item.id}`] ? AMOUNT_MESSAGE : ''
}

/** Below an empty field: the item's last value before the date. */
function lastValueLine(item) {
  if (textFor(item) !== '' || storedAmount(item, dateKey.value) != null) return ''
  const last = earlierValue(item, dateKey.value)
  return last ? `${formatCurrency(last.amount)}, ${shortDate(last.date)}` : ''
}

function lastValueAction(item) {
  if (!earlierValue(item, dateKey.value)) return "Didn't have it"
  return item.owed ? 'Paid off' : 'Sold'
}

function focusField(itemId) {
  list.value?.querySelector(`[data-item="${itemId}"] input`)?.focus()
}

function focusNext(event) {
  const inputs = [...list.value.querySelectorAll('[data-item] input')]
  const next = inputs[inputs.indexOf(event.target) + 1]
  if (next) {
    next.focus()
  } else {
    saveButton.value.$el.focus()
  }
}

/** Loads the list. A quiet load keeps the list on screen meanwhile. */
async function load({ quiet = false } = {}) {
  const request = ++latestRequest
  loading.value = !quiet
  loadFailed.value = false
  try {
    const response = await netWorthApi.getAll()
    if (request !== latestRequest) return
    data.value = response.data
    forgetDeletedItems()
  } catch (e) {
    if (request !== latestRequest) return
    loadFailed.value = true
  }
  loading.value = false
}

function forgetDeletedItems() {
  const ids = new Set(data.value.items.map(i => String(i.id)))
  for (const draft of Object.values(drafts.value)) {
    for (const id of Object.keys(draft.texts)) {
      if (!ids.has(id)) delete draft.texts[id]
    }
  }
}

async function start() {
  data.value = null
  drafts.value = {}
  checked.value = {}
  otherDate.value = ''
  tab.value = props.date && storedDate(props.date) === startKey.value ? 'start' : 'end'
  saving.value = false
  busy.value = false
  message.value = ''
  itemDialogOpen.value = false
  deleting.value = null
  confirmingDiscard.value = false
  openMenu.value = null
  itemsChanged = false
  await load()
  if (props.itemId != null) {
    await nextTick()
    focusField(props.itemId)
  }
}

watch(() => props.modelValue, isOpen => {
  if (isOpen) start()
}, { immediate: true })

function showDate(key) {
  if (key === startKey.value) {
    tab.value = 'start'
  } else if (key === endKey.value) {
    tab.value = 'end'
  } else {
    otherDate.value = drafts.value[key].sent
    tab.value = 'other'
  }
}

async function save() {
  if (saving.value || !canSave.value) return
  message.value = ''

  const invalid = changes.value.filter(c => !c.valid)
  if (invalid.length > 0) {
    for (const change of invalid) checked.value[`${change.key}:${change.itemId}`] = true
    const first = invalid.find(c => c.key === dateKey.value) ?? invalid[0]
    showDate(first.key)
    await nextTick()
    focusField(first.itemId)
    return
  }

  saving.value = true
  try {
    await netWorthApi.saveValues({
      values: changes.value.map(c => ({ itemId: c.itemId, date: c.sent, amount: c.amount }))
    })
    close(true)
  } catch (e) {
    if (e.response?.status === 404) {
      await itemMissing()
    } else {
      message.value = failureMessage(e)
    }
  }
  saving.value = false
}

function failureMessage(error) {
  return (error.response?.status === 400 && error.response.data?.message) || 'Not saved. Try again.'
}

/** Someone else deleted an item: show the current list and keep what was typed for the others. */
async function itemMissing() {
  message.value = 'Not saved. An item was deleted.'
  itemsChanged = true
  await load({ quiet: true })
}

function setMenu(item, isOpen) {
  if (isOpen) {
    openMenu.value = item.id
  } else if (openMenu.value === item.id) {
    openMenu.value = null
  }
}

function openItemDialog(item) {
  editedItem.value = item
  itemDialogOpen.value = true
}

async function itemSaved(saved) {
  const added = editedItem.value == null
  itemsChanged = true
  message.value = ''
  await load({ quiet: true })
  await nextTick()
  if (added) {
    focusField(saved.id)
  } else {
    list.value?.querySelector(`[data-item="${saved.id}"] .item-menu`)?.focus()
  }
}

async function addSuggestion(name) {
  busy.value = true
  message.value = ''
  try {
    const response = await netWorthApi.addItem({ name, owed: false })
    itemsChanged = true
    await load({ quiet: true })
    await nextTick()
    focusField(response.data.id)
  } catch (e) {
    message.value = failureMessage(e)
  }
  busy.value = false
}

async function confirmDelete() {
  const item = deleting.value
  deleting.value = null
  if (!item) return
  busy.value = true
  message.value = ''
  try {
    await netWorthApi.deleteItem(item.id)
    itemsChanged = true
    await load({ quiet: true })
    busy.value = false
    await nextTick()
    addButton.value?.$el.focus()
  } catch (e) {
    if (e.response?.status === 404) {
      await itemMissing()
    } else {
      message.value = failureMessage(e)
    }
    busy.value = false
  }
}

function requestClose() {
  if (saving.value || busy.value) return
  if (changes.value.length > 0) {
    confirmingDiscard.value = true
  } else {
    close(false)
  }
}

/** The browser's Back button closes what is on top. */
function back() {
  if (saving.value) return
  if (openMenu.value != null) {
    openMenu.value = null
  } else if (itemDialogOpen.value) {
    itemDialog.value.cancel()
  } else if (deleting.value) {
    deleting.value = null
  } else if (confirmingDiscard.value) {
    confirmingDiscard.value = false
  } else {
    requestClose()
  }
}

// While the dialog is open a navigation can only be Back or Forward, and neither may leave the page. Vuetify's
// own handling will not do: it ignores Back to the first entry of a page load, which the router marks "replaced".
const router = inject(routerKey, null)
let removeGuard = null

function stopGuarding() {
  removeGuard?.()
  removeGuard = null
}

watch(() => props.modelValue, isOpen => {
  stopGuarding()
  if (isOpen) {
    removeGuard = router?.beforeEach(() => {
      back()
      return false
    })
  }
}, { immediate: true })

// Back to another page load is out of the router's reach, so the browser asks while there are changes
function warnBeforeLeaving(event) {
  // Signing in again leaves the page too, and what was typed is lost then by design
  if (getActivePinia() && useAuthStore().expired) return
  event.preventDefault()
  event.returnValue = ''
}

watch(() => props.modelValue && changes.value.length > 0, unsaved => {
  if (unsaved) {
    window.addEventListener('beforeunload', warnBeforeLeaving)
  } else {
    window.removeEventListener('beforeunload', warnBeforeLeaving)
  }
}, { immediate: true })

onBeforeUnmount(() => {
  stopGuarding()
  window.removeEventListener('beforeunload', warnBeforeLeaving)
})

function close(saved) {
  latestRequest++
  openMenu.value = null
  confirmingDiscard.value = false
  emit('update:modelValue', false)
  if (saved || itemsChanged) emit('changed')
  emit('closed', saved)
}

/** "Jan 1" for the start of the report year, "Jul 3" within it, "Jul 3, 2025" otherwise. */
function shortDate(date) {
  if (date === startKey.value) return 'Jan 1'
  const [y, m, d] = date.split('-').map(Number)
  const options = { month: 'short', day: 'numeric' }
  if (y !== props.year) options.year = 'numeric'
  return new Date(y, m - 1, d).toLocaleDateString('en-US', options)
}

function formatNumber(value) {
  return new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(value)
}

function formatCurrency(value) {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(value || 0)
}
</script>

<style scoped>
/* Unlayered, so these beat Vuetify's spacing classes: space goes on the wrappers instead */
h2,
h3 {
  margin: 0;
  white-space: normal;
}

.title {
  flex: 1 1 auto;
  min-width: 0;
}

.question,
.item-name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.money {
  white-space: nowrap;
}

.savings-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  column-gap: 16px;
}

.item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 240px) auto;
  grid-template-areas: 'name field menu';
  align-items: start;
  column-gap: 8px;
}

.item-name {
  grid-area: name;
  padding-top: 8px;
}

.item-field {
  grid-area: field;
}

.item-menu {
  grid-area: menu;
}

.suggestion {
  max-width: 100%;
  height: auto;
  min-height: 36px;
}

.suggestion :deep(.v-btn__content) {
  min-width: 0;
  white-space: normal;
  overflow-wrap: anywhere;
}

.item-field :deep(.v-input__details) {
  padding-inline: 0;
}

/* Vuetify's faded messages have too little contrast on white */
.item-field :deep(.v-messages) {
  opacity: 1;
}

/* The theme's red has too little contrast on white */
.item-field.v-input--error :deep(.v-messages) {
  color: #c62828;
  opacity: 1;
}

@media (max-width: 599.98px) {
  .item {
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas:
      'name name'
      'field menu';
  }

  .item-name {
    padding-top: 0;
  }
}
</style>
