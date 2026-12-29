<template>
  <v-app>
    <v-app-bar color="primary" density="compact">
      <v-app-bar-title class="text-body-large text-sm-title-large">Budget App</v-app-bar-title>
      <v-spacer></v-spacer>
      <v-btn-toggle
        v-if="auth.status === 'signedIn'"
        v-model="viewMode"
        mandatory
        density="compact"
        :class="{ 'tabs-with-sign-out': auth.signInRequired }"
      >
        <v-btn value="monthly" variant="text">
          <v-icon>mdi-calendar-month</v-icon>
          <span class="d-none d-sm-inline ml-1">Monthly</span>
        </v-btn>
        <v-btn value="yearly" variant="text">
          <v-icon>mdi-calendar</v-icon>
          <span class="d-none d-sm-inline ml-1">Yearly</span>
        </v-btn>
        <v-btn value="transactions" variant="text">
          <v-icon>mdi-swap-horizontal</v-icon>
          <span class="d-none d-sm-inline ml-1">Transactions</span>
        </v-btn>
        <v-btn value="planner" variant="text">
          <v-icon>mdi-calendar-text</v-icon>
          <span class="d-none d-sm-inline ml-1">Planner</span>
        </v-btn>
        <v-btn value="savings" variant="text">
          <v-icon>mdi-piggy-bank</v-icon>
          <span class="d-none d-sm-inline ml-1">Savings</span>
        </v-btn>
      </v-btn-toggle>
      <v-btn
        v-if="auth.status === 'signedIn' && auth.signInRequired"
        icon="mdi-logout"
        aria-label="Sign out"
        @click="auth.signOut"
      ></v-btn>
    </v-app-bar>

    <v-main>
      <v-alert
        v-if="!isOnline"
        type="warning"
        variant="tonal"
        density="compact"
        rounded="0"
        icon="mdi-wifi-off"
        text="You're offline. The app still opens, but budget data can't be loaded or saved until you reconnect."
      ></v-alert>
      <!-- Views load data when they mount, so they only render once signed in. -->
      <router-view v-if="auth.status === 'signedIn'"></router-view>
      <SignInPage v-else-if="auth.status === 'signedOut'" />
      <div v-else-if="auth.status === 'unavailable'" class="text-center pa-8">
        <p class="mb-4">Can't reach the budget app</p>
        <v-btn color="primary" @click="auth.load">Try again</v-btn>
      </div>
      <div v-else class="d-flex justify-center pa-8">
        <v-progress-circular indeterminate color="primary"></v-progress-circular>
      </div>
    </v-main>

    <v-dialog :model-value="auth.expired" persistent max-width="420">
      <v-card>
        <v-card-text>
          You've been signed out. If you were saving something, that change was not saved.
        </v-card-text>
        <v-card-actions>
          <v-spacer></v-spacer>
          <v-btn color="primary" prepend-icon="mdi-google" @click="auth.signIn">Sign in with Google</v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-snackbar
      :model-value="!!auth.signOutError"
      color="error"
      @update:model-value="auth.signOutError = null"
    >
      {{ auth.signOutError }}
    </v-snackbar>

    <v-snackbar v-model="needRefresh" :timeout="-1" color="primary">
      A new version of Budget App is available.
      <template #actions>
        <v-btn variant="text" @click="applyUpdate">Reload</v-btn>
        <v-btn variant="text" @click="needRefresh = false">Later</v-btn>
      </template>
    </v-snackbar>

    <v-snackbar v-model="offlineReady" :timeout="4000">
      Budget App is installed and ready.
    </v-snackbar>
  </v-app>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { usePwaUpdate } from './composables/usePwaUpdate'
import { useOnline } from './composables/useOnline'
import { useAuthStore } from './stores/auth'
import SignInPage from './components/SignInPage.vue'

const { needRefresh, offlineReady, applyUpdate } = usePwaUpdate()
const { isOnline } = useOnline()
const auth = useAuthStore()

const router = useRouter()
const route = useRoute()
const viewMode = ref('monthly')

auth.load()

watch(isOnline, online => {
  if (online && auth.status === 'unavailable') auth.load()
})

// The sign-in result has been read by the store; drop it so a reload doesn't repeat the message.
router.isReady().then(() => {
  if (route.query.signin !== undefined) {
    const { signin, ...query } = route.query
    router.replace({ query, hash: route.hash })
  }
})

// Track the last monthly year/month so navigating back to Monthly
// returns to the same month the user was on, not the current month.
const now = new Date()
const lastMonthlyYear = ref(now.getFullYear())
const lastMonthlyMonth = ref(now.getMonth() + 1)

onMounted(() => {
  if (route.name === 'monthly') {
    lastMonthlyYear.value = Number(route.params.year)
    lastMonthlyMonth.value = Number(route.params.month)
    viewMode.value = 'monthly'
  } else if (route.name === 'yearly') {
    viewMode.value = 'yearly'
  } else if (route.name === 'transactions') {
    viewMode.value = 'transactions'
  } else if (route.name === 'planner') {
    viewMode.value = 'planner'
  } else if (route.name === 'savings') {
    viewMode.value = 'savings'
  } else if (route.name === 'insights') {
    // Insights is not one of the top-level tabs. Use a sentinel so no tab shows
    // falsely active AND so clicking any real tab is a genuine value change —
    // leaving viewMode at its old value would make clicking that same-looking
    // tab a no-op (v-model sees no change, so the toggle-sync watcher never fires).
    viewMode.value = 'insights'
  } else {
    viewMode.value = 'monthly'
  }
})

// Watch both route.name AND route.params so month-to-month navigation
// (same name, different params) also updates the remembered month.
watch(() => ({ name: route.name, year: route.params.year, month: route.params.month }), ({ name, year, month }) => {
  if (name === 'monthly') {
    if (year) lastMonthlyYear.value = Number(year)
    if (month) lastMonthlyMonth.value = Number(month)
    viewMode.value = 'monthly'
  } else if (name === 'yearly') {
    viewMode.value = 'yearly'
  } else if (name === 'transactions') {
    viewMode.value = 'transactions'
  } else if (name === 'planner') {
    viewMode.value = 'planner'
  } else if (name === 'savings') {
    viewMode.value = 'savings'
  } else if (name === 'insights') {
    // Same reasoning as onMounted above.
    viewMode.value = 'insights'
  } else {
    viewMode.value = 'monthly'
  }
})

watch(viewMode, (newValue) => {
  if (newValue === 'monthly' && route.name !== 'monthly') {
    router.push({ name: 'monthly', params: { year: lastMonthlyYear.value, month: lastMonthlyMonth.value } })
  } else if (newValue === 'yearly' && route.name !== 'yearly') {
    router.push({ name: 'yearly', params: { year: lastMonthlyYear.value } })
  } else if (newValue === 'transactions' && route.name !== 'transactions') {
    router.push({ name: 'transactions' })
  } else if (newValue === 'planner' && route.name !== 'planner') {
    router.push({ name: 'planner' })
  } else if (newValue === 'savings' && route.name !== 'savings') {
    router.push({ name: 'savings' })
  }
})
</script>

<style scoped>
/* Five 64px tabs and "Sign out" need 392px. Below that, narrow the tabs so everything fits. */
@media (max-width: 391.98px) {
  .tabs-with-sign-out .v-btn {
    min-width: 48px;
    padding: 0;
  }
}
</style>
