# Net worth over the year, and savings by goal

Status: Built

## Problem
The year report opens with "Did we get ahead?", but the first thing the user wants to know is how their net worth
evolved over the year. The app holds only the accounts on the Savings tab, not the home, cars, full retirement and
college balances, mortgage or loans.

"Moved to and from savings" is understandable but not helpful: the same money goes back and forth, so its lists do not
show how the savings were managed.

## What the user wants
- See first in the report how net worth changed from January 1 to now, or to December 31 for a past year.
- See, for each savings goal (fund), what was set aside, what was used and what is left.

## Example
(Numbers are made up.) On January 1, 2026: savings accounts $90,000, home $400,000, cars $20,000, retirement $150,000,
mortgage $280,000, student loan $25,000. Net worth is $355,000. Today it is $381,000, up $26,000: savings +$2,000,
retirement +$18,000, cars -$3,000, mortgage paid down $9,000.

Vacation fund: $10,000 set aside, $8,000 used, $2,000 left. School fund: $15,000 set aside, $12,500 used, closed.

## Must have
- Net worth is everything owned minus everything owed: savings accounts, home, cars, retirement, college accounts,
  mortgage, loans.
- The user can enter dated values for what the app does not hold, about twice a year or less.
- For 2026 the user can enter values for January 1 and for today.
- Net worth comes first in the report. Savings by goal replaces "Moved to and from savings".

## Not now
- Automatic values from banks, home price sites or brokers.
- The next-year planner (piece 2 of `2026-12-30-year-review-and-plan.md`).

## Rules and odd cases
- Nothing is counted twice. Some accounts on the Savings tab, marked External, hold only this year's contributions to a
  retirement or college account, not its full value.
- With two or three values a year, the page must not suggest that the months in between were measured.
- Something bought, sold or paid off during the year.
- A year without values, or with a value for only one end of the year.
- Closed funds, money moved between funds, and money left in no fund.
- A fund's first amount in the app is partly money the user already had, not new saving.

## Constraints
- Pages show only numbers, labels and things to act on. No explanations or footnotes.
- Phone (360 px) and desktop.
- The repository is public: no real figures from the user's budget in specs, tests or commits.

## Assumptions
- One shared list for the household.
- The rest of the report (living costs, plan misses, "To fix") stays.
