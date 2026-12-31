# Exclude savings accounts from the money available to funds

Status: Built

## Problem
The user keeps local versions of external accounts (401k, IRA, 529) in the app to track monthly savings to them.
They will not use that money, but every account counts toward the pool that funds draw from. Total Pool and
Untracked are therefore inflated and look like money that could be given to funds. Today the only way to take an
account out is to delete it.

## What the user wants
Mark an account as excluded, so its balance no longer counts as available to funds, while still tracking the
account as before.

## Example
Illustrative numbers, not the user's own. A savings account holds $30,000, a 401k $80,000 and a 529 $5,000. Funds
hold $22,000.

| | Today | 401k and 529 excluded |
|---|---|---|
| Total Pool | $115,000 | $30,000 |
| Untracked | $93,000 | $8,000 |
| External | not shown | $85,000 |

## Must have
- A per-account setting, for new and existing accounts, that can be switched back at any time.
- Excluded balances leave Total Pool and Untracked, and funds cannot draw on them.
- Excluded accounts keep their balance and history on the Savings page and are recognisable as excluded.
- One total for all excluded accounts on the Savings page.
- Deposits, withdrawals and transaction links on excluded accounts work as they do now.

## Not now
- Splitting external savings out in the Year Report.

## Rules and odd cases
- Year Report: money moved into an excluded account still counts as saved. Nothing changes there.
- Excluding is always allowed, even if funds then hold more than the pool. Untracked shows negative in red, and new
  fund deposits stay blocked until that is fixed.
- The excluded money is in no fund today, so no fund has to change.

## Constraints
None stated.

## Assumptions
- The label "External" is a working name.
- Existing accounts stay included until the user excludes them.
