# Household sign-in

Status: Built

## Problem
The deployed app has no login. Anyone who has the address can read, edit and delete real budgets,
transactions, salary and savings. Nothing bad is known to have happened, but being open to anyone is
the reason for this work.

## What the user wants
Only the user and a few chosen household members can get in. They sign in with Google, then use the one
shared budget exactly as it works today.

## Example
(Names and addresses are made up.) The allowed list holds `alex@example.com` and `sam@example.com`.

- Alex opens the app on a phone, taps "Sign in with Google" and lands on this month's budget. Alex opens
  it most days and is not asked to sign in again.
- Sam signs in on a laptop, adds an $84 grocery transaction, and Alex sees it in the same budget.
- A stranger finds the address and signs in with `other@example.com`. They see "This account doesn't have
  access" and no budget data.

## Must have
- Signed-out visitors see only a sign-in page.
- Sign in with Google, accepted only for email addresses on the allowed list.
- A clear "no access" message for any other Google account.
- Everyone on the list can see and edit everything in the one shared budget.
- A device stays signed in until it has gone about 30 days without use.
- A sign-out button.
- Existing data is kept unchanged.

## Not now
- Separate or private budgets per person.
- Different permissions, such as view-only or hidden salary.
- Showing who added or changed something.
- App-specific passwords or a shared household password.
- A screen for managing who has access.

## Rules and odd cases
- Removing an email from the list locks that person out, even on devices already signed in, once the
  App Runner settings update finishes (probably a few minutes).
- Running the app on your own computer never needs a Google sign-in, whichever database it uses,
  including the real Neon one. The deployed app always does.

## Constraints
- Sign-in is through Google.
- The allowed list lives in the deployment settings, since it almost never changes.

## Assumptions
- The lock covers the data itself, not just the screens: requests made without signing in are refused.
- If a sign-in expires mid-edit, the app says so and asks to sign in again. A change never fails silently.
- The installed phone app signs in the same way as the browser.
- Everyone in the household who needs access has a Google account.
