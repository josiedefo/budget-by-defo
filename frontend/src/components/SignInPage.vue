<template>
  <v-container class="d-flex justify-center pt-12">
    <v-card max-width="420" width="100%" class="pa-4 text-center">
      <v-card-title>Budget App</v-card-title>
      <v-card-text>
        <v-alert
          v-if="auth.notice"
          :type="auth.notice === 'denied' ? 'error' : 'warning'"
          variant="tonal"
          density="compact"
          class="mb-4 text-left"
          :text="messages[auth.notice]"
        ></v-alert>
        <v-btn color="primary" prepend-icon="mdi-google" @click="auth.signIn">Sign in with Google</v-btn>
      </v-card-text>
    </v-card>
  </v-container>
</template>

<script setup>
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()

const messages = {
  denied: "This account doesn't have access",
  failed: "Sign-in didn't finish. Please try again."
}
</script>
