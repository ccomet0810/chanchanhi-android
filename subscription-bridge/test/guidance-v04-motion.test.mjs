import test from 'node:test';import assert from 'node:assert/strict';import {readFileSync} from 'node:fs';
import {guidanceV04MotionSchema,validGuidanceV04MotionResult} from '../guidance-v04-motion-contract.mjs';
import {validateModelRequest,modelResult} from '../model-contract.mjs';
import { createBridge } from '../server.mjs';
import { createPersonalApiServer } from '../personal-api-server.mjs';
import { request as httpRequest } from 'node:http';
const call=()=>({callId:'motion-1',summary:'현재 조작 안내',plan:[],command:{name:'guide',snapshotId:1,nodeId:2,region:null,action:'drag',instruction:'잡고 옮겨주세요.',expectedChange:'항목 위치 변경',gesturePath:[200,300,700,600]}});
const request=()=>({model:'gpt-6.1-terra',store:false,stream:true,service_tier:'default',reasoning:{effort:'low'},instructions:'현재 화면으로 안내',input:[{role:'user',content:JSON.stringify({protocol:'chanchanhi/0.4',goal:'공개 이동 시험',screen:{snapshotId:1,nodes:[]},history:[]})}],text:{format:{type:'json_schema',name:'guidance_turn_v04_motion',strict:true,schema:structuredClone(guidanceV04MotionSchema)}}});
test('motion schema matches Android and preserves the approved model',()=>{
 assert.deepEqual(guidanceV04MotionSchema,JSON.parse(readFileSync(new URL('../../app04/src/main/assets/guidance-turn-motion.schema.json',import.meta.url),'utf8')));
 assert.equal(validateModelRequest(request()).reasoning.effort,'low');
 const v=call();const response=modelResult({status:'completed',model:'gpt-6.1-terra',output:[{type:'message',content:[{type:'output_text',text:JSON.stringify(v)}]}],usage:{input_tokens:10,output_tokens:20}},request());assert.deepEqual(JSON.parse(response.output[0].content[0].text),v);
});
test('every gesture is an explicit action and invalid or invented paths are rejected',()=>{
 for(const action of ['tap','double_tap','long_press','swipe_up','swipe_down','swipe_left','swipe_right','drag','hold_drag','zoom_in','zoom_out']){
  const v=call();v.command.action=action;if(!['drag','hold_drag'].includes(action))v.command.gesturePath=null;assert.ok(validGuidanceV04MotionResult(v),action);
 }
 for(const change of [v=>v.command.gesturePath=null,v=>v.command.gesturePath[2]=1001,v=>v.command.gesturePath[0]=.5,v=>v.command.action='tap',v=>v.command.gesturePath=[100,200,100,200],v=>v.command.extra=true]){const v=call();change(v);assert.equal(validGuidanceV04MotionResult(v),false);}
});

test('paired API guidance uses paid Responses under the existing server budget',async t=>{
 const pairingToken='a'.repeat(43);
 const writes=[];
 let calls=0;
 const bridge=createBridge({
  initialState:{version:1,hostId:'urn:uuid:00000000-0000-0000-0000-000000000001',accounts:[],activeClientId:null,decisionsApiKey:'sk-fixture-only-not-a-real-credential'},
  store:{write:async state=>writes.push(structuredClone(state.decisionsUsage))},
  pairingToken,port:0,
  fetcher:async (url,options)=>{
   calls++;
   assert.equal(url,'https://api.openai.com/v1/responses');
   assert.equal(writes.length,1);
   const request=JSON.parse(options.body);
   assert.equal(request.model,'gpt-6.2-sol');
   assert.equal(request.stream,false);
   assert.equal(request.store,false);
   assert.equal(request.max_output_tokens,1024);
   return Response.json({status:'completed',model:'gpt-6.2-sol',output:[{type:'message',content:[{type:'output_text',text:JSON.stringify(call())}]}],
    usage:{input_tokens:900,input_tokens_details:{cached_tokens:300},output_tokens:70}});
  }
 });
 const upstream=await bridge.listen();
 t.after(()=>bridge.close());
 const proxy=createPersonalApiServer({publicOrigin:'https://public.example',bindHost:'127.0.0.1',port:0,localPort:Number(new URL(upstream).port)});
 await proxy.listen();
 t.after(()=>proxy.close());
 const headers={Host:'public.example',Authorization:'Bearer '+pairingToken,'Content-Type':'application/json'};
 const send=(path,body)=>new Promise((resolve,reject)=>{
  const req=httpRequest({hostname:'127.0.0.1',port:proxy.server.address().port,path,headers,method:body?'POST':'GET'},res=>{
   let text='';
   res.setEncoding('utf8');
   res.on('data',chunk=>{text+=chunk;});
   res.on('end',()=>resolve({status:res.statusCode,body:JSON.parse(text)}));
   res.on('error',reject);
  });
  req.on('error',reject);
  req.end(body?JSON.stringify(body):undefined);
 });
 const ready=await send('/api/model-status');
 assert.equal(ready.status,200,JSON.stringify(ready.body));
 const status=ready.body;
 assert.equal(status.ready,false);
 assert.equal(status.paidGuidance.ready,true);
 assert.deepEqual(status.paidGuidance.models,['gpt-6.2-sol']);
 const payload={...request(),model:'gpt-6.2-sol'};
 const result=await send('/api/model-response',payload);
 assert.equal(result.status,200,JSON.stringify(result.body));
 const response=result.body;
 assert.equal(response.billingMode,'paid_api');
 assert.equal(response.apl.billingMode,'paid_api');
 assert.deepEqual(JSON.parse(response.output[0].content[0].text),call());
 assert.ok(Math.abs(response.apl.costUsd-.00193)<1e-12);
 assert.equal(writes.at(-1).spentUsd,response.apl.costUsd);
 assert.equal(writes.at(-1).requests,1);
 const invalid=await send('/api/model-response',{...payload,max_output_tokens:100_000});
 assert.equal(invalid.status,400);
 assert.equal(calls,1);
});
