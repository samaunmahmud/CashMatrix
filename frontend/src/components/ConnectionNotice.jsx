import { useCallback, useEffect, useState } from "react";
import { usePlaidLink } from "react-plaid-link";
import { connectionApi } from "../api";
import { errorMessage } from "../errors";
import { AlertIcon } from "./Icons";

/**
 * Opens the bank's sign-in once a token exists.
 *
 * <p>A separate component because the hook needs its token at render time, and mounting it only
 * when there is one keeps the hook out of the branch where there is not.
 */
function Reconnect({ token, onDone, onFailed }) {
  const { open, ready } = usePlaidLink({
    token,
    onSuccess: onDone,
    // Closing without finishing is not an error: the connection is simply still broken, which the
    // notice already says. Nothing to report, nothing to retry.
    onExit: (error) => (error ? onFailed(error) : onDone(null)),
  });

  useEffect(() => {
    if (ready) open();
  }, [ready, open]);

  return null;
}

/**
 * Says when a bank has stopped talking to us, and offers the one-minute fix.
 *
 * <p>The failure this exists for is a quiet one: the connection drops, nothing new arrives, and
 * every screen carries on showing the last figures it had as though they were today's. The
 * numbers are not wrong, they are old, and without this nothing on the page says which.
 *
 * <p>A connection that still works but is about to expire reads differently from one that has
 * already broken. Renewing a working connection is a chore; fixing a broken one is the app having
 * failed you, and the seven days of warning are the only chance to stay on the first side of that
 * line.
 */
export default function ConnectionNotice({ connections, onFixed }) {
  const [token, setToken] = useState(null);
  const [fixing, setFixing] = useState(null);
  const [error, setError] = useState("");

  const start = async (connection) => {
    setError("");
    setFixing(connection.id);
    try {
      const { data } = await connectionApi.reconnectToken(connection.id);
      setToken(data.link_token);
    } catch (err) {
      setError(errorMessage(err));
      setFixing(null);
    }
  };

  const finish = useCallback(
    async (publicToken) => {
      setToken(null);
      const id = fixing;
      setFixing(null);
      // Only tell the server when the user actually finished. Nothing else will tell it: the
      // provider sends no webhook when a reconnection succeeds, so an error recorded earlier
      // would otherwise sit there for ever asking them to fix what they just fixed.
      if (!publicToken || id == null) return;
      try {
        await connectionApi.reconnected(id);
        onFixed?.();
      } catch (err) {
        setError(errorMessage(err));
      }
    },
    [fixing, onFixed]
  );

  const failed = useCallback((err) => {
    setToken(null);
    setFixing(null);
    setError(err?.display_message || "The bank sign-in could not be completed. Please try again.");
  }, []);

  const needsSomething = (connections ?? []).filter((c) => c.action !== "NOTHING");
  if (needsSomething.length === 0) return null;

  return (
    <>
      {token && <Reconnect token={token} onDone={finish} onFailed={failed} />}
      {needsSomething.map((connection) => (
        <section
          key={connection.id}
          className={`connection-notice${connection.urgent ? " connection-notice-urgent" : ""}`}
          role={connection.urgent ? "alert" : "status"}
        >
          <span className="connection-notice-icon">
            <AlertIcon size={18} />
          </span>
          <div>
            <h3>{connection.title}</h3>
            <p>{connection.detail}</p>
            {error && fixing === connection.id && <p className="error-text">{error}</p>}
          </div>
          {connection.action === "RECONNECT" && (
            <button
              type="button"
              className="btn btn-sm"
              onClick={() => start(connection)}
              disabled={fixing === connection.id}
            >
              {fixing === connection.id ? "Opening…" : "Sign in again"}
            </button>
          )}
        </section>
      ))}
    </>
  );
}
