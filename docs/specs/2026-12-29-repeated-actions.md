# Find the most repeated actions

Status: Approved

Brief: `docs/briefs/2026-12-29-repeated-actions.md`

## Goal

The user asks Claude "what do we repeat most?" and gets a ranked list from real use of the deployed app, so
choosing what to improve next is no longer a guess.

## Chosen approach

**Server log.** After each successful change, the deployed app writes one line holding only the kind of action and
the time. App Runner already sends the app's log to AWS CloudWatch. A read-only script fetches those lines through
the existing AWS login and prints the ranking.

Turned down:
- A table in the budget database, read through a new restricted login: more setup and one more secret.
- Reading with the existing Neon login: full access to the real budget just to count actions.
- A web address protected by a secret key: a way around Google sign-in.
- Recording in the browser: easily lost, and it cannot reliably tell whether a change was saved.

## Out of scope

- Everything under "Not now" in the brief.
- A slash command for the ranking. Agents may not edit `.claude/`; CLAUDE.md will say how to run the script.
- Applying the 12-month deletion automatically. It is a manual step (see Rollout).
- Follow-up: `spring.jpa.show-sql=true` and `format_sql=true` fill the production log with SQL. Turning them off
  there would make the log smaller and the script faster. This feature works without it.

## Acceptance criteria

"Recorded" means one usage line is written to the log. Unless stated otherwise, the app runs with
`budget.auth.local-mode=false` and a signed-in user.

**Recording**
- AC-1: Given any endpoint in the "Kinds of action" table with a fixed kind, when a request to it succeeds (2xx),
  then exactly one line with that kind is recorded.
- AC-2: The line contains `BUDGET_USAGE v1 at=<UTC time with milliseconds> action=<CODE>` and nothing after it, for
  example `BUDGET_USAGE v1 at=2027-01-05T19:04:11.482Z action=TRANSACTION_ADDED`.
- AC-3: Given a transaction with merchant "Zebra Shop", amount 47.31 and note "secret note", when it is created and
  edited, then no usage line contains those values, any id, or the signed-in email.
- AC-4: When a request is refused or fails (for example 400, 401, 403, 404 or 500, including an unhandled
  exception), then nothing is recorded.
- AC-5: When any GET request succeeds, including opening a month that is created automatically, then nothing is
  recorded.
- AC-6: Given `budget.auth.local-mode=true`, when a transaction is created, then the line is written to that
  computer's own console. (Changed 2026-12-30 at the user's request; local runs were silent before.)
- AC-7: Given the recorder throws an exception, when a transaction is created, then the response is still the
  normal 200 and the transaction is saved.
- AC-8: Every POST, PUT, PATCH and DELETE handler under `/api` has an entry in the "Kinds of action" table in code.
  A test over the app's registered handlers fails if one is missing.

**Bulk actions**
- AC-9: When 80 transactions are imported in one request, then one `TRANSACTIONS_IMPORTED` is recorded and no
  `TRANSACTION_ADDED`.
- AC-10: When 5 transactions are bulk-deleted, or bulk-linked to a savings account or fund, then one line of the
  matching bulk kind is recorded.

**Telling edits apart**
- AC-11: Given an uncategorized transaction, when `PUT /api/transactions/{id}` sends every field unchanged except a
  new section and budget item, then only `TRANSACTION_CATEGORIZED` is recorded.
- AC-12: Given a transaction with a section, when its section or budget item changes, then only
  `TRANSACTION_RECATEGORIZED` is recorded.
- AC-13: When only the amount changes from 10.00 to 12.50, then only `TRANSACTION_AMOUNT_CHANGED` is recorded.
  Sending 10.0 for a stored 10.00 is not a change.
- AC-14: When one save changes both category and amount, then one line for each kind is recorded, with the same time.
- AC-15: When a transaction save changes nothing, then nothing is recorded. A null note and an empty note are equal.
- AC-16: When only the date, merchant, note or type changes, then only the matching kind is recorded.
- AC-17: When a budget item's name, planned amount, "excluded" setting or "key item" setting changes, then only the
  matching kind is recorded. Saving the same value records nothing.
