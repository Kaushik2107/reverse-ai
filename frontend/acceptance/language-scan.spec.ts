import {test,expect} from '@playwright/test';

test('real isolated language scans expose incremental source evidence and current paths',async({page})=>{
  test.setTimeout(150000);
  const username=process.env.APP_BOOTSTRAP_USERNAME,password=process.env.APP_BOOTSTRAP_PASSWORD;
  const initial=process.env.LANGUAGE_INITIAL_COMMIT,next=process.env.LANGUAGE_INCREMENTAL_COMMIT;
  if(!username||!password||!initial||!next)throw new Error('Explicit language acceptance requires pinned parser tools and owned snapshot configuration');
  await page.goto('/');await page.getByLabel('Username',{exact:true}).fill(username);await page.getByLabel('Password',{exact:true}).fill(password);
  await page.getByRole('button',{name:'Sign in',exact:true}).click();await expect(page.getByRole('button',{name:'Sign out of this tab'})).toBeVisible();
  await page.getByLabel('Project name',{exact:true}).fill(`Language acceptance ${Date.now()}`);await page.getByRole('button',{name:'Create project',exact:true}).click();
  await expect(page.getByRole('combobox',{name:'Project',exact:true})).toHaveValue(/[0-9a-f-]{36}/);
  await page.getByLabel('Approved fixture name').fill('languages_demo');await page.getByLabel('Exact commit SHA').fill(initial);
  await page.getByRole('button',{name:'Start scan',exact:true}).click();await expect(page.getByText('Status: COMPLETED',{exact:true})).toBeVisible({timeout:60000});
  await expect(page.getByRole('heading',{name:'JS_BIGINT_ZERO_DIVISOR',exact:true})).toHaveCount(2);await expect(page.getByRole('heading',{name:'PYTHON_LITERAL_ZERO_DIVISOR',exact:true})).toBeVisible();
  await page.getByRole('button',{name:'Load source indexing evidence',exact:true}).click();
  const indexing=page.getByRole('region',{name:'Source indexing evidence'});await expect(indexing.getByText('Snapshot index: COMPLETE',{exact:true})).toBeVisible();
  // The operator marker is inventoried explicitly as an unsupported non-source file.
  await expect(indexing.getByText('Persisted files: 8/8; analyzed: 8; reused: 0.',{exact:true})).toBeVisible();
  const initialHeading=await page.getByRole('heading',{name:/^Scan [0-9a-f-]{36}$/}).textContent();
  await page.getByLabel('Exact commit SHA').fill(next);await page.getByRole('button',{name:'Start scan',exact:true}).click();
  await expect(page.getByRole('heading',{name:/^Scan [0-9a-f-]{36}$/})).not.toHaveText(initialHeading!);
  await expect(page.getByText('Status: COMPLETED',{exact:true})).toBeVisible({timeout:60000});
  await expect(page.getByRole('heading',{name:'PYTHON_LITERAL_ZERO_DIVISOR',exact:true})).toHaveCount(0);
  await page.getByRole('button',{name:'Load source indexing evidence',exact:true}).click();
  await expect(indexing.getByText('Persisted files: 7/7; analyzed: 1; reused: 6.',{exact:true})).toBeVisible();
  const pending=page.waitForEvent('download');await page.getByRole('button',{name:'Export JSON',exact:true}).click();
  const stream=await(await pending).createReadStream();const parts:Buffer[]=[];for await(const chunk of stream)parts.push(Buffer.from(chunk));const report=JSON.parse(Buffer.concat(parts).toString());
  const configuration=JSON.parse(report.scan.configuration);expect(configuration.sourceFileLimit).toBe(50000);
  expect(configuration.sourceJavaParserVersion).toContain('javaparser/3.29.0');
  expect(configuration.sourceParserImageId).toBe(process.env.SOURCE_PARSER_IMAGE_ID);
  expect(report.coverage.indexing[0].reused_files).toBe(6);expect(report.files.some((file:{path:string})=>file.path==='service.py'||file.path==='quantity.js')).toBe(false);
  expect(report.files.some((file:{path:string})=>file.path==='renamed.js')).toBe(true);
  await page.getByRole('button',{name:'Sign out of this tab'}).click();await expect(indexing).toHaveCount(0);
});
