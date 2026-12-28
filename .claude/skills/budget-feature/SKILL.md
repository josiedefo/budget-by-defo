---
name: budget-feature
description: Build a feature through the planner, coder, tester and reviewer agents, with user approval of the spec.
argument-hint: "[what you want built]"
disable-model-invocation: true
---

# Feature pipeline

Request: $ARGUMENTS

You are the coordinator, in the main conversation. The user invoking this command is their request to
spawn the four project agents below. Run them one at a time, waiting for each result. You do not design,
code, test or review yourself, and you do not patch an agent's work: route problems to the agent that owns
them. Do not pass a `model` when spawning; each agent's file sets it.

If the request is empty, ask what to build and stop.

If any agent reports `GUARD INACTIVE`, stop the pipeline and tell the user: the role limits are not being
enforced. Likely causes are the hook missing from `.claude/settings.json` or `node` not being on the PATH.

## 0. Prepare

1. Run `git status --porcelain`. If there are uncommitted changes, ask the user whether to commit them,
   stash them or stop. Otherwise the review would mix them into this feature.
2. If on `main`, create and switch to `feature/<slug>`. If on another branch, ask whether to use it.
3. Record the base commit: `git rev-parse HEAD`.

## 1. Plan: `planner`

Send the request verbatim, any context from this conversation, and the spec path
`docs/specs/<today>-<slug>.md`.

If it returns open questions, ask the user, giving the planner's recommendations. Send the answers back
to the same planner (SendMessage, or a new planner with the spec path) and repeat until none are left.

## 2. Approval: STOP

Read the spec. Give the user its link, a short summary, the acceptance criteria, the riskiest part and the
assumptions. Ask for approval and **wait**. Silence, or an answer to a different question, is not
approval. Send change requests to the planner, then ask again.

On approval, change `Status: Draft` to `Status: Approved`.

## 3. Build: `coder`

Send the spec path. If it reports a spec gap, take it to the user, have the planner update the spec, get
approval of that change, then resume the coder. Gaps do not use up a fix round.

## 4. Test: `tester`

1. Run `node .claude/hooks/product-fingerprint.mjs` and keep the hash.
2. Send the spec path, the base commit and the coder's list of changed files. Leave out the coder's opinion
   of whether it works.
3. Run the fingerprint again. If it differs, stop and show the user what changed: the tester's ban was
   breached and its result cannot be trusted.

PASS: go to step 5. FAIL because of product bugs: go to step 6. A failure the tester shows is unrelated to
this change goes in the final report, not to the coder.

## 5. Review: `reviewer`

Send the spec path and the base commit; on a re-review, also the previous findings. Always use a new
reviewer so that it looks with fresh eyes. APPROVE: go to step 7. CHANGES REQUIRED: go to step 6.

## 6. Fix loop: at most 2 rounds in total

Count rounds across tests and review together, and tell the user when one starts.

1. Send the bugs or the BLOCKER and MAJOR findings, verbatim, to the coder. MINOR findings go in the final
   report instead. A finding only about tests goes to the tester, and still counts as a round.
2. Go back to step 4, and then step 5. A fix is never accepted without a new test run and review.

If problems remain after round 2, or the coder disputes a finding, stop. Give the user the remaining
problems, both sides of any dispute, and your recommendation.

## 7. Report

Tell the user, briefly:
- what was built, with a link to the spec
- test results with real counts, and the reviewer's verdict
- fix rounds used and what they fixed
- open MINOR findings and what to check by hand

Leave everything uncommitted and ask whether to commit. Never push, merge or deploy unless asked.
