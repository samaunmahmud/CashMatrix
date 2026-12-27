import axios, { AxiosError } from "axios";

const API_BASE_URL = import.meta.env.VITE_API_URL || "http://localhost:8080/api";

// Fired when the server says the login is no longer valid, so the app can send the user back to log in.
export const SESSION_EXPIRED_EVENT = "cashmatrix:session-expired";

// Fired when the demo account tries to change something, so the app can explain that it is read-only.
export const DEMO_BLOCKED_EVENT = "cashmatrix:demo-blocked";
export const notifyDemoBlocked = () => window.dispatchEvent(new Event(DEMO_BLOCKED_EVENT));

// The demo runs in the browser, so it opens at once and works when the server is asleep or down.
const DEMO_TOKEN = "demo";

async function demoAdapter(config) {
  const { answer } = await import("./demo/server");
  const response = { ...answer(config), headers: {}, config };
  if (response.status < 400) return response;
  throw new AxiosError(response.data.error, AxiosError.ERR_BAD_REQUEST, config, null, response);
}

const api = axios.create({
  baseURL: API_BASE_URL,
});

// Login and signup are how you get a token, so a leftover one must never ride along with them.
const isAuthCall = (config) => (config?.url ?? "").startsWith("/auth/");

// Attach the JWT to every outgoing request automatically, if we have one
api.interceptors.request.use((config) => {
  const token = localStorage.getItem("token");
  if (token === DEMO_TOKEN && !isAuthCall(config)) {
    config.adapter = demoAdapter;
  } else if (token && !isAuthCall(config)) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401 && !isAuthCall(error.config)) {
      window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
    }
    if (error.response?.status === 403 && error.response.data?.demo) {
      notifyDemoBlocked();
    }
    return Promise.reject(error);
  }
);

export const authApi = {
  signup: (data) => api.post("/auth/signup", data),
  login: (data) => api.post("/auth/login", data),
  demo: () => ({ token: DEMO_TOKEN, email: "demo@cashmatrix.example", fullName: "Sam Carter", demo: true }),
  passkeyStart: () => api.post("/auth/passkey/start"),
  passkeyFinish: (requestId, credential) => api.post("/auth/passkey/finish", { requestId, credential }),
};

export const passkeyApi = {
  list: () => api.get("/passkeys"),
  start: () => api.post("/passkeys/register/start"),
  finish: (requestId, credential, name) => api.post("/passkeys/register/finish", { requestId, credential, name }),
  remove: (id) => api.delete(`/passkeys/${id}`),
};

export const plaidApi = {
  createLinkToken: () => api.post("/plaid/link-token"),
  exchangeToken: (publicToken, institutionName) =>
    api.post("/plaid/exchange-token", { public_token: publicToken, institution_name: institutionName }),
};

export const accountApi = {
  list: () => api.get("/accounts"),
  /** Whether each account's balance is explained by the transactions we hold for it. */
  checks: () => api.get("/accounts/checks"),
};

/**
 * Whether each bank connection is still telling the truth.
 *
 * An aggregated account is a copy of somebody else's data, and copies go stale. The point of
 * these calls is that the app can say so rather than showing old numbers as current.
 */
export const connectionApi = {
  list: () => api.get("/plaid/connections"),
  /** A token for signing in again, reusing the existing connection so the history survives. */
  reconnectToken: (id) => api.post(`/plaid/connections/${id}/reconnect-token`),
  /** Told after a successful reconnection: the provider sends no webhook when one works. */
  reconnected: (id) => api.post(`/plaid/connections/${id}/reconnected`),
};

export const statementApi = {
  /** Imports an ISO 20022 camt.053 statement for a bank that isn't connected through Plaid. */
  importCamt053: (file) => {
    const body = new FormData();
    body.append("file", file);
    return api.post("/statements/camt053", body, { headers: { "Content-Type": "multipart/form-data" } });
  },
};

export const consentApi = {
  list: () => api.get("/bank-consents"),
  history: (id) => api.get(`/bank-consents/${id}/history`),
  reconfirm: (id) => api.post(`/bank-consents/${id}/reconfirm`),
  withdraw: (id) => api.delete(`/bank-consents/${id}`),
};

export const transactionApi = {
  list: () => api.get("/transactions"),
  sync: () => api.post("/transactions/sync"),
  update: (id, data) => api.put(`/transactions/${id}`, data),
};

/**
 * Splitting a bill with the people you live with.
 *
 * The people are names, not accounts: nothing here messages anybody or asks them for money. It
 * keeps a record you can read out when you next talk, which is how splitting the shopping works.
 */
