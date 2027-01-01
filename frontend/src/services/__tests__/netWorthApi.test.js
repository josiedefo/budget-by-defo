// Spec 2026-12-31-net-worth-and-savings-by-goal, part 1: the calls the net worth screens make.
import { describe, it, expect, vi } from 'vitest'
import { netWorthApi } from '@/services/api'

const client = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() }))

vi.mock('axios', () => ({
  default: {
    create: () => ({ ...client, interceptors: { request: { use: vi.fn() }, response: { use: vi.fn() } } })
  }
}))

describe('netWorthApi', () => {
  it('uses the endpoints of the API table', () => {
    netWorthApi.getAll()
    netWorthApi.addItem({ name: 'Home', owed: false })
    netWorthApi.updateItem(3, { name: 'House', owed: false })
    netWorthApi.deleteItem(3)
    netWorthApi.saveValues({ values: [] })
    expect(client.get).toHaveBeenCalledWith('/net-worth')
    expect(client.post).toHaveBeenCalledWith('/net-worth/items', { name: 'Home', owed: false })
    expect(client.put).toHaveBeenNthCalledWith(1, '/net-worth/items/3', { name: 'House', owed: false })
    expect(client.delete).toHaveBeenCalledWith('/net-worth/items/3')
    expect(client.put).toHaveBeenNthCalledWith(2, '/net-worth/values', { values: [] })
  })
})
