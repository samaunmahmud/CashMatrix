<p align="center">
  <img src="frontend/public/icon-192.png" alt="CashMatrix logo" width="96" height="96">
</p>

<h1 align="center">CashMatrix</h1>

<p align="center">
  <a href="https://github.com/samaunmahmud/CashMatrix/actions/workflows/ci.yml"><img src="https://github.com/samaunmahmud/CashMatrix/actions/workflows/ci.yml/badge.svg" alt="CI status"></a>
</p>

<p align="center">
  <strong>All your money, bills and dates in one place.</strong><br>
  A full-stack personal finance tracker: link your bank, see where your money goes, set budgets,<br>
  and get reminded before every payment is due.
</p>

<p align="center">
  <a href="https://cashmatrix-teal.vercel.app"><strong>Try the live demo →</strong></a><br>
  <sub>No sign-up needed: press "Try the demo" to look around an account with made-up data.<br>
  The demo runs in your browser, so it opens at once. A real account uses the API, whose free server sleeps when idle.</sub>
</p>

<p align="center">
  <img alt="Java 17" src="https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white">
  <img alt="Spring Boot 3.3" src="https://img.shields.io/badge/Spring_Boot-3.3-6DB33F?logo=springboot&logoColor=white">
  <img alt="React 19" src="https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black">
  <img alt="Vite" src="https://img.shields.io/badge/Vite-8-646CFF?logo=vite&logoColor=white">
  <img alt="PostgreSQL" src="https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white">
  <img alt="Plaid" src="https://img.shields.io/badge/Open_banking-Plaid-111111">
  <img alt="PWA" src="https://img.shields.io/badge/PWA-installable-5A0FC8?logo=pwa&logoColor=white">
</p>

<p align="center">
  <img src="docs/screenshots/hero.png" alt="CashMatrix on a desktop and a phone: the home screen showing what is safe to spend before payday, with the next five weeks drawn as one stripe a day" width="900">
</p>

---

## The 60-second version

- **What it is:** a personal finance tracker you run yourself. Link a bank through open banking, and it pulls in two years of transactions, finds the subscriptions, puts every bill on a calendar and tells you what is safe to spend before payday.
- **Who it's for:** anyone who has money arriving and leaving on different days of the month and wants to know, before they spend, whether a purchase will leave them short.
- **What makes it different:** it answers the question people actually ask — *can I afford this?* — rather than showing a pie chart of last month. Type a price and every day between now and payday redraws. It says yes, or names the day to wait for.
- **What it's built from:** a Spring Boot API, a React PWA, PostgreSQL, Plaid for open banking, passkeys and JWTs for sign-in, Web Push for alerts, and 244 automated tests across four CI jobs.

## Contents

