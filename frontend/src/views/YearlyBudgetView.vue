<template>
  <v-container fluid class="pa-2 pa-sm-4">
    <v-card ref="selectorRef" class="mb-4">
      <v-card-text>
        <div class="d-flex align-center justify-center">
          <v-btn icon variant="text" @click="selectedYear--">
            <v-icon>mdi-chevron-left</v-icon>
          </v-btn>

          <v-select
            v-model="selectedYear"
            :items="years"
            density="compact"
            hide-details
            variant="outlined"
            class="mx-4"
            style="max-width: 120px"
          ></v-select>

          <v-btn icon variant="text" @click="selectedYear++">
            <v-icon>mdi-chevron-right</v-icon>
          </v-btn>
        </div>

        <div class="d-flex justify-center mt-3">
          <v-btn-toggle
            :model-value="reportMode ? 'report' : 'months'"
            mandatory
            density="compact"
            variant="outlined"
            divided
            role="group"
            aria-label="Yearly view"
            @update:model-value="setView"
          >
            <v-btn value="months" prepend-icon="mdi-calendar">Months</v-btn>
            <v-btn value="report" prepend-icon="mdi-file-chart-outline">Report</v-btn>
          </v-btn-toggle>
        </div>
      </v-card-text>
    </v-card>

    <YearReport v-if="reportMode" :year="props.year" />

    <v-row v-else-if="loading" class="justify-center mt-8">
      <v-progress-circular indeterminate color="primary" size="64"></v-progress-circular>
    </v-row>

    <v-alert
      v-else-if="error"
      type="warning"
      variant="tonal"
      class="mt-4"
    >
      {{ error }}
    </v-alert>

    <template v-else-if="yearlySummary">
      <div class="sticky-summary">
        <div v-if="showStickyLabel" class="text-body-large font-weight-bold mb-1 px-1">{{ selectedYear }}</div>
      </div>
      <v-card class="mb-4">
        <v-card-title>{{ selectedYear }} Summary</v-card-title>
        <v-card-text>
          <v-row density="compact">
            <v-col cols="6" sm="6" md="3">
              <div class="text-body-small text-medium-emphasis">Total Planned Income</div>
              <div class="text-body-large text-sm-headline-small font-weight-bold text-success">{{ formatCurrency(yearlySummary.totalPlannedIncome) }}</div>
            </v-col>
            <v-col cols="6" sm="6" md="3">
              <div class="text-body-small text-medium-emphasis">Total Actual Income</div>
              <div class="text-body-large text-sm-headline-small font-weight-bold text-success">{{ formatCurrency(yearlySummary.totalActualIncome) }}</div>
            </v-col>
            <v-col cols="6" sm="6" md="3">
              <div class="text-body-small text-medium-emphasis">Total Planned Expenses</div>
              <div class="text-body-large text-sm-headline-small font-weight-bold text-error">{{ formatCurrency(yearlySummary.totalPlannedExpenses) }}</div>
            </v-col>
            <v-col cols="6" sm="6" md="3">
              <div class="text-body-small text-medium-emphasis">Total Actual Expenses</div>
              <div class="text-body-large text-sm-headline-small font-weight-bold text-error">{{ formatCurrency(yearlySummary.totalActualExpenses) }}</div>
            </v-col>
          </v-row>
          <v-divider class="my-2"></v-divider>
          <v-row density="compact">
            <v-col cols="6" sm="6">
              <div class="text-body-small text-medium-emphasis">Total Planned Savings</div>
              <div class="text-body-large text-sm-headline-small font-weight-bold" :class="yearlySummary.totalPlannedSavings >= 0 ? 'text-success' : 'text-error'">
                {{ formatCurrency(yearlySummary.totalPlannedSavings) }}
              </div>
            </v-col>
            <v-col cols="6" sm="6">
              <div class="text-body-small text-medium-emphasis">Total Actual Savings</div>
              <div class="text-body-large text-sm-headline-small font-weight-bold" :class="yearlySummary.totalActualSavings >= 0 ? 'text-success' : 'text-error'">
                {{ formatCurrency(yearlySummary.totalActualSavings) }}
              </div>
            </v-col>
          </v-row>
        </v-card-text>
      </v-card>

      <v-card>
        <v-card-title>Monthly Breakdown</v-card-title>
        <v-table>
          <thead>
            <tr>
              <th>Month</th>
              <th class="text-right">Planned Income</th>
              <th class="text-right">Actual Income</th>
              <th class="text-right">Planned Expenses</th>
              <th class="text-right">Actual Expenses</th>
              <th class="text-right">Savings</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <template v-for="monthData in monthsData" :key="monthData.month">
              <tr>
                <td>{{ getMonthName(monthData.month) }}</td>
                <td class="text-right text-success">{{ formatCurrency(monthData.plannedIncome) }}</td>
                <td class="text-right text-success">{{ formatCurrency(monthData.actualIncome) }}</td>
                <td class="text-right text-error">{{ formatCurrency(monthData.plannedExpenses) }}</td>
                <td class="text-right text-error">{{ formatCurrency(monthData.actualExpenses) }}</td>
                <td class="text-right" :class="monthData.actualSavings >= 0 ? 'text-success' : 'text-error'">
                  {{ formatCurrency(monthData.actualSavings) }}
                </td>
                <td>
                  <v-btn size="small" variant="text" color="primary" @click="viewMonth(monthData.month)">
                    View
                  </v-btn>
                </td>
              </tr>
              <tr v-if="monthData.keyItems?.length" class="key-items-row">
                <td colspan="7" class="py-1 px-4">
                  <span
                    v-for="(ki, i) in monthData.keyItems"
                    :key="i"
                    class="key-item-chip"
                    role="button"
                    tabindex="0"
                    :title="'View insights for ' + ki.itemName"
                    @click="viewInsights(ki)"
                    @keyup.enter="viewInsights(ki)"
                  >
                    <v-icon size="x-small" color="amber" class="mr-1">mdi-bookmark</v-icon>
                    {{ ki.sectionName }}: {{ ki.itemName }}
                    <span :class="getKeyItemDiff(ki) >= 0 ? 'text-success' : 'text-error'" class="ml-1 font-weight-medium">
                      {{ formatDiff(getKeyItemDiff(ki)) }}
                    </span>
                  </span>
                </td>
              </tr>
            </template>
            <tr v-if="monthsData.length === 0">
              <td colspan="7" class="text-center text-medium-emphasis py-4">
                No budgets created for {{ selectedYear }} yet.
              </td>
            </tr>
          </tbody>
        </v-table>
      </v-card>
    </template>
  </v-container>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { storeToRefs } from 'pinia'
