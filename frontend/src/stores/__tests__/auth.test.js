import { describe, it, expect, vi, beforeEach } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/services/api'

vi.mock('@/services/api', () => ({
  authApi: { getStatus: vi.fn(), signOut: vi.fn() }
}))

const statusReply = (signInRequired, signedIn) => Promise.resolve({ data: { signInRequired, signedIn } })
const refused = status => Promise.reject(Object.assign(new Error('refused'), { response: { status } }))

describe('auth store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
    vi.unstubAllGlobals()
  })

  it('AC-18: a refusal before anyone is signed in does not count as expiry', async () => {
    const auth = useAuthStore()
    auth.markExpired()
    expect(auth.expired).toBe(false)
    authApi.getStatus.mockReturnValue(statusReply(true, false))
    await auth.load()
    auth.markExpired()
    expect(auth.expired).toBe(false)
  })

  it('AC-18: a refusal while signed in marks the sign-in as expired', async () => {
    authApi.getStatus.mockReturnValue(statusReply(true, true))
    const auth = useAuthStore()
    await auth.load()
    auth.markExpired()
    expect(auth.expired).toBe(true)
  })

  it.each([401, 403])('AC-15: sign-out refused with %i still goes to /', async status => {
    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    authApi.signOut.mockReturnValue(refused(status))
    const auth = useAuthStore()
    await auth.signOut()
    expect(assign).toHaveBeenCalledWith('/')
    expect(auth.signOutError).toBeNull()
  })

  it('AC-15: sign-out that fails on the server stays put', async () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { assign })
    authApi.signOut.mockReturnValue(refused(500))
    const auth = useAuthStore()
    await auth.signOut()
    expect(assign).not.toHaveBeenCalled()
    expect(auth.signOutError).toBe("Couldn't sign out. Check your connection and try again.")
  })
})
