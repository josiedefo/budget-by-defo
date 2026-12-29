import { defineStore } from 'pinia'
import { ref } from 'vue'
import { authApi } from '@/services/api'

// Read when the module loads, before the router changes the address.
const signInResult = new URLSearchParams(window.location.search).get('signin')
const initialNotice = ['denied', 'failed'].includes(signInResult) ? signInResult : null

export const useAuthStore = defineStore('auth', () => {
  const status = ref('loading') // loading | signedIn | signedOut | unavailable
  const signInRequired = ref(false)
  const expired = ref(false)
  const notice = ref(initialNotice)
  const signOutError = ref(null)

  async function load() {
    status.value = 'loading'
    try {
      const { data } = await authApi.getStatus()
      signInRequired.value = data.signInRequired
      status.value = data.signedIn ? 'signedIn' : 'signedOut'
    } catch (e) {
      status.value = 'unavailable'
    }
  }

  function markExpired() {
    if (status.value === 'signedIn') expired.value = true
  }

  function signIn() {
    window.location.assign('/api/auth/login/google')
  }

  async function signOut() {
    signOutError.value = null
    try {
      await authApi.signOut()
    } catch (e) {
      // 401 or 403 means the session is already unusable, so carry on to the sign-in page.
      if (e.response?.status !== 401 && e.response?.status !== 403) {
        signOutError.value = "Couldn't sign out. Check your connection and try again."
        return
      }
    }
    // A full page load clears all loaded budget data.
    window.location.assign('/')
  }

  return {
    status,
    signInRequired,
    expired,
    notice,
    signOutError,
    load,
    markExpired,
    signIn,
    signOut
  }
})