export const sharingApi = {
  /** Who owes what, worst first. */
  balances: () => api.get("/sharing/balances"),
  people: () => api.get("/sharing/people"),
  /** Either `{ evenlyWith: ["Priya"] }` or `{ shares: { Priya: 30 } }`. */
  split: (transactionId, body) => api.post(`/sharing/transactions/${transactionId}/split`, body),
  unsplit: (transactionId) => api.delete(`/sharing/transactions/${transactionId}/split`),
  /** Positive when they paid you, negative when you paid them. */
  settle: (housemateId, amount, note = null) =>
    api.post(`/sharing/people/${housemateId}/settle`, { amount, note }),
};

export const moneyBackApi = {
  get: () => api.get("/money-back"),
  expect: (transactionId, amount = null) => api.post("/money-back/refunds", { transactionId, amount }),
  stop: (id) => api.delete(`/money-back/refunds/${id}`),
  clearDouble: (transactionId) => api.post(`/money-back/doubles/${transactionId}/clear`),
};

export const categoryRuleApi = {
  list: () => api.get("/category-rules"),
  remove: (id) => api.delete(`/category-rules/${id}`),
};

export const goalApi = {
  list: () => api.get("/goals"),
  create: (data) => api.post("/goals", data),
  update: (id, data) => api.put(`/goals/${id}`, data),
  remove: (id) => api.delete(`/goals/${id}`),
  contribute: (id, amount) => api.post(`/goals/${id}/contributions`, { amount }),
};

export const calendarApi = {
  entries: (from, to) => api.get("/calendar", { params: { from, to } }),
  events: () => api.get("/calendar/events"),
  cancelInTime: () => api.get("/calendar/cancel-in-time"),
  create: (data) => api.post("/calendar/events", data),
  update: (id, data) => api.put(`/calendar/events/${id}`, data),
  complete: (id) => api.post(`/calendar/events/${id}/complete`),
  remove: (id) => api.delete(`/calendar/events/${id}`),
};

export const notificationApi = {
  list: () => api.get("/notifications"),
  unreadCount: () => api.get("/notifications/unread-count"),
  markRead: (id) => api.post(`/notifications/${id}/read`),
  markAllRead: () => api.post("/notifications/read-all"),
};

export const subscriptionApi = {
  suggestions: () => api.get("/subscriptions/suggestions"),
  accept: (key) => api.post(`/subscriptions/suggestions/${key}/accept`),
  dismiss: (key) => api.post(`/subscriptions/suggestions/${key}/dismiss`),
};

export const transferApi = {
  // Looks for transfers again before answering, so a transaction just added is taken in.
  list: () => api.get("/transfers"),
  confirm: (id) => api.post(`/transfers/${id}/confirm`),
  reject: (id) => api.post(`/transfers/${id}/reject`),
};

export const budgetApi = {
  overview: (month) => api.get("/budgets", { params: month ? { month } : {} }),
  create: (data) => api.post("/budgets", data),
  update: (id, data) => api.put(`/budgets/${id}`, data),
  remove: (id) => api.delete(`/budgets/${id}`),
};

/** Cancellations, and whether the money actually stopped after each one. */
export const cancellationApi = {
  list: () => api.get("/cancellations"),
  one: (id) => api.get(`/cancellations/${id}`),
  record: (body) => api.post("/cancellations", body),
  forget: (id) => api.delete(`/cancellations/${id}`),
};

/** What each credit card costs to have, and where its payments really go. */
export const cardApi = {
  costs: () => api.get("/cards/cost"),
  /** `known` is whatever the user copied off a statement: { rate, percent, minimum, payment }. */
  cost: (accountId, known = {}) => api.get(`/cards/${accountId}/cost`, { params: known }),
};

export const insightsApi = {
  get: (months = 6) => api.get("/insights", { params: { months } }),
  balance: () => api.get("/insights/balance"),
  /** How likely the balance is to go under before payday, and what moving one bill would do. */
  trough: () => api.get("/insights/trough"),
  summary: (month) => api.get("/insights/summary", { params: month ? { month } : {} }),
};

export const settingsApi = {
  get: () => api.get("/settings/notifications"),
  setEmail: (emailEnabled) => api.put("/settings/notifications", { emailEnabled }),
  setTransactionAlerts: (changes) => api.put("/settings/notifications", changes),
  update: (changes) => api.put("/settings/notifications", changes),
  sendTest: () => api.post("/settings/notifications/test"),
  subscribePush: (subscription) => api.post("/push/subscribe", subscription),
  unsubscribePush: (endpoint) => api.post("/push/unsubscribe", { endpoint }),
};

export default api;
