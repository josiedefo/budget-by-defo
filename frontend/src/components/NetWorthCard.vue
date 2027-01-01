<template>
  <v-card class="mb-4">
    <div class="card-head d-flex flex-wrap align-center justify-space-between ga-2 pr-4">
      <v-card-title tag="h2">Net worth</v-card-title>
      <v-btn ref="action" variant="outlined" size="small" class="ml-4" @click="edit(netWorth.endDate)">
        {{ netWorth.end == null ? 'Add values' : 'Update values' }}
      </v-btn>
    </div>

    <v-card-text v-if="hasContent" class="d-flex flex-column ga-3">
      <!-- Nothing entered: the savings accounts alone -->
      <div v-if="netWorth.end == null && netWorth.savings">
        <h3 class="text-title-medium">Savings accounts</h3>
        <div class="summary-row">
          <span>Jan 1</span>
          <span class="amount money">{{ formatCurrency(netWorth.savings.start) }}</span>
        </div>
        <div class="summary-row">
          <span>{{ endLabel }}</span>
          <span class="amount money">{{ formatCurrency(netWorth.savings.end) }}</span>
        </div>
        <div class="summary-row">
          <span>Change</span>
          <span class="amount money">{{ formatSigned(netWorth.savings.change) }}</span>
        </div>
      </div>

      <div v-if="netWorth.end != null">
        <template v-if="netWorth.start != null">
          <div class="summary-row total font-weight-bold">
            <span>Jan 1</span>
            <span class="amount money">{{ formatCurrency(netWorth.start) }}</span>
          </div>
          <div v-for="change in changes" :key="change.key" class="summary-row change-row">
            <span class="name pl-4">{{ change.name }}</span>
            <span class="amount money">{{ formatSigned(change.amount) }}</span>
            <span class="bar pl-4" aria-hidden="true">
              <v-progress-linear
                :model-value="barWidth(change.amount)"
                :color="change.amount > 0 ? 'success' : 'error'"
                height="8"
                rounded
              ></v-progress-linear>
            </span>
          </div>
        </template>
        <div class="summary-row total font-weight-bold">
          <span>{{ endLabel }}</span>
          <span class="amount money">{{ formatCurrency(netWorth.end) }}</span>
        </div>
        <div v-if="netWorth.start != null" class="summary-row total font-weight-bold">
          <span>Change</span>
          <span class="amount money">{{ formatSigned(netWorth.change) }}</span>
        </div>
      </div>

      <div v-if="missingLines.length > 0" class="d-flex flex-column ga-1">
        <div v-for="line in missingLines" :key="line.key" class="missing-line">
          <span class="name">{{ line.text }}</span>
          <span class="missing-actions">
            <v-btn variant="text" size="small" :aria-label="line.addName" @click="edit(line.date, line.itemId)">
              Add
            </v-btn>
            <v-btn
              v-if="line.item"
              variant="text"
              size="small"
              :loading="saving"
              :disabled="saving"
              :aria-label="`Didn't have ${line.item.name} on Jan 1`"
              @click="didNotHave(line.item)"
            >
              Didn't have it
            </v-btn>
          </span>
        </div>
        <v-alert v-if="saveFailed" type="error" variant="tonal" density="compact">
          <span class="text-high-emphasis">Not saved. Try again.</span>
        </v-alert>
      </div>

      <div v-if="netWorth.start != null && notUpdated > 0">{{ notUpdated }} not updated this year</div>

      <div v-if="netWorth.end != null">
        <button
          type="button"
          class="disclosure"
          :aria-expanded="showAll ? 'true' : 'false'"
          aria-controls="report-all-values"
          @click="showAll = !showAll"
        >
          <v-icon size="small" aria-hidden="true">{{ showAll ? 'mdi-chevron-down' : 'mdi-chevron-right' }}</v-icon>
          All values
        </button>
        <div v-show="showAll" id="report-all-values" class="values" role="table" aria-label="All values">
          <div class="values-row values-head" role="row">
            <span role="columnheader"><span class="d-sr-only">Name</span></span>
            <span role="columnheader" class="number">Jan 1</span>
            <span role="columnheader" class="number">{{ endLabel }}</span>
            <span role="columnheader" class="number">Change</span>
          </div>
          <div v-for="row in valueRows" :key="row.key" class="values-row" :class="{ 'net-row': row.net }" role="row">
            <span class="name" role="rowheader">{{ row.name }}</span>
            <span v-for="cell in row.cells" :key="cell.column" class="number" role="cell">
              <span class="cell-label" aria-hidden="true">{{ cell.column }}</span>
              <span class="cell-value">
                <span class="money">{{ cell.text }}</span>
                <span v-if="cell.date" class="cell-date text-body-small text-medium-emphasis">{{ cell.date }}</span>
              </span>
            </span>
          </div>
        </div>
      </div>
    </v-card-text>
  </v-card>