import { useBudgetStore } from '@/stores/budget'
import YearReport from '@/components/YearReport.vue'

const props = defineProps({
  year: { type: Number, required: true }
})

const route = useRoute()
const router = useRouter()
const reportMode = computed(() => route.query.view === 'report')
const budgetStore = useBudgetStore()
const { yearlySummary, loading, error } = storeToRefs(budgetStore)

const currentYear = new Date().getFullYear()
const years = Array.from({ length: 11 }, (_, i) => currentYear - 5 + i)
const selectedYear = ref(props.year)
const selectorRef = ref(null)
const showStickyLabel = ref(false)

const monthNames = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December'
]

const monthsData = computed(() => yearlySummary.value?.months || [])

function getMonthName(month) {
  return monthNames[month - 1]
}

function formatCurrency(value) {
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD'
  }).format(value || 0)
}

function getKeyItemDiff(ki) {
  const diff = ki.difference || 0
  // Mirror BudgetSection: for income actual-planned, for expenses planned-actual
  return ki.isIncome ? diff : -diff
}

function formatDiff(value) {
  const n = value || 0
  const formatted = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(Math.abs(n))
  return n >= 0 ? `+${formatted}` : `-${formatted}`
}

async function loadYearlySummary() {
  await budgetStore.fetchYearlySummary(selectedYear.value)
}

function viewMonth(month) {
  router.push({ name: 'monthly', params: { year: selectedYear.value, month } })
}

function viewInsights(keyItem) {
  router.push({
    name: 'insights',
    params: { year: selectedYear.value },
    query: { section: keyItem.sectionName, item: keyItem.itemName }
  })
}

function setView(view) {
  const query = { ...route.query, view: view === 'report' ? 'report' : undefined }
  router.push({ name: 'yearly', params: { year: selectedYear.value }, query })
}

watch(selectedYear, (newYear) => {
  router.push({ name: 'yearly', params: { year: newYear }, query: route.query })
})

watch(() => props.year, (y) => {
  selectedYear.value = y
})

// The summary is only needed by the Months view
watch([() => props.year, reportMode], () => {
  if (route.name === 'yearly' && !reportMode.value) loadYearlySummary()
})

onMounted(() => {
  if (!reportMode.value) loadYearlySummary()
  const observer = new IntersectionObserver(([entry]) => {
    showStickyLabel.value = !entry.isIntersecting
  })
  if (selectorRef.value?.$el) observer.observe(selectorRef.value.$el)
})
</script>

<style scoped>
.key-items-row {
  background-color: color-mix(in srgb, rgb(var(--v-theme-surface-variant)) 30%, transparent);
}

.key-item-chip {
  display: inline-flex;
  align-items: center;
  font-size: 0.8rem;
  margin-right: 16px;
  color: color-mix(in srgb, rgb(var(--v-theme-on-surface)) 80%, transparent);
  cursor: pointer;
}

.key-item-chip:hover {
  text-decoration: underline;
}

.sticky-summary {
  position: sticky;
  top: 48px;
  z-index: 10;
  background-color: rgb(var(--v-theme-background));
  padding-top: 8px;
  padding-bottom: 8px;
  margin-left: -16px;
  margin-right: -16px;
  padding-left: 16px;
  padding-right: 16px;
}
</style>
