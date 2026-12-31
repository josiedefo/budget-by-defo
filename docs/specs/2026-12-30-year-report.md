# Year report

Status: Approved

Brief: `docs/briefs/2026-12-30-year-review-and-plan.md`, piece 1 only.

## Approved change: simpler page
The user found the built page confusing, with too many words. Everything not marked **[CHANGED]** is already built;
build only the marked parts.

- Text stays only if it is a number, a label or something to act on. All footnotes and explanations go.
- "Annual summary" and "Did we get ahead?" become one card, so each main figure appears once.
- "Total saved" is shown as **"Saved from income"**. Savings balance and emergency fund get their own card.
- All warnings move to one "To fix" box at the top, shown only when there is something to fix.
- "Left over" leaves the report. Each plan list shows its 5 largest misses, then "Show all".
- Two layout faults are fixed: extra space around headings and lists, and bars that do not line up.

**Frontend only.** No backend, calculation or API change.

## Goal
On the Yearly tab the user can open a report that shows, for a whole year: how much was saved, the savings balance and
emergency fund, where the money went, which plans were repeatedly wrong, and what needs fixing. Without it, the app
only has year totals by month and one item at a time.

## Chosen approach
A "Months | Report" switch on the Yearly tab, at `/budget/:year?view=report`, fed by one read-only endpoint.

- Turned down: a separate `/report/:year` page. It touches tab handling and is a step away from the figures it
  must be compared with.

**Savings:** each link has one job. Links to savings *accounts* decide what moved to or from savings, because accounts
hold the real money. Links to *funds* only explain which spending was paid from savings.

- Turned down: recognising savings only by the "Savings" section name. The user records savings by linking.
- Turned down: using the fund link when there is no account link. A transfer out of savings and the purchases it pays
  for are different transactions, linked to an account and to a fund. Treating both links alike mixes them up.
- Turned down: using account balance changes as total saved. They include corrections and interest, and miss money
  left over. They are shown on their own, as the change in "Savings accounts".

**Look [CHANGED]:** "Three questions, few words". One page, top to bottom, with every answer visible without a click.
"Saved from income" is the result of a visible subtraction; the account balance is in another card, with its change in
a neutral colour. That keeps the two numbers apart without explaining them.

- Turned down: one line per question, opened by tapping. It hides the spending breakdown.
- Turned down: one statement from income through every section to the result. The main answer comes last.
- Turned down earlier: a dashboard in two columns, and one tab per question.

## Out of scope
- Full net worth (home, car, retirement and main accounts, mortgage, loans). The app has none of these balances, so
  the report shows the savings balance only. Net worth may become its own feature.
- Net cash flow. With living costs as the expenses, it would repeat total saved, apart from money needing a link.
- The next-year planner, unusual costs, how funds moved over the year, suggestions for cuts.
- A "counts as savings" mark on items, and a link-status filter on the Transactions page.
- Changing the "Actual Savings" figure on the Months view, or the link dialogs' defaults.
- **[CHANGED]** Removing the backend fields the page no longer shows (see "API").

## Definitions
All rules below use these terms. **[CHANGED]** The page words some of them differently:

| Term here | On the page |
|---|---|
| Total saved | "Saved from income" |
| Needs an account link | "To link" |
| Moved in / taken back out | "Put in" / "Taken out" |
| Paid from savings | "Spent from savings" |
| Left over | Not shown |

**Counted transaction**: dated in the year, has a budget item, that item belongs to the budget of the
transaction's own year and month, and the item is not excluded from budget. These are exactly the transactions
in today's yearly totals.

**Account link**: the transaction's savings account event, `DEPOSIT` or `WITHDRAWAL`.
**Fund link**: its savings fund event, `DEPOSIT_ALLOCATED` (a deposit) or `WITHDRAWAL`.
A transaction can have one of each. If there is an account link, it alone decides the treatment.

**Savings section**: a non-income section whose trimmed name equals "Savings", ignoring case.

Each counted transaction gets the first treatment that matches:

| # | Type | Links and place | Treatment |
|---|---|---|---|
| 1 | Expense | Account deposit | **Moved in** |
| 2 | Expense | Account withdrawal | Living cost, **paid from savings** |
| 3 | Expense | Fund withdrawal | Living cost, **paid from savings** |
| 4 | Expense | Fund deposit | **Needs an account link** |
| 5 | Expense | No link, in the Savings section | **Needs an account link** |
| 6 | Expense | No link, elsewhere | Living cost |
| 7 | Income | Account withdrawal | **Taken back out** |
| 8 | Income | Account deposit | Ordinary, already in left over |
| 9 | Income | No account link, in the Savings section | **Taken back out** |
| 10 | Income | Fund withdrawal, in an income section | Ordinary income, listed as a possible transfer |
| 11 | Income | Anything else | Ordinary |

- "Ordinary" income raises income in an income section, and lowers living costs elsewhere, as a refund does.
- "Needs an account link" is neither saved nor a living cost.
- Row 9 is the one case where the section decides without an account link. Income filed under Savings is money
  coming back, and leaving it in left over would raise total saved. Adding the withdrawal link changes nothing.
- Row 10 is probably a transfer from savings linked to the fund instead of the account. Fund links never change total
  saved, so it stays income and the report points it out.
- For "paid from savings", name the fund if the fund link is a withdrawal; otherwise the fund is unknown. A
  transaction with both links counts once.

**Possible transfer**: a counted income transaction in an income section, without an account *withdrawal* link, that
matches one of these. It is only a warning: the treatment above and every total stay the same.

| First match | Reason |
|---|---|
| Its item has a **transfer name**, and it is linked as an account deposit (row 8) | `LINKED_AS_DEPOSIT` |
| It has no account link, and a fund withdrawal link, whatever the item's name (row 10) | `FUND_ONLY` |
| Its item has a transfer name, and it has no account link (row 11) | `FUND_ONLY` with a fund link, otherwise `POSSIBLE_TRANSFER` |

- **Transfer name**: the trimmed item name starts with the word "From" and later has the word "saving", "savings", "fund"
  or "funds". Ignore case and match whole words, so "From Tax Refund" does not match.
- Flagged: "From Njangui Savings", "From Emergency Savings", "From Buying Car Fund", "From Extra Savings", "From Vacation
  Savings", "From savings". Not flagged: "Josie Salary", "Patrick Salary", "From Taxes", "Interest from savings".
- A deposit link on such an item is flagged because it is probably the wrong direction: the bulk link dialogs start on
  "Deposit". Under any other name, a deposit link is trusted.
- Turned down: any name starting with "From" (flags "From Taxes"); any name with "savings" (flags interest); any item that
  also holds linked withdrawals (flags salary in the same item); matching account and fund names (breaks when they
  are renamed, and adds nothing for the names in use).

