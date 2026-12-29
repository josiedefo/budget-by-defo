import { describe, it, expect, vi } from 'vitest'
import axios from 'axios'
import { installAuthInterceptor } from '@/services/authInterceptor'

// A real axios instance; only the network is replaced.
function makeApi(status) {
  const api = axios.create({ baseURL: '/api' })
  api.defaults.adapter = async config => {
    if (status === 200) return { data: 'ok', status, statusText: '', headers: {}, config }
    const error = new Error('request failed')
    if (status) error.response = { status, data: {} }
    throw error
  }
  const onSignedOut = vi.fn()
  installAuthInterceptor(api, onSignedOut)
  return { api, onSignedOut }
}

describe('installAuthInterceptor', () => {
  it.each([401, 403])('AC-18: reports a %i on any method and still rejects', async status => {
    const { api, onSignedOut } = makeApi(status)
    for (const send of [() => api.get('/a'), () => api.post('/a'), () => api.put('/a'), () => api.delete('/a')]) {
      await expect(send()).rejects.toMatchObject({ response: { status } })
    }
    expect(onSignedOut).toHaveBeenCalledTimes(4)
  })

  it('AC-18: reports a refused request even when the caller swallows the error', async () => {
    const { api, onSignedOut } = makeApi(401)
    try {
      await api.post('/savings/accounts', {})
    } catch {}
    expect(onSignedOut).toHaveBeenCalledTimes(1)
  })

  it.each([200, 400, 404, 500, undefined])('AC-18: leaves status %s alone', async status => {
    const { api, onSignedOut } = makeApi(status)
    await api.get('/a').catch(() => {})
    expect(onSignedOut).not.toHaveBeenCalled()
  })
})
