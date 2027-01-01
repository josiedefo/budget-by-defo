<template>
  <v-card class="mb-4">
    <v-card-title tag="h2">Savings by goal</v-card-title>
    <v-card-text class="d-flex flex-column ga-4">
      <div v-if="goals" :style="{ '--columns': showStart ? 4 : 3 }">
        <!-- Each amount names its own column, so the header row is for the eye only -->
        <div class="goals-grid goals-head text-medium-emphasis" aria-hidden="true">
          <span></span>
          <span v-if="showStart" class="number">Jan 1</span>
          <span class="number">Set aside</span>
          <span class="number">Used</span>
          <span class="number">Left</span>
        </div>

        <div v-for="goal in goals.goals" :key="goal.fundId" class="goals-grid goal">
          <div class="goal-name">
            <button
              type="button"
              class="disclosure"
              :aria-expanded="open[goal.fundId] ? 'true' : 'false'"
              :aria-controls="`report-goal-${goal.fundId}`"
              @click="open[goal.fundId] = !open[goal.fundId]"
            >
              <v-icon size="small" aria-hidden="true">{{ open[goal.fundId] ? 'mdi-chevron-down' : 'mdi-chevron-right' }}</v-icon>
              <span class="name">{{ goal.name }}</span>
            </button>
            <v-chip v-if="goal.deleted" size="x-small">Deleted</v-chip>
          </div>
          <div v-if="showStart" class="number start">
            <span class="cell-label">Jan 1</span>
            <span class="money">{{ formatCurrency(goal.start) }}</span>
          </div>
          <div class="number set-aside">
            <span class="cell-label">Set aside</span>
            <span class="money">{{ formatCurrency(goal.setAside) }}</span>
          </div>
          <div class="number used">
            <span class="cell-label">Used</span>
            <span class="money">{{ formatCurrency(goal.used) }}</span>
          </div>
          <div v-if="goal.released !== 0" class="number released">
            <span>Released</span> <span class="money">{{ formatCurrency(goal.released) }}</span>
          </div>
          <div class="number left" :class="{ 'is-closed': goal.closed && goal.left === 0 }">
            <span class="cell-label">Left</span>
            <span v-if="goal.closed && goal.left === 0">Closed</span>
            <span v-else class="left-value">
              <v-chip v-if="goal.closed" size="x-small">Closed</v-chip>
              <span class="money">{{ formatCurrency(goal.left) }}</span>
            </span>
          </div>

          <div v-show="open[goal.fundId]" :id="`report-goal-${goal.fundId}`" class="parts">
            <div v-for="part in parts(goal)" :key="part.label" class="part" :class="{ repeated: part.repeated }">
              <span>{{ part.label }}</span>
              <span class="money">{{ formatCurrency(part.amount) }}</span>
            </div>
            <div v-if="!goal.deleted" class="history">
              <v-btn
                variant="text"
                size="small"
                :aria-label="`History of ${goal.name}`"
                :to="{ name: 'savings', query: { tab: 'history', fundId: goal.fundId } }"
              >
                History
              </v-btn>
            </div>
          </div>
        </div>

        <template v-if="goals.notInFund">
          <div v-for="total in totals" :key="total.name" class="goals-grid" :class="{ accounts: total.accounts }">
            <span class="goal-name total-name">{{ total.name }}</span>
            <div v-if="showStart" class="number start">
              <span class="cell-label">Jan 1</span>
              <span class="money">{{ formatCurrency(total.start) }}</span>
            </div>
            <div class="number left">
              <span class="cell-label">Left</span>
              <span class="money">{{ formatCurrency(total.end) }}</span>
            </div>
          </div>
        </template>
      </div>

      <div v-if="fund" class="d-flex flex-column ga-1">
        <h3 class="text-title-medium">Emergency fund</h3>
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
</template>

<script setup>
import { ref, computed } from 'vue'

const props = defineProps({
  goals: { type: Object, default: null }, // the report's savingsGoals
  savings: { type: Object, default: null }, // the savings figures of net worth
  fund: { type: Object, default: null } // the emergency fund
})

const open = ref({}) // by fund id, so a goal stays open when a reload changes the order

/** The "Jan 1" column is shown for every row or for none. */
const showStart = computed(() => props.goals.goals.some(goal => goal.start !== 0))

