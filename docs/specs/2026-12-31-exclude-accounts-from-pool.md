# External savings accounts

Status: Approved

Brief: `docs/briefs/2026-12-31-exclude-accounts-from-pool.md`

## Goal
The user can mark a savings account (401k, IRA, 529) as **External**. Its balance then stops counting as money
available to funds, while the account keeps its balance, history and transaction links. Total Pool and Untracked then
show only money the user can actually give to funds.

## Chosen approach
- **Approach:** one on/off setting per account, off by default. The pool sum leaves out accounts that have it on.
- **Look:** Design A. An External total is the fifth figure in the pool header. The switch and an "External" chip are
  in the Manage Accounts dialog.
- **New rule:** a transaction cannot be both a deposit to an External account and a deposit to a fund.

Turned down:
- Account types that decide exclusion: more to fill in for the same result.
- A special fund that absorbs external money: Total Pool would stay inflated.
- Reusing `isActive`: that is how accounts are deleted.
- Design B, a card listing external accounts under the header: takes space above the funds on every visit.

## Out of scope
- Splitting external savings out in the Year Report.
- Account types, or an exclusion that starts on a date.
- Allowing an existing fund deposit to be lowered while funds exceed the pool. The user chose to keep refusing it.
- Marking or hiding External accounts in the link dialogs' account pickers.

## Acceptance criteria

"Pool" means `GET /api/savings/accounts/pool-balance`. Unless stated, the accounts are Savings $30,000, 401k $80,000
and 529 $5,000, and funds hold $22,000 in total ($21,500 in user funds, $500 in Unassigned).

### Setting and totals
- AC-1: Given accounts that existed before the migration, when it has run, then each has `isExternal: false` and the
  pool is unchanged.
- AC-2: Given no External account, when the Savings page opens, then the header shows Total Pool $115,000.00 and
  Untracked $93,000.00, and no External figure.
- AC-3: Given 401k and 529 are set to External, then the header shows Total Pool $30,000.00, Allocated $21,500.00,
  Unassigned $500.00, Untracked $8,000.00 and External $85,000.00. The pool endpoint and `totalPool` in
  `GET /api/savings/funds/summary` both return 30000.00.
- AC-4: Given AC-3, when both are switched back, then all figures return to AC-2 and External disappears.
- AC-5: When an account is created with `isExternal: true` and balance 1000, then the pool does not change, the
  response has `isExternal: true`, and its history has the usual "Initial balance" deposit. Without the field, the
  account is created with `isExternal: false`.
- AC-6: When `PUT /api/savings/accounts/{id}` is sent with only `{"isExternal": true}`, then name, balance and as-of
  date are unchanged and no history event is added. When it is sent without `isExternal`, the setting is unchanged.
- AC-7: Given a single External account with balance $0, then the header shows External $0.00.
- AC-8: Given an External account is deleted, then it no longer counts in External or in the pool.
- AC-9: Given the Summary tab has been opened, when an account is switched to External, then returning to the tab
  shows the new Total Pool without reloading the page.

### Funds holding more than the pool
- AC-10: Given accounts A $18,000 and B $5,000, and funds holding $20,000, when B is set to External, then the request
  succeeds, no fund balance changes, and Untracked shows -2,000.00 in the error colour with its minus sign.
- AC-11: Given AC-10, then a new fund deposit of $1 is refused with 400, and lowering an existing $5,000 fund deposit
  to $4,000 is refused with 400, as today.
- AC-12: Given AC-10, then fund withdrawals, reallocations between funds and closing a fund still work.

### External deposit plus fund deposit is refused
Each refusal returns 400 with `message`, creates no event and changes no balance.
- AC-13 (fund linked first): Given a transaction linked as a deposit to fund "Vacation", when it is linked as a
  deposit to an External account, then it is refused.
- AC-14 (account linked first): Given a transaction linked as a deposit to External account "IRA", when it is linked
  as a deposit to a fund, then it is refused, even when the pool has room for it.
