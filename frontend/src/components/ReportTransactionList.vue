<template>
  <div>
    <ul class="transaction-list">
      <li v-for="transaction in shown" :key="transaction.id">
        <router-link
          :to="{ name: 'transactions', query: { transactionId: transaction.id } }"
          class="transaction-link py-2"
        >
          <span>{{ formatDate(transaction.date) }}</span>
          <span class="font-weight-medium">{{ transaction.merchant }}</span>
          <span class="money" :class="transaction.type === 'INCOME' ? 'text-success' : 'text-error'">
            {{ transaction.type === 'INCOME' ? '+' : '-' }}{{ formatCurrency(transaction.amount) }}
          </span>
          <span v-if="transaction.sectionName">
            {{ transaction.sectionName }}<template v-if="transaction.itemName"> / {{ transaction.itemName }}</template>
          </span>
          <span v-if="reasons[transaction.reason]" class="text-medium-emphasis">{{ reasons[transaction.reason] }}</span>
        </router-link>
      </li>
    </ul>
    <v-btn v-if="transactions.length > shown.length" variant="text" size="small" @click="showAll = true">
      Show all
    </v-btn>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'

const props = defineProps({
  transactions: { type: Array, required: true }
})

const reasons = {
  NO_ITEM: 'No budget item',
  WRONG_MONTH: 'Wrong month',
  FUND_ONLY: 'Only linked to a fund',
  NO_LINK: 'Not linked',
  LINKED_AS_DEPOSIT: 'Linked as a deposit'
}

const showAll = ref(false)
const shown = computed(() => showAll.value ? props.transactions : props.transactions.slice(0, 10))

function formatDate(dateStr) {
  return new Date(dateStr + 'T00:00:00').toLocaleDateString()
}

function formatCurrency(value) {
  return new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' }).format(value || 0)
}
</script>

<style scoped>
.transaction-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.money {
  white-space: nowrap;
}

.transaction-link {
  display: flex;
  flex-wrap: wrap;
  column-gap: 16px;
  overflow-wrap: anywhere;
  color: inherit;
  text-decoration: none;
  border-bottom: 1px solid rgba(var(--v-border-color), var(--v-border-opacity));
}

.transaction-link:hover {
  text-decoration: underline;
}
</style>
