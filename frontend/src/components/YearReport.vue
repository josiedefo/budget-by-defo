<template>
  <v-row v-if="loading" class="justify-center mt-8">
    <v-progress-circular indeterminate color="primary" size="64" aria-label="Loading report"></v-progress-circular>
  </v-row>

  <v-alert v-else-if="error" type="warning" class="mt-4" variant="tonal">
    <div class="text-high-emphasis">
      Unable to load the report.
      <div class="mt-2">
        <v-btn variant="outlined" size="small" @click="load">Try again</v-btn>
      </div>
    </div>
  </v-alert>

  <template v-else-if="report">
    <!-- To fix -->
    <v-alert v-if="hasFixes" type="warning" variant="tonal" class="mb-4">
      <div class="to-fix d-flex flex-column ga-2 text-high-emphasis">
        <h2 class="text-title-large">To fix</h2>

        <div v-if="report.missing.count > 0">
          <div>{{ notCountedText }}</div>
          <div class="fix-items">
            <div v-if="report.missing.noCategoryCount > 0" class="fix-line">
              <span class="fix-text">{{ report.missing.noCategoryCount }} without a category</span>
              <v-btn
                variant="text"
                size="small"
                aria-label="View transactions without a category"
                :to="{ name: 'transactions', query: uncategorizedQuery }"
              >
                View
              </v-btn>
            </div>
            <div v-if="report.missing.transactions.length > 0" class="fix-line">
              <span class="fix-text">{{ report.missing.transactions.length }} other</span>
              <v-btn
                variant="text"
                size="small"
                :aria-label="`${open.missing ? 'Hide' : 'Show'} other transactions not counted`"
                :aria-expanded="open.missing ? 'true' : 'false'"
                aria-controls="report-missing"
                @click="open.missing = !open.missing"
              >
                {{ open.missing ? 'Hide' : 'Show' }}
              </v-btn>
            </div>
          </div>
          <div v-show="open.missing" id="report-missing">
            <ReportTransactionList :transactions="report.missing.transactions" />
          </div>
        </div>

        <div v-if="report.needsLink.amount !== 0">
          <div class="fix-line">
            <span class="fix-text">{{ formatCurrency(report.needsLink.amount) }} to link to a savings account</span>
            <v-btn
              variant="text"
              size="small"
              :aria-label="`${open.needsLink ? 'Hide' : 'Show'} transactions to link to a savings account`"
              :aria-expanded="open.needsLink ? 'true' : 'false'"
              aria-controls="report-needs-link"
              @click="open.needsLink = !open.needsLink"
            >
              {{ open.needsLink ? 'Hide' : 'Show' }}
            </v-btn>
          </div>
          <div v-show="open.needsLink" id="report-needs-link">
            <ReportTransactionList :transactions="report.needsLink.transactions" />
          </div>
        </div>

        <div v-if="report.possibleTransfers.amount !== 0">
          <div class="fix-line">
            <span class="fix-text">
              {{ formatCurrency(report.possibleTransfers.amount) }} may be a transfer from savings
            </span>
            <v-btn
              variant="text"
              size="small"
              :aria-label="`${open.possibleTransfers ? 'Hide' : 'Show'} possible transfers from savings`"
              :aria-expanded="open.possibleTransfers ? 'true' : 'false'"
              aria-controls="report-possible-transfers"
              @click="open.possibleTransfers = !open.possibleTransfers"
            >
              {{ open.possibleTransfers ? 'Hide' : 'Show' }}
            </v-btn>
          </div>
          <div v-show="open.possibleTransfers" id="report-possible-transfers">
            <div class="text-body-small">Already entered in Savings? Delete that entry before linking.</div>
            <ReportTransactionList :transactions="report.possibleTransfers.transactions" />
          </div>
        </div>
      </div>
    </v-alert>

    <!-- Did we get ahead? -->
    <v-card v-if="report.hasBudgets" class="mb-4">
      <v-card-title tag="h2">Did we get ahead?</v-card-title>
      <v-card-text class="d-flex flex-column ga-4">
        <div class="calculation">
          <div class="term">
            <span class="label">Income</span>
            <span class="value money text-body-large text-sm-headline-small font-weight-bold text-success">
              {{ formatCurrency(report.earnedIncome) }}
            </span>
          </div>
          <div class="term">
            <span class="sign text-body-large text-sm-headline-small">
              <span aria-hidden="true">-</span><span class="d-sr-only">minus</span>
            </span>
            <span class="label">Living costs</span>
            <span class="value money text-body-large text-sm-headline-small font-weight-bold text-error">
              {{ formatCurrency(report.livingCosts) }}
            </span>
          </div>
          <div v-if="report.needsLink.amount !== 0" class="term">
            <span class="sign text-body-large text-sm-headline-small">
              <span aria-hidden="true">-</span><span class="d-sr-only">minus</span>
            </span>
            <span class="label">To link</span>
            <span class="value money text-body-large text-sm-headline-small font-weight-bold">
              {{ formatCurrency(report.needsLink.amount) }}
            </span>
          </div>
          <div class="term result">
            <span class="sign text-body-large text-sm-headline-small">
              <span aria-hidden="true">=</span><span class="d-sr-only">equals</span>
            </span>
            <span class="label">Saved from income</span>
            <span
              class="value money text-body-large text-sm-headline-small font-weight-bold"
              :class="signClass(report.totalSaved)"
            >
              {{ formatCurrency(report.totalSaved) }}
            </span>
            <span v-if="report.savingsRate != null" class="rate text-body-small text-medium-emphasis">
              {{ formatShare(report.savingsRate) }} of income
            </span>
          </div>
        </div>

        <div v-if="incomeRows.length > 0">
          <button
            type="button"
            class="disclosure"
            :aria-expanded="open.income ? 'true' : 'false'"
            aria-controls="report-income"
            @click="open.income = !open.income"
          >
            <v-icon size="small" aria-hidden="true">{{ chevron(open.income) }}</v-icon>
            Income by source
          </button>
          <div v-show="open.income" id="report-income" class="pl-6">
            <div v-for="(row, i) in incomeRows" :key="i" class="line py-1">
              <span class="name">
                <router-link :to="insightsLink(row.sectionName, row.itemName)" class="item-link">{{ row.itemName }}</router-link>
                <span v-if="report.incomeSections.length > 1" class="text-body-small text-medium-emphasis ml-2">{{ row.sectionName }}</span>
              </span>
              <span class="line-amount money">{{ formatCurrency(row.amount) }}</span>
            </div>
          </div>
        </div>

        <div v-if="movedGroups.length > 0">
          <button
            type="button"
            class="disclosure"
            :aria-expanded="open.moved ? 'true' : 'false'"
            aria-controls="report-moved"
            @click="open.moved = !open.moved"
          >
            <v-icon size="small" aria-hidden="true">{{ chevron(open.moved) }}</v-icon>
            Moved to and from savings
          </button>
          <div v-show="open.moved" id="report-moved" class="pl-6">
            <div v-for="group in movedGroups" :key="group.title" class="pt-2">
              <h3 class="line text-title-small">
                <span>{{ group.title }}</span>
                <span class="line-amount money">{{ formatCurrency(group.total) }}</span>
              </h3>
              <div v-for="(row, i) in group.rows" :key="i" class="py-1">
                <div class="line">
                  <span class="name">
                    <template v-if="row.itemName">
                      {{ row.sectionName }} /
                      <router-link :to="insightsLink(row.sectionName, row.itemName)" class="item-link">{{ row.itemName }}</router-link>
                    </template>
                    <template v-else>{{ row.fundName }}</template>
                  </span>
                  <span class="line-amount money">{{ formatCurrency(row.amount) }}</span>
                </div>
                <v-chip v-if="row.outsideSavings" size="x-small" color="warning" variant="tonal">
                  <span class="text-high-emphasis">Not under Savings</span>
                </v-chip>
              </div>
            </div>
          </div>
        </div>
      </v-card-text>
    </v-card>

    <!-- Savings accounts and emergency fund -->
    <v-card v-if="balance || fund" class="mb-4">
      <v-card-title tag="h2">{{ balance ? 'Savings accounts' : 'Emergency fund' }}</v-card-title>
      <v-card-text class="d-flex flex-column ga-4">
        <div v-if="balance" class="balances">
          <div class="balance">
            <span class="label">Jan 1</span>
            <span class="value money text-body-large font-weight-bold">{{ formatCurrency(balance.start) }}</span>
          </div>
          <div class="balance">
            <span class="label">{{ balance.endDate.endsWith('-12-31') ? 'Dec 31' : 'Today' }}</span>
            <span class="value money text-body-large font-weight-bold">{{ formatCurrency(balance.end) }}</span>
          </div>
          <div class="balance">
            <span class="label">Change</span>
            <span class="value money text-body-large font-weight-bold">{{ formatSigned(balance.change) }}</span>
          </div>
        </div>

        <div v-if="fund" class="d-flex flex-column ga-1">
          <h3 v-if="balance" class="text-title-medium">Emergency fund</h3>
          <div v-if="fund.target != null" class="fund-bar">
            <v-progress-linear
              :model-value="fundBarWidth"
              color="primary"
              height="8"
              rounded
              aria-hidden="true"
            ></v-progress-linear>
            <span>{{ Math.round(fund.progress * 100) }}%</span>
          </div>
          <div class="name">{{ fundLine }}</div>
          <div v-if="fund.names.length > 1" class="name text-body-small text-medium-emphasis">
            {{ fund.names.join(', ') }}
          </div>
        </div>
      </v-card-text>
    </v-card>

    <div v-if="!report.hasBudgets" class="text-center text-medium-emphasis py-4">
      No budgets created for {{ report.year }} yet.
    </div>

    <template v-else>
      <!-- Where did it all go? -->
      <v-card v-if="report.livingSections.length > 0" class="mb-4">
        <v-card-title tag="h2">Where did it all go?</v-card-title>
        <v-card-text>
          <div v-for="(section, i) in report.livingSections" :key="section.name">
            <button
              type="button"
              class="section-row"
              :aria-expanded="open.sections[i] ? 'true' : 'false'"
              :aria-controls="`report-living-${i}`"
              @click="open.sections[i] = !open.sections[i]"
            >
              <v-icon class="chevron" size="small" aria-hidden="true">{{ chevron(open.sections[i]) }}</v-icon>
              <span class="name">{{ section.name }}</span>
              <span class="bar" aria-hidden="true">
                <v-progress-linear :model-value="barWidth(section.amount)" color="primary" height="8" rounded></v-progress-linear>
              </span>
              <span class="figures">
                <span class="amount money">{{ formatCurrency(section.amount) }}</span>
                <span class="share">
                  {{ formatShare(section.share) }}<span v-if="section.share != null" class="d-sr-only"> of living costs</span>
                </span>
              </span>
            </button>
            <div v-show="open.sections[i]" :id="`report-living-${i}`">
              <div v-for="(item, j) in section.items" :key="j" class="item-row">
                <span class="name">
                  <router-link :to="insightsLink(section.name, item.name)" class="item-link">{{ item.name }}</router-link>
                </span>
                <span class="figures">
                  <span class="amount money">{{ formatCurrency(item.amount) }}</span>
                  <span class="share">
                    {{ formatShare(item.share) }}<span v-if="item.share != null" class="d-sr-only"> of living costs</span>
                  </span>
                </span>
              </div>
            </div>
          </div>
        </v-card-text>
      </v-card>

      <!-- Where was the plan wrong? -->
      <v-card>
        <v-card-title tag="h2">Where was the plan wrong?</v-card-title>
        <v-card-text class="d-flex flex-column ga-4">
          <div v-if="missLists.length === 0">No repeated misses.</div>
          <div v-for="list in missLists" :key="list.key">
            <h3 class="text-title-medium">{{ list.title }}</h3>
            <div :id="`report-${list.key}`">
              <div v-for="(miss, i) in shownMisses(list)" :key="i" class="py-2">
                <div class="miss-head">
                  <span class="miss-name name">
                    <router-link :to="insightsLink(miss.sectionName, miss.itemName)" class="item-link font-weight-medium">{{ miss.itemName }}</router-link>
                    <span class="text-body-small text-medium-emphasis ml-2">{{ miss.sectionName }}</span>
                  </span>
                  <span>{{ miss.monthsMissed }} of {{ miss.monthsCompared }} months</span>
                  <span class="miss-amount money">{{ formatCurrency(miss.missedAmount) }} {{ list.direction }}</span>
                </div>
                <div class="text-body-small text-medium-emphasis">
                  average {{ formatCurrency(miss.averageActual) }}, plan {{ formatCurrency(miss.averagePlanned) }}
                </div>
              </div>
            </div>
            <v-btn
              v-if="list.rows.length > MISSES_SHOWN"
              variant="text"
              size="small"
              :aria-label="`${open[list.key] ? 'Show fewer' : 'Show all'} items planned ${list.plan}`"
              :aria-expanded="open[list.key] ? 'true' : 'false'"
              :aria-controls="`report-${list.key}`"
              @click="open[list.key] = !open[list.key]"
            >
              {{ open[list.key] ? 'Show fewer' : 'Show all' }}
            </v-btn>
          </div>
        </v-card-text>
      </v-card>
    </template>
  </template>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { budgetApi } from '@/services/api'
