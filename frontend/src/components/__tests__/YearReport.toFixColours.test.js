// The "To fix" box is a tonal warning alert, whose own text colour (amber) is unreadable on its pale
// yellow. jsdom does not apply the stylesheets (they use cascade layers), so these tests check the
// classes and rules that decide the colours, and compute contrast from the source values. They do not
// prove what a browser paints.
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { mount, flushPromises, RouterLinkStub } from '@vue/test-utils'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import vuetify from '@/plugins/vuetify' // the app's own theme
import YearReport from '@/components/YearReport.vue'
import yearReportSource from '@/components/YearReport.vue?raw'
import { budgetApi } from '@/services/api'
import { fixtureE } from '../../../tests/yearReportData'

vi.mock('@/services/api', () => ({
  budgetApi: { getYearReport: vi.fn() }
}))

const vuetifyCss = readFileSync(createRequire(import.meta.url).resolve('vuetify/styles'), 'utf8')
const style = yearReportSource.slice(yearReportSource.indexOf('<style'))

const row = (id, type, reason) => ({ id, date: '2024-01-05', merchant: `Shop ${id}`, type, amount: 10,
  sectionName: 'Income', itemName: 'From savings', reason })

/** All four lines, with money in and money out in the lists. */
const data = () => fixtureE({
  purchasesAsDeposits: { amount: 10, transactions: [row(3, 'EXPENSE', 'PURCHASE_AS_DEPOSIT')] },
  missing: { count: 2, moneyOut: 10, moneyIn: 0, noCategoryCount: 1, transactions: [row(1, 'EXPENSE', 'NO_ITEM')] },
  possibleTransfers: { amount: 10, transactions: [row(2, 'INCOME', 'FUND_ONLY')] }
})

let wrapper

async function mountReport() {
  wrapper = mount(YearReport, {
    props: { year: 2024 },
    attachTo: document.body,
    global: { plugins: [vuetify], stubs: { RouterLink: RouterLinkStub } }
  })
  await flushPromises()
}

/** The full report with every expandable part open. */
async function showReport() {
  budgetApi.getYearReport.mockResolvedValue({ data: data() })
  await mountReport()
  for (const button of wrapper.findAll('[aria-expanded="false"]')) await button.trigger('click')
}

async function showError() {
  budgetApi.getYearReport.mockRejectedValueOnce(new Error('Network Error'))
  await mountReport()
}

beforeEach(() => {
  budgetApi.getYearReport.mockReset()
})

afterEach(() => {
  wrapper?.unmount()
  document.body.innerHTML = ''
})

/** Text inside a warning-coloured element that no `text-high-emphasis` element in between recolours. */
function textInWarningColour() {
  const found = []
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
  while (walker.nextNode()) {
    const piece = walker.currentNode.textContent.trim()
    if (!piece) continue
    for (let el = walker.currentNode.parentElement; el; el = el.parentElement) {
      if (el.classList.contains('text-high-emphasis')) break
      if ([...el.classList].some(c => /^(text|bg)-warning$/.test(c))) {
        found.push(piece)
        break
      }
    }
  }
  return found
}

// theme colours are #rrggbb or #rgb
const rgb = hex => {
  const digits = hex.slice(1)
  const full = digits.length === 3 ? [...digits].map(d => d + d).join('') : digits
  return [0, 2, 4].map(i => parseInt(full.slice(i, i + 2), 16))
}
const over = (top, bottom, alpha) => top.map((c, i) => c * alpha + bottom[i] * (1 - alpha))
const luminance = colour => colour
  .map(c => c / 255)
  .map(c => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
  .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0)
const contrast = (a, b) => {
  const [light, dark] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (light + 0.05) / (dark + 0.05)
}

/** The tonal underlay is the warning colour at activated-opacity over the page background. */
function boxBackground() {
  const { colors, variables } = vuetify.theme.current.value
  return over(rgb(colors.warning), rgb(colors.background), variables['activated-opacity'])
}

