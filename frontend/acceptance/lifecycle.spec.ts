import {test,expect} from '@playwright/test';

test('real history, revocation, audit and durable evidence purge remain session scoped',async({page})=>{
  test.setTimeout(150000);
  const username=process.env.APP_BOOTSTRAP_USERNAME,password=process.env.APP_BOOTSTRAP_PASSWORD,commit=process.env.FIXTURE_COMMIT;
  if(!username||!password||!commit)throw new Error('Explicit lifecycle acceptance requires private operator and owned static fixture');
  const projectName=`Lifecycle acceptance ${Date.now()}`;
  async function signIn(){await page.getByLabel('Username',{exact:true}).fill(username!);await page.getByLabel('Password',{exact:true}).fill(password!);await page.getByRole('button',{name:'Sign in',exact:true}).click();await expect(page.getByRole('button',{name:'Sign out of this tab'})).toBeVisible();}
  await page.goto('/');await signIn();
  await page.getByLabel('Project name',{exact:true}).fill(projectName);await page.getByRole('button',{name:'Create project',exact:true}).click();
  await expect(page.getByRole('combobox',{name:'Project',exact:true})).toHaveValue(/[0-9a-f-]{36}/);
  await page.getByLabel('Approved fixture name').fill('booking');await page.getByLabel('Exact commit SHA').fill(commit);await page.getByRole('button',{name:'Start scan',exact:true}).click();
  await expect(page.getByText('Status: COMPLETED',{exact:true})).toBeVisible({timeout:60000});
  const scanHeading=await page.getByRole('heading',{name:/^Scan [0-9a-f-]{36}$/}).textContent();const scanId=scanHeading!.slice(5);
  await page.getByRole('button',{name:'Load scan history',exact:true}).click();await expect(page.getByRole('button',{name:`Open scan ${scanId}`,exact:true})).toBeVisible();
  await page.getByRole('button',{name:'View operations and release gates',exact:true}).click();await expect(page.locator('details').filter({has:page.getByText('Tenant operations and audit evidence',{exact:true})})).toContainText('BLOCKED');
  await page.getByRole('button',{name:'Revoke this execution authorization',exact:true}).click();await expect(page.getByRole('alert').filter({hasText:'Execution authorization revoked'})).toBeVisible();
  await page.getByRole('button',{name:'View recent audit records',exact:true}).click();await expect(page.locator('details').filter({has:page.getByText('Tenant operations and audit evidence',{exact:true})})).toContainText('SCOPE_REVOKED');
  // Delay a genuine upstream response; do not substitute generated scan data.
  let release!:()=>void;const gate=new Promise<void>(resolve=>release=resolve);let captured!:()=>void;const arrived=new Promise<void>(resolve=>captured=resolve);let completed!:()=>void;const delivered=new Promise<void>(resolve=>completed=resolve);
  await page.route(`**/api/backend/scans/${scanId}/coverage`,async route=>{const actual=await route.fetch();captured();await gate;await route.fulfill({response:actual});completed();});
  await page.getByRole('button',{name:'Load source indexing evidence',exact:true}).click();await arrived;
  await page.getByRole('button',{name:'Sign out of this tab'}).click();release();await delivered;await page.unroute(`**/api/backend/scans/${scanId}/coverage`);
  await expect(page.getByRole('region',{name:'Source indexing evidence'})).toHaveCount(0);await expect(page.getByRole('heading',{name:/^Scan [0-9a-f-]{36}$/})).toHaveCount(0);
  await signIn();await page.getByRole('combobox',{name:'Project',exact:true}).selectOption({label:projectName});await page.getByRole('button',{name:'Load scan history',exact:true}).click();await page.getByRole('button',{name:`Open scan ${scanId}`,exact:true}).click();
  await expect(page.getByRole('heading',{name:'JAVA_INTEGRAL_ZERO_DIVISOR',exact:true})).toBeVisible();
  await page.getByLabel("Permanently purge this scan's derived evidence",{exact:true}).check();await page.getByRole('button',{name:'Purge derived scan evidence',exact:true}).click();
  const purge=page.getByRole('region',{name:'Evidence purge status'});await expect(purge).toBeVisible();
  await expect.poll(async()=>{await page.getByRole('button',{name:'Refresh purge status',exact:true}).click();return await purge.textContent();},{timeout:60000,intervals:[1000]}).toContain('COMPLETED');
  await page.getByRole('button',{name:'Load scan history',exact:true}).click();await expect(page.getByText('No stored scans in this project.',{exact:true})).toBeVisible();
  await page.getByRole('button',{name:'Sign out of this tab'}).click();await expect(purge).toHaveCount(0);
});