import ReportTransactionList from '@/components/ReportTransactionList.vue'

const props = defineProps({
  year: { type: Number, required: true }
})

const MISSES_SHOWN = 5

const loading = ref(true)
const error = ref(false)
const report = ref(null)
const open = ref(closedState())
let latestRequest = 0

function closedState() {
  return {
    missing: false,
    needsLink: false,
    possibleTransfers: false,
    income: false,
    moved: false,
    sections: {},
    tooLow: false,
    tooHigh: false
  }
}

async function load() {
  const request = ++latestRequest
  loading.value = true
  error.value = false
  report.value = null
  open.value = closedState()
  try {
    const response = await budgetApi.getYearReport(props.year)
    if (request !== latestRequest) return
    report.value = response.data
  } catch (e) {
    if (request !== latestRequest) return
    error.value = true
  }
  loading.value = false
}

watch(() => props.year, load)
onMounted(load)

const balance = computed(() => report.value?.savingsBalance)
const fund = computed(() => report.value?.emergencyFund)

const hasFixes = computed(() => report.value.missing.count > 0 ||
  report.value.needsLink.amount !== 0 || report.value.possibleTransfers.amount !== 0)

const notCountedText = computed(() => {
  const { count, moneyOut, moneyIn } = report.value.missing
  const text = `${count} ${count === 1 ? 'transaction' : 'transactions'} not counted`
  const amounts = []
  if (moneyOut !== 0) amounts.push(`${formatCurrency(moneyOut)} out`)
  if (moneyIn !== 0) amounts.push(`${formatCurrency(moneyIn)} in`)
  return amounts.length > 0 ? `${text}: ${amounts.join(', ')}` : text
})

