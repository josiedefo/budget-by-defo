# Budget App

A personal budget tracking application to manage your finances month by month.

## Features

### Budget Management
- **Monthly Budget View** - Track income and expenses for each month
- **Yearly Overview** - See your financial summary across all months
- **Planned vs Actual** - Compare what you budgeted against actual spending
- **Custom Sections** - Add your own budget categories
- **Default Categories** - Comes with Income, Housing, Transportation, Food, Utilities, Healthcare, Entertainment, and Savings
- **Exclude Items** - Optionally exclude specific budget items from overall calculations
- **Key Item Tags** - Tag budget items as "key" from the monthly view (bookmark icon); tagged items and their diff appear beneath the month row on the yearly overview to quickly explain savings variance
- **Spending Insights** - Click any budget item's name (Monthly view) or a key-item chip (Yearly view) to open a year-long insight for that item: its share of the month's spending, annual/year-to-date/monthly-average totals, and a month-by-month actual-vs-planned chart

### Transactions
- **Transaction Tracking** - Record individual transactions with date, amount, description, and type
- **Link to Budget** - Associate transactions with budget sections and items
- **CSV Import** - Bulk import transactions from CSV files with column mapping; budget items that exist in the CSV but not in the budget month are auto-created in the correct section
- **Click-to-View** - Click on actual amounts to view related transactions
- **Uncategorized Filter** - One-click chip to show only transactions not yet assigned to any budget section
- **Link to Savings** - Link any transaction to a savings account event or savings fund event; bank icon on each row turns teal when linked; deleting a linked transaction also deletes its associated savings events and reverses their balance impact
- **Bulk Link by Budget Item** - From the Monthly Budget view, bulk-link all transactions for a budget item to a savings account or fund in one action; icon turns teal when all transactions are linked
- **Bulk Delete** - Select individual transactions via checkboxes or use "Select all N matching results" to select every transaction matching the current filter; delete all selected in one action with a confirmation dialog

### Planner
- **Monthly Plans** - Create detailed plans for individual budget items
- **Plan Items** - Break down planned amounts into specific line items
- **Auto-Sync** - Plan totals automatically update budget item planned amounts
- **Copy From carries Plans** - When copying planned amounts from a previous month, any Plan linked to a source budget item is automatically copied to the target month and linked to the matching target budget item (existing target plans are replaced)
- **Live Source Links** - Plan items added from a recurring payment or salary stay linked to their source via a database FK; clicking the icon in the plan opens the source directly in edit mode
- **Cascade Updates** - Editing a recurring payment or salary automatically updates the name and amount on all linked plan items across all months, then recalculates plan totals and budget item planned amounts; existing plans are backfilled on first edit so the live link applies retroactively

### Recurring Payments
- **Recurring Payment Templates** - Define recurring payments once (Netflix, Gym, etc.)
- **Quick Add to Plans** - Easily add recurring payments to any plan
- **Recurrence Options** - Weekly, Monthly, Quarterly, Semi-Annually, or Yearly
- **Visual Indicator** - Plan items from recurring payments show a clickable repeat icon that opens the source in edit mode

### Salaries
- **Salary Templates** - Define salary entries with gross pay and payroll deductions
- **Payroll Deductions** - Track Federal Tax, Medicare, Social Security, 401K, HSA, Medical Insurance, FSA, and extra tax withholding
- **Net Pay Calculation** - Automatically calculates net pay from gross minus all deductions
- **Dollar / Percentage Toggle** - Enter deduction fields as flat dollar amounts or as a percentage of gross pay; toggle converts all values in-place and shows a live `= $X.XX` hint beneath each field; the net pay preview updates instantly; values are always stored as dollars
- **Quick Add to Plans** - Add salaries to plans as income items using the computed net pay
- **Visual Indicator** - Plan items from salaries show a clickable dollar icon that opens the source in edit mode

