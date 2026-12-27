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
  <img alt="Spring Boot 4.1" src="https://img.shields.io/badge/Spring_Boot-4.1-6DB33F?logo=springboot&logoColor=white">
  <img alt="React 19" src="https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black">
  <img alt="Vite" src="https://img.shields.io/badge/Vite-8-646CFF?logo=vite&logoColor=white">
  <img alt="PostgreSQL" src="https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white">
  <img alt="Plaid" src="https://img.shields.io/badge/Open_banking-Plaid-111111">
  <img alt="PWA" src="https://img.shields.io/badge/PWA-installable-5A0FC8?logo=pwa&logoColor=white">
</p>

<p align="center">
  <img src="docs/screenshots/desktop-home.png" alt="CashMatrix home screen with balances, accounts, monthly spending and upcoming payments" width="900">
</p>

---

## Highlights

- **Bank connections** through Plaid (UK banks by default), with up to two years of history on the first import and a background sync every four hours
- **A bank Plaid doesn't cover**: import a camt.053 statement (the ISO 20022 file every bank can export) into an account of its own. Importing the same file twice adds nothing, entries the bank hasn't booked are left out, and if the file's own opening and closing balances disagree with the entries between them, it says so
- **A clear picture of your money**: balance after card debt, spending by category or retailer, and month-by-month trends compared with last month
- **Subscriptions found for you**: weekly, monthly and yearly charges are spotted in your transactions and added to your calendar in one tap
- **Try it without signing up**: a "Try the demo" button opens a read-only example account with two years of made-up UK spending, built in the browser
- **Where the month is heading**: a forecast of this month's spending from what's gone out, the bills still to come and your usual everyday pace
- **Safe to spend until payday**: spots your payday from past wages, takes off the bills due before it, and draws the next five weeks as tiger stripes, one a day, as tall as your balance
- **Can I afford it?**: type a price and every stripe after it drops. It says yes, tells you the day to wait for, or gives the most that would fit
- **The gap before payday**: the stripes draw one line through your average day's spending, and a line built from an average is beaten about half the time — so being shown a comfortable low point says nothing about how often it goes wrong. This runs the same forecast 4,000 times on spending drawn from your own record and gives the chance of going under, with a middle case and a one-in-twenty case either side. Then the part worth acting on: which bill is tipping it over, and what moving it to just after payday would do. Rent, loans and council tax are shown but never suggested, because nobody will move those for you. The run is seeded, so the answer is the same all day. [docs/the-gap-before-payday.md](docs/the-gap-before-payday.md)
- **Money you're owed**: mark a purchase as "expecting a refund" and it tells you when the money arrives, if less came back than it should, or if two weeks go by without it. It also asks about charges that look like the same purchase taken twice
- **Still time to cancel**: say a subscription began with a free trial, or that you've just signed up, and it tells you before the first payment, and again two days before a payment can no longer be undone. It counts the 14 days the UK gives on contracts made from [1 January 2027](https://www.gov.uk/government/publications/subscription-contracts)
- **Did the money stop?**: cancelling is the easy half. Record that you cancelled — the date, and what you were told, in your words — and CashMatrix checks the bank feed against it. The distinction it is built on is that a charge after a cancellation is **not** automatically wrong: whether it buys time nobody will use or pays for time you did use turns on whether the service bills for the month ahead or the month just gone, so that is asked for rather than guessed. What is plainly wrong and what is worth asking about are counted separately, because merging them turns a firm claim into a vague one. Every charge shows the period it pays for and the reasoning, so you can check it rather than take our word for it. [docs/did-the-money-actually-stop.md](docs/did-the-money-actually-stop.md)
- **Is the card going down?**: a credit card paid every month can still go nowhere. This splits eighteen months of payments into what came off the debt and what went on interest and fees, and runs the [FCA's own test for persistent debt](https://handbook.fca.org.uk/handbook/conc6/conc6s7) on them. Then it says what would clear it: on the demo's card, paying today's minimum *every* month instead of letting it shrink takes about nine years off. Your bank feed never carries the card's rate, so it is worked out from the interest charged and every answer is a range. Where the record supports either answer, such as a credit that could be a payment or a refund, it says so instead of choosing. [docs/card-cost.md](docs/card-cost.md)
- **Price change alerts** when a bill or subscription on your calendar is charged at a new price, which then goes on the calendar
- **Moving your own money isn't spending**: a £500 sweep into savings or a credit card bill paid from your current account is matched to the other half of the move and left out of spending, income, budgets and the charts. Where two transactions are equally good matches, it asks instead of guessing
- **Budgets** per category, with warnings at 80% and when you go over
- **Savings goals** with a progress ring, a "save this much a month" plan when you set a date, and a message when you get there
- **Regular saving**: £50 every week or month on your calendar, with the date you'll reach the goal; recorded for you if you have a standing order, or a nudge on the day if not
- **Monthly summary**: "Your September" with spending against the month before, where it went, biggest purchases, budgets kept and money saved, sent early each month
- **When the bank stops talking**: a connection that has broken says so, on the home page, with how old the figures are and a one-minute fix that keeps your history. Open banking consent lapses on a timer, so you are asked to renew a week before it does rather than told after it has. Nothing is hidden while a bank is down — everything already imported still works, it is just dated
- **Split a bill with the people you live with**: a flatshare's groceries go through one person's card, so a transaction can be split evenly or by named amounts and every total counts your own share rather than the whole bill. A running balance says who owes what, and records money that has actually changed hands. The people are names, not accounts: nothing here messages anybody or asks them for money
- **Every transaction in one place**: search and filter across all accounts, re-file a transaction under your own category, add a note, and export to CSV for a spreadsheet
- **Category rules**: "always file Tesco under Groceries" re-files past transactions from that retailer and new ones as they sync
- **Payment calendar** for bills, subscriptions and tasks, with repeats and a reminder before each one
- **Alerts** in the app, by email and as push notifications on your phone, including money in and out
- **Bank sharing that expires**: every connection needs your say-so again every 90 days, as the rules for account information services require. CashMatrix warns you before, stops reading if you don't, and deleting a connection deletes its data ([how and why](docs/open-banking-consent.md))
- **Passkey login** with fingerprint or face (WebAuthn)
- **Works on phones**: responsive layout with a bottom navigation bar, installable to the Home Screen
- **Dark mode** that follows your device, or pick light or dark in Settings

## Screenshots

### Can I afford it?
£800 today would leave too little for the train tickets and everyday spending, so the answer is to wait for payday. The faded stripes are the balance without it.

<img src="docs/screenshots/can-i-afford-it.png" alt="Typing £800 lowers every stripe after payday, with the answer: wait until Monday 28 December" width="900">

### Is the card going down?
Eighteen months of payments split into interest and debt, and what each payment would do from here.

<img src="docs/screenshots/card-cost.png" alt="A card where £878 of £1,350 paid went on interest and fees, a column for each month, and a table of payments that would clear it" width="700">

### Money you're owed
A charge that looks like a double, and a refund that's still to come. Small amounts and things you often buy twice, like a train there and back, aren't asked about.

<img src="docs/screenshots/money-back.png" alt="A question about Trainline charging twice, and a refund from Amazon after 8 days" width="900">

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
    U -- camt.053 statement file --> API
    API -- email --> SMTP[SMTP server]
    API -- Web Push --> WP[Browser push services]
    S[Scheduled jobs:<br>bank sync, reminders, budget and price alerts] --> API
```

- The **React** frontend talks to a stateless **Spring Boot** REST API using JWTs (or passkeys to sign in).
- The API links banks through **Plaid**, stores accounts and transactions in **PostgreSQL**, and never sends the Plaid access token to the browser.
- A bank Plaid does not cover comes in as a **camt.053 statement file** ([`Camt053Parser`](backend/src/main/java/com/expensetracker/expensetracker/service/Camt053Parser.java)), which makes an account of its own that the bank sync leaves alone. The parser reads elements by local name, so every version of the message from camt.053.001.02 to .13 works, and it refuses DTDs outright: a statement is a file from outside, and the oldest XML trick there is points an entity at a file on the server.
- **The demo** answers the same requests in the browser ([`frontend/src/demo`](frontend/src/demo)), so it needs no server. The trade-off is that its sums are written twice, once in Java and once in JavaScript; tests check the demo's reports against its own transactions.
- **Database changes** are numbered SQL files in [`backend/src/main/resources/db/migration`](backend/src/main/resources/db/migration), run by Flyway when the API starts. Hibernate only checks that the tables match the code, and the API doesn't start if they don't. To change a table, add the next `V<n>__what_changes.sql`; never edit one that has been released.
- **Scheduled jobs** sync banks, create reminders and check budgets, then deliver alerts in the app, by email and through Web Push (VAPID).
- **Transfers between your own accounts** are found by [`TransferMatcher.java`](backend/src/main/java/com/expensetracker/expensetracker/service/transfers/TransferMatcher.java): two legs in different accounts of yours, the same currency, exactly equal and opposite amounts, no more than four days apart, paired one to one. The same rules are written again in JavaScript for the demo ([`frontend/src/transfers.js`](frontend/src/transfers.js)) and a third time in Python as a check ([`tools/transfer_matching_reference.py`](tools/transfer_matching_reference.py), which solves each pairing with scipy's Hungarian solver). All three are held to the same cases in [`docs/transfers/`](docs/transfers), so they cannot drift apart.

- **What a credit card costs** is worked out by [`CardCost.java`](backend/src/main/java/com/expensetracker/expensetracker/service/cards/CardCost.java), again in JavaScript for the demo ([`frontend/src/cardCost.js`](frontend/src/cardCost.js)), and a third time in Python from the definitions ([`tools/card_cost_reference.py`](tools/card_cost_reference.py)), which writes the answers in [`docs/card-cost/`](docs/card-cost) the other two are held to.

## Tech stack

| Area | Technology |
|---|---|
| Backend | Java 17, Spring Boot 4.1, Spring Security, Spring Data JPA, WebFlux client |
| Auth | JWT, BCrypt, passkeys (Yubico `webauthn-server-core`) |
| Data | PostgreSQL, Flyway migrations (tests run on H2 and on PostgreSQL) |
| Banking | Plaid (Link, transactions, balances) |
| Notifications | Spring Mail, Web Push with VAPID |
| Frontend | React 19, Vite, React Router, Axios, `react-plaid-link` |
| Design | Hand-written CSS with design tokens, Inter and Archivo fonts, PWA manifest and service worker |
| Deployment | Docker, Render (API and database), Vercel (frontend) |

## Project structure

| Folder | What it is |
|---|---|
| [`backend/`](backend) | Spring Boot API: auth, Plaid, calendar, reminders, budgets, savings goals, category rules, insights, subscription detection ([README](backend/README.md)) |
| [`frontend/`](frontend) | React app ([README](frontend/README.md)) |
| [`design/`](design) | Vector screens (SVG) and design tokens that open in Figma, Penpot or Sketch ([README](design/README.md)) |
| [`docs/screenshots/`](docs/screenshots) | The screenshots above |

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
cd backend && ./mvnw test                  # 530+ tests, in-memory database
cd frontend && npm run lint && npm test    # ESLint and Vitest unit tests
python3 tools/transfer_matching_reference.py docs/transfers/worked-example.json   # needs numpy and scipy
python3 tools/card_cost_reference.py       # standard library only
```

GitHub Actions runs both on every push and pull request, and runs the backend tests a second time on a real PostgreSQL built by the migrations. There it also starts the app on a database made by an early version and checks that it ends up the same as a new one, with its data kept.

## Deploying

The API and database go on Render (`render.yaml`) and the frontend on Vercel (`frontend/vercel.json`). See [DEPLOYING.md](DEPLOYING.md) for the steps and every setting.

## Security notes

- Passwords are hashed with BCrypt; sessions use JWTs that expire after a day, and a stale token can never block logging in.
- Ten password tries per email address in 15 minutes, counted before the password is checked so parallel guesses can't slip through. The answer is the same whether or not the account exists. A stranger could use up someone's tries; a passkey still signs them in.
- Plaid access tokens are encrypted in the database (AES-256-GCM) and stay on the server. The API only accepts browser requests from the app's own address.
- Reading a bank needs a live consent, not just a token: connections lapse after 90 days unless you confirm them, and a lapsed or withdrawn connection is never asked about. Disconnecting one deletes the accounts and transactions it covered, keeping only the record that permission was given and withdrawn. See [docs/open-banking-consent.md](docs/open-banking-consent.md).
- Push notifications are only sent to real browser push services, and passkey challenges expire after five minutes.
- Secrets come from environment variables; none are stored in the repository.

---

<sub>CashMatrix is a personal finance tracker, not a bank. It reads account data through Plaid and never moves money.</sub>
