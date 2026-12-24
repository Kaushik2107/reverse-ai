import {parse} from '@babel/parser';
const VERSION='babel/8.1.9;reverse-js/1';
export function analyze(path,source){
  const symbols=[],issues=[],chunks=[],dependencies=[];
  const empty=status=>({status,symbols:[],issues:[],chunks:[],dependencies:[],version:VERSION});
  if(typeof source!=='string'||Buffer.byteLength(source)>2097152||typeof path!=='string'||path.length>2048)return empty('PARSE_FAILED');
  let ast;
  try{ast=parse(source,{sourceType:path.endsWith('.cjs')?'commonjs':'unambiguous',plugins:[...(path.endsWith('.ts')||path.endsWith('.tsx')?['typescript']:[]),...(path.endsWith('.jsx')||path.endsWith('.tsx')?['jsx']:[])],errorRecovery:false});}catch{return empty('PARSE_FAILED');}
  const mask=[...source.split('')];let nodes=0;
  const conceal=(start,end)=>{for(let index=start;index<end;index++)if(mask[index]!=='\n'&&mask[index]!=='\r')mask[index]=' ';};
  const integer=node=>node?.type==='BigIntLiteral'&&/^[0-9]+$/.test(node.value)?BigInt(node.value):node?.type==='UnaryExpression'&&node.operator==='-'&&integer(node.argument)!==null?-integer(node.argument):null;
  function visit(node,parent){
    if(!node||typeof node!=='object')return;
    if(++nodes>200000)throw new Error('AST_BUDGET');
    if(['StringLiteral','DirectiveLiteral','TemplateElement','RegExpLiteral'].includes(node.type))conceal(node.start,node.end);
    if(node.type==='ImportDeclaration'||node.type==='ExportNamedDeclaration'||node.type==='ExportAllDeclaration'){
      const value=node.source?.value;if(typeof value==='string'&&value.length<=512&&dependencies.length<256)dependencies.push(value);
    }
    if(['FunctionDeclaration','FunctionExpression','ArrowFunctionExpression','ObjectMethod','ClassMethod','ClassPrivateMethod','ClassDeclaration','ClassExpression','TSDeclareFunction','TSInterfaceDeclaration','TSTypeAliasDeclaration'].includes(node.type)&&symbols.length<256){
      const name=node.id?.name??node.key?.name??(parent?.type==='VariableDeclarator'?parent.id?.name:undefined);
      if(typeof name==='string'&&name.length<=512&&node.loc)symbols.push({name,kind:node.type.includes('Class')||node.type.startsWith('TSInterface')||node.type.startsWith('TSTypeAlias')?'TYPE':'CALLABLE',startLine:node.loc.start.line,endLine:node.loc.end.line});
    }
    if(node.type==='BinaryExpression'&&['/','%'].includes(node.operator)&&integer(node.left)!==null&&integer(node.right)===0n&&issues.length<256){
      issues.push({rule:'JS_BIGINT_ZERO_DIVISOR',startLine:node.loc.start.line,endLine:node.loc.end.line,expected:'BigInt divisor must be nonzero',actual:'BigInt literal arithmetic has a zero divisor',status:'VERIFIED',verificationMethod:'STATIC',oracleType:'ECMASCRIPT_BIGINT_DIVIDE_REMAINDER'});
    }
    for(const [key,value]of Object.entries(node))if(!['loc','comments','leadingComments','trailingComments','innerComments','extra','tokens','errors'].includes(key)){
      if(Array.isArray(value)){for(const child of value)if(child?.type)visit(child,node);}else if(value?.type)visit(value,node);
    }
  }
  try{visit(ast,null);}catch{return empty('PARSE_FAILED');}
  for(const comment of ast.comments??[])conceal(comment.start,comment.end);
  const lines=mask.join('').split(/\r?\n/);let remaining=131072;
  for(const symbol of symbols){
    if(chunks.length>=256||remaining<=0)break;
    const text=lines.slice(symbol.startLine-1,symbol.endLine).join('\n');const cap=Math.min(16384,remaining);
    chunks.push({symbol:symbol.name,startLine:symbol.startLine,endLine:symbol.endLine,text:text.slice(0,cap),truncated:text.length>cap});remaining-=Math.min(text.length,cap);
  }
  return {status:'PARSED',symbols,issues,chunks,dependencies:[...new Set(dependencies)],version:VERSION};
}
