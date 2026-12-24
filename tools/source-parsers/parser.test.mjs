import {test} from 'node:test';
import assert from 'node:assert/strict';
import {analyze} from './parser.mjs';
test('actual Babel AST distinguishes BigInt failures from Number Infinity and strings',()=>{
  const result=analyze('a.ts',`import {x} from './b'; export function charge(): bigint { const key="private-test-only"; return 7n / 0n; }`);
  assert.equal(result.status,'PARSED');assert.equal(result.issues.length,1);assert.equal(result.symbols[0].name,'charge');assert.equal(result.dependencies[0],'./b');assert(!result.chunks[0].text.includes('private-test-only'));
  assert.equal(analyze('a.js',`function fine(){ return 1 / 0; }`).issues.length,0);
  assert.equal(analyze('a.js',`const text="1n / 0n";`).issues.length,0);
  assert.equal(analyze('a.ts','function broken(').status,'PARSE_FAILED');
});
