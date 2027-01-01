// Report responses in the shape of the spec's API section, with the figures of fixtures E and V.

export function baseReport(overrides = {}) {
  return {
    year: 2024,
    hasBudgets: true,
    earnedIncome: 0,
    livingCosts: 0,
    leftOver: 0,
    movedIn: 0,
    takenOut: 0,
    totalSaved: 0,
    savingsRate: null,
    netWorth: null,
    emergencyFund: null,
    savingsGoals: null,
    needsLink: { amount: 0, transactions: [] },
    possibleTransfers: { amount: 0, transactions: [] },
    purchasesAsDeposits: { amount: 0, transactions: [] },
    incomeSections: [],
    livingSections: [],
    plansTooLow: [],
    plansTooHigh: [],
    missing: { count: 0, moneyOut: 0, moneyIn: 0, noCategoryCount: 0, transactions: [] },
    ...overrides
  }
}

/** `netWorth` of a report: savings accounts and nothing entered yet, unless overridden. */
export function netWorth(overrides = {}) {
  const endDate = overrides.endDate ?? '2024-12-31'
  return {
    startDate: `${Number(endDate.slice(0, 4)) - 1}-12-31`,
    endDate,
    savings: savings(),
    items: [],
    start: null,
    end: null,
    change: null,
    ...overrides
  }
}

export function savings(overrides = {}) {
  return { start: 40000, end: 45300, change: 5300, ...overrides }
}

/** A row of `netWorth.items`. Amounts are positive; `change` is the effect on net worth. */
export function netItem(id, name, start, end, extra = {}) {
  const owed = extra.owed ?? false
  return {
    id,
    name,
    owed,
    start,
    startValueDate: start == null ? null : '2023-12-31',
    end,
    endValueDate: end == null ? null : '2024-12-31',
    change: start == null || end == null ? null : owed ? start - end : end - start,
    ...extra
  }
}

/** The spec's fixture N as the report returns it. */
export function fixtureN(overrides = {}) {
  return netWorth({
    savings: savings({ start: 90000, end: 92000, change: 2000 }),
    items: [
      netItem(1, 'Home', 400000, 400000),
      netItem(2, 'Cars', 20000, 17000),
      netItem(3, 'Retirement', 150000, 168000),
      netItem(4, 'Mortgage', 280000, 271000, { owed: true }),
      netItem(5, 'Student loan', 25000, 25000, { owed: true, endValueDate: '2023-12-31' })
    ],
    start: 355000,
    end: 381000,
    change: 26000,
    ...overrides
  })
}

/** A row of `savingsGoals.goals`; `setAside` and `left` follow from the parts unless given. */
export function goal(fundId, name, parts = {}) {
  const { start = 0, deposits = 0, movedIn = 0, movedOut = 0, used = 0, released = 0 } = parts
  const setAside = deposits + movedIn - movedOut
  return {
    fundId, name, closed: false, deleted: false,
    start, deposits, movedIn, movedOut, setAside, used, released,
    left: start + setAside - used - released,
    ...parts
  }
}

/** The goals of the spec's fixture G for 2024, in the report's order. */
export function fixtureG(overrides = {}) {
  return {
    goals: [
      goal(4, 'Car', { deposits: 1000, movedIn: 3000, used: 500 }),
      goal(3, 'Extra', { start: 5000, movedOut: 3000 }),
      goal(1, 'Vacation', { deposits: 10000, used: 8000 }),
      goal(2, 'School', { deposits: 15000, used: 12500, released: 2500, closed: true })
    ],
    notInFund: { start: 85000, end: 84500 },
    ...overrides
  }
}

export function fund(overrides = {}) {
  return {
    names: ['Emergency fund'],
    balance: 22000,
    target: 30000,
    progress: 0.7333,
    monthsAveraged: 1,
    averageMonthlyLivingCosts: 88000,
    monthsCovered: 0.3,
    ...overrides
  }
}

export function fixtureE(overrides = {}) {
  return baseReport({
    earnedIncome: 100000,
    livingCosts: 88000,
    leftOver: 3000,
    movedIn: 7000,
    totalSaved: 10000,
    savingsRate: 0.1,
    netWorth: netWorth(),
    emergencyFund: fund(),
    needsLink: {
      amount: 2000,
      transactions: [{ id: 42, date: '2024-01-05', merchant: 'Vanguard', type: 'EXPENSE', amount: 2000,
        sectionName: 'Savings', itemName: 'Roth IRA', reason: 'NO_LINK' }]
    },
    incomeSections: [{ name: 'Income', amount: 100000, share: null,
      items: [{ name: 'Salary', amount: 100000, share: null }] }],
    livingSections: [
      { name: 'Food', amount: 86000, share: 0.9773, items: [{ name: 'Groceries', amount: 86000, share: 0.9773 }] },
      { name: 'Vacation', amount: 2000, share: 0.0227, items: [{ name: 'Trip', amount: 2000, share: 0.0227 }] }
    ],
    ...overrides
  })
}

export function fixtureV(overrides = {}) {
  return baseReport({
    year: 2023,
    earnedIncome: 100000,
    livingCosts: 87800,
    leftOver: 5200,
    movedIn: 9000,
    takenOut: 2000,
    totalSaved: 12200,
    savingsRate: 0.122,
    netWorth: netWorth({ endDate: '2023-12-31', savings: savings({ end: 47000, change: 7000 }) }),
    incomeSections: [{ name: 'Income', amount: 100000, share: null,
      items: [{ name: 'Salary', amount: 100000, share: null }] }],
    livingSections: [
      { name: 'Food', amount: 86000, share: 0.9795, items: [{ name: 'Groceries', amount: 86000, share: 0.9795 }] },
      { name: 'Vacation', amount: 1800, share: 0.0205, items: [{ name: 'Flights', amount: 1800, share: 0.0205 }] }
    ],
    ...overrides
  })
}