</template>

<script setup>
import { ref, computed, watch, nextTick } from 'vue'
import { netWorthApi } from '@/services/api'

const props = defineProps({
  netWorth: { type: Object, required: true },
  year: { type: Number, required: true }
})
const emit = defineEmits(['edit', 'changed'])

const action = ref(null)
const showAll = ref(false)
const saving = ref(false)
const saveFailed = ref(false)

// New figures may hold the value that could not be saved here
watch(() => props.netWorth, () => { saveFailed.value = false })

defineExpose({ focusAction })

function focusAction() {
  action.value?.$el.focus()
}

const endLabel = computed(() => props.netWorth.endDate.endsWith('-12-31') ? 'Dec 31' : 'Today')

// On January 1 a value entered today is stored as December 31 of the year before
const endStoredDate = computed(() =>
  props.netWorth.endDate.endsWith('-01-01') ? props.netWorth.startDate : props.netWorth.endDate)

function edit(date, itemId = null) {
  emit('edit', { date, itemId })
}

/** Every row that moved net worth, the largest first. */
const changes = computed(() => {
  const rows = props.netWorth.items
    .filter(item => item.change != null && item.change !== 0)
    .map(item => ({ key: item.id, name: changeName(item), amount: item.change }))
  const savings = props.netWorth.savings
  if (savings && savings.change !== 0) {
    rows.push({ key: 'savings', name: 'Savings accounts', amount: savings.change })
  }
  return rows.sort((a, b) => Math.abs(b.amount) - Math.abs(a.amount)
    || a.name.localeCompare(b.name, 'en-US', { sensitivity: 'base' }))
})

function changeName(item) {
  if (!item.owed) return item.name
  if (item.end === 0) return `${item.name} paid off`
  return `${item.name} ${item.end < item.start ? 'paid down' : 'higher'}`
}

const largestChange = computed(() => Math.max(0, ...changes.value.map(c => Math.abs(c.amount))))

function barWidth(amount) {
  return (Math.abs(amount) / largestChange.value) * 100
}

const missingLines = computed(() => {
  const { items, end, startDate, endDate } = props.netWorth
  const lines = []
  const withoutStart = end == null ? [] : items.filter(i => i.end != null && i.start == null)
  const withoutValue = items.filter(i => i.end == null)

  if (withoutStart.length === 1) {
    const item = withoutStart[0]
    lines.push({ key: 'start', text: `${item.name}: no Jan 1 value`, date: startDate, itemId: item.id, item,
      addName: `Add Jan 1 value for ${item.name}` })
  } else if (withoutStart.length > 1) {
    lines.push({ key: 'start', text: `${withoutStart.length} without a Jan 1 value`, date: startDate,
      itemId: withoutStart[0].id, addName: 'Add missing Jan 1 values' })
  }
  if (withoutValue.length === 1) {
    const item = withoutValue[0]
    lines.push({ key: 'value', text: `${item.name}: no value`, date: endDate, itemId: item.id,
      addName: `Add value for ${item.name}` })
  } else if (withoutValue.length > 1) {
    lines.push({ key: 'value', text: `${withoutValue.length} without a value`, date: endDate,
      itemId: withoutValue[0].id, addName: 'Add missing values' })
  }
  return lines
})

/** True when the value in force at the end is the one that was in force at the start. */
function unchanged(item) {
  return item.startValueDate != null && item.startValueDate === item.endValueDate
}

