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
  <img src="docs/screenshots/desktop-home.png" alt="CashMatrix home screen with balances, accounts, monthly spending and upcoming payments" width="900">
</p>

---

## What it does

- **Links your bank** through Plaid (UK by default): two years of history on the first import, then a sync every four hours. The demo needs no bank at all.
- **Shows where the money goes**: balance after card debt, spending by category or retailer, month-by-month trends, and a monthly summary that links back to the transactions behind every figure.
- **Says what's safe to spend.** It finds your payday from past wages, subtracts the bills due before it, and draws the next five weeks as one stripe a day. Type a price into *Can I afford it?* and every stripe after it drops — so the answer is yes, or the day to wait for, or the most that would fit.
- **Finds your subscriptions** in your own transactions, puts them on the calendar in one tap, and tells you when one is charged at a new price.
- **Budgets and savings goals**: limits per category that warn at 80%, and goals with a monthly plan, a progress ring and a date you'll reach them.
- **Remembers the dates**: a calendar of bills, subscriptions and tasks with repeats, and reminders in the app, by email and by push.
- **Files things your way**: search and filter every account, re-file a transaction, write a rule ("always file Tesco under Groceries") that also fixes the past, export to CSV.
- **Built for a phone**: responsive with a bottom bar, installable to the Home Screen, passkey sign-in, and dark mode that follows your device.

## Screenshots

### Can I afford it?

£800 today would leave too little for the train tickets and everyday spending, so the answer is to wait for payday. The faded stripes are the balance without it.

<img src="docs/screenshots/can-i-afford-it.png" alt="Typing £800 lowers every stripe after payday, with the answer: wait until Monday 28 December" width="900">

<details>
<summary><strong>The rest of the app</strong> — home, statements, calendar, budgets, goals, summary, alerts, phone</summary>

<br>

| | |
|---|---|
| **Accounts** — a searchable statement grouped by day, with money in / out filters and pending labels<br><img src="docs/screenshots/desktop-account.png" alt="Account statement grouped by day with search and filters" width="440"> | **Sign in** — password, passkey, or straight into the demo<br><img src="docs/screenshots/desktop-login.png" alt="Login screen with password, passkey and demo options" width="440"> |
| **Calendar** — payments, subscriptions and tasks, with the next 30 days alongside<br><img src="docs/screenshots/desktop-calendar.png" alt="Month calendar with subscriptions, payments and tasks" width="440"> | **Budgets** — amber near the limit, red over it, plus a daily allowance for the rest of the month<br><img src="docs/screenshots/desktop-budgets.png" alt="Budgets with progress bars showing on track, nearly used and over budget" width="440"> |
| **Goals** — a progress ring, a "save this much a month" plan, and when you'll get there<br><img src="docs/screenshots/desktop-goals.png" alt="Savings goals with progress rings and a standing order" width="440"> | **Monthly summary** — the month against the one before, with links into the transactions<br><img src="docs/screenshots/desktop-summary.png" alt="Monthly summary showing spending, change from the month before, categories, biggest purchases and budgets" width="440"> |
| **Alerts** — budget warnings, reminders, price changes, money in and out<br><img src="docs/screenshots/desktop-alerts.png" alt="Alerts list with budget warnings, payment reminders and a price rise" width="440"> | |

**On a phone**

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/mobile-home.png" alt="Home on a phone" width="200"><br><sub>Home</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-account.png" alt="Account statement on a phone" width="200"><br><sub>Statement</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-calendar.png" alt="Calendar on a phone" width="200"><br><sub>Calendar</sub></td>
    <td align="center"><img src="docs/screenshots/mobile-budgets.png" alt="Budgets on a phone" width="200"><br><sub>Budgets</sub></td>
  </tr>
</table>

</details>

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

2. **Backend.** Copy `backend/src/main/resources/application-example.properties` to `application.properties` and fill in the marked values. `jwt.secret` has to be a real one — generate it with `openssl rand -base64 48`. The application refuses to start while it is still the placeholder, rather than starting and then failing on your first sign-up. Then:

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
cd backend && ./mvnw test                  # ~190 tests, in-memory database
cd frontend && npm run lint && npm test    # ESLint and Vitest unit tests
```

GitHub Actions runs both on every push and pull request.

## Deploying

The API and database go on Render (`render.yaml`) and the frontend on Vercel (`frontend/vercel.json`). See [DEPLOYING.md](DEPLOYING.md) for the steps and every setting.

## Security notes

- Passwords are hashed with BCrypt; sessions use JWTs that expire after a day, and a stale token can never block logging in.
- Ten password tries per email address in 15 minutes, counted before the password is checked so parallel guesses can't slip through. The answer is the same whether or not the account exists. A stranger could use up someone's tries; a passkey still signs them in.
- Plaid access tokens are encrypted in the database (AES-256-GCM) and stay on the server. The API only accepts browser requests from the app's own address.
- Push notifications are only sent to real browser push services, and passkey challenges expire after five minutes.
- Secrets come from environment variables; none are stored in the repository.

---

<sub>CashMatrix is a personal finance tracker, not a bank. It reads account data through Plaid and never moves money.</sub>