**Totals**
- `leftOver` = actual income - actual expenses, identical to the Months view's Total Actual Savings.
- `movedIn`, `takenOut`, `needsLink` = the sums of those treatments.
- `totalSaved` = `leftOver` + `movedIn` - `takenOut`.
- Living cost of an expense item = actual - moved in + taken back out - needs link. `livingCosts` = their sum.
- Earned amount of an income item = actual + moved in - taken back out + needs link. `earnedIncome` = their sum.
- Therefore `earnedIncome` - `livingCosts` - `needsLink` = `totalSaved`, always and exactly.
- `paidFromSavings` = the sum of rows 2 and 3. Information only; it never changes another figure.

**Savings balance and emergency fund**
- `savingsRate` = `totalSaved` / `earnedIncome`; none when income is zero or less.
- **End date**: December 31 for a past year, today for the current year. A future year has no savings balance and no
  emergency fund.
- **Opening balance**: an account's first event (lowest id), when it is a deposit without a transaction and its note is
  "Initial balance", which the app writes when an account is added with money in it. An account has at most one.
- **An opening balance counts as if it had always been there.** The user decided that an account added in March with
  $15,000 also had $15,000 on January 1. It is therefore never part of a change.
- **Account balance on a date** = the current balance minus the net of all events dated after it, *except the opening
  balance, which is never taken off*. Never use `balanceAfter`, which goes stale when events are edited, deleted or
  back-dated. Every balance change in the app writes, edits or removes a matching event, so this is reliable, and it
  always starts from the balance on the Savings tab.
- It follows that an account's balance before it was added is its opening balance, plus any events back-dated to before
  that date. Each event counts once, on its own date. The balance depends only on the date, so December 31 of
  one year always equals January 1 of the next.
- **Savings balance**: the sum over active accounts, at the end of December 31 of the year before (shown as "Jan 1") and on
  the end date. The change is the second minus the first, so an event on January 1 is part of the change.
- A past year has no savings balance if no active account has any event dated on or before its December 31. Every
  figure would be assumed.
- **The change splits exactly** into `linkedChange` (events with a transaction) and `otherChange` (the rest, without
  opening balances).
- **Assumed opening balance**: one dated on or after January 1 of the report's year. The API lists it; the page
  does not **[CHANGED]**.
- **Emergency fund**: active, non-system funds whose name contains "emergency", ignoring case, on the end date. Leave out a
  fund closed on or before the end date, and one created after it that has no events up to it. Several funds are added
  together; the target is shown only if each has one above zero.
- Fund balances work back the same way, with no exception: a fund always starts at $0 and has no opening balance. Deposits and `REALLOCATION_IN` add; `WITHDRAWAL`, `REALLOCATION_OUT`, `PAYOUT` and
  `CLOSE_RELEASE` subtract.
- **Months covered** = fund balance / average monthly living costs. The average uses months that are over and have at least
  one counted transaction, so empty months and the unfinished current month do not lower it. None when there is no such
  month or their living costs are zero or less.

### Fixture E: missing link and a purchase straight from savings
Everything is dated January 2024 unless stated; none of the items is excluded. Use one fixture at a time, with no
other savings accounts or funds.

| Transaction | Section / item | Type | Amount | Link | Treatment |
|---|---|---|---|---|---|
| Salary | Income / Salary | Income | 100,000 | none | income |
| Groceries | Food / Groceries | Expense | 86,000 | none | living cost |
| Transfer | Savings / Emergency | Expense | 7,000 | account deposit | moved in |
| Roth IRA | Savings / Roth IRA | Expense | 2,000 | none | needs an account link |
| Trip | Vacation / Trip | Expense | 2,000 | account withdrawal | living cost, paid from savings |

The account was added with an opening balance of $40,000 as of December 31, 2023. The user also logs a $300 interest
deposit directly on the Savings tab, with no transaction. The fund "Emergency fund" has a target of $30,000 and
a $22,000 deposit logged on the Savings tab.

- `leftOver` = 100,000 - (86,000 + 7,000 + 2,000 + 2,000) = **3,000**
- `movedIn` 7,000, `takenOut` 0, `totalSaved` = 3,000 + 7,000 = **10,000**
- `livingCosts` = 86,000 + 2,000 = **88,000**, `needsLink` = 2,000, and 100,000 - 88,000 - 2,000 = 10,000
- `paidFromSavings` = 2,000, fund unknown
- Shares: Food 97.7%, Vacation 2.3%. Savings has no living costs, so it is not ranked.
- Savings balance: 40,000 to 45,300, a change of +5,300: +5,000 linked (7,000 - 2,000), +300 other
- `savingsRate` = 10,000 / 100,000 = 10.0%
- Emergency fund: 22,000 of 30,000 = 73%. Only January has transactions, so it covers 22,000 / 88,000 = 0.25, shown as
  0.3 months.

### Fixture V: a vacation paid through a transfer
Everything is dated January 2023 unless stated; none of the items is excluded. The account was added with an opening
balance of $40,000 as of December 31, 2022, and $5,000 was put in the fund "Vacation" that day. There is no emergency
fund.

| Transaction | Section / item | Type | Amount | Link | Treatment |
|---|---|---|---|---|---|
| Salary | Income / Salary | Income | 100,000 | none | income |
| Everyday costs | Food / Groceries | Expense | 86,000 | none | living cost |
| Transfer in | Savings / Emergency | Expense | 9,000 | account deposit | moved in |
| Transfer back | Income / From savings | Income | 2,000 | account withdrawal | taken back out |
| Flights | Vacation / Flights | Expense | 1,800 | withdrawal from fund "Vacation" | living cost, paid from savings |

- `leftOver` = 102,000 - (86,000 + 9,000 + 1,800) = **5,200**
- `totalSaved` = 5,200 + 9,000 - 2,000 = **12,200**
- `earnedIncome` = 102,000 - 2,000 = 100,000, `livingCosts` = 87,800, `needsLink` = 0, and 100,000 - 87,800 = 12,200
- `paidFromSavings` = 1,800, all from Vacation. The $200 not spent is still in left over.
- Savings balance: 40,000 to 47,000, a change of +7,000, all linked (9,000 - 2,000)
- `savingsRate` = 12,200 / 100,000 = 12.2%

## Acceptance criteria

Amounts leave out ".00" here; the page shows cents. "API" marks results that are checked in the response, because the
page does not show them. Those behaviours are already built and tested.

**Savings accounts**
- AC-45 **[CHANGED]**: Given fixture E, then "Savings accounts" shows Jan 1 $40,000, Dec 31 $45,300 and Change +$5,300.
- AC-46 **[CHANGED]**: Given fixture V, then it shows Jan 1 $40,000, Dec 31 $47,000 and Change +$7,000, with no emergency
  fund.
- AC-47 **[CHANGED]**: Given fixture E, then the emergency fund shows a bar with 73% and "$22,000 of $30,000, 0.3 months of
  living costs".
- AC-48 **[CHANGED]**: Given a past year with $7,000 of living costs in each of 10 months, two budgets without transactions,
  and an emergency fund of $21,000 without a target, then it shows "$21,000, 3.0 months of living costs", without bar
  or percentage.