const overrideColour = name =>
  style.match(new RegExp(`\\.to-fix :deep\\(\\.${name}\\) \\{\\s*color: (#[0-9a-fA-F]{6});`))?.[1]

describe('Load error colours', () => {
  it('message and "Try again" take the body text colour, not the alert\'s', async () => {
    await showError()
    const alert = wrapper.find('.v-alert')
    expect(alert.classes()).toContain('text-warning')
    const content = alert.find('.v-alert__content').element
    expect([...content.children].map(e => e.className)).toEqual(['text-high-emphasis'])
    expect([...content.childNodes].filter(n => n.nodeType === Node.TEXT_NODE && n.textContent.trim())).toEqual([])
    const button = alert.find('button')
    // no colour of its own, so it inherits from the wrapper
    expect(button.classes().filter(c => /^(text|bg)-/.test(c))).toEqual([])
    expect(button.attributes('style') ?? '').not.toContain('color')
    expect(textInWarningColour()).toEqual([])
  })

  it('the text reaches 4.5:1 on the alert background', async () => {
    await showError()
    const { colors, variables } = vuetify.theme.current.value
    const background = boxBackground()
    const colour = over(rgb(colors['on-background']), background, variables['high-emphasis-opacity'])
    expect(contrast(colour, background)).toBeGreaterThanOrEqual(4.5)
  })

  it('wording and button are unchanged, and "Try again" reloads the report', async () => {
    await showError()
    const alert = wrapper.find('.v-alert')
    expect(alert.attributes('role')).toBe('alert')
    expect(alert.text().replace(/\s+/g, ' ').trim()).toBe('Unable to load the report. Try again')
    const button = alert.find('button')
    expect(button.classes()).toEqual(expect.arrayContaining(['v-btn--variant-outlined', 'v-btn--size-small']))
    expect(button.attributes('aria-label')).toBeUndefined()

    budgetApi.getYearReport.mockResolvedValueOnce({ data: data() })
    await button.trigger('click')
    await flushPromises()

    expect(budgetApi.getYearReport).toHaveBeenCalledTimes(2)
    expect(budgetApi.getYearReport).toHaveBeenLastCalledWith(2024)
    expect(wrapper.text()).not.toContain('Unable to load')
    expect(wrapper.text()).toContain('Income and living costs')
  })
})

describe('Warning-coloured elements', () => {
  it('none on the full report holds text in the warning colour', async () => {
    await showReport()
    // the box is there, so the check has something to look at
    expect(wrapper.findAll('.text-warning').map(e => e.classes().find(c => /^v-(alert|chip)$/.test(c))))
      .toEqual(['v-alert'])
    expect(textInWarningColour()).toEqual([])
  })

  it('the check does find warning-coloured text', async () => {
    await showReport()
    wrapper.find('.v-alert .text-high-emphasis').element.classList.remove('text-high-emphasis')
    expect(textInWarningColour()).toContain('To fix')
  })
})

describe('AC-42 / AC-68: the green and red of "Income and living costs"', () => {
  const ownColour = name => style.match(new RegExp(`\\n\\.${name} \\{\\s*color: (#[0-9a-fA-F]{6});`))?.[1]

  it('both are the component\'s own colours, green and red, with at least 4.5:1 on white and on the card', () => {
    const { colors } = vuetify.theme.current.value
    for (const [name, strongest] of [['green', 1], ['red', 0]]) {
      const colour = ownColour(name)
      expect(colour, `scoped rule for .${name}`).toBeTruthy()
      const channels = rgb(colour)
      expect(channels.indexOf(Math.max(...channels)), `.${name} is ${name}`).toBe(strongest)
      expect(contrast(channels, rgb('#ffffff')), `${name} on white`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(channels, rgb(colors.surface)), `${name} on the card`).toBeGreaterThanOrEqual(4.5)
      // no Vuetify rule of the same name competes with it
      expect(vuetifyCss).not.toMatch(new RegExp(`(^|[\\s,}])\\.${name}\\s*[{,]`))
    }
  })

  it('the amounts carry the class and the scope attribute of those rules, and no theme colour', async () => {
    await showReport()
    const [income, livingCosts, , saved] = wrapper.findAll('.calculation .value')
    expect(income.classes()).toContain('green')
    expect(livingCosts.classes()).toContain('red')
    expect(saved.classes()).toContain('green')
    for (const amount of [income, livingCosts, saved]) {
      expect(Object.keys(amount.attributes()).some(a => a.startsWith('data-v-'))).toBe(true)
      expect(amount.classes().filter(c => /success|error/.test(c))).toEqual([])
      expect(amount.attributes('style') ?? '').not.toContain('color')
    }
  })
})

