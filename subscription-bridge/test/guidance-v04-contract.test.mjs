import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {guidanceV04Schema,validGuidanceV04Result} from '../guidance-v04-contract.mjs';
import {validateModelRequest,modelResult} from '../model-contract.mjs';

const call = () => ({callId:'call1',name:'guide',summary:'검색 입력란 확인',snapshotId:1,nodeId:3,region:null,action:'tap',
  instruction:'검색을 눌러주세요.',expectedChange:'검색 입력란 표시',question:null,options:[],plan:[],evidenceNodeIds:[],packageName:null});
const request = () => ({model:'gpt-6.1-terra',store:false,stream:true,service_tier:'default',reasoning:{effort:'low'},instructions:'현재 화면으로 판단',
  input:[{role:'user',content:JSON.stringify({protocol:'chanchanhi/0.4',goal:'검색',screen:{snapshotId:1,nodes:[]},history:[]})}],
  text:{format:{type:'json_schema',name:'guidance_turn_v04',strict:true,schema:structuredClone(guidanceV04Schema)}}});
test('Android and bridge use the identical 0.4 schema',()=> {
  assert.deepEqual(guidanceV04Schema,JSON.parse(readFileSync(new URL('../../app04/src/main/assets/guidance-turn.schema.json',import.meta.url),'utf8')));
});
test('new contract uses existing Terra low subscription request',()=>assert.equal(validateModelRequest(request()).model,'gpt-6.1-terra'));
test('schema replacement and extra fields are rejected',()=> {
  const r=request();r.text.format.schema.properties.callId.maxLength=1000;assert.throws(()=>validateModelRequest(r));
  assert.equal(validGuidanceV04Result({...call(),arbitraryTool:'click'}),false);
});
test('valid typed tool call survives response normalization',()=> {
  const result=modelResult({status:'completed',model:'gpt-6.1-terra',output:[{type:'message',content:[{type:'output_text',text:JSON.stringify(call())}]}],usage:{input_tokens:12,output_tokens:8}},request());
  assert.deepEqual(JSON.parse(result.output[0].content[0].text),call());
});
test('0.4 completion evidence never enters the legacy choice-confirm validator',()=> {
  const finish={...call(),name:'finish',evidenceNodeIds:[3]};
  const result=modelResult({status:'completed',model:'gpt-6.1-terra',output:[{type:'message',content:[{type:'output_text',text:JSON.stringify(finish)}]}],usage:{input_tokens:12,output_tokens:8}},request());
  assert.deepEqual(JSON.parse(result.output[0].content[0].text),finish);
});
test('visual completion declares a region; current-image validity belongs to the Android driver',()=> {
  assert.equal(validGuidanceV04Result({...call(),name:'finish',nodeId:null,evidenceNodeIds:[],region:[20,30,200,120]}),true);
  assert.equal(validGuidanceV04Result({...call(),name:'finish',nodeId:null,evidenceNodeIds:[],region:null}),false);
});
test('bad tool, missing action and finish without evidence are rejected',()=> {
  for(const value of [{...call(),name:'click'},{...call(),action:null},{...call(),name:'finish'}])assert.equal(validGuidanceV04Result(value),false);
});
test('planning and questions have their own contracts',()=> {
  assert.equal(validGuidanceV04Result({...call(),name:'ask_user',question:'몇 시로 할까요?'}),true);
  assert.equal(validGuidanceV04Result({...call(),name:'update_plan',plan:[{step:'시간 결정',status:'in_progress'}]}),true);
  assert.equal(validGuidanceV04Result({...call(),name:'update_plan',plan:[{step:'a',status:'in_progress'},{step:'b',status:'in_progress'}]}),false);
});
test('semantic 0.4 failures preserve bounded JSON reasons through public proxies',()=> {
  const response={status:'completed',model:'gpt-6.1-terra',output:[{type:'message',content:[{type:'output_text',text:'Finished without a JSON tool call.'}]}],usage:{input_tokens:12,output_tokens:8}};
  assert.throws(()=>modelResult(response,request()),e=>e.status===422 && e.code==='guidance_v04_json');
  assert.throws(()=>modelResult({...response,status:'incomplete'},request()),e=>e.status===422 && e.code==='guidance_v04_metadata');
  assert.throws(()=>modelResult({...response,output:[]},request()),e=>e.status===422 && e.code==='guidance_v04_content');
});