- AC-49: Given fixture E, when a $500 account deposit dated 2025 is logged and then a $1,000 one dated June 1, 2024, then
  Dec 31, 2024 is $46,300 and Jan 1 is still $40,000. When the $1,000 is edited to $600, Dec 31 is $45,900.
- AC-50 **[CHANGED]**: Given fixture E and a second account, "Online savings", added with $5,000 as of March 1, 2024, then
  Jan 1 is $45,000, Dec 31 is $50,300 and the change is +$5,300. The page does not mention the opening balance or name
  the account.
- AC-59: Given only one account, added with $15,000 as of March 1 of a past year, and a $1,000 deposit in June, then Jan 1
  is $15,000, Dec 31 is $16,000 and the change is +$1,000.
- AC-60: Given AC-50, then the 2023 report shows Jan 1 $45,000, Dec 31 $45,000 and Change $0; the 2025 report's Jan 1 is
  $50,300; and the 2022 report has no savings balance. API: the 2023 `assumedOpenings` name both accounts. **[CHANGED]**
- AC-61: Given only one account, added with $5,000 as of March 1, 2024, and a $500 expense dated February 1, 2024 linked to it
  as a deposit, then Jan 1 is $5,000, Dec 31 is $5,500 and the change is +$500. API: all of it is
  `linkedChange`. **[CHANGED]**
- AC-62: Given only one account, added with $0 in a past year, and a $700 deposit logged that year, then Jan 1 is $0 and
  the change is +$700. API: `assumedOpenings` is empty. **[CHANGED]**
- AC-63: Given AC-50, when the $5,000 opening entry is edited to $6,000, then Jan 1 is $46,000, Dec 31 is $51,300 and the
  change is still +$5,300. When instead its note is changed, Jan 1 is $40,000 and the change is +$10,300. API: the
  $5,000 is in `otherChange`. **[CHANGED]**
- AC-51: Given the current year, then the second date reads "Today" (except on December 31), and an event dated
  tomorrow is not in the balance or the change. Given a past year, it reads "Dec 31".
- AC-52 **[CHANGED]**: Given an account removed from the Savings tab, then it is in neither balance, and the page has no note.
- AC-53 **[CHANGED]**: Given funds "Emergency" with $10,000 of $15,000 and "emergency - car" with $5,000 and no target, then
  the emergency fund shows $15,000 without bar or percentage, and "Emergency, emergency - car" below it.
- AC-54: Given fixture E, when a $2,000 withdrawal dated 2025 is logged from the emergency fund and the fund is then
  closed with a date later in 2025, then the 2024 report still shows $22,000 and the 2025 report has no emergency
  fund line. Moving money from it to another fund later also leaves the 2024 figure unchanged.
- AC-55 **[CHANGED]**: Given income of zero or less, then no percentage is shown below "Saved from income". Given living costs
  of zero or less, then the emergency fund shows no months.
- AC-56: Given the current year, then the current month's living costs do not affect the months covered.
- AC-57 **[CHANGED]**: Given a future year, or a year with neither a savings balance nor an emergency fund, then there is
  no "Savings accounts" card. Without active accounts there is no savings balance.
- AC-58 **[CHANGED]**: Given fixture E, then "Income", "Living costs" and "Saved from income" each appear once as a figure label
  on the page.
- AC-77 **[CHANGED]**: Given an emergency fund but no savings balance, then the card is titled "Emergency fund" and shows no
  Jan 1, Dec 31 or Change.
- AC-82 **[CHANGED]**: Given a change of -$1,500.00 and total saved of -$6,000.00, then both show a minus sign, the change is not
  red or green, and total saved is red. A change of zero shows "$0.00" without a sign.

**Saved**
- AC-1 **[CHANGED]**: Given fixture V, when the 2023 report opens, then "Did we get ahead?" shows Income $100,000, Living costs
  $87,800, Saved from income $12,200 and "12.2% of income". "Left over" and "Total saved" are nowhere on the page.
- AC-2 **[CHANGED]**: Given fixture V, then "Moved to and from savings" lists "Spent from savings" $1,800 with Vacation $1,800;
  "From savings" is not in "Income by source"; and there is no "To link" term.
- AC-3 **[CHANGED]**: Given fixture E, when the 2024 report opens, then it shows Income $100,000, Living costs $88,000, To link
  $2,000, Saved from income $10,000 and "10.0% of income". "Put in" is $7,000 and there is no "Taken out".
- AC-4 **[CHANGED]**: Given fixture E, then "Spent from savings" is $2,000, with "No fund" $2,000.
- AC-5 **[CHANGED]**: Given fixture E, when "Show" is clicked next to "$2,000 to link to a savings account" in "To fix", then the
  Roth IRA transaction is listed as "Not linked", and clicking it opens it on the Transactions page.
- AC-6 **[CHANGED]**: Given fixture E, when the Roth IRA transaction is linked as an account deposit and the report is reopened,
  then "Put in" is $9,000, "Saved from income" is $12,000, living costs are still $88,000, and "To link" and the "To
  fix" box are gone.
- AC-7: Given fixture E, when the Roth IRA transaction is instead linked only as a fund deposit, then every total stays
  as in AC-3 and the transaction is still listed.
- AC-8: Given fixture E plus a $400 income transaction on Savings / Emergency without a link, then taken
  back out is $400 and total saved is still $10,000. Linking it as an account withdrawal changes nothing. API:
  `leftOver` is $3,400. **[CHANGED]**
- AC-9 **[CHANGED]**: API: given any year, then `leftOver` equals Total Actual Savings on the Months view.
- AC-10: Given a $500 expense with an account deposit and a fund deposit, then moved in rises by $500, not $1,000.
- AC-11: Given a $500 expense in Misc / Transfer with only a fund deposit link, then it is listed as needing an account
  link and is absent from Misc's living costs, and moved in is unchanged.
- AC-12: Given a $400 income transaction linked as an account withdrawal, then taken back out rises by $400, and
  total saved is the same as if the transaction did not exist.
- AC-13: Given a $50 income transaction linked as an account deposit, then moved in is unchanged and total saved
  rises by $50, once.
- AC-14: Given a $600 expense under Vacation with an account withdrawal and a withdrawal from fund "Vacation", then
  living costs and paid from savings each rise by $600, once, under "Vacation"; taken back out is unchanged.
- AC-15: Given a $300 expense with an account deposit and a fund withdrawal, then it is moved in, and it is not in paid
  from savings.
- AC-16 **[CHANGED]**: Given a $700 income transaction on Income / Salary with only a fund withdrawal link, then it counts as
  income, and "To fix" shows "$700 may be a transfer from savings" and lists it as "Only linked to a fund".
