import { StrictMode, useEffect, useState } from "react";
import type { FormEvent, ReactNode } from "react";
import { createRoot } from "react-dom/client";
import { AdminApi, type Profile } from "./api";
import "./style.css";

const sections = ["Overview", "Users", "Salons", "Bookings", "Reviews", "Complaints"] as const;
type Section = typeof sections[number];
type Confirmation = { path: string; body: object; message: string };
type Overview = { users: number; verifiedSalons: number; pendingSalons: number; bookings: number;
  openComplaints: number; daily: { date: string; bookings: number }[] };
type User = { id: string; displayName: string; email: string; role: string; enabled: boolean; createdAt: string };
type Salon = { id: string; name: string; ownerName: string; city: string; status: string };
type Booking = { id: string; salonName: string; serviceName: string; staffName: string;
  startsAt: string; endsAt: string; status: string; priceMinor: number; currency: string };
type Review = { id: string; salonName: string; rating: number; body: string; hidden: boolean; createdAt: string };
type Complaint = { id: string; bookingId: string; salonName: string; body: string; status: string; createdAt: string };

function label(value: string) {
  return value.toLowerCase().replaceAll("_", " ").replace(/^./, (first) => first.toUpperCase());
}

function date(value: string) {
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(new Date(value));
}

function price(value: number, currency: string) {
  const formatter = new Intl.NumberFormat(undefined, { style: "currency", currency });
  return formatter.format(value / 10 ** (formatter.resolvedOptions().maximumFractionDigits ?? 2));
}

function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : "The request could not be completed.";
}

function Brand() {
  return <div className="brand"><span aria-hidden="true" className="brand-mark">L</span><div>Lookora<small>Administration</small></div></div>;
}

function App() {
  const [profile, setProfile] = useState<Profile>();
  const [notice, setNotice] = useState("");
  const [api] = useState(() => new AdminApi(() => { setProfile(undefined); setNotice("Your session expired. Sign in again."); }));

  if (!profile) return <Login api={api} notice={notice} enter={(next) => { setProfile(next); setNotice(""); }} />;
  return <Dashboard api={api} profile={profile} signOut={() => {
    setProfile(undefined);
    void api.logout().catch(() => setNotice("Signed out of this page. The server could not revoke the session."));
  }} />;
}

function Login({ api, enter, notice }: { api: AdminApi; enter: (profile: Profile) => void; notice: string }) {
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError("");
    void api.login(String(form.get("email")).trim(), String(form.get("password")))
      .then(enter).catch((failure: unknown) => setError(errorMessage(failure))).finally(() => setBusy(false));
  }
  return <main className="login">
    <section className="login-brand"><Brand /><h1>Manage the Lookora marketplace.</h1>
      <p>Review salons, support customers, and monitor appointments.</p></section>
    <form onSubmit={submit} className="login-form">
      <h2>Admin sign-in</h2>
      {(error || notice) && <p className="error" role="alert">{error || notice}</p>}
      <label>Work email<input name="email" required type="email" autoComplete="username" /></label>
      <label>Password<input name="password" required type="password" autoComplete="current-password" /></label>
      <button className="primary" disabled={busy}>{busy ? "Signing in…" : "Sign in"}</button>
    </form>
  </main>;
}

function Dashboard({ api, profile, signOut }: { api: AdminApi; profile: Profile; signOut: () => void }) {
  const [section, setSection] = useState<Section>("Overview");
  const [version, setVersion] = useState(0);
  const [confirm, setConfirm] = useState<Confirmation>();
  const [busy, setBusy] = useState(false);
  const [notification, setNotification] = useState("");
  function change(path: string, body: object, message: string) { setConfirm({ path, body, message }); }
  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || !confirm) return;
    setBusy(true);
    setNotification("");
    void api.call(confirm.path, "PATCH", confirm.body).then(() => {
      setVersion((old) => old + 1); setNotification("Change saved"); setConfirm(undefined);
    }).catch((failure: unknown) => { setNotification(errorMessage(failure)); setConfirm(undefined); })
      .finally(() => setBusy(false));
  }
  return <div className="shell">
    <aside className="sidebar">
      <Brand />
      <nav aria-label="Administration">
        {sections.map((item) => <button key={item} aria-current={item === section ? "page" : undefined}
          onClick={() => { setSection(item); setNotification(""); }}>{item}</button>)}
      </nav>
      <div className="sidebar-account">
        <strong>{profile.displayName}</strong>
        <button onClick={signOut}>Sign out</button>
      </div>
    </aside>
    <main className="main">
      <header className="main-title"><h1>{section}</h1><button onClick={() => setVersion((old) => old + 1)}>Refresh</button></header>
      {notification && <p className="notice" role="status">{notification}</p>}
      {section === "Overview" ? <Metrics api={api} version={version} open={setSection} />
        : <Records key={section} section={section} api={api} version={version} change={change} />}
    </main>
    {confirm && <dialog ref={(node) => { if (node && !node.open) node.showModal(); }}
      aria-labelledby="confirm-title" className="confirm" onCancel={(event) => {
        event.preventDefault();
        if (!busy) setConfirm(undefined);
      }}>
      <form onSubmit={apply}>
        <h2 id="confirm-title">Confirm change</h2><p>{confirm.message}</p>
        <div className="actions">
          <button autoFocus type="button" onClick={() => setConfirm(undefined)} disabled={busy}>Go back</button>
          <button className="primary" disabled={busy}>{busy ? "Saving…" : "Confirm"}</button>
        </div>
      </form>
    </dialog>}
  </div>;
}

