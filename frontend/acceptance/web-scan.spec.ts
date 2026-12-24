import {test,expect} from '@playwright/test';

test('owned web QA displays actual findings and authenticated screenshot evidence',async({page})=>{
  test.setTimeout(240000);
  const username=process.env.APP_BOOTSTRAP_USERNAME,password=process.env.APP_BOOTSTRAP_PASSWORD,commit=process.env.RUNTIME_FIXTURE_COMMIT;
  if(!username||!password||!commit)throw new Error('Explicit web acceptance requires built owned fixture/tools and private operator');
  await page.goto('/');
  await page.getByLabel('Username',{exact:true}).fill(username);await page.getByLabel('Password',{exact:true}).fill(password);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();
  await expect(page.getByRole('button',{name:'Sign out of this tab'})).toBeVisible();
  await page.getByLabel('Project name',{exact:true}).fill(`Web browser acceptance ${Date.now()}`);
  await page.getByRole('button',{name:'Create project',exact:true}).click();
  await expect(page.getByRole('combobox',{name:'Project',exact:true})).toHaveValue(/[0-9a-f-]{36}/);
  await page.getByLabel('Approved fixture name').fill('runtime_booking');await page.getByLabel('Exact commit SHA').fill(commit);
  await page.getByLabel('Authorize extended owned-fixture browser, schema and advisory QA').check();
  await page.getByRole('button',{name:'Start scan',exact:true}).click();
  await expect(page.getByText('Status: COMPLETED',{exact:true})).toBeVisible({timeout:210000});
  await expect(page.getByRole('heading',{name:'UI_NAVIGATION_CONTRACT',exact:true})).toBeVisible();
  await expect(page.getByRole('heading',{name:'API_RESPONSE_SCHEMA',exact:true})).toBeVisible();
  expect(await page.getByRole('heading',{name:/^AXE_/}).count()).toBeGreaterThan(0);
  await page.getByRole('button',{name:'View browser evidence',exact:true}).first().click();
  const screenshot=page.getByAltText('Captured owned fixture browser state',{exact:true});
  await expect(screenshot).toBeVisible();await expect.poll(()=>screenshot.evaluate(image=>(image as HTMLImageElement).naturalWidth)).toBeGreaterThan(0);
  const downloaded=page.waitForEvent('download');await page.getByRole('button',{name:'Export JSON',exact:true}).click();
  const stream=await (await downloaded).createReadStream();const parts:Buffer[]=[];for await(const chunk of stream)parts.push(Buffer.from(chunk));
  const report=JSON.parse(Buffer.concat(parts).toString());
  expect(report.scan.status).toBe('COMPLETED');expect(report.runtimeAttempts).toHaveLength(7);
  expect(report.artifacts.some((artifact:{mime:string})=>artifact.mime==='image/png')).toBe(true);
  for(const finding of report.findings){expect(finding.evidence.commit).toBe(commit);if(finding.evidence.issue.verificationMethod==='ADVISORY')expect(finding.evidence.issue.status).toBe('SUSPECTED');}
  await page.getByRole('button',{name:'Sign out of this tab'}).click();await expect(screenshot).toHaveCount(0);
});
