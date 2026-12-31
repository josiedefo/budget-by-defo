// A utility class that the installed Vuetify does not define fails silently: the layout just has no
// spacing. Every class in the report's templates must be defined by Vuetify (its stylesheet or the
// theme it injects) or by the component's own <style> block.
import { describe, it, expect, beforeAll, afterAll } from 'vitest'
import { mount } from '@vue/test-utils'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { createVuetify } from 'vuetify'
import yearReport from '@/components/YearReport.vue?raw'
import transactionList from '@/components/ReportTransactionList.vue?raw'

// The same entry point the app imports in plugins/vuetify.js
const vuetifyCss = readFileSync(createRequire(import.meta.url).resolve('vuetify/styles'), 'utf8')

let wrapper
let themeCss

beforeAll(() => {
  wrapper = mount({ template: '<div />' }, { global: { plugins: [createVuetify()] } })
  themeCss = [...document.querySelectorAll('style')].map(s => s.textContent).join('\n')
})

afterAll(() => wrapper.unmount())

const defines = (css, name) => new RegExp(`\\.${name}(?![\\w-])`).test(css)
const known = (name, ownCss) => [vuetifyCss, themeCss, ownCss].some(css => defines(css, name))

function classNames(source) {
  const template = source.slice(0, source.indexOf('<script'))
  const fixed = [...template.matchAll(/(?<![:\w-])class="([^"]*)"/g)].flatMap(m => m[1].split(/\s+/))
  // Colour classes chosen in script or in a :class expression
  const chosen = [...source.matchAll(/'(text-[a-z-]+)'/g)].map(m => m[1])
  return [...new Set([...fixed, ...chosen])].filter(Boolean)
}

describe('Year report styling classes', () => {
  it('the check can tell a defined class from an undefined one', () => {
    expect(known('d-flex', '')).toBe(true)
    expect(known('text-success', '')).toBe(true)
    // What the report used at first: not part of the installed Vuetify
    expect(known('column-gap-6', '')).toBe(false)
  })

  it.each([
    ['YearReport.vue', yearReport],
    ['ReportTransactionList.vue', transactionList]
  ])('every class used in %s is defined', (_, source) => {
    const ownCss = source.slice(source.indexOf('<style'))
    const used = classNames(source)
    expect(used.length).toBeGreaterThan(3)
    expect(used.filter(name => !known(name, ownCss))).toEqual([])
  })
})
