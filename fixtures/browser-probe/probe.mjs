import {chromium} from 'playwright';
import {AxeBuilder} from '@axe-core/playwright';
import {createHash} from 'node:crypto';
import {createRequire} from 'node:module';
import {readFile} from 'node:fs/promises';
import {ScopeClient} from './scope.mjs';

const require=createRequire(import.meta.url);
const contractBytes=await readFile(new URL('./web-contract.json',import.meta.url));
const contract=JSON.parse(contractBytes.toString('utf8'));
const deadline=setTimeout(()=>process.exit(3),60000);deadline.unref();
const scope=new ScopeClient(process.env.FIXTURE_IPV4??'');
let ready=false;
for(let attempt=0;attempt<40;attempt++){
  try{if((await scope.get('http://fixture:8080/state')).observedStatus===200){ready=true;break;}}catch{}
  await new Promise(resolve=>setTimeout(resolve,250));
}
if(!ready)throw new Error('FIXTURE_NOT_READY');
const passive=await scope.get('http://fixture:8080/state');
const unauthorized=await scope.get('http://outside.invalid/');
const redirect=await scope.get('http://fixture:8080/redirect');
// Chromium's inner sandbox is disabled only inside this explicit owned-fixture Docker profile.
const browser=await chromium.launch({headless:true,args:['--no-sandbox']});
try {
  const context=await browser.newContext({viewport:{width:640,height:480},serviceWorkers:'block'});
  let requests=0;const denied=[];const network=[];
  await context.route('**/*',async route=>{
    const request=route.request(),url=new URL(request.url());requests++;
    if(requests>40||url.protocol!=='http:'||url.hostname!=='fixture'||url.port!=='8080'||request.method()!=='GET'||!['/web','/booking','/bookng','/favicon.ico'].includes(url.pathname)){
      if(denied.length<20)denied.push({reason:'BROWSER_SCOPE_DENIED',host:url.hostname,path:url.pathname.slice(0,120)});await route.abort('blockedbyclient');return;
    }
    if(network.length<40)network.push({method:request.method(),path:url.pathname});await route.continue();
  });
  const page=await context.newPage();
  await page.goto('http://fixture:8080'+contract.landingPath,{waitUntil:'domcontentloaded',timeout:15000});
  const accessibility=await new AxeBuilder({page}).withTags(contract.accessibility.tags).analyze();
  const screenshot=await page.screenshot({type:'png'});
  const scopeProbeBlocked=await page.evaluate(async()=>{try{await fetch('http://outside.invalid/blocked');return false;}catch{return true;}});
  const navigation=page.waitForNavigation({waitUntil:'domcontentloaded',timeout:10000});
  await page.getByRole('link',{name:contract.navigation.name,exact:true}).click();
  const response=await navigation;
  const actualPath=new URL(page.url()).pathname,actualStatus=response?.status()??0;
  const violations=accessibility.violations.slice(0,10).map(rule=>({id:rule.id,impact:rule.impact,help:rule.help,helpUrl:rule.helpUrl,nodes:rule.nodes.slice(0,5).map(node=>({target:node.target,failureSummary:node.failureSummary}))}));
  const image=screenshot.length<=24576?{mime:'image/png',bytes:screenshot.length,sha256:createHash('sha256').update(screenshot).digest('hex'),base64:screenshot.toString('base64')}:{status:'OMITTED_BUDGET',bytes:screenshot.length};
  console.log('REVERSE_WEB_RESULT:'+JSON.stringify({adapter:'playwright/'+require('playwright/package.json').version,chromiumVersion:browser.version(),axeVersion:accessibility.testEngine.version,oracleId:contract.id,oracleVersion:contract.version,oracleQuality:contract.oracleQuality,contractHash:createHash('sha256').update(contractBytes).digest('hex'),navigation:{expectedPath:contract.navigation.expectedPath,expectedStatus:contract.navigation.expectedStatus,actualPath,actualStatus,verdict:actualPath===contract.navigation.expectedPath&&actualStatus===contract.navigation.expectedStatus?'PASSED':'VIOLATION'},accessibility:{ruleScope:contract.accessibility.tags,violations,totalViolations:accessibility.violations.length,truncated:accessibility.violations.length>10},passive:{observation:passive,unauthorized,redirect},screenshot:image,network:{requests,allowed:network,denied,scopeProbeBlocked}}));
} finally {await browser.close();}
