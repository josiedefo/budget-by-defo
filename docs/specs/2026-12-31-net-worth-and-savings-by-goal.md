# Net worth over the year, and savings by goal

Status: Approved

Brief: `docs/briefs/2026-12-31-net-worth-and-savings-by-goal.md`. Extends `2026-12-30-year-report.md`, called "the report
spec" below.

## Goal
The year report opens with how net worth changed from January 1 to now (or to December 31 for a past year), and why. It
then shows, for each savings goal (fund), what was set aside, used and left. For this, the user can enter dated values
for what the app does not hold: home, cars, retirement and college accounts, mortgage, loans.

## Chosen approach
- **Values:** a separate list of what the household owns and owes, edited in a dialog opened from the report.
- **Look:** "What changed": the start, what moved it, the end. The full list is one tap away.
- **Entry:** one date at a time: Jan 1, Today or another date.

Turned down:
- Homes and loans as new kinds of savings account: they would have to be kept out of the pool and every link dialog.
- A table that always shows every value at both dates: twice as many numbers on a page the user found crowded.
- A form with both dates side by side: it cannot correct a value from July.
- A chart by date: with two or three values a year, a line suggests months nobody measured.

## Two parts
Each part can be built, tested and shipped alone, in this order.

| Part | Contents |
|---|---|
| **1. Net worth** | Migration, value list, dialog, "Net worth" card. The "Savings accounts" card shrinks to "Emergency fund" |
| **2. Savings by goal** | "Savings by goal" card, "Income and living costs" card, new "To fix" line. "Moved to and from savings" goes |

Part 1 goes first: it answers the user's first question, and part 2 uses its savings figures.

## Out of scope
- Automatic values from banks, home price sites or brokers. The next-year planner.
- A net worth chart, or net worth across several years.
- A checking account. The user keeps it close to zero and wants it left out. Never suggest or prefill it. The list is
  general, so nothing blocks it.
- Connecting a list item to an External account, or comparing contributions with growth.
- A history of the External setting.
- Changes to the Savings tab, the Months view or the treatment rules of the report spec.

## Definitions

### The two dates
For a report year Y:
- **Start (S)** = the end of December 31 of Y-1. The page calls it "Jan 1".
- **End (E)** = today for the current year, December 31 of Y for a past year. The page calls it "Dec 31" when E is
  December 31, also when that is today, and otherwise "Today". This is how the report works now.
- **"Today" is the server's date** everywhere, also in the dialog, so a value saved for today is always in the report.
- A future year has no net worth and no savings by goal.

### Entered values
- An **item** has a name and a side: **own** or **owe**. A **value** is an amount of 0 or more on a date. What is owed is
  entered as a positive amount and counts as negative.
- **A value dated January 1 is stored as December 31 of the year before.** One year's end is then always the next year's
  start. Any other date is stored as entered.
- An item has at most one value per date. Saving again on that date replaces it. Future dates are refused.
- **The value on a date** is the item's latest value dated on or before it. There is no estimating in between.

| Case | Rule |
|---|---|
| No newer value since S | The value carries on. The change counts as zero and reads "Not updated" |
| Several values in the year | Only the ones in force on S and E count |
| Value at E, none at S | Unknown, never zero. Net worth at E is shown; net worth at S and the change wait |
| Bought in the year | Enter 0 for Jan 1 ("Didn't have it") and the value on or after the purchase |
| Sold or paid off | Enter 0 on that date. Before it, the old value still counts |
| 0 at S and at E | The item is not shown for that year |
| 0 at E and no earlier value | Not shown and not asked for. This is what "Didn't have it" leaves in the year before |
| First value after E | Not part of that year, and not asked for |
| Item without any value | Current year only: left out of the totals, with a line asking for a value |
| Item deleted | Gone from every year, with its values. This is for mistakes, not for things sold |

### Savings accounts
- **An External account is never counted in the report's balances.** Its full value is what the user enters. All other
  active accounts are **counted accounts**.
- Their balance on S and E follows the report spec: worked back from the current balance, and an opening balance counts
  as always there.
- **The External setting has no history.** The report uses today's setting for every year. Switching an account changes
  its past years too, and switching back restores them.
- Removed accounts stay left out of every year, as now.
- Deposits to an External account still count in "Saved from income". The setting affects balances only.

### Net worth
- Net worth = counted accounts + own values - owe values, on S and on E.
- **Change of a row** = its effect on net worth: E - S for savings and own, S - E for owe. The changes add up exactly to the
  net worth change.
- There is no net worth until at least one item has a value on or before E.
- There is no card for a past year when no item has a value, and no counted account an event, on or before E.

### Savings by goal
A **goal** is any fund except the Unassigned system fund. For each goal: **Jan 1 + set aside - used - released = left**.

| Column | `SavingsEvent` types, dated after S and up to E |
|---|---|
| Jan 1 | The balance on S |
| Set aside | `DEPOSIT_ALLOCATED` + `REALLOCATION_IN` - `REALLOCATION_OUT` |
| Used | `WITHDRAWAL` + `PAYOUT` |
| Released | `CLOSE_RELEASE` |
| Left | The balance on E: the current balance with the events after E undone |

- Jan 1 is calculated as left - set aside + used + released, so each row always adds up.
- **Events use their real date.** A deposit dated January 1 is set aside in the year; one dated December 31 belongs to
  "Jan 1". Changing the first deposit's date to December 31 on the Savings tab turns it into carried-over money. Only
  entered values are moved from January 1 to December 31.
- "Set aside" is never called saved: a fund's first amount is partly money the user already had.
- The two entries of a move between funds share date and amount, so moves between goals cancel out in the totals. A
  move from or to Unassigned does not, because Unassigned is not a goal.
- A goal is shown when any of its figures is not zero, also when it was deleted later (`isActive` false).
- A goal is **closed** in the report when `closedDate` is on or before E. A closed fund cannot be reopened. If a
  transaction is linked to it afterwards, "left" can be above zero again and is shown as it is.
