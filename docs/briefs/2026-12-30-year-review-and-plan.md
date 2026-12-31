# Year review and next-year plan

Status: Built (piece 1: year report; piece 2, the next-year planner, not started)

## Problem
At year end the user wants to understand the whole year and then plan the next one. The app shows year totals
by month, and a full year for one item at a time, but no year totals by section or item. Planning works one
month at a time, and copying a month brings over the old planned amounts, even when they were never realistic.

## What the user wants
First a deep understanding of 2026, then a 2027 plan with realistic numbers that reaches a savings goal.
Built in two pieces, the report first.

## Example
(Numbers are made up.) The 2026 report shows Food at $14,200, 19% of spending, $9,000 of it groceries.
Groceries were planned at $600 a month, averaged $750, and went over in 10 of 12 months. The household saved
$12,000: $9,000 moved to savings and $3,000 left over.

For 2027, groceries start at $750 every month and car insurance at $900 in March and September. The user enters
a $15,000 savings goal, sees "plan saves $11,000, $4,000 short", and adjusts items until the gap is closed.
January to December 2027 are then created.

## Must have
**Piece 1: year report**
- Year totals by section and item, largest first, with each one's share of spending.
- Items that repeatedly missed their plan: in how many months, and by how much in total.
- Total saved: money moved to savings plus money left over.
- A visible warning with the number and amount of uncategorized transactions, which no total includes.

**Piece 2: next-year planner**
- Regular items start from their real monthly average. Irregular items keep the months they happened in.
- The user can change any item, for the whole year or for single months.
- One yearly savings goal, with the remaining gap always visible. Saved means the same as in the report.
- Finishing creates all 12 months.

## Not now
- Unusual costs separated from normal months.
- How savings accounts and funds moved over the year compared with their goals.
- Suggestions for where to cut, and goals per savings fund.

## Rules and odd cases
- Today's "Actual Savings" on the Yearly tab counts money moved through the Savings section as an expense, so
  it will differ from the report's total saved. The report must make the difference understandable.

## Constraints
None stated.

## Assumptions
Shown to the user in the summary, without objection:
- The report works for any year, not only 2026.
- Items are matched across months by section and item name, so a renamed item shows up as two.
- Items marked "excluded from budget" stay out of the totals, as they do today.
- If a 2027 month already exists, planning updates its planned amounts and keeps its transactions.
- The review is done mostly on a computer, but the report is readable on a phone.

Not confirmed:
- "Money moved to savings" means the items in the section named Savings.
- The app decides which items are irregular, and the user can correct it.
- January 2027 is started by copying a month as usual, and corrected once the planner exists.