- AC-18: Given a savings account, when its balance changes, with or without its as-of date, then only
  `SAVINGS_ACCOUNT_BALANCE_CHANGED` is recorded. When only its name or only its as-of date changes, then only
  `SAVINGS_ACCOUNT_DETAILS_CHANGED` is recorded. When name and balance both change, both are recorded.
- AC-19: When a savings account event or fund event is deleted, then the matching "unlinked" kind is recorded if the
  event is linked to a transaction, otherwise the matching "entry deleted" kind.

**Planned amounts**
- AC-20: Given item A's planned amount is saved with a new value at 0, 8 and 16 seconds, then one
  `ITEM_PLANNED_AMOUNT_CHANGED` is recorded, because each save is within 10 seconds of the one before.
- AC-21: Given saves of item A at 0 and 10.001 seconds, then two are recorded. At 0 and exactly 10 seconds, one is.
- AC-22: Given item A and item B are each saved within the same 10 seconds, then two are recorded.

**Ranking script**
- AC-23: Given actions of one kind at 10:00, 10:30 and 11:00:01, then they form two sittings, the first with 2. A gap
  of exactly 30 minutes continues a sitting; a longer one starts a new sitting.
- AC-24: Given categorize, link, categorize, link, categorize one minute apart, then categorize shows
  "3 times in 1 sitting, up to 3 in one sitting". A sitting is made of all actions, whatever their kind.
- AC-25: Given categorizing at 10:00 and 10:50 and other actions at 10:25, then all belong to one sitting.
- AC-26: Given kind A with 10 actions in 1 sitting and kind B with 10 actions in 10 sittings, then A ranks above B
  and both are listed.
- AC-27: Each entry reads like `1. Categorized a transaction, one at a time: 212 times in 9 sittings, up to 45 in one
  sitting`. Counts of 1 read "1 time" and "1 sitting".
- AC-28: Given no recorded actions, then the script prints `No actions recorded in the last 365 days.` and exits
  with 0.
- AC-29: Given log lines in any order, SQL lines, and marked lines that do not match the format, then the ranking is
  correct, other lines are ignored, and the number of unreadable marked lines is shown if above 0.
- AC-30: Given a kind the script has no label for, then it is ranked under its code instead of being dropped.
- AC-31: Every action code in the Java enum has a label in the script.
- AC-32: Given two matching `/application` log groups, then lines from both are counted together. The `/service`
  group is never read.
- AC-33: Given no matching log group, or an AWS command that fails, then the script prints what went wrong to
  stderr, suggests `aws login` when the AWS command failed, prints no ranking, and exits with 1.
- AC-34: Given a log group without a 365-day retention, then the script adds a note that 12-month deletion is not
  set. It never changes the setting.

## Design

### Data model

None. No migration, table or entity.

### API

No new or changed endpoints. Responses stay the same.

### Kinds of action

Paths are as declared in the controllers. "By service" means the service compares old and new values and reports what
changed; if it reports nothing, nothing is recorded.

