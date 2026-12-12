import {readFileSync} from 'node:fs';
import {matches} from './guidance-v04-contract.mjs';
export const guidanceV04MotionSchema=JSON.parse(readFileSync(new URL('./guidance-v04-motion.schema.json',import.meta.url),'utf8'));
const canonical=v=>Array.isArray(v)?v.map(canonical):v&&typeof v==='object'?Object.fromEntries(Object.keys(v).sort().map(k=>[k,canonical(v[k])])):v;
const signature=JSON.stringify(canonical(guidanceV04MotionSchema));
export const validGuidanceV04MotionSchema=v=>JSON.stringify(canonical(v))===signature;
export function validGuidanceV04MotionResult(value){
 if(!matches(value,guidanceV04MotionSchema)||value.plan.filter(s=>s.status==='in_progress').length>1)return false;
 const c=value.command;
 if(['guide','finish'].includes(c.name)&&(!Number.isSafeInteger(c.snapshotId)||c.snapshotId<1))return false;
 if(c.name==='guide'){
  if(!c.instruction?.trim()||!c.action||!c.expectedChange?.trim())return false;
  if(['drag','hold_drag'].includes(c.action)&&c.gesturePath===null)return false;
  if(c.gesturePath!==null&&(!['drag','hold_drag','adjust'].includes(c.action)||c.gesturePath.some(x=>!Number.isSafeInteger(x)||x<0||x>1000)||c.gesturePath[0]===c.gesturePath[2]&&c.gesturePath[1]===c.gesturePath[3]))return false;
 }
 if(c.name==='finish'&&!c.evidenceNodeIds.length&&!c.region)return false;
 if(c.name==='ask_user'&&!c.question?.trim())return false;
 if(c.name==='open_app'&&!/^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+$/.test(c.packageName??''))return false;
 if(c.name==='update_plan'&&!value.plan.length)return false;
 return true;
}