### Savings
- **Savings Pool** - Aggregate multiple physical savings accounts into a single tracked pool
- **Fund Buckets** - Allocate pool money into named funds with five goal types: Target, Target with Deadline, Spend-Down, Spend-as-You-Go, and No Goal
- **Deposit & Withdrawal** - Log deposits to funds and withdrawals from funds; pool enforcement prevents over-allocation
- **Reallocation** - Move money between funds atomically with paired ledger events
- **Spend-Down Payout** - Process scheduled payouts for spend-down funds once the payout date is reached
- **Edit & Delete Events** - Correct deposit and withdrawal events; balance is automatically reversed or adjusted
- **Event History** - Full per-fund event history with type badges (Deposit, Withdrawal, Reallocation, Payout)
- **Account Management** - Add and manage physical savings accounts with balance and as-of date
- **Account Event History** - Per-account deposit/withdrawal history with correct running balances computed chronologically (not by insertion order); as-of date automatically reflects the latest transaction
- **Summary Panel** - Year summary with total pool, allocated, unassigned, remaining-to-save, and upcoming deadlines
- **Transaction Links** - Link a budget transaction to a savings account event or fund event; navigate directly from a savings event back to the linked transaction
- **Bulk Transaction Links** - From the Monthly Budget view, bulk-link all transactions for a budget item to a savings account or fund; linked state shown in the dialog and reflected on the budget item icon

## Tech Stack

| Layer | Technology |
|-------|------------|
| Frontend | Vue 3, Vuetify 3, Pinia, Vue Router |
| Backend | Java 25, Spring Boot 3.5, Spring Data JPA |
| Database | PostgreSQL 17 |

## Prerequisites

- Java 25 or higher
- Node.js 18 or higher
- Docker and Docker Compose

## Getting Started

### Option 1: Run Everything with Docker (Recommended)

Build and start the entire application:

```bash
docker-compose up --build
```

This starts:
- PostgreSQL 17 database on port 5433
- Budget app (frontend + backend) on port 8080

Access the app at http://localhost:8080

### Option 2: Run Services Separately

#### 1. Start the Database (Local DB)

```bash
docker-compose up postgres -d
```

#### 2. Run the Backend (Local DB)

```bash
cd backend
mvn spring-boot:run
```

Running through Maven skips Google sign-in, and the backend accepts connections only from the same computer.

#### 3. Run the Backend (Neon DB)

Set the following Windows environment variables first (search "Environment Variables" in the Start menu):

| Variable | Value |
|----------|-------|
| `NEON_DATABASE_URL` | `jdbc:postgresql://<your-neon-host>/budget_db?sslmode=require` |
| `NEON_DATABASE_USERNAME` | your Neon username |
| `NEON_DATABASE_PASSWORD` | your Neon password |

Then run with the `neon` profile:

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=neon
```

As with the local database, this skips Google sign-in and accepts connections only from the same computer.

#### 4. Run the Frontend

```bash
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173` in your browser.

## Database

The app supports two database configurations:

| Profile | Database | Usage |
|---------|----------|-------|
| default | PostgreSQL 17 (Docker) | Local development |
| `neon` | Neon PostgreSQL 17 (cloud) | Production / remote |

Database schema is managed by **Liquibase** — migrations run automatically on startup.

## Deployment

The app is deployed on **AWS App Runner** with **Neon PostgreSQL** as the database.

### Architecture

```
Internet → AWS App Runner (Docker container)
                    ↕
           Neon PostgreSQL (serverless)
```

### Build and Deploy

Use the included PowerShell script (requires AWS CLI and Docker):

```powershell
.\deploy.ps1                      # deploys to us-east-1 (default)
.\deploy.ps1 -Region us-west-2    # override region
```

Or type `/deploy` in Claude Code for a guided one-click deployment.

The script handles ECR authentication, Docker build & push, and triggers the App Runner redeployment automatically.

### App Runner Environment Variables

| Variable | Description |
|----------|-------------|
| `SPRING_DATASOURCE_URL` | Neon JDBC connection string |
| `SPRING_DATASOURCE_USERNAME` | Neon username |
| `SPRING_DATASOURCE_PASSWORD` | Neon password |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | Set to `validate` |
| `SPRING_PROFILES_ACTIVE` | Set to `neon` |
| `BUDGET_AUTH_GOOGLE_CLIENT_ID` | Required. Google client ID, see [Google sign-in setup](#google-sign-in-setup) |
| `BUDGET_AUTH_GOOGLE_CLIENT_SECRET` | Required. Google client secret |
| `BUDGET_AUTH_ALLOWED_EMAILS` | Required. Comma-separated Google emails that may sign in |
| `BUDGET_AUTH_PUBLIC_URL` | Optional. The app's `https://` address; set it only if Google shows `redirect_uri_mismatch` although the redirect URI is entered correctly |

