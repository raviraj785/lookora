interface Profile {
  id: string;
  displayName: string;
  email: string;
  role: string;
}

interface Session {
  accessToken: string;
  refreshToken: string;
  profile: Profile;
}

class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

const origin = (() => {
  const configured = import.meta.env.VITE_API_URL || (import.meta.env.DEV ? "http://localhost:8080" : "");
  try {
    const url = new URL(configured);
    const validScheme = url.protocol === "https:" || (import.meta.env.DEV && url.protocol === "http:");
    return validScheme && !url.username && !url.password && !url.search && !url.hash && url.pathname === "/" ? url.origin : "";
  } catch {
    return "";
  }
})();

async function request<T>(path: string, method = "GET", body?: object, access?: string): Promise<T> {
  if (!origin) throw new Error("Set VITE_API_URL to the HTTPS origin of the Lookora API.");
  const headers: Record<string, string> = { Accept: "application/json" };
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (access) headers.Authorization = `Bearer ${access}`;
  const response = await fetch(origin + path, {
    method, headers, body: body === undefined ? undefined : JSON.stringify(body), cache: "no-store", redirect: "error",
  });
  if (!response.ok) {
    const problem: { detail?: string } = await response.json().catch(() => ({}));
    throw new ApiError(response.status, problem.detail || (response.status === 429
      ? "Too many requests. Try again shortly."
      : `The request failed (HTTP ${response.status}).`));
  }
  return response.status === 204 ? undefined as T : response.json() as Promise<T>;
}

export class AdminApi {
  private session?: Session;
  private refreshing?: Promise<Session>;

  constructor(private readonly expired: () => void) {}

  async login(email: string, password: string): Promise<Profile> {
    const session = await request<Session>("/api/auth/login", "POST", { email, password });
    if (session.profile.role !== "ADMIN") {
      await request("/api/auth/logout", "POST", { refreshToken: session.refreshToken }).catch(() => undefined);
      throw new Error("This account does not have administrator access.");
    }
    this.session = session;
    return session.profile;
  }

  async logout() {
    const active = this.session;
    this.session = undefined;
    if (active) await request("/api/auth/logout", "POST", { refreshToken: active.refreshToken });
  }

  async call<T>(path: string, method = "GET", body?: object): Promise<T> {
    const active = this.session;
    if (!active) throw new Error("Sign in to continue.");
    try {
      return await request<T>("/api/admin" + path, method, body, active.accessToken);
    } catch (error) {
      if (!(error instanceof ApiError) || error.status !== 401 || !this.session) throw error;
      if (active !== this.session) {
        return request<T>("/api/admin" + path, method, body, this.session.accessToken);
      }
      this.refreshing ??= request<Session>("/api/auth/refresh", "POST", { refreshToken: active.refreshToken })
        .then((updated) => {
          if (this.session !== active) {
            void request("/api/auth/logout", "POST", { refreshToken: updated.refreshToken }).catch(() => undefined);
            throw new Error("Sign in to continue.");
          }
          this.session = updated;
          return updated;
        })
        .catch((failure: unknown) => {
          if (failure instanceof ApiError && failure.status === 401 && this.session === active) {
            this.session = undefined;
            this.expired();
          }
          throw failure;
        })
        .finally(() => { this.refreshing = undefined; });
      const updated = await this.refreshing;
      return request<T>("/api/admin" + path, method, body, updated.accessToken);
    }
  }
}

export type { Profile };