function Data<T>({ api, path, version, content }: { api: AdminApi; path: string; version: number; content: (data: T) => ReactNode }) {
  const [value, setValue] = useState<T>();
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    let active = true;
    setValue(undefined);
    setError("");
    void api.call<T>(path).then((data) => { if (active) setValue(data); })
      .catch((failure: unknown) => { if (active) setError(errorMessage(failure)); });
    return () => { active = false; };
  }, [api, path, version, retry]);
  if (error) return <div className="panel error" role="alert">{error} <button onClick={() => setRetry((old) => old + 1)}>Retry</button></div>;
  if (value === undefined) return <p className="panel" role="status">Loading…</p>;
  return content(value);
}

function Metrics({ api, version, open }: { api: AdminApi; version: number; open: (section: Section) => void }) {
  return <Data<Overview> api={api} path="/overview" version={version} content={(stats) => {
    const max = Math.max(1, ...stats.daily.map((item) => item.bookings));
    return <>
      <div className="metrics">
        {([
          ["Users", stats.users, "Users"], ["Verified salons", stats.verifiedSalons, "Salons"],
          ["Pending salons", stats.pendingSalons, "Salons"], ["Bookings", stats.bookings, "Bookings"],
          ["Open complaints", stats.openComplaints, "Complaints"],
        ] as [string, number, Section][]).map(([title, count, target]) =>
          <button key={title} className="metric" onClick={() => open(target)}>
            <span>{title}</span><strong>{count.toLocaleString()}</strong>
          </button>)}
      </div>
      <section className="panel">
        <h2>Bookings created</h2><p className="muted">Last 14 days, by UTC date</p>
        <ol aria-label="Daily booking counts" className="chart">
          {stats.daily.map((item) => <li key={item.date}>
            <span className="chart-bar" style={{ height: `${Math.max(3, item.bookings / max * 100)}%` }}
              aria-label={`${item.date}, ${item.bookings} bookings`} title={`${item.date}: ${item.bookings}`} />
            <span>{item.date.slice(8)}</span>
          </li>)}
        </ol>
      </section>
    </>;
  }} />;
}