- **Not in a fund** = counted accounts - the sum of "left" over all goals, and the same on S with "Jan 1". It holds
  Unassigned and untracked money. It can be negative.
- **Last line, "Savings accounts"** = goals + not in a fund. It is the same number as the savings row in net worth, on both
  dates, because both come from one calculation.

### Purchases linked as savings deposits
Transactions with the treatment "moved in" (row 1 of the report spec's table) whose item is not in the Savings section and
has living costs above zero for the year. An item used only for transfers is therefore not flagged. This is a warning
and changes no total.

## Fixtures
Use one fixture at a time. "Opening" is the balance entered when the account is added.

### Fixture N: net worth, 2024
Accounts: "Bank", opening $90,000 as of December 31, 2023, and a deposit of $2,000 on May 1, 2024. "401k", **External**,
opening $5,000 as of February 1, 2024, and a deposit of $1,200 on June 1, 2024. No transactions and no funds.

| Item | Side | January 1, 2024 | December 31, 2024 | Change |
|---|---|---|---|---|
| Home | own | 400,000 | 400,000 | 0 |
| Cars | own | 20,000 | 17,000 | -3,000 |
| Retirement | own | 150,000 | 168,000 | +18,000 |
| Mortgage | owe | 280,000 | 271,000 | +9,000 |
| Student loan | owe | 25,000 | none | 0, not updated |
| Savings accounts | | 90,000 | 92,000 | +2,000 |
| **Net worth** | | **355,000** | **381,000** | **+26,000** |

- 2023: December 31 is 355,000. Five items have no Jan 1 value, so there is no change.
- 2025: Jan 1 is 381,000 and December 31 is 381,000. The change is 0 and five items are not updated.
- 2022: no card.
- With "401k" switched off External, savings are 95,000 and 98,200, and net worth is 360,000 and 387,200, up 27,200.

### Fixture D: bought, sold, paid off, 2024
"Bank" as in fixture N. Boat, own: 0 on January 1 and 30,000 on June 10. Old car, own: 8,000 on January 1 and 0 on
August 1. Car loan, owe: 5,000 on January 1 and 0 on November 30.

Net worth: 90,000 + 8,000 - 5,000 = **93,000**, then 92,000 + 30,000 = **122,000**. Change **+29,000** = Boat +30,000, Old car
-8,000, Car loan +5,000, savings +2,000.

### Fixture G: goals, 2024
"Bank" as in fixture N. All amounts are logged on the Savings tab. A move is dated today when it is made; edit its date.

| Fund | Events |
|---|---|
| Vacation | Deposit 10,000 on January 5, withdrawal 8,000 on July 1 |
| School | Deposit 15,000 on January 1, withdrawal 12,500 on September 1, closed on December 1 |
| Extra | Deposit 5,000 on December 31, 2023, and 3,000 moved to Car on March 10 |
| Car | The 3,000 from Extra, deposit 1,000 on April 1, withdrawal 500 on May 1 |

| | Jan 1 | Set aside | Used | Released | Left |
|---|---|---|---|---|---|
| Car | 0 | 4,000 | 500 | 0 | 3,500 |
| Extra | 5,000 | -3,000 | 0 | 0 | 2,000 |
| Vacation | 0 | 10,000 | 8,000 | 0 | 2,000 |
| School | 0 | 15,000 | 12,500 | 2,500 | 0, closed |
| All goals | 5,000 | 26,000 | 21,000 | 2,500 | 7,500 |
| Not in a fund | 85,000 | | | | 84,500 |
| **Savings accounts** | **90,000** | | | | **92,000** |

Check: 5,000 + 26,000 - 21,000 - 2,500 = 7,500.

## Acceptance criteria
Amounts leave out ".00" here; the page shows cents. "API" marks results checked in the response.

### Part 1: net worth

**Figures**
- AC-1: Given fixture N, when the 2024 report opens, then "Net worth" is the first card. It shows Jan 1 $355,000, then
  Retirement +$18,000, "Mortgage paid down" +$9,000, Cars -$3,000 and Savings accounts +$2,000 in that order, then Dec 31
  $381,000 and Change +$26,000. Home and Student loan are not among the changes.
- AC-2: Given AC-1, when "All values" is opened, then all rows of the fixture's table are shown, debts with a minus sign.
  Student loan's change reads "Not updated". Each column adds up to its "Net worth" line.
- AC-3: Given fixture N, then the 2023, 2025 and 2022 reports show what the fixture states, and one year's end equals the
  next year's start in the API.
- AC-4: Given fixture D, then the change is +$29,000, with Boat +$30,000, Old car -$8,000 and "Car loan paid off" +$5,000. In
  2025 none of Old car and Car loan is shown.
- AC-5: Given AC-4, then the 2023 report neither shows Boat nor asks for its value.
- AC-6: Given fixture N and a Home value of $410,000 on July 3, 2024, then the 2024 report does not change. When Home's
  December 31 value is then removed, Dec 31 for Home is $410,000 with the date "Jul 3" below it.
- AC-7: Given a value saved with date January 1, 2024, then the API returns it as 2023-12-31. Saving another for December 31,
  2023 replaces it.
- AC-8: Given the current year, then a value dated today counts and an account event dated tomorrow does not. On December 31 the
  second date reads "Dec 31", on any other day "Today".

**External accounts**
- AC-9: Given fixture N, when 401k is switched off External, then the figures are those in the fixture's last line, also
  after reloading. When it is switched on again, all years return to the first figures.
- AC-10: Given a year with a linked deposit to an account, when the account is switched to External, then in the
  report's response only `netWorth` changes, and in part 2 also `savingsGoals.notInFund`. "Saved from income", living costs,
  the emergency fund and "To fix" stay the same.

**States of the card**
- AC-11 (nothing entered): Given accounts but no values, then the card shows "Savings accounts" with Jan 1, the second
  date and Change, and the button "Add values". There is no net worth figure. Without counted accounts it shows only
  title and button.
- AC-12 (one start missing): Given fixture N without Cars' January 1 value, then the card shows Dec 31 $381,000 and "Cars: no
  Jan 1 value" with "Add" and "Didn't have it". It shows no Jan 1 figure, no change and no list of changes. "All values" shows
  "-" for the missing figures.
- AC-13: Given AC-12, when "Didn't have it" is pressed, then 0 is saved for January 1, and the card shows Jan 1 $335,000, Change
  +$46,000 and Cars +$17,000. If saving fails, "Not saved. Try again." is shown and the line stays.
- AC-14 (several missing): Given two or more items without a start value, then one line reads "2 without a Jan 1 value" with
  "Add". That opens the dialog on Jan 1 with the first such item focused.
- AC-15 (no value at all): Given fixture N and an item "College" without values in the current year, then the figures leave it
  out and a line reads "College: no value" with "Add". For a past year there is no such line.
- AC-16 (not updated): Given fixture N, then the line "1 not updated this year" is shown. Entering the same amount again on
  December 31 removes it, and "All values" shows $0 instead of "Not updated".
- AC-17 (zero change): Given both totals are equal, then Change is $0.00 without a sign. Changes that cancel each other out are
  still listed; without any, the list is empty and takes no space.
- AC-18 (negative): Given more owed than owned, then net worth has a minus sign and the normal text colour.
- AC-19 (future year): There is no net worth card. For a past year without any value or account event up to its end, there is
  none either.

**Entering values**
- AC-20: Given the current year, when "Update values" is pressed, then the dialog opens on the second date. An item without a
  value on that date has an empty field with its last value and date below it. An item with one has it filled in.
- AC-21: Given two typed amounts, when Save is pressed, then only those two are sent. The dialog closes, the card updates
  without a loading spinner, open parts of the report stay open, and focus returns to "Update values".
- AC-22: Given amounts typed on Jan 1, when the date is switched to Today and back, then they are still there. The Jan 1 button
  shows that it has changes. One Save stores the changes of all dates.
- AC-23: Given a field with a saved value, when it is emptied and saved, then that value is deleted and the item's earlier
  value counts again.
- AC-24: "$400,000", "400000", "400,000.5" and "0" are accepted. "400000,50", "40,00", "-5", "1.234" and "abc" are refused with the
  field message, before anything is sent. If the error is on another date, the dialog switches to it and focuses the field.
- AC-25: Given a failed save, then the dialog stays open with everything typed, shows "Not saved. Try again." or the
  server's message, and Save works again. This includes being offline and an expired sign-in.
- AC-26: Given typed changes, when the dialog is closed by the X, Escape, a click outside or the browser's Back button, then
  "Discard changes?" is asked. "Keep editing" keeps them. Without changes it closes at once. While saving it cannot be closed.
- AC-27: The item menu's last-value action fills in 0 on the selected date. It reads "Didn't have it" when there is no earlier
  value, otherwise "Sold" for own and "Paid off" for owe. Nothing is stored before Save.
- AC-28: Given an External account "401k" and no item with that name, then the dialog offers "401k" as a button. One tap adds it
  as owned and focuses its field. It is not offered when an item "401K " exists, ignoring case and outer spaces.
- AC-29: Given no items, then the dialog shows the savings row, any External account buttons and "Add item". It never suggests
  checking.
- AC-30: Given typed changes, when an item is added, edited or deleted in the dialog, then the changes to other items stay.
  Deleting asks "Delete Home and all its values?" first.

**API and safety**
- AC-31: Given a save of three values of which one is invalid or for a deleted item, then nothing is stored.
- AC-32: Every refusal in the "API" table returns the stated status and message, and changes nothing.
- AC-33: Given two people with the dialog open, when they save different items, then both are kept. For the same item and date
  the last save wins. Two simultaneous saves of the same new value leave one value and no error.
- AC-34: Given another person deleted an item, when a value for it is saved, then nothing is stored. The dialog reloads the
  list, keeps what was typed for the other items and shows "Not saved. An item was deleted."
- AC-35: Signed out, all five endpoints return 401. Signed in without a CSRF token, the four that change data return 403.
- AC-36: Each successful change logs one usage line with its code and nothing else. A failed one logs none.
- AC-37: Given a database with existing data, when the migration has run, then both tables exist and are empty, and all other
  data is unchanged. Deleting an item deletes its values.

**Page**
- AC-38: Given fixture N and an emergency fund, then "Savings accounts" is no longer a card, and the fund is shown in the
  "Emergency fund" card as in AC-77 of the report spec.
- AC-39: Given a year without budgets, then the order is Net worth, "To fix", "Emergency fund" (part 1) or "Savings by goal"
  (part 2), "No budgets created for <year> yet."
- AC-40: At 360 px and 1280 px, with every part open, amounts up to -$1,234,567.89 and a 40-letter name without spaces, neither
  the page nor the dialog scrolls sideways and no text is cut off. In the dialog, Save stays visible while scrolling.
- AC-41: With only the keyboard, every action of card and dialog works. Fields, menus and date buttons have the names given
  under "Accessible names".
- AC-42: All new text has a contrast of at least 4.5:1, error texts included.

### Part 2: savings by goal

- AC-50: Given fixture G, then "Savings by goal" shows the fixture's rows in its order: Car, Extra, Vacation, School. School's
  "Left" reads "Closed" and "Released $2,500" is shown. The lines "Not in a fund" and "Savings accounts" follow.
- AC-51: Given fixture G without the fund Extra and without the 3,000 move, then there is no "Jan 1" column, also not for "Not
  in a fund" and "Savings accounts".
- AC-52: API: given fixture G, then every row adds up, and the last line equals `netWorth.savings` on both dates. This still
  holds after switching Bank or another account to or from External, after a deposit is logged in an account, and for 2023
  and 2025.
- AC-53: Given fixture G, then in 2025 the Jan 1 figures are Car $3,500, Extra $2,000 and Vacation $2,000, and School is not
  shown. In 2023 only Extra is shown, with $5,000 set aside.
- AC-54: Given School's deposit is changed to December 31, 2023, then in 2024 its Jan 1 is $15,000 and nothing is set aside.
- AC-55: When Extra is opened, then it shows Jan 1 $5,000, Moved out $3,000 and Left $2,000, and "History". When School is opened,
  it shows Deposits $15,000, Used $12,500 and Released $2,500. "History" opens the fund's history on the Savings tab.
- AC-56: Given a fund with $1,000 set aside and used in the year, then deleted, then it is shown with "Deleted" and has no
  "History".
- AC-57: Given a fund closed in 2025 with money left at the end of 2024, then the 2024 report shows that amount and not
  "Closed".
- AC-58: Given a payout of $500, then "Used" includes it.
- AC-59: Given $3,000 deposited in Unassigned and then moved to Vacation, then Vacation's "Set aside" includes it and "Not in a
  fund" falls by $3,000.
- AC-60: Given goals holding more than the counted accounts, then "Not in a fund" has a minus sign and no other mark.
- AC-61: Given no counted account, then the goals are shown without "Not in a fund" and "Savings accounts". Given neither goals
  nor an emergency fund, then there is no card.
- AC-62: Given fixture E of the report spec, then the emergency fund's bar, percentage and text are at the bottom of this card,
  unchanged.
- AC-63: Given fixture E, then "Income and living costs" shows Income $100,000, Living costs $88,000, To link $2,000 and Saved from
  income $10,000 with "10.0% of income", then "Income by source", then Food and Vacation with bars. "Did we get ahead?",
  "Where did it all go?" and "Moved to and from savings" are nowhere on the page.
- AC-64: Given a $250 expense in Food / Groceries linked as an account deposit, and other groceries, then "To fix" shows "$250 of
  purchases linked as savings deposits", and "Show" lists it. Total saved, living costs and all other figures stay as before.
- AC-65: Given a $250 expense in Misc / Transfer linked as an account deposit, on an item without living costs or in the
  Savings section, then there is no such line.
- AC-66: Given an expense linked as an account deposit on an item whose living costs are zero or negative after refunds, then it
  is not flagged.
- AC-67: The blocks are in this order: Net worth, "To fix", Savings by goal, Income and living costs, Where was the plan
  wrong?
- AC-68: AC-40, AC-41 and AC-42 also hold for the changed cards.

## Design

### Data model
New file `024-create-net-worth-tables.yaml`, included last in the master changelog. ChangeSet id
`024-create-net-worth-tables`.

| `net_worth_item` | Type |
|---|---|
| `id` | BIGINT, auto-increment, primary key |
| `name` | VARCHAR(100), not null |
| `is_owed` | BOOLEAN, default false, not null |
| `created_at` | TIMESTAMP, default `CURRENT_TIMESTAMP`, not null |

| `net_worth_value` | Type |
|---|---|
| `id` | BIGINT, auto-increment, primary key |
| `item_id` | BIGINT, not null, foreign key to `net_worth_item`, ON DELETE CASCADE |
| `value_date` | DATE, not null |
| `amount` | DECIMAL(12,2), not null |

Unique constraint `uk_net_worth_value_item_date` on `(item_id, value_date)`. It also serves as the index. Existing tables and
production rows are not touched. It runs on PostgreSQL and H2. Production validates entities against the tables at start,
so map `amount` with precision 12 and scale 2.

### API
All paths are under `/api`, so sign-in and CSRF apply without a change to `SecurityConfig`.

`GET /api/net-worth`:
```json
{
  "today": "2026-12-31",
  "items": [
    { "id": 1, "name": "Home", "owed": false,
      "values": [ { "date": "2025-12-31", "amount": 400000.00 } ] }
  ],
  "suggestions": [ "401k" ]
}
```
Items are own first, then owe, each by id. Values are oldest first. `suggestions` are the names of active External accounts
that no item has, by name.

| Method and path | Body | Success |
|---|---|---|
| `POST /api/net-worth/items` | `{ "name": "Home", "owed": false }` | 200, the item with empty `values` |
| `PUT /api/net-worth/items/{id}` | the same, both required | 200, the item |
| `DELETE /api/net-worth/items/{id}` | | 204 |
| `PUT /api/net-worth/values` | `{ "values": [ { "itemId": 1, "date": "2026-12-31", "amount": 400000.00 } ] }` | 200, as the GET |

`amount: null` deletes the value on that date; if there is none, nothing happens. Values not sent are not touched.

| Refused | Status and body |
|---|---|
| Name empty after trimming | 400 `{"message": "Enter a name."}` |
| Name longer than 100 | 400 `{"message": "Use at most 100 characters."}` |
| Name used by another item, ignoring case and outer spaces | 400 `{"message": "\"Home\" is already in the list."}` |
| `owed` missing | 400 `{"message": "Choose own or owe."}` |
| No values, or more than 500 | 400 `{"message": "Nothing to save."}` or `{"message": "Too many values."}` |
| Date missing, before 1900-01-01 or after today | 400 `{"message": "Choose a date from 1900 up to today."}` |
| Amount below 0, with more than 2 decimals, or above 9,999,999,999.99 | 400 `{"message": "\"Home\": enter 0 or more, with at most 2 decimals."}` |
| Two values for one item and date, after moving January 1 | 400 `{"message": "\"Home\" has two values for the same date."}` |
| Unknown item | 404 `{"error": "Net worth item not found: 1"}` |
| Unreadable JSON or date | 400, as for other endpoints |

Throw `IllegalStateException` for the messages and `EntityNotFoundException` for 404; `GlobalExceptionHandler` maps both.

`GET /api/budgets/{year}/report` changes. Fixture N, shortened to two items:
```json
"netWorth": {
  "startDate": "2023-12-31", "endDate": "2024-12-31",
  "savings": { "start": 90000.00, "end": 92000.00, "change": 2000.00 },
  "items": [
    { "id": 1, "name": "Home", "owed": false, "start": 400000.00, "startValueDate": "2023-12-31",
      "end": 400000.00, "endValueDate": "2024-12-31", "change": 0.00 },
    { "id": 5, "name": "Student loan", "owed": true, "start": 25000.00, "startValueDate": "2023-12-31",
      "end": 25000.00, "endValueDate": "2023-12-31", "change": 0.00 }
  ],
  "start": 355000.00, "end": 381000.00, "change": 26000.00
}
```
Fixture G, shortened to one goal:
```json
"savingsGoals": {
  "goals": [
    { "fundId": 7, "name": "Extra", "closed": false, "deleted": false, "start": 5000.00,
      "deposits": 0.00, "movedIn": 0.00, "movedOut": 3000.00, "setAside": -3000.00,
      "used": 0.00, "released": 0.00, "left": 2000.00 }
  ],
  "notInFund": { "start": 85000.00, "end": 84500.00 }
},
"purchasesAsDeposits": { "amount": 250.00, "transactions": [] }
```
- `netWorth` is null for a future year, and for a past year with nothing up to E. `savings` is null without counted accounts.
- Item amounts are positive; `change` is the effect on net worth. Unknown amounts, dates and changes are null.
- `end` is null when no item has a value on or before E. `start` is null then too, and when an item with an `end` lacks a
  `start`. `change` is null when either is.
- `savingsGoals` is null for a future year or without goals. `notInFund` is null when `netWorth` or its `savings` is null.
- `purchasesAsDeposits` has the shape of `needsLink`, newest first, with reason `PURCHASE_AS_DEPOSIT`.

**Removed fields**

| Part | Removed | Why |
|---|---|---|
| 1 | `savingsBalance`, with `linkedChange`, `otherChange`, `assumedOpenings`, `hasRemovedAccounts` | Replaced by `netWorth.savings`; the page no longer used the rest |
| 2 | `movedInItems`, `takenOutItems`, `paidFromSavings` | Used only by "Moved to and from savings" |

**Staying although not shown:** `leftOver`, `movedIn` and `takenOut`, because they are how total saved is checked against the
treatment table; and the unused fields of `emergencyFund` and plan misses, which this feature does not touch.

An installed app that has not been reloaded after the part 2 deployment cannot show the report without the removed
fields. The existing "Reload" message fixes it. For one household this does not justify keeping them.

### Backend logic
**`NetWorthService`** (new): list, add, edit, delete, save values. Reads are `@Transactional(readOnly = true)`, changes
`@Transactional`.
- Names are trimmed. The name check is not protected against two identical adds at the same moment.
- `saveValues`: check the list size; load all items named in the request with a `PESSIMISTIC_WRITE` lock, ordered by id; check
  every entry; only then write. The lock makes simultaneous saves of one item wait for each other, so both see the
  current values and the unique constraint is never hit. Any exception rolls back everything.
- Check the date as sent, then move January 1 to the day before.

**`NetWorthReportService`** (new), called by `YearReportService.getYearReport` with year, S, E and today. It returns `netWorth`
and, from part 2, `savingsGoals`, so both use one savings figure.
- Move `savingsBalance` here from `YearReportService` and simplify it: leave out External accounts and their events, keep only
  start, end and change. Keep its rules for the opening balance. The rule "no balance for a past year without
  events" now applies to the whole card, not to savings alone.
- Load all items and all values with one query each. For S and E take the latest value up to the date.
- Goals: `savingsFundRepository.findAll()`, because deleted funds count, and one new query for all fund events with their fund.
  No query per fund.
- Order goals: not closed first, then by left, largest first, then by name, ignoring case.
- Only sums and differences: no division, no rounding.

**`YearReportService`:** keep the transaction rows of "moved in" expenses outside the Savings section with their item. After
the loop, keep those whose item has living costs above zero. The branches of the treatment table stay, including the two that
count as paid from savings: without them such purchases in the Savings section would become "needs an account link".

**Usage log**, in `UsageAction`, `UsageInterceptor` (all `fixed`) and the script's `LABELS`:

| Endpoint | Code | Label |
|---|---|---|
| `POST /api/net-worth/items` | `NET_WORTH_ITEM_ADDED` | Added a net worth item |
| `PUT /api/net-worth/items/{id}` | `NET_WORTH_ITEM_EDITED` | Edited a net worth item |
| `DELETE /api/net-worth/items/{id}` | `NET_WORTH_ITEM_DELETED` | Deleted a net worth item |
| `PUT /api/net-worth/values` | `NET_WORTH_VALUES_SAVED` | Saved net worth values |

### Frontend
- **`services/api.js`**: `netWorthApi` with `getAll`, `addItem`, `updateItem`, `deleteItem`, `saveValues`. No store: only the report
  and its dialog use it.
- **`NetWorthCard.vue`** (new, props `netWorth`, `year`): the card and "Didn't have it". It emits `edit({ date, itemId })` and `changed`.
- **`NetWorthValuesDialog.vue`** (new): loads `GET /api/net-worth` each time it opens. It gets the savings figures as a prop.
  Emits `changed` after a save, and on closing when an item was added, edited or deleted.
- **`NetWorthItemDialog.vue`** (new): name and side, for "Add item" and "Edit".
- **`SavingsGoalsCard.vue`** (new, part 2): goals and the emergency fund block, moved from `YearReport.vue`.
- **`YearReport.vue`**: after `changed`, load the report again without the spinner and without closing open parts. Ignore the
  answer if the year has changed meanwhile. If it fails, show the existing load error.

**What the dialog keeps.** Typed text per date and item, for all dates, until saved or discarded. A field counts as changed
when its amount differs from the stored one. Save is disabled without changes and sends the changes of all dates
in one request.

**Amounts.** `v-text-field` with `type="text" inputmode="decimal"`, prefix "$". Not `type="number"`, which drops commas and
changes on scrolling. After trimming and an optional "$", accept `(\d{1,3}(,\d{3})+|\d+)(\.\d{0,2})?` and nothing else, so
"400000,50" cannot become forty million. On leaving the field, show thousands separators. Enter moves to the next field, and
from the last one to Save.

**Dialog states**

| State | Behaviour |
|---|---|
| Loading | `v-progress-circular`, "Loading values" for screen readers. Save disabled |
| Load failed, also offline | "Unable to load the values." with "Try again" |
| Empty | Savings row, External account buttons, "Add item" |
| Saving | Save shows its spinner, everything else is disabled, closing is ignored |
| Save failed | Message above the list, everything typed stays |
| Item was deleted (404) | See AC-34 |
| Sign-in expired | The app's existing dialog appears. What was typed is lost when signing in again, as elsewhere |

### Look and flow

**Net worth, desktop (fixture N):**
```
NET WORTH                                   [Update values]
  Jan 1                  $355,000.00
    Retirement           +$18,000.00  ##################
    Mortgage paid down    +$9,000.00  #########
    Cars                  -$3,000.00  ###
    Savings accounts      +$2,000.00  ##
  Dec 31                 $381,000.00
  Change                 +$26,000.00
  1 not updated this year
  > All values
```
"All values", opened:
```
                         Jan 1        Dec 31         Change
  Savings accounts   $90,000.00    $92,000.00     +$2,000.00
  Home              $400,000.00   $400,000.00          $0.00
  Cars               $20,000.00    $17,000.00     -$3,000.00
  Retirement        $150,000.00   $168,000.00    +$18,000.00
  Mortgage         -$280,000.00  -$271,000.00     +$9,000.00
  Student loan      -$25,000.00   -$25,000.00    Not updated
                                        Jan 1
  ----------------------------------------------------------
  Net worth         $355,000.00   $381,000.00    +$26,000.00
```
Phone:
```
NET WORTH          [Update values]
Jan 1                  $355,000.00
  Retirement           +$18,000.00
  ##############################
  Mortgage paid down    +$9,000.00
  ###############
  Cars                  -$3,000.00
  #####
  Savings accounts      +$2,000.00
  ###
Dec 31                 $381,000.00
Change                 +$26,000.00
1 not updated this year
v All values
  Home
    Jan 1              $400,000.00
    Dec 31             $400,000.00
    Change                   $0.00
  ...
```
States. Left: nothing entered. Right: one start missing.
```
NET WORTH        [Add values]   NET WORTH     [Update values]
Savings accounts                Dec 31            $381,000.00
  Jan 1        $90,000.00       Cars: no Jan 1 value
  Dec 31       $92,000.00            [Add] [Didn't have it]
  Change       +$2,000.00       > All values
```

- The changes are every row whose change is not zero, savings included, by size without sign, then by name.
- An owe row has words after its name: "paid off" when its end is 0, "paid down" when it fell, "higher" when it rose.
- Bars are `v-progress-linear`, scaled to the largest change, `success` for up and `error` for down. The sign carries the
  meaning. All amounts use the normal text colour. Net worth and Change are bold.
- In "All values", an amount has its date below it when it was not entered on the column's date: "Jul 3" in the report's
  year, "Jul 3, 2025" in another, and "Jan 1" for December 31 of the year before. Savings has none.
- "Not updated" replaces the change when the end value is also the start value. "1 not updated this year" counts these
  items, without those at 0.
- Missing figures show "-". With a missing start, order from the top: second date, missing lines, "All values".
- "Update values" opens the second date; "Add" opens Jan 1 for a missing start and the second date for a missing value.

**Dialog.** `v-dialog`, `max-width="560"`, full screen below 600 px, `scrollable`, so title, dates and Save stay in place.
```
+--------------------------------+
| [x] Values 2026         [Save] |
| [Jan 1 *][Dec 31][Other date]  |
|--------------------------------|
| OWN                            |
| Savings accounts    $92,000.00 |
| Home                           |
| [$ 400,000.00            ] [:] |
| Cars                           |
| [$                       ] [:] |
|  $20,000.00, Jan 1             |
| Retirement                     |
| [$ 168,000               ] [:] |
| OWE                            |
| Mortgage                       |
| [$ 271,000               ] [:] |
| Student loan                   |
| [$                       ] [:] |
|  $25,000.00, Jan 1             |
|                                |
| [+ 401k]                       |
| [+ Add item]                   |
+--------------------------------+
```
On desktop each item is one line: name, field, menu.

- Date buttons: a mandatory `v-btn-toggle` with "Jan 1", "Today" or "Dec 31", and "Other date". A date with unsaved changes has
  `mdi-circle-small` after its text (`*` above). On January 1 itself, "Jan 1" and "Today" are the same stored date, so "Today" is left out.
- "Other date" shows a date field below the buttons, from 1900-01-01 to today. The list appears once a date is chosen.
  It is how a value from July is corrected.
- The savings row is text only, and hidden for "Other date" and without counted accounts.
- The line below an empty field is the item's last value before the date, with its date in the format above. None: no
  line. A changed or filled field has no line.
- Menu (`mdi-dots-vertical`): "Edit", then "Sold", "Paid off" or "Didn't have it", then "Delete".
- External account buttons are tonal with `mdi-plus`. "Own" and "Owe" without items are hidden, except "Own" when the
  savings row is shown.
- Item dialog: title "Add item" or "Edit item", "Name", a toggle "Own" / "Owe" (starts on Own), "Cancel" and "Save".
- Alerts use `type="error" variant="tonal"` with their text in `text-high-emphasis`. Field messages use `#C62828`, because the
  theme's red has too little contrast on white.

**Savings by goal, desktop (fixture G):**
```
SAVINGS BY GOAL
                   Jan 1    Set aside        Used         Left
> Car              $0.00    $4,000.00     $500.00    $3,500.00
> Extra        $5,000.00   -$3,000.00       $0.00    $2,000.00
> Vacation         $0.00   $10,000.00   $8,000.00    $2,000.00
> School           $0.00   $15,000.00  $12,500.00       Closed
                                      Released $2,500.00
  Not in a fund
              $85,000.00                            $84,500.00
  ------------------------------------------------------------
  Savings accounts
              $90,000.00                            $92,000.00

  Emergency fund
  [=============-----]  73%
  $22,000.00 of $30,000.00, 0.3 months of living costs
```
The emergency fund figures are those of the report spec's fixture E, only to show the place. On the page, the names and
amounts of the last two lines are on one line each.

Phone, with one goal opened:
```
SAVINGS BY GOAL
> Car
    Jan 1                    $0.00
    Set aside            $4,000.00
    Used                   $500.00
    Left                 $3,500.00
v Extra
    Jan 1                $5,000.00
    Set aside           -$3,000.00
      Moved out          $3,000.00
    Used                     $0.00
    Left                 $2,000.00
    [History]
> School                    Closed
    Jan 1                    $0.00
    Set aside           $15,000.00
    Used                $12,500.00
    Released             $2,500.00
Not in a fund
    Jan 1               $85,000.00
    Left                $84,500.00
Savings accounts
    Jan 1               $90,000.00
    Left                $92,000.00
```
- "Jan 1" is shown for all rows and the last two lines when any goal's start is not zero, otherwise for none.
- Opening a goal shows its parts that are not zero, in this order: "Jan 1", "Deposits", "Moved in", "Moved out", "Used",
  "Released", "Left", then "History". On the phone only the parts of "Set aside" are added, since the rest is already there.
- "History" goes to `/savings?tab=history&fundId=<id>`, which exists. A deleted goal has a small "Deleted" chip and no "History".
- "Closed" replaces an amount of zero. A closed goal with money left shows the amount and a small "Closed" chip.
- Amounts have no colour.

**Income and living costs** (report spec's fixture E). Desktop:
```
INCOME AND LIVING COSTS
  Income         Living costs   To link      Saved from income
  $100,000.00 -  $88,000.00  -  $2,000.00 =  $10,000.00
                                             10.0% of income
  > Income by source
  ------------------------------------------------------------
  > Food         ##################   $86,000.00   97.7%
  > Vacation     #                     $2,000.00    2.3%
```
Phone:
```
INCOME AND LIVING COSTS
  Income             $100,000.00
- Living costs        $88,000.00
- To link              $2,000.00
--------------------------------
= Saved from income   $10,000.00
                 10.0% of income
> Income by source
--------------------------------
> Food        $86,000.00   97.7%
  ##############################
> Vacation     $2,000.00    2.3%
  #
```
Both existing cards' contents move here unchanged. The amounts of the calculation become `text-body-large` at every width, so
net worth stays the largest figure. The divider and rows are hidden without living sections; the card without budgets.

**To fix.** The box moves below "Net worth". New last line, when the amount is not zero: "$250.00 of purchases linked as savings
deposits" with "Show". `PURCHASE_AS_DEPOSIT` has no reason text in the list.

**All new text**

| Place | Text |
|---|---|
| Card | "Net worth", "Update values", "Add values", "Jan 1", "Today", "Dec 31", "Change", "Savings accounts", "All values", "Not updated", "1 not updated this year", "paid down", "paid off", "higher" |
| Card, missing | "Cars: no Jan 1 value", "2 without a Jan 1 value", "College: no value", "2 without a value", "Add", "Didn't have it", "Not saved. Try again." |
| Dialog | "Values 2026", "Save", "Other date", "Date", "Own", "Owe", "Add item", "Edit", "Sold", "Paid off", "Didn't have it", "Delete" |
| Dialog, messages | "Enter an amount like 1,250.00", "Not saved. Try again.", "Not saved. An item was deleted.", "Unable to load the values.", "Try again" |
| Questions | "Discard changes?" with "Keep editing" and "Discard"; "Delete Home and all its values?" with "Cancel" and "Delete" |
| Item dialog | "Add item", "Edit item", "Name", "Own", "Owe", "Cancel", "Save" |
| Part 2 | "Savings by goal", "Set aside", "Used", "Left", "Released", "Closed", "Deleted", "Deposits", "Moved in", "Moved out", "History", "Not in a fund", "Income and living costs", "$250.00 of purchases linked as savings deposits" |

The counts read the same for one and for several.

**Accessible names**, where the text is not enough:

| Element | Name |
|---|---|
| X | "Close" |
| Amount field | "Home, value on Jan 1"; the line below it is its description |
| Menu button | "Options for Home" |
| Changed date button | "Jan 1, changed" |
| Date buttons, as a group | "Date of the values" |
| External account button | "Add 401k" |
| "Add" on the card | "Add Jan 1 value for Cars", "Add missing Jan 1 values", "Add value for College", "Add missing values" |
| "Didn't have it" on the card | "Didn't have Cars on Jan 1" |
| "History" | "History of Extra" |
| "Show" for purchases | "Show purchases linked as savings deposits" |

Tables use real header cells, or the column name as `d-sr-only` text for each amount. Expandable rows follow the report spec.
Messages are announced (`role="alert"`). A field error is tied to its field.

**Rules kept:** headings have no margin of their own, long names wrap, amounts do not break, and amounts are formatted as in
the rest of the report.

## Files to change
Backend paths are under `backend/src/main/java/com/budget/` unless they start with `backend/`.

| File | New/Edit | Part | Change |
|---|---|---|---|
| `backend/src/main/resources/db/changelog/024-create-net-worth-tables.yaml` | New | 1 | Two tables |
| `backend/src/main/resources/db/changelog/db.changelog-master.yaml` | Edit | 1 | Include 024 |
| `model/NetWorthItem.java`, `model/NetWorthValue.java` | New | 1 | Entities |
| `repository/NetWorthItemRepository.java`, `repository/NetWorthValueRepository.java` | New | 1 | Queries, locked load |
| `dto/NetWorthDTO.java`, `dto/NetWorthItemRequest.java`, `dto/SaveNetWorthValuesRequest.java` | New | 1 | Contracts |
| `service/NetWorthService.java`, `controller/NetWorthController.java` | New | 1 | List and values |
| `service/NetWorthReportService.java` | New | 1, 2 | Net worth; goals in part 2 |
| `service/YearReportService.java`, `dto/YearReportDTO.java` | Edit | 1, 2 | New and removed fields; purchases in part 2 |
| `repository/SavingsEventRepository.java` | Edit | 2 | All events with their fund |
| `usage/UsageAction.java`, `usage/UsageInterceptor.java` | Edit | 1 | Four codes |
| `frontend/scripts/usage-ranking.mjs` | Edit | 1 | Four labels |
| `frontend/src/services/api.js` | Edit | 1 | `netWorthApi` |
| `frontend/src/components/NetWorthCard.vue`, `NetWorthValuesDialog.vue`, `NetWorthItemDialog.vue` | New | 1 | Card and dialogs |
| `frontend/src/components/SavingsGoalsCard.vue` | New | 2 | Goals, emergency fund |
| `frontend/src/components/YearReport.vue` | Edit | 1, 2 | Cards, order, quiet reload |
| `CLAUDE.md` | Edit | 1, 2 | See Documentation |

No new route, so `SpaController`, the router and `App.vue` do not change. No new dependency.

## Existing behaviour affected
**Report spec** (`2026-12-30-year-report.md`). It is not edited; where the two differ, this spec counts.

| Its criteria | Now |
|---|---|
| AC-45, 46, 49 to 52, 59 to 63, 82 | Part 1. The figures still hold for accounts that are not External, as the savings row of net worth. Without values, that is AC-11 here. What they say about `linkedChange`, `otherChange` and `assumedOpenings` is withdrawn |
| AC-47, 48, 53 to 56 | The emergency fund's rules hold. Its place changes: own card in part 1, bottom of "Savings by goal" in part 2 |
| AC-57, 77 | Replaced by AC-11, 19 and 38, then by AC-61 and 62 |
| AC-40 | Replaced by AC-39 |
| AC-1 to 4, 6, 8, 12 to 17, 58, 64 to 66, 71, 75 | Part 2. All totals and API rules hold; the card is "Income and living costs". "Put in", "Taken out" and "Spent from savings" are no longer shown, and `paidFromSavings` is withdrawn |
| AC-19, 76 | Withdrawn, part 2. AC-64 to 66 here replace the chip |
| AC-21 to 24, 79 | Hold, inside "Income and living costs". AC-24's hidden card becomes hidden rows |
| AC-35, 73 | Hold, with the box below "Net worth" and a fourth line |
| Its "Savings balance" and "Look and flow", blocks 2 to 4 | Replaced |

**External accounts spec** (`2026-12-31-exclude-accounts-from-pool.md`): AC-23 ("the report returns the same response") is
replaced by AC-9 and AC-10. The statements that External has no effect on the report no longer hold.

**Must stay the same:** income, living costs, total saved, plan misses, the emergency fund, the Months view, the Savings tab, all
existing endpoints except the report.

**Tests to update** (tester):
- `YearReportBalanceApiTest`, `YearReportCommittedDataApiTest`: `savingsBalance` becomes `netWorth.savings`; drop the removed fields.
- `YearReportSavingsApiTest`, `YearReportPossibleTransferApiTest` (part 2): drop `movedInItems`, `takenOutItems` and
  `paidFromSavings`. Keep every check of the totals, which still prove the treatment table.
- `ExternalAccountsApiTest`, its report comparison: now AC-9 and AC-10.
- `YearReport.test.js`, `YearReport.toFixColours.test.js`, `App.yearReport.test.js`, `frontend/tests/yearReportData.js`: titles, order, cards.
  The colour test for the chip goes; the one for the box stays.
- `frontend/tests/usage-ranking.test.js` if it lists all labels.
- The sign-in and usage coverage tests find new endpoints by themselves. They should pass unchanged.

**Tests to add:** API tests for fixtures N, D and G, validation, all-or-nothing and simultaneous saves; the migration on a
database with data; component tests for card, dialogs and goals.

**Browser check, at 360 px and 1280 px:** AC-40 to 42 and 68; focus after saving; the Back button with changes (AC-26); the number
keyboard and native date field on a phone; Save staying visible with the keyboard open.

## Documentation
`CLAUDE.md`:
- **Database Migrations:** 001–024.
- **Data Model:** add "Net Worth": items own or owe, dated values, a value counts until the next one, January 1 is stored as
  December 31 of the year before.
- **Two-Layer Savings Model, `isExternal`:** replace "It has no effect on the Year Report" with "The Year Report leaves its
  balance out of net worth and savings by goal for every year, because the setting has no history; its full value is entered
  in the net worth list. Deposits to it still count as saved."
- **Year Report:** net worth comes first; the savings row and savings by goal use one figure; the goal columns and their event
  types; which fields the page does not show (`assumedOpenings` is gone).
- **API Quick Reference:** the five net worth endpoints.

## Assumptions
**Described to the user before they chose, without objection. Confirm with this spec:**
- External accounts are not counted in the report's balances, only the full value entered.
- The yearly change waits for a missing Jan 1 value.
- The "Savings accounts" card goes, and "Did we get ahead?" merges with "Where did it all go?".
- "To fix" flags only purchases on items that also have real living costs, instead of the "Not under Savings" chip.

**Settled here:**
- An item without any value does not hold back net worth; it is left out and asked for. A missing start does hold back the
  change, because the result would be wrong by the item's whole value.
- An External account whose full value is not entered is missing from net worth. The dialog offers its name, but the card does
  not warn.
- A retirement account that is both not External and in the list is counted twice. The app cannot detect this.
- Changes typed on several dates are saved together, instead of asking at each switch.
- The report's figures for a past year change when the user later corrects a value or an account entry.
- The server's date can be a day ahead of the user's in the evening. A value saved then carries the later date, which
  matches the report.

## Open questions
None beyond confirming the first four assumptions. Recommended answer: keep all four.