describe('"To fix" box colours', () => {
  beforeEach(showReport)

  it('all of its text takes the body text colour, not the alert\'s', () => {
    const alert = wrapper.find('.v-alert')
    // the premise: the alert itself colours its text amber
    expect(alert.classes()).toContain('text-warning')
    const content = alert.find('.v-alert__content').element
    const box = alert.find('.to-fix')
    expect(box.classes()).toContain('text-high-emphasis')
    expect([...content.children]).toEqual([box.element])
    expect([...content.childNodes].filter(n => n.nodeType === Node.TEXT_NODE && n.textContent.trim())).toEqual([])
    expect(vuetifyCss).toMatch(/\.text-high-emphasis \{\s*color: [^;]*--v-theme-on-background/)
    // nothing inside goes back to a warning colour
    expect(box.findAll('[class*="warning"]')).toHaveLength(0)
    expect(box.findAll('[style*="color"]')).toHaveLength(0)
    expect(style).not.toMatch(/\.to-fix[^{]*\{[^}]*color: [^;]*warning/)
  })

  it('body and reason text have at least 4.5:1 on the box background', () => {
    const { colors, variables } = vuetify.theme.current.value
    const background = boxBackground()
    for (const emphasis of ['high-emphasis-opacity', 'medium-emphasis-opacity']) {
      const colour = over(rgb(colors['on-background']), background, variables[emphasis])
      expect(contrast(colour, background), emphasis).toBeGreaterThanOrEqual(4.5)
    }
    // what the box showed before: far below the limit
    expect(contrast(rgb(colors.warning), background)).toBeLessThan(2)
  })

  it('green and red amounts are overridden with colours of at least 4.5:1', () => {
    const { colors } = vuetify.theme.current.value
    const background = boxBackground()
    const box = wrapper.find('.to-fix')
    for (const [name, theme] of [['text-success', colors.success], ['text-error', colors.error]]) {
      // the lists in the box do use the class the override targets
      expect(box.findAll(`.${name}`).length, name).toBeGreaterThan(0)
      const override = overrideColour(name)
      expect(override, `override for ${name}`).toBeTruthy()
      expect(contrast(rgb(override), background), name).toBeGreaterThanOrEqual(4.5)
      // without the override the theme colour would not pass
      expect(contrast(rgb(theme), background), `theme ${name}`).toBeLessThan(4.5)
    }
    // the override is unlayered; it only wins while Vuetify's colour classes are layered and not !important
    const themeCss = [...document.querySelectorAll('style')].map(s => s.textContent).join('\n')
    expect(themeCss).toMatch(/@layer vuetify-utilities/)
    expect(themeCss).not.toMatch(/\.text-(success|error) \{[^}]*!important/)
    // and the box carries the scope attribute the compiled selector needs
    expect(Object.keys(box.attributes()).some(a => a.startsWith('data-v-'))).toBe(true)
  })

  it('"View" and "Show" take the same font', () => {
    expect(style).toMatch(/\.to-fix :deep\(\.v-btn\) \{\s*font: inherit;/)
    const names = wrapper.find('.to-fix').findAll('.fix-line .v-btn').map(b => b.text())
    expect(names).toEqual(['View', 'Hide', 'Hide', 'Hide', 'Hide'])
  })
})