- AC-15 (bulk to account, both endpoints): Given three selected transactions, one of them already a fund deposit, when
  all are bulk linked as deposits to an External account, then the whole batch is refused and none is linked.
- AC-16 (bulk to fund, both endpoints): Given three selected transactions, one of them already a deposit to an External
  account, when all are bulk linked as fund deposits, then the whole batch is refused and none is linked.
- AC-17: Given a batch where one transaction already has both links (see AC-20) and the others have none, when the
  batch is bulk linked on either side, then the double-linked one is skipped as already linked and does not cause a
  refusal.
- AC-18: These pairs are still accepted, subject to the existing balance and pool checks: fund withdrawal plus
  External deposit, fund deposit plus External withdrawal, fund withdrawal plus External withdrawal, and any pair
  with an account that is not External. Both link orders.
- AC-19: Given a refusal in AC-13 to AC-16, then the message appears in the dialog section (account or fund) where
  Link or Link All was pressed, and the dialog stays open.

### Existing double links when an account becomes External
- AC-20: Given a $500 transaction linked as a deposit to both account "IRA" and fund "Retirement", when IRA is set to
  External, then the request succeeds, both links and both balances stay, and the pool drops by IRA's whole balance.
- AC-21: Given AC-20, then the transaction can be deleted, its date changed, its amount lowered, and either link
  removed. Raising its amount is refused only if the existing pool check refuses it.
- AC-22: Given AC-20 and the fund link has been removed, when the same fund deposit is linked again, then it is
  refused. After IRA is switched back to not External, it is accepted if the pool has room.

### Unchanged
- AC-23: Given a year with linked deposits to an account, when the account is set to External, then
  `GET /api/budgets/{year}/report` returns the same response as before.
- AC-24: Deposits, withdrawals, event edits and history on an External account work as on any other account.
- AC-25: Changing only `isExternal` records one `SAVINGS_ACCOUNT_DETAILS_CHANGED` usage line. Changing it together
  with the balance also records `SAVINGS_ACCOUNT_BALANCE_CHANGED`. Sending the current value records nothing.

### Manage Accounts dialog layout
Checked in a browser, since the unit tests do not measure layout.
- AC-26: Given an External account named "Fidelity Retirement Account" and a 375 px wide screen, when the dialog opens,
  then the full name is readable, wrapping onto more lines if needed, and the whole "External" chip is visible. The
  history, edit and delete buttons stay visible, and nothing scrolls sideways.
- AC-27: Given a 375 px and a 1280 px wide screen, when an account is being edited, then the switch's round handle and
  track are fully visible both off and on. In the add form, the handle does not extend left of the fields above it.
- AC-28: Given a 375 px wide screen, when an account with balance 80000 and date 12/31/2026 is being edited, then Name,
  Balance and As of are stacked, one per line. The whole balance and the whole date are readable, and the check and
  close buttons are visible.
- AC-29: Given a 1280 px wide screen, then a short account name and its chip are on one line, and the edit form's three
  fields are side by side in the same proportions as before.

## Design

### Data model
New file `023-add-is-external-to-savings-account.yaml`, included last in the master changelog. ChangeSet id
`023-add-is-external-to-savings-account`, not `23`: file 022 already uses that id.

- `addColumn` on `savings_account`: `is_external`, `BOOLEAN`, `defaultValueBoolean: false`, `nullable: false`.

Existing production rows become `false`. The default also lets the previous app version keep inserting accounts while
a deployment is rolling over. It runs on PostgreSQL and H2. No index is needed for a handful of rows.

`SavingsAccount` gets `private Boolean isExternal = false`, mapped like `isActive`
(`@Column(name = "is_external", nullable = false)`).

### API
No new endpoint. The field is named `isExternal` in JSON.

