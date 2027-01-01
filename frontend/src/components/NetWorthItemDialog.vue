<template>
  <!-- Back is handled by NetWorthValuesDialog, which calls cancel -->
  <v-dialog
    :model-value="modelValue"
    max-width="420"
    :close-on-back="false"
    @update:model-value="value => value || cancel()"
  >
    <v-card>
      <v-card-title tag="h2">{{ item ? 'Edit item' : 'Add item' }}</v-card-title>
      <v-form @submit.prevent="save">
        <v-card-text class="d-flex flex-column ga-3">
          <v-alert v-if="error" type="error" variant="tonal" density="compact">
            <span class="text-high-emphasis">{{ error }}</span>
          </v-alert>
          <v-text-field v-model="name" label="Name" :disabled="saving" autofocus hide-details></v-text-field>
          <div>
            <v-btn-toggle v-model="side" mandatory variant="outlined" divided :disabled="saving">
              <v-btn value="own">Own</v-btn>
              <v-btn value="owe">Owe</v-btn>
            </v-btn-toggle>
          </div>
        </v-card-text>
        <v-card-actions>
          <v-spacer></v-spacer>
          <v-btn :disabled="saving" @click="cancel">Cancel</v-btn>
          <v-btn type="submit" color="primary" variant="flat" :loading="saving" :disabled="saving">Save</v-btn>
        </v-card-actions>
      </v-form>
    </v-card>
  </v-dialog>
</template>

<script setup>
import { ref, watch } from 'vue'
import { netWorthApi } from '@/services/api'

const props = defineProps({
  modelValue: { type: Boolean, required: true },
  item: { type: Object, default: null } // null to add one
})
// "missing": the item was deleted by someone else
const emit = defineEmits(['update:modelValue', 'saved', 'missing'])

const name = ref('')
const side = ref('own')
const saving = ref(false)
const error = ref('')

watch(() => props.modelValue, open => {
  if (!open) return
  name.value = props.item?.name ?? ''
  side.value = props.item?.owed ? 'owe' : 'own'
  saving.value = false
  error.value = ''
}, { immediate: true })

function cancel() {
  if (!saving.value) emit('update:modelValue', false)
}

defineExpose({ cancel })

async function save() {
  if (saving.value) return
  saving.value = true
  error.value = ''
  const data = { name: name.value, owed: side.value === 'owe' }
  try {
    const response = props.item
      ? await netWorthApi.updateItem(props.item.id, data)
      : await netWorthApi.addItem(data)
    emit('update:modelValue', false)
    emit('saved', response.data)
  } catch (e) {
    if (e.response?.status === 404) {
      emit('update:modelValue', false)
      emit('missing')
    } else {
      error.value = (e.response?.status === 400 && e.response.data?.message) || 'Not saved. Try again.'
    }
  }
  saving.value = false
}
</script>

<style scoped>
h2 {
  margin: 0;
  white-space: normal;
}
</style>
