import { useState } from "react";
import { Navigate, useNavigate, useSearchParams } from "react-router-dom";
import { authApi } from "./api";
import { useAuth } from "./AuthContext";
import { CheckIcon, FingerprintIcon } from "./components/Icons";
import TigerCrest from "./components/TigerCrest";
import TigerLogo from "./components/TigerLogo";
import { passkeysSupported, signInWithPasskey, wasCancelled } from "./passkeys";
import { stripeShape } from "./balanceAhead";
import "./styles/auth.css";

// A month of a balance running down to payday, twice: the picture the app draws of your own money.
const STRIPE_HEIGHTS = [96, 90, 86, 71, 66, 60, 57, 44, 39, 35, 28, 24, 100, 95, 88, 70, 64];

export default function LoginPage() {
  const [searchParams] = useSearchParams();
  // The demo's "Create your account" link lands here with the sign-up form already showing.
  const [isSignup, setIsSignup] = useState(searchParams.has("signup"));
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [fullName, setFullName] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  const { user, login, sessionExpired } = useAuth();
  const [showPassword, setShowPassword] = useState(false);
  const navigate = useNavigate();

  if (user) return <Navigate to="/dashboard" replace />;

  const loginWithPasskey = async () => {
    setError("");
    setLoading(true);
    try {
      const { data } = await authApi.passkeyStart();
      const credential = await signInWithPasskey(data.options);
      const response = await authApi.passkeyFinish(data.requestId, credential);
      login(response.data);
      navigate("/dashboard");
    } catch (err) {
      if (!wasCancelled(err)) {
        setError(err.response?.data?.error || "Couldn't log in with a passkey. Please use your password.");
      }
    } finally {
      setLoading(false);
    }
  };

  const openDemo = () => {
    login(authApi.demo());
    navigate("/dashboard");
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError("");
    setLoading(true);

    try {
      const response = isSignup
        ? await authApi.signup({ email, password, fullName })
        : await authApi.login({ email, password });

      login(response.data);
      navigate("/dashboard");
    } catch (err) {
      const data = err.response?.data;
      // Validation failures come back as { field: message }, other failures as { error: message }.
      const message =
        data?.error ||
        (data && typeof data === "object" ? Object.values(data).join(" ") : "") ||
        "Something went wrong. Please try again.";
      setError(message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="auth">
      <aside className="auth-aside">
        <div className="auth-stripes" aria-hidden="true">
          {STRIPE_HEIGHTS.map((height, i) => (
            <svg key={i} viewBox="0 0 100 100" preserveAspectRatio="none" style={{ height: `${height}%` }}><path d={stripeShape(i)} /></svg>
          ))}
        </div>
        <div className="auth-brand">
          <TigerLogo size={32} />
          <span>CashMatrix</span>
        </div>
        <div className="auth-pitch">
          <div className="auth-crest">
            <TigerCrest size={200} title="CashMatrix tiger logo" />
          </div>
          <h1>Know what you can spend before payday.</h1>
          <ul className="auth-points">
            <li><CheckIcon size={18} /> Type a price and see if you can afford it</li>
            <li><CheckIcon size={18} /> Every account, budget and goal together</li>
            <li><CheckIcon size={18} /> Reminders before bills and subscriptions are due</li>
          </ul>
        </div>
        <p className="auth-foot">Read-only access through Plaid. CashMatrix never moves your money.</p>
      </aside>

      <main className="auth-main">
        <div className="auth-card">
          <h2>{isSignup ? "Create your account" : "Welcome back"}</h2>
          <p className="auth-sub muted">
            {isSignup ? "It takes less than a minute." : "Log in to see your balances and what's coming up."}
          </p>

          {sessionExpired && (
            <p className="auth-notice" role="status">Your session has ended. Please log in again.</p>
          )}

          <form onSubmit={handleSubmit} className="auth-form">
            {isSignup && (
              <label className="field">
                <span>Full name</span>
                <input
                  className="input"
                  type="text"
                  autoComplete="name"
                  value={fullName}
                  onChange={(e) => setFullName(e.target.value)}
                  required
                />
              </label>
            )}
            <label className="field">
              <span>Email</span>
              <input
                className="input"
                type="email"
                autoComplete="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
              />
            </label>
            <label className="field">
              <span>Password</span>
              <div className="password-field">
                <input
                  className="input"
                  type={showPassword ? "text" : "password"}
                  autoComplete={isSignup ? "new-password" : "current-password"}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  required
                />
                <button
                  type="button"
                  className="password-toggle"
                  onClick={() => setShowPassword(!showPassword)}
                  aria-pressed={showPassword}
                >
                  {showPassword ? "Hide" : "Show"}
                </button>
              </div>
              {isSignup && <span className="field-hint">At least 8 characters.</span>}
            </label>

            {error && <p className="error-text" role="alert">{error}</p>}

            <button type="submit" disabled={loading} className="btn">
              {loading ? "Please wait…" : isSignup ? "Sign up" : "Log in"}
            </button>
          </form>

          {!isSignup && passkeysSupported() && (
            <>
              <p className="auth-or"><span>or</span></p>
              <button type="button" className="btn btn-outline auth-passkey" onClick={loginWithPasskey} disabled={loading}>
                <FingerprintIcon size={20} /> Log in with fingerprint or face
              </button>
            </>
          )}

          <div className="auth-demo">
            <button type="button" className="btn auth-demo-button" onClick={openDemo}>
              Try the demo
            </button>
            <p className="auth-demo-hint muted">
              No sign-up needed. Look around an example account with made-up data.
            </p>
          </div>

          <p className="auth-toggle">
            {isSignup ? "Already have an account?" : "New to CashMatrix?"}{" "}
            <button
              type="button"
              className="link-button"
              onClick={() => {
                setIsSignup(!isSignup);
                setError("");
              }}
            >
              {isSignup ? "Log in" : "Sign up"}
            </button>
          </p>
        </div>
      </main>
    </div>
  );
}