Never set `BUDGET_AUTH_LOCAL_MODE` or `BUDGET_AUTH_LOCAL_BIND_ADDRESS` in App Runner. Local mode turns sign-in off.
The app does not start if a required setting is missing.

### Google sign-in setup

"Sign in with Google" works only for apps registered with Google, and Google Cloud is the website where you register
them. Nothing moves there: the app stays on AWS and the data stays in Neon. Do not put the values from this guide in
the repository.

**What you need**

- A normal Google account. It will own the registration, so use one you will keep. It does not have to be on the
  allowed list.
- You will be asked to accept Google's terms, and Google may require 2-step verification on that account.
- At the time of writing, basic sign-in is free and needs no billing account. If Google offers a free trial that asks
  for a card, skip it.

Google renames its menus from time to time. If a name below does not match, look for the screen that does what the
step describes, or use the search box at the top of the page.

**A. Find the app's address**

1. Sign in to the AWS console, choose the region the app is deployed in (`us-east-1` unless you changed it), and open
   **App Runner**.
2. Open the service `budget-by-defo-service` and copy its **Default domain**. It ends in `awsapprunner.com`.
3. If people open the app at a different address, such as your own domain, note that one as well.

**B. Create a project.** A project is a folder that holds the registration.

1. Go to `https://console.cloud.google.com`, sign in and accept the terms.
2. Open the project picker at the top of the page and choose **New project**.
3. **Project name:** `Budget App`. **Location** or **Organization:** leave as it is.
4. Choose **Create**, then check that the project picker shows `Budget App`.

**C. Set up the consent screen.** This describes the app to people when they sign in.

1. In the menu, open **APIs & Services**, then **OAuth consent screen**. It may open as **Google Auth Platform**.
   Choose **Get started** if it is offered.
2. **App name:** `Budget App`. **User support email:** your own address. People signing in may be able to see both.
3. **Audience** or **User type:** **External**. This lets ordinary Google accounts reach the sign-in. The app's own
   allowed list still decides who gets in.
4. **Contact information** or **Developer contact:** your own address.
5. Accept the user data policy and choose **Create** or **Save**.
6. Leave everything else blank, including the logo, home page, privacy policy and authorised domains. A logo can
   trigger a Google review. If asked about **Scopes** or **Data access**, add nothing, or only `openid` and `email`.
   Test users are not needed.