| Request | Code | Label in the ranking |
|---|---|---|
| POST `/api/transactions` | `TRANSACTION_ADDED` | Added a transaction, one at a time |
| PUT `/api/transactions/{id}` | by service: `TRANSACTION_CATEGORIZED` | Categorized a transaction, one at a time |
| | `TRANSACTION_RECATEGORIZED` | Changed a transaction's category or budget item |
| | `TRANSACTION_AMOUNT_CHANGED` | Changed a transaction's amount |
| | `TRANSACTION_DATE_CHANGED` | Changed a transaction's date |
| | `TRANSACTION_MERCHANT_CHANGED` | Changed a transaction's merchant |
| | `TRANSACTION_NOTE_CHANGED` | Changed a transaction's note |
| | `TRANSACTION_TYPE_CHANGED` | Switched a transaction between income and expense |
| DELETE `/api/transactions/{id}` | `TRANSACTION_DELETED` | Deleted a transaction, one at a time |
| DELETE `/api/transactions/bulk` | `TRANSACTIONS_BULK_DELETED` | Deleted several transactions at once |
| POST `/api/transactions/import` | `TRANSACTIONS_IMPORTED` | Imported transactions |
| POST `/api/items` | `ITEM_ADDED` | Added a budget item |
| PUT `/api/items/{id}` | by service: `ITEM_RENAMED` | Renamed a budget item |
| | `ITEM_PLANNED_AMOUNT_CHANGED` | Edited a planned amount |
| | `ITEM_EXCLUSION_CHANGED` | Included or excluded a budget item |
| | `ITEM_KEY_CHANGED` | Marked or unmarked a key item |
| DELETE `/api/items/{id}` | `ITEM_DELETED` | Deleted a budget item |
| POST `/api/sections` | `SECTION_ADDED` | Added a section |
| PUT `/api/sections/{id}` | `SECTION_EDITED` | Edited a section |
| DELETE `/api/sections/{id}` | `SECTION_DELETED` | Deleted a section |
| POST `/api/budgets` | `MONTH_CREATED` | Created a month |
| POST `/api/budgets/{year}/{month}/copy` | `MONTH_COPIED` | Copied a month's budget |
| POST `/api/plans` | `PLAN_CREATED` | Created a plan |
| PUT `/api/plans/{id}` | `PLAN_EDITED` | Edited a plan |
| DELETE `/api/plans/{id}` | `PLAN_DELETED` | Deleted a plan |
| POST `/api/salaries` | `SALARY_ADDED` | Added a salary |
| PUT `/api/salaries/{id}` | `SALARY_EDITED` | Edited a salary |
| DELETE `/api/salaries/{id}` | `SALARY_DELETED` | Deleted a salary |
| POST `/api/subscriptions` | `RECURRING_PAYMENT_ADDED` | Added a recurring payment |
| PUT `/api/subscriptions/{id}` | `RECURRING_PAYMENT_EDITED` | Edited a recurring payment |
| DELETE `/api/subscriptions/{id}` | `RECURRING_PAYMENT_DELETED` | Deleted a recurring payment |
| POST `/api/savings/accounts` | `SAVINGS_ACCOUNT_ADDED` | Added a savings account |
| PUT `/api/savings/accounts/{id}` | by service: `SAVINGS_ACCOUNT_BALANCE_CHANGED` | Updated a savings account's balance |
| | `SAVINGS_ACCOUNT_DETAILS_CHANGED` | Changed a savings account's name or date |
| DELETE `/api/savings/accounts/{id}` | `SAVINGS_ACCOUNT_DELETED` | Deleted a savings account |
| POST `/api/savings/accounts/{id}/deposit` | `ACCOUNT_DEPOSIT_LOGGED` | Logged a savings account deposit |
| POST `/api/savings/accounts/{id}/withdrawal` | `ACCOUNT_WITHDRAWAL_LOGGED` | Logged a savings account withdrawal |
| POST `/api/savings/accounts/{id}/link-transaction` | `ACCOUNT_LINKED` | Linked a transaction to a savings account, one at a time |
| POST `/api/savings/accounts/{id}/bulk-link-budget-item` | `ACCOUNT_ITEM_BULK_LINKED` | Linked a budget item's transactions to a savings account at once |
| POST `/api/savings/accounts/{id}/bulk-link-transactions` | `ACCOUNT_SELECTION_BULK_LINKED` | Linked selected transactions to a savings account at once |
| PUT `/api/savings/accounts/events/{eventId}` | `ACCOUNT_ENTRY_EDITED` | Edited a savings account entry |
| DELETE `/api/savings/accounts/events/{eventId}` | by service: `ACCOUNT_UNLINKED` | Unlinked a transaction from a savings account |
| | `ACCOUNT_ENTRY_DELETED` | Deleted a savings account entry |
| POST `/api/savings/funds` | `FUND_ADDED` | Added a savings fund |
| PUT `/api/savings/funds/{id}` | `FUND_EDITED` | Edited a savings fund |
| POST `/api/savings/funds/{id}/close` | `FUND_CLOSED` | Closed a savings fund |
| DELETE `/api/savings/funds/{id}` | `FUND_DELETED` | Deleted a savings fund |
| POST `/api/savings/events/deposit` | `FUND_DEPOSIT_LOGGED` | Added money to a savings fund |
| POST `/api/savings/events/withdrawal` | `FUND_WITHDRAWAL_LOGGED` | Withdrew money from a savings fund |
| POST `/api/savings/events/reallocate` | `FUND_MONEY_MOVED` | Moved money between savings funds |
| POST `/api/savings/events/payout/{fundId}` | `FUND_PAID_OUT` | Paid out a savings fund |
| PUT `/api/savings/events/{id}` | `FUND_ENTRY_EDITED` | Edited a savings fund entry |
| POST `/api/savings/events/link-transaction` | `FUND_LINKED` | Linked a transaction to a savings fund, one at a time |
| POST `/api/savings/events/bulk-link-budget-item` | `FUND_ITEM_BULK_LINKED` | Linked a budget item's transactions to a savings fund at once |
| POST `/api/savings/events/bulk-link-transactions` | `FUND_SELECTION_BULK_LINKED` | Linked selected transactions to a savings fund at once |
| DELETE `/api/savings/events/{id}` | by service: `FUND_UNLINKED` | Unlinked a transaction from a savings fund |
| | `FUND_ENTRY_DELETED` | Deleted a savings fund entry |

