type AuthCookieTask<T> = () => Promise<T>;

let fallbackAuthCookieQueue: Promise<void> = Promise.resolve();

/** Serializes requests that can read or replace the authentication cookies. */
export function withAuthCookieLock<T>(task: AuthCookieTask<T>): Promise<T> {
  if (typeof navigator !== "undefined" && navigator.locks?.request) {
    return navigator.locks.request("se214-auth-cookie", task);
  }

  const result = fallbackAuthCookieQueue.then(task, task);
  fallbackAuthCookieQueue = result.then(() => undefined, () => undefined);
  return result;
}