const uncategorizedQuery = computed(() => ({
  uncategorized: 'true',
  startDate: `${report.value.year}-01-01`,
  endDate: `${report.value.year}-12-31`
}))

const incomeRows = computed(() => report.value.incomeSections.flatMap(section =>
  section.items.map(item => ({ sectionName: section.name, itemName: item.name, amount: item.amount }))))

const movedGroups = computed(() => [
  {
    title: 'Put in',
    total: report.value.movedIn,
    rows: report.value.movedInItems.map(row => ({ ...row, outsideSavings: !row.inSavingsSection }))
  },
  { title: 'Taken out', total: report.value.takenOut, rows: report.value.takenOutItems },
  {
    title: 'Spent from savings',
    total: report.value.paidFromSavings.amount,
    rows: report.value.paidFromSavings.funds.map(f => ({ fundName: f.name ?? 'No fund', amount: f.amount }))
  }
].filter(group => group.rows.length > 0))

const fundBarWidth = computed(() => Math.min(100, Math.max(0, fund.value.progress * 100)))

const fundLine = computed(() => {
  const { balance, target, monthsCovered } = fund.value
  let line = formatCurrency(balance)
  if (target != null) {
    line += ` of ${formatCurrency(target)}`
  }
  if (monthsCovered != null) {
    line += `, ${monthsCovered.toFixed(1)} ${monthsCovered === 1 ? 'month' : 'months'} of living costs`
  }
  return line
})