`TRANSACTION_CATEGORIZED` applies when the transaction had no section before the save. With a section already set, any
change of section or budget item is `TRANSACTION_RECATEGORIZED`.

### Backend logic

New package `com.budget.usage`. Nothing in the app records after a request today, so this is a new pattern: a Spring
`HandlerInterceptor`. It needs no new dependency.

- **`UsageAction`**: enum of the codes above.
- **`UsageNotes`**: static helper the services use to report what an edit changed. It keeps the notes on the current
  request (`RequestContextHolder`) and does nothing when there is no request.
  - `add(UsageAction action)`
  - `add(UsageAction action, Long repeatKey)`: the key is used only for the 10-second rule.
  - `quietly(Runnable comparison)`: runs it and catches any `RuntimeException`, logging only the exception's class.
  - It is static so that service constructors, and the existing `@InjectMocks` tests, stay unchanged.
- **`UsageRecorder`**: writes the lines.
  - Constructor takes a `java.time.Clock`, so tests can control time.
  - One method takes the notes of one request, reads the clock once, applies the 10-second rule and logs each kind at
    most once, at INFO through SLF4J, in the AC-2 format. Times always show three millisecond digits.
  - The 10-second rule covers `ITEM_PLANNED_AMOUNT_CHANGED` only. It keeps a map of item id to last save time in
    memory. A save within 10 seconds of that item's previous save is skipped but still refreshes the time. Entries
    older than 10 seconds are removed whenever anything is recorded. Ids are never logged.
  - The method is `synchronized`, because requests run in parallel.
- **`UsageInterceptor`**: acts in `afterCompletion`, which runs after the service's database transaction has ended.
  - It records only if the exception argument is null **and** the status is 2xx. Both checks are needed: for an
    unhandled exception the status can still read 200 at this point.
  - It looks up `<METHOD> <pattern>` in the table, using `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`. A fixed kind
    is recorded and any notes are ignored. For "by service" entries the notes are recorded. Unknown requests are
    ignored.
  - Everything is inside a try/catch for `RuntimeException` that logs a warning with the exception's class only.
- **`UsageConfig`** (`WebMvcConfigurer`): creates the recorder with `Clock.systemUTC()` and registers the interceptor
  for `/api/**` in every mode, including local mode.

