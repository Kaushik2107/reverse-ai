import readline from 'node:readline';
import {spawn} from 'node:child_process';
import {analyze} from './parser.mjs';
const python=spawn('/usr/local/bin/python3.14',['-I','-u','/parser/python_parser.py'],{stdio:['pipe','pipe','inherit']});
const replies=readline.createInterface({input:python.stdout})[Symbol.asyncIterator]();
setTimeout(()=>process.exit(3),900000).unref();
for await(const line of readline.createInterface({input:process.stdin,crlfDelay:Infinity})){
  if(Buffer.byteLength(line)>12*1048576)process.exit(2);
  const request=JSON.parse(line);
  if(request.path.endsWith('.py')){python.stdin.write(JSON.stringify(request)+'\n');const next=await replies.next();if(next.done)process.exit(2);process.stdout.write(next.value+'\n');}
  else process.stdout.write(JSON.stringify(analyze(request.path,request.source))+'\n');
}
python.stdin.end();
