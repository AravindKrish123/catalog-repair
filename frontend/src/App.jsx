import {useEffect, useState} from 'react';

const PAGE_SIZE = 20;
const PRICE_FORMAT = new Intl.NumberFormat('en-US', {style: 'currency', currency: 'USD'});
const EMPTY_RESULT = {items: [], total: 0, totalPages: 0};

export default function App() {
  const [username, setUsername] = useState('viewer');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState('');
  const [role, setRole] = useState('');
  const [q, setQ] = useState('');
  const [debouncedQ, setDebouncedQ] = useState('');
  const [category, setCategory] = useState('');
  const [page, setPage] = useState(0);
  const [result, setResult] = useState(EMPTY_RESULT);
  const [error, setError] = useState('');
  const [loginBusy, setLoginBusy] = useState(false);
  const [busy, setBusy] = useState(false);
  const [refresh, setRefresh] = useState(0);
  const [pendingIds, setPendingIds] = useState(() => new Set());

  useEffect(() => {
    const timer = setTimeout(() => setDebouncedQ(q), 300);
    return () => clearTimeout(timer);
  }, [q]);

  function clearSession(message = '') {
    setToken('');
    setRole('');
    setPage(0);
    setResult(EMPTY_RESULT);
    setError(message);
  }

  async function login(event) {
    event.preventDefault();
    setError('');
    setLoginBusy(true);
    try {
      const response = await fetch('/api/auth/login', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({username, password})
      });
      if (response.status === 401) throw new Error('Invalid username or password.');
      if (response.status >= 500) {
        throw new Error('The sign-in service is unavailable. Start the local services and try again.');
      }
      if (!response.ok) throw new Error(`Sign-in failed (${response.status}). Please try again.`);
      const body = await response.json();
      setToken(body.accessToken);
      setRole(body.role);
      setPassword('');
    } catch (loginError) {
      setError(loginError.message || 'Unable to sign in. Check your connection and try again.');
    } finally {
      setLoginBusy(false);
    }
  }

  useEffect(() => {
    if (!token) return undefined;
    if (q !== debouncedQ) {
      setBusy(true);
      return undefined;
    }

    const controller = new AbortController();
    let current = true;
    const params = new URLSearchParams({q: debouncedQ, category, page: String(page), size: String(PAGE_SIZE)});
    setBusy(true);
    setError('');

    fetch('/api/products/search?' + params, {
      headers: {Authorization: 'Bearer ' + token},
      signal: controller.signal
    }).then(async response => {
      if (response.status === 401) {
        if (current) clearSession('Your session expired. Please sign in again.');
        return null;
      }
      if (response.status === 403) throw new Error('You are not authorized to search this catalog.');
      if (!response.ok) throw new Error(`Search failed (${response.status}). Please check your filters and retry.`);
      return response.json();
    }).then(body => {
      if (current && body) setResult(body);
    }).catch(searchError => {
      if (current && searchError.name !== 'AbortError') {
        setError(searchError.message || 'Unable to search. Check your connection and try again.');
      }
    }).finally(() => {
      if (current) setBusy(false);
    });

    return () => {
      current = false;
      controller.abort();
    };
  }, [token, q, debouncedQ, category, page, refresh]);

  async function hide(id) {
    setError('');
    setPendingIds(current => new Set(current).add(id));
    try {
      const response = await fetch('/api/products/' + encodeURIComponent(id) + '/visibility', {
        method: 'PATCH',
        headers: {Authorization: 'Bearer ' + token, 'Content-Type': 'application/json'},
        body: JSON.stringify({active: false})
      });
      if (response.status === 401) {
        clearSession('Your session expired. Please sign in again.');
      } else if (response.status === 403) {
        setError('You are not authorized to change product visibility.');
      } else if (!response.ok) {
        setError(`Update failed (${response.status}). Please try again.`);
      } else {
        setRefresh(value => value + 1);
      }
    } catch {
      setError('Unable to update visibility. Check your connection and try again.');
    } finally {
      setPendingIds(current => {
        const next = new Set(current);
        next.delete(id);
        return next;
      });
    }
  }

  if (!token) {
    return <main className="container py-5" style={{maxWidth: 480}}>
      <h1>Catalog Search</h1>
      <form onSubmit={login} aria-busy={loginBusy}>
        <label className="form-label" htmlFor="username">Username</label>
        <input className="form-control mb-3" id="username" value={username}
          onChange={event => setUsername(event.target.value)} autoComplete="username" required />
        <label className="form-label" htmlFor="password">Password</label>
        <input className="form-control mb-3" id="password" type="password" value={password}
          onChange={event => setPassword(event.target.value)} autoComplete="current-password" required />
        <button className="btn btn-primary" disabled={loginBusy}>
          {loginBusy ? 'Signing in…' : 'Sign in'}
        </button>
      </form>
      {error && <div role="alert" className="alert alert-danger mt-3">{error}</div>}
    </main>;
  }

  return <main className="container py-4">
    <header className="d-flex justify-content-between align-items-center mb-4">
      <h1>Catalog Search</h1>
      <div>{role}
        <button className="btn btn-outline-secondary ms-2" onClick={() => clearSession()}>
          Sign out
        </button>
      </div>
    </header>
    <div className="row g-3 mb-3">
      <div className="col-md-8">
        <label htmlFor="query" className="form-label">Name prefix</label>
        <input id="query" className="form-control" value={q}
          onChange={event => {setQ(event.target.value); setPage(0);}} />
      </div>
      <div className="col-md-4">
        <label htmlFor="category" className="form-label">Category</label>
        <select id="category" className="form-select" value={category}
          onChange={event => {setCategory(event.target.value); setPage(0);}}>
          <option value="">All categories</option>
          {['TOOLS', 'OFFICE', 'ELECTRONICS'].map(value => <option key={value}>{value}</option>)}
        </select>
      </div>
    </div>
    {error && <div role="alert" className="alert alert-danger">{error}</div>}
    {busy && <p role="status">Searching…</p>}
    <p aria-live="polite">{result.total} matches</p>
    <div className="table-responsive">
      <table className="table table-striped">
        <thead><tr><th>Name</th><th>Category</th><th>Price</th>{role === 'ADMIN' && <th>Action</th>}</tr></thead>
        <tbody>
          {result.items.map(product => <tr key={product.id}>
            <td>{product.name}</td><td>{product.category}</td>
            <td>{PRICE_FORMAT.format(product.priceCents / 100)}</td>
            {role === 'ADMIN' && <td>
              <button className="btn btn-sm btn-outline-danger" disabled={pendingIds.has(product.id)}
                onClick={() => hide(product.id)}>
                {pendingIds.has(product.id) ? 'Hiding…' : 'Hide'}
              </button>
            </td>}
          </tr>)}
        </tbody>
      </table>
    </div>
    {!busy && !result.items.length && <p>No matching products.</p>}
    <button className="btn btn-outline-primary me-2" disabled={busy || page === 0}
      onClick={() => setPage(current => current - 1)}>Previous</button>
    <span>Page {page + 1} of {Math.max(1, result.totalPages)}</span>
    <button className="btn btn-outline-primary ms-2" disabled={busy || page + 1 >= result.totalPages}
      onClick={() => setPage(current => current + 1)}>Next</button>
  </main>;
}
