import test from'node:test';import assert from'node:assert/strict';import{readFileSync}from'node:fs';
import{guidanceV04CompactSchema,validGuidanceV04CompactResult,expandCompactGuidance}from'../guidance-v04-compact-contract.mjs';
import{validateModelRequest,modelResult}from'../model-contract.mjs';
const call=()=>({callId:'c1',summary:'화면의 입력란을 확인',plan:[{step:'내용 작성',status:'in_progress'},{step:'결과 확인',status:'pending'}],command:{name:'guide',snapshotId:1,nodeId:2,region:null,action:'input',instruction:'내용을 입력해주세요.',expectedChange:'입력 완료 뒤 다음 단계 확인'}});
const request=()=>({model:'gpt-6.1-terra',store:false,stream:true,service_tier:'default',reasoning:{effort:'low'},instructions:'현재 화면으로 판단',input:[{role:'user',content:JSON.stringify({protocol:'chanchanhi/0.4',goal:'입력',screen:{snapshotId:1,nodes:[]},history:[]})}],text:{format:{type:'json_schema',name:'guidance_turn_v04_compact',strict:true,schema:structuredClone(guidanceV04CompactSchema)}}});
test('compact Android and server schemas are identical; requests keep the approved subscription',()=>{
 assert.deepEqual(guidanceV04CompactSchema,JSON.parse(readFileSync(new URL('../../app04/src/main/assets/guidance-turn-compact.schema.json',import.meta.url),'utf8')));
 assert.equal(validateModelRequest(request()).model,'gpt-6.1-terra');
});
test('combined plan and guide pass validation without a planning-only tool',()=>{
 const value=call();assert.ok(validGuidanceV04CompactResult(value));assert.equal(expandCompactGuidance(value).name,'guide');
 const response=modelResult({status:'completed',model:'gpt-6.1-terra',output:[{type:'message',content:[{type:'output_text',text:JSON.stringify(value)}]}],usage:{input_tokens:10,output_tokens:20}},request());
 assert.deepEqual(JSON.parse(response.output[0].content[0].text),value);
});
test('incomplete, extra, conflicting and evidence-free commands remain rejected',()=>{
 const mutations=[v=>delete v.command.expectedChange,v=>v.command.name='click',v=>v.command.unknown=true,v=>v.extra=true,v=>v.plan.push({step:'別の作業',status:'in_progress'}),v=>v.command={name:'finish',snapshotId:1,evidenceNodeIds:[],region:null,instruction:null}];
 for(const mutate of mutations){const value=call();mutate(value);assert.equal(validGuidanceV04CompactResult(value),false);}
 const r=request();r.text.format.schema.properties.summary.maxLength=999;assert.throws(()=>validateModelRequest(r));
});
test('questions, image completion and safe internal tools use only their own fields',()=>{
 for(const command of [{name:'ask_user',question:'몇 시로 할까요?',options:[]},{name:'capture_screen'},{name:'finish',snapshotId:1,evidenceNodeIds:[],region:[10,10,200,100],instruction:null}])assert.ok(validGuidanceV04CompactResult({...call(),command}));
});