type Change = (path: string, body: object, message: string) => void;
function Records({ section, api, version, change }: { section: Exclude<Section, "Overview">; api: AdminApi; version: number; change: Change }) {
  const [offset, setOffset] = useState(0);
  const [filter, setFilter] = useState("");
  const [draft, setDraft] = useState("");
  const query = new URLSearchParams({ offset: String(offset) });
  if (filter) query.set(section === "Users" ? "q" : "status", filter);
  const path = "/" + section.toLowerCase() + "?" + query.toString();
  const common = { api, path, version };
  function table(columns: string[], rows: { id: string; cells: ReactNode[] }[]) {
    return <Table columns={columns} rows={rows} offset={offset} next={rows.length === 50} select={setOffset} />;
  }
  return <>
    {section === "Users" && <form className="filters" onSubmit={(event) => { event.preventDefault(); setFilter(draft.trim()); setOffset(0); }}>
      <input value={draft} onChange={(event) => setDraft(event.target.value)} aria-label="Name or email" placeholder="Name or email" />
      <button type="submit">Search</button>
    </form>}
    {section === "Salons" && <label className="filters">Verification status
      <select value={filter} onChange={(event) => { setFilter(event.target.value); setOffset(0); }}>
        <option value="">All salons</option>{["PENDING", "VERIFIED", "REJECTED", "SUSPENDED"].map((item) => <option key={item} value={item}>{label(item)}</option>)}
      </select>
    </label>}
    {section === "Users" && <Data<User[]> {...common} content={(list) => table(["Account", "Role", "Status", "Action"], list.map((item) => ({
      id: item.id, cells: [<><strong>{item.displayName}</strong><small>{item.email}</small></>, label(item.role),
        <Status value={item.enabled ? "ACTIVE" : "DISABLED"} />, item.role === "ADMIN" ? "—" :
          <button onClick={() => change("/users/" + item.id, { enabled: !item.enabled },
            `${item.enabled ? "Disable" : "Enable"} ${item.displayName}’s account?`)}>{item.enabled ? "Disable" : "Enable"}</button>],
    })))} />}
    {section === "Salons" && <Data<Salon[]> {...common} content={(list) => table(["Salon", "Owner", "Status", "Action"], list.map((item) => ({
      id: item.id, cells: [<><strong>{item.name}</strong><small>{item.city}</small></>, item.ownerName, <Status value={item.status} />,
        <StatusSelect values={["PENDING", "VERIFIED", "REJECTED", "SUSPENDED"].filter((value) => value !== item.status)}
          name={item.name} apply={(status) => change("/salons/" + item.id, { status }, `Set ${item.name} to ${label(status).toLowerCase()}?`)} />],
    })))} />}
    {section === "Bookings" && <Data<Booking[]> {...common} content={(list) => table(["Appointment", "Starts", "Price", "Status", "Action"], list.map((item) => ({
      id: item.id, cells: [<><strong>{item.serviceName}</strong><small>{item.salonName} · {item.staffName}</small></>, date(item.startsAt),
        price(item.priceMinor, item.currency), <Status value={item.status} />, item.status === "CONFIRMED" ?
          <StatusSelect name={item.serviceName} values={Date.parse(item.endsAt) <= Date.now() ? ["CANCELLED", "COMPLETED", "NO_SHOW"] : ["CANCELLED"]}
            apply={(status) => change("/bookings/" + item.id, { status }, `Set this booking to ${label(status).toLowerCase()}?`)} /> : "—"],
    })))} />}
    {section === "Reviews" && <Data<Review[]> {...common} content={(list) => table(["Salon", "Rating", "Review", "Visibility", "Action"], list.map((item) => ({
      id: item.id, cells: [<><strong>{item.salonName}</strong><small>{date(item.createdAt)}</small></>, `${item.rating} / 5`,
        item.body || "—", <Status value={item.hidden ? "HIDDEN" : "VISIBLE"} />,
        <button onClick={() => change("/reviews/" + item.id, { hidden: !item.hidden },
          `${item.hidden ? "Restore" : "Hide"} this review on ${item.salonName}?`)}>{item.hidden ? "Restore" : "Hide"}</button>],
    })))} />}
    {section === "Complaints" && <Data<Complaint[]> {...common} content={(list) => table(["Salon", "Report", "Status", "Action"], list.map((item) => ({
      id: item.id, cells: [<><strong>{item.salonName}</strong><small>{date(item.createdAt)}</small></>, <>{item.body}<small>Booking {item.bookingId}</small></>,
        <Status value={item.status} />,
        <button onClick={() => change("/complaints/" + item.id, { status: item.status === "OPEN" ? "RESOLVED" : "OPEN" },
          `${item.status === "OPEN" ? "Resolve" : "Reopen"} this complaint?`)}>{item.status === "OPEN" ? "Resolve" : "Reopen"}</button>],
    })))} />}
  </>;
}

function Status({ value }: { value: string }) {
  return <span className="status" data-status={value}>{label(value)}</span>;
}

function StatusSelect({ name, values, apply }: { name: string; values: string[]; apply: (value: string) => void }) {
  return <select aria-label={"Change status for " + name} value="" onChange={(event) => apply(event.target.value)}>
    <option value="" disabled>Change status</option>
    {values.map((item) => <option key={item} value={item}>{label(item)}</option>)}
  </select>;
}

function Table({ columns, rows, offset, next, select }: { columns: string[]; rows: { id: string; cells: ReactNode[] }[];
  offset: number; next: boolean; select: (nextOffset: number) => void }) {
  return <section className="panel table-panel">
    {rows.length === 0 ? <p className="muted">No records to display.</p> : <div className="table-scroll"><table>
      <thead><tr>{columns.map((column) => <th key={column} scope="col">{column}</th>)}</tr></thead>
      <tbody>{rows.map((row) => <tr key={row.id}>{row.cells.map((cell, index) => <td key={columns[index]}>{cell}</td>)}</tr>)}</tbody>
    </table></div>}
    {(offset > 0 || next) && <div className="actions pages">
      <button disabled={offset === 0} onClick={() => select(Math.max(0, offset - 50))}>Previous</button>
      <button disabled={!next} onClick={() => select(offset + 50)}>Next</button>
    </div>}
  </section>;
}

createRoot(document.getElementById("root")!).render(<StrictMode><App /></StrictMode>);