**D. Leave it in "Testing".** Do not publish. Google keeps **Publish app** disabled until the Branding page is complete, and
its help pages require home page, privacy policy and terms links for published apps. This app does not need any of that:
it asks only for `openid` and `email`, and for such apps Google says that, even in "Testing", people do not need to be
listed as test users, see no warning and are not cut off after 7 days
([Manage App Audience](https://support.google.com/cloud/answer/15549945)). The app's own allowed list still decides who
gets in. Asking for any other scope would end this exception.

**E. Create the client.** This gives you the ID and secret that the app uses to identify itself to Google.

1. First, open the App Runner settings (see [App Runner Environment Variables](#app-runner-environment-variables)) in
   a second browser tab, so the secret can go straight there.
2. In Google Cloud, open **Clients**, or **APIs & Services** then **Credentials**. Choose **Create client**, or
   **Create credentials** then **OAuth client ID**.
3. **Application type:** **Web application**. **Name:** `Budget App web`. Only you see this name.
4. **Authorised JavaScript origins:** leave blank.
5. **Authorised redirect URIs:** choose **Add URI** and enter the address from part A in this form, with `https://` at
   the start and no slash at the end:
   `https://<app address>/api/auth/callback/google`
   If people use more than one address, add one line for each. A single wrong character makes Google show
   `redirect_uri_mismatch`.
6. Choose **Create**. Google shows a **Client ID** and a **Client secret**.

**F. Copy the ID and secret**

1. Paste each one directly into App Runner, into the settings listed in
   [App Runner Environment Variables](#app-runner-environment-variables).
2. Treat the secret like a password. Never put it in the repository, a document, a screenshot or a chat, including one
   with Claude. The client ID is not secret.
3. Google may show the secret only once, so do not close the window until it is saved in App Runner. If you lose it,
   open the client in Google Cloud, create a new secret and use that one instead.

At the time of writing, a new client or a changed redirect URI can take from a few minutes to a few hours to start
working.

### Adding or removing someone

Edit `BUDGET_AUTH_ALLOWED_EMAILS` in App Runner and save. A removed person is locked out when the update finishes,
probably a few minutes later. Check that the update succeeded, because a failed update leaves the old list active.

### Rolling back

Any version from before Google sign-in was added is open to anyone. Do not roll back to one; pause the service instead.

### Usage log

The deployed app logs the kind and time of each change, and nothing else about it. To rank the most repeated actions,
run `node frontend/scripts/usage-ranking.mjs` from the project root (needs `aws login`).

Do this once, after the feature is deployed, to turn on 12-month deletion. **Warning:** it permanently deletes **all**
of the app's log lines older than 365 days, not only usage lines, now and from then on. Run it in PowerShell (Git Bash
would alter the leading `/aws/`):

```powershell
$groups = (aws logs describe-log-groups --log-group-name-prefix /aws/apprunner/budget-by-defo-service/ --region us-east-1 --query "logGroups[?ends_with(logGroupName, '/application')].logGroupName" --output text) -split '\s+' | Where-Object { $_ }
foreach ($g in $groups) { aws logs put-retention-policy --log-group-name $g --retention-in-days 365 --region us-east-1 }
```

Until this is done, records are kept forever. To check it works, make one change in the deployed app, wait a minute and
run the script: it should show that action and no retention note.

If the App Runner service is ever recreated, it gets a new log group, so repeat the step above.

## Project Structure

```
budget-by-defo/
├── backend/                    # Spring Boot REST API
│   └── src/main/
│       ├── java/com/budget/
│       │   ├── controller/     # REST endpoints
│       │   ├── service/        # Business logic
│       │   ├── repository/     # JPA repositories
│       │   ├── model/          # Entity classes
│       │   └── dto/            # Request/Response DTOs
│       └── resources/
│           ├── application.properties        # Local (Docker) config
│           ├── application-neon.properties   # Neon (cloud) config
│           └── db/changelog/                 # Liquibase migrations
├── frontend/                   # Vue.js application
│   └── src/
│       ├── views/              # Page components
│       ├── components/         # Reusable components
│       ├── stores/             # Pinia state management
│       └── services/           # API client
├── Dockerfile                  # Multi-stage build
├── docker-compose.yml          # Local dev with PostgreSQL 17
├── CLAUDE.md                   # Technical documentation
└── README.md                   # This file
```

## API Overview

### Budgets
| Endpoint | Description |
|----------|-------------|
| `GET /api/budgets/{year}/{month}` | Get or create monthly budget |
| `GET /api/budgets/{year}` | Get yearly summary |
| `GET /api/budgets/{year}/item-insight` | Get a year-long insight for one budget item (params: `section`, `item`) |
| `POST /api/sections` | Add a new section |
| `POST /api/items` | Add a new budget item |
| `PUT /api/items/{id}` | Update a budget item |
| `DELETE /api/items/{id}` | Delete a budget item |

### Transactions
| Endpoint | Description |
|----------|-------------|
| `GET /api/transactions` | List transactions with filters (startDate, endDate, type, merchant, sectionName, budgetItemName, transactionId, uncategorized) |
| `POST /api/transactions` | Create a transaction |
| `PUT /api/transactions/{id}` | Update a transaction |
| `DELETE /api/transactions/{id}` | Delete a transaction |
| `POST /api/transactions/import` | Import transactions from CSV |

### Plans
| Endpoint | Description |
|----------|-------------|
| `GET /api/plans` | List plans for a month |
| `GET /api/plans/{id}` | Get a plan with items |
| `POST /api/plans` | Create a plan |
| `PUT /api/plans/{id}` | Update plan items |
| `DELETE /api/plans/{id}` | Delete a plan |

### Recurring Payments
| Endpoint | Description |
|----------|-------------|
| `GET /api/subscriptions` | List all active recurring payments |
| `POST /api/subscriptions` | Create a recurring payment |
| `PUT /api/subscriptions/{id}` | Update a recurring payment |
| `DELETE /api/subscriptions/{id}` | Delete (deactivate) a recurring payment |

### Salaries
| Endpoint | Description |
|----------|-------------|
| `GET /api/salaries` | List all active salaries |
| `GET /api/salaries/{id}` | Get a salary with computed net pay |
| `POST /api/salaries` | Create a salary |
| `PUT /api/salaries/{id}` | Update a salary |
| `DELETE /api/salaries/{id}` | Delete (deactivate) a salary |

### Savings Accounts
| Endpoint | Description |
|----------|-------------|
| `GET /api/savings/accounts` | List all active savings accounts |
| `GET /api/savings/accounts/{id}` | Get a savings account |
| `POST /api/savings/accounts` | Create a savings account |
| `PUT /api/savings/accounts/{id}` | Update a savings account |
| `DELETE /api/savings/accounts/{id}` | Deactivate a savings account |
| `GET /api/savings/accounts/pool-balance` | Get total pool balance |
| `GET /api/savings/accounts/{id}/events` | Get account event history |
| `POST /api/savings/accounts/{id}/deposit` | Log a deposit to an account |
| `POST /api/savings/accounts/{id}/withdrawal` | Log a withdrawal from an account |
| `PUT /api/savings/accounts/events/{eventId}` | Update an account deposit or withdrawal event |
| `DELETE /api/savings/accounts/events/{eventId}` | Delete an account deposit or withdrawal event |

### Savings Funds
| Endpoint | Description |
|----------|-------------|
| `GET /api/savings/funds` | List all active funds |
| `GET /api/savings/funds/{id}` | Get a fund |
| `POST /api/savings/funds` | Create a fund |
| `PUT /api/savings/funds/{id}` | Update a fund |
| `DELETE /api/savings/funds/{id}` | Deactivate a fund (must have zero balance) |
| `GET /api/savings/funds/summary` | Get year summary with upcoming deadlines |

### Savings Accounts — Transaction Links
| Endpoint | Description |
|----------|-------------|
| `POST /api/savings/accounts/{id}/link-transaction` | Link a single transaction to an account event |
| `POST /api/savings/accounts/{id}/bulk-link-budget-item` | Bulk-link all transactions for a budget item to an account |

### Savings Events (Fund)
| Endpoint | Description |
|----------|-------------|
| `GET /api/savings/events/fund/{fundId}` | Get event history for a fund |
| `POST /api/savings/events/deposit` | Log a deposit to a fund |
| `POST /api/savings/events/withdrawal` | Log a withdrawal from a fund |
| `POST /api/savings/events/reallocate` | Move money between two funds |
| `POST /api/savings/events/payout/{fundId}` | Process payout for a spend-down fund |
| `PUT /api/savings/events/{id}` | Update a deposit or withdrawal event |
| `DELETE /api/savings/events/{id}` | Delete a deposit or withdrawal event |
| `POST /api/savings/events/link-transaction` | Link a single transaction to a fund event |
| `POST /api/savings/events/bulk-link-budget-item` | Bulk-link all transactions for a budget item to a fund |

### Savings — Link Status
| Endpoint | Description |
|----------|-------------|
| `GET /api/savings/link-status/budget-items` | Batch link status for budget items (`ids`, `startDate`, `endDate`) |

## License

MIT