/** The two lines below the goals. The last one is the savings row of net worth. */
const totals = computed(() => [
  { name: 'Not in a fund', ...props.goals.notInFund },
  { name: 'Savings accounts', start: props.savings.start, end: props.savings.end, accounts: true }
])

/** What an opened goal shows. A repeated part is already in the row on a narrow screen. */
function parts(goal) {
  return [
    { label: 'Jan 1', amount: goal.start, repeated: true },
    { label: 'Deposits', amount: goal.deposits },
    { label: 'Moved in', amount: goal.movedIn },
    { label: 'Moved out', amount: goal.movedOut },
    { label: 'Used', amount: goal.used, repeated: true },
    { label: 'Released', amount: goal.released, repeated: true },
    { label: 'Left', amount: goal.left, repeated: true }
  ].filter(part => part.amount !== 0)
}

const fundBarWidth = computed(() => Math.min(100, Math.max(0, props.fund.progress * 100)))

const fundLine = computed(() => {
  const { balance, target, monthsCovered } = props.fund
  let line = formatCurrency(balance)
  if (target != null) {
    line += ` of ${formatCurrency(target)}`
  }
  if (monthsCovered != null) {
    line += `, ${monthsCovered.toFixed(1)} ${monthsCovered === 1 ? 'month' : 'months'} of living costs`
  }
  return line
})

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

.name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.money {
  white-space: nowrap;
}

.goals-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) repeat(var(--columns), 15ch);
  align-items: center;
  column-gap: 8px;
  padding: 4px 0;
}

/* Positioned, so the hidden column names stay inside their cell */
.number {
  position: relative;
  text-align: right;
}

.goal > .number {
  grid-row: 1;
}

/* Placed outright: cells fixed to the row would otherwise take the first column before the name does */
.goal > .goal-name {
  grid-row: 1;
  grid-column: 1;
}

.left {
  grid-column: -2 / -1;
}

.goal > .released {
  grid-row: 2;
  grid-column: -3 / -1;
}

.left-value {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: center;
  column-gap: 8px;
}

.cell-label {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
}

.goal-name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  column-gap: 8px;
  min-width: 0;
}

.total-name {
  padding-left: 24px;
  overflow-wrap: anywhere;
}

.accounts {
  border-top: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
}

.disclosure {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  padding: 0;
  background: none;
  border: 0;
  text-align: left;
  cursor: pointer;
}

.parts {
  grid-column: 1 / -1;
  grid-row: 3;
  max-width: 360px;
  padding-left: 24px;
}

.part {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  column-gap: 16px;
}

.part .money {
  margin-left: auto;
}

.fund-bar {
  display: flex;
  align-items: center;
  column-gap: 12px;
  max-width: 480px;
}

/* Too narrow for columns: each amount gets a line of its own, after its column's name */
@media (max-width: 959.98px) {
  /* Both classes, to outrank ".goals-grid" below */
  .goals-grid.goals-head {
    display: none;
  }

  .goals-grid {
    display: flex;
    flex-wrap: wrap;
    max-width: 480px;
  }

  .goal-name {
    flex: 1 1 0;
  }

  .goals-grid > .number {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    column-gap: 16px;
    width: 100%;
    padding-left: 24px;
  }

  .number .money {
    margin-left: auto;
  }

  .cell-label {
    position: static;
    width: auto;
    height: auto;
    clip: auto;
  }

  .total-name {
    flex-basis: 100%;
  }

  /* The parts of "Set aside" go right below it, and "History" last */
  .parts {
    display: contents;
  }

  .start {
    order: 1;
  }

  .set-aside {
    order: 2;
  }

  .part {
    order: 3;
    width: 100%;
    padding-left: 40px;
  }

  .part.repeated {
    display: none;
  }

  .used {
    order: 4;
  }

  .released {
    order: 5;
  }

  .left {
    order: 6;
  }

  .history {
    order: 7;
    width: 100%;
    padding-left: 16px;
  }

  /* "Closed" stands beside the name */
  .goal > .is-closed {
    order: 0;
    width: auto;
    padding-left: 8px;
  }

  .is-closed .cell-label {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0 0 0 0);
  }
}
</style>
