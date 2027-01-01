import {test, expect} from '@playwright/test';

const product = (id, name, category = 'TOOLS') => ({
  id, name, category, priceCents: 10000
});

async function mockLogin(page, role = 'VIEWER', status = 200) {
  await page.route('**/api/auth/login', route => route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify(status === 200 ? {accessToken: 'test-token', role} : {message: 'Invalid credentials'})
  }));
}

async function signIn(page, username = 'viewer') {
  await page.goto('/');
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password').fill('demo-password');
  await page.getByRole('button', {name: 'Sign in'}).click();
}

test('invalid credentials are shown and do not enter the catalog', async ({page}) => {
  await mockLogin(page, 'VIEWER', 401);
  await signIn(page);
  await expect(page.getByRole('alert')).toHaveText('Invalid username or password.');
  await expect(page.getByLabel('Password')).toBeVisible();
});

test('viewer can search and paginate; filters reset to the first page', async ({page}) => {
  await mockLogin(page);
  const queries = [];
  await page.route('**/api/products/search*', async route => {
    const url = new URL(route.request().url());
    const searchPage = Number(url.searchParams.get('page'));
    const category = url.searchParams.get('category');
    const q = url.searchParams.get('q');
    queries.push({page: searchPage, category, q});
    let items = [product('P-1', 'Alpha Drill')];
    let totalPages = 2;
    if (searchPage === 1) items = [product('P-2', 'Alpha Driver')];
    if (category === 'OFFICE') {
      items = [product('P-3', 'Alpha Notebook', 'OFFICE')];
      totalPages = 1;
    }
    if (q === 'alpha') {
      items = [product('P-1', 'Alpha Drill')];
      totalPages = 1;
    }
    await route.fulfill({json: {items, page: searchPage, size: 20, total: 21, totalPages}});
  });

  await signIn(page);
  await expect(page.getByText('Alpha Drill')).toBeVisible();
  await page.getByRole('button', {name: 'Next'}).click();
  await expect(page.getByText('Alpha Driver')).toBeVisible();
  await page.getByLabel('Category').selectOption('OFFICE');
  await expect(page.getByText('Alpha Notebook')).toBeVisible();
  await expect(page.getByText('Page 1 of 1')).toBeVisible();
  expect(queries.some(request => request.page === 0 && request.category === 'OFFICE')).toBeTruthy();
  await expect(page.getByRole('button', {name: 'Hide'})).toHaveCount(0);
});

test('admin can hide a result and receives refreshed results', async ({page}) => {
  await mockLogin(page, 'ADMIN');
  let hidden = false;
  await page.route('**/api/products/**', async route => {
    if (route.request().method() === 'PATCH') {
      hidden = true;
      await route.fulfill({status: 204});
      return;
    }
    await route.fulfill({json: {
      items: hidden ? [] : [product('P-1', 'Alpha Drill')],
      page: 0, size: 20, total: hidden ? 0 : 1, totalPages: hidden ? 0 : 1
    }});
  });

  await signIn(page, 'admin');
  await expect(page.getByText('Alpha Drill')).toBeVisible();
  await page.getByRole('button', {name: 'Hide'}).click();
  await expect(page.getByText('No matching products.')).toBeVisible();
});

test('debounces typing and does not let a stale request replace the latest results', async ({page}) => {
  await mockLogin(page);
  let releaseOldResponse;
  let oldRequestStarted;
  const oldStarted = new Promise(resolve => { oldRequestStarted = resolve; });
  const oldResponseGate = new Promise(resolve => { releaseOldResponse = resolve; });
  const seenQueries = [];

  await page.route('**/api/products/search*', async route => {
    const url = new URL(route.request().url());
    const q = url.searchParams.get('q');
    seenQueries.push(q);
    if (q === 'alpha') {
      oldRequestStarted();
      await oldResponseGate;
      try {
        await route.fulfill({json: {
          items: [product('OLD', 'Alpha Old Result')], page: 0, size: 20, total: 1, totalPages: 1
        }});
      } catch {
        // The browser may already have cancelled this stale request.
      }
      return;
    }
    const name = q === 'beta' ? 'Beta Latest Result' : 'Initial Result';
    await route.fulfill({json: {
      items: [product('LATEST', name)], page: 0, size: 20, total: 1, totalPages: 1
    }});
  });

  await signIn(page);
  const query = page.getByLabel('Name prefix');
  await query.fill('alpha');
  await oldStarted;
  await query.fill('beta');
  await expect(page.getByText('Beta Latest Result')).toBeVisible();
  releaseOldResponse();
  await expect(page.getByText('Beta Latest Result')).toBeVisible();
  await expect(page.getByText('Alpha Old Result')).toHaveCount(0);
  expect(seenQueries).toContain('alpha');
  expect(seenQueries).toContain('beta');
});