- [The problem](#the-problem)
- [What CashMatrix does](#what-cashmatrix-does)
- [Who it helps](#who-it-helps)
- [Results in numbers](#results-in-numbers)
- [A tour of the app](#a-tour-of-the-app)
- [How it works](#how-it-works)
- [Tech stack](#tech-stack)
- [Design decisions](#design-decisions)
- [Security notes](#security-notes)
- [Getting started](#running-it-locally)
- [Tests](#tests)
- [Project structure](#project-structure)
- [Limitations](#limitations)
- [What's next](#whats-next)

---

## The problem

A bank app tells you your balance. It does not tell you what that balance already belongs to.

Rent leaves on the 1st, the council tax on the 3rd, four subscriptions somewhere in the middle, and your wages arrive on the 28th. The number on the screen on the 12th is not yours to spend — most of it is already promised. People find this out by running short at the end of the month, not by being told in advance.

The usual answer is a budgeting app that shows you where last month's money went. That is a report on a decision you have already made. The decision worth helping with happens earlier, at the moment you are deciding whether to buy something.

## What CashMatrix does

It works out which of your money is already spoken for, and shows you what is left day by day between now and payday.

It finds your payday from past wages, takes off the bills still to come, and draws the next five weeks as one stripe a day, each as tall as your balance will be. Then you can type a price into it. Every stripe after that day drops, and the app answers in words: yes, or wait until Monday the 28th, or the most that would fit is £430.

Around that sit the ordinary parts of a finance tracker: accounts and statements, spending by category and retailer, budgets, savings goals, a payment calendar, and alerts in the app, by email and on your phone. The subscriptions are found for you by spotting repeating charges in the transactions, and a price rise on any of them is flagged.

## Who it helps

- **Someone paid monthly with bills spread across it** — the gap between the 12th and payday is where overdrafts happen, and that gap is what the stripes draw.
- **Someone with more subscriptions than they can name.** Repeating charges are found in the transaction history rather than typed in, and a price rise is noticed on the charge, not in an email you did not read.
- **Someone who wants to try it before trusting it with a bank login.** The demo opens with made-up data and no sign-up, and runs entirely in the browser.

## Results in numbers

Every figure here was measured on this branch, on the commands given. Nothing is estimated.

| | | |
|---|---|---|
| **244** | automated tests | 188 backend (30 classes, in-memory database), 56 frontend |
| **4** | CI jobs on every push | backend tests, frontend lint and tests, the accessibility sweep, and a Docker image that opens the demo with no database |
| **32** | accessibility audits per CI run | 8 pages x light/dark x desktop/phone, **0 violations** — there were 28 before this branch |
| **~0.16 s** | from pressing "Try the demo" to a rendered dashboard | measured 3 times on a local preview build: 167, 165, 161 ms |
| **129 kB** | JavaScript over the wire | 413 kB raw, gzipped; plus 11.5 kB of CSS |
| **48** | REST endpoints | across 124 Java files, ~7,700 lines |

Reproduce them:

```bash
cd backend  && ./mvnw test                       # 188 tests
cd frontend && npm test                          # 56 tests
cd frontend && npm run a11y                      # 32 audits in a real browser
cd frontend && npm run build                     # bundle sizes
```

## Highlights

- **Bank connections** through Plaid (UK banks by default), with up to two years of history on the first import and a background sync every four hours
- **A clear picture of your money**: balance after card debt, spending by category or retailer, and month-by-month trends compared with last month
- **Subscriptions found for you**: weekly, monthly and yearly charges are spotted in your transactions and added to your calendar in one tap
- **Try it without signing up**: a "Try the demo" button opens a read-only example account with two years of made-up UK spending, built in the browser
- **Where the month is heading**: a forecast of this month's spending from what's gone out, the bills still to come and your usual everyday pace
- **Safe to spend until payday**: spots your payday from past wages, takes off the bills due before it, and draws the next five weeks as tiger stripes, one a day, as tall as your balance
- **Can I afford it?**: type a price and every stripe after it drops. It says yes, tells you the day to wait for, or gives the most that would fit
- **Price change alerts** when a bill or subscription on your calendar is charged at a new price, which then goes on the calendar
- **Budgets** per category, with warnings at 80% and when you go over
- **Savings goals** with a progress ring, a "save this much a month" plan when you set a date, and a message when you get there
- **Regular saving**: £50 every week or month on your calendar, with the date you'll reach the goal; recorded for you if you have a standing order, or a nudge on the day if not
- **Monthly summary**: "Your September" with spending against the month before, where it went, biggest purchases, budgets kept and money saved, sent early each month
- **Every transaction in one place**: search and filter across all accounts, re-file a transaction under your own category, add a note, and export to CSV for a spreadsheet
- **Category rules**: "always file Tesco under Groceries" re-files past transactions from that retailer and new ones as they sync
- **Payment calendar** for bills, subscriptions and tasks, with repeats and a reminder before each one
- **Alerts** in the app, by email and as push notifications on your phone, including money in and out
- **Passkey login** with fingerprint or face (WebAuthn)
- **Works on phones**: responsive layout with a bottom navigation bar, installable to the Home Screen
- **Dark mode** that follows your device, or pick light or dark in Settings

## A tour of the app

### Can I afford it?
£800 today would leave too little for the train tickets and everyday spending, so the answer is to wait for payday. The faded stripes are the balance without it.

<img src="docs/screenshots/can-i-afford-it.png" alt="Typing £800 lowers every stripe after payday, with the answer: wait until Monday 28 December" width="900">

### Accounts and statements
Every account has a searchable statement grouped by day, with money in / money out filters and pending labels.

<img src="docs/screenshots/desktop-account.png" alt="Account statement grouped by day with search and filters" width="900">

### Calendar
Payments, subscriptions and tasks on a month view, with what's coming up in the next 30 days.

<img src="docs/screenshots/desktop-calendar.png" alt="Month calendar with subscriptions, payments and tasks" width="900">

### Budgets
Monthly limits per category that turn amber near the limit and red when you go over, plus a daily allowance for the rest of the month.

<img src="docs/screenshots/desktop-budgets.png" alt="Budgets with progress bars showing on track, nearly used and over budget" width="900">

### Savings goals
Put money aside for something and watch it fill up. With a target date, each goal says how much to save a month; with a regular saving, it says when you'll get there.

<img src="docs/screenshots/desktop-goals.png" alt="Savings goals with progress rings and a standing order" width="900">

### Monthly summary
A look back at each month, with links into the transactions behind every figure.

<img src="docs/screenshots/desktop-summary.png" alt="Monthly summary showing spending, change from the month before, categories, biggest purchases and budgets" width="900">

### Alerts
Budget warnings, payment reminders, price changes and money in / out, with an unread count on the bell.

<img src="docs/screenshots/desktop-alerts.png" alt="Alerts list with budget warnings, payment reminders and a price rise" width="900">

### On your phone

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/mobile-home.png" alt="Home on a phone" width="200"><br><sub>Home</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-account.png" alt="Account statement on a phone" width="200"><br><sub>Statement</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-calendar.png" alt="Calendar on a phone" width="200"><br><sub>Calendar</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-budgets.png" alt="Budgets on a phone" width="200"><br><sub>Budgets</sub></td>
  </tr>
</table>

### Sign in
<img src="docs/screenshots/desktop-login.png" alt="Login screen with password, passkey and demo options" width="900">

<sub>All screenshots use the made-up demo account.</sub>

## How it works

```mermaid
flowchart LR
    U[Browser / phone<br>React PWA] -- REST + JWT --> API[Spring Boot API]
    API -- JPA --> DB[(PostgreSQL)]
    API -- accounts, transactions --> P[Plaid]
    API -- email --> SMTP[SMTP server]
    API -- Web Push --> WP[Browser push services]
    S[Scheduled jobs:<br>bank sync, reminders, budget and price alerts] --> API
```

- The **React** frontend talks to a stateless **Spring Boot** REST API using JWTs (or passkeys to sign in).
- The API links banks through **Plaid**, stores accounts and transactions in **PostgreSQL**, and never sends the Plaid access token to the browser.
- **The demo** answers the same requests in the browser ([`frontend/src/demo`](frontend/src/demo)), so it needs no server. The trade-off is that its sums are written twice, once in Java and once in JavaScript; tests check the demo's reports against its own transactions.
- **Scheduled jobs** sync banks, create reminders and check budgets, then deliver alerts in the app, by email and through Web Push (VAPID).

## Tech stack

| Area | Technology |
|---|---|
| Backend | Java 17, Spring Boot 3.3, Spring Security, Spring Data JPA, WebFlux client |
| Auth | JWT, BCrypt, passkeys (Yubico `webauthn-server-core`) |
| Data | PostgreSQL (H2 for tests) |
| Banking | Plaid (Link, transactions, balances) |
| Notifications | Spring Mail, Web Push with VAPID |
| Frontend | React 19, Vite, React Router, Axios, `react-plaid-link` |
| Design | Hand-written CSS with design tokens, Inter and Archivo fonts, PWA manifest and service worker |
| Deployment | Docker, Render (API and database), Vercel (frontend) |

## Design decisions

**The demo runs in the browser, not on the server.** A recruiter or a friend opening the link should not wait for a free server to wake from sleep, so the demo answers the app's own requests from JavaScript ([`frontend/src/demo`](frontend/src/demo)) and opens in about a sixth of a second. The cost is real and worth naming: the money sums now exist twice, once in Java and once in JavaScript, and the two could drift apart. Tests check the demo's reports against its own transactions, and a CI job boots the Docker image against a database that does not exist to prove the demo still opens when everything behind it is down.

**Accessibility is checked in a real browser, not in jsdom.** The obvious way to automate this is an axe test next to the unit tests. It would have been useless here: axe can only judge colour contrast once something has been laid out and painted, and jsdom paints nothing. The sweep that found the six failing elements on this branch runs Chromium, loads every page in light and dark at two widths, and fails CI on any violation. It catches roughly a third of WCAG — keyboard order and whether the words make sense still need a person.

**Spending comes from one place.** Budgets, insights and the home chart all ask the same [`Spending`](backend/src/main/java/com/expensetracker/expensetracker/service/Spending.java) class what counts as spending, so three screens cannot quietly disagree about a number the user is reading off all three.

**Plaid tokens never reach the browser.** They are encrypted at rest with AES-256-GCM and used only server-side. The browser gets a short-lived link token and nothing else.

**Money is `BigDecimal`, never `double`.** Pennies do not survive floating point, and a finance app that is a penny out is wrong.

## Running it locally

**You'll need:** Java 17+, Node 20+, PostgreSQL (or Docker), and free [Plaid sandbox keys](https://dashboard.plaid.com).

1. **Database.** Create a PostgreSQL database called `expense_tracker`, or start one with Docker:

   ```bash
   docker run -d --name cashmatrix-db -p 5432:5432 \
     -e POSTGRES_DB=expense_tracker -e POSTGRES_USER=cashmatrix -e POSTGRES_PASSWORD=cashmatrix \
     postgres:16-alpine
   ```

2. **Backend.** Copy `backend/src/main/resources/application-example.properties` to `application.properties`, fill in your database and Plaid sandbox keys, then:

   ```bash
   cd backend
   ./mvnw spring-boot:run
   ```

   The API starts on `http://localhost:8080`.

3. **Frontend.**

   ```bash
   cd frontend
   npm install
   npm run dev
   ```

   Open `http://localhost:5173`, sign up, and link a sandbox bank with the username `user_good` and password `pass_good`.

## Tests

```bash
cd backend  && ./mvnw test                  # 188 tests in 30 classes, in-memory database
cd frontend && npm run lint && npm test     # ESLint and 56 Vitest tests
cd frontend && npm run a11y                 # 32 WCAG 2.1 AA audits in a real browser
```

GitHub Actions runs all of these on every push and pull request, plus a job that builds the Docker image and opens the demo against a database that does not exist.

## Deploying

The API and database go on Render (`render.yaml`) and the frontend on Vercel (`frontend/vercel.json`). See [DEPLOYING.md](DEPLOYING.md) for the steps and every setting.

## Security notes

- Passwords are hashed with BCrypt; sessions use JWTs that expire after a day, and a stale token can never block logging in.
- Ten password tries per email address in 15 minutes, counted before the password is checked so parallel guesses can't slip through. The answer is the same whether or not the account exists. A stranger could use up someone's tries; a passkey still signs them in.
- Plaid access tokens are encrypted in the database (AES-256-GCM) and stay on the server. The API only accepts browser requests from the app's own address.
- Push notifications are only sent to real browser push services, and passkey challenges expire after five minutes.
- Secrets come from environment variables; none are stored in the repository.


## Limitations

Worth knowing before reading too much into this:

- **It is a sandbox, not a bank.** Plaid runs in sandbox mode, so the "linked" banks are Plaid's test institutions. It reads data and never moves money.
- **The demo's figures are invented.** Every screenshot and every number in the demo comes from generated data, not a real account.
- **One currency.** Amounts are treated as pounds throughout; there is no FX handling.
- **Payday is inferred, not told.** It is guessed from repeating incoming payments, so irregular or cash-in-hand income will not be found reliably.
- **The accessibility sweep is a floor, not a certificate.** Automated checks cover roughly a third of WCAG. A clean run means no machine-detectable failure, not that the app is pleasant with a screen reader.
- **Subscription detection matches on amount and interval**, so it can miss a subscription whose price changes often, and can pair two unrelated charges that happen to look regular.

## What's next

- Multi-currency accounts, which the UK/EU split makes worth having.
- A shared view for people who split bills in a household.
- Replacing the inferred payday with one you can confirm or correct.

---

<sub>CashMatrix is a personal finance tracker, not a bank. It reads account data through Plaid and never moves money.</sub>
