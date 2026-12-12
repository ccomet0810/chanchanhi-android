import{readFileSync}from'node:fs';
import{matches,validGuidanceV04Result}from'./guidance-v04-contract.mjs';
export const guidanceV04CompactSchema=JSON.parse(readFileSync(new URL('./guidance-v04-compact.schema.json',import.meta.url),'utf8'));
const canonical=value=>Array.isArray(value)?value.map(canonical):value&&typeof value==='object'?Object.fromEntries(Object.keys(value).sort().map(k=>[k,canonical(value[k])])):value;
const signature=JSON.stringify(canonical(guidanceV04CompactSchema));
export const validGuidanceV04CompactSchema=value=>JSON.stringify(canonical(value))===signature;
export function expandCompactGuidance(value){
 const command=value.command;
 return {callId:value.callId,summary:value.summary,plan:value.plan,name:command.name,snapshotId:command.snapshotId??null,
  nodeId:command.nodeId??null,region:command.region??null,action:command.action??null,instruction:command.instruction??null,
  expectedChange:command.expectedChange??null,question:command.question??null,options:command.options??[],evidenceNodeIds:command.evidenceNodeIds??[],packageName:command.packageName??null};
}
export function validGuidanceV04CompactResult(value){
 return matches(value,guidanceV04CompactSchema)&&value.plan.filter(s=>s.status==='in_progress').length<=1&&validGuidanceV04Result(expandCompactGuidance(value));
}
