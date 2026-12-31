<template>
  <v-card class="mb-4" color="primary" variant="tonal">
    <v-card-text class="d-flex flex-column flex-md-row align-md-center">
      <div class="flex-grow-1">
        <v-row class="align-center" density="compact">
          <v-col cols="6" sm="3" class="text-center">
            <div class="text-body-small text-medium-emphasis">Total Pool</div>
            <div class="text-body-large text-sm-headline-small font-weight-bold">${{ formatAmount(totalPoolBalance) }}</div>
          </v-col>
          <v-col cols="6" sm="3" class="text-center">
            <div class="text-body-small text-medium-emphasis">Allocated</div>
            <div class="text-body-large text-sm-title-large font-weight-medium">${{ formatAmount(allocatedTotal) }}</div>
          </v-col>
          <v-col cols="6" sm="3" class="text-center">
            <div class="text-body-small text-medium-emphasis">Unassigned</div>
            <div class="text-body-large text-sm-title-large font-weight-medium">${{ formatAmount(unassignedBalance) }}</div>
          </v-col>
          <v-col cols="6" sm="3" class="text-center">
            <div class="text-body-small text-medium-emphasis d-inline-flex align-center gap-1">
              Untracked
              <v-tooltip text="How much account money have you not categorized yet? This is money sitting in your accounts that hasn't been deposited into any fund." location="bottom" max-width="260">
                <template #activator="{ props: tip }">
                  <v-icon v-bind="tip" size="14" style="cursor:pointer">mdi-information-outline</v-icon>
                </template>
              </v-tooltip>
            </div>
            <div class="text-body-large text-sm-title-large font-weight-medium" :class="untracked < 0 ? 'text-error' : ''">
              ${{ formatAmount(untracked) }}
            </div>
          </v-col>
        </v-row>
      </div>
      <template v-if="externalAccounts.length > 0">
        <v-divider vertical class="d-none d-md-block mx-4" />
        <v-divider class="d-md-none my-3" />
        <div class="text-center">
          <div class="text-body-small text-medium-emphasis">External</div>
          <div class="text-body-large text-sm-title-large font-weight-medium">${{ formatAmount(externalBalance) }}</div>
        </div>
      </template>
    </v-card-text>
  </v-card>
</template>

<script setup>
import { computed } from 'vue'
import { storeToRefs } from 'pinia'
import { useSavingsStore } from '@/stores/savings'

const savingsStore = useSavingsStore()
const { funds, totalPoolBalance, externalAccounts, externalBalance, unassignedFund } = storeToRefs(savingsStore)

const allocatedTotal = computed(() =>
  funds.value
    .filter(f => !f.isSystemFund)
    .reduce((sum, f) => sum + parseFloat(f.balance || 0), 0)
)

const unassignedBalance = computed(() =>
  parseFloat(unassignedFund.value?.balance || 0)
)

const untracked = computed(() =>
  totalPoolBalance.value - allocatedTotal.value - unassignedBalance.value
)

function formatAmount(val) {
  return parseFloat(val || 0).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}
</script>
