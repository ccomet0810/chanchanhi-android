import test from 'node:test';
import assert from 'node:assert/strict';
import {createBridge} from '../server.mjs';

test('COMET uses its own credential and status checks never trigger inference',async t=>{
 let requests=0;
 const bridge=createBridge({store:{write:async()=>{}},
  initialState:{version:1,hostId:'urn:uuid:chat-test',activeClientId:null,accounts:[]},
  pairingToken:'phone-fixture',chatToken:'chat-fixture',port:0,
  fetcher:async()=>{requests++;throw new Error('Unexpected upstream request');}});
 const origin=await bridge.listen();t.after(()=>bridge.close());
 const status=token=>fetch(origin+'/api/chat/status',{headers:{Authorization:'Bearer '+token}});
 assert.equal((await status('phone-fixture')).status,401);
 const response=await status('chat-fixture');
 assert.equal(response.status,200);
 const value=await response.json();
 assert.equal(value.ready,false);
 assert.equal(value.billingMode,'chatgpt_subscription');
 assert.equal(requests,0);
 assert.equal((await fetch(origin+'/api/status',{headers:{Authorization:'Bearer chat-fixture'}})).status,401);
});