const missLists = computed(() => [
  { key: 'tooLow', title: 'Planned too low', plan: 'too low', direction: 'over', rows: report.value.plansTooLow },
  { key: 'tooHigh', title: 'Planned too high', plan: 'too high', direction: 'under', rows: report.value.plansTooHigh }
].filter(list => list.rows.length > 0))

function shownMisses(list) {
  return open.value[list.key] ? list.rows : list.rows.slice(0, MISSES_SHOWN)
}

const largestSection = computed(() =>
  Math.max(0, ...report.value.livingSections.map(s => s.amount)))

function barWidth(amount) {
  return amount > 0 ? (amount / largestSection.value) * 100 : 0
}

function chevron(isOpen) {
  return isOpen ? 'mdi-chevron-down' : 'mdi-chevron-right'
}

function insightsLink(section, item) {
  return { name: 'insights', params: { year: report.value.year }, query: { section, item } }
}

function formatCurrency(value) {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(value || 0)
}

function formatSigned(value) {
  return value > 0 ? `+${formatCurrency(value)}` : formatCurrency(value)
}

function formatShare(share) {
  return share == null ? '-' : `${(share * 100).toFixed(1)}%`
}

function signClass(value) {
  return value >= 0 ? 'text-success' : 'text-error'
}
</script>