Service changes. Read old values before the setters run, and compare inside `UsageNotes.quietly`. Compare amounts with
`compareTo`, and sections and budget items by id.

- `TransactionService.updateTransaction`: section, budget item, type, date, merchant, amount, note.
- `BudgetItemService.updateItem`: name, planned amount (pass the item id as `repeatKey`), excluded, key item.
  `actualAmount` is ignored: the app always works it out from transactions.
- `SavingsAccountService.updateAccount`: balance, name, as-of date, following AC-18.
- `SavingsAccountService.deleteAccountEvent`: linked if `getTransaction()` is not null.
- `SavingsEventService.deleteEvent`: linked if `getTransactionRef()` is not null. Cover the early return for
  reallocation pairs, which counts as `FUND_ENTRY_DELETED`.

### Ranking script

`frontend/scripts/usage-ranking.mjs`, plain Node with no dependencies. It sits beside `generate-icons.mjs`, where the
existing Vitest setup can test it.

Run from the project root: `node frontend/scripts/usage-ranking.mjs [--days N] [--region R]`. `--days` is a whole
number from 1 to 365 (default 365); anything else prints the usage line and exits with 1. The region defaults to
`us-east-1`, as in `deploy.ps1`.

1. **Find the log group.** The service id is part of the name, so look it up:
   `aws logs describe-log-groups --log-group-name-prefix /aws/apprunner/budget-by-defo-service/`. Keep every name ending
   in `/application`. Read `retentionInDays` from the same reply for the AC-34 note.
2. **Fetch the lines** from each group with
   `aws logs filter-log-events --log-group-name <name> --start-time <ms> --filter-pattern BUDGET_USAGE --query events[].message --output json`.
   - AWS filters on its side, so SQL lines are not downloaded.
   - The AWS CLI fetches all pages by itself. Do not pass `--limit`, `--max-items`, `--page-size` or `--no-paginate`.
3. **Read each line** with a strict pattern for the AC-2 format, anchored at the end of the message. Use the time inside
   the line, not CloudWatch's.
4. **Group into sittings.** Sort all actions by time. A gap of more than 30 minutes starts a new sitting. For each kind,
   count the total, the sittings it appears in, and the most in one sitting.
5. **Rank** by total minus sittings, which is how often the action was done *again* in the same sitting. Ties go to the
   most in one sitting, then the total, then the label alphabetically.
6. **Print** the period covered (first recorded action to today, in local time), the number of actions and sittings,
   the ranking, and any notes.

Call AWS with `execFile` and an argument array, never through a shell. Add `--no-cli-pager` and `--region` to every
call, and set `maxBuffer` to 256 MB. Only these two read commands may appear in the script.

For tests, export the parsing, ranking and formatting functions, and a `run` function that takes the AWS caller, the
current time and the output functions as parameters. Importing the file must not start a run.

Example output (made-up numbers):

```
Most repeated actions, 2027-01-02 to 2027-02-01: 339 actions in 14 sittings

1. Categorized a transaction, one at a time: 212 times in 9 sittings, up to 45 in one sitting
2. Edited a planned amount: 96 times in 3 sittings, up to 38 in one sitting
3. Linked a transaction to a savings fund, one at a time: 31 times in 12 sittings, up to 4 in one sitting
```

### Frontend

No change to the app.

## Files to change

| File | New/Edit | Change |
|---|---|---|
| `backend/src/main/java/com/budget/usage/UsageAction.java` | New | Action codes |
| `backend/src/main/java/com/budget/usage/UsageNotes.java` | New | Lets services report what changed |
| `backend/src/main/java/com/budget/usage/UsageRecorder.java` | New | Writes lines, 10-second rule |
| `backend/src/main/java/com/budget/usage/UsageInterceptor.java` | New | Request table and recording |
| `backend/src/main/java/com/budget/usage/UsageConfig.java` | New | Registers it |
| `backend/src/main/java/com/budget/service/TransactionService.java` | Edit | Report changes in `updateTransaction` |
| `backend/src/main/java/com/budget/service/BudgetItemService.java` | Edit | Report changes in `updateItem` |
| `backend/src/main/java/com/budget/service/SavingsAccountService.java` | Edit | `updateAccount`, `deleteAccountEvent` |
| `backend/src/main/java/com/budget/service/SavingsEventService.java` | Edit | `deleteEvent` |
| `frontend/scripts/usage-ranking.mjs` | New | Ranking script |
| `CLAUDE.md`, `README.md` | Edit | See Documentation |