| Endpoint | Change |
|---|---|
| `GET /api/savings/accounts`, `GET /api/savings/accounts/{id}` | Response adds `isExternal` (boolean, never null) |
| `POST /api/savings/accounts` | Optional `isExternal`; missing or null means `false` |
| `PUT /api/savings/accounts/{id}` | Optional `isExternal`; missing or null means unchanged |
| `GET /api/savings/accounts/pool-balance`, `GET /api/savings/funds/summary` | Same shape, External accounts left out |

New 400 responses, body `{"message": "..."}` (thrown as `IllegalStateException`, which `GlobalExceptionHandler`
already maps):

| Endpoint | Message |
|---|---|
| `POST /api/savings/accounts/{id}/link-transaction` | `Already a deposit to fund "Vacation". It can't also be a deposit to an External account.` |
| `POST /api/savings/events/link-transaction` | `Already a deposit to External account "IRA". It can't also be a fund deposit.` |
| `POST /api/savings/accounts/{id}/bulk-link-budget-item`, `.../bulk-link-transactions` | `Nothing linked: 1 transaction(s) already a fund deposit. They can't also be deposits to an External account.` |
| `POST /api/savings/events/bulk-link-budget-item`, `.../bulk-link-transactions` | `Nothing linked: 1 transaction(s) already a deposit to an External account. They can't also be fund deposits.` |

The names and the number are filled in from the data.

### Backend logic
**Pool sum.** `SavingsAccountRepository.sumActiveBalances()` adds `AND a.isExternal = false`. Keep the method name,
since existing tests mock it, and add a comment saying it is the pool available to funds. All pool checks and the
summary use this method, so nothing else changes there. Do not touch the check in `SavingsEventService.updateEvent`.

**`SavingsAccountService`**
- `createAccount`: set `isExternal` to `Boolean.TRUE.equals(request.getIsExternal())`.
- `updateAccount`: set it only when the request value is not null, before the save. No check against fund balances or
  existing links. In the usage note, a changed `isExternal` counts like a changed name.
- Inject `SavingsEventRepository`.
- `linkTransactionToAccount`: after the "already linked" check and before any balance change, if the account is
  External and the type is `DEPOSIT`, look up `savingsEventRepository.findByTransactionRef`. Refuse if that event's
  type is `DEPOSIT_ALLOCATED`.
- `performBulkLink`: after `toLink` is built and found non-empty, and before the balance check, apply the same rule
  with one `findByTransactionRefIn` query over the ids in `toLink`. Any match refuses the batch.

**`SavingsEventService`**
- Inject `SavingsAccountEventRepository`.
- `linkTransactionToFund`: after `requireLinkableOn` and before the pool check, if the type is `DEPOSIT_ALLOCATED`,
  look up `findByTransactionId`. Refuse if that event is a `DEPOSIT` on an External account.
- `performBulkLink`: after `toLink` is found non-empty and before the pre-flight checks, apply the same rule with one
  `findByTransactionIdIn` query over the ids in `toLink`.

The rule reads the account's setting at the time of linking. Both repository queries already fetch the account or
fund, so there are no per-transaction queries. The existing `@Transactional` boundaries stay. There is no division,
so no rounding.

**Paths checked that need no new rule**

| Path | Why |
|---|---|
| Editing an account or fund event | Changes amount, date and note only, never type, account or transaction |
| Editing a transaction, including Income/Expense | Updates linked amounts and dates; never creates a link or changes a link's type |
| Logging a deposit, reallocating, payout, closing a fund | Creates events without a transaction |
| CSV import, creating a transaction | Creates no links |
| Switching an account to External | Always allowed; existing double links stay as they are |

### Frontend
**`stores/savings.js`**
- `totalPoolBalance`: sum only accounts where `isExternal` is not true.
- New computed `externalAccounts` (accounts with `isExternal`) and `externalBalance` (their sum), both exported.
- `updateAccount`: after the account is replaced in the list, if `summary` is already loaded, await `fetchSummary()`.

