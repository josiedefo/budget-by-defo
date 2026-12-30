# Find the most repeated actions

Status: Built

## Problem
The user can name several things they do over and over in the app, but not which costs the most effort. The
app keeps no record of how it is used, so choosing what to improve next is a guess.

## What the user wants
When choosing what to improve, they ask Claude which actions the household repeats most and get a ranked
list based on real use.

## Example
(Numbers are made up.) After a month of normal use, the user asks "what do we repeat most?" and gets:

1. Categorized a transaction, one at a time: 212 times in 9 sittings, up to 45 in a row
2. Edited a planned amount: 96 times in 3 sittings, up to 38 in a row
3. Linked a transaction to savings, one at a time: 31 times in 12 sittings, up to 4 in a row

They decide to build bulk categorizing next.

## Must have
- The deployed app records each change made in it: what kind of action it was, and when.
- Action kinds are specific enough to act on. "Categorized a transaction" and "changed a transaction's
  amount" are different actions, even though both edit a transaction.
- Claude can produce the ranking on request: total, number of sittings, and longest run in one sitting.
- Repeats within one sitting matter more than the same total spread over a month.

## Not now
- A usage page in the app.
- Who did each action, or whether it was on a phone or desktop.
- Page views, searches and filtering.
- Abandoned actions, slow pages and errors.
- Edit history, old values, undo, or a sign-in log.

## Rules and odd cases
- Never recorded: the person, amounts, merchants, notes, or names of items, funds and accounts.
- A bulk action counts once. Importing 80 transactions is one import, not 80 additions.

## Constraints
- No new screen. The ranking is something the user asks Claude for.

## Assumptions
Confirmed by the user in the summary:
- Only the deployed app counts in the ranking. Running it on your own computer prints the same lines to the
  console, whichever database it uses, and they are never ranked. (Changed 2026-12-30: local runs were silent.)
- Records are deleted after 12 months.
- If recording fails, the user's change still saves normally.

Not confirmed:
- A sitting ends after about 30 minutes without a change.
- Because people are not recorded, two people editing at the same time count as one sitting.
- An action that fails or is refused is not counted.
- Tracking starts when this is deployed. Earlier activity cannot be reconstructed.