## Existing behaviour affected

- Saved data, responses, balances and validation must stay exactly the same. The service edits only read values.
- The interceptor also runs in the existing local-mode tests, but service constructors do not change.
  No existing test should need editing.

Test notes:
- Recording tests need local mode off. `SignInTestSupport` starts the app that way. Over real HTTP the line may be
  written just after the response arrives, so wait for it instead of checking at once.
- AC-20 to AC-22 are unit tests of `UsageRecorder` with an adjustable `Clock`.
- Script tests go in `frontend/tests/`, with a fake AWS caller. They must never call AWS.

## Rollout

After the feature is deployed. The coder must not run any of this, and no script may apply it.

1. **Turn on 12-month deletion. Run only with the user's approval.** It permanently deletes **all** of the app's log
   lines older than 365 days, not only usage lines, now and from then on. In PowerShell (Git Bash would alter the
   leading `/aws/`):

   ```powershell
   $groups = (aws logs describe-log-groups --log-group-name-prefix /aws/apprunner/budget-by-defo-service/ --region us-east-1 --query "logGroups[?ends_with(logGroupName, '/application')].logGroupName" --output text) -split '\s+' | Where-Object { $_ }
   foreach ($g in $groups) { aws logs put-retention-policy --log-group-name $g --retention-in-days 365 --region us-east-1 }
   ```

   Until this is done, records are kept forever.
2. **Check it works:** make one change in the deployed app, wait a minute, and run the script. It should show that
   action and no retention note.

If the App Runner service is ever recreated, it gets a new log group: repeat step 1. The script reads both groups while
the service name stays the same.

## Documentation

- **CLAUDE.md, "Key Architectural Decisions"**: new section "Repeated Actions (usage log)" covering:
  - what is recorded, what never is, and that only the deployed app's lines are ranked
  - when the user asks what they repeat most, run `node frontend/scripts/usage-ranking.mjs` and report the ranking; if
    AWS refuses, ask them to run `aws login`
  - a new endpoint that changes data needs an entry in `UsageInterceptor`'s table and a label in the script
  - do not rename codes, because old log lines keep the old ones
- **CLAUDE.md, "Project Structure"**: add `usage/` under the backend.
- **README.md, "Deployment"**: new part "Usage log" with the Rollout step and its warning.

## Assumptions

Please check these at approval. The user has not been asked about them:
- **Deleting a linked savings entry counts as "unlinked".** The savings history and the link dialog use the same
  request, so the server cannot tell them apart.
- **A month created just by opening it is not counted**, because it is a page view.
- **Ranking order.** Actions are ranked by how often they were repeated within the same sitting, not by total. Something
  done once a day for 30 days ranks low, though it is still listed.
- **Savings links to accounts and to funds are separate kinds**, where the brief's example shows one "linked to savings".
- **Some edits are one kind only**: sections, plans, salaries, recurring payments, funds and savings entries. Each
  successful save counts once, even if nothing was changed.
- **A successful bulk action or import counts once even if it affected nothing**, for example when every transaction was
  already linked.

Technical:
- An item's id stays in memory until the next recorded action after its 10 seconds, or a restart. It is never written.
- The 10-second rule works per running copy of the app. If App Runner ran two copies at once, an edit could count twice.
- Running the app on your own computer writes usage lines, but only to that computer's
  output. They never reach CloudWatch, so they are never counted.
- A crash in the moment after a save can lose that one line.

## Open questions

None.