**`SavingsPoolHeader.vue`**: External figure, shown when `externalAccounts.length > 0`.

**`ManageAccountsDialog.vue`**: chip, and a switch in the edit and add forms. `startEdit` loads `isExternal`,
`saveEdit` and `addAccount` send it, and the add form resets it to off after a successful add.

**Link dialogs**: no change. All three already show the server's `message` in the section where the button was pressed.

Loading, empty and offline behaviour stay as they are. A failed save keeps the edit form open and shows the dialog's
existing error alert.

### Look and flow
Header, wide screens:

```
+--------------------------------------------------------------+
| Total Pool  Allocated   Unassigned  Untracked  |  External   |
| $30,000.00  $21,500.00  $500.00     $8,000.00  |  $85,000.00 |
+--------------------------------------------------------------+
```

Phone (about 375 px):

```
+--------------------------------------+
|    Total Pool         Allocated      |
|    $30,000.00         $21,500.00     |
|    Unassigned         Untracked      |
|    $500.00            $8,000.00      |
|  ----------------------------------  |
|               External               |
|              $85,000.00              |
+--------------------------------------+
```

- Keep the existing four-column `v-row` as it is and put the External block next to it in a wrapper
  (`d-flex flex-column flex-md-row align-md-center`), with a vertical `v-divider` from `md` up and a horizontal one
  below `md`. Small tablets therefore use the phone arrangement, because five amounts do not fit side by side.
- External uses the same text classes as Untracked, in the normal colour, with no tooltip.

Manage Accounts dialog:

```
+------------------------------------------------------------+
| Manage Savings Accounts                                [x] |
|                                                            |
| 401k  (External)                    [history][edit][delete]|
| $80,000.00  as of Dec 31, 2026                             |
|                                                            |
| [529      ] [$ 5,000.00 ] [12/31/2026]        [save][close]|
| (o ) External                                 <- editing   |
|                                                            |
| Savings                             [history][edit][delete]|
| $30,000.00  as of Dec 31, 2026                             |
|------------------------------------------------------------|
| Add Account                                                |
| [Account name     ] [$ Balance   ] [As of date]            |
| ( o) External                                              |
|                                      [Close] [Add Account] |
+------------------------------------------------------------+
```

- Chip: `v-chip size="x-small" variant="tonal"`, text "External", after the account name. Hidden while editing.
- Switch: `v-switch` with label "External", `density="compact" color="primary" hide-details`, on its own line under
  the fields. In the edit row put it in the list item's default slot, because the title slot clips its content. The
  label gives it its keyboard and screen-reader name.
- The switch takes effect only when the check mark or Add Account is pressed.
- No helper text, tooltip or confirmation anywhere.

Manage Accounts dialog on a phone (about 375 px), with the 529 being edited:

```
+--------------------------------------+
| Manage Savings Accounts          [x] |
|                                      |
| Fidelity         [hist][edit][delete]|
| Retirement                           |
| Account                              |
| (External)                           |
| $80,000.00                           |
| as of Dec 31, 2026                   |
|                                      |
| [Name                ]               |
| [529                 ]               |
| [Balance             ]               |
| [$ 5,000.00          ]  [save][close]|
| [As of               ]               |
| [12/31/2026          ]               |
|  (o ) External                       |
+--------------------------------------+
```

Layout fixes, all in the template of `ManageAccountsDialog.vue`, using Vuetify utility classes and no custom CSS:
- **Name and chip:** wrap both in one element with `class="text-wrap text-break"` inside the title slot. This overrides
  the title's single-line clipping, so the name wraps and the chip moves to the next line when it does not fit. Put the
  8 px gap on the name (`mr-2`) instead of the chip (`ml-2`), so a wrapped chip lines up with the name.
- **Switches:** add `class="ml-3"` to both the edit and the add form's switch. The handle extends about 6 px left of the
  switch's own box when off, and the 12 px margin keeps it inside the clipped area.
