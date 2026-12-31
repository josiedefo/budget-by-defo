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
    savingsBalance: null,
    emergencyFund: null,
    movedInItems: [],
    takenOutItems: [],
    paidFromSavings: { amount: 0, funds: [] },
    needsLink: { amount: 0, transactions: [] },
    possibleTransfers: { amount: 0, transactions: [] },
    incomeSections: [],
    livingSections: [],
    plansTooLow: [],
    plansTooHigh: [],
    missing: { count: 0, moneyOut: 0, moneyIn: 0, noCategoryCount: 0, transactions: [] },
    ...overrides
  }
}

export function balance(overrides = {}) {
  return {
    endDate: '2024-12-31',
    start: 40000,
    end: 45300,
    change: 5300,
    linkedChange: 5000,
    otherChange: 300,
    assumedOpenings: [],
    hasRemovedAccounts: false,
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
    savingsBalance: balance(),
    emergencyFund: fund(),
    movedInItems: [{ sectionName: 'Savings', itemName: 'Emergency', amount: 7000, inSavingsSection: true }],
    paidFromSavings: { amount: 2000, funds: [{ name: null, amount: 2000 }] },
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
    savingsBalance: balance({ endDate: '2023-12-31', end: 47000, change: 7000, linkedChange: 7000, otherChange: 0 }),
    movedInItems: [{ sectionName: 'Savings', itemName: 'Emergency', amount: 9000, inSavingsSection: true }],
    takenOutItems: [{ sectionName: 'Income', itemName: 'From savings', amount: 2000, inSavingsSection: false }],
    paidFromSavings: { amount: 1800, funds: [{ name: 'Vacation', amount: 1800 }] },
    incomeSections: [{ name: 'Income', amount: 100000, share: null,
      items: [{ name: 'Salary', amount: 100000, share: null }] }],
    livingSections: [
      { name: 'Food', amount: 86000, share: 0.9795, items: [{ name: 'Groceries', amount: 86000, share: 0.9795 }] },
      { name: 'Vacation', amount: 1800, share: 0.0205, items: [{ name: 'Flights', amount: 1800, share: 0.0205 }] }
    ],
    ...overrides
  })
}
