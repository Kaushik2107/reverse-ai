import test from 'node:test';
import assert from 'node:assert/strict';
import {ScopeClient} from './scope.mjs';

test('unapproved URL and DNS changes cannot invoke transport',async()=>{
  let connections=0;
  // Explicit test-only DNS and transport doubles; production uses OS lookup and real fetch.
  const client=new ScopeClient('172.20.0.2',{resolve:async()=>({address:'172.20.0.3'}),transport:async()=>{connections++;throw new Error('Forbidden connection');}});
  assert.equal((await client.get('http://outside.invalid/')).reason,'URL_OUT_OF_SCOPE');
  assert.equal((await client.get('http://fixture:8080/state')).reason,'DNS_ADDRESS_CHANGED');
  assert.equal((await client.get('http://user:password@fixture:8080/state')).reason,'URL_OUT_OF_SCOPE');
  assert.equal(connections,0);
});

test('redirect response is never followed',async()=>{
  let connections=0;
  const client=new ScopeClient('172.20.0.2',{resolve:async()=>({address:'172.20.0.2'}),transport:async(url,options)=>{connections++;assert.equal(options.redirect,'manual');assert.equal(url,'http://172.20.0.2:8080/redirect');return {status:302};}});
  assert.equal((await client.get('http://fixture:8080/redirect')).reason,'REDIRECT_NOT_PERMITTED');assert.equal(connections,1);
});