- **Edit fields:** change the columns from `cols="5"`, `cols="4"`, `cols="3"` to `cols="12" sm="5"`, `cols="12" sm="4"`,
  `cols="12" sm="3"`, as the add form already does. The check and close buttons stay to the right of the fields.

## Files to change
Backend paths are under `backend/src/main/java/com/budget/` unless they start with `backend/`.

| File | New/Edit | Change |
|---|---|---|
| `backend/src/main/resources/db/changelog/023-add-is-external-to-savings-account.yaml` | New | Column |
| `backend/src/main/resources/db/changelog/db.changelog-master.yaml` | Edit | Include 023 |
| `model/SavingsAccount.java` | Edit | `isExternal` |
| `dto/SavingsAccountDTO.java` | Edit | Field and mapping |
| `dto/CreateSavingsAccountRequest.java`, `dto/UpdateSavingsAccountRequest.java` | Edit | Optional field |
| `repository/SavingsAccountRepository.java` | Edit | Pool query |
| `service/SavingsAccountService.java` | Edit | Create, update, link and bulk link rules |
| `service/SavingsEventService.java` | Edit | Link and bulk link rules |
| `frontend/src/stores/savings.js` | Edit | Totals, summary reload |
| `frontend/src/components/SavingsPoolHeader.vue` | Edit | External figure |
| `frontend/src/components/ManageAccountsDialog.vue` | Edit | Chip and switches |
| `frontend/scripts/usage-ranking.mjs` | Edit | Label of `SAVINGS_ACCOUNT_DETAILS_CHANGED` becomes "Changed a savings account's details"; the code stays |
| `CLAUDE.md` | Edit | See Documentation |

## Existing behaviour affected
- **Fund deposits:** the ceiling now leaves out External balances everywhere it is checked.
- **Pool rule:** funds may now exceed the pool after a switch. Nothing may assume Untracked is zero or more.
- **Year Report:** must not change. It reads accounts through its own queries, so its savings balance will be higher
  than Total Pool when there are External accounts.
- **Tests that need updating (tester):**
  - `SavingsEventServiceTest` needs a mock `SavingsAccountEventRepository`, and `SavingsAccountServiceTest` a mock
    `SavingsEventRepository`. Without them the new fields are null.
  - `frontend/tests/usage-ranking.test.js` contains the old label.

## Documentation
`CLAUDE.md`:
- **Database Migrations:** current migrations become 001–023.
- **Two-Layer Savings Model, Layer 1:** describe `isExternal`: left out of the pool, off by default, no effect on the
  Year Report.
- **Two-Layer Savings Model, pool enforcement line:** the pool is the active accounts that are not External. Switching
  an account to External can leave funds above the pool; deposits are then refused until that is fixed.
- **Transaction Linking to Savings:** a deposit to an External account cannot also be a fund deposit. It is checked
  when linking, in both orders; a bulk link refuses the whole batch; links made before the switch stay.

## Assumptions
- **Bulk links refuse the whole batch.** The user chose "always refuse", and the closed-fund and pool checks already
  work this way. Skipping would report the transactions as "already linked", which is wrong.
- **Existing double links stay** when an account becomes External, because excluding is always allowed. Removing them
  silently would change fund balances. No warning is shown.
- **The rule depends on the account's current setting**, so it stops applying when the account is switched back.
- **Only deposit plus deposit is refused.** All other combinations stay allowed.
- **This refusal overrides the brief** where it says links on excluded accounts work as they do now.
- **The refusal appears only after pressing Link**, not as a disabled option.
- **External is hidden when no account is External**, and is not repeated on the Summary tab.
- **The existing Untracked tooltip stays as it is.** No text is added.
- **Two link requests for one transaction at the same moment** could both pass the check. This is accepted for a
  household app, like the other savings checks.

## Open questions
None.
