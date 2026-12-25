export interface Session {
  username: string;
  roles: string[];
  token: string;
  expiresAt: number;
}

const key = "aquasmart.session";

export function session(): Session | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(key) ?? "null") as Session | null;
    if (value?.token && value.expiresAt > Date.now()) return value;
  } catch { /* Discard invalid session data. */ }
  sessionStorage.removeItem(key);
  return null;
}

export function saveSession(value: Session | null) {
  if (value) sessionStorage.setItem(key, JSON.stringify(value));
  else sessionStorage.removeItem(key);
}

export function signOut() {
  saveSession(null);
  window.location.replace("/");
}