- AC-64 **[CHANGED]**: Given fixture V plus a $1,000 income transaction on Income / From savings without a link, then income is
  $101,000 and total saved is $13,200. "To fix" shows "$1,000 may be a transfer from savings" and lists only that
  transaction, without a reason. Clicking it opens it on the Transactions page. The linked $2,000 is not listed. API:
  `leftOver` is $6,200 and the reason is `POSSIBLE_TRANSFER`.
- AC-65 **[CHANGED]**: Given AC-64, when the $1,000 is linked as an account withdrawal and the report is reopened, then the "To
  fix" box is gone, income is $100,000, taken back out is $3,000 and total saved is $12,200.
- AC-66 **[CHANGED]**: Given AC-64, when the $1,000 is instead linked as an account deposit, then income and total saved stay as
  in AC-64, and it is still listed, as "Linked as a deposit". Linked only as a fund deposit, it is listed as "Only
  linked to a fund".
- AC-67: Given one unlinked $100 income transaction on each of the Income items "From Njangui Savings", "From
  Emergency Savings", "From Buying Car Fund", "from extra savings", "From Taxes", "From Tax Refund", "Josie Salary" and
  "Interest from savings", then the line shows $400 and lists only the first four.
- AC-68: Given AC-64 plus the transaction of AC-16, then there is one line, for $1,700, listing two transactions, each
  once.
- AC-69: Withdrawn. The hint in the summary is gone; AC-73 covers when the line shows. **[CHANGED]**
- AC-70: Given unlinked transactions on an item "From savings" that are expenses, or on an excluded item, or in the
  Savings section, or dated in another month than their item, then none is a possible transfer. The last appears only
  among the transactions not counted.
- AC-17: Given fixture V plus a $300 income transaction on Vacation / Flights without a link, a refund, then living
  costs are $87,500, total saved is $12,500 and paid from savings is still $1,800.
- AC-18: Given a $300 expense linked as an account deposit whose item is excluded, or that has no category, then moved
  in is unchanged by it. An unlinked expense on an excluded Savings item does not need an account link.
- AC-19 **[CHANGED]**: Given a $250 expense in Misc / Transfer linked as an account deposit, then it is listed under "Put in"
  with the chip "Not under Savings", and is absent from Misc's living costs.
- AC-20: Withdrawn. "Why this differs from total saved" is removed. **[CHANGED]**
- AC-71 **[CHANGED]**: Given fixture E at 1280 px, then the four terms stand side by side with "-", "-" and "=" before the second,
  third and fourth. Given fixture V, there are three terms. At 360 px each term is a line of its own, with the amounts
  aligned at the right and a rule above "Saved from income".
- AC-75 **[CHANGED]**: Given fixture V, when "Income by source" is opened, then it lists Salary $100,000. Without income it is
  hidden.
- AC-76 **[CHANGED]**: Given fixture V, when "Moved to and from savings" is opened, then it shows "Put in" $9,000 with Savings /
  Emergency, "Taken out" $2,000 with Income / From savings, and "Spent from savings" $1,800 with Vacation, in that
  order. A group without rows is hidden, and without any group the whole part is hidden.

**Where it went**
- AC-21 **[CHANGED]**: Given fixture E, then Food ($86,000, 97.7%) is listed before Vacation ($2,000, 2.3%), and neither Savings nor
  Income is listed.
- AC-22: Given "Food / Groceries" in January and "food / GROCERIES" in February, then they form one row.
- AC-23: Given an expanded section, when an item is clicked, then its Insights page for that year opens, and
  browser Back returns to the report.
- AC-24: Given total living costs of zero or less, then shares show "-" and nothing fails. Without any
  living costs to list, the card is hidden **[CHANGED]**.
- AC-79 **[CHANGED]**: Given sections of $45,000.00 and $5.00 at 1280 px, then all bar tracks start at the same horizontal
  position and are equally wide, to within 1 px. The same holds at 360 px.

**Plan misses**
- AC-25 **[CHANGED]**: Given groceries planned at $600 in all 12 months of a past year, at $750 actual in ten and $600 in two,
  then "Planned too low" shows "10 of 12 months", "$1,500 over" and "average $725, plan $600".
- AC-26: Given a $600 plan, then $660 is not a miss and $661 is. Given a $50 plan, $69 is not a miss and $70 is.
- AC-27: Given no plan, then $20 of spending is a miss and $19.99 is not.
- AC-28: Given two misses in a direction, then the item is not listed for that direction; three list it.
- AC-29 **[CHANGED]**: Given an item planned at $200 and $100 actual in 4 months, then "Planned too high" shows 4 months and
  $400 under.
- AC-30 **[CHANGED]**: Given salary above plan, or a Savings item above plan, in 5 months, then neither is listed. Below plan
  in 3 or more months, each is listed under "Planned too high" with its section name and no chip. API: `kind` is
  `INCOME` or `SAVINGS`.
- AC-31: Given a Savings item planned at $250 with $250 of unlinked expenses every month, then it is not a plan miss.
- AC-32: Given Income / Salary planned at $5,000, and in each of 3 months $4,000 of pay plus a $1,000 transfer linked as
  an account withdrawal on that same item, then Salary is listed with 3 months and $3,000 under.
- AC-33: Given Income / From savings planned at $500 in 4 months and holding only transfers linked as account
  withdrawals, then it is never listed as a plan miss.
- AC-34: Given the current year, then months that have not started are never misses.
- AC-74 **[CHANGED]**: Given 7 items planned too low and 6 too high, then each list shows its 5 with the largest amounts and its
  own "Show all". Clicking the first shows all 7, largest first, changes that button to "Show fewer" and leaves the
  other list at 5. "Show fewer" returns to 5. After a year change both lists show 5 again. With 5 items there is no
  button.
- AC-80 **[CHANGED]**: Given misses in one direction only, then the other heading is hidden. Given none, then the card shows only
  "No repeated misses."

**To fix**
- AC-35 **[CHANGED]**: Given one $80 expense without a category, one $30 income with a section but no item, and one $45 expense
  dated March whose item belongs to February, then "To fix" shows "3 transactions not counted: $125 out, $30 in", "1
  without a category" and "2 other".
- AC-36 **[CHANGED]**: Given AC-35, when "View" is clicked, then Transactions opens with "Uncategorized only" on and the year's
  first and last day as dates. "Show" lists the other two as "No budget item" and "Wrong month", and each opens its
  own transaction.
- AC-37 **[CHANGED]**: Given no transactions left out, then "not counted" is not shown. Transactions on excluded items never
  count as left out.
- AC-73 **[CHANGED]**: Given any combination of transactions not counted, an amount to link and possible transfers, then the box
  shows exactly those lines, in that order. Given none, then there is no box, title or empty space.
- AC-81 **[CHANGED]**: Given one $45 expense in the wrong month and nothing else, then the box reads "1 transaction not counted:
  $45 out" and "1 other", with no "in" amount and no "without a category".

**Page**
- AC-38: Given the Months view, when Report is chosen, then the address gains `?view=report`; reload keeps the report,
  and changing year keeps the report and shows that year.