<style scoped>
/* Unlayered, so these beat Vuetify's spacing classes: space goes on the wrappers instead */
h2,
h3 {
  margin: 0;
  white-space: normal;
}

/* "View" is a link and the others are buttons, which the reset sizes differently */
.to-fix :deep(.v-btn) {
  font: inherit;
}

/* Darker than the theme's green and red, which are too faint on the warning background */
.to-fix :deep(.text-success) {
  color: #2e7d32;
}

.to-fix :deep(.text-error) {
  color: #c62828;
}

.fix-items {
  display: flex;
  flex-wrap: wrap;
  column-gap: 24px;
}

.fix-line {
  display: flex;
  align-items: center;
  column-gap: 8px;
}

.fix-text,
.name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.money {
  white-space: nowrap;
}

.calculation {
  display: flex;
  flex-direction: column;
  row-gap: 4px;
  max-width: 480px;
}

.term {
  display: grid;
  grid-template-columns: 16px minmax(0, 1fr) auto;
  grid-template-areas:
    'sign label value'
    '. rate rate';
  align-items: baseline;
  column-gap: 8px;
}

.sign {
  grid-area: sign;
}

.label {
  grid-area: label;
}

.value {
  grid-area: value;
}

.term .value {
  text-align: right;
}

.rate {
  grid-area: rate;
  text-align: right;
}

.result {
  padding-top: 4px;
  border-top: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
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

.line {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  column-gap: 16px;
}

.line-amount {
  margin-left: auto;
}

.balances {
  display: flex;
  flex-wrap: wrap;
  column-gap: 48px;
  row-gap: 4px;
}

.balance {
  display: flex;
  flex-direction: column;
}

.fund-bar {
  display: flex;
  align-items: center;
  column-gap: 12px;
  max-width: 480px;
}

.section-row,
.item-row {
  display: grid;
  grid-template-columns: 24px minmax(0, 1fr) minmax(0, 2fr) 15ch 64px;
  grid-template-areas: 'chevron name bar amount share';
  align-items: center;
  column-gap: 8px;
  width: 100%;
  padding: 6px 0;
}

.section-row {
  background: none;
  border: 0;
  text-align: left;
  cursor: pointer;
}

.chevron {
  grid-area: chevron;
}

.section-row .name,
.item-row .name {
  grid-area: name;
}

.bar {
  grid-area: bar;
}

.figures {
  display: contents;
}

.amount {
  grid-area: amount;
  text-align: right;
}

.share {
  grid-area: share;
  text-align: right;
}

.item-link {
  color: inherit;
  text-decoration: underline;
}

.miss-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  column-gap: 12px;
}

@media (min-width: 960px) {
  .calculation {
    flex-direction: row;
    flex-wrap: wrap;
    align-items: flex-start;
    column-gap: 24px;
    max-width: none;
  }

  .term {
    grid-template-columns: auto auto;
    grid-template-areas:
      '. label'
      'sign value'
      '. rate';
    column-gap: 0;
  }

  .sign {
    padding-right: 24px;
  }

  .term .value,
  .rate {
    text-align: left;
  }

  .result {
    padding-top: 0;
    border-top: 0;
  }
}

@media (max-width: 599.98px) {
  .fix-line {
    width: 100%;
    justify-content: space-between;
  }

  .balance {
    flex-direction: row;
    justify-content: space-between;
    width: 100%;
    column-gap: 16px;
  }

  /* The name keeps the first line; the figures move below it when both do not fit */
  .section-row,
  .item-row {
    display: flex;
    flex-wrap: wrap;
  }

  .chevron {
    width: 24px;
  }

  .section-row .name {
    flex: 1 1 auto;
    max-width: calc(100% - 32px);
  }

  .item-row .name {
    flex: 1 1 auto;
    max-width: 100%;
    padding-left: 32px;
  }

  .figures {
    display: flex;
    column-gap: 8px;
    margin-left: auto;
  }

  .share {
    min-width: 56px;
  }

  .bar {
    order: 1;
    width: 100%;
    padding-left: 32px;
  }

  .miss-name {
    width: 100%;
  }

  .miss-amount {
    margin-left: auto;
  }
}
</style>
