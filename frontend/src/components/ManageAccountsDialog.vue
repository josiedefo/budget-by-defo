<template>
  <v-dialog :model-value="modelValue" max-width="600" @update:model-value="$emit('update:modelValue', $event)">
    <v-card>
      <v-card-title class="d-flex justify-space-between align-center">
        Manage Savings Accounts
        <v-btn icon variant="text" @click="$emit('update:modelValue', false)">
          <v-icon>mdi-close</v-icon>
        </v-btn>
      </v-card-title>

      <v-card-text>
        <!-- Existing accounts -->
        <v-list v-if="accounts.length > 0" lines="two" class="mb-4">
          <v-list-item v-for="account in accounts" :key="account.id">
            <template #title>
              <template v-if="editingId === account.id">
                <v-row density="compact">
                  <v-col cols="12" sm="5">
                    <v-text-field v-model="editForm.name" label="Name" density="compact" hide-details />
                  </v-col>
                  <v-col cols="12" sm="4">
                    <v-text-field v-model="editForm.balance" label="Balance" type="number" density="compact" hide-details prefix="$" />
                  </v-col>
                  <v-col cols="12" sm="3">
                    <v-text-field v-model="editForm.asOfDate" label="As of" type="date" density="compact" hide-details />
                  </v-col>
                </v-row>
              </template>
              <template v-else>
                <div class="text-wrap text-break">
                  <span class="mr-2">{{ account.name }}</span>
                  <v-chip v-if="account.isExternal" size="x-small" variant="tonal">External</v-chip>
                </div>
              </template>
            </template>
            <template #default>
              <v-switch
                v-if="editingId === account.id"
                v-model="editForm.isExternal"
                label="External"
                density="compact"
                color="primary"
                hide-details
                class="ml-3"
              />
            </template>
            <template #subtitle>
              <template v-if="editingId !== account.id">
                ${{ formatAmount(account.balance) }}
                <span v-if="account.asOfDate" class="ml-2 text-body-small">as of {{ formatDate(account.asOfDate) }}</span>
              </template>
            </template>
            <template #append>
              <template v-if="editingId === account.id">
                <v-btn icon size="small" variant="text" color="primary" :loading="loading" @click="saveEdit(account.id)">
                  <v-icon>mdi-check</v-icon>
                </v-btn>
                <v-btn icon size="small" variant="text" @click="cancelEdit">
                  <v-icon>mdi-close</v-icon>
                </v-btn>
              </template>
              <template v-else>
                <v-btn icon size="small" variant="text" @click="$emit('open-history', account)">
                  <v-icon>mdi-history</v-icon>
                </v-btn>
                <v-btn icon size="small" variant="text" @click="startEdit(account)">
                  <v-icon>mdi-pencil</v-icon>
                </v-btn>
                <v-btn icon size="small" variant="text" color="error" :loading="loading" @click="removeAccount(account.id)">
                  <v-icon>mdi-delete</v-icon>
                </v-btn>
              </template>
            </template>
          </v-list-item>
        </v-list>

        <v-divider v-if="accounts.length > 0" class="mb-4" />

        <!-- Add new account -->
        <div class="text-title-small mb-2">Add Account</div>
        <v-row density="compact">
          <v-col cols="12" sm="5">
            <v-text-field v-model="newForm.name" label="Account name" density="compact" hide-details />
          </v-col>
          <v-col cols="12" sm="4">
            <v-text-field v-model="newForm.balance" label="Balance" type="number" density="compact" hide-details prefix="$" />
          </v-col>
          <v-col cols="12" sm="3">
            <v-text-field v-model="newForm.asOfDate" label="As of date" type="date" density="compact" hide-details />
          </v-col>
        </v-row>
        <v-switch v-model="newForm.isExternal" label="External" density="compact" color="primary" hide-details class="ml-3" />
        <v-alert v-if="error" type="error" variant="tonal" class="mt-2" density="compact">{{ error }}</v-alert>
      </v-card-text>

      <v-card-actions>
        <v-spacer />
        <v-btn @click="$emit('update:modelValue', false)">Close</v-btn>
        <v-btn color="primary" variant="elevated" :loading="loading" :disabled="!newForm.name || newForm.balance === ''" @click="addAccount">
          Add Account
        </v-btn>
      </v-card-actions>
    </v-card>
  </v-dialog>

</template>

<script setup>
import { ref } from 'vue'
import { storeToRefs } from 'pinia'
import { useSavingsStore } from '@/stores/savings'

defineProps({ modelValue: Boolean })
defineEmits(['update:modelValue', 'open-history'])

const savingsStore = useSavingsStore()
const { accounts, loading, error } = storeToRefs(savingsStore)

const editingId = ref(null)
const editForm = ref({ name: '', balance: 0, asOfDate: '', isExternal: false })
const newForm = ref({ name: '', balance: '', asOfDate: '', isExternal: false })

function startEdit(account) {
  editingId.value = account.id
  editForm.value = {
    name: account.name,
    balance: account.balance,
    asOfDate: account.asOfDate || '',
    isExternal: !!account.isExternal
  }
}

function cancelEdit() {
  editingId.value = null
}

async function saveEdit(id) {
  try {
    await savingsStore.updateAccount(id, {
      name: editForm.value.name,
      balance: parseFloat(editForm.value.balance),
      asOfDate: editForm.value.asOfDate || null,
      isExternal: editForm.value.isExternal
    })
    editingId.value = null
  } catch {}
}

async function removeAccount(id) {
  try {
    await savingsStore.deleteAccount(id)
  } catch {}
}

async function addAccount() {
  try {
    await savingsStore.createAccount({
      name: newForm.value.name,
      balance: parseFloat(newForm.value.balance),
      asOfDate: newForm.value.asOfDate || null,
      isExternal: newForm.value.isExternal
    })
    newForm.value = { name: '', balance: '', asOfDate: '', isExternal: false }
  } catch {}
}

function formatAmount(val) {
  return parseFloat(val || 0).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  return new Date(dateStr + 'T00:00:00').toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' })
}
</script>