- AC-39: Given `/budget/2026` without a query, then the Months view looks and works as today, apart from the switch,
  and the report is not requested.
- AC-40 **[CHANGED]**: Given a year with no budgets, then the page shows, in this order and only where there is something: "To
  fix", "Savings accounts" with the fund without months, and always "No budgets created for <year> yet." The three
  question cards are hidden.
- AC-41 **[CHANGED]**: Given the server cannot be reached, then "Unable to load the report." with "Try again" is shown.
- AC-42 **[CHANGED]**: At 360 px wide, with every part open, amounts up to $1,234,567.89 and a 40-letter item name without spaces,
  the page does not scroll sideways and no text is cut off.
- AC-43: Using only the keyboard, every expandable row can be opened and every link followed, and expandable rows
  report whether they are open.
- AC-44: `GET /api/budgets/1800/report` returns 400.
- AC-72 **[CHANGED]**: Given fixture E with every part open, then none of these is on the page: "Annual summary", "Why this
  differs", "was added on", "Accounts removed", "How total saved", "Made up of", "Left over", "averaged", "A month is
  a miss", "Item pages show", "part of the savings balance", "If this was a purchase".
- AC-78 **[CHANGED]**: Given the report with every part open, then every `h2`, `h3` and transaction list has a computed margin of
  0 on all sides, and the space around them comes only from the wrappers.

## Design

### Data model
No change, and no migration.

### API
`GET /api/budgets/{year}/report` returns 200, or 400 for a year outside 1900 to 2200. A year without data returns
200 with zeros, empty lists and nulls. Example (fixture V, with living sections shortened):

```json
{
  "year": 2023,
  "hasBudgets": true,
  "earnedIncome": 100000.00,
  "livingCosts": 87800.00,
  "leftOver": 5200.00,
  "movedIn": 9000.00,
  "takenOut": 2000.00,
  "totalSaved": 12200.00,
  "savingsRate": 0.1220,
  "savingsBalance": {
    "endDate": "2023-12-31", "start": 40000.00, "end": 47000.00, "change": 7000.00,
    "linkedChange": 7000.00, "otherChange": 0.00,
    "assumedOpenings": [], "hasRemovedAccounts": false
  },
  "emergencyFund": null,
  "movedInItems": [
    { "sectionName": "Savings", "itemName": "Emergency", "amount": 9000.00, "inSavingsSection": true }
  ],
  "takenOutItems": [
    { "sectionName": "Income", "itemName": "From savings", "amount": 2000.00, "inSavingsSection": false }
  ],
  "paidFromSavings": {
    "amount": 1800.00,
    "funds": [ { "name": "Vacation", "amount": 1800.00 } ]
  },
  "needsLink": { "amount": 0.00, "transactions": [] },
  "possibleTransfers": { "amount": 0.00, "transactions": [] },
  "incomeSections": [
    { "name": "Income", "amount": 100000.00, "share": null,
      "items": [ { "name": "Salary", "amount": 100000.00, "share": null } ] }
  ],
  "livingSections": [
    { "name": "Food", "amount": 86000.00, "share": 0.9795,
      "items": [ { "name": "Groceries", "amount": 86000.00, "share": 0.9795 } ] }
  ],
  "plansTooLow": [
    { "sectionName": "Food", "itemName": "Groceries", "kind": "LIVING", "monthsMissed": 10, "monthsCompared": 12,
      "missedAmount": 1500.00, "averagePlanned": 600.00, "averageActual": 725.00 }
  ],
  "plansTooHigh": [],
  "missing": {
    "count": 3, "moneyOut": 125.00, "moneyIn": 30.00, "noCategoryCount": 1,
    "transactions": [
      { "id": 12, "date": "2023-03-04", "merchant": "Shop", "type": "EXPENSE", "amount": 45.00,
        "sectionName": "Food", "itemName": "Groceries", "reason": "WRONG_MONTH" }
    ]
  }
}
```
The `plansTooLow` and `missing` values illustrate the shape (AC-25 and AC-35); they do not come from fixture V.

- `savingsRate` is null when income is zero or less. `savingsBalance` is null for a future year, without active accounts,
  or for a past year without any event up to its end. `assumedOpenings` rows are
  `{ "accountName": "Online savings", "openedOn": "2024-03-01", "amount": 5000.00 }`.
- `emergencyFund` is null for a future year or without a matching fund. In fixture E it is:
  `{ "names": ["Emergency fund"], "balance": 22000.00, "target": 30000.00, "progress": 0.7333,
  "monthsAveraged": 1, "averageMonthlyLivingCosts": 88000.00, "monthsCovered": 0.3 }`. `target` and `progress` can be null
  together, and so can `averageMonthlyLivingCosts` and `monthsCovered`.
- The three `transactions` lists share one row shape. `sectionName` and `itemName` can be null.
- `reason`: `NO_ITEM` or `WRONG_MONTH` in `missing`; `FUND_ONLY` (row 4) or `NO_LINK` (row 5) in `needsLink`.
  In `possibleTransfers`: `FUND_ONLY`, `POSSIBLE_TRANSFER` or `LINKED_AS_DEPOSIT`.
- **[CHANGED]** The page no longer uses these fields. They stay for now, still correct and tested: `leftOver`;
  `savingsBalance.linkedChange`, `otherChange`, `assumedOpenings` and `hasRemovedAccounts`;
  `emergencyFund.monthsAveraged` and `averageMonthlyLivingCosts`; and the misses' `kind`.
- `missing.transactions` leaves out the no-category ones, which the Transactions page can already list.
- A fund `name` of null means the fund is unknown. `kind` is `LIVING`, `INCOME` or `SAVINGS`.

### Backend logic
New `YearReportService.getYearReport(Integer year)`, `@Transactional(readOnly = true)`.

1. Validate the year with `BudgetService.validateYearMonth(year, 1)`, made package-private.
2. Load months with `BudgetService.loadYearBudgetsWithActuals(year)`. Make it `public` with
   `@Transactional(readOnly = true)`. Not package-private: it is called through a Spring proxy.
3. Load the year's transactions with one query that fetches section, item, the item's section and its budget.
4. Load links with two queries by transaction date range:
   - account events through `e.transaction`: transaction id and event type;
   - fund events joined with `Transaction t ON t.id = e.transactionRef`: transaction id, event type, fund id and fund
     name. The join also ignores references to deleted transactions.
   Always use the transaction's amount and date, because events can be edited separately.
5. Give each counted transaction one treatment, in the table's order. Sum moved in, taken back out and needs link per
   item id, and paid from savings per fund id.
6. Take `leftOver` from the month DTO totals. Combine items across months by lower-cased section name, `isIncome`
   and lower-cased item name. Skip excluded items. Same-named items within a month are summed, as in
   `getItemInsight`. Display the name from the latest month.