const notUpdated = computed(() => props.netWorth.items.filter(i => unchanged(i) && i.end !== 0).length)

const hasContent = computed(() =>
  props.netWorth.end != null || props.netWorth.savings != null || missingLines.value.length > 0)

async function didNotHave(item) {
  saving.value = true
  saveFailed.value = false
  try {
    await netWorthApi.saveValues({ values: [{ itemId: item.id, date: `${props.year}-01-01`, amount: 0 }] })
    // The line goes away with the reload, so the focus would be lost with it
    await nextTick()
    focusAction()
    emit('changed')
  } catch (e) {
    saveFailed.value = true
  }
  saving.value = false
}

const valueRows = computed(() => {
  const { savings, items, startDate, start, end, change } = props.netWorth
  const row = (key, name, startCell, endCell, changeText, net = false) => ({
    key,
    name,
    net,
    cells: [
      { column: 'Jan 1', ...startCell },
      { column: endLabel.value, ...endCell },
      { column: 'Change', text: changeText }
    ]
  })
  const amount = value => ({ text: value == null ? '-' : formatCurrency(value) })
  const signed = value => value == null ? '-' : formatSigned(value)

  const rows = []
  if (savings) {
    rows.push(row('savings', 'Savings accounts', amount(savings.start), amount(savings.end), signed(savings.change)))
  }
  for (const item of items) {
    // Debts count against net worth. Zero stays zero, not "-$0.00"
    const counted = value => value == null || value === 0 || !item.owed ? value : -value
    const cell = (value, valueDate, columnDate) => ({
      ...amount(counted(value)),
      date: valueDate != null && valueDate !== columnDate ? shortDate(valueDate) : null
    })
    rows.push(row(item.id, item.name,
      cell(item.start, item.startValueDate, startDate),
      cell(item.end, item.endValueDate, endStoredDate.value),
      unchanged(item) ? 'Not updated' : signed(item.change)))
  }
  rows.push(row('net', 'Net worth', amount(start), amount(end), signed(change), true))
  return rows
})

/** "Jan 1" for the start of the report year, "Jul 3" within it, "Jul 3, 2025" otherwise. */
function shortDate(date) {
  if (date === `${props.year - 1}-12-31`) return 'Jan 1'
  const [y, m, d] = date.split('-').map(Number)
  const options = { month: 'short', day: 'numeric' }
  if (y !== props.year) options.year = 'numeric'
  return new Date(y, m - 1, d).toLocaleDateString('en-US', options)
}

function formatCurrency(value) {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(value || 0)
}

function formatSigned(value) {
  return value > 0 ? `+${formatCurrency(value)}` : formatCurrency(value)
}
</script>

<style scoped>
/* Unlayered, so these beat Vuetify's spacing classes: space goes on the wrappers instead */
h2,
h3 {
  margin: 0;
  white-space: normal;
}

.name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.money {
  white-space: nowrap;
}

.summary-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 17ch minmax(0, 1fr);
  grid-template-areas: 'name amount bar';
  align-items: center;
  padding: 2px 0;
}

.summary-row > :first-child {
  grid-area: name;
}

.amount {
  grid-area: amount;
  text-align: right;
}

.bar {
  grid-area: bar;
}

.disclosure {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 0;
  background: none;
  border: 0;
  text-align: left;
  cursor: pointer;
}

.values-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) repeat(3, 16ch);
  column-gap: 8px;
  padding: 4px 0;
}

.number {
  text-align: right;
}

.cell-value {
  display: flex;
  flex-direction: column;
}

.cell-label {
  display: none;
}

.net-row {
  border-top: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
  font-weight: 700;
}

@media (max-width: 599.98px) {
  .summary-row {
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas:
      'name amount'
      'bar bar';
    column-gap: 8px;
  }

  .values-row {
    display: block;
  }

  /* The column names move next to each amount; the header stays for screen readers only */
  .values-head {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0 0 0 0);
  }

  .values-row .number {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    column-gap: 16px;
    padding-left: 16px;
  }

  .cell-label {
    display: inline;
  }
}
</style>
