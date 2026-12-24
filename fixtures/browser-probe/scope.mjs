import {lookup} from 'node:dns/promises';

/** Passive owned-fixture scope; production resolves then connects to the pinned numeric address. */
export class ScopeClient {
  constructor(address,{resolve=lookup,transport=fetch}={}) {
    if(!/^(?:[0-9]{1,3}\.){3}[0-9]{1,3}$/.test(address)||address.split('.').some(value=>Number(value)>255))throw new Error('APPROVED_ADDRESS_REQUIRED');
    this.address=address;this.resolve=resolve;this.transport=transport;this.requests=0;
  }
  async get(input) {
    const url=new URL(input);
    if(url.protocol!=='http:'||url.hostname!=='fixture'||url.port!=='8080'||url.username||url.password||url.search||url.hash||!['/state','/redirect','/web','/booking'].includes(url.pathname))return {status:'DENIED',reason:'URL_OUT_OF_SCOPE'};
    if(this.requests>=48)return {status:'DENIED',reason:'REQUEST_BUDGET'};
    const resolved=await this.resolve('fixture',{family:4});
    if(resolved.address!==this.address)return {status:'DENIED',reason:'DNS_ADDRESS_CHANGED'};
    this.requests++;
    const response=await this.transport(`http://${this.address}:8080${url.pathname}`,{method:'GET',headers:{Host:'fixture:8080'},redirect:'manual',signal:AbortSignal.timeout(2000)});
    if(response.status>=300&&response.status<400){await response.body?.cancel();return {status:'DENIED',reason:'REDIRECT_NOT_PERMITTED',observedStatus:response.status};}
    const reader=response.body.getReader();let bytes=0;const chunks=[];
    try {
      while(true){const part=await reader.read();if(part.done)break;bytes+=part.value.length;if(bytes>2048)throw new Error('PASSIVE_BODY_BUDGET');chunks.push(Buffer.from(part.value));}
    } finally {await reader.cancel();}
    return {status:'OBSERVED',observedStatus:response.status,bytes,body:Buffer.concat(chunks).toString('utf8')};
  }
}