**Ranking.** Expense items rank by living cost, income items by earned amount, so amounts moved, taken back out or
needing a link are never ranked. Sort by amount, largest first, then by name. Drop items with amount zero, and
sections left with no items. Refunds can make a row negative; it sorts last. `share` = amount / `livingCosts`,
scale 4, `HALF_UP`; null when `livingCosts` is zero or less, and always null for income. `movedInItems`,
`takenOutItems` and `funds` hold non-zero amounts, largest first; the unknown fund comes last. `needsLink` and
`possibleTransfers` transactions are newest first.

**Possible transfers.** Income transactions of income items that are not taken back out get a row by the "Possible transfer"
table. The name is tested with one case-insensitive pattern on the trimmed name:
`^from\b.*\b(savings?|funds?)\b` (find, not a full match). No total is touched and no query is added.

**Plan misses.** Expense items compare their actual with the plan, as the Monthly page does; links do not matter.
Income items compare their earned amount for the month, so a transfer from savings cannot hide a shortfall. An
income item is skipped when its earned amount for the year is zero and its taken back out amount is positive.
- Months compared: the item exists and is not excluded, and the month has started (any month of a past year, months up
  to today's in the current year, none in a future year).
- With `d` = compared amount - planned, a month is a miss when `|d| >= 20.00` and `|d| * 10 > |planned|`. No division.
- `kind`: `INCOME` for income sections. `SAVINGS` when the item is in the Savings section, or when it is elsewhere, its
  moved in plus needs link amount is positive and its living cost is zero for the year. Otherwise `LIVING`.
- `plansTooLow`: `LIVING` only, 3 or more months with `d > 0`.
- `plansTooHigh`: every kind, 3 or more months with `d < 0`.
- `missedAmount` = sum of `|d|` over the misses in that direction. Averages cover all months compared, scale 2,
  `HALF_UP`, and use the compared amount. An item can be in both lists. Sort by `missedAmount`, largest first, then
  name.

**Missing transactions.** Dated in the year, not counted, and not on an excluded item. Reason, first match:
`WRONG_MONTH` when it has an item; no category when it has no section; otherwise `NO_ITEM`. Newest first.

**Savings balance and emergency fund.** Read today's date once per request and use it throughout.
- Savings balance: load the active accounts and all their events in one query. Find each account's opening balance and
  set it aside. From the other events: `end` = current balances minus the net of those after the end date;
  `linkedChange` and `otherChange` = the net of those from January 1 to the end date; `start` = `end` minus both, so
  the figures always add up.
- `assumedOpenings`: opening balances dated on or after January 1 of the year, also those after the end date, by date and
  then name. `hasRemovedAccounts` is true when any inactive account exists.
- Emergency fund: filter `findAllByIsActiveTrueOrderByNameAsc()`, which includes closed funds, and use
  `findByFundIdOrderByDateDesc` for each match.
- `savingsRate` and `progress`: scale 4, `HALF_UP`. `averageMonthlyLivingCosts` = living costs of the months used / their
  number, scale 2, `HALF_UP`. `monthsCovered` = balance * number of months / those living costs, scale 1, `HALF_UP`;
  do not divide by the rounded average.

### Frontend
**`YearlyBudgetView.vue`**
- The switch reflects `route.query.view === 'report'` and changes it with `router.push`.
- Year changes keep the current query.
- Render `YearReport` instead of the monthly content in report mode. Fetch the yearly summary only in Months mode,
  including on the first switch to Months and when the year changes.

**`YearReport.vue`** (new, prop `year`) loads through `budgetApi.getYearReport(year)` with its own loading and error
state, reloads when `year` changes and ignores a response for a year no longer shown. Layout and labels are under
"Look and flow".
- Loading: the centred `v-progress-circular` used on the Months view.
- Error, also when offline **[CHANGED]**: `v-alert type="warning"`, "Unable to load the report.", with a "Try again"
  button. The app's offline banner still shows.
- `hasBudgets` false **[CHANGED]**: "To fix" if needed, then "Savings accounts" if any, then "No budgets created for <year>
  yet."

**`TransactionsView.vue`**: accept `uncategorized=true` in the address, alone or with dates, in the branch that calls
`replaceFilters`.

### Look and flow
**[CHANGED]** This whole part describes the new page. Only the switch and the transaction list's behaviour stay as built.

Desktop, with made-up figures:

```
DID WE GET AHEAD?
  Income          Living costs      Saved from income
  $120,000.00  -  $126,000.00   =   -$6,000.00
                                    -5.0% of income
  > Income by source
  > Moved to and from savings
------------------------------------------------------------
SAVINGS ACCOUNTS
  Jan 1           Today             Change
  $110,000.00     $108,500.00       -$1,500.00

  Emergency fund
  [==================-]  94%
  $28,200.00 of $30,000.00, 2.7 months of living costs
------------------------------------------------------------
WHERE DID IT ALL GO?
  > House Bills      ############    $45,000.00   35.7%
  > Children         #####           $19,000.00   15.1%
  > Daily Living     #####           $18,000.00   14.3%
  > Transportation   ####            $16,000.00   12.7%
  > Giving           ####            $13,000.00   10.3%
  > Vacation         ##               $9,000.00    7.1%
  ...
------------------------------------------------------------
WHERE WAS THE PLAN WRONG?
  Planned too low
    [P] Item  Section     N of N months     $X over
        average $X, plan $X
  [Show all]
  Planned too high
    [P] Item  Section     N of N months     $X under
        average $X, plan $X
  [Show all]
```

Desktop, the first two blocks when there is something to fix (illustrative figures):

```
(!) TO FIX
  14 transactions not counted: $612.00 out, $40.00 in
     9 without a category [View]   5 other [Show]
  $2,000.00 to link to a savings account [Show]
  $700.00 may be a transfer from savings [Show]
------------------------------------------------------------
DID WE GET AHEAD?
  Income         Living costs    To link      Saved from
                                              income
  $100,000.00 -  $88,000.00   -  $2,000.00 =  $10,000.00
                                              10.0% of
                                              income
```

Phone:

```
(!) TO FIX
14 transactions not counted:
$612.00 out, $40.00 in
9 without a category      [View]
5 other                   [Show]
$2,000.00 to link to a savings
account                   [Show]
$700.00 may be a transfer from
savings                   [Show]

DID WE GET AHEAD?
  Income             $120,000.00
- Living costs       $126,000.00
--------------------------------
= Saved from income   -$6,000.00
                 -5.0% of income
> Income by source
> Moved to and from savings

SAVINGS ACCOUNTS
Jan 1                $110,000.00
Today                $108,500.00
Change                -$1,500.00
Emergency fund
[===============-]           94%
$28,200.00 of $30,000.00,
2.7 months of living costs

WHERE DID IT ALL GO?
> House Bills  $45,000.00  35.7%
  ##############################
> Children     $19,000.00  15.1%
  #############
...

WHERE WAS THE PLAN WRONG?
Planned too low
[P] Item  Section
N of N months            $X over
average $X, plan $X
[Show all]
```

With an amount to link, the phone has one more line above the rule: "- To link  $2,000.00".

`[P]`, "N" and "$X" are placeholders and "..." stands for the other sections; the page lists them all. The phone's "To fix"
figures are illustrative too. Use fixtures E and V
for test values.

**Amounts.** Shown with cents through the same currency format as the rest of the app, so displayed figures add up
exactly. Shares have one decimal. Negative amounts show a minus sign. Only the change also shows a plus sign, and none
when zero.

**Switch.** Mandatory `v-btn-toggle` in the year selector card, below the year: "Months" (`mdi-calendar`) and "Report"
(`mdi-file-chart-outline`). It has the accessible name "Yearly view".

**Blocks, in this order.** Block 1 is a `v-alert`; the others are `v-card`s. Each is titled with an `h2`. The quoted texts
below, the names and the amounts are all the text on the page.

1. **"To fix"**: `v-alert type="warning" variant="tonal"`, with the alert's own icon and no other icons. It has the lines
   below that apply, in this order. Without any, the box is not rendered.

   | Line | Shown when | Text | Button |
   |---|---|---|---|
   | Not counted | `missing.count` > 0 | "14 transactions not counted: $612.00 out, $40.00 in" | none |
   | below it | `noCategoryCount` > 0 | "9 without a category" | "View" |
   | below it | `missing.transactions` not empty | "5 other" | "Show" |
   | To link | `needsLink.amount` not 0 | "$2,000.00 to link to a savings account" | "Show" |
   | Transfers | `possibleTransfers.amount` not 0 | "$700.00 may be a transfer from savings" | "Show" |

   - For one: "1 transaction not counted: ...". The other texts do not change with the number.
   - Leave out an amount that is zero: "...: $45.00 out" or "...: $30.00 in". If both are zero, stop after "not counted".
   - "View" goes to `/transactions?uncategorized=true&startDate=<year>-01-01&endDate=<year>-12-31`.
   - "Show" opens a transaction list directly below its line and becomes "Hide". Several can be open at once.
   - Above the opened transfers list, smaller: "Already entered in Savings? Delete that entry before linking."
2. **"Did we get ahead?"**, hidden without budgets.
   - The calculation: "Income", "-" "Living costs", "-" "To link", "=" "Saved from income". "To link" is hidden when zero.
     Below "Saved from income", smaller: "-5.0% of income", hidden without a rate.
   - From 960 px wide the terms stand side by side, label above amount, each sign before its amount. Below 960 px each term
     is one line, sign, label and amount at the right, at most 480 px wide, with a rule above the last. Use one set of
     elements and CSS for both, so no figure is in the page twice.
   - Expandable "Income by source": one row per income item with name and amount, in the API's order. With more than one
     income section, the section name follows the item name, small. Hidden without rows.
   - Expandable "Moved to and from savings", with up to three groups, each an `h3` with its total: "Put in" (`movedIn`),
     "Taken out" (`takenOut`) and "Spent from savings" (`paidFromSavings.amount`). Rows are "Section / item" with the
     amount, or for the last group the fund name, "No fund" when unknown. "Put in" rows with `inSavingsSection: false`
     have the chip "Not under Savings". A group without rows is hidden, and so is the whole part without groups.
3. **"Savings accounts"**, hidden when there is neither a savings balance nor an emergency fund.
   - "Jan 1", then "Today" or "Dec 31", then "Change": labels above amounts, side by side from 600 px, one line each below. The
     second reads "Dec 31" when `endDate` is December 31, so always for a past year. Hidden without a savings balance.
   - "Emergency fund" (`h3`). Without a savings balance this is the card's title instead, and there is no `h3`. Hidden
     without a fund.
   - With a target: a `v-progress-linear` and "94%" beside it, without decimals. The bar stops at full, the percentage can
     go above 100%. Below: "$28,200.00 of $30,000.00, 2.7 months of living costs".
   - Without a target: no bar or percentage, "$21,000.00, 3.0 months of living costs". Without months, stop before the comma.
     Use "1.0 month" for exactly one. A fund at zero shows "$0.00 of $60,000.00, 0.0 months of living costs" and 0%.
   - With several funds, their names below, smaller, separated by commas.
4. **"Where did it all go?"**, hidden without budgets or living sections.
   - One row per living section: chevron, name, bar, amount, share. It expands to its items with amount and share.
     Several can be open at once. The share is "-" when there is none.
   - The bar is a `v-progress-linear`, scaled to the largest section, empty for a negative amount.
   - From 600 px, give the amount column a fixed width that fits "-$1,234,567.89", instead of `auto`. It sized itself per
     row, which made the bars start at different places. Below 600 px the bar has its own line and `auto` can stay.
5. **"Where was the plan wrong?"**, hidden without budgets, with the subtitles "Planned too low" and "Planned too high" (`h3`).
   - Each row: item name, section name small, "10 of 12 months", "$1,500.00 over" or "$400.00 under", then smaller "average
     $725.00, plan $600.00".
   - Each list has its own button when it has more than 5 rows. It shows the first 5 in the API's order, largest amount first,
     then by name. "Show all" adds the rest below and becomes "Show fewer". The lists open independently.
   - An empty list is hidden with its subtitle. If both are empty, the card says "No repeated misses."

**Transaction list**, the same in all three places: date, merchant, signed amount, section and item if any, and the
reason. It shows 10, then "Show all", which disappears when used, as built. Each row links to
`/transactions?transactionId=<id>`, where the bank icon opens the link dialog. Reasons:

| Code | Text |
|---|---|
| `NO_ITEM` | "No budget item" |
| `WRONG_MONTH` | "Wrong month" |
| `FUND_ONLY` | "Only linked to a fund" |
| `NO_LINK` | "Not linked" |
| `LINKED_AS_DEPOSIT` | "Linked as a deposit" |
| `POSSIBLE_TRANSFER` | none; do not render an empty element |

**Starting state.** Everything starts closed and the plan lists show 5, also after a year change. Item names link to the
`insights` route with `section` and `item`, as `viewInsights` does today.

**Colour.** Income uses `text-success`, living costs `text-error`. "Saved from income" uses `text-success` when zero or more,
`text-error` below. "To link", the balances and the change use the normal text colour. Meaning is always in the words
or signs too.

**Spacing.** The browser gives `h2`, `h3` and `ul` margins of their own. Set `margin: 0` on them in both components' scoped
styles. Vuetify 4 keeps its utility classes in CSS layers, which such a rule always overrides, so `mb-1` on the same
element would stop working. Put the space on wrappers instead, with padding or a flex `gap`.

**Phone.** Long names wrap (`overflow-wrap: anywhere`), amounts do not break. When a name and its amount do not fit on one
line, the amount moves to the next. Miss and transaction rows wrap. No wide tables.

**Keyboard and screen reader.**
- Expandable rows, "Show" and "Show all" for plans are real buttons with `aria-expanded` and `aria-controls`; Enter and
  Space toggle them, and focus stays on the button. Chevrons, bars and decorative icons are `aria-hidden`.
- Links are real links, so they work with Tab and Enter and can open in a new tab.
- The signs in the calculation are `aria-hidden`, with "minus" and "equals" as `d-sr-only` text.
- Each share is followed by "of living costs" as `d-sr-only` text, except "-".
- Accessible names where the text is not enough. When open, "Show" becomes "Hide", and "Show all" becomes "Show fewer":

| Button | Accessible name |
|---|---|
| "View" | "View transactions without a category" |
| "Show" after "5 other" | "Show other transactions not counted" |
| "Show" for the amount to link | "Show transactions to link to a savings account" |
| "Show" for transfers | "Show possible transfers from savings" |
| "Show all" for plans | "Show all items planned too low", "Show all items planned too high" |

- The loading indicator has the accessible name "Loading report".

## Files to change
**[CHANGED]** For the simpler page:

| File | New/Edit | Change |
|---|---|---|
| `frontend/src/components/YearReport.vue` | Edit | The page as described in "Look and flow" |
| `frontend/src/components/ReportTransactionList.vue` | Edit | Reason texts, list margin |
| `CLAUDE.md` | Edit | See Documentation |

Already built, not to be changed now:

| File | New/Edit | Change |
|---|---|---|
| `backend/.../dto/YearReportDTO.java` | New | Response with nested classes, like `YearlySummaryDTO` |
| `backend/.../service/YearReportService.java` | New | All report logic |
| `backend/.../service/BudgetService.java` | Edit | Visibility of the two methods only |
| `backend/.../controller/BudgetController.java` | Edit | `GET /{year}/report` |
| `backend/.../repository/TransactionRepository.java` | Edit | Year query with fetches |
| `backend/.../repository/SavingsAccountEventRepository.java` | Edit | Links by date range; all events of active accounts |
| `backend/.../repository/SavingsEventRepository.java` | Edit | Links with fund id and name, by transaction date range |
| `frontend/src/services/api.js` | Edit | `getYearReport(year)` |
| `frontend/src/components/YearReport.vue` | New | The report |
| `frontend/src/views/YearlyBudgetView.vue` | Edit | Switch, query handling, fetching per mode |
| `frontend/src/views/TransactionsView.vue` | Edit | `uncategorized` address parameter |
| `CLAUDE.md` | Edit | See Documentation |

## Existing behaviour affected
- `/budget/:year` without a query must behave as today, apart from the new switch, as must the Yearly and Insights
  responses.
- Existing `/transactions` address parameters keep working.
- No change to `App.vue`, the router or `SpaController`: the path and route name stay the same. While the report is
  open, tapping the Yearly tab does nothing; the switch goes back to Months.
- The endpoint only reads, so `UsageInterceptor` needs no entry. It is under `/api`, so sign-in protects it.

**Tests to update [CHANGED]**, by the tester:
- `frontend/src/components/__tests__/YearReport.test.js`: nearly every block. The "Annual summary" tests move to the new cards.
  Drop those for the notes, "Why this differs", the arrow, the hint, the chips on plan misses and the captions. Loading
  and late-response tests stay; the error text, card titles and the year-change test change.
- `frontend/src/__tests__/App.yearReport.test.js`: the button name in AC-5 and the error text in AC-41.
- No change expected: `YearReport.classes.test.js`, `App.yearReportQuery.test.js`, `frontend/tests/yearReportData.js` (it can
  gain rows), and all backend tests.
- AC-42, AC-71, AC-78 and AC-79 depend on real layout. The component tests cannot measure it, so check them in a browser at
  360 px and 1280 px.

## Documentation
- CLAUDE.md, "Key Architectural Decisions": add "Year Report" with the treatment table, "account links decide what
  moved, fund links only explain spending", the two ways to reach total saved, and "past balances are worked back
  from the current balance, an opening balance counts as always there; never use `balanceAfter`".
- CLAUDE.md, "API Quick Reference", Budgets: add the endpoint.
- **[CHANGED]** CLAUDE.md, "Year Report": nothing there becomes wrong, but its terms no longer match the page. Add: "The page
  shows total saved as 'Saved from income' and keeps text to numbers, labels and things to act on. The API still
  returns fields the page does not show, such as `leftOver` and `assumedOpenings`."

## Assumptions
- Total saved covers money that passed through the budget. Interest or pay sent straight to savings, with no
  transaction, appears only in the savings balance.
- An unlinked savings transfer outside the Savings section cannot be recognised and counts as a living cost.
- **[CHANGED]** Without the explanation, the user may still wonder why "Saved from income" and the account change differ. They
  asked for the explanation to go; the separate cards and names have to be enough.
- **[CHANGED]** The current month counts in the plan misses even before its transactions are imported, so items can look
  planned too high until then. The page no longer says so.
- A transfer back from savings filed under Income counts as income and raises total saved until it is linked to the
  account as a withdrawal. The report points it out only by the item's name or a fund withdrawal link. It misses
  unlinked transfers in items such as "Salary", "Transfer from savings" or "From Vacation".
- Real income in an item with a transfer name, such as "From Pension Fund", is flagged by mistake. The warning
  cannot be dismissed; renaming the item in each month removes it.
- Linking a past transfer lowers the account's balance today and is refused if the balance is too small. If the
  balance is already right without a separate withdrawal entry, it must be corrected after linking. That correction
  counts as a change entered without a transaction.
- Interest filed as income under Savings counts as taken back out unless it is linked as an account deposit.
- Refunds lower living costs but not "paid from savings", which adds up the purchases themselves.
- Money on excluded items is outside all these rules. On an excluded Savings item it is not an expense, so it is
  already in left over and counts as saved, linked or not.
- Accounts removed from the Savings tab are left out of the savings balance for every year, because the app does not
  record when they were removed. Links to them still count in total saved.
- The emergency fund's name contains "emergency". The user was asked and has not confirmed it; otherwise the line is hidden.
- The emergency fund's target is today's target, also for past years, because the app keeps no history of targets. A
  deleted fund is not shown for past years.
- Money saved into an account between January 1 and the day it was added to the app is not in the change, because its
  opening balance is assumed for January 1.
- A new account filled from another account in the app cannot be recognised. Its opening balance and the other account's
  money are then both in Jan 1, and the change shows a false drop. To avoid it, add the account with $0 and log
  the money as a deposit. To repair it, delete the opening entry and log the same amount as a deposit.
- An opening balance is recognised by its note. Comparing creation times instead would mistake a deposit logged right
  after adding an account with $0 for an opening balance. If the note was changed, setting it back to "Initial
  balance" repairs the report.
- A wrong opening balance is best corrected by editing that entry. Changing the account's balance instead writes a
  correction, which counts as a change on its date.
- Transactions back-dated to before an account was added change its balance on the Savings tab too, even if the opening
  balance already included them. The report follows the Savings tab.
- CLAUDE.md's "Default Budget Sections" list does not match `BudgetService`. This feature does not depend on it.

## Open questions
None.
